package com.configbox.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.DoneAll
import androidx.compose.material.icons.outlined.DragIndicator
import androidx.compose.material.icons.outlined.DriveFileMove
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.LinkOff
import androidx.compose.material.icons.outlined.PlaylistAdd
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Sort
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.configbox.app.engine.LatencyResult
import com.configbox.app.engine.NodeNetworkTools
import com.configbox.app.model.GlobalPoolNode
import com.configbox.app.model.NodeSource
import com.configbox.app.model.NodeSubscription
import com.configbox.app.model.ProfileMeta
import com.configbox.app.model.ProxyNode
import com.configbox.app.model.SplitProfile
import com.configbox.app.ui.ConfigBoxUiState
import com.configbox.app.ui.ConfigBoxViewModel
import com.configbox.app.ui.components.draggedItemVisual
import com.configbox.app.ui.components.longPressReorderContainer
import com.configbox.app.ui.components.rememberDragReorderState
import com.configbox.app.ui.formatSubscriptionUserinfo
import com.configbox.app.ui.theme.AmberBadge
import com.configbox.app.ui.theme.BorderGray
import com.configbox.app.ui.theme.EmeraldActive
import com.configbox.app.ui.theme.GlassCardFill
import com.configbox.app.ui.theme.GlassCardMutedFill
import com.configbox.app.ui.theme.GlassCardRim
import com.configbox.app.ui.theme.PureWhite
import com.configbox.app.ui.theme.RoseDanger
import com.configbox.app.ui.theme.SkyAccent
import com.configbox.app.ui.theme.SlateInk
import com.configbox.app.ui.theme.SlateMuted
import com.configbox.app.ui.theme.SoftSurface
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class RelayTargetIssue {
    DISABLED,
    MISSING
}

private fun nodeFingerprint(node: ProxyNode): String =
    "${node.name.trim()}|${node.type.lowercase()}|${node.server.lowercase()}|${node.port}"

@Composable
fun NodesScreen(
    uiState: ConfigBoxUiState,
    viewModel: ConfigBoxViewModel
) {
    val clipboard = LocalClipboardManager.current
    val active = uiState.activeProfile
    val activeId = active?.meta?.id
    val activeName = active?.meta?.name ?: "自建配置"
    val proxies = active?.proxies.orEmpty()
    val nodeSubscriptions = active?.nodeSubscriptions.orEmpty()
    val proxyGroups = active?.proxyGroups.orEmpty()

    var subTab by remember { mutableIntStateOf(0) } // 0 = 当前节点, 1 = 全局节点池, 2 = 节点订阅, 3 = 中转绑定
    var searchQuery by remember { mutableStateOf("") }
    var selectedFilter by remember { mutableStateOf("全部") }
    var sortByLatency by remember { mutableStateOf(false) }

    var batchMode by remember { mutableStateOf(false) }
    var selectedNodeIds by remember { mutableStateOf(setOf<String>()) }
    var relayBatchMode by remember { mutableStateOf(false) }
    var selectedRelayIds by remember { mutableStateOf(setOf<String>()) }

    var showAddNodeDialog by remember { mutableStateOf(false) }
    var showRelayBindDialog by remember { mutableStateOf(false) }
    var rebindRelayTarget by remember { mutableStateOf<Pair<Set<String>, String?>?>(null) }
    var editingNode by remember { mutableStateOf<ProxyNode?>(null) }
    var transferringNodes by remember { mutableStateOf<List<ProxyNode>?>(null) }
    var showImportFromProfileDialog by remember { mutableStateOf(false) }
    var showBatchDomainToIpConfirm by remember { mutableStateOf(false) }
    var showRestoreDomainConfirm by remember { mutableStateOf(false) }
    var showCleanFailedConfirm by remember { mutableStateOf(false) }
    var showBatchAssignGroupsDialog by remember { mutableStateOf(false) }
    var showBatchRenameDialog by remember { mutableStateOf(false) }
    var showBatchDeleteConfirm by remember { mutableStateOf(false) }
    var showAddSubDialog by remember { mutableStateOf(false) }
    var editingSub by remember { mutableStateOf<NodeSubscription?>(null) }
    var deletingSub by remember { mutableStateOf<NodeSubscription?>(null) }

    LaunchedEffect(activeId) {
        batchMode = false
        selectedNodeIds = emptySet()
        relayBatchMode = false
        selectedRelayIds = emptySet()
    }

    LaunchedEffect(proxies) {
        val validIds = proxies.mapTo(HashSet()) { it.id }
        if (selectedNodeIds.any { it !in validIds }) {
            selectedNodeIds = selectedNodeIds.intersect(validIds)
        }
        val validRelayIds = proxies.filter { !it.dialerProxy.isNullOrBlank() }.mapTo(HashSet()) { it.id }
        if (selectedRelayIds.any { it !in validRelayIds }) {
            selectedRelayIds = selectedRelayIds.intersect(validRelayIds)
        }
    }

    val otherProfiles = remember(uiState.profiles, activeId) {
        uiState.profiles.filter { it.id != activeId }
    }
    val domainNodeCount = remember(proxies) {
        proxies.count { !NodeNetworkTools.isIpAddress(it.server) }
    }
    val restorableNodes = remember(proxies) {
        proxies.filter { NodeNetworkTools.isIpAddress(it.server) && !it.originalDomain.isNullOrBlank() }
    }

    val subNameById = remember(nodeSubscriptions) {
        nodeSubscriptions.associate { it.id to it.name }
    }
    val subIdByFilterLabel = remember(nodeSubscriptions) {
        nodeSubscriptions.associate { "订阅:${it.name}" to it.id }
    }

    val protocolFilters = remember(proxies, nodeSubscriptions, restorableNodes.size) {
        buildList {
            add("全部")
            add("已中转")
            add("自定义")
            if (restorableNodes.isNotEmpty()) {
                add("已转IP")
            }
            nodeSubscriptions.forEach { add("订阅:${it.name}") }
            addAll(proxies.map { it.type.uppercase() }.distinct().sorted())
        }
    }

    val effectiveFilter = if (selectedFilter in protocolFilters) selectedFilter else "全部"

    val filteredNodes = remember(
        proxies,
        searchQuery,
        effectiveFilter,
        subIdByFilterLabel,
        sortByLatency,
        uiState.nodeLatencies
    ) {
        val base = proxies.filter { node ->
            val matchFilter = when {
                effectiveFilter == "全部" -> true
                effectiveFilter == "已中转" -> !node.dialerProxy.isNullOrBlank()
                effectiveFilter == "自定义" -> node.source == NodeSource.CUSTOM
                effectiveFilter == "已转IP" ->
                    NodeNetworkTools.isIpAddress(node.server) && !node.originalDomain.isNullOrBlank()
                effectiveFilter in subIdByFilterLabel -> node.subscriptionId == subIdByFilterLabel[effectiveFilter]
                else -> node.type.equals(effectiveFilter, ignoreCase = true)
            }
            val matchQuery = searchQuery.isBlank() ||
                node.name.contains(searchQuery, ignoreCase = true) ||
                node.server.contains(searchQuery, ignoreCase = true)
            matchFilter && matchQuery
        }
        if (sortByLatency) {
            base.sortedBy { uiState.nodeLatencies[it.id]?.latencyMs ?: Long.MAX_VALUE }
        } else {
            base
        }
    }

    val failedFilteredNodes = remember(filteredNodes, uiState.nodeLatencies, uiState.isTestingLatency) {
        if (uiState.isTestingLatency) {
            emptyList()
        } else {
            filteredNodes.filter { node ->
                val result = uiState.nodeLatencies[node.id]
                result != null && !result.testing && result.latencyMs == null
            }
        }
    }

    val relayedNodes = remember(proxies) {
        proxies.filter { !it.dialerProxy.isNullOrBlank() }
    }

    val groupNames = remember(proxyGroups) {
        proxyGroups.map { it.name }
    }
    val enabledGroupNames = remember(proxyGroups) {
        proxyGroups.filter { it.enabled }.map { it.name }.toSet()
    }
    val disabledGroupNames = remember(proxyGroups) {
        proxyGroups.filter { !it.enabled }.map { it.name }.toSet()
    }
    val nodeNames = remember(proxies) {
        proxies.map { it.name }.toSet()
    }

    val entryCandidates = remember(proxyGroups, proxies) {
        proxyGroups.map { it.name } + proxies.map { it.name }
    }

    val activeNodeFingerprints = remember(proxies) {
        proxies.mapTo(HashSet()) { nodeFingerprint(it) }
    }
    val activeNodeOriginKeys = remember(proxies) {
        proxies.mapNotNullTo(HashSet()) { node ->
            node.originProfileId?.takeIf { it.isNotBlank() }?.let { "$it::${node.name.trim()}" }
        }
    }

    fun resolveRelayIssue(dialerProxy: String?): RelayTargetIssue? {
        val target = dialerProxy?.trim().orEmpty()
        if (target.isEmpty()) return null
        return when {
            target in disabledGroupNames -> RelayTargetIssue.DISABLED
            target !in enabledGroupNames && target !in nodeNames -> RelayTargetIssue.MISSING
            else -> null
        }
    }

    val showNodeBatchBar = subTab == 0 && batchMode && selectedNodeIds.isNotEmpty()
    val showRelayBatchBar = subTab == 3 && relayBatchMode && selectedRelayIds.isNotEmpty()

    Box(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
            if (uiState.isLoading) {
                LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth(),
                    color = SkyAccent
                )
            }

            TabRow(selectedTabIndex = subTab, containerColor = GlassCardFill) {
                Tab(
                    selected = subTab == 0,
                    onClick = { subTab = 0 },
                    text = { Text("当前(${proxies.size})", fontSize = 12.sp, maxLines = 1) }
                )
                Tab(
                    selected = subTab == 1,
                    onClick = { subTab = 1 },
                    text = { Text("节点池(${uiState.globalNodePool.size})", fontSize = 12.sp, maxLines = 1) }
                )
                Tab(
                    selected = subTab == 2,
                    onClick = { subTab = 2 },
                    text = { Text("订阅(${nodeSubscriptions.size})", fontSize = 12.sp, maxLines = 1) }
                )
                Tab(
                    selected = subTab == 3,
                    onClick = { subTab = 3 },
                    text = { Text("中转(${relayedNodes.size})", fontSize = 12.sp, maxLines = 1) }
                )
            }

            when (subTab) {
                0 -> {
                    Surface(color = GlassCardFill) {
                        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                            OutlinedTextField(
                                value = searchQuery,
                                onValueChange = { searchQuery = it },
                                placeholder = { Text("搜索节点名称或服务器地址...", fontSize = 13.sp) },
                                leadingIcon = { Icon(Icons.Outlined.Search, null, Modifier.size(18.dp)) },
                                trailingIcon = {
                                    if (searchQuery.isNotEmpty()) {
                                        IconButton(onClick = { searchQuery = "" }) {
                                            Icon(Icons.Outlined.Close, contentDescription = "清除搜索", modifier = Modifier.size(18.dp))
                                        }
                                    }
                                },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Spacer(Modifier.height(8.dp))
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                protocolFilters.forEach { tag ->
                                    FilterChip(
                                        selected = effectiveFilter == tag,
                                        onClick = { selectedFilter = tag },
                                        label = { Text(tag, fontSize = 12.sp) }
                                    )
                                }
                            }
                            Spacer(Modifier.height(6.dp))
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (uiState.isTestingLatency) {
                                    val progressLabel = uiState.latencyProgress?.let { "${it.first}/${it.second}" }.orEmpty()
                                    OutlinedButton(
                                        onClick = { viewModel.cancelLatencyTest() },
                                        border = BorderStroke(1.dp, RoseDanger),
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                                    ) {
                                        Icon(Icons.Outlined.Stop, null, Modifier.size(15.dp), tint = RoseDanger)
                                        Spacer(Modifier.width(4.dp))
                                        Text(
                                            text = if (progressLabel.isNotEmpty()) "停止 $progressLabel" else "停止",
                                            fontSize = 12.sp,
                                            color = RoseDanger
                                        )
                                    }
                                } else {
                                    OutlinedButton(
                                        onClick = { viewModel.testAllNodesLatency(filteredNodes.map { it.id }) },
                                        enabled = filteredNodes.isNotEmpty(),
                                        border = BorderStroke(1.dp, BorderGray),
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                                    ) {
                                        Icon(Icons.Outlined.Speed, null, Modifier.size(15.dp), tint = SkyAccent)
                                        Spacer(Modifier.width(4.dp))
                                        Text("一键测速", fontSize = 12.sp, color = SlateInk)
                                    }
                                }

                                FilterChip(
                                    selected = sortByLatency,
                                    onClick = { sortByLatency = !sortByLatency },
                                    leadingIcon = { Icon(Icons.Outlined.Sort, null, Modifier.size(15.dp)) },
                                    label = { Text("按延迟", fontSize = 12.sp) }
                                )

                                if (failedFilteredNodes.isNotEmpty()) {
                                    OutlinedButton(
                                        onClick = { showCleanFailedConfirm = true },
                                        border = BorderStroke(1.dp, RoseDanger.copy(alpha = 0.6f)),
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                                    ) {
                                        Icon(Icons.Outlined.DeleteOutline, null, Modifier.size(15.dp), tint = RoseDanger)
                                        Spacer(Modifier.width(4.dp))
                                        Text("清理超时 (${failedFilteredNodes.size})", fontSize = 12.sp, color = RoseDanger)
                                    }
                                }

                                OutlinedButton(
                                    onClick = { showBatchDomainToIpConfirm = true },
                                    enabled = !uiState.isLoading && domainNodeCount > 0,
                                    border = BorderStroke(1.dp, BorderGray),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                                ) {
                                    Icon(Icons.Outlined.Dns, null, Modifier.size(15.dp), tint = EmeraldActive)
                                    Spacer(Modifier.width(4.dp))
                                    Text("域名转IP ($domainNodeCount)", fontSize = 12.sp, color = SlateInk)
                                }

                                if (restorableNodes.isNotEmpty()) {
                                    OutlinedButton(
                                        onClick = { showRestoreDomainConfirm = true },
                                        enabled = !uiState.isLoading,
                                        border = BorderStroke(1.dp, SkyAccent.copy(alpha = 0.5f)),
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                                    ) {
                                        Icon(Icons.Outlined.Refresh, null, Modifier.size(15.dp), tint = SkyAccent)
                                        Spacer(Modifier.width(4.dp))
                                        Text("恢复域名 (${restorableNodes.size})", fontSize = 12.sp, color = SkyAccent)
                                    }
                                }

                                if (otherProfiles.isNotEmpty()) {
                                    OutlinedButton(
                                        onClick = { showImportFromProfileDialog = true },
                                        enabled = !uiState.isLoading,
                                        border = BorderStroke(1.dp, BorderGray),
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                                    ) {
                                        Icon(Icons.Outlined.SwapHoriz, null, Modifier.size(15.dp), tint = SkyAccent)
                                        Spacer(Modifier.width(4.dp))
                                        Text("跨配置引入", fontSize = 12.sp, color = SlateInk)
                                    }
                                }

                                if (proxies.isNotEmpty()) {
                                    FilterChip(
                                        selected = batchMode,
                                        onClick = {
                                            batchMode = !batchMode
                                            if (!batchMode) selectedNodeIds = emptySet()
                                        },
                                        leadingIcon = { Icon(Icons.Outlined.DoneAll, null, Modifier.size(15.dp)) },
                                        label = { Text(if (batchMode) "退出多选" else "多选", fontSize = 12.sp) }
                                    )
                                }
                            }
                        }
                    }

                    val canDragReorder = searchQuery.isBlank() &&
                        effectiveFilter == "全部" &&
                        !sortByLatency &&
                        !batchMode
                    val nodeListState = rememberLazyListState()
                    val nodeReorderState = rememberDragReorderState(listState = nodeListState, headerCount = 1)

                    LazyColumn(
                        state = nodeListState,
                        modifier = Modifier
                            .fillMaxSize()
                            .longPressReorderContainer(
                                reorderState = nodeReorderState,
                                enabled = canDragReorder,
                                itemCount = filteredNodes.size,
                                onSwap = { from, to -> viewModel.swapNodesInMemory(from, to) },
                                onDragFinished = { viewModel.persistCurrentOrder() }
                            ),
                        contentPadding = PaddingValues(
                            start = 16.dp,
                            end = 16.dp,
                            top = 12.dp,
                            bottom = if (showNodeBatchBar) 118.dp else 84.dp
                        ),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        item(key = "nodes_header") {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = if (filteredNodes.size == proxies.size) {
                                        "共 ${proxies.size} 个节点"
                                    } else {
                                        "共 ${proxies.size} 个节点 · 匹配 ${filteredNodes.size} 个"
                                    },
                                    style = MaterialTheme.typography.labelMedium
                                )
                                if (batchMode && filteredNodes.isNotEmpty()) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        TextButton(
                                            onClick = { selectedNodeIds = selectedNodeIds + filteredNodes.map { it.id } },
                                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)
                                        ) {
                                            Text("全选当前", fontSize = 12.sp)
                                        }
                                        if (selectedNodeIds.isNotEmpty()) {
                                            TextButton(
                                                onClick = { selectedNodeIds = emptySet() },
                                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)
                                            ) {
                                                Text("清空", fontSize = 12.sp, color = RoseDanger)
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        if (proxies.isEmpty()) {
                            item(key = "nodes_empty_card") {
                                Surface(
                                    color = GlassCardFill,
                                    border = BorderStroke(1.dp, BorderGray),
                                    shape = MaterialTheme.shapes.medium,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(
                                        modifier = Modifier.padding(18.dp),
                                        verticalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        Text(
                                            text = "暂无节点",
                                            style = MaterialTheme.typography.titleMedium
                                        )
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            Button(
                                                onClick = { showAddNodeDialog = true },
                                                colors = ButtonDefaults.buttonColors(containerColor = SkyAccent)
                                            ) {
                                                Icon(Icons.Outlined.Add, null, Modifier.size(16.dp))
                                                Spacer(Modifier.width(4.dp))
                                                Text("添加节点", fontSize = 12.sp)
                                            }
                                            if (uiState.globalNodePool.isNotEmpty()) {
                                                OutlinedButton(
                                                    onClick = { subTab = 1 },
                                                    border = BorderStroke(1.dp, EmeraldActive)
                                                ) {
                                                    Text("从节点池挑 (${uiState.globalNodePool.size})", fontSize = 12.sp, color = EmeraldActive)
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        } else if (filteredNodes.isEmpty()) {
                            item(key = "nodes_no_match") {
                                Surface(
                                    color = GlassCardFill,
                                    border = BorderStroke(1.dp, BorderGray),
                                    shape = MaterialTheme.shapes.medium,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = "无匹配节点",
                                        modifier = Modifier.padding(20.dp),
                                        fontSize = 13.sp,
                                        color = SlateMuted
                                    )
                                }
                            }
                        }

                        itemsIndexed(filteredNodes, key = { _, node -> node.id }) { idx, node ->
                            val isDragging = nodeReorderState.draggedDataIndex == idx
                            val isSelected = node.id in selectedNodeIds
                            NodeCard(
                                node = node,
                                subscriptionName = node.subscriptionId?.let { subNameById[it] },
                                latency = uiState.nodeLatencies[node.id],
                                relayIssue = resolveRelayIssue(node.dialerProxy),
                                canTransfer = otherProfiles.isNotEmpty(),
                                isDragging = isDragging,
                                showDragHandle = canDragReorder,
                                batchMode = batchMode,
                                isSelected = isSelected,
                                modifier = Modifier.draggedItemVisual(isDragging, nodeReorderState.dragOffsetY),
                                onClick = {
                                    if (batchMode) {
                                        selectedNodeIds = if (isSelected) selectedNodeIds - node.id else selectedNodeIds + node.id
                                    } else {
                                        editingNode = node
                                    }
                                },
                                onTestLatency = { viewModel.testNodeLatency(node.id) },
                                onConvertDomainToIp = { viewModel.convertDomainNodesToIp(listOf(node.id)) },
                                onRestoreDomain = { viewModel.restoreNodesDomain(listOf(node.id)) },
                                onTransfer = { transferringNodes = listOf(node) },
                                onDelete = { viewModel.deleteNode(node.id) }
                            )
                        }
                    }
                }

                1 -> {
                    GlobalNodePoolPane(
                        activeProfileName = activeName,
                        pool = uiState.globalNodePool,
                        poolLatencies = uiState.poolLatencies,
                        isTestingPool = uiState.isTestingPoolLatencies,
                        poolLatencyProgress = uiState.poolLatencyProgress,
                        activeNodeFingerprints = activeNodeFingerprints,
                        activeNodeOriginKeys = activeNodeOriginKeys,
                        currentGroupNames = groupNames,
                        onTestOne = { viewModel.testPoolNodeLatency(it) },
                        onTestBatch = { viewModel.testGlobalPoolLatencies(it) },
                        onCancelTest = { viewModel.cancelPoolLatencyTest() },
                        onAddToActive = { keys, targetGroups ->
                            viewModel.addNodesFromGlobalPool(keys, targetGroups)
                        }
                    )
                }

                2 -> {
                    NodeSubscriptionsPane(
                        subscriptions = nodeSubscriptions,
                        isLoading = uiState.isLoading,
                        onRefreshAll = { viewModel.refreshAllNodeSubscriptions() },
                        onRefreshOne = { viewModel.refreshNodeSubscription(it.id) },
                        onEdit = { editingSub = it },
                        onDelete = { deletingSub = it }
                    )
                }

                else -> {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(
                            start = 16.dp,
                            end = 16.dp,
                            top = 14.dp,
                            bottom = if (showRelayBatchBar) 118.dp else 84.dp
                        ),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        item(key = "relay_header") {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "共 ${relayedNodes.size} 条中转绑定",
                                    style = MaterialTheme.typography.labelMedium,
                                    modifier = Modifier.weight(1f)
                                )
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    if (relayedNodes.isNotEmpty()) {
                                        FilterChip(
                                            selected = relayBatchMode,
                                            onClick = {
                                                relayBatchMode = !relayBatchMode
                                                if (!relayBatchMode) selectedRelayIds = emptySet()
                                            },
                                            leadingIcon = { Icon(Icons.Outlined.DoneAll, null, Modifier.size(14.dp)) },
                                            label = { Text(if (relayBatchMode) "退出多选" else "多选", fontSize = 12.sp) }
                                        )
                                    }
                                    if (proxies.isNotEmpty()) {
                                        OutlinedButton(
                                            onClick = { showRelayBindDialog = true },
                                            border = BorderStroke(1.dp, SkyAccent),
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                                        ) {
                                            Icon(Icons.Outlined.Link, null, Modifier.size(15.dp), tint = SkyAccent)
                                            Spacer(Modifier.width(4.dp))
                                            Text("绑定中转", fontSize = 12.sp, color = SkyAccent)
                                        }
                                    }
                                }
                            }
                        }

                        if (relayBatchMode && relayedNodes.isNotEmpty()) {
                            item(key = "relay_batch_select_row") {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = "已选 ${selectedRelayIds.size} 条",
                                        fontSize = 12.sp,
                                        color = SlateMuted
                                    )
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        TextButton(
                                            onClick = { selectedRelayIds = relayedNodes.map { it.id }.toSet() },
                                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)
                                        ) {
                                            Text("全选", fontSize = 12.sp)
                                        }
                                        if (selectedRelayIds.isNotEmpty()) {
                                            TextButton(
                                                onClick = { selectedRelayIds = emptySet() },
                                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)
                                            ) {
                                                Text("清空", fontSize = 12.sp, color = RoseDanger)
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        if (relayedNodes.isEmpty()) {
                            item(key = "relay_empty") {
                                Surface(
                                    color = GlassCardFill,
                                    border = BorderStroke(1.dp, BorderGray),
                                    shape = MaterialTheme.shapes.medium,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = "暂无中转绑定",
                                        modifier = Modifier.padding(20.dp),
                                        fontSize = 13.sp,
                                        color = SlateMuted
                                    )
                                }
                            }
                        } else {
                            itemsIndexed(relayedNodes, key = { _, it -> it.id }) { _, node ->
                                val issue = resolveRelayIssue(node.dialerProxy)
                                val isSelected = node.id in selectedRelayIds
                                val borderColor = when {
                                    isSelected -> SkyAccent
                                    issue == RelayTargetIssue.MISSING -> RoseDanger
                                    issue == RelayTargetIssue.DISABLED -> AmberBadge
                                    else -> EmeraldActive
                                }
                                Card(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            if (relayBatchMode) {
                                                selectedRelayIds = if (isSelected) {
                                                    selectedRelayIds - node.id
                                                } else {
                                                    selectedRelayIds + node.id
                                                }
                                            } else {
                                                rebindRelayTarget = setOf(node.id) to node.dialerProxy
                                            }
                                        },
                                    colors = CardDefaults.cardColors(
                                        containerColor = if (isSelected) SkyAccent.copy(alpha = 0.14f) else GlassCardFill
                                    ),
                                    border = BorderStroke(1.5.dp, borderColor),
                                    elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(14.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        if (relayBatchMode) {
                                            Checkbox(
                                                checked = isSelected,
                                                onCheckedChange = {
                                                    selectedRelayIds = if (isSelected) {
                                                        selectedRelayIds - node.id
                                                    } else {
                                                        selectedRelayIds + node.id
                                                    }
                                                },
                                                colors = CheckboxDefaults.colors(checkedColor = SkyAccent),
                                                modifier = Modifier.size(32.dp)
                                            )
                                            Spacer(Modifier.width(6.dp))
                                        }
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = "${node.dialerProxy} → ${node.name}",
                                                fontFamily = FontFamily.Monospace,
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = SlateInk,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Spacer(Modifier.height(4.dp))
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                Text(
                                                    text = "中转: ${node.dialerProxy}  ·  ${node.server}:${node.port}",
                                                    fontFamily = FontFamily.Monospace,
                                                    fontSize = 12.sp,
                                                    color = SlateMuted,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.weight(1f, fill = false)
                                                )
                                                if (issue == RelayTargetIssue.DISABLED) {
                                                    BadgeTag("目标已停用", AmberBadge)
                                                } else if (issue == RelayTargetIssue.MISSING) {
                                                    BadgeTag("目标缺失", RoseDanger)
                                                }
                                            }
                                        }
                                        if (!relayBatchMode) {
                                            IconButton(onClick = { viewModel.clearNodeRelay(node.id) }) {
                                                Icon(Icons.Outlined.LinkOff, contentDescription = "解绑中转", tint = RoseDanger)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        if (showNodeBatchBar) {
            val selectedNodes = remember(proxies, selectedNodeIds) {
                proxies.filter { it.id in selectedNodeIds }
            }
            val selectedDomainIds = remember(selectedNodes) {
                selectedNodes.filter { !NodeNetworkTools.isIpAddress(it.server) }.map { it.id }
            }
            val selectedRestorableIds = remember(selectedNodes) {
                selectedNodes.filter {
                    NodeNetworkTools.isIpAddress(it.server) && !it.originalDomain.isNullOrBlank()
                }.map { it.id }
            }

            Surface(
                color = GlassCardFill,
                border = BorderStroke(1.dp, SkyAccent),
                shadowElevation = 4.dp,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(12.dp)
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "已选 ${selectedNodeIds.size} 个节点",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = SlateInk
                        )
                        TextButton(
                            onClick = {
                                batchMode = false
                                selectedNodeIds = emptySet()
                            },
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)
                        ) {
                            Text("完成", fontSize = 12.sp)
                        }
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                val uris = viewModel.exportNodesToUris(selectedNodeIds)
                                if (uris.isBlank()) {
                                    viewModel.postMessage("没有可导出的节点", isError = true)
                                } else {
                                    clipboard.setText(AnnotatedString(uris))
                                    viewModel.postMessage("已复制 ${selectedNodeIds.size} 条节点链接")
                                }
                            },
                            border = BorderStroke(1.dp, BorderGray),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                        ) {
                            Text("导出链接", fontSize = 12.sp, color = SlateInk)
                        }
                        if (groupNames.isNotEmpty()) {
                            OutlinedButton(
                                onClick = { showBatchAssignGroupsDialog = true },
                                border = BorderStroke(1.dp, BorderGray),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                            ) {
                                Text("入策略组", fontSize = 12.sp, color = SlateInk)
                            }
                        }
                        OutlinedButton(
                            onClick = { showBatchRenameDialog = true },
                            border = BorderStroke(1.dp, BorderGray),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                        ) {
                            Text("批量改名", fontSize = 12.sp, color = SlateInk)
                        }
                        if (selectedDomainIds.isNotEmpty()) {
                            OutlinedButton(
                                onClick = { viewModel.convertDomainNodesToIp(selectedDomainIds) },
                                border = BorderStroke(1.dp, EmeraldActive),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                            ) {
                                Text("转IP (${selectedDomainIds.size})", fontSize = 12.sp, color = EmeraldActive)
                            }
                        }
                        if (selectedRestorableIds.isNotEmpty()) {
                            OutlinedButton(
                                onClick = { viewModel.restoreNodesDomain(selectedRestorableIds) },
                                border = BorderStroke(1.dp, SkyAccent),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                            ) {
                                Text("恢复域名 (${selectedRestorableIds.size})", fontSize = 12.sp, color = SkyAccent)
                            }
                        }
                        if (otherProfiles.isNotEmpty()) {
                            OutlinedButton(
                                onClick = { transferringNodes = selectedNodes },
                                border = BorderStroke(1.dp, BorderGray),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                            ) {
                                Text("转配置", fontSize = 12.sp, color = SlateInk)
                            }
                        }
                        OutlinedButton(
                            onClick = { rebindRelayTarget = selectedNodeIds to null },
                            border = BorderStroke(1.dp, BorderGray),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                        ) {
                            Text("绑中转", fontSize = 12.sp, color = SlateInk)
                        }
                        OutlinedButton(
                            onClick = { showBatchDeleteConfirm = true },
                            border = BorderStroke(1.dp, RoseDanger),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                        ) {
                            Text("删除", fontSize = 12.sp, color = RoseDanger)
                        }
                    }
                }
            }
        } else if (showRelayBatchBar) {
            Surface(
                color = GlassCardFill,
                border = BorderStroke(1.dp, SkyAccent),
                shadowElevation = 4.dp,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(12.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "已选 ${selectedRelayIds.size} 条",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = SlateInk
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = { rebindRelayTarget = selectedRelayIds to null },
                            border = BorderStroke(1.dp, SkyAccent),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                        ) {
                            Text("改入口", fontSize = 12.sp, color = SkyAccent)
                        }
                        OutlinedButton(
                            onClick = {
                                viewModel.batchRebindRelay(selectedRelayIds, null)
                                selectedRelayIds = emptySet()
                                relayBatchMode = false
                            },
                            border = BorderStroke(1.dp, RoseDanger),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                        ) {
                            Text("解绑", fontSize = 12.sp, color = RoseDanger)
                        }
                    }
                }
            }
        } else if (subTab != 1) {
            FloatingActionButton(
                onClick = {
                    when (subTab) {
                        0 -> showAddNodeDialog = true
                        2 -> showAddSubDialog = true
                        else -> showRelayBindDialog = true
                    }
                },
                containerColor = SkyAccent,
                contentColor = PureWhite,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(16.dp)
            ) {
                Icon(
                    imageVector = when (subTab) {
                        0 -> Icons.Outlined.Add
                        2 -> Icons.Outlined.CloudDownload
                        else -> Icons.Outlined.Link
                    },
                    contentDescription = when (subTab) {
                        0 -> "添加节点"
                        2 -> "添加节点订阅"
                        else -> "绑定中转"
                    }
                )
            }
        }
    }

    if (showAddNodeDialog) {
        AddNodeDialog(
            groupNames = groupNames,
            onDismiss = { showAddNodeDialog = false },
            onAddUri = { uri, groups ->
                viewModel.addNodeFromUri(uri, groups)
            },
            onAddSubscription = { name, url, prefix, groups ->
                viewModel.addOrUpdateNodeSubscription(
                    existingId = null,
                    name = name,
                    url = url,
                    namePrefix = prefix,
                    autoAddToGroups = groups
                )
            },
            onAddYaml = { yaml, groups ->
                viewModel.addNodeFromYaml(yaml, groups)
            }
        )
    }

    if (showAddSubDialog || editingSub != null) {
        NodeSubscriptionDialog(
            existing = editingSub,
            groupNames = groupNames,
            onDismiss = {
                showAddSubDialog = false
                editingSub = null
            },
            onConfirm = { name, url, prefix, groups ->
                val ok = viewModel.addOrUpdateNodeSubscription(
                    existingId = editingSub?.id,
                    name = name,
                    url = url,
                    namePrefix = prefix,
                    autoAddToGroups = groups
                )
                if (ok) {
                    showAddSubDialog = false
                    editingSub = null
                }
                ok
            }
        )
    }

    deletingSub?.let { sub ->
        AlertDialog(
            onDismissRequest = { deletingSub = null },
            containerColor = androidx.compose.ui.graphics.Color(0xF2F6FBFF),
            title = { Text("删除节点订阅") },
            text = {
                Text(
                    text = "确定删除订阅「${sub.name}」（${sub.nodeCount} 个节点）？",
                    fontSize = 13.sp,
                    color = SlateInk
                )
            },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = RoseDanger),
                    onClick = {
                        deletingSub = null
                        viewModel.deleteNodeSubscription(sub.id, removeNodes = true)
                    }
                ) {
                    Text("删除并清理节点")
                }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(
                        onClick = {
                            deletingSub = null
                            viewModel.deleteNodeSubscription(sub.id, removeNodes = false)
                        }
                    ) {
                        Text("仅删订阅(留节点)")
                    }
                    TextButton(onClick = { deletingSub = null }) {
                        Text("取消")
                    }
                }
            }
        )
    }

    if (showRelayBindDialog) {
        BindRelayDialog(
            entryCandidates = entryCandidates,
            nodes = proxies,
            onDismiss = { showRelayBindDialog = false },
            onBind = { entry, exitIds ->
                showRelayBindDialog = false
                viewModel.bindRelayToNodes(exitIds, entry)
            }
        )
    }

    rebindRelayTarget?.let { (targetNodeIds, currentEntry) ->
        val excludedNames = remember(proxies, targetNodeIds) {
            proxies.filter { it.id in targetNodeIds }.mapTo(HashSet()) { it.name }
        }
        val candidates = remember(entryCandidates, excludedNames) {
            entryCandidates.filter { it !in excludedNames }
        }
        RebindRelayDialog(
            exitCount = targetNodeIds.size,
            initialEntry = currentEntry,
            entryCandidates = candidates,
            allowUnbind = currentEntry != null,
            onDismiss = { rebindRelayTarget = null },
            onConfirm = { newEntry ->
                rebindRelayTarget = null
                viewModel.batchRebindRelay(targetNodeIds, newEntry)
                selectedRelayIds = emptySet()
            }
        )
    }

    if (showBatchDomainToIpConfirm) {
        AlertDialog(
            onDismissRequest = { showBatchDomainToIpConfirm = false },
            containerColor = androidx.compose.ui.graphics.Color(0xF2F6FBFF),
            title = { Text("批量域名转 IP") },
            text = {
                Text(
                    text = "将当前 $domainNodeCount 个域名节点解析为 IP？",
                    fontSize = 13.sp,
                    color = SlateInk
                )
            },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = SkyAccent),
                    onClick = {
                        showBatchDomainToIpConfirm = false
                        viewModel.convertAllDomainNodesToIp()
                    }
                ) {
                    Text("开始转换")
                }
            },
            dismissButton = {
                TextButton(onClick = { showBatchDomainToIpConfirm = false }) { Text("取消") }
            }
        )
    }

    if (showRestoreDomainConfirm && restorableNodes.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { showRestoreDomainConfirm = false },
            containerColor = androidx.compose.ui.graphics.Color(0xF2F6FBFF),
            title = { Text("批量恢复域名") },
            text = {
                Text(
                    text = "确认将当前 ${restorableNodes.size} 个节点恢复为原域名？",
                    fontSize = 13.sp,
                    color = SlateInk
                )
            },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = SkyAccent),
                    onClick = {
                        showRestoreDomainConfirm = false
                        viewModel.restoreNodesDomain(restorableNodes.map { it.id })
                    }
                ) {
                    Text("确认恢复")
                }
            },
            dismissButton = {
                TextButton(onClick = { showRestoreDomainConfirm = false }) { Text("取消") }
            }
        )
    }

    if (showCleanFailedConfirm && failedFilteredNodes.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { showCleanFailedConfirm = false },
            containerColor = androidx.compose.ui.graphics.Color(0xF2F6FBFF),
            title = { Text("清理超时节点") },
            text = {
                Text(
                    text = "确定删除当前测速失败的 ${failedFilteredNodes.size} 个节点？",
                    fontSize = 13.sp,
                    color = SlateInk
                )
            },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = RoseDanger),
                    onClick = {
                        showCleanFailedConfirm = false
                        viewModel.cleanFailedNodes(failedFilteredNodes.map { it.id })
                    }
                ) {
                    Text("确认清理")
                }
            },
            dismissButton = {
                TextButton(onClick = { showCleanFailedConfirm = false }) { Text("取消") }
            }
        )
    }

    if (showBatchAssignGroupsDialog && selectedNodeIds.isNotEmpty()) {
        BatchAssignGroupsDialog(
            selectedCount = selectedNodeIds.size,
            groupNames = groupNames,
            onDismiss = { showBatchAssignGroupsDialog = false },
            onConfirm = { chosenGroups, addMode ->
                showBatchAssignGroupsDialog = false
                viewModel.batchAssignGroups(selectedNodeIds, chosenGroups, addMode)
            }
        )
    }

    if (showBatchRenameDialog && selectedNodeIds.isNotEmpty()) {
        BatchRenameDialog(
            selectedCount = selectedNodeIds.size,
            onDismiss = { showBatchRenameDialog = false },
            onConfirm = { prefix, search, replace ->
                showBatchRenameDialog = false
                viewModel.batchRenameNodes(selectedNodeIds, prefix, search, replace)
            }
        )
    }

    if (showBatchDeleteConfirm && selectedNodeIds.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { showBatchDeleteConfirm = false },
            containerColor = androidx.compose.ui.graphics.Color(0xF2F6FBFF),
            title = { Text("批量删除节点") },
            text = {
                Text(
                    text = "确定删除已选的 ${selectedNodeIds.size} 个节点？",
                    fontSize = 13.sp,
                    color = SlateInk
                )
            },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = RoseDanger),
                    onClick = {
                        showBatchDeleteConfirm = false
                        viewModel.batchDeleteNodes(selectedNodeIds)
                        selectedNodeIds = emptySet()
                        batchMode = false
                    }
                ) {
                    Text("确认删除")
                }
            },
            dismissButton = {
                TextButton(onClick = { showBatchDeleteConfirm = false }) { Text("取消") }
            }
        )
    }

    transferringNodes?.let { nodesToTransfer ->
        TransferNodeDialog(
            nodes = nodesToTransfer,
            otherProfiles = otherProfiles,
            loadProfile = { viewModel.loadProfileForPicker(it) },
            onDismiss = { transferringNodes = null },
            onConfirm = { targetProfileId, move, targetGroups ->
                transferringNodes = null
                if (nodesToTransfer.size == 1) {
                    viewModel.transferNodeToProfile(nodesToTransfer.first().id, targetProfileId, move, targetGroups)
                } else {
                    viewModel.batchTransferNodes(
                        nodesToTransfer.map { it.id }.toSet(),
                        targetProfileId,
                        move,
                        targetGroups
                    )
                    selectedNodeIds = emptySet()
                    batchMode = false
                }
            }
        )
    }

    if (showImportFromProfileDialog && otherProfiles.isNotEmpty()) {
        ImportFromProfileDialog(
            otherProfiles = otherProfiles,
            currentGroupNames = groupNames,
            loadProfile = { viewModel.loadProfileForPicker(it) },
            onDismiss = { showImportFromProfileDialog = false },
            onConfirm = { sourceId, nodeIds, targetGroups ->
                showImportFromProfileDialog = false
                viewModel.importNodesFromProfile(sourceId, nodeIds, targetGroups)
            }
        )
    }

    editingNode?.let { node ->
        val initialGroups = remember(node.id, proxyGroups) {
            proxyGroups.filter { node.name in it.proxies }.map { it.name }.toSet()
        }
        EditNodeDialog(
            node = node,
            groupNames = groupNames,
            initialGroups = initialGroups,
            entryCandidates = entryCandidates,
            latency = uiState.nodeLatencies[node.id],
            onTestLatency = { viewModel.testNodeLatency(node.id) },
            onCopyUri = {
                val uri = viewModel.exportNodeToUri(node.id)
                if (uri.isNullOrBlank()) {
                    viewModel.postMessage("暂不支持导出该协议", isError = true)
                } else {
                    clipboard.setText(AnnotatedString(uri))
                    viewModel.postMessage("已复制节点链接")
                }
            },
            onResolveDomain = { domain -> viewModel.resolveDomainCandidates(domain) },
            onConvertToIp = { chosenIp ->
                editingNode = null
                viewModel.convertDomainNodesToIp(listOf(node.id), chosenIp)
            },
            onRestoreDomain = {
                editingNode = null
                viewModel.restoreNodesDomain(listOf(node.id))
            },
            onDismiss = { editingNode = null },
            onSaveBasic = { name, server, port, udp, dialer, selectedGroups ->
                editingNode = null
                viewModel.updateNodeWithGroups(node.id, name, server, port, udp, dialer, selectedGroups)
            },
            onSaveRawYaml = { raw ->
                viewModel.updateNodeRawYaml(node.id, raw)
            }
        )
    }
}

@Composable
private fun NodeSubscriptionsPane(
    subscriptions: List<NodeSubscription>,
    isLoading: Boolean,
    onRefreshAll: () -> Unit,
    onRefreshOne: (NodeSubscription) -> Unit,
    onEdit: (NodeSubscription) -> Unit,
    onDelete: (NodeSubscription) -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 84.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item(key = "subs_header") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "共 ${subscriptions.size} 个节点订阅",
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.weight(1f)
                )
                if (subscriptions.isNotEmpty()) {
                    OutlinedButton(
                        onClick = onRefreshAll,
                        enabled = !isLoading,
                        border = BorderStroke(1.dp, BorderGray),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                    ) {
                        Icon(Icons.Outlined.Refresh, null, Modifier.size(15.dp), tint = SkyAccent)
                        Spacer(Modifier.width(4.dp))
                        Text("全部更新", fontSize = 12.sp, color = SlateInk)
                    }
                }
            }
        }

        if (subscriptions.isEmpty()) {
            item(key = "subs_empty") {
                Surface(
                    color = GlassCardFill,
                    border = BorderStroke(1.dp, BorderGray),
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "暂无节点订阅",
                        modifier = Modifier.padding(20.dp),
                        fontSize = 13.sp,
                        color = SlateMuted
                    )
                }
            }
        } else {
            items(subscriptions, key = { it.id }) { sub ->
                NodeSubscriptionCard(
                    sub = sub,
                    isLoading = isLoading,
                    onRefresh = { onRefreshOne(sub) },
                    onEdit = { onEdit(sub) },
                    onDelete = { onDelete(sub) }
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NodeSubscriptionCard(
    sub: NodeSubscription,
    isLoading: Boolean,
    onRefresh: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    val updatedLabel = remember(sub.lastUpdatedAt) {
        if (sub.lastUpdatedAt <= 0L) {
            "尚未更新"
        } else {
            SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date(sub.lastUpdatedAt))
        }
    }
    val quotaUi = remember(sub.userinfo) {
        formatSubscriptionUserinfo(sub.userinfo)
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = GlassCardFill),
        border = BorderStroke(1.dp, BorderGray),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = sub.name,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        BadgeTag("${sub.nodeCount} 节点", SkyAccent)
                        if (sub.namePrefix.isNotBlank()) {
                            BadgeTag("前缀:${sub.namePrefix.trim()}", AmberBadge)
                        }
                        if (quotaUi != null) {
                            BadgeTag(
                                text = quotaUi.label,
                                color = if (quotaUi.isExpired) RoseDanger else SkyAccent
                            )
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = sub.url,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.sp,
                        color = SlateMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(onClick = onRefresh, enabled = !isLoading, modifier = Modifier.size(34.dp)) {
                    Icon(Icons.Outlined.Refresh, contentDescription = "更新订阅节点", tint = SkyAccent, modifier = Modifier.size(19.dp))
                }
                IconButton(onClick = onEdit, enabled = !isLoading, modifier = Modifier.size(34.dp)) {
                    Icon(Icons.Outlined.Edit, contentDescription = "编辑订阅", tint = SlateMuted, modifier = Modifier.size(18.dp))
                }
                IconButton(onClick = onDelete, enabled = !isLoading, modifier = Modifier.size(34.dp)) {
                    Icon(Icons.Outlined.DeleteOutline, contentDescription = "删除订阅", tint = RoseDanger, modifier = Modifier.size(18.dp))
                }
            }
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (sub.autoAddToGroups.isNotEmpty()) {
                        "自动加入: ${sub.autoAddToGroups.joinToString("、")}"
                    } else {
                        "仅导入节点"
                    },
                    fontSize = 12.sp,
                    color = if (sub.autoAddToGroups.isNotEmpty()) EmeraldActive else SlateMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = updatedLabel,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.sp,
                    color = SlateMuted
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NodeSubscriptionDialog(
    existing: NodeSubscription?,
    groupNames: List<String>,
    onDismiss: () -> Unit,
    onConfirm: suspend (name: String, url: String, namePrefix: String, autoAddToGroups: List<String>) -> Boolean
) {
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf(existing?.name.orEmpty()) }
    var url by remember { mutableStateOf(existing?.url.orEmpty()) }
    var namePrefix by remember { mutableStateOf(existing?.namePrefix.orEmpty()) }
    var selectedGroups by remember { mutableStateOf(existing?.autoAddToGroups?.toSet() ?: emptySet()) }
    var busy by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        containerColor = androidx.compose.ui.graphics.Color(0xF2F6FBFF),
        title = { Text(if (existing == null) "添加节点订阅" else "编辑节点订阅") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("订阅名称") },
                    placeholder = { Text("备用机场 / 落地节点", fontSize = 12.sp) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it },
                    label = { Text("订阅链接") },
                    placeholder = { Text("https://...") },
                    minLines = 2,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = namePrefix,
                    onValueChange = { namePrefix = it },
                    label = { Text("节点名称前缀（可选）") },
                    placeholder = { Text("[备用] ") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (groupNames.isNotEmpty()) {
                    Text("自动加入策略组（可选）", style = MaterialTheme.typography.labelMedium)
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        groupNames.forEach { groupName ->
                            val isSelected = groupName in selectedGroups
                            FilterChip(
                                selected = isSelected,
                                onClick = {
                                    selectedGroups = if (isSelected) selectedGroups - groupName else selectedGroups + groupName
                                },
                                label = { Text(groupName, fontSize = 12.sp) }
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                colors = ButtonDefaults.buttonColors(containerColor = SkyAccent),
                onClick = {
                    if (busy) return@Button
                    busy = true
                    scope.launch {
                        onConfirm(
                            name.ifBlank { "节点订阅" },
                            url,
                            namePrefix,
                            groupNames.filter { it in selectedGroups }
                        )
                        busy = false
                    }
                },
                enabled = url.isNotBlank() && !busy
            ) {
                Text(if (busy) "拉取中..." else "保存并拉取")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !busy) { Text("取消") }
        }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BindRelayDialog(
    entryCandidates: List<String>,
    nodes: List<ProxyNode>,
    onDismiss: () -> Unit,
    onBind: (entryProxy: String, exitNodeIds: Set<String>) -> Unit
) {
    var entryProxy by remember { mutableStateOf(entryCandidates.firstOrNull().orEmpty()) }
    var selectedExitIds by remember { mutableStateOf(setOf<String>()) }
    var search by remember { mutableStateOf("") }

    val availableExits = remember(nodes, entryProxy, search) {
        val q = search.trim()
        nodes.filter { node ->
            node.name != entryProxy &&
                (q.isEmpty() || node.name.contains(q, ignoreCase = true) || node.server.contains(q, ignoreCase = true))
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = androidx.compose.ui.graphics.Color(0xF2F6FBFF),
        title = { Text("绑定节点中转") },
        text = {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 460.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                item(key = "relay_entry_picker") {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("1. 选择入口前置代理", style = MaterialTheme.typography.labelMedium)
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            entryCandidates.forEach { candidate ->
                                FilterChip(
                                    selected = entryProxy == candidate,
                                    onClick = {
                                        entryProxy = candidate
                                        val sameNameIds = nodes.filter { it.name == candidate }.mapTo(HashSet()) { it.id }
                                        if (sameNameIds.isNotEmpty()) {
                                            selectedExitIds = selectedExitIds - sameNameIds
                                        }
                                    },
                                    label = { Text(candidate, fontSize = 12.sp) }
                                )
                            }
                        }
                    }
                }

                item(key = "relay_exit_header") {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("2. 选择出口落地节点 (${selectedExitIds.size})", style = MaterialTheme.typography.labelMedium)
                            if (availableExits.isNotEmpty()) {
                                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    TextButton(
                                        onClick = { selectedExitIds = selectedExitIds + availableExits.map { it.id } },
                                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)
                                    ) {
                                        Text("全选", fontSize = 12.sp)
                                    }
                                    if (selectedExitIds.isNotEmpty()) {
                                        TextButton(
                                            onClick = { selectedExitIds = emptySet() },
                                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)
                                        ) {
                                            Text("清空", fontSize = 12.sp, color = RoseDanger)
                                        }
                                    }
                                }
                            }
                        }
                        OutlinedTextField(
                            value = search,
                            onValueChange = { search = it },
                            placeholder = { Text("筛选出口节点...", fontSize = 12.sp) },
                            leadingIcon = { Icon(Icons.Outlined.Search, null, Modifier.size(16.dp)) },
                            trailingIcon = {
                                if (search.isNotEmpty()) {
                                    IconButton(onClick = { search = "" }) {
                                        Icon(Icons.Outlined.Close, contentDescription = "清除", modifier = Modifier.size(16.dp))
                                    }
                                }
                            },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }

                if (availableExits.isEmpty()) {
                    item(key = "relay_exit_empty") {
                        Text("无匹配出口节点", fontSize = 12.sp, color = SlateMuted)
                    }
                } else {
                    items(availableExits, key = { it.id }) { node ->
                        val isSelected = node.id in selectedExitIds
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    selectedExitIds = if (isSelected) selectedExitIds - node.id else selectedExitIds + node.id
                                },
                            color = if (isSelected) EmeraldActive.copy(alpha = 0.1f) else SoftSurface,
                            border = BorderStroke(1.dp, if (isSelected) EmeraldActive else BorderGray),
                            shape = MaterialTheme.shapes.small
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = node.name,
                                    fontSize = 12.sp,
                                    color = if (isSelected) EmeraldActive else SlateInk,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                if (!node.dialerProxy.isNullOrBlank()) {
                                    BadgeTag("已绑:${node.dialerProxy}", AmberBadge)
                                }
                                Text(
                                    text = node.type.uppercase(),
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 12.sp,
                                    color = SlateMuted
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                colors = ButtonDefaults.buttonColors(containerColor = SkyAccent),
                onClick = { onBind(entryProxy, selectedExitIds) },
                enabled = entryProxy.isNotBlank() && selectedExitIds.isNotEmpty()
            ) {
                Text("绑定中转")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RebindRelayDialog(
    exitCount: Int,
    initialEntry: String?,
    entryCandidates: List<String>,
    allowUnbind: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (String?) -> Unit
) {
    var entryProxy by remember {
        mutableStateOf(initialEntry?.takeIf { it.isNotBlank() } ?: entryCandidates.firstOrNull().orEmpty())
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = androidx.compose.ui.graphics.Color(0xF2F6FBFF),
        title = { Text(if (exitCount == 1) "修改中转入口" else "批量修改中转 ($exitCount 个)") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("选择入口前置代理", style = MaterialTheme.typography.labelMedium)
                if (entryCandidates.isNotEmpty()) {
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        entryCandidates.forEach { candidate ->
                            FilterChip(
                                selected = entryProxy == candidate,
                                onClick = { entryProxy = candidate },
                                label = { Text(candidate, fontSize = 12.sp) }
                            )
                        }
                    }
                }
                OutlinedTextField(
                    value = entryProxy,
                    onValueChange = { entryProxy = it },
                    label = { Text("中转入口") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                colors = ButtonDefaults.buttonColors(containerColor = SkyAccent),
                enabled = entryProxy.isNotBlank(),
                onClick = { onConfirm(entryProxy.trim()) }
            ) {
                Text("绑定中转")
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (allowUnbind) {
                    TextButton(onClick = { onConfirm(null) }) {
                        Text("解绑", color = RoseDanger)
                    }
                }
                TextButton(onClick = onDismiss) { Text("取消") }
            }
        }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NodeCard(
    node: ProxyNode,
    subscriptionName: String?,
    latency: LatencyResult?,
    relayIssue: RelayTargetIssue?,
    canTransfer: Boolean,
    isDragging: Boolean,
    showDragHandle: Boolean,
    batchMode: Boolean,
    isSelected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    onTestLatency: () -> Unit,
    onConvertDomainToIp: () -> Unit,
    onRestoreDomain: () -> Unit,
    onTransfer: () -> Unit,
    onDelete: () -> Unit
) {
    val isDomain = remember(node.server) { !NodeNetworkTools.isIpAddress(node.server) }
    val canRestoreDomain = !isDomain && !node.originalDomain.isNullOrBlank()

    Card(
        modifier = modifier
            .fillMaxWidth()
            .clickable { onClick() },
        colors = CardDefaults.cardColors(
            containerColor = if (isSelected) SkyAccent.copy(alpha = 0.14f) else GlassCardFill
        ),
        border = BorderStroke(
            if (isDragging || isSelected) 1.5.dp else 1.dp,
            if (isDragging || isSelected) SkyAccent else BorderGray
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (batchMode) {
                Checkbox(
                    checked = isSelected,
                    onCheckedChange = { onClick() },
                    colors = CheckboxDefaults.colors(checkedColor = SkyAccent),
                    modifier = Modifier.size(32.dp)
                )
                Spacer(Modifier.width(6.dp))
            } else if (showDragHandle) {
                Icon(
                    imageVector = Icons.Outlined.DragIndicator,
                    contentDescription = "长按拖动",
                    tint = SlateMuted,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(8.dp))
            }
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = node.name,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    Spacer(Modifier.width(6.dp))
                    BadgeTag(node.type.uppercase(), SkyAccent)
                    if (node.source == NodeSource.CUSTOM) {
                        Spacer(Modifier.width(4.dp))
                        BadgeTag("自定义", EmeraldActive)
                    } else if (!subscriptionName.isNullOrBlank()) {
                        Spacer(Modifier.width(4.dp))
                        BadgeTag(subscriptionName, AmberBadge)
                    } else if (!node.originProfileName.isNullOrBlank()) {
                        Spacer(Modifier.width(4.dp))
                        BadgeTag("池:${node.originProfileName}", AmberBadge)
                    }
                }
                Spacer(Modifier.height(4.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = "${node.server}:${node.port}",
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.sp,
                        color = SlateMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    LatencyChip(latency = latency, onClick = onTestLatency)
                    if (isDomain) {
                        Surface(
                            color = EmeraldActive.copy(alpha = 0.1f),
                            shape = MaterialTheme.shapes.extraSmall,
                            modifier = Modifier.clickable { onConvertDomainToIp() }
                        ) {
                            Text(
                                text = "转IP",
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                fontFamily = FontFamily.Monospace,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = EmeraldActive
                            )
                        }
                    } else if (canRestoreDomain) {
                        Surface(
                            color = SkyAccent.copy(alpha = 0.1f),
                            shape = MaterialTheme.shapes.extraSmall,
                            modifier = Modifier.clickable { onRestoreDomain() }
                        ) {
                            Text(
                                text = "恢复域名",
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                fontFamily = FontFamily.Monospace,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = SkyAccent
                            )
                        }
                    }
                }
                if (!node.dialerProxy.isNullOrBlank()) {
                    Spacer(Modifier.height(4.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        BadgeTag("中转: ${node.dialerProxy}", AmberBadge)
                        if (relayIssue == RelayTargetIssue.DISABLED) {
                            BadgeTag("目标已停用", AmberBadge)
                        } else if (relayIssue == RelayTargetIssue.MISSING) {
                            BadgeTag("目标缺失", RoseDanger)
                        }
                    }
                }
            }
            if (!batchMode) {
                if (canTransfer) {
                    IconButton(onClick = onTransfer, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Outlined.DriveFileMove, contentDescription = "复制/移动到其他配置", tint = SkyAccent, modifier = Modifier.size(18.dp))
                    }
                }
                IconButton(onClick = onDelete, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Outlined.DeleteOutline, contentDescription = "删除节点", tint = RoseDanger, modifier = Modifier.size(18.dp))
                }
            }
        }
    }
}

@Composable
private fun LatencyChip(
    latency: LatencyResult?,
    onClick: () -> Unit
) {
    val (label, color) = when {
        latency == null -> "测速" to SlateMuted
        latency.testing -> "测速中..." to SkyAccent
        latency.latencyMs != null -> {
            val ms = latency.latencyMs
            val c = when {
                ms < 150 -> EmeraldActive
                ms < 400 -> AmberBadge
                else -> RoseDanger
            }
            "${ms}ms" to c
        }
        else -> (latency.error ?: "失败") to RoseDanger
    }
    Surface(
        color = color.copy(alpha = 0.12f),
        shape = MaterialTheme.shapes.extraSmall,
        modifier = Modifier.clickable { onClick() }
    ) {
        Text(
            text = label,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
            fontFamily = FontFamily.Monospace,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            color = color
        )
    }
}

@Composable
private fun BadgeTag(text: String, color: Color) {
    Surface(
        color = color.copy(alpha = 0.1f),
        shape = MaterialTheme.shapes.extraSmall
    ) {
        Text(
            text = text,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
            fontFamily = FontFamily.Monospace,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            color = color,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AddNodeDialog(
    groupNames: List<String>,
    onDismiss: () -> Unit,
    onAddUri: suspend (String, List<String>) -> Boolean,
    onAddSubscription: suspend (name: String, url: String, namePrefix: String, autoAddToGroups: List<String>) -> Boolean,
    onAddYaml: suspend (String, List<String>) -> Boolean
) {
    val scope = rememberCoroutineScope()
    var tab by remember { mutableIntStateOf(0) } // 0 = 订阅导入, 1 = URI 链接, 2 = YAML
    var subName by remember { mutableStateOf("") }
    var subUrl by remember { mutableStateOf("") }
    var subPrefix by remember { mutableStateOf("") }
    var selectedGroups by remember { mutableStateOf(setOf<String>()) }
    var uriInput by remember { mutableStateOf("") }
    var yamlInput by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        containerColor = androidx.compose.ui.graphics.Color(0xF2F6FBFF),
        title = { Text("添加节点") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                TabRow(selectedTabIndex = tab, containerColor = GlassCardFill) {
                    Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text("订阅导入", fontSize = 12.sp) })
                    Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text("URI 链接", fontSize = 12.sp) })
                    Tab(selected = tab == 2, onClick = { tab = 2 }, text = { Text("YAML", fontSize = 12.sp) })
                }

                when (tab) {
                    0 -> {
                        OutlinedTextField(
                            value = subName,
                            onValueChange = { subName = it },
                            label = { Text("订阅名称") },
                            placeholder = { Text("备用机场 / 落地订阅", fontSize = 12.sp) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = subUrl,
                            onValueChange = { subUrl = it },
                            label = { Text("订阅链接") },
                            placeholder = { Text("https://...") },
                            minLines = 2,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = subPrefix,
                            onValueChange = { subPrefix = it },
                            label = { Text("节点名称前缀（可选）") },
                            placeholder = { Text("[备用] ") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    1 -> {
                        OutlinedTextField(
                            value = uriInput,
                            onValueChange = { uriInput = it },
                            label = { Text("URI 链接（支持多行）") },
                            placeholder = {
                                Text(
                                    text = "vless://uuid@example.com:443?security=tls#香港节点\ntrojan://password@example.com:443#日本节点",
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 12.sp,
                                    color = SlateMuted.copy(alpha = 0.6f)
                                )
                            },
                            minLines = 5,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    else -> {
                        OutlinedTextField(
                            value = yamlInput,
                            onValueChange = { yamlInput = it },
                            label = { Text("节点 YAML") },
                            placeholder = {
                                Text(
                                    text = "- name: 自建落地节点\n  type: socks5\n  server: 198.51.100.10\n  port: 10808\n  username: user\n  password: pass\n  udp: true",
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 12.sp,
                                    color = SlateMuted.copy(alpha = 0.6f)
                                )
                            },
                            textStyle = MaterialTheme.typography.labelMedium,
                            minLines = 7,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }

                if (groupNames.isNotEmpty()) {
                    Text("自动加入策略组（可选）", style = MaterialTheme.typography.labelMedium)
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        groupNames.forEach { g ->
                            val isSelected = g in selectedGroups
                            FilterChip(
                                selected = isSelected,
                                onClick = {
                                    selectedGroups = if (isSelected) selectedGroups - g else selectedGroups + g
                                },
                                label = { Text(g, fontSize = 12.sp) }
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                colors = ButtonDefaults.buttonColors(containerColor = SkyAccent),
                onClick = {
                    if (busy) return@Button
                    val chosenGroups = groupNames.filter { it in selectedGroups }
                    busy = true
                    scope.launch {
                        val ok = when (tab) {
                            0 -> onAddSubscription(
                                subName.ifBlank { "节点订阅" },
                                subUrl,
                                subPrefix,
                                chosenGroups
                            )
                            1 -> onAddUri(uriInput, chosenGroups)
                            else -> onAddYaml(yamlInput, chosenGroups)
                        }
                        busy = false
                        if (ok) onDismiss()
                    }
                },
                enabled = !busy && when (tab) {
                    0 -> subUrl.isNotBlank()
                    1 -> uriInput.isNotBlank()
                    else -> yamlInput.isNotBlank()
                }
            ) {
                Text(if (busy) "处理中..." else if (tab == 0) "订阅并拉取" else "添加")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !busy) { Text("取消") }
        }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EditNodeDialog(
    node: ProxyNode,
    groupNames: List<String>,
    initialGroups: Set<String>,
    entryCandidates: List<String>,
    latency: LatencyResult?,
    onTestLatency: () -> Unit,
    onCopyUri: () -> Unit,
    onResolveDomain: suspend (String) -> Result<List<String>>,
    onConvertToIp: (String) -> Unit,
    onRestoreDomain: () -> Unit,
    onDismiss: () -> Unit,
    onSaveBasic: (name: String, server: String, port: Int, udp: Boolean, dialerProxy: String?, selectedGroups: List<String>) -> Unit,
    onSaveRawYaml: suspend (String) -> Boolean
) {
    val scope = rememberCoroutineScope()
    var tab by remember { mutableIntStateOf(0) }
    var name by remember { mutableStateOf(node.name) }
    var server by remember { mutableStateOf(node.server) }
    var portText by remember { mutableStateOf(node.port.toString()) }
    var udp by remember { mutableStateOf(node.udp) }
    var dialerProxy by remember { mutableStateOf(node.dialerProxy.orEmpty()) }
    var selectedGroups by remember(node.id, initialGroups) { mutableStateOf(initialGroups) }
    var rawYaml by remember { mutableStateOf(node.rawYaml) }
    var resolvingIps by remember { mutableStateOf(false) }
    var resolvedIps by remember { mutableStateOf<List<String>>(emptyList()) }
    var resolveError by remember { mutableStateOf<String?>(null) }
    var savingYaml by remember { mutableStateOf(false) }

    val serverIsDomain = remember(server) { server.isNotBlank() && !NodeNetworkTools.isIpAddress(server) }
    val effectiveOriginalDomain = remember(server, node.originalDomain) {
        if (NodeNetworkTools.isIpAddress(server)) {
            node.originalDomain?.trim()?.takeIf { it.isNotEmpty() }
        } else {
            null
        }
    }

    AlertDialog(
        onDismissRequest = { if (!savingYaml) onDismiss() },
        containerColor = androidx.compose.ui.graphics.Color(0xF2F6FBFF),
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("编辑节点")
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Surface(
                        color = SkyAccent.copy(alpha = 0.1f),
                        shape = MaterialTheme.shapes.extraSmall,
                        modifier = Modifier.clickable { onCopyUri() }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Icon(Icons.Outlined.ContentCopy, null, Modifier.size(12.dp), tint = SkyAccent)
                            Text("复制链接", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = SkyAccent)
                        }
                    }
                    LatencyChip(latency = latency, onClick = onTestLatency)
                }
            }
        },
        text = {
            Column {
                TabRow(selectedTabIndex = tab, containerColor = GlassCardFill) {
                    Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text("基础字段") })
                    Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text("原始 YAML") })
                }
                Spacer(Modifier.height(10.dp))
                if (tab == 0) {
                    Column(
                        modifier = Modifier.verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = name,
                            onValueChange = { name = it },
                            label = { Text("节点名称") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = server,
                                onValueChange = {
                                    server = it
                                    resolvedIps = emptyList()
                                    resolveError = null
                                },
                                label = { Text("服务器地址") },
                                singleLine = true,
                                modifier = Modifier.weight(2f)
                            )
                            OutlinedTextField(
                                value = portText,
                                onValueChange = { portText = it.filter { ch -> ch.isDigit() } },
                                label = { Text("端口") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                        }

                        if (effectiveOriginalDomain != null) {
                            Surface(
                                color = SoftSurface,
                                border = BorderStroke(1.dp, BorderGray),
                                shape = MaterialTheme.shapes.small,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = "原域名: $effectiveOriginalDomain",
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 12.sp,
                                        color = SlateInk,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        TextButton(
                                            enabled = !resolvingIps,
                                            onClick = {
                                                resolvingIps = true
                                                resolveError = null
                                                scope.launch {
                                                    onResolveDomain(effectiveOriginalDomain)
                                                        .onSuccess { ips -> resolvedIps = ips }
                                                        .onFailure { err -> resolveError = err.message ?: "解析失败" }
                                                    resolvingIps = false
                                                }
                                            },
                                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)
                                        ) {
                                            Text(if (resolvingIps) "解析中..." else "解析其他 IP", fontSize = 12.sp)
                                        }
                                        TextButton(
                                            onClick = onRestoreDomain,
                                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)
                                        ) {
                                            Text("恢复域名", fontSize = 12.sp, color = SkyAccent)
                                        }
                                    }
                                }
                            }
                        } else if (serverIsDomain) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "域名解析候选 IP",
                                    fontSize = 12.sp,
                                    color = SlateMuted,
                                    modifier = Modifier.weight(1f)
                                )
                                TextButton(
                                    enabled = !resolvingIps,
                                    onClick = {
                                        resolvingIps = true
                                        resolveError = null
                                        scope.launch {
                                            onResolveDomain(server)
                                                .onSuccess { ips -> resolvedIps = ips }
                                                .onFailure { err -> resolveError = err.message ?: "解析失败" }
                                            resolvingIps = false
                                        }
                                    }
                                ) {
                                    Text(if (resolvingIps) "解析中..." else "解析域名", fontSize = 12.sp)
                                }
                            }
                        }

                        if (resolveError != null) {
                            Text(resolveError!!, fontSize = 12.sp, color = RoseDanger)
                        }
                        if (resolvedIps.isNotEmpty()) {
                            FlowRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                resolvedIps.forEach { ip ->
                                    FilterChip(
                                        selected = false,
                                        onClick = { onConvertToIp(ip) },
                                        label = { Text(ip, fontFamily = FontFamily.Monospace, fontSize = 12.sp) }
                                    )
                                }
                            }
                        }

                        if (groupNames.isNotEmpty()) {
                            Text("所属策略组", style = MaterialTheme.typography.labelMedium)
                            FlowRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                groupNames.forEach { groupName ->
                                    val isSelected = groupName in selectedGroups
                                    FilterChip(
                                        selected = isSelected,
                                        onClick = {
                                            selectedGroups = if (isSelected) selectedGroups - groupName else selectedGroups + groupName
                                        },
                                        label = { Text(groupName, fontSize = 12.sp) }
                                    )
                                }
                            }
                        }

                        Text("中转入口", style = MaterialTheme.typography.labelMedium)
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            FilterChip(
                                selected = dialerProxy.isBlank(),
                                onClick = { dialerProxy = "" },
                                label = { Text("不中转", fontSize = 12.sp) }
                            )
                            entryCandidates.filter { it != node.name }.forEach { candidate ->
                                FilterChip(
                                    selected = dialerProxy == candidate,
                                    onClick = { dialerProxy = candidate },
                                    label = { Text(candidate, fontSize = 12.sp) }
                                )
                            }
                        }
                        OutlinedTextField(
                            value = dialerProxy,
                            onValueChange = { dialerProxy = it },
                            label = { Text("中转入口（留空直连）") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("启用 UDP 转发", style = MaterialTheme.typography.bodyMedium)
                            Switch(checked = udp, onCheckedChange = { udp = it })
                        }
                    }
                } else {
                    OutlinedTextField(
                        value = rawYaml,
                        onValueChange = { rawYaml = it },
                        label = { Text("原始 YAML") },
                        textStyle = MaterialTheme.typography.labelMedium,
                        minLines = 8,
                        maxLines = 14,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        },
        confirmButton = {
            Button(
                colors = ButtonDefaults.buttonColors(containerColor = SkyAccent),
                enabled = !savingYaml,
                onClick = {
                    if (tab == 0) {
                        onSaveBasic(
                            name,
                            server,
                            portText.toIntOrNull() ?: node.port,
                            udp,
                            dialerProxy.ifBlank { null },
                            groupNames.filter { it in selectedGroups }
                        )
                    } else {
                        savingYaml = true
                        scope.launch {
                            val ok = onSaveRawYaml(rawYaml)
                            savingYaml = false
                            if (ok) onDismiss()
                        }
                    }
                }
            ) {
                Text(if (savingYaml) "保存中..." else "保存")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !savingYaml) { Text("取消") }
        }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TransferNodeDialog(
    nodes: List<ProxyNode>,
    otherProfiles: List<ProfileMeta>,
    loadProfile: suspend (String) -> SplitProfile?,
    onDismiss: () -> Unit,
    onConfirm: (targetProfileId: String, move: Boolean, targetGroups: List<String>) -> Unit
) {
    var selectedTargetId by remember { mutableStateOf(otherProfiles.firstOrNull()?.id.orEmpty()) }
    var moveMode by remember { mutableStateOf(false) }
    var targetProfile by remember { mutableStateOf<SplitProfile?>(null) }
    var selectedGroups by remember { mutableStateOf(setOf<String>()) }

    LaunchedEffect(selectedTargetId) {
        selectedGroups = emptySet()
        targetProfile = if (selectedTargetId.isNotBlank()) loadProfile(selectedTargetId) else null
    }

    val targetGroupNames = targetProfile?.proxyGroups?.map { it.name }.orEmpty()

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = androidx.compose.ui.graphics.Color(0xF2F6FBFF),
        title = { Text("跨配置转移节点") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = if (nodes.size == 1) "节点：${nodes.first().name}" else "已选 ${nodes.size} 个节点",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = SlateInk
                )
                Text("1. 操作方式", style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = !moveMode,
                        onClick = { moveMode = false },
                        label = { Text("复制到目标配置", fontSize = 12.sp) }
                    )
                    FilterChip(
                        selected = moveMode,
                        onClick = { moveMode = true },
                        label = { Text("移动到目标配置", fontSize = 12.sp) }
                    )
                }
                Text("2. 选择目标配置", style = MaterialTheme.typography.labelMedium)
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    otherProfiles.forEach { profile ->
                        val isSelected = profile.id == selectedTargetId
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { selectedTargetId = profile.id },
                            color = if (isSelected) SkyAccent.copy(alpha = 0.1f) else SoftSurface,
                            border = BorderStroke(1.dp, if (isSelected) SkyAccent else BorderGray),
                            shape = MaterialTheme.shapes.small
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = profile.name,
                                    fontSize = 13.sp,
                                    color = if (isSelected) SkyAccent else SlateInk,
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    text = "${profile.nodeCount} 节点",
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 12.sp,
                                    color = SlateMuted
                                )
                            }
                        }
                    }
                }
                if (targetGroupNames.isNotEmpty()) {
                    Text("3. 加入目标策略组（可选）", style = MaterialTheme.typography.labelMedium)
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        targetGroupNames.forEach { groupName ->
                            val isSelected = groupName in selectedGroups
                            FilterChip(
                                selected = isSelected,
                                onClick = {
                                    selectedGroups = if (isSelected) selectedGroups - groupName else selectedGroups + groupName
                                },
                                label = { Text(groupName, fontSize = 12.sp) }
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                colors = ButtonDefaults.buttonColors(containerColor = SkyAccent),
                enabled = selectedTargetId.isNotBlank(),
                onClick = {
                    onConfirm(
                        selectedTargetId,
                        moveMode,
                        targetGroupNames.filter { it in selectedGroups }
                    )
                }
            ) {
                Text(if (moveMode) "移动过去" else "复制过去")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ImportFromProfileDialog(
    otherProfiles: List<ProfileMeta>,
    currentGroupNames: List<String>,
    loadProfile: suspend (String) -> SplitProfile?,
    onDismiss: () -> Unit,
    onConfirm: (sourceProfileId: String, nodeIds: Set<String>, targetGroups: List<String>) -> Unit
) {
    var selectedSourceId by remember { mutableStateOf(otherProfiles.firstOrNull()?.id.orEmpty()) }
    var sourceProfile by remember { mutableStateOf<SplitProfile?>(null) }
    var selectedNodeIds by remember { mutableStateOf(setOf<String>()) }
    var selectedGroups by remember { mutableStateOf(setOf<String>()) }
    var search by remember { mutableStateOf("") }

    LaunchedEffect(selectedSourceId) {
        selectedNodeIds = emptySet()
        search = ""
        sourceProfile = if (selectedSourceId.isNotBlank()) loadProfile(selectedSourceId) else null
    }

    val sourceNodes = sourceProfile?.proxies.orEmpty()
    val filteredSourceNodes = remember(sourceNodes, search) {
        val q = search.trim()
        if (q.isEmpty()) {
            sourceNodes
        } else {
            sourceNodes.filter {
                it.name.contains(q, ignoreCase = true) || it.server.contains(q, ignoreCase = true)
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = androidx.compose.ui.graphics.Color(0xF2F6FBFF),
        title = { Text("从其他配置引入节点") },
        text = {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 460.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                item(key = "import_source_picker") {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("1. 选择来源配置", style = MaterialTheme.typography.labelMedium)
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            otherProfiles.forEach { profile ->
                                FilterChip(
                                    selected = profile.id == selectedSourceId,
                                    onClick = { selectedSourceId = profile.id },
                                    label = { Text(profile.name, fontSize = 12.sp) }
                                )
                            }
                        }
                    }
                }

                item(key = "import_nodes_header") {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("2. 选择节点 (${selectedNodeIds.size}/${sourceNodes.size})", style = MaterialTheme.typography.labelMedium)
                            if (filteredSourceNodes.isNotEmpty()) {
                                val allFilteredSelected = filteredSourceNodes.all { it.id in selectedNodeIds }
                                TextButton(
                                    onClick = {
                                        selectedNodeIds = if (allFilteredSelected) {
                                            selectedNodeIds - filteredSourceNodes.map { it.id }.toSet()
                                        } else {
                                            selectedNodeIds + filteredSourceNodes.map { it.id }
                                        }
                                    },
                                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)
                                ) {
                                    Text(if (allFilteredSelected) "全不选" else "全选", fontSize = 12.sp)
                                }
                            }
                        }
                        if (sourceNodes.isNotEmpty()) {
                            OutlinedTextField(
                                value = search,
                                onValueChange = { search = it },
                                placeholder = { Text("搜索节点...", fontSize = 12.sp) },
                                leadingIcon = { Icon(Icons.Outlined.Search, null, Modifier.size(16.dp)) },
                                trailingIcon = {
                                    if (search.isNotEmpty()) {
                                        IconButton(onClick = { search = "" }) {
                                            Icon(Icons.Outlined.Close, contentDescription = "清除", modifier = Modifier.size(16.dp))
                                        }
                                    }
                                },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }

                if (sourceNodes.isEmpty()) {
                    item(key = "import_empty") {
                        Text("该配置暂无节点", fontSize = 12.sp, color = SlateMuted)
                    }
                } else if (filteredSourceNodes.isEmpty()) {
                    item(key = "import_no_match") {
                        Text("无匹配节点", fontSize = 12.sp, color = SlateMuted)
                    }
                } else {
                    items(filteredSourceNodes, key = { it.id }) { node ->
                        val isSelected = node.id in selectedNodeIds
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    selectedNodeIds = if (isSelected) selectedNodeIds - node.id else selectedNodeIds + node.id
                                },
                            color = if (isSelected) EmeraldActive.copy(alpha = 0.1f) else SoftSurface,
                            border = BorderStroke(1.dp, if (isSelected) EmeraldActive else BorderGray),
                            shape = MaterialTheme.shapes.small
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = node.name,
                                        fontSize = 12.sp,
                                        color = if (isSelected) EmeraldActive else SlateInk,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${node.server}:${node.port}",
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 12.sp,
                                        color = SlateMuted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Text(
                                    text = node.type.uppercase(),
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 12.sp,
                                    color = SlateMuted
                                )
                            }
                        }
                    }
                }

                if (currentGroupNames.isNotEmpty()) {
                    item(key = "import_target_groups") {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("3. 加入当前策略组（可选）", style = MaterialTheme.typography.labelMedium)
                            FlowRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                currentGroupNames.forEach { g ->
                                    val isSelected = g in selectedGroups
                                    FilterChip(
                                        selected = isSelected,
                                        onClick = {
                                            selectedGroups = if (isSelected) selectedGroups - g else selectedGroups + g
                                        },
                                        label = { Text(g, fontSize = 12.sp) }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                colors = ButtonDefaults.buttonColors(containerColor = SkyAccent),
                enabled = selectedSourceId.isNotBlank() && selectedNodeIds.isNotEmpty(),
                onClick = {
                    onConfirm(
                        selectedSourceId,
                        selectedNodeIds,
                        currentGroupNames.filter { it in selectedGroups }
                    )
                }
            ) {
                Text("引入 (${selectedNodeIds.size})")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BatchAssignGroupsDialog(
    selectedCount: Int,
    groupNames: List<String>,
    onDismiss: () -> Unit,
    onConfirm: (targetGroups: List<String>, addMode: Boolean) -> Unit
) {
    var selectedGroups by remember { mutableStateOf(setOf<String>()) }
    var addMode by remember { mutableStateOf(true) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = androidx.compose.ui.graphics.Color(0xF2F6FBFF),
        title = { Text("批量调整策略组 ($selectedCount 个节点)") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = addMode,
                        onClick = { addMode = true },
                        label = { Text("加入策略组", fontSize = 12.sp) }
                    )
                    FilterChip(
                        selected = !addMode,
                        onClick = { addMode = false },
                        label = { Text("移出策略组", fontSize = 12.sp) }
                    )
                }
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    groupNames.forEach { g ->
                        val sel = g in selectedGroups
                        FilterChip(
                            selected = sel,
                            onClick = {
                                selectedGroups = if (sel) selectedGroups - g else selectedGroups + g
                            },
                            label = { Text(g, fontSize = 12.sp) }
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                colors = ButtonDefaults.buttonColors(containerColor = SkyAccent),
                enabled = selectedGroups.isNotEmpty(),
                onClick = { onConfirm(groupNames.filter { it in selectedGroups }, addMode) }
            ) {
                Text("确认")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

@Composable
private fun BatchRenameDialog(
    selectedCount: Int,
    onDismiss: () -> Unit,
    onConfirm: (prefix: String, search: String, replace: String) -> Unit
) {
    var prefix by remember { mutableStateOf("") }
    var search by remember { mutableStateOf("") }
    var replace by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = androidx.compose.ui.graphics.Color(0xF2F6FBFF),
        title = { Text("批量改名 ($selectedCount 个节点)") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = prefix,
                    onValueChange = { prefix = it },
                    label = { Text("添加前缀（可选）") },
                    placeholder = { Text("[备用] ", fontSize = 12.sp) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = search,
                    onValueChange = { search = it },
                    label = { Text("查找文本（可选）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = replace,
                    onValueChange = { replace = it },
                    label = { Text("替换为") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                colors = ButtonDefaults.buttonColors(containerColor = SkyAccent),
                enabled = prefix.isNotEmpty() || search.isNotEmpty(),
                onClick = { onConfirm(prefix, search, replace) }
            ) {
                Text("确认改名")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GlobalNodePoolPane(
    activeProfileName: String,
    pool: List<GlobalPoolNode>,
    poolLatencies: Map<String, LatencyResult>,
    isTestingPool: Boolean,
    poolLatencyProgress: Pair<Int, Int>?,
    activeNodeFingerprints: Set<String>,
    activeNodeOriginKeys: Set<String>,
    currentGroupNames: List<String>,
    onTestOne: (String) -> Unit,
    onTestBatch: (List<String>) -> Unit,
    onCancelTest: () -> Unit,
    onAddToActive: (Set<String>, List<String>) -> Unit
) {
    var search by remember { mutableStateOf("") }
    var sourceFilter by remember { mutableStateOf("全部来源") }
    var protocolFilter by remember { mutableStateOf("全部协议") }
    var sortByLatency by remember { mutableStateOf(false) }
    var selectedKeys by remember { mutableStateOf(setOf<String>()) }
    var showTargetGroupsDialog by remember { mutableStateOf(false) }

    val sources = remember(pool) {
        listOf("全部来源") + pool.map { it.originProfileName }.distinct()
    }
    val protocols = remember(pool) {
        listOf("全部协议") + pool.map { it.node.type.uppercase() }.distinct().sorted()
    }

    val effectiveSource = if (sourceFilter in sources) sourceFilter else "全部来源"
    val effectiveProto = if (protocolFilter in protocols) protocolFilter else "全部协议"

    val filtered = remember(pool, search, effectiveSource, effectiveProto, sortByLatency, poolLatencies) {
        val base = pool.filter { entry ->
            val matchSrc = effectiveSource == "全部来源" || entry.originProfileName == effectiveSource
            val matchProto = effectiveProto == "全部协议" || entry.node.type.equals(effectiveProto, ignoreCase = true)
            val matchQ = search.isBlank() ||
                entry.node.name.contains(search, ignoreCase = true) ||
                entry.node.server.contains(search, ignoreCase = true) ||
                entry.originProfileName.contains(search, ignoreCase = true)
            matchSrc && matchProto && matchQ
        }
        if (sortByLatency) {
            base.sortedBy { poolLatencies[it.key]?.latencyMs ?: Long.MAX_VALUE }
        } else {
            base
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
            Surface(color = GlassCardFill) {
                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                    OutlinedTextField(
                        value = search,
                        onValueChange = { search = it },
                        placeholder = { Text("搜索节点池（名称 / 地址 / 来源）...", fontSize = 13.sp) },
                        leadingIcon = { Icon(Icons.Outlined.Search, null, Modifier.size(18.dp)) },
                        trailingIcon = {
                            if (search.isNotEmpty()) {
                                IconButton(onClick = { search = "" }) {
                                    Icon(Icons.Outlined.Close, contentDescription = "清除", modifier = Modifier.size(18.dp))
                                }
                            }
                        },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(6.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        sources.forEach { src ->
                            FilterChip(
                                selected = effectiveSource == src,
                                onClick = { sourceFilter = src },
                                label = { Text(src, fontSize = 12.sp) }
                            )
                        }
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        protocols.forEach { proto ->
                            FilterChip(
                                selected = effectiveProto == proto,
                                onClick = { protocolFilter = proto },
                                label = { Text(proto, fontSize = 12.sp) }
                            )
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (isTestingPool) {
                            val progressLabel = poolLatencyProgress?.let { "${it.first}/${it.second}" }.orEmpty()
                            OutlinedButton(
                                onClick = onCancelTest,
                                border = BorderStroke(1.dp, RoseDanger),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                            ) {
                                Icon(Icons.Outlined.Stop, null, Modifier.size(15.dp), tint = RoseDanger)
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    text = if (progressLabel.isNotEmpty()) "停止 $progressLabel" else "停止",
                                    fontSize = 12.sp,
                                    color = RoseDanger
                                )
                            }
                        } else {
                            OutlinedButton(
                                onClick = { onTestBatch(filtered.map { it.key }) },
                                enabled = filtered.isNotEmpty(),
                                border = BorderStroke(1.dp, BorderGray),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                            ) {
                                Icon(Icons.Outlined.Speed, null, Modifier.size(15.dp), tint = SkyAccent)
                                Spacer(Modifier.width(4.dp))
                                Text("一键测速", fontSize = 12.sp, color = SlateInk)
                            }
                        }
                        FilterChip(
                            selected = sortByLatency,
                            onClick = { sortByLatency = !sortByLatency },
                            leadingIcon = { Icon(Icons.Outlined.Sort, null, Modifier.size(15.dp)) },
                            label = { Text("按延迟", fontSize = 12.sp) }
                        )
                        TextButton(
                            onClick = { selectedKeys = selectedKeys + filtered.map { it.key } },
                            contentPadding = PaddingValues(horizontal = 6.dp)
                        ) {
                            Text("全选筛选", fontSize = 12.sp)
                        }
                        if (selectedKeys.isNotEmpty()) {
                            TextButton(
                                onClick = { selectedKeys = emptySet() },
                                contentPadding = PaddingValues(horizontal = 6.dp)
                            ) {
                                Text("清空(${selectedKeys.size})", fontSize = 12.sp, color = RoseDanger)
                            }
                        }
                    }
                }
            }

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    top = 10.dp,
                    bottom = if (selectedKeys.isNotEmpty()) 88.dp else 24.dp
                ),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                item(key = "pool_hint") {
                    Text(
                        text = "共 ${pool.size} 个节点",
                        style = MaterialTheme.typography.labelMedium
                    )
                }
                if (filtered.isEmpty()) {
                    item(key = "pool_empty") {
                        Surface(
                            color = GlassCardFill,
                            border = BorderStroke(1.dp, BorderGray),
                            shape = MaterialTheme.shapes.medium,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "无匹配节点",
                                modifier = Modifier.padding(20.dp),
                                fontSize = 13.sp,
                                color = SlateMuted
                            )
                        }
                    }
                } else {
                    items(filtered, key = { it.key }) { entry ->
                        val isSelected = entry.key in selectedKeys
                        val alreadyInActive = nodeFingerprint(entry.node) in activeNodeFingerprints ||
                            "${entry.originProfileId}::${entry.node.name.trim()}" in activeNodeOriginKeys
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    selectedKeys = if (isSelected) selectedKeys - entry.key else selectedKeys + entry.key
                                },
                            colors = CardDefaults.cardColors(
                                containerColor = if (isSelected) EmeraldActive.copy(alpha = 0.08f) else GlassCardFill
                            ),
                            border = BorderStroke(
                                if (isSelected) 1.5.dp else 1.dp,
                                if (isSelected) EmeraldActive else BorderGray
                            ),
                            elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Text(
                                            text = entry.node.name,
                                            style = MaterialTheme.typography.titleMedium,
                                            color = if (isSelected) EmeraldActive else SlateInk,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        BadgeTag(entry.node.type.uppercase(), SkyAccent)
                                        BadgeTag("来自:${entry.originProfileName}", AmberBadge)
                                        if (alreadyInActive) {
                                            BadgeTag("已在当前配置", EmeraldActive)
                                        }
                                    }
                                    Spacer(Modifier.height(4.dp))
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Text(
                                            text = "${entry.node.server}:${entry.node.port}",
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 12.sp,
                                            color = SlateMuted,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false)
                                        )
                                        LatencyChip(
                                            latency = poolLatencies[entry.key],
                                            onClick = { onTestOne(entry.key) }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        if (selectedKeys.isNotEmpty()) {
            Surface(
                color = GlassCardFill,
                border = BorderStroke(1.dp, EmeraldActive),
                shadowElevation = 4.dp,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(16.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "已选 ${selectedKeys.size} 个节点",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = SlateInk
                    )
                    Button(
                        onClick = {
                            if (currentGroupNames.isEmpty()) {
                                onAddToActive(selectedKeys, emptyList())
                                selectedKeys = emptySet()
                            } else {
                                showTargetGroupsDialog = true
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = EmeraldActive)
                    ) {
                        Icon(Icons.Outlined.PlaylistAdd, null, Modifier.size(17.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("加入当前配置", fontSize = 13.sp)
                    }
                }
            }
        }
    }

    if (showTargetGroupsDialog) {
        AddPoolNodesToProfileDialog(
            activeProfileName = activeProfileName,
            selectedCount = selectedKeys.size,
            groupNames = currentGroupNames,
            onDismiss = { showTargetGroupsDialog = false },
            onConfirm = { chosenGroups ->
                showTargetGroupsDialog = false
                onAddToActive(selectedKeys, chosenGroups)
                selectedKeys = emptySet()
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AddPoolNodesToProfileDialog(
    activeProfileName: String,
    selectedCount: Int,
    groupNames: List<String>,
    onDismiss: () -> Unit,
    onConfirm: (List<String>) -> Unit
) {
    var selectedGroups by remember { mutableStateOf(setOf<String>()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = androidx.compose.ui.graphics.Color(0xF2F6FBFF),
        title = { Text("加入「$activeProfileName」") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "将 $selectedCount 个节点加入当前配置（可选策略组）：",
                    fontSize = 12.sp,
                    color = SlateMuted
                )
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    groupNames.forEach { gName ->
                        val sel = gName in selectedGroups
                        FilterChip(
                            selected = sel,
                            onClick = {
                                selectedGroups = if (sel) selectedGroups - gName else selectedGroups + gName
                            },
                            label = { Text(gName, fontSize = 12.sp) }
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                colors = ButtonDefaults.buttonColors(containerColor = EmeraldActive),
                onClick = { onConfirm(groupNames.filter { it in selectedGroups }) }
            ) {
                Text("确认加入")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

@Composable
internal fun EmptyProfileNotice(text: String) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            color = GlassCardFill,
            border = BorderStroke(1.dp, BorderGray),
            shape = MaterialTheme.shapes.medium
        ) {
            Text(
                text = text,
                modifier = Modifier.padding(20.dp),
                style = MaterialTheme.typography.bodyMedium,
                color = SlateMuted
            )
        }
    }
}
