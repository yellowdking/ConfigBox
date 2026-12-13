package com.configbox.app.data

import android.content.Context
import com.configbox.app.engine.ConfigEngine
import com.configbox.app.engine.NodeNetworkTools
import com.configbox.app.engine.YamlCodec
import com.configbox.app.model.NodeSource
import com.configbox.app.model.NodeSubscription
import com.configbox.app.model.ProfileMeta
import com.configbox.app.model.ProxyGroupEntry
import com.configbox.app.model.ProxyNode
import com.configbox.app.model.RuleEntry
import com.configbox.app.model.SplitProfile
import com.configbox.app.model.WorkspaceData
import com.configbox.app.model.WorkspaceSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit

@Serializable
private data class NodeOriginRef(
    val profileId: String,
    val profileName: String
)

/**
 * Persists each split profile into its own modular directory:
 *
 *   filesDir/profiles/<profileId>/
 *     ├── meta.json
 *     ├── base.yaml
 *     ├── proxies.yaml               (subscription nodes)
 *     ├── custom_proxies.yaml        (user-added / custom nodes)
 *     ├── node_order.json            (user-defined global node order)
 *     ├── node_subscriptions.json    (extra node subscription sources)
 *     ├── node_sub_map.json          (nodeName -> subscriptionId mapping)
 *     ├── node_origins.json          (nodeName -> origin profile reference)
 *     ├── node_original_domains.json (nodeName -> original domain before Domain->IP)
 *     ├── groups.yaml                (editable proxy-groups)
 *     ├── disabled_groups.json       (disabled proxy-group names)
 *     ├── rules.json                 (editable rules)
 *     └── rule_providers.yaml
 */
class ProfileRepository(
    private val profilesRoot: File,
    private val v2Root: File = File(profilesRoot, "_v2")
) {

    constructor(context: Context) : this(
        File(context.filesDir, "profiles"),
        File(context.filesDir, "v2")
    )

    init {
        profilesRoot.mkdirs()
        v2Root.mkdirs()
    }

    private val ioMutex = Mutex()

    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private fun resolveProfileDir(profileId: String): File {
        require(SAFE_ID_REGEX.matches(profileId)) { "非法的配置 ID：$profileId" }
        return File(profilesRoot, profileId)
    }

    suspend fun listProfiles(): List<ProfileMeta> = withContext(Dispatchers.IO) {
        ioMutex.withLock {
            profilesRoot.listFiles()
                ?.filter { it.isDirectory }
                ?.mapNotNull { dir ->
                    val metaFile = File(dir, "meta.json")
                    if (!metaFile.exists()) return@mapNotNull null
                    runCatching { json.decodeFromString<ProfileMeta>(metaFile.readText()) }.getOrNull()
                }
                ?.sortedByDescending { it.updatedAt }
                ?: emptyList()
        }
    }

    suspend fun loadAllProfiles(): List<SplitProfile> = withContext(Dispatchers.IO) {
        val metas = listProfiles()
        metas.mapNotNull { loadProfile(it.id) }
    }

    suspend fun loadProfile(profileId: String): SplitProfile? = withContext(Dispatchers.IO) {
        ioMutex.withLock {
            if (!SAFE_ID_REGEX.matches(profileId)) return@withLock null
            val dir = File(profilesRoot, profileId)
            val metaFile = File(dir, "meta.json")
            if (!metaFile.exists()) return@withLock null

            val meta = runCatching {
                json.decodeFromString<ProfileMeta>(metaFile.readText())
            }.getOrNull() ?: return@withLock null
            val baseYaml = File(dir, "base.yaml").takeIf { it.exists() }?.readText() ?: ""
            val nodeSubscriptions = File(dir, "node_subscriptions.json").takeIf { it.exists() }?.let {
                runCatching { json.decodeFromString<List<NodeSubscription>>(it.readText()) }.getOrDefault(emptyList())
            } ?: emptyList()
            val validSubIds = nodeSubscriptions.map { it.id }.toSet()
            val subMap = File(dir, "node_sub_map.json").takeIf { it.exists() }?.let {
                runCatching { json.decodeFromString<Map<String, String>>(it.readText()) }.getOrDefault(emptyMap())
            } ?: emptyMap()
            val originMap = File(dir, "node_origins.json").takeIf { it.exists() }?.let {
                runCatching { json.decodeFromString<Map<String, NodeOriginRef>>(it.readText()) }.getOrDefault(emptyMap())
            } ?: emptyMap()
            val originalDomainsMap = File(dir, "node_original_domains.json").takeIf { it.exists() }?.let {
                runCatching { json.decodeFromString<Map<String, String>>(it.readText()) }.getOrDefault(emptyMap())
            } ?: emptyMap()

            val subProxies = readProxyListFile(File(dir, "proxies.yaml"), NodeSource.SUBSCRIPTION)
                .map { node ->
                    val subId = subMap[node.name]?.takeIf { it in validSubIds }
                    val origin = originMap[node.name]
                    val origDom = resolvePersistedOriginalDomain(node, originalDomainsMap)
                    node.copy(
                        subscriptionId = subId,
                        originProfileId = origin?.profileId,
                        originProfileName = origin?.profileName,
                        originalDomain = origDom
                    )
                }
            val customProxies = readProxyListFile(File(dir, "custom_proxies.yaml"), NodeSource.CUSTOM)
                .map { node ->
                    val origin = originMap[node.name]
                    val origDom = resolvePersistedOriginalDomain(node, originalDomainsMap)
                    node.copy(
                        originProfileId = origin?.profileId,
                        originProfileName = origin?.profileName,
                        originalDomain = origDom
                    )
                }
            val combined = subProxies + customProxies

            // Restore exact user-defined node order if persisted
            val savedOrder = File(dir, "node_order.json").takeIf { it.exists() }?.let {
                runCatching { json.decodeFromString<List<String>>(it.readText()) }.getOrNull()
            }
            val sortedCombined = if (!savedOrder.isNullOrEmpty()) {
                val orderIndex = savedOrder.withIndex().associate { it.value to it.index }
                combined.sortedBy { orderIndex[it.name] ?: Int.MAX_VALUE }
            } else {
                combined
            }
            val allProxies = ConfigEngine.deduplicateNodes(sortedCombined)

            val disabledGroups = File(dir, "disabled_groups.json").takeIf { it.exists() }?.let {
                runCatching { json.decodeFromString<List<String>>(it.readText()) }.getOrDefault(emptyList())
            }?.toSet() ?: emptySet()
            val groups = ConfigEngine.normalizeProxyGroups(
                readGroupListFile(File(dir, "groups.yaml"))
                    .map { group -> group.copy(enabled = group.name !in disabledGroups) }
            )
            val rules = File(dir, "rules.json").takeIf { it.exists() }?.let {
                runCatching { json.decodeFromString<List<RuleEntry>>(it.readText()) }.getOrDefault(emptyList())
            } ?: emptyList()
            val ruleProvidersYaml = File(dir, "rule_providers.yaml").takeIf { it.exists() }?.readText() ?: ""

            SplitProfile(
                meta = meta.copy(
                    nodeCount = allProxies.size,
                    groupCount = groups.size,
                    ruleCount = rules.size,
                    relayBoundCount = allProxies.count { !it.dialerProxy.isNullOrBlank() },
                    subscriptionCount = nodeSubscriptions.size
                ),
                baseConfigYaml = baseYaml,
                proxies = allProxies,
                proxyGroups = groups,
                rules = rules,
                ruleProvidersYaml = ruleProvidersYaml,
                nodeSubscriptions = nodeSubscriptions
            )
        }
    }

    suspend fun saveProfile(profile: SplitProfile): SplitProfile = withContext(Dispatchers.IO) {
        ioMutex.withLock {
            val updated = normalizeForSave(profile)
            val dir = resolveProfileDir(updated.meta.id).apply { mkdirs() }
            writeFullProfileLocked(updated, dir)
            updated
        }
    }

    suspend fun saveRulesOnly(profile: SplitProfile): SplitProfile = withContext(Dispatchers.IO) {
        ioMutex.withLock {
            val updated = normalizeForSave(profile, normalizeCollections = false)
            val dir = resolveProfileDir(updated.meta.id).apply { mkdirs() }
            if (!File(dir, "meta.json").exists()) {
                val normalized = normalizeForSave(profile)
                writeFullProfileLocked(normalized, dir)
                return@withLock normalized
            }
            writeTextAtomic(File(dir, "meta.json"), json.encodeToString(updated.meta))
            writeTextAtomic(File(dir, "rules.json"), json.encodeToString(updated.rules))
            updated
        }
    }

    suspend fun saveGroupsOnly(profile: SplitProfile): SplitProfile = withContext(Dispatchers.IO) {
        ioMutex.withLock {
            val normalizedGroups = ConfigEngine.normalizeProxyGroups(profile.proxyGroups)
            val updated = normalizeForSave(
                profile.copy(proxyGroups = normalizedGroups),
                normalizeCollections = false
            )
            val dir = resolveProfileDir(updated.meta.id).apply { mkdirs() }
            if (!File(dir, "meta.json").exists()) {
                val full = normalizeForSave(updated)
                writeFullProfileLocked(full, dir)
                return@withLock full
            }
            writeTextAtomic(File(dir, "meta.json"), json.encodeToString(updated.meta))
            writeGroupListFile(File(dir, "groups.yaml"), updated.proxyGroups)
            val disabledGroupNames = updated.proxyGroups.filterNot { it.enabled }.map { it.name }
            writeTextAtomic(File(dir, "disabled_groups.json"), json.encodeToString(disabledGroupNames))
            updated
        }
    }

    suspend fun saveNodeOrderOnly(profile: SplitProfile): SplitProfile = withContext(Dispatchers.IO) {
        ioMutex.withLock {
            val updated = normalizeForSave(profile, normalizeCollections = false)
            val dir = resolveProfileDir(updated.meta.id).apply { mkdirs() }
            if (!File(dir, "meta.json").exists()) {
                val full = normalizeForSave(profile)
                writeFullProfileLocked(full, dir)
                return@withLock full
            }
            writeTextAtomic(File(dir, "meta.json"), json.encodeToString(updated.meta))
            writeTextAtomic(File(dir, "node_order.json"), json.encodeToString(updated.proxies.map { it.name }))
            updated
        }
    }

    suspend fun saveBaseConfigOnly(profile: SplitProfile): SplitProfile = withContext(Dispatchers.IO) {
        ioMutex.withLock {
            val updated = normalizeForSave(profile, normalizeCollections = false)
            val dir = resolveProfileDir(updated.meta.id).apply { mkdirs() }
            if (!File(dir, "meta.json").exists()) {
                val full = normalizeForSave(profile)
                writeFullProfileLocked(full, dir)
                return@withLock full
            }
            writeTextAtomic(File(dir, "meta.json"), json.encodeToString(updated.meta))
            writeTextAtomic(File(dir, "base.yaml"), updated.baseConfigYaml)
            updated
        }
    }

    suspend fun deleteProfile(profileId: String) = withContext(Dispatchers.IO) {
        ioMutex.withLock {
            if (SAFE_ID_REGEX.matches(profileId)) {
                File(profilesRoot, profileId).deleteRecursively()
            }
        }
    }

    /**
     * Fetches a remote subscription URL and returns `(bodyWithoutBom, subscriptionUserinfoHeader)`.
     */
    suspend fun fetchSubscriptionWithHeaders(url: String): Pair<String, String> = withContext(Dispatchers.IO) {
        val cleanUrl = url.trim()
        require(cleanUrl.startsWith("http://", ignoreCase = true) || cleanUrl.startsWith("https://", ignoreCase = true)) {
            "订阅链接必须以 http:// 或 https:// 开头"
        }
        val request = Request.Builder()
            .url(cleanUrl)
            .header("User-Agent", "clash-verge/v2.0.0")
            .build()
        httpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IllegalStateException("订阅拉取失败：HTTP ${response.code}")
            }
            val userinfo = response.header("Subscription-Userinfo")?.trim().orEmpty()
            val body = response.body?.string()?.removePrefix("\uFEFF")
            if (body.isNullOrBlank()) {
                throw IllegalStateException("订阅返回内容为空")
            }
            body to userinfo
        }
    }

    suspend fun fetchSubscriptionYaml(url: String): String =
        fetchSubscriptionWithHeaders(url).first

    // ========================================================================
    // ConfigBox v2 Workspace Storage (Atomic JSON + Non-Destructive Migration)
    // ========================================================================

    private fun workspaceFile(): File = File(v2Root, "workspace.json")

    private fun workspaceSettingsFile(): File = File(v2Root, "settings.json")

    suspend fun loadWorkspace(): WorkspaceData? = withContext(Dispatchers.IO) {
        ioMutex.withLock {
            val file = workspaceFile()
            if (!file.exists()) return@withLock null
            runCatching { json.decodeFromString<WorkspaceData>(file.readText()) }.getOrNull()
        }
    }

    suspend fun saveWorkspace(workspace: WorkspaceData): WorkspaceData = withContext(Dispatchers.IO) {
        ioMutex.withLock {
            v2Root.mkdirs()
            val normalized = workspace.copy(
                schemaVersion = 2,
                nodes = ConfigEngine.deduplicateNodes(workspace.nodes),
                templates = workspace.templates.map { tpl ->
                    tpl.copy(proxyGroups = ConfigEngine.normalizeProxyGroups(tpl.proxyGroups))
                },
                outputs = workspace.outputs.map { out ->
                    out.copy(customGroups = ConfigEngine.normalizeProxyGroups(out.customGroups))
                }
            )
            writeTextAtomic(workspaceFile(), json.encodeToString(normalized))
            normalized
        }
    }

    suspend fun loadWorkspaceSettings(): WorkspaceSettings = withContext(Dispatchers.IO) {
        ioMutex.withLock {
            val file = workspaceSettingsFile()
            if (!file.exists()) return@withLock WorkspaceSettings()
            runCatching { json.decodeFromString<WorkspaceSettings>(file.readText()) }
                .getOrDefault(WorkspaceSettings())
        }
    }

    suspend fun saveWorkspaceSettings(settings: WorkspaceSettings): WorkspaceSettings = withContext(Dispatchers.IO) {
        ioMutex.withLock {
            v2Root.mkdirs()
            writeTextAtomic(workspaceSettingsFile(), json.encodeToString(settings))
            settings
        }
    }

    suspend fun loadOrMigrateWorkspace(): Pair<WorkspaceData, WorkspaceSettings> {
        val existing = loadWorkspace()
        val settings = loadWorkspaceSettings()
        if (existing != null) {
            val normalizedOutputs = if (existing.outputs.isEmpty()) {
                val starter = ConfigEngine.defaultWorkspaceData()
                val fixed = existing.copy(
                    templates = existing.templates.ifEmpty { starter.templates },
                    outputs = starter.outputs
                )
                saveWorkspace(fixed)
            } else {
                existing
            }
            val activeId = normalizedOutputs.outputs.firstOrNull { it.id == settings.activeOutputId }?.id
                ?: normalizedOutputs.outputs.firstOrNull()?.id.orEmpty()
            val fixedSettings = if (activeId != settings.activeOutputId) {
                saveWorkspaceSettings(settings.copy(activeOutputId = activeId))
            } else {
                settings
            }
            return normalizedOutputs to fixedSettings
        }

        val v1Profiles = loadAllProfiles()
        val (migrated, activeOutId) = if (v1Profiles.isNotEmpty()) {
            ConfigEngine.migrateV1ProfilesToV2(v1Profiles, v1Profiles.first().meta.id)
        } else {
            val starter = ConfigEngine.defaultWorkspaceData()
            starter to starter.outputs.firstOrNull()?.id.orEmpty()
        }
        val savedWs = saveWorkspace(migrated)
        val savedSettings = saveWorkspaceSettings(
            settings.copy(
                activeOutputId = activeOutId.ifBlank { savedWs.outputs.firstOrNull()?.id.orEmpty() }
            )
        )
        return savedWs to savedSettings
    }

    private fun resolvePersistedOriginalDomain(
        node: ProxyNode,
        originalDomainsMap: Map<String, String>
    ): String? {
        if (!NodeNetworkTools.isIpAddress(node.server)) return null
        return originalDomainsMap[node.name]
            ?.trim()
            ?.takeIf { it.isNotEmpty() && !NodeNetworkTools.isIpAddress(it) }
    }

    private fun normalizeForSave(
        profile: SplitProfile,
        normalizeCollections: Boolean = true
    ): SplitProfile {
        val proxies = if (normalizeCollections) ConfigEngine.deduplicateNodes(profile.proxies) else profile.proxies
        val groups = if (normalizeCollections) ConfigEngine.normalizeProxyGroups(profile.proxyGroups) else profile.proxyGroups
        val now = System.currentTimeMillis()
        val updatedMeta = profile.meta.copy(
            createdAt = if (profile.meta.createdAt <= 0L) now else profile.meta.createdAt,
            updatedAt = now,
            nodeCount = proxies.size,
            groupCount = groups.size,
            ruleCount = profile.rules.size,
            relayBoundCount = proxies.count { !it.dialerProxy.isNullOrBlank() },
            subscriptionCount = profile.nodeSubscriptions.size
        )
        return profile.copy(
            meta = updatedMeta,
            proxies = proxies,
            proxyGroups = groups
        )
    }

    private fun writeFullProfileLocked(updated: SplitProfile, dir: File) {
        writeTextAtomic(File(dir, "meta.json"), json.encodeToString(updated.meta))
        writeTextAtomic(File(dir, "base.yaml"), updated.baseConfigYaml)

        val subNodes = updated.proxies.filter { it.source == NodeSource.SUBSCRIPTION }
        val customNodes = updated.proxies.filter { it.source == NodeSource.CUSTOM }
        writeProxyListFile(File(dir, "proxies.yaml"), subNodes)
        writeProxyListFile(File(dir, "custom_proxies.yaml"), customNodes)
        writeTextAtomic(File(dir, "node_order.json"), json.encodeToString(updated.proxies.map { it.name }))

        writeTextAtomic(File(dir, "node_subscriptions.json"), json.encodeToString(updated.nodeSubscriptions))
        val subMap = updated.proxies
            .mapNotNull { node -> node.subscriptionId?.let { node.name to it } }
            .toMap()
        writeTextAtomic(File(dir, "node_sub_map.json"), json.encodeToString(subMap))

        val originMap = updated.proxies
            .mapNotNull { node ->
                val pid = node.originProfileId
                val pname = node.originProfileName
                if (!pid.isNullOrBlank() && !pname.isNullOrBlank()) {
                    node.name to NodeOriginRef(pid, pname)
                } else {
                    null
                }
            }
            .toMap()
        writeTextAtomic(File(dir, "node_origins.json"), json.encodeToString(originMap))

        val originalDomainsMap = updated.proxies
            .mapNotNull { node ->
                if (NodeNetworkTools.isIpAddress(node.server)) {
                    val dom = node.originalDomain?.trim()?.takeIf {
                        it.isNotEmpty() && !NodeNetworkTools.isIpAddress(it)
                    }
                    dom?.let { node.name to it }
                } else {
                    null
                }
            }
            .toMap()
        writeTextAtomic(File(dir, "node_original_domains.json"), json.encodeToString(originalDomainsMap))

        writeGroupListFile(File(dir, "groups.yaml"), updated.proxyGroups)
        val disabledGroupNames = updated.proxyGroups.filterNot { it.enabled }.map { it.name }
        writeTextAtomic(File(dir, "disabled_groups.json"), json.encodeToString(disabledGroupNames))
        writeTextAtomic(File(dir, "rules.json"), json.encodeToString(updated.rules))
        writeTextAtomic(File(dir, "rule_providers.yaml"), updated.ruleProvidersYaml)
    }

    private fun writeTextAtomic(target: File, content: String) {
        val tmp = File(target.parentFile, ".${target.name}.tmp")
        tmp.writeText(content, Charsets.UTF_8)
        if (!tmp.renameTo(target)) {
            // Fallback for filesystems where renameTo does not replace existing targets
            target.writeText(content, Charsets.UTF_8)
            tmp.delete()
        }
    }

    private fun writeProxyListFile(file: File, nodes: List<ProxyNode>) {
        val maps = nodes.map { node ->
            YamlCodec.parseMap(node.rawYaml).apply {
                remove("originalDomain")
                remove("original_domain")
                remove("original-domain")
            }
        }
        writeTextAtomic(file, YamlCodec.dump(linkedMapOf("proxies" to maps)))
    }

    private fun readProxyListFile(file: File, source: NodeSource): List<ProxyNode> {
        if (!file.exists()) return emptyList()
        val root = runCatching { YamlCodec.parseMap(file.readText()) }.getOrNull() ?: return emptyList()
        val list = root["proxies"] as? List<*> ?: return emptyList()
        return list.mapNotNull { item ->
            val map = item as? Map<*, *> ?: return@mapNotNull null
            val yamlStr = YamlCodec.dump(map)
            runCatching { ConfigEngine.parseNodeFromYaml(yamlStr, source) }.getOrNull()
        }
    }

    private fun writeGroupListFile(file: File, groups: List<ProxyGroupEntry>) {
        val maps = groups.map { YamlCodec.parseMap(it.rawYaml) }
        writeTextAtomic(file, YamlCodec.dump(linkedMapOf("proxy-groups" to maps)))
    }

    private fun readGroupListFile(file: File): List<ProxyGroupEntry> {
        if (!file.exists()) return emptyList()
        val root = runCatching { YamlCodec.parseMap(file.readText()) }.getOrNull() ?: return emptyList()
        val list = root["proxy-groups"] as? List<*> ?: return emptyList()
        return list.mapNotNull { item ->
            val map = item as? Map<*, *> ?: return@mapNotNull null
            val name = map["name"]?.toString()?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            val type = map["type"]?.toString()?.trim()?.takeIf { it.isNotEmpty() } ?: "select"
            val proxies = (map["proxies"] as? List<*>)?.mapNotNull { it?.toString() } ?: emptyList()
            ProxyGroupEntry(
                id = ConfigEngine.deterministicGroupId(name),
                name = name,
                type = type,
                proxies = proxies,
                url = map["url"]?.toString(),
                interval = map["interval"]?.toString()?.toIntOrNull(),
                rawYaml = YamlCodec.dump(map)
            )
        }
    }

    companion object {
        private val SAFE_ID_REGEX = Regex("^[a-zA-Z0-9_-]+$")
    }
}
