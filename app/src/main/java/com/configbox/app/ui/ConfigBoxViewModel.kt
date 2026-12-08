package com.configbox.app.ui

import android.app.Application
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.configbox.app.data.ProfileRepository
import com.configbox.app.engine.ConfigEngine
import com.configbox.app.engine.LatencyResult
import com.configbox.app.engine.NodeNetworkTools
import com.configbox.app.engine.ProxyUriParser
import com.configbox.app.engine.YamlCodec
import com.configbox.app.model.DonorSelection
import com.configbox.app.model.GlobalPoolNode
import com.configbox.app.model.NodeSource
import com.configbox.app.model.NodeSubscription
import com.configbox.app.model.ProfileMeta
import com.configbox.app.model.ProxyGroupEntry
import com.configbox.app.model.RuleEntry
import com.configbox.app.model.SplitProfile
import com.configbox.app.server.LocalSubServer
import com.configbox.app.server.SubKeepAliveService
import com.configbox.app.sync.ConfigBoxSyncBundle
import com.configbox.app.sync.ConfigBoxSyncManager
import com.configbox.app.sync.SyncImportSummaryUi
import java.io.File
import java.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.round

data class ToastEvent(
    val id: Long,
    val message: String,
    val isError: Boolean = false,
    val actionLabel: String? = null,
    val onAction: (() -> Unit)? = null
)

data class SubscriptionQuotaUi(
    val label: String,
    val isExpired: Boolean
)

fun formatSubscriptionUserinfo(raw: String): SubscriptionQuotaUi? {
    if (raw.isBlank()) return null
    var upload: Long? = null
    var download: Long? = null
    var total: Long? = null
    var expire: Long? = null

    raw.split(';').forEach { part ->
        val kv = part.split('=', limit = 2)
        if (kv.size != 2) return@forEach
        val key = kv[0].trim().lowercase()
        val value = kv[1].trim().toDoubleOrNull()?.toLong() ?: return@forEach
        when (key) {
            "upload" -> upload = value
            "download" -> download = value
            "total" -> total = value
            "expire" -> expire = value
        }
    }

    if (upload == null && download == null && total == null && expire == null) {
        return null
    }

    val used = (upload ?: 0L).coerceAtLeast(0L) + (download ?: 0L).coerceAtLeast(0L)
    val totalBytes = (total ?: 0L).coerceAtLeast(0L)
    val nowSec = System.currentTimeMillis() / 1000L
    val isExpired = expire != null && expire > 0L && expire <= nowSec

    val parts = mutableListOf<String>()
    if (totalBytes > 0L) {
        parts.add("已用 ${formatBytesCompact(used)} / ${formatBytesCompact(totalBytes)}")
    } else if (used > 0L) {
        parts.add("已用 ${formatBytesCompact(used)}")
    }

    if (expire != null && expire > 0L) {
        if (isExpired) {
            parts.add("已过期")
        } else {
            val daysLeft = ((expire - nowSec + 86399L) / 86400L).coerceAtLeast(1L)
            parts.add("剩 $daysLeft 天")
        }
    }

    if (parts.isEmpty()) return null
    return SubscriptionQuotaUi(
        label = parts.joinToString(" · "),
        isExpired = isExpired
    )
}

private fun formatBytesCompact(bytes: Long): String {
    if (bytes <= 0L) return "0B"
    val kb = 1024.0
    val mb = kb * 1024.0
    val gb = mb * 1024.0
    val tb = gb * 1024.0
    val (value, unit) = when {
        bytes >= tb -> (bytes / tb) to "T"
        bytes >= gb -> (bytes / gb) to "G"
        bytes >= mb -> (bytes / mb) to "M"
        bytes >= kb -> (bytes / kb) to "K"
        else -> return "${bytes}B"
    }
    val rounded = round(value * 10.0) / 10.0
    return if (rounded % 1.0 == 0.0) "${rounded.toLong()}$unit" else "$rounded$unit"
}

data class ConfigBoxUiState(
    val profiles: List<ProfileMeta> = emptyList(),
    val allProfiles: List<SplitProfile> = emptyList(),
    val globalNodePool: List<GlobalPoolNode> = emptyList(),
    val activeProfile: SplitProfile? = null,
    val compiledYaml: String = "",
    val isLoading: Boolean = false,
    val isTestingLatency: Boolean = false,
    val latencyProgress: Pair<Int, Int>? = null,
    val isTestingPoolLatencies: Boolean = false,
    val poolLatencyProgress: Pair<Int, Int>? = null,
    val nodeLatencies: Map<String, LatencyResult> = emptyMap(),
    val poolLatencies: Map<String, LatencyResult> = emptyMap(),
    val serverRunning: Boolean = false,
    val serverPort: Int = 18080,
    val toastEvent: ToastEvent? = null
) {
    val isTestingAllLatencies: Boolean
        get() = isTestingLatency
}

class ConfigBoxViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = ProfileRepository(application)
    private val ioMutex = Mutex()
    private val toastIdSeq = AtomicLong(1L)

    @Volatile
    private var cachedProfiles: List<SplitProfile> = emptyList()

    private var latencyTestJob: Job? = null
    private var poolLatencyTestJob: Job? = null

    private val localServer = LocalSubServer(port = 18080) { profileId ->
        val profile = if (profileId == "active") {
            _uiState.value.activeProfile ?: cachedProfiles.firstOrNull()
        } else {
            cachedProfiles.firstOrNull { it.meta.id == profileId }
                ?: repository.loadProfile(profileId)
        } ?: return@LocalSubServer null

        val activeId = _uiState.value.activeProfile?.meta?.id
        val currentCompiled = _uiState.value.compiledYaml
        val yaml = if (profile.meta.id == activeId && currentCompiled.isNotBlank()) {
            currentCompiled
        } else {
            withContext(Dispatchers.Default) { ConfigEngine.compileConfig(profile) }
        }
        profile.meta.name to yaml
    }

    private val _uiState = MutableStateFlow(ConfigBoxUiState())
    val uiState: StateFlow<ConfigBoxUiState> = _uiState.asStateFlow()

    val syncManager: ConfigBoxSyncManager = ConfigBoxSyncManager(
        syncDir = File(application.filesDir, "sync"),
        onExportBundle = { scope -> exportSyncBundle(scope) },
        onImportBundle = { bundle, mode -> importSyncBundle(bundle, mode) },
        onToast = { msg, isError -> postMessage(msg, isError = isError) }
    )

    init {
        localServer.onStopped = {
            _uiState.update { it.copy(serverRunning = false) }
            runCatching { SubKeepAliveService.stop(getApplication()) }
        }
        SubKeepAliveService.onStopRequested = {
            localServer.stop()
            _uiState.update { it.copy(serverRunning = false) }
            postMessage("本机订阅服务已停止")
        }
        loadAllProfiles()
    }

    override fun onCleared() {
        latencyTestJob?.cancel()
        poolLatencyTestJob?.cancel()
        runCatching { syncManager.close() }
        SubKeepAliveService.onStopRequested = null
        localServer.onStopped = null
        localServer.stop()
        runCatching { SubKeepAliveService.stop(getApplication()) }
        super.onCleared()
    }

    fun refreshSyncInbox() {
        viewModelScope.launch {
            syncManager.refreshInbox()
        }
    }

    suspend fun exportSyncBundle(scope: String): ConfigBoxSyncBundle = withContext(Dispatchers.IO) {
        val all = ioMutex.withLock {
            cachedProfiles.ifEmpty { repository.loadAllProfiles() }
        }
        val activeId = _uiState.value.activeProfile?.meta?.id ?: all.firstOrNull()?.meta?.id.orEmpty()
        val chosen = if (scope.trim().equals("active", ignoreCase = true)) {
            val active = _uiState.value.activeProfile
                ?: all.firstOrNull { it.meta.id == activeId }
                ?: throw IllegalStateException("当前无可用配置")
            listOf(active)
        } else {
            if (all.isEmpty()) throw IllegalStateException("当前无可用配置")
            all
        }
        val resolvedActiveId = if (chosen.any { it.meta.id == activeId }) activeId else chosen.first().meta.id
        ConfigBoxSyncBundle(
            schemaVersion = 1,
            exportedAt = Instant.now().toString(),
            sourcePlatform = "android",
            activeProfileId = resolvedActiveId,
            profiles = chosen
        )
    }

    suspend fun importSyncBundle(bundle: ConfigBoxSyncBundle, mode: String): SyncImportSummaryUi {
        val cleanMode = if (mode.trim().equals("overwrite", ignoreCase = true)) "overwrite" else "merge"
        val safeRegex = Regex("^[a-zA-Z0-9_-]{1,64}$")
        val seenIds = HashSet<String>()
        val incoming = bundle.profiles.map { p ->
            var id = p.meta.id.trim()
            if (!safeRegex.matches(id) || !seenIds.add(id)) {
                do {
                    id = UUID.randomUUID().toString().take(8)
                } while (!seenIds.add(id))
            }
            val cleanName = p.meta.name.trim().ifEmpty { "同步配置" }
            p.copy(meta = p.meta.copy(id = id, name = cleanName))
        }
        if (incoming.isEmpty()) {
            throw IllegalArgumentException("同步配置内容为空")
        }

        return ioMutex.withLock {
            val existing = withContext(Dispatchers.IO) { repository.loadAllProfiles() }
            val existingIds = existing.map { it.meta.id }.toSet()
            val incomingIds = incoming.map { it.meta.id }.toSet()
            var added = 0
            var updated = 0

            withContext(Dispatchers.IO) {
                for (prof in incoming) {
                    if (prof.meta.id in existingIds) updated++ else added++
                    repository.saveProfile(prof)
                }
                if (cleanMode == "overwrite") {
                    for (oldId in existingIds) {
                        if (oldId !in incomingIds) {
                            repository.deleteProfile(oldId)
                        }
                    }
                }
            }

            val reloaded = withContext(Dispatchers.IO) { repository.loadAllProfiles() }
            cachedProfiles = reloaded
            val metas = reloaded.map { it.meta }
            val pool = withContext(Dispatchers.Default) { ConfigEngine.buildGlobalNodePool(reloaded) }

            val prevActiveId = _uiState.value.activeProfile?.meta?.id
            val nextActiveId = when {
                cleanMode == "overwrite" && bundle.activeProfileId in incomingIds -> bundle.activeProfileId
                !prevActiveId.isNullOrBlank() && reloaded.any { it.meta.id == prevActiveId } -> prevActiveId
                bundle.activeProfileId.isNotBlank() && reloaded.any { it.meta.id == bundle.activeProfileId } -> bundle.activeProfileId
                else -> reloaded.firstOrNull()?.meta?.id
            }
            val nextActive = reloaded.firstOrNull { it.meta.id == nextActiveId } ?: reloaded.firstOrNull()
            val compiled = nextActive?.let {
                withContext(Dispatchers.Default) { ConfigEngine.compileConfig(it) }
            }.orEmpty()
            syncActiveServerSnapshot(nextActive, compiled)
            _uiState.update {
                it.copy(
                    profiles = metas,
                    allProfiles = reloaded,
                    globalNodePool = pool,
                    activeProfile = nextActive,
                    compiledYaml = compiled,
                    nodeLatencies = emptyMap(),
                    isLoading = false
                )
            }

            SyncImportSummaryUi(
                mode = cleanMode,
                profilesAdded = added,
                profilesUpdated = updated,
                totalProfiles = reloaded.size
            )
        }
    }

    fun clearToast(id: Long? = null) {
        _uiState.update { state ->
            if (id == null || state.toastEvent?.id == id) {
                state.copy(toastEvent = null)
            } else {
                state
            }
        }
    }

    fun postMessage(
        msg: String,
        isError: Boolean = false,
        actionLabel: String? = null,
        onAction: (() -> Unit)? = null
    ) {
        val event = ToastEvent(
            id = toastIdSeq.getAndIncrement(),
            message = msg,
            isError = isError,
            actionLabel = actionLabel,
            onAction = onAction
        )
        _uiState.update { it.copy(toastEvent = event) }
    }

    private fun makeToast(
        msg: String,
        isError: Boolean = false,
        actionLabel: String? = null,
        onAction: (() -> Unit)? = null
    ): ToastEvent = ToastEvent(
        id = toastIdSeq.getAndIncrement(),
        message = msg,
        isError = isError,
        actionLabel = actionLabel,
        onAction = onAction
    )

    private fun upsertCachedProfile(saved: SplitProfile): List<SplitProfile> {
        val next = buildList {
            add(saved)
            cachedProfiles.filterTo(this) { it.meta.id != saved.meta.id }
        }.sortedByDescending { it.meta.updatedAt }
        cachedProfiles = next
        return next
    }

    private fun removeCachedProfile(profileId: String): List<SplitProfile> {
        val next = cachedProfiles.filterNot { it.meta.id == profileId }
        cachedProfiles = next
        return next
    }

    private fun syncActiveServerSnapshot(active: SplitProfile?, compiledYaml: String) {
        if (active != null) {
            localServer.updateActiveSnapshot(
                profileId = active.meta.id,
                profileName = active.meta.name,
                yamlContent = compiledYaml,
                subscriptionUserinfo = active.meta.subscriptionUserinfo
            )
        } else {
            localServer.clearSnapshots()
        }
    }

    fun loadAllProfiles() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            runCatching {
                val allLoaded = withContext(Dispatchers.IO) {
                    ioMutex.withLock { repository.loadAllProfiles() }
                }
                cachedProfiles = allLoaded
                val metas = allLoaded.map { it.meta }
                val pool = withContext(Dispatchers.Default) {
                    ConfigEngine.buildGlobalNodePool(allLoaded)
                }
                val currentId = _uiState.value.activeProfile?.meta?.id ?: metas.firstOrNull()?.id
                val loaded = allLoaded.firstOrNull { it.meta.id == currentId }
                val compiled = loaded?.let {
                    withContext(Dispatchers.Default) { ConfigEngine.compileConfig(it) }
                }.orEmpty()
                syncActiveServerSnapshot(loaded, compiled)
                _uiState.update {
                    it.copy(
                        profiles = metas,
                        allProfiles = allLoaded,
                        globalNodePool = pool,
                        activeProfile = loaded,
                        compiledYaml = compiled,
                        isLoading = false
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(isLoading = false, toastEvent = makeToast("加载配置失败：${err.message}", isError = true))
                }
            }
        }
    }

    fun selectProfile(profileId: String) {
        cancelLatencyTest()
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            runCatching {
                val loaded = cachedProfiles.firstOrNull { it.meta.id == profileId }
                    ?: withContext(Dispatchers.IO) { repository.loadProfile(profileId) }?.also {
                        upsertCachedProfile(it)
                    }
                val compiled = loaded?.let {
                    withContext(Dispatchers.Default) { ConfigEngine.compileConfig(it) }
                }.orEmpty()
                syncActiveServerSnapshot(loaded, compiled)
                _uiState.update {
                    it.copy(
                        activeProfile = loaded,
                        compiledYaml = compiled,
                        nodeLatencies = emptyMap(),
                        isLoading = false
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(isLoading = false, toastEvent = makeToast("切换配置失败：${err.message}", isError = true))
                }
            }
        }
    }

    suspend fun importFromLocalFile(uri: Uri): Boolean {
        _uiState.update { it.copy(isLoading = true) }
        val readResult = runCatching {
            withContext(Dispatchers.IO) {
                val resolver = getApplication<Application>().contentResolver
                val displayName = resolver.query(
                    uri,
                    arrayOf(OpenableColumns.DISPLAY_NAME),
                    null,
                    null,
                    null
                )?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (idx >= 0) cursor.getString(idx) else null
                    } else {
                        null
                    }
                }
                val fallbackName = uri.lastPathSegment?.substringAfterLast('/')
                val rawName = (displayName ?: fallbackName ?: "本地配置")
                    .replace(Regex("\\.(ya?ml|txt|conf)$", RegexOption.IGNORE_CASE), "")
                    .trim()
                    .ifBlank { "本地配置" }
                val content = resolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                    ?: error("无法读取文件内容")
                rawName to content
            }
        }
        return readResult.fold(
            onSuccess = { (fileName, content) ->
                importFromYaml(name = fileName, rawYaml = content)
            },
            onFailure = { err ->
                _uiState.update {
                    it.copy(isLoading = false, toastEvent = makeToast("读取文件失败：${err.message}", isError = true))
                }
                false
            }
        )
    }

    suspend fun importFromYaml(
        name: String,
        rawYaml: String,
        subscriptionUrl: String = ""
    ): Boolean {
        return ioMutex.withLock {
            _uiState.update { it.copy(isLoading = true) }
            runCatching {
                val split = withContext(Dispatchers.Default) {
                    ConfigEngine.splitConfig(rawYaml, name, subscriptionUrl)
                }
                val saved = repository.saveProfile(split)
                val allLoaded = upsertCachedProfile(saved)
                val pool = withContext(Dispatchers.Default) {
                    ConfigEngine.buildGlobalNodePool(allLoaded)
                }
                val compiled = withContext(Dispatchers.Default) {
                    ConfigEngine.compileConfig(saved)
                }
                syncActiveServerSnapshot(saved, compiled)
                val msg = "已导入「${saved.meta.name}」：${saved.proxies.size} 节点 · ${saved.proxyGroups.size} 策略组 · ${saved.rules.size} 规则"
                _uiState.update {
                    it.copy(
                        profiles = allLoaded.map { p -> p.meta },
                        allProfiles = allLoaded,
                        globalNodePool = pool,
                        activeProfile = saved,
                        compiledYaml = compiled,
                        nodeLatencies = emptyMap(),
                        isLoading = false,
                        toastEvent = makeToast(msg)
                    )
                }
                true
            }.getOrElse { err ->
                _uiState.update {
                    it.copy(isLoading = false, toastEvent = makeToast("导入失败：${err.message}", isError = true))
                }
                false
            }
        }
    }

    suspend fun importFromUrl(name: String, url: String): Boolean {
        return ioMutex.withLock {
            _uiState.update { it.copy(isLoading = true) }
            runCatching {
                val (rawYaml, userinfo) = repository.fetchSubscriptionWithHeaders(url)
                val split = withContext(Dispatchers.Default) {
                    val base = ConfigEngine.splitConfig(rawYaml, name.ifBlank { "订阅配置" }, url)
                    if (userinfo.isNotBlank()) {
                        base.copy(meta = base.meta.copy(subscriptionUserinfo = userinfo))
                    } else {
                        base
                    }
                }
                val saved = repository.saveProfile(split)
                val allLoaded = upsertCachedProfile(saved)
                val pool = withContext(Dispatchers.Default) {
                    ConfigEngine.buildGlobalNodePool(allLoaded)
                }
                val compiled = withContext(Dispatchers.Default) {
                    ConfigEngine.compileConfig(saved)
                }
                syncActiveServerSnapshot(saved, compiled)
                _uiState.update {
                    it.copy(
                        profiles = allLoaded.map { p -> p.meta },
                        allProfiles = allLoaded,
                        globalNodePool = pool,
                        activeProfile = saved,
                        compiledYaml = compiled,
                        nodeLatencies = emptyMap(),
                        isLoading = false,
                        toastEvent = makeToast("订阅已导入：${saved.proxies.size} 节点 · ${saved.proxyGroups.size} 策略组")
                    )
                }
                true
            }.getOrElse { err ->
                _uiState.update {
                    it.copy(isLoading = false, toastEvent = makeToast("订阅拉取失败：${err.message}", isError = true))
                }
                false
            }
        }
    }

    fun importDemoProfile() {
        viewModelScope.launch {
            importFromYaml(
                name = "示例配置",
                rawYaml = ConfigEngine.SAMPLE_CLASH_YAML
            )
        }
    }

    suspend fun createBlankProfile(
        name: String = "自建配置",
        withStarterTemplate: Boolean = true
    ): Boolean {
        return ioMutex.withLock {
            _uiState.update { it.copy(isLoading = true) }
            runCatching {
                val blank = withContext(Dispatchers.Default) {
                    ConfigEngine.createBlankProfile(
                        profileName = name,
                        withStarterTemplate = withStarterTemplate
                    )
                }
                val saved = repository.saveProfile(blank)
                val allLoaded = upsertCachedProfile(saved)
                val pool = withContext(Dispatchers.Default) {
                    ConfigEngine.buildGlobalNodePool(allLoaded)
                }
                val compiled = withContext(Dispatchers.Default) {
                    ConfigEngine.compileConfig(saved)
                }
                syncActiveServerSnapshot(saved, compiled)
                _uiState.update {
                    it.copy(
                        profiles = allLoaded.map { p -> p.meta },
                        allProfiles = allLoaded,
                        globalNodePool = pool,
                        activeProfile = saved,
                        compiledYaml = compiled,
                        nodeLatencies = emptyMap(),
                        isLoading = false,
                        toastEvent = makeToast("已新建配置「${saved.meta.name}」")
                    )
                }
                true
            }.getOrElse { err ->
                _uiState.update {
                    it.copy(isLoading = false, toastEvent = makeToast("新建配置失败：${err.message}", isError = true))
                }
                false
            }
        }
    }

    fun renameProfile(profileId: String, newName: String) {
        val cleanName = newName.trim()
        if (cleanName.isBlank()) {
            postMessage("配置名称不能为空", isError = true)
            return
        }
        viewModelScope.launch {
            ioMutex.withLock {
                runCatching {
                    val target = cachedProfiles.firstOrNull { it.meta.id == profileId }
                        ?: repository.loadProfile(profileId)
                        ?: throw IllegalStateException("配置不存在")
                    if (target.meta.name == cleanName) return@withLock
                    val updated = target.copy(meta = target.meta.copy(name = cleanName))
                    val saved = repository.saveBaseConfigOnly(updated)
                    val allLoaded = upsertCachedProfile(saved)
                    val pool = withContext(Dispatchers.Default) {
                        ConfigEngine.buildGlobalNodePool(allLoaded)
                    }
                    val isActive = _uiState.value.activeProfile?.meta?.id == saved.meta.id
                    if (isActive) {
                        syncActiveServerSnapshot(saved, _uiState.value.compiledYaml)
                    } else {
                        localServer.removeProfileSnapshot(saved.meta.id)
                    }
                    _uiState.update {
                        it.copy(
                            profiles = allLoaded.map { p -> p.meta },
                            allProfiles = allLoaded,
                            globalNodePool = pool,
                            activeProfile = if (isActive) saved else it.activeProfile,
                            toastEvent = makeToast("已重命名为「${saved.meta.name}」")
                        )
                    }
                }.onFailure { err ->
                    postMessage("重命名失败：${err.message}", isError = true)
                }
            }
        }
    }

    suspend fun updateBaseConfig(newBaseYaml: String, profileId: String? = null): Boolean {
        return ioMutex.withLock {
            val targetId = profileId ?: _uiState.value.activeProfile?.meta?.id
            val target = targetId?.let { id ->
                cachedProfiles.firstOrNull { it.meta.id == id } ?: repository.loadProfile(id)
            }
            if (target == null) {
                postMessage("未找到目标配置", isError = true)
                return@withLock false
            }
            runCatching {
                val normalized = withContext(Dispatchers.Default) {
                    YamlCodec.parseMap(newBaseYaml)
                    newBaseYaml.trimEnd().let { if (it.isEmpty()) "" else "$it\n" }
                }
                val saved = repository.saveBaseConfigOnly(target.copy(baseConfigYaml = normalized))
                val allLoaded = upsertCachedProfile(saved)
                val isActive = _uiState.value.activeProfile?.meta?.id == saved.meta.id
                val compiled = if (isActive) {
                    withContext(Dispatchers.Default) { ConfigEngine.compileConfig(saved) }
                } else {
                    _uiState.value.compiledYaml
                }
                if (isActive) {
                    syncActiveServerSnapshot(saved, compiled)
                } else {
                    localServer.removeProfileSnapshot(saved.meta.id)
                }
                _uiState.update {
                    it.copy(
                        profiles = allLoaded.map { p -> p.meta },
                        allProfiles = allLoaded,
                        activeProfile = if (isActive) saved else it.activeProfile,
                        compiledYaml = compiled,
                        toastEvent = makeToast("基础配置已保存")
                    )
                }
                true
            }.getOrElse { err ->
                postMessage("基础配置格式有误：${err.message}", isError = true)
                false
            }
        }
    }

    private fun getOrCreateActiveProfile(): Pair<SplitProfile, Boolean> {
        val existing = _uiState.value.activeProfile
        if (existing != null) return existing to false
        return ConfigEngine.createBlankProfile("自建配置", withStarterTemplate = true) to true
    }

    fun refreshSubscriptionNodes(profileId: String) {
        viewModelScope.launch {
            ioMutex.withLock {
                val target = cachedProfiles.firstOrNull { it.meta.id == profileId }
                    ?: repository.loadProfile(profileId)
                    ?: return@withLock
                if (target.meta.subscriptionUrl.isBlank()) {
                    postMessage("该配置未绑定远程订阅链接", isError = true)
                    return@withLock
                }
                _uiState.update { it.copy(isLoading = true) }
                runCatching {
                    val (freshYaml, userinfo) = repository.fetchSubscriptionWithHeaders(target.meta.subscriptionUrl)
                    val refreshed = withContext(Dispatchers.Default) {
                        val updated = ConfigEngine.refreshSubscriptionNodes(target, freshYaml)
                        val nextInfo = userinfo.ifBlank { target.meta.subscriptionUserinfo }
                        updated.copy(meta = updated.meta.copy(subscriptionUserinfo = nextInfo))
                    }
                    val saved = repository.saveProfile(refreshed)
                    val allLoaded = upsertCachedProfile(saved)
                    val pool = withContext(Dispatchers.Default) {
                        ConfigEngine.buildGlobalNodePool(allLoaded)
                    }
                    val isActive = _uiState.value.activeProfile?.meta?.id == saved.meta.id
                    val compiled = if (isActive) {
                        withContext(Dispatchers.Default) { ConfigEngine.compileConfig(saved) }
                    } else {
                        _uiState.value.compiledYaml
                    }
                    if (isActive) {
                        syncActiveServerSnapshot(saved, compiled)
                    } else {
                        localServer.removeProfileSnapshot(saved.meta.id)
                    }
                    _uiState.update {
                        it.copy(
                            profiles = allLoaded.map { p -> p.meta },
                            allProfiles = allLoaded,
                            globalNodePool = pool,
                            activeProfile = if (isActive) saved else it.activeProfile,
                            compiledYaml = compiled,
                            isLoading = false,
                            toastEvent = makeToast("已更新订阅节点")
                        )
                    }
                }.onFailure { err ->
                    _uiState.update {
                        it.copy(isLoading = false, toastEvent = makeToast("更新失败：${err.message}", isError = true))
                    }
                }
            }
        }
    }

    fun deleteProfile(profileId: String) {
        viewModelScope.launch {
            ioMutex.withLock {
                runCatching {
                    repository.deleteProfile(profileId)
                    localServer.removeProfileSnapshot(profileId)
                    val allLoaded = removeCachedProfile(profileId)
                    val pool = withContext(Dispatchers.Default) {
                        ConfigEngine.buildGlobalNodePool(allLoaded)
                    }
                    val activeChanged = _uiState.value.activeProfile?.meta?.id == profileId
                    if (activeChanged) {
                        cancelLatencyTest()
                    }
                    val next = if (activeChanged) {
                        allLoaded.firstOrNull()
                    } else {
                        _uiState.value.activeProfile
                    }
                    val compiled = if (activeChanged) {
                        next?.let { withContext(Dispatchers.Default) { ConfigEngine.compileConfig(it) } }.orEmpty()
                    } else {
                        _uiState.value.compiledYaml
                    }
                    if (activeChanged) {
                        syncActiveServerSnapshot(next, compiled)
                    }
                    _uiState.update {
                        it.copy(
                            profiles = allLoaded.map { p -> p.meta },
                            allProfiles = allLoaded,
                            globalNodePool = pool,
                            activeProfile = next,
                            compiledYaml = compiled,
                            nodeLatencies = if (activeChanged) emptyMap() else it.nodeLatencies,
                            toastEvent = makeToast("已删除配置")
                        )
                    }
                }.onFailure { err ->
                    postMessage("删除失败：${err.message}", isError = true)
                }
            }
        }
    }

    // --- Global Node Pool & Custom Profile Composer ---

    suspend fun composeCustomProfile(
        profileName: String,
        baseProfileId: String,
        includeBaseGroups: Boolean,
        includeBaseRules: Boolean,
        donorGroupMap: Map<String, Set<String>>,
        donorRuleMap: Map<String, Set<String>>,
        selectedPoolKeys: Set<String>,
        autoPopulateGroups: Set<String>
    ): Boolean {
        return ioMutex.withLock {
            _uiState.update { it.copy(isLoading = true) }
            runCatching {
                val allExisting = cachedProfiles.ifEmpty { repository.loadAllProfiles() }
                val byId = allExisting.associateBy { it.meta.id }
                val base = byId[baseProfileId] ?: throw IllegalArgumentException("未找到基底配置")

                val donorIds = (donorGroupMap.keys + donorRuleMap.keys).filter { it != baseProfileId }
                val donors = donorIds.mapNotNull { id ->
                    val donorProfile = byId[id] ?: return@mapNotNull null
                    val gSet = donorGroupMap[id].orEmpty()
                    val rSet = donorRuleMap[id].orEmpty()
                    if (gSet.isEmpty() && rSet.isEmpty()) null
                    else DonorSelection(donorProfile, gSet, rSet)
                }

                val pool = withContext(Dispatchers.Default) { ConfigEngine.buildGlobalNodePool(allExisting) }
                val pickedNodes = pool.filter { it.key in selectedPoolKeys }
                val composed = withContext(Dispatchers.Default) {
                    ConfigEngine.composeCustomProfile(
                        profileName = profileName,
                        baseProfile = base,
                        includeBaseGroups = includeBaseGroups,
                        includeBaseRules = includeBaseRules,
                        donors = donors,
                        selectedPoolNodes = pickedNodes,
                        autoPopulateGroups = autoPopulateGroups
                    )
                }
                val saved = repository.saveProfile(composed)
                val allLoaded = upsertCachedProfile(saved)
                val freshPool = withContext(Dispatchers.Default) { ConfigEngine.buildGlobalNodePool(allLoaded) }
                val compiled = withContext(Dispatchers.Default) { ConfigEngine.compileConfig(saved) }
                syncActiveServerSnapshot(saved, compiled)
                _uiState.update {
                    it.copy(
                        profiles = allLoaded.map { p -> p.meta },
                        allProfiles = allLoaded,
                        globalNodePool = freshPool,
                        activeProfile = saved,
                        compiledYaml = compiled,
                        nodeLatencies = emptyMap(),
                        isLoading = false,
                        toastEvent = makeToast("已生成「${saved.meta.name}」：${saved.proxies.size} 节点 · ${saved.proxyGroups.size} 策略组")
                    )
                }
                true
            }.getOrElse { err ->
                _uiState.update {
                    it.copy(isLoading = false, toastEvent = makeToast("撮合失败：${err.message}", isError = true))
                }
                false
            }
        }
    }

    fun addNodesFromGlobalPool(poolKeys: Set<String>, targetGroups: List<String> = emptyList()) {
        if (poolKeys.isEmpty()) return
        viewModelScope.launch {
            ioMutex.withLock {
                val (active, _) = getOrCreateActiveProfile()
                val poolByKey = _uiState.value.globalNodePool.associateBy { it.key }
                val picked = poolKeys.mapNotNull { poolByKey[it] }
                if (picked.isEmpty()) return@withLock
                _uiState.update { it.copy(isLoading = true) }
                runCatching {
                    val current = withContext(Dispatchers.Default) {
                        var acc = active
                        for (entry in picked.reversed()) {
                            val nodeWithOrigin = entry.node.copy(
                                originProfileId = entry.originProfileId,
                                originProfileName = entry.originProfileName
                            )
                            val (updated, _) = ConfigEngine.copyNodeToProfile(acc, nodeWithOrigin, targetGroups)
                            acc = updated
                        }
                        acc
                    }
                    val saved = repository.saveProfile(current)
                    val allLoaded = upsertCachedProfile(saved)
                    val pool = withContext(Dispatchers.Default) { ConfigEngine.buildGlobalNodePool(allLoaded) }
                    val compiled = withContext(Dispatchers.Default) { ConfigEngine.compileConfig(saved) }
                    syncActiveServerSnapshot(saved, compiled)
                    val groupNote = if (targetGroups.isNotEmpty()) "，并加入 ${targetGroups.size} 个策略组" else ""
                    _uiState.update {
                        it.copy(
                            profiles = allLoaded.map { p -> p.meta },
                            allProfiles = allLoaded,
                            globalNodePool = pool,
                            activeProfile = saved,
                            compiledYaml = compiled,
                            isLoading = false,
                            toastEvent = makeToast("已从节点池加入 ${picked.size} 个节点$groupNote")
                        )
                    }
                }.onFailure { err ->
                    _uiState.update {
                        it.copy(isLoading = false, toastEvent = makeToast("加入节点失败：${err.message}", isError = true))
                    }
                }
            }
        }
    }

    fun mixinFromDonorProfile(
        donorProfileId: String,
        selectedGroupNames: Set<String>,
        selectedRuleIds: Set<String>,
        autoPopulateWithCurrentNodes: Boolean = false
    ) {
        if (selectedGroupNames.isEmpty() && selectedRuleIds.isEmpty()) return
        viewModelScope.launch {
            ioMutex.withLock {
                val (active, _) = getOrCreateActiveProfile()
                if (active.meta.id == donorProfileId) return@withLock
                _uiState.update { it.copy(isLoading = true) }
                runCatching {
                    val donor = cachedProfiles.firstOrNull { it.meta.id == donorProfileId }
                        ?: repository.loadProfile(donorProfileId)
                        ?: throw IllegalStateException("来源配置不存在")
                    val (updated, summary) = withContext(Dispatchers.Default) {
                        ConfigEngine.mixinFromDonor(
                            target = active,
                            donor = donor,
                            selectedGroupNames = selectedGroupNames,
                            selectedRuleIds = selectedRuleIds,
                            autoPopulateWithCurrentNodes = autoPopulateWithCurrentNodes
                        )
                    }
                    val saved = repository.saveProfile(updated)
                    val allLoaded = upsertCachedProfile(saved)
                    val compiled = withContext(Dispatchers.Default) { ConfigEngine.compileConfig(saved) }
                    syncActiveServerSnapshot(saved, compiled)
                    _uiState.update {
                        it.copy(
                            profiles = allLoaded.map { p -> p.meta },
                            allProfiles = allLoaded,
                            activeProfile = saved,
                            compiledYaml = compiled,
                            isLoading = false,
                            toastEvent = makeToast("已混入 ${summary.addedGroups} 个策略组 · ${summary.addedRules} 条规则")
                        )
                    }
                }.onFailure { err ->
                    _uiState.update {
                        it.copy(isLoading = false, toastEvent = makeToast("混入失败：${err.message}", isError = true))
                    }
                }
            }
        }
    }

    fun syncProfileFromGlobalPool(profileId: String) {
        viewModelScope.launch {
            ioMutex.withLock {
                _uiState.update { it.copy(isLoading = true) }
                runCatching {
                    val allExisting = cachedProfiles.ifEmpty { repository.loadAllProfiles() }
                    val target = allExisting.firstOrNull { it.meta.id == profileId }
                        ?: throw IllegalStateException("配置不存在")
                    val pool = withContext(Dispatchers.Default) { ConfigEngine.buildGlobalNodePool(allExisting) }
                    val (synced, changedCount) = withContext(Dispatchers.Default) {
                        ConfigEngine.syncNodesFromPool(target, pool)
                    }
                    val saved = repository.saveProfile(synced)
                    val allLoaded = upsertCachedProfile(saved)
                    val freshPool = withContext(Dispatchers.Default) { ConfigEngine.buildGlobalNodePool(allLoaded) }
                    val isActive = _uiState.value.activeProfile?.meta?.id == saved.meta.id
                    val compiled = if (isActive) {
                        withContext(Dispatchers.Default) { ConfigEngine.compileConfig(saved) }
                    } else {
                        _uiState.value.compiledYaml
                    }
                    if (isActive) {
                        syncActiveServerSnapshot(saved, compiled)
                    } else {
                        localServer.removeProfileSnapshot(saved.meta.id)
                    }
                    _uiState.update {
                        it.copy(
                            profiles = allLoaded.map { p -> p.meta },
                            allProfiles = allLoaded,
                            globalNodePool = freshPool,
                            activeProfile = if (isActive) saved else it.activeProfile,
                            compiledYaml = compiled,
                            isLoading = false,
                            toastEvent = makeToast(
                                if (changedCount > 0) "已从节点池更新 $changedCount 个节点" else "节点已是最新状态"
                            )
                        )
                    }
                }.onFailure { err ->
                    _uiState.update {
                        it.copy(isLoading = false, toastEvent = makeToast("同步节点池失败：${err.message}", isError = true))
                    }
                }
            }
        }
    }

    fun testPoolNodeLatency(poolKey: String) {
        val entry = _uiState.value.globalNodePool.firstOrNull { it.key == poolKey } ?: return
        viewModelScope.launch {
            _uiState.update { state ->
                state.copy(poolLatencies = state.poolLatencies + (poolKey to LatencyResult(testing = true)))
            }
            val result = NodeNetworkTools.testTcpLatency(entry.node.server, entry.node.port)
            _uiState.update { state ->
                state.copy(poolLatencies = state.poolLatencies + (poolKey to result))
            }
        }
    }

    fun testGlobalPoolLatencies(poolKeys: List<String>) {
        val byKey = _uiState.value.globalNodePool.associateBy { it.key }
        val targets = poolKeys.mapNotNull { byKey[it] }
        if (targets.isEmpty()) return

        poolLatencyTestJob?.cancel()
        poolLatencyTestJob = viewModelScope.launch {
            val total = targets.size
            val doneCounter = AtomicInteger(0)
            val pendingUpdates = ConcurrentHashMap<String, LatencyResult>()
            var okCount = 0

            _uiState.update { state ->
                val marking = targets.associate { it.key to LatencyResult(testing = true) }
                state.copy(
                    isTestingPoolLatencies = true,
                    poolLatencyProgress = 0 to total,
                    poolLatencies = state.poolLatencies + marking
                )
            }

            try {
                coroutineScope {
                    val ticker = launch {
                        while (isActive) {
                            delay(100L)
                            flushPoolLatencies(pendingUpdates, doneCounter.get(), total)
                        }
                    }
                    val semaphore = Semaphore(8)
                    val results = targets.map { entry ->
                        async(Dispatchers.IO) {
                            semaphore.withPermit {
                                val res = NodeNetworkTools.testTcpLatency(entry.node.server, entry.node.port)
                                pendingUpdates[entry.key] = res
                                doneCounter.incrementAndGet()
                                res
                            }
                        }
                    }.awaitAll()
                    ticker.cancel()
                    okCount = results.count { it.latencyMs != null }
                }
                flushPoolLatencies(pendingUpdates, total, total)
                _uiState.update {
                    it.copy(
                        isTestingPoolLatencies = false,
                        poolLatencyProgress = null,
                        toastEvent = makeToast("节点池测速完成：$okCount 可达，${total - okCount} 超时")
                    )
                }
            } catch (_: CancellationException) {
                settleCancelledPoolLatencies(pendingUpdates)
            } finally {
                poolLatencyTestJob = null
            }
        }
    }

    fun cancelPoolLatencyTest() {
        val wasRunning = poolLatencyTestJob?.isActive == true
        poolLatencyTestJob?.cancel()
        poolLatencyTestJob = null
        if (wasRunning || _uiState.value.isTestingPoolLatencies) {
            settleCancelledPoolLatencies(emptyMap())
        }
    }

    private fun flushPoolLatencies(pending: ConcurrentHashMap<String, LatencyResult>, done: Int, total: Int) {
        if (pending.isEmpty() && _uiState.value.poolLatencyProgress?.first == done) return
        val batch = HashMap<String, LatencyResult>()
        val iter = pending.entries.iterator()
        while (iter.hasNext()) {
            val entry = iter.next()
            batch[entry.key] = entry.value
            iter.remove()
        }
        _uiState.update { state ->
            state.copy(
                poolLatencies = if (batch.isEmpty()) state.poolLatencies else state.poolLatencies + batch,
                poolLatencyProgress = done to total
            )
        }
    }

    private fun settleCancelledPoolLatencies(pending: Map<String, LatencyResult>) {
        _uiState.update { state ->
            val merged = (state.poolLatencies + pending).toMutableMap()
            val iter = merged.entries.iterator()
            while (iter.hasNext()) {
                val entry = iter.next()
                if (entry.value.testing) {
                    if (entry.value.latencyMs != null) {
                        entry.setValue(entry.value.copy(testing = false))
                    } else {
                        iter.remove()
                    }
                }
            }
            state.copy(
                isTestingPoolLatencies = false,
                poolLatencyProgress = null,
                poolLatencies = merged
            )
        }
    }

    // --- Extra Node Subscriptions ---

    suspend fun addOrUpdateNodeSubscription(
        existingId: String?,
        name: String,
        url: String,
        namePrefix: String = "",
        autoAddToGroups: List<String> = emptyList()
    ): Boolean {
        val cleanUrl = url.trim()
        if (cleanUrl.isBlank()) {
            postMessage("请输入订阅链接", isError = true)
            return false
        }
        return ioMutex.withLock {
            val (profile, _) = getOrCreateActiveProfile()
            _uiState.update { it.copy(isLoading = true) }
            runCatching {
                val (rawContent, userinfo) = repository.fetchSubscriptionWithHeaders(cleanUrl)
                val sub = NodeSubscription(
                    id = existingId ?: UUID.randomUUID().toString().take(8),
                    name = name.trim().ifBlank { "节点订阅" },
                    url = cleanUrl,
                    namePrefix = if (namePrefix.isBlank()) "" else namePrefix.trimStart(),
                    autoAddToGroups = autoAddToGroups.distinct(),
                    userinfo = userinfo
                )
                val (updated, summary) = withContext(Dispatchers.Default) {
                    ConfigEngine.applyNodeSubscription(profile, sub, rawContent)
                }
                val saved = repository.saveProfile(updated)
                val allLoaded = upsertCachedProfile(saved)
                val pool = withContext(Dispatchers.Default) { ConfigEngine.buildGlobalNodePool(allLoaded) }
                val compiled = withContext(Dispatchers.Default) { ConfigEngine.compileConfig(saved) }
                syncActiveServerSnapshot(saved, compiled)
                val skipNote = if (summary.skippedCount > 0) "，跳过 ${summary.skippedCount} 条" else ""
                _uiState.update {
                    it.copy(
                        profiles = allLoaded.map { p -> p.meta },
                        allProfiles = allLoaded,
                        globalNodePool = pool,
                        activeProfile = saved,
                        compiledYaml = compiled,
                        isLoading = false,
                        toastEvent = makeToast("已同步「${sub.name}」：${summary.totalNodes} 节点（+${summary.addedCount}/-${summary.removedCount}$skipNote）")
                    )
                }
                true
            }.getOrElse { err ->
                _uiState.update {
                    it.copy(isLoading = false, toastEvent = makeToast("节点订阅失败：${err.message}", isError = true))
                }
                false
            }
        }
    }

    fun refreshNodeSubscription(subscriptionId: String) {
        viewModelScope.launch {
            ioMutex.withLock {
                val profile = _uiState.value.activeProfile ?: return@withLock
                val sub = profile.nodeSubscriptions.firstOrNull { it.id == subscriptionId } ?: return@withLock
                _uiState.update { it.copy(isLoading = true) }
                runCatching {
                    val (rawContent, userinfo) = repository.fetchSubscriptionWithHeaders(sub.url)
                    val targetSub = sub.copy(userinfo = userinfo.ifBlank { sub.userinfo })
                    val (updated, summary) = withContext(Dispatchers.Default) {
                        ConfigEngine.applyNodeSubscription(profile, targetSub, rawContent)
                    }
                    val saved = repository.saveProfile(updated)
                    val allLoaded = upsertCachedProfile(saved)
                    val pool = withContext(Dispatchers.Default) { ConfigEngine.buildGlobalNodePool(allLoaded) }
                    val compiled = withContext(Dispatchers.Default) { ConfigEngine.compileConfig(saved) }
                    syncActiveServerSnapshot(saved, compiled)
                    _uiState.update {
                        it.copy(
                            profiles = allLoaded.map { p -> p.meta },
                            allProfiles = allLoaded,
                            globalNodePool = pool,
                            activeProfile = saved,
                            compiledYaml = compiled,
                            isLoading = false,
                            toastEvent = makeToast("已更新「${sub.name}」：${summary.totalNodes} 节点（+${summary.addedCount}/-${summary.removedCount}）")
                        )
                    }
                }.onFailure { err ->
                    _uiState.update {
                        it.copy(isLoading = false, toastEvent = makeToast("更新「${sub.name}」失败：${err.message}", isError = true))
                    }
                }
            }
        }
    }

    fun refreshAllNodeSubscriptions() {
        viewModelScope.launch {
            ioMutex.withLock {
                val initial = _uiState.value.activeProfile ?: return@withLock
                if (initial.nodeSubscriptions.isEmpty()) {
                    postMessage("当前配置暂无节点订阅")
                    return@withLock
                }
                _uiState.update { it.copy(isLoading = true) }
                var current = initial
                var successCount = 0
                var failCount = 0
                var addedTotal = 0
                var removedTotal = 0
                for (sub in initial.nodeSubscriptions) {
                    val res = runCatching {
                        val (rawContent, userinfo) = repository.fetchSubscriptionWithHeaders(sub.url)
                        val targetSub = sub.copy(userinfo = userinfo.ifBlank { sub.userinfo })
                        withContext(Dispatchers.Default) {
                            ConfigEngine.applyNodeSubscription(current, targetSub, rawContent)
                        }
                    }
                    res.onSuccess { (updated, summary) ->
                        current = updated
                        successCount++
                        addedTotal += summary.addedCount
                        removedTotal += summary.removedCount
                    }.onFailure {
                        failCount++
                    }
                }
                runCatching {
                    val saved = repository.saveProfile(current)
                    val allLoaded = upsertCachedProfile(saved)
                    val pool = withContext(Dispatchers.Default) { ConfigEngine.buildGlobalNodePool(allLoaded) }
                    val compiled = withContext(Dispatchers.Default) { ConfigEngine.compileConfig(saved) }
                    syncActiveServerSnapshot(saved, compiled)
                    val failNote = if (failCount > 0) "，$failCount 个失败" else ""
                    _uiState.update {
                        it.copy(
                            profiles = allLoaded.map { p -> p.meta },
                            allProfiles = allLoaded,
                            globalNodePool = pool,
                            activeProfile = saved,
                            compiledYaml = compiled,
                            isLoading = false,
                            toastEvent = makeToast("订阅更新完成：成功 $successCount$failNote（+$addedTotal/-$removedTotal）", isError = successCount == 0 && failCount > 0)
                        )
                    }
                }.onFailure { err ->
                    _uiState.update {
                        it.copy(isLoading = false, toastEvent = makeToast("保存订阅更新失败：${err.message}", isError = true))
                    }
                }
            }
        }
    }

    fun deleteNodeSubscription(subscriptionId: String, removeNodes: Boolean) {
        val profile = _uiState.value.activeProfile ?: return
        val sub = profile.nodeSubscriptions.firstOrNull { it.id == subscriptionId } ?: return
        viewModelScope.launch {
            val updated = withContext(Dispatchers.Default) {
                ConfigEngine.removeNodeSubscription(profile, subscriptionId, removeNodes)
            }
            val msg = if (removeNodes) "已删除订阅「${sub.name}」" else "已移除订阅「${sub.name}」，节点已保留"
            saveActiveProfile(updated, msg, rebuildPool = true)
        }
    }

    // --- Latency Testing, Domain <-> IP & Cross-Profile Transfer ---

    fun testNodeLatency(nodeId: String) {
        val node = _uiState.value.activeProfile?.proxies?.firstOrNull { it.id == nodeId } ?: return
        viewModelScope.launch {
            _uiState.update { state ->
                state.copy(nodeLatencies = state.nodeLatencies + (nodeId to LatencyResult(testing = true)))
            }
            val result = NodeNetworkTools.testTcpLatency(node.server, node.port)
            _uiState.update { state ->
                state.copy(nodeLatencies = state.nodeLatencies + (nodeId to result))
            }
        }
    }

    fun testAllNodesLatency(nodeIds: List<String>? = null) {
        val profile = _uiState.value.activeProfile ?: return
        val targets = if (nodeIds == null) {
            profile.proxies
        } else {
            val idSet = nodeIds.toSet()
            profile.proxies.filter { it.id in idSet }
        }
        if (targets.isEmpty()) return

        latencyTestJob?.cancel()
        latencyTestJob = viewModelScope.launch {
            val total = targets.size
            val doneCounter = AtomicInteger(0)
            val pendingUpdates = ConcurrentHashMap<String, LatencyResult>()
            var okCount = 0

            _uiState.update { state ->
                val marking = targets.associate { it.id to LatencyResult(testing = true) }
                state.copy(
                    isTestingLatency = true,
                    latencyProgress = 0 to total,
                    nodeLatencies = state.nodeLatencies + marking
                )
            }

            try {
                coroutineScope {
                    val ticker = launch {
                        while (isActive) {
                            delay(100L)
                            flushNodeLatencies(pendingUpdates, doneCounter.get(), total)
                        }
                    }
                    val semaphore = Semaphore(8)
                    val results = targets.map { node ->
                        async(Dispatchers.IO) {
                            semaphore.withPermit {
                                val res = NodeNetworkTools.testTcpLatency(node.server, node.port)
                                pendingUpdates[node.id] = res
                                doneCounter.incrementAndGet()
                                res
                            }
                        }
                    }.awaitAll()
                    ticker.cancel()
                    okCount = results.count { it.latencyMs != null }
                }
                flushNodeLatencies(pendingUpdates, total, total)
                _uiState.update {
                    it.copy(
                        isTestingLatency = false,
                        latencyProgress = null,
                        toastEvent = makeToast("测速完成：$okCount 可达，${total - okCount} 超时")
                    )
                }
            } catch (_: CancellationException) {
                settleCancelledNodeLatencies(pendingUpdates)
            } finally {
                latencyTestJob = null
            }
        }
    }

    fun cancelLatencyTest() {
        val wasRunning = latencyTestJob?.isActive == true
        latencyTestJob?.cancel()
        latencyTestJob = null
        if (wasRunning || _uiState.value.isTestingLatency) {
            settleCancelledNodeLatencies(emptyMap())
        }
    }

    private fun flushNodeLatencies(pending: ConcurrentHashMap<String, LatencyResult>, done: Int, total: Int) {
        if (pending.isEmpty() && _uiState.value.latencyProgress?.first == done) return
        val batch = HashMap<String, LatencyResult>()
        val iter = pending.entries.iterator()
        while (iter.hasNext()) {
            val entry = iter.next()
            batch[entry.key] = entry.value
            iter.remove()
        }
        _uiState.update { state ->
            state.copy(
                nodeLatencies = if (batch.isEmpty()) state.nodeLatencies else state.nodeLatencies + batch,
                latencyProgress = done to total
            )
        }
    }

    private fun settleCancelledNodeLatencies(pending: Map<String, LatencyResult>) {
        _uiState.update { state ->
            val merged = (state.nodeLatencies + pending).toMutableMap()
            val iter = merged.entries.iterator()
            while (iter.hasNext()) {
                val entry = iter.next()
                if (entry.value.testing) {
                    if (entry.value.latencyMs != null) {
                        entry.setValue(entry.value.copy(testing = false))
                    } else {
                        iter.remove()
                    }
                }
            }
            state.copy(
                isTestingLatency = false,
                latencyProgress = null,
                nodeLatencies = merged
            )
        }
    }

    suspend fun resolveDomainCandidates(domain: String): Result<List<String>> =
        runCatching { NodeNetworkTools.resolveDomainIps(domain) }

    fun convertDomainNodesToIp(nodeIds: Collection<String>, chosenIp: String? = null) {
        if (nodeIds.isEmpty()) return
        val targetIdSet = nodeIds.toSet()
        viewModelScope.launch {
            ioMutex.withLock {
                val profile = _uiState.value.activeProfile ?: return@withLock
                val targets = profile.proxies.filter { it.id in targetIdSet }
                if (targets.isEmpty()) return@withLock

                val cleanChosen = chosenIp?.trim()?.takeIf { it.isNotEmpty() }
                if (cleanChosen == null) {
                    val domainNodes = targets.filter { !NodeNetworkTools.isIpAddress(it.server) }
                    if (domainNodes.isEmpty()) {
                        postMessage("所选节点均已是 IP 地址")
                        return@withLock
                    }
                }

                _uiState.update { it.copy(isLoading = true) }
                runCatching {
                    val ipByNodeId = if (cleanChosen != null) {
                        targets.associate { it.id to cleanChosen }
                    } else {
                        val domainTargets = targets.filter { !NodeNetworkTools.isIpAddress(it.server) }
                        val uniqueDomains = domainTargets.map { it.server.trim() }.distinct()
                        val semaphore = Semaphore(8)
                        val resolvedByDomain = coroutineScope {
                            uniqueDomains.map { domain ->
                                async(Dispatchers.IO) {
                                    semaphore.withPermit {
                                        val ip = runCatching {
                                            NodeNetworkTools.resolveDomainIps(domain).firstOrNull()
                                        }.getOrNull()
                                        domain to ip
                                    }
                                }
                            }.awaitAll().toMap()
                        }
                        domainTargets.mapNotNull { node ->
                            val ip = resolvedByDomain[node.server.trim()]
                            if (ip != null) node.id to ip else null
                        }.toMap()
                    }

                    if (ipByNodeId.isEmpty()) {
                        _uiState.update {
                            it.copy(isLoading = false, toastEvent = makeToast("域名解析失败", isError = true))
                        }
                        return@withLock
                    }

                    val (updatedProxies, convertedCount) = withContext(Dispatchers.Default) {
                        ConfigEngine.replaceNodesServerWithIp(profile.proxies, ipByNodeId)
                    }
                    val saved = repository.saveProfile(profile.copy(proxies = updatedProxies))
                    val allLoaded = upsertCachedProfile(saved)
                    val pool = withContext(Dispatchers.Default) { ConfigEngine.buildGlobalNodePool(allLoaded) }
                    val compiled = withContext(Dispatchers.Default) { ConfigEngine.compileConfig(saved) }
                    syncActiveServerSnapshot(saved, compiled)

                    val domainTargetCount = if (cleanChosen != null) targets.size else targets.count { !NodeNetworkTools.isIpAddress(it.server) }
                    val failedCount = (domainTargetCount - convertedCount).coerceAtLeast(0)
                    val msg = if (cleanChosen != null && targets.size == 1) {
                        "已切换 IP：$cleanChosen"
                    } else {
                        val failNote = if (failedCount > 0) "，$failedCount 个失败" else ""
                        "已转换 $convertedCount 个节点为 IP$failNote"
                    }
                    _uiState.update {
                        it.copy(
                            profiles = allLoaded.map { p -> p.meta },
                            allProfiles = allLoaded,
                            globalNodePool = pool,
                            activeProfile = saved,
                            compiledYaml = compiled,
                            isLoading = false,
                            toastEvent = makeToast(msg)
                        )
                    }
                }.onFailure { err ->
                    _uiState.update {
                        it.copy(isLoading = false, toastEvent = makeToast("域名转 IP 失败：${err.message}", isError = true))
                    }
                }
            }
        }
    }

    fun convertNodeDomainToIp(nodeId: String, chosenIp: String? = null) {
        convertDomainNodesToIp(listOf(nodeId), chosenIp)
    }

    fun convertAllDomainNodesToIp() {
        val profile = _uiState.value.activeProfile ?: return
        val domainIds = profile.proxies.filter { !NodeNetworkTools.isIpAddress(it.server) }.map { it.id }
        if (domainIds.isEmpty()) {
            postMessage("所有节点均已是 IP 地址")
            return
        }
        convertDomainNodesToIp(domainIds)
    }

    fun restoreNodesDomain(nodeIds: Collection<String>) {
        if (nodeIds.isEmpty()) return
        val idSet = nodeIds.toSet()
        viewModelScope.launch {
            ioMutex.withLock {
                val profile = _uiState.value.activeProfile ?: return@withLock
                _uiState.update { it.copy(isLoading = true) }
                runCatching {
                    val (updatedProxies, restoredCount) = withContext(Dispatchers.Default) {
                        ConfigEngine.restoreNodesDomain(profile.proxies, idSet)
                    }
                    if (restoredCount == 0) {
                        _uiState.update {
                            it.copy(isLoading = false, toastEvent = makeToast("没有可恢复原域名的节点"))
                        }
                        return@withLock
                    }
                    val saved = repository.saveProfile(profile.copy(proxies = updatedProxies))
                    val allLoaded = upsertCachedProfile(saved)
                    val pool = withContext(Dispatchers.Default) { ConfigEngine.buildGlobalNodePool(allLoaded) }
                    val compiled = withContext(Dispatchers.Default) { ConfigEngine.compileConfig(saved) }
                    syncActiveServerSnapshot(saved, compiled)
                    _uiState.update {
                        it.copy(
                            profiles = allLoaded.map { p -> p.meta },
                            allProfiles = allLoaded,
                            globalNodePool = pool,
                            activeProfile = saved,
                            compiledYaml = compiled,
                            isLoading = false,
                            toastEvent = makeToast("已恢复 $restoredCount 个节点原域名")
                        )
                    }
                }.onFailure { err ->
                    _uiState.update {
                        it.copy(isLoading = false, toastEvent = makeToast("恢复域名失败：${err.message}", isError = true))
                    }
                }
            }
        }
    }

    suspend fun loadProfileForPicker(profileId: String): SplitProfile? =
        cachedProfiles.firstOrNull { it.meta.id == profileId }
            ?: runCatching { repository.loadProfile(profileId) }.getOrNull()

    fun batchTransferNodes(
        nodeIds: Set<String>,
        targetProfileId: String,
        move: Boolean,
        targetGroups: List<String> = emptyList()
    ) {
        if (nodeIds.isEmpty()) return
        viewModelScope.launch {
            ioMutex.withLock {
                val active = _uiState.value.activeProfile ?: return@withLock
                if (active.meta.id == targetProfileId) {
                    postMessage("目标配置不能与当前配置相同", isError = true)
                    return@withLock
                }
                val selected = active.proxies.filter { it.id in nodeIds }
                if (selected.isEmpty()) return@withLock
                _uiState.update { it.copy(isLoading = true) }
                runCatching {
                    val target = cachedProfiles.firstOrNull { it.meta.id == targetProfileId }
                        ?: repository.loadProfile(targetProfileId)
                        ?: throw IllegalStateException("目标配置不存在")
                    val updatedTarget = withContext(Dispatchers.Default) {
                        var acc = target
                        for (node in selected.reversed()) {
                            val (nextTarget, _) = ConfigEngine.copyNodeToProfile(acc, node, targetGroups)
                            acc = nextTarget
                        }
                        acc
                    }
                    val savedTarget = repository.saveProfile(updatedTarget)
                    upsertCachedProfile(savedTarget)
                    localServer.removeProfileSnapshot(savedTarget.meta.id)

                    val nextActive = if (move) {
                        val stripped = withContext(Dispatchers.Default) {
                            removeNodesFromProfile(active, nodeIds)
                        }
                        repository.saveProfile(stripped)
                    } else {
                        active
                    }
                    val allLoaded = if (move) upsertCachedProfile(nextActive) else cachedProfiles
                    val pool = withContext(Dispatchers.Default) { ConfigEngine.buildGlobalNodePool(allLoaded) }
                    val compiled = if (move) {
                        withContext(Dispatchers.Default) { ConfigEngine.compileConfig(nextActive) }
                    } else {
                        _uiState.value.compiledYaml
                    }
                    if (move) syncActiveServerSnapshot(nextActive, compiled)
                    val actionText = if (move) "移动" else "复制"
                    _uiState.update {
                        it.copy(
                            profiles = allLoaded.map { p -> p.meta },
                            allProfiles = allLoaded,
                            globalNodePool = pool,
                            activeProfile = nextActive,
                            compiledYaml = compiled,
                            isLoading = false,
                            toastEvent = makeToast("已${actionText} ${selected.size} 个节点到「${savedTarget.meta.name}」")
                        )
                    }
                }.onFailure { err ->
                    _uiState.update {
                        it.copy(isLoading = false, toastEvent = makeToast("转移节点失败：${err.message}", isError = true))
                    }
                }
            }
        }
    }

    fun transferNodeToProfile(
        nodeId: String,
        targetProfileId: String,
        move: Boolean,
        targetGroups: List<String> = emptyList()
    ) {
        batchTransferNodes(setOf(nodeId), targetProfileId, move, targetGroups)
    }

    fun importNodesFromProfile(
        sourceProfileId: String,
        nodeIds: Set<String>,
        targetGroups: List<String> = emptyList()
    ) {
        if (nodeIds.isEmpty()) return
        viewModelScope.launch {
            ioMutex.withLock {
                val active = _uiState.value.activeProfile ?: return@withLock
                if (active.meta.id == sourceProfileId) return@withLock
                _uiState.update { it.copy(isLoading = true) }
                runCatching {
                    val source = cachedProfiles.firstOrNull { it.meta.id == sourceProfileId }
                        ?: repository.loadProfile(sourceProfileId)
                        ?: throw IllegalStateException("来源配置不存在")
                    val selected = source.proxies.filter { it.id in nodeIds }
                    if (selected.isEmpty()) throw IllegalArgumentException("未选择有效节点")

                    val updated = withContext(Dispatchers.Default) {
                        var acc = active
                        for (node in selected.reversed()) {
                            val (next, _) = ConfigEngine.copyNodeToProfile(acc, node, targetGroups)
                            acc = next
                        }
                        acc
                    }
                    val saved = repository.saveProfile(updated)
                    val allLoaded = upsertCachedProfile(saved)
                    val pool = withContext(Dispatchers.Default) { ConfigEngine.buildGlobalNodePool(allLoaded) }
                    val compiled = withContext(Dispatchers.Default) { ConfigEngine.compileConfig(saved) }
                    syncActiveServerSnapshot(saved, compiled)
                    _uiState.update {
                        it.copy(
                            profiles = allLoaded.map { p -> p.meta },
                            allProfiles = allLoaded,
                            globalNodePool = pool,
                            activeProfile = saved,
                            compiledYaml = compiled,
                            isLoading = false,
                            toastEvent = makeToast("已引入 ${selected.size} 个节点")
                        )
                    }
                }.onFailure { err ->
                    _uiState.update {
                        it.copy(isLoading = false, toastEvent = makeToast("引入节点失败：${err.message}", isError = true))
                    }
                }
            }
        }
    }

    // --- Node & Relay Operations ---

    suspend fun addNodeFromUri(
        uriText: String,
        targetGroups: List<String> = emptyList()
    ): Boolean {
        return ioMutex.withLock {
            val (profile, autoCreated) = withContext(Dispatchers.Default) { getOrCreateActiveProfile() }
            runCatching {
                val (updatedProfile, addedCount, firstName) = withContext(Dispatchers.Default) {
                    val parsedList = ProxyUriParser.parseBatch(uriText)
                    if (parsedList.isEmpty()) throw IllegalArgumentException("请输入有效节点链接")
                    val existingNames = profile.proxies.map { it.name }.toMutableSet()
                    val deduped = parsedList.map { candidate ->
                        val unique = ConfigEngine.ensureUniqueNodeName(candidate, existingNames)
                        existingNames.add(unique.name)
                        unique
                    }
                    val effectiveGroups = when {
                        targetGroups.isNotEmpty() -> targetGroups
                        autoCreated -> profile.proxyGroups.map { it.name }
                        else -> emptyList()
                    }
                    val updatedGroups = appendNodesToGroups(profile.proxyGroups, deduped.map { it.name }, effectiveGroups)
                    Triple(
                        profile.copy(proxies = deduped + profile.proxies, proxyGroups = updatedGroups),
                        deduped.size,
                        deduped.first().name
                    )
                }
                val msg = if (addedCount == 1) "已添加：$firstName" else "已添加 $addedCount 个节点"
                persistProfileLocked(updatedProfile, msg, rebuildPool = true)
                true
            }.getOrElse { err ->
                postMessage("链接解析失败：${err.message}", isError = true)
                false
            }
        }
    }

    suspend fun addNodeFromYaml(
        yamlText: String,
        targetGroups: List<String> = emptyList()
    ): Boolean {
        return ioMutex.withLock {
            val (profile, autoCreated) = withContext(Dispatchers.Default) { getOrCreateActiveProfile() }
            runCatching {
                val (updatedProfile, addedCount, firstName) = withContext(Dispatchers.Default) {
                    val parsedList = ConfigEngine.parseNodesFromYaml(yamlText, NodeSource.CUSTOM)
                    val existingNames = profile.proxies.map { it.name }.toMutableSet()
                    val deduped = parsedList.map { candidate ->
                        val unique = ConfigEngine.ensureUniqueNodeName(candidate, existingNames)
                        existingNames.add(unique.name)
                        unique
                    }
                    val effectiveGroups = when {
                        targetGroups.isNotEmpty() -> targetGroups
                        autoCreated -> profile.proxyGroups.map { it.name }
                        else -> emptyList()
                    }
                    val updatedGroups = appendNodesToGroups(profile.proxyGroups, deduped.map { it.name }, effectiveGroups)
                    Triple(
                        profile.copy(proxies = deduped + profile.proxies, proxyGroups = updatedGroups),
                        deduped.size,
                        deduped.first().name
                    )
                }
                val msg = if (addedCount == 1) "已添加：$firstName" else "已添加 $addedCount 个节点"
                persistProfileLocked(updatedProfile, msg, rebuildPool = true)
                true
            }.getOrElse { err ->
                postMessage("YAML 解析失败：${err.message}", isError = true)
                false
            }
        }
    }

    fun updateNodeBasic(
        nodeId: String,
        newName: String,
        newServer: String,
        newPort: Int,
        newUdp: Boolean,
        newDialerProxy: String?
    ) {
        val profile = _uiState.value.activeProfile ?: return
        val currentGroups = profile.proxyGroups
            .filter { g -> profile.proxies.firstOrNull { it.id == nodeId }?.name in g.proxies }
            .map { it.name }
        updateNodeWithGroups(nodeId, newName, newServer, newPort, newUdp, newDialerProxy, currentGroups)
    }

    fun updateNodeWithGroups(
        nodeId: String,
        newName: String,
        newServer: String,
        newPort: Int,
        newUdp: Boolean,
        newDialerProxy: String?,
        selectedGroups: List<String>
    ) {
        viewModelScope.launch {
            ioMutex.withLock {
                val profile = _uiState.value.activeProfile ?: return@withLock
                val oldNode = profile.proxies.firstOrNull { it.id == nodeId } ?: return@withLock
                runCatching {
                    val (updatedProfile, newNodeId) = withContext(Dispatchers.Default) {
                        val cleanNewName = newName.trim().ifBlank { oldNode.name }
                        val renamed = oldNode.name != cleanNewName
                        var updatedNodeId = oldNode.id

                        var updatedProxies = profile.proxies.map { node ->
                            if (node.id == nodeId) {
                                val next = ConfigEngine.updateNodeBasicFields(
                                    node = node,
                                    newName = cleanNewName,
                                    newServer = newServer,
                                    newPort = newPort,
                                    newUdp = newUdp,
                                    newDialerProxy = newDialerProxy
                                ).copy(
                                    originProfileId = node.originProfileId,
                                    originProfileName = node.originProfileName
                                )
                                updatedNodeId = next.id
                                next
                            } else {
                                node
                            }
                        }

                        var updatedGroups = profile.proxyGroups
                        if (renamed) {
                            updatedProxies = updatedProxies.map { n ->
                                if (n.dialerProxy == oldNode.name) {
                                    ConfigEngine.updateNodeBasicFields(n, n.name, n.server, n.port, n.udp, cleanNewName)
                                } else {
                                    n
                                }
                            }
                            updatedGroups = replaceMemberInGroups(updatedGroups, oldNode.name, cleanNewName)
                        }

                        val selectedSet = selectedGroups.toSet()
                        updatedGroups = updatedGroups.map { group ->
                            val shouldHave = group.name in selectedSet
                            val currentlyHas = cleanNewName in group.proxies
                            when {
                                shouldHave && !currentlyHas -> ConfigEngine.buildProxyGroup(
                                    id = group.id,
                                    name = group.name,
                                    type = group.type,
                                    proxies = group.proxies + cleanNewName,
                                    url = group.url,
                                    interval = group.interval,
                                    existingRawYaml = group.rawYaml,
                                    enabled = group.enabled
                                )
                                !shouldHave && currentlyHas -> ConfigEngine.buildProxyGroup(
                                    id = group.id,
                                    name = group.name,
                                    type = group.type,
                                    proxies = group.proxies.filterNot { it == cleanNewName },
                                    url = group.url,
                                    interval = group.interval,
                                    existingRawYaml = group.rawYaml,
                                    enabled = group.enabled
                                )
                                else -> group
                            }
                        }

                        profile.copy(proxies = updatedProxies, proxyGroups = updatedGroups) to updatedNodeId
                    }
                    if (oldNode.id != newNodeId) {
                        migrateLatencyKey(oldNode.id, newNodeId)
                    }
                    persistProfileLocked(updatedProfile, "节点已保存", rebuildPool = true)
                }.onFailure { err ->
                    postMessage("保存节点失败：${err.message}", isError = true)
                }
            }
        }
    }

    suspend fun updateNodeRawYaml(nodeId: String, newRawYaml: String): Boolean {
        return ioMutex.withLock {
            val profile = _uiState.value.activeProfile ?: return@withLock false
            val existing = profile.proxies.firstOrNull { it.id == nodeId } ?: return@withLock false
            runCatching {
                val (updatedProfile, newNodeId) = withContext(Dispatchers.Default) {
                    val parsedBase = ConfigEngine.parseNodeFromYaml(newRawYaml, existing.source, existing.subscriptionId)
                    val preservedOriginal = if (NodeNetworkTools.isIpAddress(parsedBase.server)) {
                        existing.originalDomain
                    } else {
                        null
                    }
                    val parsed = parsedBase.copy(
                        originProfileId = existing.originProfileId,
                        originProfileName = existing.originProfileName,
                        originalDomain = preservedOriginal
                    )
                    var updatedProxies = profile.proxies.map { if (it.id == nodeId) parsed else it }
                    var updatedGroups = profile.proxyGroups
                    if (existing.name != parsed.name) {
                        updatedProxies = updatedProxies.map { n ->
                            if (n.dialerProxy == existing.name) {
                                ConfigEngine.updateNodeBasicFields(n, n.name, n.server, n.port, n.udp, parsed.name)
                            } else {
                                n
                            }
                        }
                        updatedGroups = replaceMemberInGroups(updatedGroups, existing.name, parsed.name)
                    }
                    profile.copy(proxies = updatedProxies, proxyGroups = updatedGroups) to parsed.id
                }
                if (existing.id != newNodeId) {
                    migrateLatencyKey(existing.id, newNodeId)
                }
                persistProfileLocked(updatedProfile, "节点 YAML 已保存", rebuildPool = true)
                true
            }.getOrElse { err ->
                postMessage("YAML 格式有误：${err.message}", isError = true)
                false
            }
        }
    }

    fun swapNodesInMemory(fromIndex: Int, toIndex: Int) {
        _uiState.update { state ->
            val profile = state.activeProfile ?: return@update state
            if (fromIndex !in profile.proxies.indices || toIndex !in profile.proxies.indices) return@update state
            val list = profile.proxies.toMutableList()
            val item = list.removeAt(fromIndex)
            list.add(toIndex, item)
            state.copy(activeProfile = profile.copy(proxies = list))
        }
    }

    fun swapProxyGroupsInMemory(fromIndex: Int, toIndex: Int) {
        _uiState.update { state ->
            val profile = state.activeProfile ?: return@update state
            if (fromIndex !in profile.proxyGroups.indices || toIndex !in profile.proxyGroups.indices) return@update state
            val list = profile.proxyGroups.toMutableList()
            val item = list.removeAt(fromIndex)
            list.add(toIndex, item)
            state.copy(activeProfile = profile.copy(proxyGroups = list))
        }
    }

    fun persistCurrentOrder() {
        persistCurrentNodeOrder()
    }

    fun persistCurrentNodeOrder() {
        val profile = _uiState.value.activeProfile ?: return
        saveNodeOrderOnly(profile, null)
    }

    fun moveNode(nodeId: String, delta: Int) {
        val profile = _uiState.value.activeProfile ?: return
        val list = profile.proxies.toMutableList()
        val idx = list.indexOfFirst { it.id == nodeId }
        val targetIdx = idx + delta
        if (idx < 0 || targetIdx !in list.indices) return
        val item = list.removeAt(idx)
        list.add(targetIdx, item)
        saveNodeOrderOnly(profile.copy(proxies = list), null)
    }

    fun bindRelayToNodes(exitNodeIds: Set<String>, entryProxy: String) {
        batchRebindRelay(exitNodeIds, entryProxy)
    }

    fun clearNodeRelay(nodeId: String) {
        batchRebindRelay(setOf(nodeId), null)
    }

    fun batchRebindRelay(exitNodeIds: Set<String>, newEntryProxy: String?) {
        if (exitNodeIds.isEmpty()) return
        val cleanEntry = newEntryProxy?.trim()?.ifBlank { null }
        viewModelScope.launch {
            val profile = _uiState.value.activeProfile ?: return@launch
            val updatedNodes = withContext(Dispatchers.Default) {
                ConfigEngine.applyDialerProxy(profile.proxies, exitNodeIds, cleanEntry)
            }
            val msg = if (cleanEntry == null) {
                "已取消 ${exitNodeIds.size} 个节点的中转"
            } else {
                "已为 ${exitNodeIds.size} 个节点绑定中转：$cleanEntry"
            }
            saveActiveProfile(profile.copy(proxies = updatedNodes), msg, rebuildPool = true)
        }
    }

    fun deleteNode(nodeId: String) {
        batchDeleteNodes(setOf(nodeId))
    }

    fun cleanFailedNodes(failedNodeIds: Collection<String>) {
        if (failedNodeIds.isEmpty()) return
        deleteNodesInternal(failedNodeIds.toSet()) { count -> "已清理 $count 个超时节点" }
    }

    fun batchDeleteNodes(nodeIds: Set<String>) {
        if (nodeIds.isEmpty()) return
        deleteNodesInternal(nodeIds) { count ->
            if (count == 1) "已删除节点" else "已删除 $count 个节点"
        }
    }

    private fun deleteNodesInternal(nodeIds: Set<String>, msgBuilder: (Int) -> String) {
        viewModelScope.launch {
            ioMutex.withLock {
                val profile = _uiState.value.activeProfile ?: return@withLock
                val toDelete = profile.proxies.filter { it.id in nodeIds }
                if (toDelete.isEmpty()) return@withLock
                val updated = withContext(Dispatchers.Default) {
                    removeNodesFromProfile(profile, nodeIds)
                }
                persistProfileLocked(updated, msgBuilder(toDelete.size), rebuildPool = true)
            }
        }
    }

    fun batchAssignGroups(
        nodeIds: Set<String>,
        targetGroups: List<String>,
        addMode: Boolean = true
    ) {
        if (nodeIds.isEmpty() || targetGroups.isEmpty()) return
        viewModelScope.launch {
            ioMutex.withLock {
                val profile = _uiState.value.activeProfile ?: return@withLock
                val targetNames = profile.proxies.filter { it.id in nodeIds }.map { it.name }
                if (targetNames.isEmpty()) return@withLock
                val groupSet = targetGroups.toSet()
                val nameSet = targetNames.toSet()
                val updatedGroups = withContext(Dispatchers.Default) {
                    profile.proxyGroups.map { group ->
                        if (group.name !in groupSet) {
                            group
                        } else {
                            val nextMembers = if (addMode) {
                                (group.proxies + targetNames).distinct()
                            } else {
                                group.proxies.filterNot { it in nameSet }
                            }
                            ConfigEngine.buildProxyGroup(
                                id = group.id,
                                name = group.name,
                                type = group.type,
                                proxies = nextMembers,
                                url = group.url,
                                interval = group.interval,
                                existingRawYaml = group.rawYaml,
                                enabled = group.enabled
                            )
                        }
                    }
                }
                val actionText = if (addMode) "加入" else "移出"
                persistGroupsOnlyLocked(
                    profile.copy(proxyGroups = updatedGroups),
                    "已将 ${targetNames.size} 个节点${actionText} ${targetGroups.size} 个策略组"
                )
            }
        }
    }

    fun batchRenameNodes(
        nodeIds: Set<String>,
        prefix: String = "",
        search: String = "",
        replace: String = ""
    ) {
        if (nodeIds.isEmpty()) return
        if (prefix.isEmpty() && search.isEmpty()) return
        viewModelScope.launch {
            ioMutex.withLock {
                val profile = _uiState.value.activeProfile ?: return@withLock
                val (updatedProfile, renamedCount, idMigrations) = withContext(Dispatchers.Default) {
                    val fixedNames = profile.proxies
                        .filterNot { it.id in nodeIds }
                        .map { it.name }
                        .toMutableSet()
                    val renameMap = LinkedHashMap<String, String>()
                    val idMap = LinkedHashMap<String, String>()
                    val firstPass = profile.proxies.map { node ->
                        if (node.id !in nodeIds) {
                            node
                        } else {
                            var candidate = node.name
                            if (search.isNotEmpty()) {
                                candidate = candidate.replace(search, replace)
                            }
                            if (prefix.isNotEmpty()) {
                                candidate = prefix + candidate
                            }
                            candidate = candidate.trim().ifBlank { node.name }
                            var unique = candidate
                            var suffix = 2
                            while (unique in fixedNames) {
                                unique = "$candidate ($suffix)"
                                suffix++
                            }
                            fixedNames.add(unique)
                            if (unique != node.name) {
                                renameMap[node.name] = unique
                                val updated = ConfigEngine.updateNodeBasicFields(
                                    node = node,
                                    newName = unique,
                                    newServer = node.server,
                                    newPort = node.port,
                                    newUdp = node.udp,
                                    newDialerProxy = node.dialerProxy
                                ).copy(
                                    originProfileId = node.originProfileId,
                                    originProfileName = node.originProfileName
                                )
                                idMap[node.id] = updated.id
                                updated
                            } else {
                                node
                            }
                        }
                    }

                    if (renameMap.isEmpty()) {
                        return@withContext Triple(profile, 0, emptyMap<String, String>())
                    }

                    val cascadedProxies = firstPass.map { n ->
                        val mappedDialer = n.dialerProxy?.let { renameMap[it] }
                        if (mappedDialer != null) {
                            ConfigEngine.updateNodeBasicFields(n, n.name, n.server, n.port, n.udp, mappedDialer).copy(
                                originProfileId = n.originProfileId,
                                originProfileName = n.originProfileName
                            )
                        } else {
                            n
                        }
                    }
                    val updatedGroups = profile.proxyGroups.map { group ->
                        if (group.proxies.any { it in renameMap }) {
                            val nextMembers = group.proxies.map { renameMap[it] ?: it }.distinct()
                            ConfigEngine.buildProxyGroup(
                                id = group.id,
                                name = group.name,
                                type = group.type,
                                proxies = nextMembers,
                                url = group.url,
                                interval = group.interval,
                                existingRawYaml = group.rawYaml,
                                enabled = group.enabled
                            )
                        } else {
                            group
                        }
                    }
                    Triple(profile.copy(proxies = cascadedProxies, proxyGroups = updatedGroups), renameMap.size, idMap)
                }

                if (renamedCount == 0) {
                    postMessage("节点名称无变化")
                    return@withLock
                }
                idMigrations.forEach { (oldId, newId) -> migrateLatencyKey(oldId, newId) }
                persistProfileLocked(updatedProfile, "已重命名 $renamedCount 个节点", rebuildPool = true)
            }
        }
    }

    fun exportNodesToUris(nodeIds: Collection<String>): String {
        val profile = _uiState.value.activeProfile ?: return ""
        val idSet = nodeIds.toSet()
        val selected = profile.proxies.filter { it.id in idSet }
        return ProxyUriParser.nodesToUriList(selected).joinToString("\n")
    }

    fun exportNodeToUri(nodeId: String): String? {
        val node = _uiState.value.activeProfile?.proxies?.firstOrNull { it.id == nodeId } ?: return null
        return ProxyUriParser.nodeToUri(node)
    }

    // --- Proxy Group Operations ---

    fun upsertProxyGroup(
        existingId: String?,
        name: String,
        type: String,
        proxies: List<String>,
        url: String?,
        interval: Int?
    ) {
        viewModelScope.launch {
            ioMutex.withLock {
                val (profile, _) = withContext(Dispatchers.Default) { getOrCreateActiveProfile() }
                val oldGroup = existingId?.let { id -> profile.proxyGroups.firstOrNull { it.id == id } }
                val (updatedProfile, exists, renamedOrCascaded) = withContext(Dispatchers.Default) {
                    val built = if (existingId != null) {
                        ConfigEngine.buildProxyGroup(
                            id = existingId,
                            name = name,
                            type = type,
                            proxies = proxies,
                            url = url,
                            interval = interval,
                            existingRawYaml = oldGroup?.rawYaml,
                            enabled = oldGroup?.enabled ?: true
                        )
                    } else {
                        ConfigEngine.buildProxyGroup(name = name, type = type, proxies = proxies, url = url, interval = interval)
                    }
                    val isUpdate = oldGroup != null
                    var updatedGroups = if (isUpdate) {
                        profile.proxyGroups.map { if (it.id == existingId) built else it }
                    } else {
                        listOf(built) + profile.proxyGroups
                    }

                    var updatedProxies = profile.proxies
                    var updatedRules = profile.rules
                    var updatedSubs = profile.nodeSubscriptions
                    var cascaded = false

                    if (oldGroup != null && oldGroup.name != built.name) {
                        updatedGroups = replaceMemberInGroups(updatedGroups, oldGroup.name, built.name)
                        updatedProxies = updatedProxies.map { n ->
                            if (n.dialerProxy == oldGroup.name) {
                                cascaded = true
                                ConfigEngine.updateNodeBasicFields(n, n.name, n.server, n.port, n.udp, built.name)
                            } else {
                                n
                            }
                        }
                        updatedRules = updatedRules.map { r ->
                            if (r.target == oldGroup.name) {
                                cascaded = true
                                r.copy(target = built.name)
                            } else {
                                r
                            }
                        }
                        updatedSubs = updatedSubs.map { sub ->
                            if (oldGroup.name in sub.autoAddToGroups) {
                                cascaded = true
                                sub.copy(autoAddToGroups = sub.autoAddToGroups.map { if (it == oldGroup.name) built.name else it }.distinct())
                            } else {
                                sub
                            }
                        }
                    }

                    Triple(
                        profile.copy(
                            proxies = updatedProxies,
                            proxyGroups = updatedGroups,
                            rules = updatedRules,
                            nodeSubscriptions = updatedSubs
                        ),
                        isUpdate,
                        cascaded
                    )
                }

                val msg = if (exists) "策略组已保存" else "已新建策略组"
                if (renamedOrCascaded) {
                    persistProfileLocked(updatedProfile, msg, rebuildPool = true)
                } else {
                    persistGroupsOnlyLocked(updatedProfile, msg)
                }
            }
        }
    }

    fun toggleProxyGroup(groupId: String) {
        val profile = _uiState.value.activeProfile ?: return
        val target = profile.proxyGroups.firstOrNull { it.id == groupId } ?: return
        val nextEnabled = !target.enabled
        val updatedGroups = profile.proxyGroups.map { group ->
            if (group.id == groupId) group.copy(enabled = nextEnabled) else group
        }
        val msg = if (nextEnabled) "已启用「${target.name}」" else "已停用「${target.name}」"
        saveGroupsOnly(profile.copy(proxyGroups = updatedGroups), msg)
    }

    fun moveProxyGroup(groupId: String, delta: Int) {
        val profile = _uiState.value.activeProfile ?: return
        val list = profile.proxyGroups.toMutableList()
        val idx = list.indexOfFirst { it.id == groupId }
        val targetIdx = idx + delta
        if (idx < 0 || targetIdx !in list.indices) return
        val item = list.removeAt(idx)
        list.add(targetIdx, item)
        saveGroupsOnly(profile.copy(proxyGroups = list), null)
    }

    fun deleteProxyGroup(groupId: String) {
        viewModelScope.launch {
            ioMutex.withLock {
                val profile = _uiState.value.activeProfile ?: return@withLock
                val target = profile.proxyGroups.firstOrNull { it.id == groupId } ?: return@withLock
                val (updated, touchedNonGroups) = withContext(Dispatchers.Default) {
                    val remainingGroups = removeMemberFromGroups(
                        profile.proxyGroups.filterNot { it.id == groupId },
                        target.name
                    )
                    var nonGroupChanged = false
                    val updatedProxies = profile.proxies.map { n ->
                        if (n.dialerProxy == target.name) {
                            nonGroupChanged = true
                            ConfigEngine.updateNodeBasicFields(n, n.name, n.server, n.port, n.udp, null)
                        } else {
                            n
                        }
                    }
                    val updatedSubs = profile.nodeSubscriptions.map { sub ->
                        if (target.name in sub.autoAddToGroups) {
                            nonGroupChanged = true
                            sub.copy(autoAddToGroups = sub.autoAddToGroups.filterNot { it == target.name })
                        } else {
                            sub
                        }
                    }
                    profile.copy(
                        proxies = updatedProxies,
                        proxyGroups = remainingGroups,
                        nodeSubscriptions = updatedSubs
                    ) to nonGroupChanged
                }
                if (touchedNonGroups) {
                    persistProfileLocked(updated, "已删除策略组「${target.name}」", rebuildPool = true)
                } else {
                    persistGroupsOnlyLocked(updated, "已删除策略组「${target.name}」")
                }
            }
        }
    }

    // --- Rule Operations ---

    fun addRule(rule: RuleEntry) {
        val (profile, autoCreated) = getOrCreateActiveProfile()
        val updated = profile.copy(rules = listOf(rule) + profile.rules)
        if (autoCreated) {
            saveActiveProfile(updated, "已添加规则", rebuildPool = false)
        } else {
            saveRulesOnly(updated, "已添加规则")
        }
    }

    fun updateRule(rule: RuleEntry) {
        val profile = _uiState.value.activeProfile ?: return
        val updated = profile.rules.map { if (it.id == rule.id) rule else it }
        saveRulesOnly(profile.copy(rules = updated), "规则已保存")
    }

    fun toggleRule(ruleId: String) {
        val profile = _uiState.value.activeProfile ?: return
        val updated = profile.rules.map { if (it.id == ruleId) it.copy(enabled = !it.enabled) else it }
        saveRulesOnly(profile.copy(rules = updated), null)
    }

    fun moveRule(ruleId: String, delta: Int) {
        val profile = _uiState.value.activeProfile ?: return
        val list = profile.rules.toMutableList()
        val idx = list.indexOfFirst { it.id == ruleId }
        val targetIdx = idx + delta
        if (idx < 0 || targetIdx !in list.indices) return
        val item = list.removeAt(idx)
        list.add(targetIdx, item)
        saveRulesOnly(profile.copy(rules = list), null)
    }

    fun deleteRule(ruleId: String) {
        val profile = _uiState.value.activeProfile ?: return
        saveRulesOnly(profile.copy(rules = profile.rules.filterNot { it.id == ruleId }), "已删除规则")
    }

    fun batchToggleRules(ruleIds: Set<String>, enabled: Boolean) {
        if (ruleIds.isEmpty()) return
        val profile = _uiState.value.activeProfile ?: return
        val updated = profile.rules.map { if (it.id in ruleIds) it.copy(enabled = enabled) else it }
        val verb = if (enabled) "启用" else "停用"
        saveRulesOnly(profile.copy(rules = updated), "已${verb} ${ruleIds.size} 条规则")
    }

    fun batchRetargetRules(ruleIds: Set<String>, newTarget: String) {
        if (ruleIds.isEmpty() || newTarget.isBlank()) return
        val profile = _uiState.value.activeProfile ?: return
        val cleanTarget = newTarget.trim()
        val updated = profile.rules.map { if (it.id in ruleIds) it.copy(target = cleanTarget) else it }
        saveRulesOnly(profile.copy(rules = updated), "已修改 ${ruleIds.size} 条规则目标为 $cleanTarget")
    }

    fun batchDeleteRules(ruleIds: Set<String>) {
        if (ruleIds.isEmpty()) return
        val profile = _uiState.value.activeProfile ?: return
        val before = profile.rules.size
        val remaining = profile.rules.filterNot { it.id in ruleIds }
        val deleted = before - remaining.size
        if (deleted == 0) return
        saveRulesOnly(profile.copy(rules = remaining), "已删除 $deleted 条规则")
    }

    // --- Local Subscription Server & Export ---

    fun toggleLocalServer() {
        viewModelScope.launch {
            if (localServer.isRunning) {
                withContext(Dispatchers.IO) { localServer.stop() }
                runCatching { SubKeepAliveService.stop(getApplication()) }
                _uiState.update { it.copy(serverRunning = false, toastEvent = makeToast("本机订阅服务已停止")) }
            } else {
                val active = _uiState.value.activeProfile
                syncActiveServerSnapshot(active, _uiState.value.compiledYaml)
                val result = withContext(Dispatchers.IO) { localServer.start(viewModelScope) }
                result
                    .onSuccess { port ->
                        runCatching { SubKeepAliveService.start(getApplication()) }
                        _uiState.update {
                            it.copy(
                                serverRunning = true,
                                serverPort = port,
                                toastEvent = makeToast("本机订阅服务已启动 (127.0.0.1:$port)")
                            )
                        }
                    }
                    .onFailure { err ->
                        postMessage("启动失败：${err.message}", isError = true)
                    }
            }
        }
    }

    suspend fun ensureLocalServerStarted(): Int? {
        if (localServer.isRunning) return localServer.boundPort
        val active = _uiState.value.activeProfile
        syncActiveServerSnapshot(active, _uiState.value.compiledYaml)
        val result = withContext(Dispatchers.IO) { localServer.start(viewModelScope) }
        return result.fold(
            onSuccess = { port ->
                runCatching { SubKeepAliveService.start(getApplication()) }
                _uiState.update { it.copy(serverRunning = true, serverPort = port) }
                port
            },
            onFailure = { err ->
                postMessage("启动失败：${err.message}", isError = true)
                null
            }
        )
    }

    fun getLocalSubUrl(activeAlias: Boolean = false): String? {
        if (activeAlias) return localServer.activeSubscriptionUrl()
        val id = _uiState.value.activeProfile?.meta?.id ?: return null
        return localServer.subscriptionUrl(id)
    }

    suspend fun exportYamlToUri(uri: Uri): Boolean {
        val yaml = _uiState.value.compiledYaml
        return runCatching {
            withContext(Dispatchers.IO) {
                getApplication<Application>().contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(yaml.toByteArray(Charsets.UTF_8))
                } ?: error("无法打开目标文件")
            }
            postMessage("已导出 YAML 文件")
            true
        }.getOrElse { err ->
            postMessage("导出失败：${err.message}", isError = true)
            false
        }
    }

    // --- Internal Persistence Helpers ---

    private fun migrateLatencyKey(oldId: String, newId: String) {
        if (oldId == newId) return
        _uiState.update { state ->
            val oldResult = state.nodeLatencies[oldId] ?: return@update state
            state.copy(nodeLatencies = (state.nodeLatencies - oldId) + (newId to oldResult))
        }
    }

    private fun appendNodesToGroups(
        groups: List<ProxyGroupEntry>,
        nodeNames: List<String>,
        targetGroups: List<String>
    ): List<ProxyGroupEntry> {
        if (nodeNames.isEmpty() || targetGroups.isEmpty()) return groups
        val targetSet = targetGroups.toSet()
        return groups.map { group ->
            if (group.name !in targetSet) {
                group
            } else {
                val existing = group.proxies.toSet()
                val toAdd = nodeNames.filter { it !in existing }
                if (toAdd.isEmpty()) {
                    group
                } else {
                    ConfigEngine.buildProxyGroup(
                        id = group.id,
                        name = group.name,
                        type = group.type,
                        proxies = group.proxies + toAdd,
                        url = group.url,
                        interval = group.interval,
                        existingRawYaml = group.rawYaml,
                        enabled = group.enabled
                    )
                }
            }
        }
    }

    private fun removeNodesFromProfile(profile: SplitProfile, nodeIds: Set<String>): SplitProfile {
        val removedNames = profile.proxies.filter { it.id in nodeIds }.map { it.name }.toSet()
        val remainingProxies = profile.proxies
            .filterNot { it.id in nodeIds }
            .map { n ->
                if (n.dialerProxy in removedNames) {
                    ConfigEngine.updateNodeBasicFields(n, n.name, n.server, n.port, n.udp, null)
                } else {
                    n
                }
            }
        var cleanedGroups = profile.proxyGroups
        for (name in removedNames) {
            cleanedGroups = removeMemberFromGroups(cleanedGroups, name)
        }
        val updatedSubs = profile.nodeSubscriptions.map { sub ->
            sub.copy(nodeCount = remainingProxies.count { it.subscriptionId == sub.id })
        }
        return profile.copy(
            proxies = remainingProxies,
            proxyGroups = cleanedGroups,
            nodeSubscriptions = updatedSubs
        )
    }

    private fun removeMemberFromGroups(
        groups: List<ProxyGroupEntry>,
        removedName: String
    ): List<ProxyGroupEntry> {
        return groups.map { group ->
            if (removedName in group.proxies) {
                val pruned = group.proxies.filterNot { it == removedName }
                ConfigEngine.buildProxyGroup(
                    id = group.id,
                    name = group.name,
                    type = group.type,
                    proxies = pruned,
                    url = group.url,
                    interval = group.interval,
                    existingRawYaml = group.rawYaml,
                    enabled = group.enabled
                )
            } else {
                group
            }
        }
    }

    private fun replaceMemberInGroups(
        groups: List<ProxyGroupEntry>,
        oldName: String,
        newName: String
    ): List<ProxyGroupEntry> {
        return groups.map { group ->
            if (oldName in group.proxies) {
                val replaced = group.proxies.map { if (it == oldName) newName else it }.distinct()
                ConfigEngine.buildProxyGroup(
                    id = group.id,
                    name = group.name,
                    type = group.type,
                    proxies = replaced,
                    url = group.url,
                    interval = group.interval,
                    existingRawYaml = group.rawYaml,
                    enabled = group.enabled
                )
            } else {
                group
            }
        }
    }

    private fun saveActiveProfile(updated: SplitProfile, successMsg: String?, rebuildPool: Boolean) {
        viewModelScope.launch {
            ioMutex.withLock {
                runCatching {
                    persistProfileLocked(updated, successMsg, rebuildPool)
                }.onFailure { err ->
                    postMessage("保存失败：${err.message}", isError = true)
                }
            }
        }
    }

    private fun saveRulesOnly(updated: SplitProfile, successMsg: String?) {
        viewModelScope.launch {
            ioMutex.withLock {
                runCatching {
                    val saved = repository.saveRulesOnly(updated)
                    applySectionSaveResult(saved, successMsg)
                }.onFailure { err ->
                    postMessage("保存规则失败：${err.message}", isError = true)
                }
            }
        }
    }

    private fun saveGroupsOnly(updated: SplitProfile, successMsg: String?) {
        viewModelScope.launch {
            ioMutex.withLock {
                runCatching {
                    persistGroupsOnlyLocked(updated, successMsg)
                }.onFailure { err ->
                    postMessage("保存策略组失败：${err.message}", isError = true)
                }
            }
        }
    }

    private fun saveNodeOrderOnly(updated: SplitProfile, successMsg: String?) {
        viewModelScope.launch {
            ioMutex.withLock {
                runCatching {
                    val saved = repository.saveNodeOrderOnly(updated)
                    applySectionSaveResult(saved, successMsg)
                }.onFailure { err ->
                    postMessage("保存排序失败：${err.message}", isError = true)
                }
            }
        }
    }

    private suspend fun persistGroupsOnlyLocked(updated: SplitProfile, successMsg: String?) {
        val saved = repository.saveGroupsOnly(updated)
        applySectionSaveResult(saved, successMsg)
    }

    private suspend fun applySectionSaveResult(saved: SplitProfile, successMsg: String?) {
        val allLoaded = upsertCachedProfile(saved)
        val compiled = withContext(Dispatchers.Default) { ConfigEngine.compileConfig(saved) }
        syncActiveServerSnapshot(saved, compiled)
        _uiState.update {
            it.copy(
                profiles = allLoaded.map { p -> p.meta },
                allProfiles = allLoaded,
                activeProfile = saved,
                compiledYaml = compiled,
                toastEvent = successMsg?.let { msg -> makeToast(msg) } ?: it.toastEvent
            )
        }
    }

    private suspend fun persistProfileLocked(
        updated: SplitProfile,
        successMsg: String?,
        rebuildPool: Boolean
    ) {
        val saved = repository.saveProfile(updated)
        val allLoaded = upsertCachedProfile(saved)
        val pool = if (rebuildPool) {
            withContext(Dispatchers.Default) { ConfigEngine.buildGlobalNodePool(allLoaded) }
        } else {
            _uiState.value.globalNodePool
        }
        val compiled = withContext(Dispatchers.Default) { ConfigEngine.compileConfig(saved) }
        syncActiveServerSnapshot(saved, compiled)
        _uiState.update {
            it.copy(
                profiles = allLoaded.map { p -> p.meta },
                allProfiles = allLoaded,
                globalNodePool = pool,
                activeProfile = saved,
                compiledYaml = compiled,
                toastEvent = successMsg?.let { msg -> makeToast(msg) } ?: it.toastEvent
            )
        }
    }
}
