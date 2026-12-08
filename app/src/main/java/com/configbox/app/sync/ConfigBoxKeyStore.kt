package com.configbox.app.sync

import com.yellowdking.synctool.crypto.KeysAndAuth
import com.yellowdking.synctool.envelope.CachedManifestEntry
import com.yellowdking.synctool.envelope.DEFAULT_SEEN_MSG_MAX_ENTRIES
import com.yellowdking.synctool.envelope.DEFAULT_SEEN_MSG_MIN_ENTRIES
import com.yellowdking.synctool.envelope.DEFAULT_SEEN_MSG_RETENTION_DAYS
import com.yellowdking.synctool.envelope.DeviceCard
import com.yellowdking.synctool.envelope.KeyStore
import com.yellowdking.synctool.envelope.LocalMetaCacheCodec
import com.yellowdking.synctool.envelope.RelayProfile
import com.yellowdking.synctool.envelope.SeenMsgEntry
import com.yellowdking.synctool.envelope.TransferCheckpoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

@Serializable
data class DiskRelaySettings(
    val mode: String = "default", // "default" | "custom"
    val customRelayUri: String = "",
    val officialKeyHex: String = ""
)

@Serializable
private data class DiskKeyStoreState(
    val version: Int = 1,
    val masterSeedB64u: String = "",
    val localLabel: String = "",
    val replayWatermarkTs: Long = 0L,
    val pendingTokenDeletes: List<String> = emptyList(),
    val relays: Map<String, RelayProfile> = emptyMap(),
    val devices: Map<String, DeviceCard> = emptyMap(),
    val seenMsgs: Map<String, SeenMsgEntry> = emptyMap(),
    val sealedManifests: Map<String, String> = emptyMap(),
    val sealedCheckpoints: Map<String, String> = emptyMap()
)

class ConfigBoxKeyStore(private val syncDir: File) : KeyStore {

    init {
        syncDir.mkdirs()
    }

    private val mutex = Mutex()
    private val keyStoreFile = File(syncDir, "keystore.json")
    private val relaySettingsFile = File(syncDir, "relay_settings.json")

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = true
    }

    private var cachedState: DiskKeyStoreState? = null
    private var cachedLocalMetaKey: ByteArray? = null

    private fun readStateLocked(): DiskKeyStoreState {
        cachedState?.let { return it }
        val loaded = if (keyStoreFile.exists()) {
            runCatching { json.decodeFromString<DiskKeyStoreState>(keyStoreFile.readText()) }
                .getOrDefault(DiskKeyStoreState())
        } else {
            DiskKeyStoreState()
        }
        cachedState = loaded
        return loaded
    }

    private fun saveStateLocked(next: DiskKeyStoreState) {
        cachedState = next
        writeAtomic(keyStoreFile, json.encodeToString(next))
    }

    private fun writeAtomic(target: File, content: String) {
        target.parentFile?.mkdirs()
        val tmp = File(target.parentFile, "${target.name}.tmp")
        tmp.writeText(content, Charsets.UTF_8)
        if (!tmp.renameTo(target)) {
            tmp.copyTo(target, overwrite = true)
            tmp.delete()
        }
    }

    private fun ensureSeedAndMetaLocked(): Pair<ByteArray, ByteArray> {
        var st = readStateLocked()
        val seed = if (st.masterSeedB64u.isNotBlank()) {
            runCatching { KeysAndAuth.b64uDecode(st.masterSeedB64u) }
                .getOrNull()
                ?.takeIf { it.size == KeysAndAuth.MASTER_SEED_SIZE }
        } else {
            null
        } ?: run {
            val fresh = KeysAndAuth.randomBytes(KeysAndAuth.MASTER_SEED_SIZE)
            st = st.copy(masterSeedB64u = KeysAndAuth.b64uEncode(fresh))
            saveStateLocked(st)
            fresh
        }

        val meta = cachedLocalMetaKey ?: run {
            val dk = KeysAndAuth.deriveDeviceKeys(seed)
            val m = dk.localMetaKey.copyOf()
            dk.zero()
            cachedLocalMetaKey = m
            m
        }
        return seed to meta
    }

    suspend fun loadRelaySettings(): DiskRelaySettings = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (!relaySettingsFile.exists()) {
                return@withLock DiskRelaySettings(mode = "default")
            }
            val parsed = runCatching {
                json.decodeFromString<DiskRelaySettings>(relaySettingsFile.readText())
            }.getOrDefault(DiskRelaySettings())
            val mode = if (parsed.mode.lowercase() == "custom" && parsed.customRelayUri.isNotBlank()) {
                "custom"
            } else {
                "default"
            }
            parsed.copy(
                mode = mode,
                customRelayUri = parsed.customRelayUri.trim(),
                officialKeyHex = parsed.officialKeyHex.trim()
            )
        }
    }

    suspend fun saveRelaySettings(settings: DiskRelaySettings) = withContext(Dispatchers.IO) {
        mutex.withLock {
            writeAtomic(relaySettingsFile, json.encodeToString(settings))
        }
    }

    override suspend fun loadOrCreateMasterSeed(): ByteArray = withContext(Dispatchers.IO) {
        mutex.withLock {
            val (seed, _) = ensureSeedAndMetaLocked()
            seed
        }
    }

    override suspend fun getLocalLabel(): String? = withContext(Dispatchers.IO) {
        mutex.withLock {
            readStateLocked().localLabel.takeIf { it.isNotBlank() }
        }
    }

    override suspend fun setLocalLabel(label: String) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val st = readStateLocked()
            saveStateLocked(st.copy(localLabel = label.trim()))
        }
    }

    override suspend fun getRelayProfile(relayIdOrAlias: String): RelayProfile? = withContext(Dispatchers.IO) {
        mutex.withLock {
            val st = readStateLocked()
            st.relays[relayIdOrAlias]
                ?: st.relays.values.firstOrNull { it.alias.equals(relayIdOrAlias, ignoreCase = true) }
        }
    }

    override suspend fun getDefaultRelayProfile(): RelayProfile? = withContext(Dispatchers.IO) {
        mutex.withLock {
            val st = readStateLocked()
            st.relays.values.firstOrNull { it.isDefault } ?: st.relays.values.firstOrNull()
        }
    }

    override suspend fun listRelayProfiles(): List<RelayProfile> = withContext(Dispatchers.IO) {
        mutex.withLock {
            readStateLocked().relays.values.toList()
        }
    }

    override suspend fun saveRelayProfile(profile: RelayProfile) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val st = readStateLocked()
            val id = profile.relayId.ifBlank { KeysAndAuth.deriveRelayId(profile.endpoint) }
            val norm = profile.copy(relayId = id)
            val nextRelays = LinkedHashMap(st.relays)
            if (norm.isDefault) {
                for ((k, v) in nextRelays) {
                    if (v.isDefault) nextRelays[k] = v.copy(isDefault = false)
                }
            }
            nextRelays[id] = norm
            saveStateLocked(st.copy(relays = nextRelays))
        }
    }

    override suspend fun listDevices(): List<DeviceCard> = withContext(Dispatchers.IO) {
        mutex.withLock {
            readStateLocked().devices.values.filter { !it.revoked }
        }
    }

    override suspend fun listAllDevices(): List<DeviceCard> = withContext(Dispatchers.IO) {
        mutex.withLock {
            readStateLocked().devices.values.toList()
        }
    }

    override suspend fun getDevice(deviceId: String): DeviceCard? = withContext(Dispatchers.IO) {
        mutex.withLock {
            readStateLocked().devices[deviceId]
        }
    }

    override suspend fun putDevice(card: DeviceCard) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val st = readStateLocked()
            val next = LinkedHashMap(st.devices)
            next[card.deviceId] = card
            saveStateLocked(st.copy(devices = next))
        }
    }

    override suspend fun deleteDevice(deviceId: String) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val st = readStateLocked()
            val next = LinkedHashMap(st.devices)
            next.remove(deviceId)
            saveStateLocked(st.copy(devices = next))
        }
    }

    override suspend fun addPendingTokenDelete(tokenId: String) = withContext(Dispatchers.IO) {
        if (tokenId.isBlank()) return@withContext
        mutex.withLock {
            val st = readStateLocked()
            val next = (st.pendingTokenDeletes + tokenId).distinct()
            saveStateLocked(st.copy(pendingTokenDeletes = next))
        }
    }

    override suspend fun listPendingTokenDeletes(): List<String> = withContext(Dispatchers.IO) {
        mutex.withLock { readStateLocked().pendingTokenDeletes }
    }

    override suspend fun removePendingTokenDelete(tokenId: String) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val st = readStateLocked()
            saveStateLocked(st.copy(pendingTokenDeletes = st.pendingTokenDeletes.filter { it != tokenId }))
        }
    }

    override suspend fun hasSeenMsgId(msgId: String): Boolean = withContext(Dispatchers.IO) {
        mutex.withLock {
            readStateLocked().seenMsgs.containsKey(msgId.lowercase())
        }
    }

    override suspend fun markSeenMsgId(msgId: String, createdAt: Long, seenAt: Long) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val st = readStateLocked()
            val nextMap = LinkedHashMap(st.seenMsgs)
            val norm = msgId.lowercase()
            nextMap[norm] = SeenMsgEntry(msgId = norm, createdAt = createdAt, seenAt = seenAt)
            var watermark = st.replayWatermarkTs

            val cutoff = seenAt - DEFAULT_SEEN_MSG_RETENTION_DAYS * 86_400L
            if (nextMap.size > DEFAULT_SEEN_MSG_MIN_ENTRIES) {
                val sorted = nextMap.values.sortedWith(
                    compareBy<SeenMsgEntry>({ it.seenAt }, { it.createdAt }, { it.msgId })
                )
                for (entry in sorted) {
                    val overCap = nextMap.size > DEFAULT_SEEN_MSG_MAX_ENTRIES
                    if (!overCap && (nextMap.size <= DEFAULT_SEEN_MSG_MIN_ENTRIES || entry.seenAt >= cutoff)) {
                        break
                    }
                    nextMap.remove(entry.msgId)
                    if (entry.createdAt > watermark) watermark = entry.createdAt
                }
            }
            saveStateLocked(st.copy(seenMsgs = nextMap, replayWatermarkTs = watermark))
        }
    }

    override suspend fun getReplayWatermark(): Long = withContext(Dispatchers.IO) {
        mutex.withLock { readStateLocked().replayWatermarkTs }
    }

    override suspend fun getCachedManifest(itemId: String): CachedManifestEntry? = withContext(Dispatchers.IO) {
        mutex.withLock {
            val st = readStateLocked()
            val sealed = st.sealedManifests[itemId] ?: return@withLock null
            val (seed, metaKey) = ensureSeedAndMetaLocked()
            KeysAndAuth.zeroBytes(seed)
            val opened = LocalMetaCacheCodec.openCachedManifest(metaKey, itemId, sealed)
            if (opened == null) {
                val next = LinkedHashMap(st.sealedManifests).apply { remove(itemId) }
                saveStateLocked(st.copy(sealedManifests = next))
            }
            opened
        }
    }

    override suspend fun putCachedManifest(entry: CachedManifestEntry) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val (seed, metaKey) = ensureSeedAndMetaLocked()
            KeysAndAuth.zeroBytes(seed)
            val st = readStateLocked()
            val next = LinkedHashMap(st.sealedManifests)
            next[entry.itemId] = LocalMetaCacheCodec.sealCachedManifest(metaKey, entry)
            saveStateLocked(st.copy(sealedManifests = next))
        }
    }

    override suspend fun deleteCachedManifest(itemId: String) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val st = readStateLocked()
            if (st.sealedManifests.containsKey(itemId)) {
                val next = LinkedHashMap(st.sealedManifests).apply { remove(itemId) }
                saveStateLocked(st.copy(sealedManifests = next))
            }
        }
    }

    override suspend fun pruneCachedManifests(activeItemIds: Set<String>) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val st = readStateLocked()
            val filtered = st.sealedManifests.filterKeys { it in activeItemIds }
            if (filtered.size != st.sealedManifests.size) {
                saveStateLocked(st.copy(sealedManifests = filtered))
            }
        }
    }

    override suspend fun getCheckpoint(direction: String, msgId: String, partId: Int): TransferCheckpoint? =
        withContext(Dispatchers.IO) {
            mutex.withLock {
                val k = TransferCheckpoint.buildKey(direction, msgId, partId)
                val st = readStateLocked()
                val sealed = st.sealedCheckpoints[k] ?: return@withLock null
                val (seed, metaKey) = ensureSeedAndMetaLocked()
                KeysAndAuth.zeroBytes(seed)
                val cp = LocalMetaCacheCodec.openCheckpoint(metaKey, k, sealed)
                val nowSec = System.currentTimeMillis() / 1000L
                if (cp == null || (cp.expiresAt > 0L && cp.expiresAt < nowSec)) {
                    val next = LinkedHashMap(st.sealedCheckpoints).apply { remove(k) }
                    saveStateLocked(st.copy(sealedCheckpoints = next))
                    return@withLock null
                }
                cp
            }
        }

    override suspend fun putCheckpoint(cp: TransferCheckpoint) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val (seed, metaKey) = ensureSeedAndMetaLocked()
            KeysAndAuth.zeroBytes(seed)
            val k = TransferCheckpoint.buildKey(cp.direction, cp.msgId, cp.partId)
            val st = readStateLocked()
            val next = LinkedHashMap(st.sealedCheckpoints)
            next[k] = LocalMetaCacheCodec.sealCheckpoint(metaKey, cp.copy(key = k))
            saveStateLocked(st.copy(sealedCheckpoints = next))
        }
    }

    override suspend fun deleteCheckpoint(direction: String, msgId: String, partId: Int) =
        withContext(Dispatchers.IO) {
            mutex.withLock {
                val k = TransferCheckpoint.buildKey(direction, msgId, partId)
                val st = readStateLocked()
                if (st.sealedCheckpoints.containsKey(k)) {
                    val next = LinkedHashMap(st.sealedCheckpoints).apply { remove(k) }
                    saveStateLocked(st.copy(sealedCheckpoints = next))
                }
            }
        }
}
