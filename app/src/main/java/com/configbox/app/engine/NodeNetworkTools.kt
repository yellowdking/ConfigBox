package com.configbox.app.engine

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit

/**
 * Result of a TCP reachability / latency probe against a proxy node endpoint.
 */
data class LatencyResult(
    val latencyMs: Long? = null,
    val resolvedIp: String? = null,
    val error: String? = null,
    val testing: Boolean = false
)

@Serializable
private data class DohResponse(
    @SerialName("Answer")
    val answer: List<DohAnswer> = emptyList()
)

@Serializable
private data class DohAnswer(
    val type: Int = 0,
    val data: String = ""
)

/**
 * Network helpers for proxy nodes:
 * 1. Detecting IPv4/IPv6 literals vs domain names.
 * 2. Anti-Fake-IP DNS resolution (`198.18.0.0/15`, `fc00::/18`, loopback, link-local, unspecified blocked).
 * 3. Bounded TCP handshake RTT latency probing to a node's `server:port`.
 */
object NodeNetworkTools {

    const val DEFAULT_DOH_URL = "https://1.12.12.12/resolve"

    private val IPV4_REGEX = Regex(
        "^((25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)\\.){3}(25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)$"
    )
    private val IPV6_CHARS_REGEX = Regex("^[0-9a-fA-F:.]+$")

    private val dohJson = Json { ignoreUnknownKeys = true; isLenient = true }
    private val tcpSemaphore = Semaphore(32)

    private val directDohClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .proxy(Proxy.NO_PROXY)
            .connectTimeout(1800, TimeUnit.MILLISECONDS)
            .readTimeout(3500, TimeUnit.MILLISECONDS)
            .callTimeout(4000, TimeUnit.MILLISECONDS)
            .build()
    }

    private val proxyDohClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(2200, TimeUnit.MILLISECONDS)
            .readTimeout(4000, TimeUnit.MILLISECONDS)
            .callTimeout(4500, TimeUnit.MILLISECONDS)
            .build()
    }

    /**
     * Returns true if [host] is already a numeric IPv4 or IPv6 address literal.
     */
    fun isIpAddress(host: String): Boolean {
        val clean = stripBrackets(host)
        if (clean.isEmpty()) return false
        if (IPV4_REGEX.matches(clean)) return true
        if (":" in clean && IPV6_CHARS_REGEX.matches(clean)) {
            val colons = clean.count { it == ':' }
            if (colons < 2 || colons > 7) return false
            if (clean.contains(":::")) return false
            return runCatching { InetAddress.getByName(clean) }.isSuccess
        }
        return false
    }

    /**
     * Returns true if [ip] is Fake-IP (`198.18.0.0/15`, `fc00::/18`), loopback, unspecified,
     * `0.0.0.0/8`, link-local, multicast, broadcast, IPv4-mapped Fake-IP, or not a valid IP literal.
     */
    fun isRejectedResolvedIp(ip: String): Boolean {
        val addr = parseIpLiteralOrNull(ip) ?: return true
        return isRejectedResolvedIp(addr)
    }

    /**
     * Returns true if [addr] is Fake-IP (`198.18.0.0/15`, `fc00::/18`), loopback, unspecified,
     * `0.0.0.0/8`, link-local, multicast, broadcast, or IPv4-mapped to a rejected IPv4 address.
     */
    fun isRejectedResolvedIp(addr: InetAddress): Boolean {
        val bytes = addr.address
        return when (addr) {
            is Inet4Address -> isRejectedIpv4Bytes(bytes)
            is Inet6Address -> {
                if (addr.isLoopbackAddress || addr.isAnyLocalAddress || addr.isMulticastAddress || addr.isLinkLocalAddress) {
                    return true
                }
                if (bytes.size == 16) {
                    // Check IPv4-mapped IPv6 (::ffff:0:0/96)
                    val isIpv4Mapped = (0 until 10).all { bytes[it] == 0.toByte() } &&
                        bytes[10] == 0xFF.toByte() &&
                        bytes[11] == 0xFF.toByte()
                    if (isIpv4Mapped) {
                        return isRejectedIpv4Bytes(bytes.copyOfRange(12, 16))
                    }
                    val seg0 = ((bytes[0].toInt() and 0xFF) shl 8) or (bytes[1].toInt() and 0xFF)
                    val seg1 = ((bytes[2].toInt() and 0xFF) shl 8) or (bytes[3].toInt() and 0xFF)
                    // Link-local fe80::/10 or IPv6 Fake-IP fc00::/18
                    if ((seg0 and 0xFFC0) == 0xFE80 || (seg0 == 0xFC00 && (seg1 and 0xC000) == 0)) {
                        return true
                    }
                }
                false
            }
            else -> true
        }
    }

    private fun isRejectedIpv4Bytes(bytes: ByteArray): Boolean {
        if (bytes.size != 4) return true
        val b0 = bytes[0].toInt() and 0xFF
        val b1 = bytes[1].toInt() and 0xFF
        val b2 = bytes[2].toInt() and 0xFF
        val b3 = bytes[3].toInt() and 0xFF
        // 0.0.0.0/8 sinkhole / unspecified
        if (b0 == 0) return true
        // Loopback 127.0.0.0/8
        if (b0 == 127) return true
        // Link-local 169.254.0.0/16
        if (b0 == 169 && b1 == 254) return true
        // Fake-IP 198.18.0.0/15
        if (b0 == 198 && (b1 == 18 || b1 == 19)) return true
        // Multicast 224.0.0.0/4 & Broadcast 255.255.255.255
        if (b0 in 224..239) return true
        if (b0 == 255 && b1 == 255 && b2 == 255 && b3 == 255) return true
        return false
    }

    private fun isFakeOrUnspecifiedLiteral(host: String): Boolean {
        val addr = parseIpLiteralOrNull(host) ?: return false
        val bytes = addr.address
        return when (addr) {
            is Inet4Address -> {
                val b0 = bytes[0].toInt() and 0xFF
                val b1 = bytes[1].toInt() and 0xFF
                b0 == 0 || (b0 == 198 && (b1 == 18 || b1 == 19))
            }
            is Inet6Address -> {
                if (addr.isAnyLocalAddress) return true
                if (bytes.size == 16) {
                    val isIpv4Mapped = (0 until 10).all { bytes[it] == 0.toByte() } &&
                        bytes[10] == 0xFF.toByte() &&
                        bytes[11] == 0xFF.toByte()
                    if (isIpv4Mapped) {
                        val b0 = bytes[12].toInt() and 0xFF
                        val b1 = bytes[13].toInt() and 0xFF
                        return b0 == 0 || (b0 == 198 && (b1 == 18 || b1 == 19))
                    }
                    val seg0 = ((bytes[0].toInt() and 0xFF) shl 8) or (bytes[1].toInt() and 0xFF)
                    val seg1 = ((bytes[2].toInt() and 0xFF) shl 8) or (bytes[3].toInt() and 0xFF)
                    return seg0 == 0xFC00 && (seg1 and 0xC000) == 0
                }
                false
            }
            else -> false
        }
    }

    private fun parseIpLiteralOrNull(host: String): InetAddress? {
        val clean = stripBrackets(host)
        if (!isIpAddress(clean)) return null
        return runCatching { InetAddress.getByName(clean) }.getOrNull()
    }

    private fun stripBrackets(host: String): String =
        host.trim().removePrefix("[").removeSuffix("]").trim()

    /**
     * Anti-Fake-IP DNS resolver (`198.18.0.0/15` & `fc00::/18` hard block):
     * 1) Direct (`Proxy.NO_PROXY`) JSON DoH across verified endpoints
     * 2) Proxy-aware JSON DoH fallback
     * 3) OS `InetAddress.getAllByName` fallback strictly filtered through `!isRejectedResolvedIp`
     * Returns IPv4 addresses sorted before IPv6 addresses.
     */
    suspend fun resolveDomainIps(
        host: String,
        dohUrl: String = DEFAULT_DOH_URL
    ): List<String> = withContext(Dispatchers.IO) {
        val clean = stripBrackets(host)
        if (clean.isEmpty()) {
            throw IllegalArgumentException("服务器地址为空")
        }
        if (isIpAddress(clean)) {
            if (isFakeOrUnspecifiedLiteral(clean)) {
                throw IllegalStateException("已拦截 Fake-IP 或无效地址：$clean")
            }
            return@withContext listOf(clean)
        }

        val queryDomain = clean.trimEnd('.').trim()
        if (queryDomain.isEmpty()) {
            throw IllegalArgumentException("服务器地址为空")
        }

        val primary = dohUrl.trim().ifEmpty { DEFAULT_DOH_URL }

        val directEndpoints = listOf(
            primary,
            "https://1.12.12.12/resolve",
            "https://120.53.53.53/resolve",
            "https://doh.pub/dns-query",
            "https://1.1.1.1/dns-query",
            "https://8.8.8.8/resolve"
        )
        val directIps = tryDohEndpoints(directDohClient, directEndpoints, queryDomain)
        if (directIps.isNotEmpty()) {
            return@withContext directIps
        }

        val proxyEndpoints = listOf(
            primary,
            "https://1.1.1.1/dns-query",
            "https://8.8.8.8/resolve",
            "https://1.12.12.12/resolve",
            "https://doh.pub/dns-query"
        )
        val proxyIps = tryDohEndpoints(proxyDohClient, proxyEndpoints, queryDomain)
        if (proxyIps.isNotEmpty()) {
            return@withContext proxyIps
        }

        val osAddresses = try {
            InetAddress.getAllByName(queryDomain)
        } catch (_: UnknownHostException) {
            emptyArray()
        } catch (_: Exception) {
            emptyArray()
        }

        val filtered = osAddresses
            .filter { !isRejectedResolvedIp(it) }
            .sortedBy { if (it is Inet4Address) 0 else 1 }
            .mapNotNull { it.hostAddress }
            .distinct()

        if (filtered.isEmpty()) {
            throw IllegalStateException("未能解析到有效真实 IP：$clean")
        }
        filtered
    }

    private suspend fun tryDohEndpoints(
        client: OkHttpClient,
        endpoints: List<String>,
        domain: String
    ): List<String> {
        val tried = HashSet<String>()
        val answeredEmptyGroups = HashSet<String>()

        for (rawEp in endpoints) {
            val ep = rawEp.trim()
            if (ep.isEmpty() || !tried.add(ep)) continue
            val group = providerGroupOf(ep)
            if (group != null && group in answeredEmptyGroups) continue

            val (ips, anyHttpOk) = queryDohDualStack(client, ep, domain)
            if (ips.isNotEmpty()) return ips
            if (anyHttpOk && group != null) {
                answeredEmptyGroups.add(group)
            }
        }
        return emptyList()
    }

    private fun providerGroupOf(endpoint: String): String? {
        return when {
            "1.12.12.12" in endpoint || "120.53.53.53" in endpoint || "doh.pub" in endpoint -> "dnspod"
            "223.5.5.5" in endpoint || "223.6.6.6" in endpoint || "alidns.com" in endpoint -> "alidns"
            else -> null
        }
    }

    private suspend fun queryDohDualStack(
        client: OkHttpClient,
        endpoint: String,
        domain: String
    ): Pair<List<String>, Boolean> = coroutineScope {
        val v4Deferred = async(Dispatchers.IO) { queryDohSingleType(client, endpoint, domain, "A", 1) }
        val v6Deferred = async(Dispatchers.IO) { queryDohSingleType(client, endpoint, domain, "AAAA", 28) }

        val v4Res = v4Deferred.await()
        val v6Res = v6Deferred.await()
        val anyHttpOk = v4Res.isSuccess || v6Res.isSuccess

        val out = LinkedHashSet<String>()
        v4Res.getOrNull()?.forEach { ip ->
            val addr = parseIpLiteralOrNull(ip)
            if (addr is Inet4Address) out.add(ip)
        }
        v6Res.getOrNull()?.forEach { ip ->
            val addr = parseIpLiteralOrNull(ip)
            if (addr is Inet6Address) out.add(ip)
        }
        out.toList() to anyHttpOk
    }

    private fun queryDohSingleType(
        client: OkHttpClient,
        endpoint: String,
        domain: String,
        qtype: String,
        expectedCode: Int
    ): Result<List<String>> = runCatching {
        val url = endpoint.toHttpUrlOrNull()?.newBuilder()
            ?.addQueryParameter("name", domain)
            ?.addQueryParameter("type", qtype)
            ?.build()
            ?: error("Invalid DoH URL: $endpoint")

        val request = Request.Builder()
            .url(url)
            .header("Accept", "application/dns-json")
            .header("User-Agent", "ConfigBox-Android/1.5")
            .build()

        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                error("DoH HTTP ${response.code}")
            }
            val body = response.body?.string().orEmpty()
            val parsed = dohJson.decodeFromString<DohResponse>(body)
            parsed.answer
                .asSequence()
                .filter { it.type == expectedCode }
                .map { stripBrackets(it.data) }
                .filter { ip ->
                    val addr = parseIpLiteralOrNull(ip)
                    addr != null && !isRejectedResolvedIp(addr)
                }
                .distinct()
                .toList()
        }
    }

    /**
     * Measures TCP connect RTT to [server]:[port].
     * Resolves domains via anti-Fake-IP DoH first so TUN Fake-IP never fakes 1ms handshakes.
     */
    suspend fun testTcpLatency(
        server: String,
        port: Int,
        timeoutMs: Int = 3000,
        dohUrl: String = DEFAULT_DOH_URL
    ): LatencyResult = withContext(Dispatchers.IO) {
        val clean = stripBrackets(server)
        if (clean.isEmpty() || port !in 1..65535) {
            return@withContext LatencyResult(error = "地址无效")
        }

        tcpSemaphore.withPermit {
            val resolvedIp = if (isIpAddress(clean)) {
                if (isFakeOrUnspecifiedLiteral(clean)) {
                    return@withPermit LatencyResult(error = "已拦截 Fake-IP")
                }
                clean
            } else {
                runCatching { resolveDomainIps(clean, dohUrl).firstOrNull() }
                    .getOrNull()
                    ?: return@withPermit LatencyResult(error = "解析失败")
            }

            val targetAddr = parseIpLiteralOrNull(resolvedIp)
                ?: return@withPermit LatencyResult(error = "解析失败")

            val effectiveTimeout = timeoutMs.coerceAtLeast(200)
            val startNs = System.nanoTime()
            try {
                Socket().use { socket ->
                    socket.connect(InetSocketAddress(targetAddr, port), effectiveTimeout)
                }
                val elapsedMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
                LatencyResult(latencyMs = elapsedMs, resolvedIp = resolvedIp)
            } catch (_: SocketTimeoutException) {
                LatencyResult(resolvedIp = resolvedIp, error = "超时")
            } catch (_: IOException) {
                LatencyResult(resolvedIp = resolvedIp, error = "不可达")
            } catch (_: Exception) {
                LatencyResult(resolvedIp = resolvedIp, error = "失败")
            }
        }
    }
}
