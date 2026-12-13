package com.configbox.app.sync

import android.os.Build
import com.configbox.app.model.SplitProfile
import com.configbox.app.model.WorkspaceData
import com.yellowdking.synctool.client.DeliveryMode
import com.yellowdking.synctool.client.PairOptions
import com.yellowdking.synctool.client.ReceiveOptions
import com.yellowdking.synctool.client.SendOptions
import com.yellowdking.synctool.client.SyncClient
import com.yellowdking.synctool.client.SyncClientConfig
import com.yellowdking.synctool.crypto.Crockford
import com.yellowdking.synctool.crypto.Handshake
import com.yellowdking.synctool.crypto.KeysAndAuth
import com.yellowdking.synctool.envelope.BlobInput
import com.yellowdking.synctool.envelope.DeviceCard
import com.yellowdking.synctool.envelope.ErrorCode
import com.yellowdking.synctool.envelope.Manifest
import com.yellowdking.synctool.envelope.ParcelInput
import com.yellowdking.synctool.envelope.ReceivedParcel
import com.yellowdking.synctool.envelope.RelayProfile
import com.yellowdking.synctool.envelope.SyncError
import com.yellowdking.synctool.envelope.SyncUri
import com.yellowdking.synctool.envelope.TlsMode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.File
import java.net.URI
import java.net.URLEncoder
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.time.Instant
import java.util.UUID
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

@Serializable
data class ConfigBoxSyncBundle(
    val schemaVersion: Int = 2,
    val exportedAt: String = Instant.now().toString(),
    val sourcePlatform: String = "android",
    val sourceDevice: String = "",
    val activeProfileId: String = "",
    val profiles: List<SplitProfile> = emptyList(),
    val activeOutputId: String = "",
    val workspace: WorkspaceData? = null
)

data class SyncRelayUiStatus(
    val mode: String = "default",
    val hasCustom: Boolean = false,
    val officialUnlocked: Boolean = false
)

data class SyncPairedDeviceUi(
    val deviceId: String,
    val label: String,
    val platform: String,
    val pairedAt: Long
)

data class ManifestSummaryUi(
    val bundleSchemaVersion: Int = 1,
    val profileCount: Int = 0,
    val profileNames: List<String> = emptyList(),
    val nodeCount: Int = 0,
    val templateCount: Int = 0,
    val outputCount: Int = 0
)

data class SyncInboxItemUi(
    val itemId: String,
    val msgId: String,
    val senderDeviceId: String,
    val senderLabel: String,
    val senderPlatform: String,
    val createdAt: Long,
    val expiresAt: Long,
    val totalBytes: Long,
    val profileCount: Int,
    val profileNames: List<String>,
    val bundleSchemaVersion: Int = 1,
    val nodeCount: Int = 0,
    val templateCount: Int = 0,
    val outputCount: Int = 0
)

data class SyncReceivePreviewUi(
    val previewId: String,
    val sourceDevice: String,
    val sourcePlatform: String,
    val profileCount: Int,
    val profileNames: List<String>,
    val bundleSchemaVersion: Int = 1,
    val nodeCount: Int = 0,
    val templateCount: Int = 0,
    val outputCount: Int = 0
)

data class SyncImportSummaryUi(
    val mode: String,
    val profilesAdded: Int = 0,
    val profilesUpdated: Int = 0,
    val totalProfiles: Int = 0,
    val nodesAdded: Int = 0,
    val nodesUpdated: Int = 0,
    val templatesAdded: Int = 0,
    val templatesUpdated: Int = 0,
    val outputsAdded: Int = 0,
    val outputsUpdated: Int = 0
)

data class SyncFlowUiState(
    val sessionId: String = "",
    val purpose: String = "", // "pair" | "oneshot" | "direct" | "receive"
    val role: String = "", // "initiator" | "responder"
    val mode: Int = 1,
    val state: String = "idle", // "idle" | "starting" | "waiting_peer" | "awaiting_sas_input" | "awaiting_sas_confirm" | "transferring" | "ready_preview" | "completed" | "error"
    val pairUri: String = "",
    val roomCode: String = "",
    val expiresAtEpochSec: Long = 0L,
    val sasCode: String = "",
    val message: String = "",
    val preview: SyncReceivePreviewUi? = null
)

data class SyncUiSnapshot(
    val relay: SyncRelayUiStatus = SyncRelayUiStatus(),
    val localDeviceId: String = "",
    val localDeviceLabel: String = "",
    val pairedDevices: List<SyncPairedDeviceUi> = emptyList(),
    val inboxItems: List<SyncInboxItemUi> = emptyList(),
    val loadingInbox: Boolean = false,
    val pingOk: Boolean? = null,
    val pingText: String = "未配置中继",
    val testingPing: Boolean = false,
    val flow: SyncFlowUiState = SyncFlowUiState(),
    val lastImportSummary: SyncImportSummaryUi? = null
)

object ConfigBoxRelayCodec {
    const val APP_ID: String = "com.yellowdking.configbox"
    const val SCHEMA: String = "configbox.sync.v1"
    const val SCHEMA_V2: String = "configbox.sync.v2"
    const val ROLE_BUNDLE: String = "configbox_bundle"
    const val BLOB_NAME: String = "configbox_bundle.json.gz"
    private const val MAX_DECOMPRESSED_BYTES: Int = 16 * 1024 * 1024

    private val OFFICIAL_SALT: ByteArray =
        "configbox:official-relay:v2".toByteArray(StandardCharsets.UTF_8)
    private const val OFFICIAL_PBKDF2_ITERS: Int = 65536

    private const val OFFICIAL_SEALED_HEX: String =
        "7e512b1b6c9face2f2a027910b15367caedfb2650ae5ab84ba6da18a7d638c01" +
            "b1e8e84372a493d3d434e127fabab93412636da94069e5dce799d1234f755bae" +
            "0555a97fbc1b1d71ecfdeeadf0bc5000e80f8c373d3ec8a0ed8f847ac92f7a1d" +
            "c204471b37e68c0846d475aa23b3941acbe04a91d9edca017ca301abd76a22fb" +
            "b57704f795138af5b161b5b991e1c007753355e9b74a104e5a5f480820f99f88" +
            "09b3edbea54f097ac039a9d4"

    private const val OFFICIAL_TAG_HEX: String =
        "3492eccb7c865316b5c1896d460f14910e1c27d73b4cf2874c54ae4485160e63"

    const val LOCKED_PLACEHOLDER_URI: String =
        "synctool://relay?v=1&u=https%3A%2F%2F127.0.0.1%3A1&pin=" +
            "0000000000000000000000000000000000000000000000000000000000000000#k=" +
            "0000000000000000000000000000000000000000000000000000000000000000"

    private val RELAY_URI_RE = Regex("""synctool://relay[^\s"'`<>|;]+""", RegexOption.IGNORE_CASE)
    private val PAIR_URI_RE = Regex("""synctool://(?:pair|oneshot)[^\s"'`<>|;]+""", RegexOption.IGNORE_CASE)
    private val SECRET_FRAG_RE = Regex("""([#?&](?:k|s)=)[^&\s"'<>#]+""", RegexOption.IGNORE_CASE)
    private const val TRIM_CHARS = " \t\r\n'\"`<>.,;)]}"

    val bundleJson = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun defaultDeviceLabel(): String {
        val model = runCatching { Build.MODEL?.trim().orEmpty() }.getOrDefault("")
        return if (model.isNotEmpty()) model.take(32) else "ConfigBox Android"
    }

    private fun bytesToHex(bytes: ByteArray): String =
        buildString(bytes.size * 2) {
            for (b in bytes) {
                val v = b.toInt() and 0xff
                append("0123456789abcdef"[v ushr 4])
                append("0123456789abcdef"[v and 0x0f])
            }
        }

    private fun hexToBytesOrNull(hexRaw: String): ByteArray? {
        val hex = hexRaw.trim()
        if (hex.isEmpty() || hex.length % 2 != 0) return null
        return try {
            ByteArray(hex.length / 2) { idx ->
                hex.substring(idx * 2, idx * 2 + 2).toInt(16).toByte()
            }
        } catch (_: Exception) {
            null
        }
    }

    fun derivePbkdf2Sha256Key32(passcode: ByteArray, salt: ByteArray, iterations: Int): ByteArray {
        val iters = iterations.coerceAtLeast(1)
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(passcode, "HmacSHA256"))
        mac.update(salt)
        mac.update(ByteBuffer.allocate(4).order(ByteOrder.BIG_ENDIAN).putInt(1).array())
        var u = mac.doFinal()
        val out = u.copyOf()
        for (i in 1 until iters) {
            mac.reset()
            u = mac.doFinal(u)
            for (j in out.indices) {
                out[j] = (out[j].toInt() xor u[j].toInt()).toByte()
            }
        }
        u.fill(0)
        return out
    }

    fun sealRelayUriWithKey(plainUri: String, key32: ByteArray): Pair<String, String> {
        val plain = plainUri.trim().toByteArray(StandardCharsets.UTF_8)
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(key32, "HmacSHA256"))
        val streamPrefix = "stream:".toByteArray(StandardCharsets.UTF_8)
        val stream = ByteArray(plain.size)
        var offset = 0
        var ctr = 0
        val ctrBuf = ByteBuffer.allocate(4).order(ByteOrder.BIG_ENDIAN)
        while (offset < plain.size) {
            mac.reset()
            mac.update(streamPrefix)
            ctrBuf.clear()
            ctrBuf.putInt(ctr)
            mac.update(ctrBuf.array())
            val block = mac.doFinal()
            val n = minOf(block.size, plain.size - offset)
            System.arraycopy(block, 0, stream, offset, n)
            offset += n
            ctr++
        }
        val cipher = ByteArray(plain.size) { i -> (plain[i].toInt() xor stream[i].toInt()).toByte() }
        stream.fill(0)
        mac.reset()
        mac.update("verify:".toByteArray(StandardCharsets.UTF_8))
        mac.update(cipher)
        val tag = mac.doFinal()
        return bytesToHex(cipher) to bytesToHex(tag)
    }

    fun unsealRelayUriWithKey(sealedHex: String, tagHex: String, key32: ByteArray): String {
        if (key32.size != 32) return ""
        val raw = hexToBytesOrNull(sealedHex) ?: return ""
        val expectedTag = hexToBytesOrNull(tagHex) ?: return ""
        if (expectedTag.size != 32) return ""
        return try {
            val mac = Mac.getInstance("HmacSHA256")
            mac.init(SecretKeySpec(key32, "HmacSHA256"))
            mac.update("verify:".toByteArray(StandardCharsets.UTF_8))
            mac.update(raw)
            val actualTag = mac.doFinal()
            if (!MessageDigest.isEqual(actualTag, expectedTag)) return ""

            val streamPrefix = "stream:".toByteArray(StandardCharsets.UTF_8)
            val stream = ByteArray(raw.size)
            var offset = 0
            var ctr = 0
            val ctrBuf = ByteBuffer.allocate(4).order(ByteOrder.BIG_ENDIAN)
            while (offset < raw.size) {
                mac.reset()
                mac.update(streamPrefix)
                ctrBuf.clear()
                ctrBuf.putInt(ctr)
                mac.update(ctrBuf.array())
                val block = mac.doFinal()
                val n = minOf(block.size, raw.size - offset)
                System.arraycopy(block, 0, stream, offset, n)
                offset += n
                ctr++
            }
            val plain = ByteArray(raw.size) { i -> (raw[i].toInt() xor stream[i].toInt()).toByte() }
            val uri = String(plain, StandardCharsets.UTF_8).trim()
            plain.fill(0)
            stream.fill(0)
            if (uri.lowercase().startsWith("synctool://relay")) uri else ""
        } catch (_: Exception) {
            ""
        }
    }

    fun unsealOfficialRelayWithKeyHex(keyHex: String): String {
        val clean = keyHex.trim()
        if (clean.length != 64) return ""
        val key32 = hexToBytesOrNull(clean) ?: return ""
        return try {
            unsealRelayUriWithKey(OFFICIAL_SEALED_HEX, OFFICIAL_TAG_HEX, key32)
        } finally {
            key32.fill(0)
        }
    }

    fun verifyOfficialUnlockCode(code: String): String? {
        val trimmed = code.trim()
        if (trimmed.isEmpty()) return null
        val key32 = derivePbkdf2Sha256Key32(
            trimmed.toByteArray(StandardCharsets.UTF_8),
            OFFICIAL_SALT,
            OFFICIAL_PBKDF2_ITERS,
        )
        return try {
            val uri = unsealRelayUriWithKey(OFFICIAL_SEALED_HEX, OFFICIAL_TAG_HEX, key32)
            if (uri.isNotEmpty()) bytesToHex(key32) else null
        } finally {
            key32.fill(0)
        }
    }

    private fun redactRelayEndpoint(text: String, relayUri: String): String {
        if (relayUri.isEmpty()) return text
        val parsed = runCatching { URI(SyncUri.parseRelayUri(relayUri).endpoint) }.getOrNull() ?: return text
        val host = parsed.host?.trim().orEmpty()
        val port = parsed.port
        if (host.isEmpty()) return text
        val tokens = buildList {
            if (port > 0) {
                add("https://$host:$port")
                add("http://$host:$port")
                add(URLEncoder.encode("https://$host:$port", "UTF-8"))
                add("$host:$port")
            }
            add("https://$host")
            add("http://$host")
            add(host)
        }
        var out = text
        for (tok in tokens) {
            out = out.replace(tok, "官方默认中继", ignoreCase = true)
        }
        return out
    }

    fun redactSecrets(text: String?, officialKeyHex: String = ""): String {
        if (text.isNullOrEmpty()) return ""
        var out = SECRET_FRAG_RE.replace(text) { m -> "${m.groupValues[1]}***" }
        out = redactRelayEndpoint(out, LOCKED_PLACEHOLDER_URI)
        val unlockedUri = unsealOfficialRelayWithKeyHex(officialKeyHex)
        if (unlockedUri.isNotEmpty()) {
            out = redactRelayEndpoint(out, unlockedUri)
        }
        return out
    }

    fun formatFriendlyError(t: Throwable, officialKeyHex: String = ""): String {
        if (t is CancellationException) return "已取消"
        val se = t as? SyncError
        if (se == null) {
            return redactSecrets(t.message, officialKeyHex).ifBlank { "同步失败" }
        }
        return when (se.code) {
            ErrorCode.ERR_URI_INVALID -> "链接或中继格式无效"
            ErrorCode.ERR_TLS_PIN_MISMATCH -> "中继证书不匹配"
            ErrorCode.ERR_TLS_CERT_INVALID -> "中继证书无效或已过期"
            ErrorCode.ERR_AUTH_FAILED -> "中继鉴权失败"
            ErrorCode.ERR_RELAY_UNREACHABLE -> "中继连接失败"
            ErrorCode.ERR_SAS_MISMATCH -> "6 位核验码不匹配，连接已关闭"
            ErrorCode.ERR_ROOM_BURNED -> "房间已失效，请重新发起"
            ErrorCode.ERR_HANDSHAKE_TIMEOUT, ErrorCode.ERR_PIPE_PEER_TIMEOUT -> "等待对端超时"
            ErrorCode.ERR_SPOOL_DISABLED -> "当前中继未启用离线收件箱"
            ErrorCode.ERR_OFFLINE_QUOTA_EXCEEDED, ErrorCode.ERR_DOWNLOAD_LIMIT_EXCEEDED, ErrorCode.ERR_CHUNK_TOO_LARGE ->
                "离线收件箱配额已满"
            ErrorCode.ERR_DEVICE_UNTRUSTED, ErrorCode.ERR_UNAUTHORIZED_TOKEN -> "设备未配对或已失效"
            ErrorCode.ERR_MSG_REPLAY_DETECTED, ErrorCode.ERR_REPLAY_DETECTED -> "同步数据已处理或过期"
            ErrorCode.ERR_RATE_LIMITED -> "请求过于频繁，请稍后再试"
            ErrorCode.ERR_NOT_FOUND -> "房间或同步项不存在或已过期"
            ErrorCode.ERR_CRYPTO_HANDSHAKE_FAILED -> "连接核验失败"
            ErrorCode.ERR_CRYPTO_DECRYPT_FAILED, ErrorCode.ERR_CRYPTO_SIGNATURE_INVALID,
            ErrorCode.ERR_HASH_MISMATCH, ErrorCode.ERR_STREAM_TRUNCATED, ErrorCode.ERR_MANIFEST_INVALID ->
                "数据校验失败"
            ErrorCode.ERR_UNSUPPORTED_VERSION -> "版本不兼容，请升级双端"
            ErrorCode.ERR_CLOCK_SKEW -> "系统时间偏差过大，请校准时间"
            ErrorCode.ERR_CANCELLED -> "已取消"
            else -> redactSecrets(se.message, officialKeyHex).ifBlank { "同步失败" }
        }
    }

    fun extractCleanRelayUri(raw: String?): String {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty()) return ""
        val m = RELAY_URI_RE.find(text)?.value?.trim { it in TRIM_CHARS } ?: return ""
        return if (m.lowercase().startsWith("synctool://relay")) m else ""
    }

    fun extractCleanPairInput(raw: String?): String {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty()) return ""
        val collapsed = if (text.lowercase().startsWith("synctool://")) {
            text.filterNot { it.isWhitespace() }
        } else {
            text
        }
        val m = PAIR_URI_RE.find(collapsed)?.value?.trim { it in TRIM_CHARS }
        if (m != null) {
            return if (m.lowercase().startsWith("synctool://oneshot")) {
                "synctool://pair" + m.substring("synctool://oneshot".length)
            } else {
                m
            }
        }
        return text.trim { it in TRIM_CHARS }
    }

    fun extractEmbeddedRelayAndPurpose(rawInput: String): Pair<RelayProfile?, String?> {
        val clean = extractCleanPairInput(rawInput)
        if (!clean.lowercase().startsWith("synctool://pair")) return null to null
        return try {
            val offer = SyncUri.parsePairUri(clean)
            try {
                val prof = if (offer.endpoint.isNotBlank() && offer.accessKey.length >= 32) {
                    val canon = KeysAndAuth.canonicalRelayOrigin(offer.endpoint)
                    RelayProfile(
                        relayId = KeysAndAuth.deriveRelayId(canon),
                        endpoint = canon,
                        accessKey = offer.accessKey,
                        tlsMode = if (offer.spkiPins.isNotEmpty()) TlsMode.SPKI_PIN else TlsMode.SYSTEM_CA,
                        spkiPins = offer.spkiPins,
                        legacySpkiSha256 = offer.spkiPin,
                    )
                } else {
                    null
                }
                prof to offer.purpose
            } finally {
                offer.zeroSecrets()
            }
        } catch (_: Exception) {
            null to null
        }
    }

    fun buildParcel(bundle: ConfigBoxSyncBundle, localLabel: String): ParcelInput {
        val cleanLabel = localLabel.trim().ifEmpty { defaultDeviceLabel() }.take(36)
        val isV2 = bundle.schemaVersion == 2 && bundle.workspace != null
        val normalized = bundle.copy(
            schemaVersion = if (isV2) 2 else 1,
            sourcePlatform = "android",
            sourceDevice = cleanLabel,
            exportedAt = bundle.exportedAt.ifBlank { Instant.now().toString() }
        )
        val rawJsonBytes = bundleJson.encodeToString(normalized).toByteArray(StandardCharsets.UTF_8)
        val baos = ByteArrayOutputStream()
        GZIPOutputStream(baos).use { gz ->
            gz.write(rawJsonBytes)
        }
        val gzBytes = baos.toByteArray()
        val ws = normalized.workspace
        val (profileCount, names, parcelSchema) = if (isV2 && ws != null) {
            Triple(
                ws.outputs.size,
                ws.outputs.take(6).map { JsonPrimitive(it.name.take(24)) },
                SCHEMA_V2
            )
        } else {
            Triple(
                normalized.profiles.size,
                normalized.profiles.take(6).map { JsonPrimitive(it.meta.name.take(24)) },
                SCHEMA
            )
        }
        val inline = buildJsonObject {
            put("bundleSchemaVersion", JsonPrimitive(normalized.schemaVersion))
            put("exportedAt", JsonPrimitive(normalized.exportedAt))
            put("sourcePlatform", JsonPrimitive("android"))
            put("sourceDevice", JsonPrimitive(cleanLabel))
            put("profileCount", JsonPrimitive(profileCount))
            put("profileNames", JsonArray(names))
            if (isV2 && ws != null) {
                put("nodeCount", JsonPrimitive(ws.nodes.size))
                put("templateCount", JsonPrimitive(ws.templates.size))
                put("outputCount", JsonPrimitive(ws.outputs.size))
            }
        }
        val blob = BlobInput.fromBytes(
            bytes = gzBytes,
            name = BLOB_NAME,
            role = ROLE_BUNDLE,
            mime = "application/gzip",
            encoding = "gzip",
        )
        return ParcelInput(
            appId = APP_ID,
            schema = parcelSchema,
            inlinePayload = inline,
            blobs = listOf(blob),
        )
    }

    fun extractManifestSummary(manifest: Manifest): ManifestSummaryUi {
        val inline = manifest.inlinePayload
        val schemaVer = inline?.get("bundleSchemaVersion")?.jsonPrimitive?.intOrNull ?: 1
        val count = inline?.get("profileCount")?.jsonPrimitive?.intOrNull ?: 0
        val names = runCatching {
            inline?.get("profileNames")?.jsonArray
                ?.mapNotNull { it.jsonPrimitive.contentOrNull?.trim()?.takeIf(String::isNotEmpty) }
                .orEmpty()
        }.getOrDefault(emptyList())
        val nodes = inline?.get("nodeCount")?.jsonPrimitive?.intOrNull ?: 0
        val templates = inline?.get("templateCount")?.jsonPrimitive?.intOrNull ?: 0
        val outputs = inline?.get("outputCount")?.jsonPrimitive?.intOrNull ?: 0
        return ManifestSummaryUi(
            bundleSchemaVersion = schemaVer,
            profileCount = count,
            profileNames = names,
            nodeCount = nodes,
            templateCount = templates,
            outputCount = outputs
        )
    }

    fun decodeReceivedParcel(parcel: ReceivedParcel): ConfigBoxSyncBundle {
        try {
            if (parcel.manifest.appId != APP_ID) {
                throw SyncError(ErrorCode.ERR_MANIFEST_INVALID, rawMessage = "应用标识不匹配")
            }
            if (parcel.manifest.schema != SCHEMA && parcel.manifest.schema != SCHEMA_V2) {
                throw SyncError(ErrorCode.ERR_MANIFEST_INVALID, rawMessage = "同步数据格式不兼容")
            }
            val targetBlob = parcel.blobs.firstOrNull { it.descriptor.role == ROLE_BUNDLE }
                ?: parcel.blobs.firstOrNull()
                ?: throw SyncError(ErrorCode.ERR_MANIFEST_INVALID, rawMessage = "同步数据包为空")

            val rawCompressed = targetBlob.readBytesVerified(MAX_DECOMPRESSED_BYTES)
            val jsonBytes = if (targetBlob.descriptor.encoding == "gzip" || targetBlob.descriptor.name.endsWith(".gz")) {
                GZIPInputStream(ByteArrayInputStream(rawCompressed)).use { gzis ->
                    val out = ByteArrayOutputStream()
                    val buf = ByteArray(16 * 1024)
                    var total = 0
                    while (true) {
                        val n = gzis.read(buf)
                        if (n < 0) break
                        total += n
                        if (total > MAX_DECOMPRESSED_BYTES) {
                            throw SyncError(ErrorCode.ERR_MANIFEST_INVALID, rawMessage = "同步数据超出大小限制")
                        }
                        out.write(buf, 0, n)
                    }
                    out.toByteArray()
                }
            } else {
                rawCompressed
            }
            val decoded = bundleJson.decodeFromString<ConfigBoxSyncBundle>(String(jsonBytes, StandardCharsets.UTF_8))
            val ws = decoded.workspace
            val hasV2Content = decoded.schemaVersion == 2 && ws != null &&
                (ws.nodes.isNotEmpty() || ws.templates.isNotEmpty() || ws.outputs.isNotEmpty() || decoded.profiles.isNotEmpty())
            val hasV1Content = decoded.profiles.isNotEmpty()
            if (decoded.schemaVersion !in 1..2 || (!hasV2Content && !hasV1Content)) {
                throw SyncError(ErrorCode.ERR_UNSUPPORTED_VERSION, rawMessage = "同步配置为空或版本不兼容")
            }
            val fallbackDev = decoded.sourceDevice.ifBlank { parcel.manifest.sender.label }
            val fallbackPlat = decoded.sourcePlatform.ifBlank { parcel.manifest.sender.platform.orEmpty() }
            return decoded.copy(sourceDevice = fallbackDev, sourcePlatform = fallbackPlat)
        } finally {
            parcel.blobs.forEach { runCatching { it.safeFile.delete() } }
        }
    }
}

class ConfigBoxSyncManager(
    private val syncDir: File,
    private val onExportBundle: suspend (scope: String) -> ConfigBoxSyncBundle,
    private val onImportBundle: suspend (bundle: ConfigBoxSyncBundle, mode: String) -> SyncImportSummaryUi,
    private val onToast: (msg: String, isError: Boolean) -> Unit,
) : Closeable {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    val keyStore = ConfigBoxKeyStore(syncDir)
    private val clientMutex = Mutex()

    @Volatile
    private var activeClient: SyncClient? = null
    @Volatile
    private var activeCacheKey: String = ""

    private var watchJob: Job? = null
    private var flowJob: Job? = null
    private var sasInputDeferred: CompletableDeferred<String>? = null
    private var sasConfirmDeferred: CompletableDeferred<Boolean>? = null

    private val stagedPreviews = LinkedHashMap<String, ConfigBoxSyncBundle>()

    private val _state = MutableStateFlow(SyncUiSnapshot())
    val state: StateFlow<SyncUiSnapshot> = _state.asStateFlow()

    init {
        scope.launch {
            if (keyStore.getLocalLabel().isNullOrBlank()) {
                keyStore.setLocalLabel(ConfigBoxRelayCodec.defaultDeviceLabel())
            }
            refreshOverview()
            refreshInbox()
            val disk = keyStore.loadRelaySettings()
            val unlocked = ConfigBoxRelayCodec.unsealOfficialRelayWithKeyHex(disk.officialKeyHex).isNotBlank()
            val hasCustom = disk.mode == "custom" && disk.customRelayUri.isNotBlank()
            if (unlocked || hasCustom) {
                testRelay()
            }
        }
    }

    private suspend fun resolveActiveRelayProfile(): Pair<RelayProfile, SyncRelayUiStatus> {
        val disk = keyStore.loadRelaySettings()
        val unlockedUri = ConfigBoxRelayCodec.unsealOfficialRelayWithKeyHex(disk.officialKeyHex)
        val unlocked = unlockedUri.isNotBlank()
        val ui = SyncRelayUiStatus(
            mode = disk.mode,
            hasCustom = disk.customRelayUri.isNotBlank(),
            officialUnlocked = unlocked
        )
        if (disk.mode == "custom" && disk.customRelayUri.isNotBlank()) {
            return SyncUri.parseRelayUri(disk.customRelayUri) to ui
        }
        val activeDefaultUri = if (unlocked) unlockedUri else ConfigBoxRelayCodec.LOCKED_PLACEHOLDER_URI
        return SyncUri.parseRelayUri(activeDefaultUri).copy(isDefault = true) to ui.copy(mode = "default")
    }

    private suspend fun getOrCreateClient(): Pair<SyncClient, String> = clientMutex.withLock {
        val (prof, ui) = resolveActiveRelayProfile()
        val label = keyStore.getLocalLabel()?.ifBlank { null } ?: ConfigBoxRelayCodec.defaultDeviceLabel()
        val cacheKey = "${ui.mode}|${prof.endpoint}|${prof.accessKey}|${prof.resolvedPins.joinToString(",")}|$label"
        val existing = activeClient
        if (existing != null && activeCacheKey == cacheKey) {
            return@withLock existing to ui.mode
        }
        runCatching { existing?.close() }
        val tmpDir = File(syncDir, "tmp").apply { mkdirs() }
        val fresh = SyncClient(
            SyncClientConfig(
                relay = prof,
                keyStore = keyStore,
                appId = ConfigBoxRelayCodec.APP_ID,
                deviceLabel = label,
                platform = "android",
                tempDir = tmpDir,
            )
        )
        activeClient = fresh
        activeCacheKey = cacheKey
        fresh to ui.mode
    }

    private suspend fun evictClient() = clientMutex.withLock {
        val old = activeClient
        activeClient = null
        activeCacheKey = ""
        runCatching { old?.close() }
    }

    suspend fun refreshOverview() {
        val disk = keyStore.loadRelaySettings()
        val label = keyStore.getLocalLabel()?.ifBlank { null } ?: ConfigBoxRelayCodec.defaultDeviceLabel()
        val devId = runCatching { getOrCreateClient().first.getIdentity().deviceId }.getOrDefault("")
        val devices = keyStore.listDevices()
            .sortedByDescending { it.pairedAt }
            .map {
                SyncPairedDeviceUi(
                    deviceId = it.deviceId,
                    label = it.label.ifBlank { it.deviceId.take(8) },
                    platform = it.platform,
                    pairedAt = it.pairedAt,
                )
            }
        val unlocked = ConfigBoxRelayCodec.unsealOfficialRelayWithKeyHex(disk.officialKeyHex).isNotBlank()
        val uiRelay = SyncRelayUiStatus(
            mode = disk.mode,
            hasCustom = disk.customRelayUri.isNotBlank(),
            officialUnlocked = unlocked
        )
        _state.update { prev ->
            val defaultText = when {
                uiRelay.mode == "custom" && uiRelay.hasCustom -> "自定义中继"
                uiRelay.officialUnlocked -> "官方默认中继"
                else -> "未配置中继"
            }
            prev.copy(
                relay = uiRelay,
                localDeviceId = devId,
                localDeviceLabel = label,
                pairedDevices = devices,
                pingText = if (prev.pingOk == null) defaultText else prev.pingText,
            )
        }
    }

    suspend fun refreshInbox() {
        val disk = keyStore.loadRelaySettings()
        val unlocked = ConfigBoxRelayCodec.unsealOfficialRelayWithKeyHex(disk.officialKeyHex).isNotBlank()
        if (disk.mode != "custom" && !unlocked) {
            _state.update { it.copy(inboxItems = emptyList(), loadingInbox = false) }
            return
        }
        _state.update { it.copy(loadingInbox = true) }
        try {
            val (cli, _) = getOrCreateClient()
            runCatching { cli.syncMailbox() }
            val previews = cli.listInbox(ConfigBoxRelayCodec.APP_ID)
            val items = previews.map { pv ->
                val summary = ConfigBoxRelayCodec.extractManifestSummary(pv.manifest)
                val card = keyStore.getDevice(pv.manifest.sender.deviceId)
                SyncInboxItemUi(
                    itemId = pv.itemId,
                    msgId = pv.manifest.msgId,
                    senderDeviceId = pv.manifest.sender.deviceId,
                    senderLabel = card?.label?.takeIf(String::isNotBlank) ?: pv.manifest.sender.label,
                    senderPlatform = card?.platform?.takeIf(String::isNotBlank) ?: pv.manifest.sender.platform.orEmpty(),
                    createdAt = pv.createdAt,
                    expiresAt = pv.expiresAt,
                    totalBytes = pv.totalBytes,
                    profileCount = summary.profileCount.coerceAtLeast(1),
                    profileNames = summary.profileNames,
                    bundleSchemaVersion = summary.bundleSchemaVersion,
                    nodeCount = summary.nodeCount,
                    templateCount = summary.templateCount,
                    outputCount = summary.outputCount
                )
            }
            _state.update { it.copy(inboxItems = items) }
        } catch (_: Exception) {
            // Silent when offline on background refresh
        } finally {
            _state.update { it.copy(loadingInbox = false) }
        }
    }

    fun startWatchingInbox() {
        if (watchJob?.isActive == true) return
        watchJob = scope.launch {
            runCatching {
                val disk = keyStore.loadRelaySettings()
                val unlocked = ConfigBoxRelayCodec.unsealOfficialRelayWithKeyHex(disk.officialKeyHex).isNotBlank()
                if (disk.mode != "custom" && !unlocked) return@launch
                val (cli, _) = getOrCreateClient()
                runCatching { cli.syncMailbox() }
                cli.watchInbox { _ ->
                    refreshInbox()
                }
            }
        }
    }

    fun stopWatchingInbox() {
        watchJob?.cancel()
        watchJob = null
    }

    fun setRelayMode(mode: String, customUriRaw: String = "") {
        scope.launch {
            try {
                val cur = keyStore.loadRelaySettings()
                val targetMode = mode.trim().lowercase()
                val next = if (targetMode == "custom") {
                    val clean = ConfigBoxRelayCodec.extractCleanRelayUri(customUriRaw)
                        .ifEmpty { if (customUriRaw.isBlank()) cur.customRelayUri else "" }
                    if (clean.isEmpty()) {
                        onToast("请粘贴完整的 synctool://relay 链接", true)
                        return@launch
                    }
                    SyncUri.parseRelayUri(clean)
                    cur.copy(mode = "custom", customRelayUri = clean)
                } else {
                    cur.copy(mode = "default")
                }
                keyStore.saveRelaySettings(next)
                stopWatchingInbox()
                evictClient()
                _state.update {
                    it.copy(
                        pingOk = null,
                        pingText = if (next.mode == "custom") "自定义中继" else "官方默认中继",
                        inboxItems = emptyList(),
                    )
                }
                refreshOverview()
                refreshInbox()
                startWatchingInbox()
                testRelay()
                onToast(if (next.mode == "custom") "已切换至自定义中继" else "已切换至官方默认中继", false)
            } catch (t: Throwable) {
                onToast(ConfigBoxRelayCodec.formatFriendlyError(t), true)
            }
        }
    }

    fun unlockOfficialRelay(code: String, onResult: (Boolean) -> Unit = {}) {
        scope.launch {
            val keyHex = ConfigBoxRelayCodec.verifyOfficialUnlockCode(code)
            if (keyHex == null) {
                onToast("验证失败", true)
                withContext(Dispatchers.Main) { onResult(false) }
                return@launch
            }
            try {
                val cur = keyStore.loadRelaySettings()
                keyStore.saveRelaySettings(cur.copy(mode = "default", officialKeyHex = keyHex))
                stopWatchingInbox()
                evictClient()
                _state.update {
                    it.copy(
                        pingOk = null,
                        pingText = "官方默认中继",
                        inboxItems = emptyList(),
                    )
                }
                refreshOverview()
                refreshInbox()
                startWatchingInbox()
                testRelay()
                onToast("已启用官方默认中继", false)
                withContext(Dispatchers.Main) { onResult(true) }
            } catch (t: Throwable) {
                onToast(ConfigBoxRelayCodec.formatFriendlyError(t), true)
                withContext(Dispatchers.Main) { onResult(false) }
            }
        }
    }

    fun setDeviceLabel(newLabel: String) {
        val clean = newLabel.trim().take(36)
        if (clean.isEmpty()) {
            onToast("设备名称不能为空", true)
            return
        }
        scope.launch {
            keyStore.setLocalLabel(clean)
            evictClient()
            refreshOverview()
            onToast("设备名称已保存", false)
        }
    }

    fun testRelay(draftUriRaw: String = "") {
        scope.launch {
            val draft = draftUriRaw.trim()
            if (draft.isEmpty()) {
                val disk = keyStore.loadRelaySettings()
                val unlocked = ConfigBoxRelayCodec.unsealOfficialRelayWithKeyHex(disk.officialKeyHex).isNotBlank()
                val hasCustom = disk.mode == "custom" && disk.customRelayUri.isNotBlank()
                if (!unlocked && !hasCustom) {
                    _state.update { it.copy(testingPing = false, pingOk = null, pingText = "未配置中继") }
                    return@launch
                }
            }
            _state.update { it.copy(testingPing = true, pingText = "测试中...") }
            try {
                val rtt = if (draft.isNotEmpty()) {
                    val clean = ConfigBoxRelayCodec.extractCleanRelayUri(draft)
                    if (clean.isEmpty()) throw SyncError(ErrorCode.ERR_URI_INVALID, rawMessage = "invalid relay uri")
                    SyncClient(
                        relayUri = clean,
                        appId = ConfigBoxRelayCodec.APP_ID,
                        platform = "android",
                    ).use { ephem ->
                        ephem.ping().rttMs.coerceAtLeast(1L)
                    }
                } else {
                    val (cli, _) = getOrCreateClient()
                    val ms = cli.ping().rttMs.coerceAtLeast(1L)
                    runCatching { cli.syncMailbox() }
                    ms
                }
                _state.update {
                    it.copy(
                        testingPing = false,
                        pingOk = true,
                        pingText = "已连通 ${rtt}ms",
                    )
                }
            } catch (t: Throwable) {
                val msg = ConfigBoxRelayCodec.formatFriendlyError(t)
                _state.update {
                    it.copy(
                        testingPing = false,
                        pingOk = false,
                        pingText = msg,
                    )
                }
            }
        }
    }

    fun clearLastImportSummary() {
        _state.update { it.copy(lastImportSummary = null) }
    }

    fun cancelActiveFlow() {
        flowJob?.cancel()
        flowJob = null
        sasInputDeferred?.cancel()
        sasInputDeferred = null
        sasConfirmDeferred?.cancel()
        sasConfirmDeferred = null
        val prevPreviewId = _state.value.flow.preview?.previewId
        if (!prevPreviewId.isNullOrEmpty()) {
            synchronized(stagedPreviews) { stagedPreviews.remove(prevPreviewId) }
        }
        _state.update { it.copy(flow = SyncFlowUiState()) }
    }

    fun submitSasInput(code: String) {
        val clean = code.trim()
        if (clean.length != 6) {
            onToast("请输入 6 位数字核验码", true)
            return
        }
        sasInputDeferred?.complete(clean)
    }

    fun confirmSas(approved: Boolean) {
        sasConfirmDeferred?.complete(approved)
    }

    private suspend fun awaitInitiatorSas(sessionId: String): String {
        val def = CompletableDeferred<String>()
        sasInputDeferred = def
        _state.update { cur ->
            if (cur.flow.sessionId != sessionId) cur
            else cur.copy(flow = cur.flow.copy(state = "awaiting_sas_input", message = "请输入对端 6 位核验码"))
        }
        return try {
            def.await()
        } finally {
            if (sasInputDeferred === def) sasInputDeferred = null
            _state.update { cur ->
                if (cur.flow.sessionId != sessionId) cur
                else cur.copy(flow = cur.flow.copy(state = "transferring", message = ""))
            }
        }
    }

    private suspend fun awaitResponderSasConfirm(sessionId: String, sas: String): Boolean {
        val def = CompletableDeferred<Boolean>()
        sasConfirmDeferred = def
        _state.update { cur ->
            if (cur.flow.sessionId != sessionId) cur
            else cur.copy(
                flow = cur.flow.copy(
                    mode = Handshake.MODE_COMMIT_SAS,
                    state = "awaiting_sas_confirm",
                    sasCode = sas,
                    message = "请核对 6 位核验码",
                )
            )
        }
        return try {
            def.await()
        } finally {
            if (sasConfirmDeferred === def) sasConfirmDeferred = null
            _state.update { cur ->
                if (cur.flow.sessionId != sessionId) cur
                else cur.copy(flow = cur.flow.copy(state = "transferring", message = ""))
            }
        }
    }

    fun startOneshotSend(mode: Int, includeRelay: Boolean, syncScope: String) {
        cancelActiveFlow()
        val sid = UUID.randomUUID().toString().take(12)
        _state.update {
            it.copy(
                flow = SyncFlowUiState(
                    sessionId = sid,
                    purpose = "oneshot",
                    role = "initiator",
                    mode = mode,
                    state = "starting",
                )
            )
        }
        flowJob = scope.launch {
            try {
                val (cli, relayMode) = getOrCreateClient()
                val label = keyStore.getLocalLabel()?.ifBlank { null } ?: ConfigBoxRelayCodec.defaultDeviceLabel()
                val bundle = onExportBundle(syncScope)
                val parcel = ConfigBoxRelayCodec.buildParcel(bundle, label)
                cli.startOneShotSend(
                    parcel = parcel,
                    options = PairOptions(
                        mode = mode,
                        label = label,
                        includeRelay = includeRelay && relayMode == "custom",
                        ttlSec = 300,
                        onOfferReady = { offer ->
                            _state.update { cur ->
                                if (cur.flow.sessionId != sid) cur
                                else cur.copy(
                                    flow = cur.flow.copy(
                                        state = "waiting_peer",
                                        pairUri = offer.pairUri,
                                        roomCode = offer.displayCode,
                                        expiresAtEpochSec = offer.expiresAt,
                                    )
                                )
                            }
                        },
                        onSASInput = { awaitInitiatorSas(sid) },
                    )
                )
                _state.update { cur ->
                    if (cur.flow.sessionId != sid) cur
                    else cur.copy(flow = cur.flow.copy(state = "completed", message = "发送完成"))
                }
                onToast("发送完成", false)
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                val msg = ConfigBoxRelayCodec.formatFriendlyError(t)
                _state.update { cur ->
                    if (cur.flow.sessionId != sid) cur
                    else cur.copy(flow = cur.flow.copy(state = "error", message = msg))
                }
            }
        }
    }

    fun startPairCreate(mode: Int, includeRelay: Boolean) {
        cancelActiveFlow()
        val sid = UUID.randomUUID().toString().take(12)
        _state.update {
            it.copy(
                flow = SyncFlowUiState(
                    sessionId = sid,
                    purpose = "pair",
                    role = "initiator",
                    mode = mode,
                    state = "starting",
                )
            )
        }
        flowJob = scope.launch {
            try {
                val (cli, relayMode) = getOrCreateClient()
                runCatching { cli.syncMailbox() }
                val label = keyStore.getLocalLabel()?.ifBlank { null } ?: ConfigBoxRelayCodec.defaultDeviceLabel()
                val card = cli.startDeviceBind(
                    PairOptions(
                        mode = mode,
                        label = label,
                        includeRelay = includeRelay && relayMode == "custom",
                        ttlSec = 300,
                        onOfferReady = { offer ->
                            _state.update { cur ->
                                if (cur.flow.sessionId != sid) cur
                                else cur.copy(
                                    flow = cur.flow.copy(
                                        state = "waiting_peer",
                                        pairUri = offer.pairUri,
                                        roomCode = offer.displayCode,
                                        expiresAtEpochSec = offer.expiresAt,
                                    )
                                )
                            }
                        },
                        onSASInput = { awaitInitiatorSas(sid) },
                    )
                )
                refreshOverview()
                _state.update { cur ->
                    if (cur.flow.sessionId != sid) cur
                    else cur.copy(flow = cur.flow.copy(state = "completed", message = "已配对 ${card.label}"))
                }
                onToast("配对完成", false)
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                val msg = ConfigBoxRelayCodec.formatFriendlyError(t)
                _state.update { cur ->
                    if (cur.flow.sessionId != sid) cur
                    else cur.copy(flow = cur.flow.copy(state = "error", message = msg))
                }
            }
        }
    }

    fun startSmartAccept(rawInput: String, preferPair: Boolean = false) {
        val clean = ConfigBoxRelayCodec.extractCleanPairInput(rawInput)
        if (clean.isEmpty()) {
            onToast("请输入 8 位房间码、粘贴链接或扫码", true)
            return
        }
        if (!clean.lowercase().startsWith("synctool://")) {
            val validRoom = runCatching { Crockford.normalizeRoomId(clean) }.isSuccess
            if (!validRoom) {
                onToast("房间码格式无效", true)
                return
            }
        }

        val (embeddedRelay, purpose) = ConfigBoxRelayCodec.extractEmbeddedRelayAndPurpose(clean)
        val isPair = when (purpose) {
            Handshake.PURPOSE_PAIR -> true
            Handshake.PURPOSE_ONESHOT, Handshake.PURPOSE_DIRECT -> false
            else -> preferPair
        }

        cancelActiveFlow()
        val sid = UUID.randomUUID().toString().take(12)
        _state.update {
            it.copy(
                flow = SyncFlowUiState(
                    sessionId = sid,
                    purpose = if (isPair) "pair" else "receive",
                    role = "responder",
                    mode = 0,
                    state = "waiting_peer",
                )
            )
        }

        flowJob = scope.launch {
            var ephemClient: SyncClient? = null
            try {
                val label = keyStore.getLocalLabel()?.ifBlank { null } ?: ConfigBoxRelayCodec.defaultDeviceLabel()
                val cli = if (embeddedRelay != null) {
                    SyncClient(
                        SyncClientConfig(
                            relay = embeddedRelay,
                            keyStore = keyStore,
                            appId = ConfigBoxRelayCodec.APP_ID,
                            deviceLabel = label,
                            platform = "android",
                            tempDir = File(syncDir, "tmp-ephem").apply { mkdirs() },
                        )
                    ).also { ephemClient = it }
                } else {
                    getOrCreateClient().first
                }

                if (isPair) {
                    runCatching { cli.syncMailbox() }
                    val card: DeviceCard = cli.acceptDeviceBind(
                        pairInput = clean,
                        options = PairOptions(
                            label = label,
                            onSASConfirm = { sas -> awaitResponderSasConfirm(sid, sas) },
                        )
                    )
                    if (embeddedRelay != null) {
                        val encOrigin = URLEncoder.encode(embeddedRelay.endpoint, "UTF-8")
                        val pinPart = if (embeddedRelay.resolvedPins.isNotEmpty()) {
                            "&pin=${embeddedRelay.resolvedPins.joinToString(",")}"
                        } else {
                            ""
                        }
                        val savedUri = "synctool://relay?v=1&u=$encOrigin$pinPart#k=${embeddedRelay.accessKey}"
                        val curSettings = keyStore.loadRelaySettings()
                        keyStore.saveRelaySettings(curSettings.copy(mode = "custom", customRelayUri = savedUri))
                        evictClient()
                    }
                    refreshOverview()
                    _state.update { cur ->
                        if (cur.flow.sessionId != sid) cur
                        else cur.copy(flow = cur.flow.copy(state = "completed", message = "已配对 ${card.label}"))
                    }
                    onToast("配对完成", false)
                } else {
                    var stagedPreview: SyncReceivePreviewUi? = null
                    cli.receiveFromRoom(
                        pairInput = clean,
                        options = ReceiveOptions(
                            appId = ConfigBoxRelayCodec.APP_ID,
                            onSASConfirm = { sas -> awaitResponderSasConfirm(sid, sas) },
                        ),
                        handler = { parcel ->
                            val bundle = ConfigBoxRelayCodec.decodeReceivedParcel(parcel)
                            val pid = UUID.randomUUID().toString().take(12)
                            synchronized(stagedPreviews) {
                                if (stagedPreviews.size >= 12) {
                                    val eldest = stagedPreviews.keys.first()
                                    stagedPreviews.remove(eldest)
                                }
                                stagedPreviews[pid] = bundle
                            }
                            val ws = bundle.workspace
                            stagedPreview = if (bundle.schemaVersion == 2 && ws != null) {
                                SyncReceivePreviewUi(
                                    previewId = pid,
                                    sourceDevice = bundle.sourceDevice.ifBlank { "远端设备" },
                                    sourcePlatform = bundle.sourcePlatform,
                                    profileCount = ws.outputs.size,
                                    profileNames = ws.outputs.map { it.name },
                                    bundleSchemaVersion = 2,
                                    nodeCount = ws.nodes.size,
                                    templateCount = ws.templates.size,
                                    outputCount = ws.outputs.size,
                                )
                            } else {
                                SyncReceivePreviewUi(
                                    previewId = pid,
                                    sourceDevice = bundle.sourceDevice.ifBlank { "远端设备" },
                                    sourcePlatform = bundle.sourcePlatform,
                                    profileCount = bundle.profiles.size,
                                    profileNames = bundle.profiles.map { it.meta.name },
                                    bundleSchemaVersion = 1,
                                )
                            }
                        }
                    )
                    _state.update { cur ->
                        if (cur.flow.sessionId != sid) cur
                        else cur.copy(
                            flow = cur.flow.copy(
                                state = "ready_preview",
                                preview = stagedPreview,
                                message = "接收就绪",
                            )
                        )
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                val msg = ConfigBoxRelayCodec.formatFriendlyError(t)
                _state.update { cur ->
                    if (cur.flow.sessionId != sid) cur
                    else cur.copy(flow = cur.flow.copy(state = "error", message = msg))
                }
            } finally {
                runCatching { ephemClient?.close() }
            }
        }
    }

    fun applyStagedPreview(previewId: String, importMode: String) {
        val bundle = synchronized(stagedPreviews) { stagedPreviews.remove(previewId) }
        if (bundle == null) {
            onToast("接收缓存已失效", true)
            cancelActiveFlow()
            return
        }
        scope.launch {
            try {
                val sum = onImportBundle(bundle, importMode)
                _state.update {
                    it.copy(
                        flow = SyncFlowUiState(),
                        lastImportSummary = sum,
                    )
                }
                onToast(if (importMode == "overwrite") "已覆盖配置" else "已合并配置", false)
            } catch (t: Throwable) {
                onToast(ConfigBoxRelayCodec.formatFriendlyError(t), true)
            }
        }
    }

    fun pushToDevice(device: SyncPairedDeviceUi, syncScope: String) {
        scope.launch {
            try {
                val (cli, relayMode) = getOrCreateClient()
                val label = keyStore.getLocalLabel()?.ifBlank { null } ?: ConfigBoxRelayCodec.defaultDeviceLabel()
                val bundle = onExportBundle(syncScope)
                val parcel = ConfigBoxRelayCodec.buildParcel(bundle, label)
                try {
                    cli.sendToDevice(
                        targetDeviceId = device.deviceId,
                        parcel = parcel,
                        options = SendOptions(deliveryMode = DeliveryMode.AUTO),
                    )
                    onToast("已推送至 ${device.label}", false)
                } catch (se: SyncError) {
                    if (se.code == ErrorCode.ERR_SPOOL_DISABLED || se.code == ErrorCode.ERR_OFFLINE_QUOTA_EXCEEDED) {
                        startDirectPipePush(cli, relayMode, device, parcel)
                    } else {
                        throw se
                    }
                }
            } catch (t: Throwable) {
                onToast(ConfigBoxRelayCodec.formatFriendlyError(t), true)
            }
        }
    }

    private fun startDirectPipePush(
        cli: SyncClient,
        relayMode: String,
        device: SyncPairedDeviceUi,
        parcel: ParcelInput,
    ) {
        cancelActiveFlow()
        val sid = UUID.randomUUID().toString().take(12)
        _state.update {
            it.copy(
                flow = SyncFlowUiState(
                    sessionId = sid,
                    purpose = "direct",
                    role = "initiator",
                    mode = 0,
                    state = "starting",
                )
            )
        }
        flowJob = scope.launch {
            try {
                cli.sendToDevice(
                    targetDeviceId = device.deviceId,
                    parcel = parcel,
                    options = SendOptions(
                        deliveryMode = DeliveryMode.PIPE,
                        ttlSec = 300,
                        includeRelay = relayMode == "custom",
                        onOfferReady = { offer ->
                            _state.update { cur ->
                                if (cur.flow.sessionId != sid) cur
                                else cur.copy(
                                    flow = cur.flow.copy(
                                        state = "waiting_peer",
                                        pairUri = offer.pairUri,
                                        roomCode = offer.displayCode,
                                        expiresAtEpochSec = offer.expiresAt,
                                    )
                                )
                            }
                        }
                    )
                )
                _state.update { cur ->
                    if (cur.flow.sessionId != sid) cur
                    else cur.copy(flow = cur.flow.copy(state = "completed", message = "发送完成"))
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                val msg = ConfigBoxRelayCodec.formatFriendlyError(t)
                _state.update { cur ->
                    if (cur.flow.sessionId != sid) cur
                    else cur.copy(flow = cur.flow.copy(state = "error", message = msg))
                }
            }
        }
    }

    fun applyInboxItem(itemId: String, importMode: String) {
        scope.launch {
            try {
                val (cli, _) = getOrCreateClient()
                val parcel = cli.fetchParcel(
                    itemId = itemId,
                    appId = ConfigBoxRelayCodec.APP_ID,
                    autoAck = false,
                )
                val bundle = ConfigBoxRelayCodec.decodeReceivedParcel(parcel)
                val sum = onImportBundle(bundle, importMode)
                runCatching { cli.ackItem(itemId) }
                _state.update { it.copy(lastImportSummary = sum) }
                refreshInbox()
                onToast(if (importMode == "overwrite") "已覆盖配置" else "已合并配置", false)
            } catch (t: Throwable) {
                onToast(ConfigBoxRelayCodec.formatFriendlyError(t), true)
            }
        }
    }

    fun dismissInboxItem(itemId: String) {
        scope.launch {
            try {
                val (cli, _) = getOrCreateClient()
                cli.ackItem(itemId)
                refreshInbox()
                onToast("已删除", false)
            } catch (t: Throwable) {
                onToast(ConfigBoxRelayCodec.formatFriendlyError(t), true)
            }
        }
    }

    fun revokeDevice(device: SyncPairedDeviceUi) {
        scope.launch {
            try {
                val (cli, _) = getOrCreateClient()
                runCatching { cli.revokeDevice(device.deviceId) }
                    .onFailure { keyStore.deleteDevice(device.deviceId) }
                refreshOverview()
                onToast("已移除 ${device.label}", false)
            } catch (t: Throwable) {
                onToast(ConfigBoxRelayCodec.formatFriendlyError(t), true)
            }
        }
    }

    override fun close() {
        stopWatchingInbox()
        cancelActiveFlow()
        scope.cancel()
        val old = activeClient
        activeClient = null
        runCatching { old?.close() }
    }
}
