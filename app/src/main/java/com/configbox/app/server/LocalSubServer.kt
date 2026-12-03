package com.configbox.app.server

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap

/**
 * Pre-compiled local subscription payload served instantaneously over loopback HTTP.
 */
data class SubSnapshot(
    val profileId: String,
    val profileName: String,
    val yamlContent: String,
    val subscriptionUserinfo: String = ""
)

/**
 * Lightweight loopback HTTP server (`127.0.0.1:18080..18095`) that serves compiled Clash YAML
 * directly to local Mihomo / ClashMetaForAndroid clients without any external server.
 */
class LocalSubServer(
    private val port: Int = 18080,
    private val yamlProvider: (suspend (profileId: String) -> Pair<String, String>?)? = null
) {
    @Volatile
    private var serverSocket: ServerSocket? = null

    @Volatile
    private var acceptJob: Job? = null

    @Volatile
    private var running: Boolean = false

    @Volatile
    private var actualBoundPort: Int = port

    @Volatile
    private var activeSnapshot: SubSnapshot? = null

    private val profileSnapshots = ConcurrentHashMap<String, SubSnapshot>()

    @Volatile
    var onStopped: (() -> Unit)? = null

    val isRunning: Boolean
        get() = running && serverSocket?.isClosed == false

    val boundPort: Int
        get() = serverSocket?.localPort ?: actualBoundPort

    fun activeSubscriptionUrl(): String = "http://127.0.0.1:$boundPort/sub/active.yaml"

    fun subscriptionUrl(profileId: String): String = "http://127.0.0.1:$boundPort/sub/$profileId.yaml"

    fun updateActiveSnapshot(
        profileId: String,
        profileName: String,
        yamlContent: String,
        subscriptionUserinfo: String = ""
    ) {
        val snap = SubSnapshot(
            profileId = profileId,
            profileName = profileName,
            yamlContent = yamlContent,
            subscriptionUserinfo = subscriptionUserinfo
        )
        activeSnapshot = snap
        profileSnapshots[profileId] = snap
    }

    fun updateProfileSnapshot(
        profileId: String,
        profileName: String,
        yamlContent: String,
        subscriptionUserinfo: String = ""
    ) {
        val snap = SubSnapshot(
            profileId = profileId,
            profileName = profileName,
            yamlContent = yamlContent,
            subscriptionUserinfo = subscriptionUserinfo
        )
        profileSnapshots[profileId] = snap
        if (activeSnapshot?.profileId == profileId) {
            activeSnapshot = snap
        }
    }

    fun removeProfileSnapshot(profileId: String) {
        profileSnapshots.remove(profileId)
        if (activeSnapshot?.profileId == profileId) {
            activeSnapshot = null
        }
    }

    fun clearSnapshots() {
        activeSnapshot = null
        profileSnapshots.clear()
    }

    @Synchronized
    fun start(scope: CoroutineScope): Result<Int> = runCatching {
        if (isRunning) return@runCatching boundPort

        val candidatePorts = if (port == 0) {
            listOf(0)
        } else {
            val maxPort = maxOf(port, DEFAULT_FALLBACK_MAX_PORT)
            (port..maxPort).toList()
        }

        var boundSocket: ServerSocket? = null
        var lastError: Throwable? = null
        val loopback = InetAddress.getByName("127.0.0.1")

        for (candidate in candidatePorts) {
            val socket = ServerSocket()
            try {
                socket.reuseAddress = true
                socket.bind(InetSocketAddress(loopback, candidate), 16)
                boundSocket = socket
                break
            } catch (t: Throwable) {
                lastError = t
                runCatching { socket.close() }
            }
        }

        val socket = boundSocket ?: throw (lastError ?: IllegalStateException("本地订阅端口绑定失败"))
        serverSocket = socket
        actualBoundPort = socket.localPort
        running = true

        acceptJob = scope.launch(Dispatchers.IO) {
            try {
                while (isActive && !socket.isClosed) {
                    val client = try {
                        socket.accept()
                    } catch (_: Throwable) {
                        break
                    }
                    launch(Dispatchers.IO) { handleClient(client) }
                }
            } finally {
                running = false
                runCatching { socket.close() }
                if (serverSocket === socket) {
                    serverSocket = null
                }
                onStopped?.invoke()
            }
        }
        socket.localPort
    }

    @Synchronized
    fun stop() {
        running = false
        acceptJob?.cancel()
        acceptJob = null
        runCatching { serverSocket?.close() }
        serverSocket = null
    }

    private suspend fun handleClient(socket: Socket) {
        socket.use { client ->
            client.soTimeout = 5000
            val reader = BufferedReader(InputStreamReader(client.getInputStream(), Charsets.UTF_8))
            val requestLine = runCatching { reader.readLine() }.getOrNull() ?: return
            // Drain incoming request headers cleanly to avoid TCP RST on strict HTTP clients.
            var headerLines = 0
            while (headerLines < 64) {
                val line = runCatching { reader.readLine() }.getOrNull() ?: break
                if (line.isEmpty()) break
                headerLines++
            }

            val parts = requestLine.split(" ")
            val method = parts.getOrNull(0)?.uppercase().orEmpty()
            val rawPath = parts.getOrNull(1).orEmpty().substringBefore("?")
            val path = runCatching { URLDecoder.decode(rawPath, "UTF-8") }.getOrDefault(rawPath)
            val out = client.getOutputStream()

            if (method != "GET" && method != "HEAD") {
                val body = "Method Not Allowed\n".toByteArray(Charsets.UTF_8)
                writeResponse(out, "405 Method Not Allowed", "text/plain; charset=utf-8", body, headOnly = false)
                return
            }

            if (path == "/health") {
                val body = "ok".toByteArray(Charsets.UTF_8)
                writeResponse(out, "200 OK", "text/plain; charset=utf-8", body, headOnly = method == "HEAD")
                return
            }

            if (path == "/sub/active" || path == "/sub/active.yaml" || path == "/sub/active.yml") {
                val resolved = resolveActiveSnapshot()
                if (resolved == null) {
                    val body = "No active profile\n".toByteArray(Charsets.UTF_8)
                    writeResponse(out, "404 Not Found", "text/plain; charset=utf-8", body, headOnly = method == "HEAD")
                    return
                }
                writeYamlResponse(out, resolved, headOnly = method == "HEAD")
                return
            }

            val match = SUB_PATH_REGEX.matchEntire(path)
            if (match == null) {
                val body = "ConfigBox Local Subscription Server. Use /sub/active.yaml or /sub/<profileId>.yaml\n"
                    .toByteArray(Charsets.UTF_8)
                writeResponse(out, "404 Not Found", "text/plain; charset=utf-8", body, headOnly = method == "HEAD")
                return
            }

            val profileId = match.groupValues[1]
            val resolved = resolveByProfileId(profileId)
            if (resolved == null) {
                val body = "Profile not found: $profileId\n".toByteArray(Charsets.UTF_8)
                writeResponse(out, "404 Not Found", "text/plain; charset=utf-8", body, headOnly = method == "HEAD")
                return
            }

            writeYamlResponse(out, resolved, headOnly = method == "HEAD")
        }
    }

    private suspend fun resolveActiveSnapshot(): SubSnapshot? {
        activeSnapshot?.let { return it }
        val fallback = runCatching { yamlProvider?.invoke("active") }.getOrNull() ?: return null
        return SubSnapshot(
            profileId = "active",
            profileName = fallback.first,
            yamlContent = fallback.second
        )
    }

    private suspend fun resolveByProfileId(profileId: String): SubSnapshot? {
        val currentActive = activeSnapshot
        if (currentActive != null && currentActive.profileId == profileId) {
            return currentActive
        }
        profileSnapshots[profileId]?.let { return it }
        val fallback = runCatching { yamlProvider?.invoke(profileId) }.getOrNull() ?: return null
        return SubSnapshot(
            profileId = profileId,
            profileName = fallback.first,
            yamlContent = fallback.second
        )
    }

    private fun writeYamlResponse(out: OutputStream, snap: SubSnapshot, headOnly: Boolean) {
        val bytes = snap.yamlContent.toByteArray(Charsets.UTF_8)
        val asciiName = snap.profileName
            .replace(Regex("[^a-zA-Z0-9._-]"), "_")
            .trim('_')
            .ifBlank { "configbox" }
        val encodedUtf8Name = URLEncoder.encode("${snap.profileName}.yaml", "UTF-8").replace("+", "%20")
        val encodedTitle = URLEncoder.encode(snap.profileName, "UTF-8").replace("+", "%20")
        val userinfo = snap.subscriptionUserinfo.trim()

        val headers = buildString {
            append("HTTP/1.1 200 OK\r\n")
            append("Content-Type: text/yaml; charset=utf-8\r\n")
            append("Content-Disposition: attachment; filename=\"$asciiName.yaml\"; filename*=UTF-8''$encodedUtf8Name\r\n")
            append("Profile-Title: $encodedTitle\r\n")
            append("Profile-Update-Interval: 24\r\n")
            if (userinfo.isNotEmpty()) {
                append("Subscription-Userinfo: $userinfo\r\n")
            }
            append("Cache-Control: no-store, no-cache, must-revalidate\r\n")
            append("Content-Length: ${bytes.size}\r\n")
            append("Connection: close\r\n\r\n")
        }
        out.write(headers.toByteArray(Charsets.UTF_8))
        if (!headOnly) {
            out.write(bytes)
        }
        out.flush()
    }

    private fun writeResponse(
        out: OutputStream,
        status: String,
        contentType: String,
        body: ByteArray,
        headOnly: Boolean
    ) {
        val headers = buildString {
            append("HTTP/1.1 $status\r\n")
            append("Content-Type: $contentType\r\n")
            append("Content-Length: ${body.size}\r\n")
            append("Connection: close\r\n\r\n")
        }
        out.write(headers.toByteArray(Charsets.UTF_8))
        if (!headOnly) {
            out.write(body)
        }
        out.flush()
    }

    companion object {
        const val DEFAULT_FALLBACK_MAX_PORT = 18095
        private val SUB_PATH_REGEX = Regex("^/sub/([a-zA-Z0-9_-]+)(?:\\.ya?ml)?$")
    }
}
