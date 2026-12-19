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
import com.configbox.app.model.ConfigTemplate
import com.configbox.app.model.ExternalSubscription
import com.configbox.app.model.GroupOrchestrationMode
import com.configbox.app.model.NodeSelectionMode
import com.configbox.app.model.NodeSource
import com.configbox.app.model.OutputSubscription
import com.configbox.app.model.ProxyNode
import com.configbox.app.model.RuleEntry
import com.configbox.app.model.WorkspaceData
import com.configbox.app.model.WorkspaceSettings
import com.configbox.app.model.newShortId
import com.configbox.app.server.LocalSubServer
import com.configbox.app.server.SubKeepAliveService
import com.configbox.app.sync.ConfigBoxSyncBundle
import com.configbox.app.sync.ConfigBoxSyncManager
import com.configbox.app.sync.SyncImportSummaryUi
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
import java.io.File
import java.net.URI
import java.time.Instant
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

    if (upload == null && download == null && total == null && expire == null) return null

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
    return SubscriptionQuotaUi(label = parts.joinToString(" · "), isExpired = isExpired)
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
    val nodes: List<ProxyNode> = emptyList(),
    val externalSubscriptions: List<ExternalSubscription> = emptyList(),
    val templates: List<ConfigTemplate> = emptyList(),
    val outputs: List<OutputSubscription> = emptyList(),
    val activeOutputId: String = "",
    val compiledYaml: String = "",
    val compiledNodeCounts: Map<String, Int> = emptyMap(),
    val isLoading: Boolean = false,
    val isTestingLatency: Boolean = false,
    val latencyProgress: Pair<Int, Int>? = null,
    val nodeLatencies: Map<String, LatencyResult> = emptyMap(),
    val serverRunning: Boolean = false,
    val serverPort: Int = 18080,
    val toastEvent: ToastEvent? = null
) {
    val activeOutput: OutputSubscription?
        get() = outputs.firstOrNull { it.id == activeOutputId } ?: outputs.firstOrNull()
}

class ConfigBoxViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = ProfileRepository(application)
    private val ioMutex = Mutex()
    private val toastIdSeq = AtomicLong(1L)

    @Volatile
    private var cachedWorkspace: WorkspaceData = WorkspaceData()

    @Volatile
    private var cachedSettings: WorkspaceSettings = WorkspaceSettings()

    private var latencyTestJob: Job? = null

    private val localServer = LocalSubServer(port = 18080) { key ->
        val ws = cachedWorkspace
        val settings = cachedSettings
        val out = when (key) {
            "active" -> ws.outputs.firstOrNull { it.id == settings.activeOutputId } ?: ws.outputs.firstOrNull()
            else -> ws.outputs.firstOrNull { it.id == key }
                ?: ws.outputs.firstOrNull { it.alias.equals(key, ignoreCase = true) }
                ?: ws.outputs.firstOrNull { it.name.equals(key, ignoreCase = true) }
        } ?: return@LocalSubServer null

        val compiled = withContext(Dispatchers.Default) {
            ConfigEngine.compileOutputSubscriptionWithTemplates(out, ws.templates, ws.nodes)
        }
        out.name to compiled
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
        loadWorkspace()
    }

    override fun onCleared() {
        latencyTestJob?.cancel()
        runCatching { syncManager.close() }
        SubKeepAliveService.onStopRequested = null
        localServer.onStopped = null
        localServer.stop()
        runCatching { SubKeepAliveService.stop(getApplication()) }
        super.onCleared()
    }

    fun refreshSyncInbox() {
        viewModelScope.launch { syncManager.refreshInbox() }
    }

    fun clearToast(id: Long? = null) {
        _uiState.update { state ->
            if (id == null || state.toastEvent?.id == id) state.copy(toastEvent = null) else state
        }
    }

    fun postMessage(
        msg: String,
        isError: Boolean = false,
        actionLabel: String? = null,
        onAction: (() -> Unit)? = null
    ) {
        _uiState.update { it.copy(toastEvent = makeToast(msg, isError, actionLabel, onAction)) }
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

    private fun syncLocalServerSnapshots(ws: WorkspaceData, activeId: String, activeYaml: String) {
        localServer.clearSnapshots()
        val activeOut = ws.outputs.firstOrNull { it.id == activeId } ?: ws.outputs.firstOrNull()
        if (activeOut != null) {
            localServer.updateActiveSnapshot(
                profileId = activeOut.id,
                profileName = activeOut.name,
                yamlContent = activeYaml
            )
            val alias = activeOut.alias.trim()
            if (alias.isNotEmpty() && alias != activeOut.id) {
                localServer.updateProfileSnapshot(alias, activeOut.name, activeYaml)
            }
        }
    }

    private suspend fun publishWorkspaceLocked(
        ws: WorkspaceData,
        settings: WorkspaceSettings = cachedSettings,
        toastMsg: String? = null,
        persistSettings: Boolean = false
    ) {
        val savedWs = withContext(Dispatchers.IO) { repository.saveWorkspace(ws) }
        val resolvedActiveId = savedWs.outputs.firstOrNull { it.id == settings.activeOutputId }?.id
            ?: savedWs.outputs.firstOrNull()?.id.orEmpty()
        val nextSettings = settings.copy(activeOutputId = resolvedActiveId)
        if (persistSettings || nextSettings.activeOutputId != cachedSettings.activeOutputId) {
            withContext(Dispatchers.IO) { repository.saveWorkspaceSettings(nextSettings) }
        }
        cachedWorkspace = savedWs
        cachedSettings = nextSettings

        val (activeYaml, nodeCounts) = withContext(Dispatchers.Default) {
            val activeOut = savedWs.outputs.firstOrNull { it.id == resolvedActiveId }
            val yaml = activeOut?.let {
                ConfigEngine.compileOutputSubscriptionWithTemplates(it, savedWs.templates, savedWs.nodes)
            }.orEmpty()
            val counts = savedWs.outputs.associate { out ->
                out.id to ConfigEngine.resolveOutputNodes(out, savedWs.nodes).size
            }
            yaml to counts
        }

        syncLocalServerSnapshots(savedWs, resolvedActiveId, activeYaml)
        _uiState.update { prev ->
            prev.copy(
                nodes = savedWs.nodes,
                externalSubscriptions = savedWs.externalSubscriptions,
                templates = savedWs.templates,
                outputs = savedWs.outputs,
                activeOutputId = resolvedActiveId,
                compiledYaml = activeYaml,
                compiledNodeCounts = nodeCounts,
                isLoading = false,
                toastEvent = toastMsg?.let { makeToast(it) } ?: prev.toastEvent
            )
        }
    }

    fun loadWorkspace() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            runCatching {
                ioMutex.withLock {
                    val (ws, settings) = repository.loadOrMigrateWorkspace()
                    publishWorkspaceLocked(ws, settings)
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(isLoading = false, toastEvent = makeToast("加载工作区失败：${err.message}", isError = true))
                }
            }
        }
    }

    // --- Output Subscriptions ---

    fun selectOutput(outputId: String) {
        viewModelScope.launch {
            ioMutex.withLock {
                val target = cachedWorkspace.outputs.firstOrNull { it.id == outputId } ?: return@withLock
                val nextSettings = cachedSettings.copy(activeOutputId = target.id)
                publishWorkspaceLocked(cachedWorkspace, nextSettings, persistSettings = true)
            }
        }
    }

    fun createOutput(output: OutputSubscription, activate: Boolean = true) {
        viewModelScope.launch {
            ioMutex.withLock {
                val now = System.currentTimeMillis()
                val tplId = output.templateId.trim().ifEmpty {
                    cachedWorkspace.templates.firstOrNull()?.id.orEmpty()
                }
                val cleanOut = output.copy(
                    id = output.id.trim().ifEmpty { newShortId() },
                    name = output.name.trim().ifEmpty { "新建订阅" },
                    alias = output.alias.trim().removeSuffix(".yaml").removeSuffix(".yml"),
                    templateId = tplId,
                    customGroups = ConfigEngine.normalizeProxyGroups(output.customGroups),
                    createdAt = now,
                    updatedAt = now
                )
                val nextWs = cachedWorkspace.copy(outputs = cachedWorkspace.outputs + cleanOut)
                val nextSettings = if (activate) {
                    cachedSettings.copy(activeOutputId = cleanOut.id)
                } else {
                    cachedSettings
                }
                publishWorkspaceLocked(nextWs, nextSettings, toastMsg = "已保存「${cleanOut.name}」", persistSettings = activate)
            }
        }
    }

    suspend fun saveOutputNow(output: OutputSubscription, activate: Boolean = true): OutputSubscription? {
        val cleanName = output.name.trim()
        if (cleanName.isEmpty()) {
            postMessage("配置名称不能为空", isError = true)
            return null
        }
        return ioMutex.withLock {
            val now = System.currentTimeMillis()
            val tplId = output.templateId.trim().ifEmpty {
                cachedWorkspace.templates.firstOrNull()?.id.orEmpty()
            }
            val cleanOut = output.copy(
                id = output.id.trim().ifEmpty { newShortId() },
                name = cleanName,
                alias = output.alias.trim().removeSuffix(".yaml").removeSuffix(".yml"),
                templateId = tplId,
                customGroups = ConfigEngine.normalizeProxyGroups(output.customGroups),
                createdAt = if (output.createdAt <= 0L) now else output.createdAt,
                updatedAt = now
            )
            val exists = cachedWorkspace.outputs.any { it.id == cleanOut.id }
            val nextOutputs = if (exists) {
                cachedWorkspace.outputs.map { if (it.id == cleanOut.id) cleanOut else it }
            } else {
                cachedWorkspace.outputs + cleanOut
            }
            val nextWs = cachedWorkspace.copy(outputs = nextOutputs)
            val nextSettings = if (activate) {
                cachedSettings.copy(activeOutputId = cleanOut.id)
            } else {
                cachedSettings
            }
            publishWorkspaceLocked(nextWs, nextSettings, persistSettings = activate)
            cleanOut
        }
    }

    fun updateOutput(output: OutputSubscription, silent: Boolean = false) {
        val cleanName = output.name.trim()
        if (cleanName.isEmpty()) {
            postMessage("配置名称不能为空", isError = true)
            return
        }
        viewModelScope.launch {
            ioMutex.withLock {
                val now = System.currentTimeMillis()
                val cleanOut = output.copy(
                    id = output.id.trim().ifEmpty { newShortId() },
                    name = cleanName,
                    alias = output.alias.trim().removeSuffix(".yaml").removeSuffix(".yml"),
                    customGroups = ConfigEngine.normalizeProxyGroups(output.customGroups),
                    updatedAt = now
                )
                val exists = cachedWorkspace.outputs.any { it.id == cleanOut.id }
                val nextOutputs = if (exists) {
                    cachedWorkspace.outputs.map { if (it.id == cleanOut.id) cleanOut else it }
                } else {
                    cachedWorkspace.outputs + cleanOut
                }
                val nextWs = cachedWorkspace.copy(outputs = nextOutputs)
                publishWorkspaceLocked(
                    nextWs,
                    cachedSettings,
                    toastMsg = if (silent) null else "配置已保存"
                )
            }
        }
    }

    fun deleteOutput(outputId: String) {
        viewModelScope.launch {
            ioMutex.withLock {
                if (cachedWorkspace.outputs.size <= 1) {
                    postMessage("至少保留一个配置", isError = true)
                    return@withLock
                }
                val nextOutputs = cachedWorkspace.outputs.filterNot { it.id == outputId }
                val nextActiveId = if (cachedSettings.activeOutputId == outputId) {
                    nextOutputs.firstOrNull()?.id.orEmpty()
                } else {
                    cachedSettings.activeOutputId
                }
                publishWorkspaceLocked(
                    cachedWorkspace.copy(outputs = nextOutputs),
                    cachedSettings.copy(activeOutputId = nextActiveId),
                    toastMsg = "已删除配置",
                    persistSettings = true
                )
            }
        }
    }

    suspend fun compileOutputPreview(draft: OutputSubscription): String = withContext(Dispatchers.Default) {
        val ws = cachedWorkspace
        ConfigEngine.compileOutputSubscriptionWithTemplates(draft, ws.templates, ws.nodes)
    }

    fun autoGroupOutputByRegion(outputId: String) {
        viewModelScope.launch {
            ioMutex.withLock {
                val ws = cachedWorkspace
                val output = ws.outputs.firstOrNull { it.id == outputId } ?: return@withLock
                val eligible = ConfigEngine.resolveOutputNodes(output, ws.nodes)
                val regionGroups = ConfigEngine.autoGroupNodesByRegion(eligible)
                if (regionGroups.isEmpty()) {
                    postMessage("未识别到可分组的地区节点")
                    return@withLock
                }
                val regionNames = regionGroups.map { it.name }
                val tpl = ws.templates.firstOrNull { it.id == output.templateId }
                val baseGroups = if (output.groupMode == GroupOrchestrationMode.BOARD && output.customGroups.isNotEmpty()) {
                    output.customGroups.toMutableList()
                } else {
                    ConfigEngine.resolveOutputGroups(output, tpl, eligible).toMutableList()
                }
                for (rg in regionGroups) {
                    val idx = baseGroups.indexOfFirst { it.name == rg.name }
                    if (idx >= 0) {
                        baseGroups[idx] = baseGroups[idx].copy(proxies = rg.proxies)
                    } else {
                        baseGroups.add(rg)
                    }
                }
                if (baseGroups.isNotEmpty()) {
                    val first = baseGroups[0]
                    val injected = (regionNames.filter { it != first.name && it !in first.proxies } + first.proxies).distinct()
                    baseGroups[0] = ConfigEngine.buildProxyGroup(
                        id = first.id,
                        name = first.name,
                        type = first.type,
                        proxies = injected,
                        url = first.url,
                        interval = first.interval,
                        existingRawYaml = first.rawYaml,
                        enabled = first.enabled,
                        includeAllNodes = first.includeAllNodes,
                        filterRegex = first.filterRegex,
                        excludeRegex = first.excludeRegex,
                        dialerProxyGroup = first.dialerProxyGroup
                    )
                }
                val updatedOut = output.copy(
                    groupMode = GroupOrchestrationMode.BOARD,
                    customGroups = ConfigEngine.normalizeProxyGroups(baseGroups),
                    updatedAt = System.currentTimeMillis()
                )
                val nextOutputs = ws.outputs.map { if (it.id == outputId) updatedOut else it }
                publishWorkspaceLocked(ws.copy(outputs = nextOutputs), toastMsg = "已按地区补充分组")
            }
        }
    }

    // --- Strategy Group Pool (Templates) ---

    fun saveTemplate(template: ConfigTemplate, toastMsg: String? = "策略组已保存") {
        val cleanName = template.name.trim()
        if (cleanName.isEmpty()) {
            postMessage("分组来源名称不能为空", isError = true)
            return
        }
        viewModelScope.launch {
            ioMutex.withLock {
                val now = System.currentTimeMillis()
                val cleanTpl = template.copy(
                    id = template.id.trim().ifEmpty { newShortId() },
                    name = cleanName,
                    proxyGroups = ConfigEngine.normalizeProxyGroups(template.proxyGroups),
                    createdAt = if (template.createdAt <= 0L) now else template.createdAt,
                    updatedAt = now
                )
                val exists = cachedWorkspace.templates.any { it.id == cleanTpl.id }
                val nextTemplates = if (exists) {
                    cachedWorkspace.templates.map { if (it.id == cleanTpl.id) cleanTpl else it }
                } else {
                    cachedWorkspace.templates + cleanTpl
                }
                publishWorkspaceLocked(cachedWorkspace.copy(templates = nextTemplates), toastMsg = toastMsg)
            }
        }
    }

    fun deleteTemplate(templateId: String) {
        viewModelScope.launch {
            ioMutex.withLock {
                if (cachedWorkspace.templates.size <= 1) {
                    postMessage("至少保留一个分组来源", isError = true)
                    return@withLock
                }
                val nextTemplates = cachedWorkspace.templates.filterNot { it.id == templateId }
                val fallbackId = nextTemplates.firstOrNull()?.id.orEmpty()
                val nextOutputs = cachedWorkspace.outputs.map { out ->
                    if (out.templateId == templateId) out.copy(templateId = fallbackId) else out
                }
                publishWorkspaceLocked(
                    cachedWorkspace.copy(templates = nextTemplates, outputs = nextOutputs),
                    toastMsg = "已删除分组来源"
                )
            }
        }
    }

    fun createTemplateFromPreset(presetId: String, name: String? = null) {
        viewModelScope.launch {
            ioMutex.withLock {
                val now = System.currentTimeMillis()
                val baseTpl = if (presetId == "blank") {
                    ConfigTemplate(
                        id = newShortId(),
                        name = "自建分组",
                        baseConfigYaml = ConfigEngine.defaultBaseYaml(),
                        proxyGroups = listOf(ConfigEngine.buildProxyGroup(name = "🚀 节点选择", type = "select", proxies = listOf("DIRECT"))),
                        rules = listOf(
                            RuleEntry(type = "GEOIP", payload = "LAN", target = "DIRECT", noResolve = true),
                            RuleEntry(type = "GEOIP", payload = "CN", target = "DIRECT"),
                            RuleEntry(type = "MATCH", payload = "", target = "🚀 节点选择")
                        ),
                        createdAt = now,
                        updatedAt = now
                    )
                } else {
                    val starters = ConfigEngine.defaultStarterTemplates()
                    val found = starters.firstOrNull { it.id == presetId } ?: starters.first()
                    found.copy(id = newShortId(), createdAt = now, updatedAt = now)
                }
                val customName = name?.trim()?.takeIf { it.isNotEmpty() }
                val finalTpl = if (customName != null) baseTpl.copy(name = customName) else baseTpl
                publishWorkspaceLocked(
                    cachedWorkspace.copy(templates = cachedWorkspace.templates + finalTpl),
                    toastMsg = "已添加「${finalTpl.name}」"
                )
            }
        }
    }

    fun importTemplateYaml(
        name: String,
        rawYaml: String,
        alsoImportNodes: Boolean = true,
        alsoCreateOutput: Boolean = false
    ) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            runCatching {
                ioMutex.withLock {
                    val cleanName = name.trim().ifEmpty { "导入配置" }
                    val (tpl, parsedNodes) = withContext(Dispatchers.Default) {
                        ConfigEngine.parseYamlAsTemplate(cleanName, rawYaml)
                    }
                    var nextWs = cachedWorkspace
                    if (alsoImportNodes && parsedNodes.isNotEmpty()) {
                        nextWs = ConfigEngine.addNodesToWorkspace(nextWs, parsedNodes, listOf(cleanName)).first
                    }
                    nextWs = nextWs.copy(templates = nextWs.templates + tpl)
                    var nextSettings = cachedSettings
                    if (alsoCreateOutput) {
                        val now = System.currentTimeMillis()
                        val newOut = OutputSubscription(
                            id = newShortId(),
                            name = cleanName,
                            templateId = tpl.id,
                            nodeSelectionMode = if (alsoImportNodes && parsedNodes.isNotEmpty()) NodeSelectionMode.TAGS else NodeSelectionMode.ALL,
                            selectedTags = if (alsoImportNodes && parsedNodes.isNotEmpty()) listOf(cleanName) else emptyList(),
                            groupMode = GroupOrchestrationMode.BOARD,
                            customGroups = ConfigEngine.expandTemplateGroups(tpl.proxyGroups, parsedNodes),
                            createdAt = now,
                            updatedAt = now
                        )
                        nextWs = nextWs.copy(outputs = nextWs.outputs + newOut)
                        nextSettings = nextSettings.copy(activeOutputId = newOut.id)
                    }
                    publishWorkspaceLocked(
                        nextWs,
                        nextSettings,
                        toastMsg = "已导入「$cleanName」：${parsedNodes.size} 节点 · ${tpl.proxyGroups.size} 策略组",
                        persistSettings = alsoCreateOutput
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(isLoading = false, toastEvent = makeToast("导入失败：${err.message}", isError = true))
                }
            }
        }
    }

    fun importFullClashUrl(
        url: String,
        name: String? = null,
        alsoCreateTemplate: Boolean = true,
        alsoCreateOutput: Boolean = true
    ) {
        val cleanUrl = url.trim()
        if (cleanUrl.isEmpty()) {
            postMessage("请输入订阅链接", isError = true)
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            runCatching {
                val (rawBody, userinfo) = repository.fetchSubscriptionWithHeaders(cleanUrl)
                val derivedName = name?.trim()?.takeIf { it.isNotEmpty() }
                    ?: runCatching { URI(cleanUrl).host?.takeIf { it.isNotBlank() } }.getOrNull()
                    ?: "订阅配置"

                val sub = ExternalSubscription(
                    id = newShortId(),
                    name = derivedName,
                    url = cleanUrl,
                    tag = derivedName,
                    lastUpdatedAt = System.currentTimeMillis(),
                    userinfo = userinfo
                )

                ioMutex.withLock {
                    var (nextWs, summary) = withContext(Dispatchers.Default) {
                        ConfigEngine.applyExternalSubscription(cachedWorkspace, sub, rawBody)
                    }
                    var boundTplId = nextWs.templates.firstOrNull()?.id.orEmpty()
                    var importedTpl: ConfigTemplate? = null
                    if (alsoCreateTemplate) {
                        runCatching { ConfigEngine.parseYamlAsTemplate(derivedName, rawBody).first }.getOrNull()?.let { tpl ->
                            if (tpl.proxyGroups.isNotEmpty() || tpl.rules.isNotEmpty()) {
                                val renamedTpl = tpl.copy(name = "$derivedName · 模板")
                                boundTplId = renamedTpl.id
                                importedTpl = renamedTpl
                                nextWs = nextWs.copy(templates = nextWs.templates + renamedTpl)
                            }
                        }
                    }

                    var nextSettings = cachedSettings
                    if (alsoCreateOutput) {
                        val now = System.currentTimeMillis()
                        val baseOut = OutputSubscription(
                            id = newShortId(),
                            name = derivedName,
                            templateId = boundTplId,
                            nodeSelectionMode = NodeSelectionMode.TAGS,
                            selectedTags = listOf(derivedName),
                            groupMode = if (importedTpl != null) GroupOrchestrationMode.BOARD else GroupOrchestrationMode.AUTO,
                            createdAt = now,
                            updatedAt = now
                        )
                        val eligibleNodes = ConfigEngine.resolveOutputNodes(baseOut, nextWs.nodes)
                        val expandedGroups = importedTpl?.let { tpl ->
                            ConfigEngine.expandTemplateGroups(tpl.proxyGroups, eligibleNodes)
                        }.orEmpty()
                        val out = baseOut.copy(customGroups = expandedGroups)
                        nextWs = nextWs.copy(outputs = nextWs.outputs + out)
                        nextSettings = nextSettings.copy(activeOutputId = out.id)
                    }
                    publishWorkspaceLocked(
                        nextWs,
                        nextSettings,
                        toastMsg = "已导入「$derivedName」：${summary.totalNodes} 个节点",
                        persistSettings = alsoCreateOutput
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(isLoading = false, toastEvent = makeToast("导入失败：${err.message}", isError = true))
                }
            }
        }
    }

    fun importLocalYamlFile(uri: Uri, alsoCreateOutput: Boolean = true) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            runCatching {
                val (fileName, content) = withContext(Dispatchers.IO) {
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
                        } else null
                    }
                    val rawName = (displayName ?: uri.lastPathSegment?.substringAfterLast('/') ?: "本地配置")
                        .replace(Regex("\\.(ya?ml|txt|conf)$", RegexOption.IGNORE_CASE), "")
                        .trim()
                        .ifBlank { "本地配置" }
                    val body = resolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                        ?: error("无法读取文件内容")
                    rawName to body
                }
                ioMutex.withLock {
                    val (tpl, parsedNodes) = withContext(Dispatchers.Default) {
                        ConfigEngine.parseYamlAsTemplate(fileName, content)
                    }
                    var nextWs = cachedWorkspace
                    if (parsedNodes.isNotEmpty()) {
                        nextWs = ConfigEngine.addNodesToWorkspace(nextWs, parsedNodes, listOf(fileName)).first
                    }
                    nextWs = nextWs.copy(templates = nextWs.templates + tpl)
                    var nextSettings = cachedSettings
                    if (alsoCreateOutput) {
                        val now = System.currentTimeMillis()
                        val out = OutputSubscription(
                            id = newShortId(),
                            name = fileName,
                            templateId = tpl.id,
                            nodeSelectionMode = if (parsedNodes.isNotEmpty()) NodeSelectionMode.TAGS else NodeSelectionMode.ALL,
                            selectedTags = if (parsedNodes.isNotEmpty()) listOf(fileName) else emptyList(),
                            groupMode = GroupOrchestrationMode.BOARD,
                            customGroups = ConfigEngine.expandTemplateGroups(tpl.proxyGroups, parsedNodes),
                            createdAt = now,
                            updatedAt = now
                        )
                        nextWs = nextWs.copy(outputs = nextWs.outputs + out)
                        nextSettings = nextSettings.copy(activeOutputId = out.id)
                    }
                    publishWorkspaceLocked(
                        nextWs,
                        nextSettings,
                        toastMsg = "已导入「$fileName」：${parsedNodes.size} 节点 · ${tpl.proxyGroups.size} 策略组",
                        persistSettings = alsoCreateOutput
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(isLoading = false, toastEvent = makeToast("读取文件失败：${err.message}", isError = true))
                }
            }
        }
    }

    // --- Global Node Pool & External Subscriptions ---

    fun saveExternalSubscription(sub: ExternalSubscription, fetchNow: Boolean = true) {
        val cleanUrl = sub.url.trim()
        if (cleanUrl.isEmpty()) {
            postMessage("请输入订阅链接", isError = true)
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            runCatching {
                val derivedName = sub.name.trim().ifEmpty {
                    runCatching { URI(cleanUrl).host?.takeIf { it.isNotBlank() } }.getOrNull() ?: "外部订阅"
                }
                val cleanSub = sub.copy(
                    id = sub.id.trim().ifEmpty { newShortId() },
                    name = derivedName,
                    url = cleanUrl,
                    tag = sub.tag.trim().ifEmpty { derivedName }
                )
                if (fetchNow) {
                    val (rawBody, userinfo) = repository.fetchSubscriptionWithHeaders(cleanUrl)
                    val withInfo = if (userinfo.isNotBlank()) cleanSub.copy(userinfo = userinfo) else cleanSub
                    ioMutex.withLock {
                        val (nextWs, summary) = withContext(Dispatchers.Default) {
                            ConfigEngine.applyExternalSubscription(cachedWorkspace, withInfo, rawBody)
                        }
                        publishWorkspaceLocked(
                            nextWs,
                            toastMsg = "已同步「$derivedName」：${summary.totalNodes} 个节点（新增 ${summary.addedCount}）"
                        )
                    }
                } else {
                    ioMutex.withLock {
                        val exists = cachedWorkspace.externalSubscriptions.any { it.id == cleanSub.id }
                        val nextSubs = if (exists) {
                            cachedWorkspace.externalSubscriptions.map { if (it.id == cleanSub.id) cleanSub else it }
                        } else {
                            cachedWorkspace.externalSubscriptions + cleanSub
                        }
                        publishWorkspaceLocked(cachedWorkspace.copy(externalSubscriptions = nextSubs), toastMsg = "已保存订阅源")
                    }
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(isLoading = false, toastEvent = makeToast("订阅拉取失败：${err.message}", isError = true))
                }
            }
        }
    }

    fun refreshExternalSubscription(subId: String) {
        viewModelScope.launch {
            val target = cachedWorkspace.externalSubscriptions.firstOrNull { it.id == subId } ?: return@launch
            _uiState.update { it.copy(isLoading = true) }
            runCatching {
                val (rawBody, userinfo) = repository.fetchSubscriptionWithHeaders(target.url)
                val updatedSub = if (userinfo.isNotBlank()) target.copy(userinfo = userinfo) else target
                ioMutex.withLock {
                    val (nextWs, summary) = withContext(Dispatchers.Default) {
                        ConfigEngine.applyExternalSubscription(cachedWorkspace, updatedSub, rawBody)
                    }
                    publishWorkspaceLocked(
                        nextWs,
                        toastMsg = "已更新「${target.name}」：共 ${summary.totalNodes} 个节点"
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(isLoading = false, toastEvent = makeToast("刷新失败：${err.message}", isError = true))
                }
            }
        }
    }

    fun refreshAllExternalSubscriptions() {
        viewModelScope.launch {
            val subs = cachedWorkspace.externalSubscriptions
            if (subs.isEmpty()) return@launch
            _uiState.update { it.copy(isLoading = true) }
            val fetched = mutableListOf<Pair<ExternalSubscription, String>>()
            var failedCount = 0
            for (sub in subs) {
                runCatching { repository.fetchSubscriptionWithHeaders(sub.url) }
                    .onSuccess { (body, userinfo) ->
                        fetched.add((if (userinfo.isNotBlank()) sub.copy(userinfo = userinfo) else sub) to body)
                    }
                    .onFailure { failedCount++ }
            }
            ioMutex.withLock {
                var nextWs = cachedWorkspace
                for ((sub, body) in fetched) {
                    runCatching {
                        nextWs = ConfigEngine.applyExternalSubscription(nextWs, sub, body).first
                    }
                }
                val msg = if (failedCount == 0) "已更新全部 ${fetched.size} 个订阅" else "已更新 ${fetched.size} 个，$failedCount 个失败"
                publishWorkspaceLocked(nextWs, toastMsg = msg)
            }
        }
    }

    fun deleteExternalSubscription(subId: String, removeNodes: Boolean) {
        viewModelScope.launch {
            ioMutex.withLock {
                val nextWs = ConfigEngine.removeExternalSubscription(cachedWorkspace, subId, removeNodes)
                publishWorkspaceLocked(nextWs, toastMsg = "已删除订阅源")
            }
        }
    }

    fun importNodesText(rawText: String, tags: List<String>) {
        val clean = rawText.trim()
        if (clean.isEmpty()) {
            postMessage("请输入节点链接或 YAML", isError = true)
            return
        }
        viewModelScope.launch {
            runCatching {
                val parsed = withContext(Dispatchers.Default) {
                    ConfigEngine.parseSubscriptionNodes(clean, subscriptionId = null, namePrefix = "").nodes
                        .map { it.copy(source = NodeSource.CUSTOM) }
                }
                if (parsed.isEmpty()) error("未解析到有效节点")
                ioMutex.withLock {
                    val (nextWs, added) = ConfigEngine.addNodesToWorkspace(cachedWorkspace, parsed, tags)
                    publishWorkspaceLocked(nextWs, toastMsg = "已添加 ${added.size} 个节点")
                }
            }.onFailure { err ->
                postMessage("导入节点失败：${err.message}", isError = true)
            }
        }
    }

    fun updateNode(
        nodeId: String,
        newName: String,
        newServer: String,
        newPort: Int,
        newUdp: Boolean,
        newDialerProxy: String?,
        newTags: List<String>
    ) {
        viewModelScope.launch {
            runCatching {
                ioMutex.withLock {
                    val ws = cachedWorkspace
                    val target = ws.nodes.firstOrNull { it.id == nodeId } ?: error("节点不存在")
                    var nextWs = if (target.name != newName.trim()) {
                        val (renamedWs, renamedNode) = ConfigEngine.renameGlobalNodeCascade(ws, nodeId, newName)
                        migrateLatencyKey(nodeId, renamedNode.id)
                        renamedWs
                    } else {
                        ws
                    }
                    val currentId = ConfigEngine.deterministicNodeId(newName.trim())
                    val cleanTags = ConfigEngine.normalizeTags(newTags)
                    val updatedNodes = nextWs.nodes.map { n ->
                        if (n.id == currentId) {
                            ConfigEngine.updateNodeBasicFields(n, n.name, newServer, newPort, newUdp, newDialerProxy)
                                .copy(tags = cleanTags)
                        } else n
                    }
                    val safeNodes = if (!newDialerProxy.isNullOrBlank()) {
                        ConfigEngine.sanitizeNodeDialerCycles(updatedNodes, protectedNames = setOf(newName.trim()))
                    } else {
                        updatedNodes
                    }
                    publishWorkspaceLocked(nextWs.copy(nodes = safeNodes), toastMsg = "节点已保存")
                }
            }.onFailure { err ->
                postMessage("保存失败：${err.message}", isError = true)
            }
        }
    }

    fun updateNodeFromRawYaml(
        nodeId: String,
        rawYamlText: String,
        newTags: List<String>
    ) {
        viewModelScope.launch {
            runCatching {
                ioMutex.withLock {
                    val ws = cachedWorkspace
                    val target = ws.nodes.firstOrNull { it.id == nodeId } ?: error("节点不存在")
                    val parsed = withContext(Dispatchers.Default) {
                        ConfigEngine.parseNodesFromYaml(
                            yamlText = rawYamlText,
                            source = target.source,
                            subscriptionId = target.subscriptionId
                        ).firstOrNull()
                    } ?: error("未能解析有效节点 YAML")
                    val cleanNewName = parsed.name.trim()
                    require(cleanNewName.isNotEmpty()) { "节点名称不能为空" }
                    val nextWs = if (target.name != cleanNewName) {
                        val (renamedWs, renamedNode) = ConfigEngine.renameGlobalNodeCascade(ws, nodeId, cleanNewName)
                        migrateLatencyKey(nodeId, renamedNode.id)
                        renamedWs
                    } else {
                        ws
                    }
                    val currentId = ConfigEngine.deterministicNodeId(cleanNewName)
                    val cleanTags = ConfigEngine.normalizeTags(newTags)
                    val updatedNodes = nextWs.nodes.map { n ->
                        if (n.id == currentId) {
                            parsed.copy(
                                id = currentId,
                                name = cleanNewName,
                                source = target.source,
                                subscriptionId = target.subscriptionId,
                                originProfileId = target.originProfileId,
                                originProfileName = target.originProfileName,
                                tags = cleanTags
                            )
                        } else n
                    }
                    val safeNodes = ConfigEngine.sanitizeNodeDialerCycles(updatedNodes, protectedNames = setOf(cleanNewName))
                    publishWorkspaceLocked(nextWs.copy(nodes = safeNodes), toastMsg = "节点已保存")
                }
            }.onFailure { err ->
                postMessage("保存失败：${err.message}", isError = true)
            }
        }
    }

    fun deleteNodes(nodeIds: Collection<String>, toastMsg: String? = null) {
        if (nodeIds.isEmpty()) return
        viewModelScope.launch {
            ioMutex.withLock {
                val (nextWs, removed) = ConfigEngine.deleteGlobalNodesCascade(cachedWorkspace, nodeIds)
                if (removed > 0) {
                    val idSet = nodeIds.toSet()
                    _uiState.update { it.copy(nodeLatencies = it.nodeLatencies - idSet) }
                    publishWorkspaceLocked(nextWs, toastMsg = toastMsg ?: "已删除 $removed 个节点")
                }
            }
        }
    }

    fun setNodesTags(nodeIds: Set<String>, tags: List<String>, replace: Boolean) {
        if (nodeIds.isEmpty()) return
        viewModelScope.launch {
            ioMutex.withLock {
                val cleanTags = ConfigEngine.normalizeTags(tags)
                val nextNodes = cachedWorkspace.nodes.map { n ->
                    if (n.id in nodeIds) {
                        val merged = if (replace) cleanTags else ConfigEngine.normalizeTags(n.tags + cleanTags)
                        n.copy(tags = merged)
                    } else n
                }
                publishWorkspaceLocked(cachedWorkspace.copy(nodes = nextNodes), toastMsg = "已更新节点标签")
            }
        }
    }

    fun reorderNodesByTagOrder(tagOrder: List<String>) {
        viewModelScope.launch {
            ioMutex.withLock {
                val nextWs = ConfigEngine.reorderNodesByTagOrder(cachedWorkspace, tagOrder)
                publishWorkspaceLocked(nextWs, toastMsg = "已按标签重排节点")
            }
        }
    }

    fun bindDialerProxy(nodeIds: Set<String>, entryProxy: String?) {
        if (nodeIds.isEmpty()) return
        viewModelScope.launch {
            ioMutex.withLock {
                val nextNodes = ConfigEngine.applyDialerProxy(cachedWorkspace.nodes, nodeIds, entryProxy)
                val msg = if (entryProxy.isNullOrBlank()) "已清除前置中转" else "已绑定前置中转「${entryProxy.trim()}」"
                publishWorkspaceLocked(cachedWorkspace.copy(nodes = nextNodes), toastMsg = msg)
            }
        }
    }

    fun exportNodesToUris(nodeIds: Collection<String>): String {
        val idSet = nodeIds.toSet()
        val selected = cachedWorkspace.nodes.filter { it.id in idSet }
        return ProxyUriParser.nodesToUriList(selected).joinToString("\n")
    }

    fun exportNodeToUri(nodeId: String): String? {
        val node = cachedWorkspace.nodes.firstOrNull { it.id == nodeId } ?: return null
        return ProxyUriParser.nodeToUri(node)
    }

    // --- Latency & Domain <-> IP ---

    fun testNodeLatency(nodeId: String) {
        val node = cachedWorkspace.nodes.firstOrNull { it.id == nodeId } ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(nodeLatencies = it.nodeLatencies + (nodeId to LatencyResult(testing = true))) }
            val result = NodeNetworkTools.testTcpLatency(node.server, node.port)
            _uiState.update { it.copy(nodeLatencies = it.nodeLatencies + (nodeId to result)) }
        }
    }

    fun testNodesLatency(nodeIds: List<String>? = null) {
        val allNodes = cachedWorkspace.nodes
        val targets = if (nodeIds == null) allNodes else {
            val idSet = nodeIds.toSet()
            allNodes.filter { it.id in idSet }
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
            state.copy(isTestingLatency = false, latencyProgress = null, nodeLatencies = merged)
        }
    }

    fun convertNodesDomainToIp(nodeIds: Collection<String>, chosenIp: String? = null) {
        if (nodeIds.isEmpty()) return
        val targetIdSet = nodeIds.toSet()
        viewModelScope.launch {
            ioMutex.withLock {
                val ws = cachedWorkspace
                val targets = ws.nodes.filter { it.id in targetIdSet }
                if (targets.isEmpty()) return@withLock
                val cleanChosen = chosenIp?.trim()?.takeIf { it.isNotEmpty() }
                if (cleanChosen == null && targets.none { !NodeNetworkTools.isIpAddress(it.server) }) {
                    postMessage("所选节点均已是 IP")
                    return@withLock
                }
                _uiState.update { it.copy(isLoading = true) }
                runCatching {
                    val ipByNodeId = if (cleanChosen != null) {
                        targets.associate { it.id to cleanChosen }
                    } else {
                        val domainTargets = targets.filter { !NodeNetworkTools.isIpAddress(it.server) }
                        val uniqueDomains = domainTargets.map { it.server.trim() }.distinct()
                        val sem = Semaphore(8)
                        val resolvedByDomain = coroutineScope {
                            uniqueDomains.map { dom ->
                                async(Dispatchers.IO) {
                                    sem.withPermit {
                                        dom to runCatching { NodeNetworkTools.resolveDomainIps(dom).firstOrNull() }.getOrNull()
                                    }
                                }
                            }.awaitAll().toMap()
                        }
                        domainTargets.mapNotNull { n -> resolvedByDomain[n.server.trim()]?.let { n.id to it } }.toMap()
                    }
                    if (ipByNodeId.isEmpty()) {
                        _uiState.update { it.copy(isLoading = false, toastEvent = makeToast("域名解析失败", isError = true)) }
                        return@withLock
                    }
                    val (updatedNodes, converted) = withContext(Dispatchers.Default) {
                        ConfigEngine.replaceNodesServerWithIp(ws.nodes, ipByNodeId)
                    }
                    publishWorkspaceLocked(ws.copy(nodes = updatedNodes), toastMsg = "已转换 $converted 个节点为 IP")
                }.onFailure { err ->
                    _uiState.update { it.copy(isLoading = false, toastEvent = makeToast("转换失败：${err.message}", isError = true)) }
                }
            }
        }
    }

    fun restoreNodesDomain(nodeIds: Collection<String>) {
        if (nodeIds.isEmpty()) return
        val idSet = nodeIds.toSet()
        viewModelScope.launch {
            ioMutex.withLock {
                val ws = cachedWorkspace
                val (updatedNodes, restored) = withContext(Dispatchers.Default) {
                    ConfigEngine.restoreNodesDomain(ws.nodes, idSet)
                }
                if (restored == 0) {
                    postMessage("没有可恢复原域名的节点")
                } else {
                    publishWorkspaceLocked(ws.copy(nodes = updatedNodes), toastMsg = "已恢复 $restored 个节点域名")
                }
            }
        }
    }

    private fun migrateLatencyKey(oldId: String, newId: String) {
        if (oldId == newId) return
        _uiState.update { state ->
            val oldRes = state.nodeLatencies[oldId] ?: return@update state
            state.copy(nodeLatencies = (state.nodeLatencies - oldId) + (newId to oldRes))
        }
    }

    // --- Local Subscription Server & YAML Export ---

    fun toggleLocalServer() {
        viewModelScope.launch {
            if (localServer.isRunning) {
                withContext(Dispatchers.IO) { localServer.stop() }
                runCatching { SubKeepAliveService.stop(getApplication()) }
                _uiState.update { it.copy(serverRunning = false, toastEvent = makeToast("本机订阅服务已停止")) }
            } else {
                val activeOut = _uiState.value.activeOutput
                syncLocalServerSnapshots(cachedWorkspace, activeOut?.id.orEmpty(), _uiState.value.compiledYaml)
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
        val activeOut = _uiState.value.activeOutput
        syncLocalServerSnapshots(cachedWorkspace, activeOut?.id.orEmpty(), _uiState.value.compiledYaml)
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

    fun getLocalSubUrl(outputId: String? = null, activeAlias: Boolean = false): String {
        if (activeAlias) return localServer.activeSubscriptionUrl()
        val id = outputId ?: _uiState.value.activeOutputId
        if (id.isBlank()) return localServer.activeSubscriptionUrl()
        val matched = cachedWorkspace.outputs.firstOrNull { it.id == id }
        val key = matched?.alias?.trim()?.takeIf { it.isNotEmpty() } ?: id
        return localServer.subscriptionUrl(key)
    }

    suspend fun exportYamlToUri(uri: Uri, yamlOverride: String? = null): Boolean {
        val yaml = yamlOverride ?: _uiState.value.compiledYaml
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

    // --- Cross-Device Sync v2 ---

    suspend fun exportSyncBundle(scope: String): ConfigBoxSyncBundle = withContext(Dispatchers.IO) {
        val ws = cachedWorkspace
        val activeId = cachedSettings.activeOutputId
        val workspaceToSend = if (scope.trim().equals("active", ignoreCase = true)) {
            val activeOut = ws.outputs.firstOrNull { it.id == activeId }
                ?: ws.outputs.firstOrNull()
                ?: throw IllegalStateException("当前无可用配置")
            val tpl = ws.templates.filter { it.id == activeOut.templateId }
                .ifEmpty { ws.templates.take(1) }
            val resolvedNodes = ConfigEngine.resolveOutputNodes(activeOut, ws.nodes)
            val subIds = resolvedNodes.mapNotNull { it.subscriptionId }.toSet()
            val subs = ws.externalSubscriptions.filter { it.id in subIds }
            WorkspaceData(
                schemaVersion = 2,
                nodes = resolvedNodes,
                externalSubscriptions = subs,
                templates = tpl,
                outputs = listOf(activeOut)
            )
        } else {
            if (ws.outputs.isEmpty() && ws.nodes.isEmpty() && ws.templates.isEmpty()) {
                throw IllegalStateException("当前无可用配置")
            }
            ws
        }
        val resolvedActiveId = workspaceToSend.outputs.firstOrNull { it.id == activeId }?.id
            ?: workspaceToSend.outputs.firstOrNull()?.id.orEmpty()
        ConfigBoxSyncBundle(
            schemaVersion = 2,
            exportedAt = Instant.now().toString(),
            sourcePlatform = "android",
            activeProfileId = "",
            profiles = emptyList(),
            activeOutputId = resolvedActiveId,
            workspace = workspaceToSend
        )
    }

    suspend fun importSyncBundle(bundle: ConfigBoxSyncBundle, mode: String): SyncImportSummaryUi {
        val cleanMode = if (mode.trim().equals("overwrite", ignoreCase = true)) "overwrite" else "merge"
        val (incomingWs, incomingActiveId) = if (bundle.schemaVersion == 2 && bundle.workspace != null) {
            bundle.workspace to bundle.activeOutputId
        } else {
            ConfigEngine.migrateV1ProfilesToV2(bundle.profiles, bundle.activeProfileId)
        }
        val safeRegex = Regex("^[a-zA-Z0-9_-]{1,64}$")

        fun sanitizeId(raw: String, seen: MutableSet<String>): String {
            val clean = raw.trim()
            if (safeRegex.matches(clean) && seen.add(clean)) return clean
            var next = newShortId()
            while (!seen.add(next)) next = newShortId()
            return next
        }

        val seenTpl = HashSet<String>()
        val sanitizedTemplates = incomingWs.templates.map { t ->
            t.copy(id = sanitizeId(t.id, seenTpl), name = t.name.trim().ifEmpty { "同步模板" })
        }
        val seenOut = HashSet<String>()
        val sanitizedOutputs = incomingWs.outputs.map { o ->
            o.copy(id = sanitizeId(o.id, seenOut), name = o.name.trim().ifEmpty { "同步配置" })
        }
        val seenSub = HashSet<String>()
        val sanitizedSubs = incomingWs.externalSubscriptions.map { s ->
            s.copy(id = sanitizeId(s.id, seenSub))
        }
        val sanitizedNodes = ConfigEngine.deduplicateNodes(incomingWs.nodes)

        return ioMutex.withLock {
            val current = cachedWorkspace
            var nodesAdded = 0
            var nodesUpdated = 0
            var tplsAdded = 0
            var tplsUpdated = 0
            var outsAdded = 0
            var outsUpdated = 0

            val nextWs = if (cleanMode == "overwrite") {
                nodesAdded = sanitizedNodes.size
                tplsAdded = sanitizedTemplates.size
                outsAdded = sanitizedOutputs.size
                val starter = ConfigEngine.defaultWorkspaceData()
                WorkspaceData(
                    schemaVersion = 2,
                    nodes = sanitizedNodes,
                    externalSubscriptions = sanitizedSubs,
                    templates = sanitizedTemplates.ifEmpty { starter.templates },
                    outputs = sanitizedOutputs.ifEmpty { starter.outputs }
                )
            } else {
                val mergedNodes = current.nodes.toMutableList()
                for (inc in sanitizedNodes) {
                    val idx = mergedNodes.indexOfFirst { it.id == inc.id || it.name == inc.name }
                    if (idx >= 0) {
                        nodesUpdated++
                        val existing = mergedNodes[idx]
                        mergedNodes[idx] = inc.copy(tags = ConfigEngine.normalizeTags(existing.tags + inc.tags))
                    } else {
                        nodesAdded++
                        mergedNodes.add(inc)
                    }
                }
                val mergedSubs = current.externalSubscriptions.toMutableList()
                for (inc in sanitizedSubs) {
                    val idx = mergedSubs.indexOfFirst { it.id == inc.id || (inc.url.isNotBlank() && it.url == inc.url) }
                    if (idx >= 0) mergedSubs[idx] = inc else mergedSubs.add(inc)
                }
                val mergedTpls = current.templates.toMutableList()
                for (inc in sanitizedTemplates) {
                    val idx = mergedTpls.indexOfFirst { it.id == inc.id }
                    if (idx >= 0) {
                        tplsUpdated++
                        mergedTpls[idx] = inc
                    } else {
                        tplsAdded++
                        mergedTpls.add(inc)
                    }
                }
                val mergedOuts = current.outputs.toMutableList()
                for (inc in sanitizedOutputs) {
                    val idx = mergedOuts.indexOfFirst { it.id == inc.id }
                    if (idx >= 0) {
                        outsUpdated++
                        mergedOuts[idx] = inc
                    } else {
                        outsAdded++
                        mergedOuts.add(inc)
                    }
                }
                WorkspaceData(
                    schemaVersion = 2,
                    nodes = ConfigEngine.deduplicateNodes(mergedNodes),
                    externalSubscriptions = mergedSubs,
                    templates = mergedTpls,
                    outputs = mergedOuts
                )
            }

            val nextActiveId = when {
                cleanMode == "overwrite" && nextWs.outputs.any { it.id == incomingActiveId } -> incomingActiveId
                nextWs.outputs.any { it.id == cachedSettings.activeOutputId } -> cachedSettings.activeOutputId
                else -> nextWs.outputs.firstOrNull()?.id.orEmpty()
            }
            publishWorkspaceLocked(
                nextWs,
                cachedSettings.copy(activeOutputId = nextActiveId),
                persistSettings = true
            )
            SyncImportSummaryUi(
                mode = cleanMode,
                profilesAdded = outsAdded,
                profilesUpdated = outsUpdated,
                totalProfiles = nextWs.outputs.size,
                nodesAdded = nodesAdded,
                nodesUpdated = nodesUpdated,
                templatesAdded = tplsAdded,
                templatesUpdated = tplsUpdated,
                outputsAdded = outsAdded,
                outputsUpdated = outsUpdated
            )
        }
    }
}
