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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.DoneAll
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Sort
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.configbox.app.engine.ConfigEngine
import com.configbox.app.engine.NodeNetworkTools
import com.configbox.app.model.ExternalSubscription
import com.configbox.app.model.ProxyNode
import com.configbox.app.model.WorkspaceData
import com.configbox.app.ui.ConfigBoxUiState
import com.configbox.app.ui.ConfigBoxViewModel
import com.configbox.app.ui.components.CompactSearchBar
import com.configbox.app.ui.components.MistModalDialog
import com.configbox.app.ui.components.MistSecondaryButton
import com.configbox.app.ui.components.MistSegmentedTabs
import com.configbox.app.ui.components.RelayPickerDialog
import com.configbox.app.ui.components.RelaySelectorField
import com.configbox.app.ui.formatSubscriptionUserinfo
import com.configbox.app.ui.theme.JadeAmberBg
import com.configbox.app.ui.theme.JadeAmberBorder
import com.configbox.app.ui.theme.JadeAmberInk
import com.configbox.app.ui.theme.JadeBorder
import com.configbox.app.ui.theme.JadeEmeraldBg
import com.configbox.app.ui.theme.JadeEmeraldBorder
import com.configbox.app.ui.theme.JadeEmeraldInk
import com.configbox.app.ui.theme.JadeIceBg
import com.configbox.app.ui.theme.JadeIceBorder
import com.configbox.app.ui.theme.JadeIceInk
import com.configbox.app.ui.theme.JadeInk
import com.configbox.app.ui.theme.JadeMist
import com.configbox.app.ui.theme.JadeMuted
import com.configbox.app.ui.theme.JadePrimary
import com.configbox.app.ui.theme.JadeRoseBg
import com.configbox.app.ui.theme.JadeRoseBorder
import com.configbox.app.ui.theme.JadeRoseInk
import com.configbox.app.ui.theme.JadeSoft
import com.configbox.app.ui.theme.JadeSubtle
import com.configbox.app.ui.theme.JadeSurface
import com.configbox.app.ui.theme.JadeTint
import com.configbox.app.ui.theme.JadeTintBorder
import com.configbox.app.ui.theme.JadeTintInk
import com.configbox.app.ui.theme.PureWhite

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun NodesScreen(
    uiState: ConfigBoxUiState,
    viewModel: ConfigBoxViewModel
) {
    val clipboard = LocalClipboardManager.current
    val nodes = uiState.nodes
    val subs = uiState.externalSubscriptions

    var searchQuery by remember { mutableStateOf("") }
    var selectedFilter by remember { mutableStateOf("全部") }
    var sortByLatency by remember { mutableStateOf(false) }
    var subsExpanded by remember { mutableStateOf(subs.isNotEmpty()) }

    var batchMode by remember { mutableStateOf(false) }
    var selectedIds by remember { mutableStateOf(setOf<String>()) }

    var showAddNodesDialog by remember { mutableStateOf(false) }
    var showSubDialog by remember { mutableStateOf(false) }
    var editingSub by remember { mutableStateOf<ExternalSubscription?>(null) }
    var deletingSub by remember { mutableStateOf<ExternalSubscription?>(null) }
    var editingNode by remember { mutableStateOf<ProxyNode?>(null) }
    var showTagOrderDialog by remember { mutableStateOf(false) }
    var showBatchTagsDialog by remember { mutableStateOf(false) }
    var showBatchRelayDialog by remember { mutableStateOf(false) }
    var showBatchDeleteConfirm by remember { mutableStateOf(false) }

    LaunchedEffect(nodes) {
        val valid = nodes.mapTo(HashSet()) { it.id }
        if (selectedIds.any { it !in valid }) {
            selectedIds = selectedIds.intersect(valid)
        }
    }

    val allTags = remember(nodes) { nodes.flatMap { it.tags }.distinct().sorted() }
    val protocols = remember(nodes) { nodes.map { it.type.uppercase() }.distinct().sorted() }
    val filters = remember(allTags, protocols) {
        buildList {
            add("全部")
            add("已中转")
            add("已转IP")
            allTags.forEach { add("标签:$it") }
            addAll(protocols)
        }
    }
    val effectiveFilter = if (selectedFilter in filters) selectedFilter else "全部"

    val filteredNodes = remember(nodes, searchQuery, effectiveFilter, sortByLatency, uiState.nodeLatencies) {
        val q = searchQuery.trim()
        val base = nodes.filter { n ->
            val matchFilter = when {
                effectiveFilter == "全部" -> true
                effectiveFilter == "已中转" -> !n.dialerProxy.isNullOrBlank()
                effectiveFilter == "已转IP" -> NodeNetworkTools.isIpAddress(n.server) && !n.originalDomain.isNullOrBlank()
                effectiveFilter.startsWith("标签:") -> effectiveFilter.removePrefix("标签:") in n.tags
                else -> n.type.equals(effectiveFilter, ignoreCase = true)
            }
            val matchQuery = q.isEmpty() ||
                n.name.contains(q, ignoreCase = true) ||
                n.server.contains(q, ignoreCase = true) ||
                n.tags.any { it.contains(q, ignoreCase = true) }
            matchFilter && matchQuery
        }
        if (sortByLatency) {
            base.sortedBy { uiState.nodeLatencies[it.id]?.latencyMs ?: Long.MAX_VALUE }
        } else base
    }

    val failedIds = remember(filteredNodes, uiState.nodeLatencies, uiState.isTestingLatency) {
        if (uiState.isTestingLatency) emptyList()
        else filteredNodes.filter { n ->
            val r = uiState.nodeLatencies[n.id]
            r != null && !r.testing && r.latencyMs == null
        }.map { it.id }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Top Controls
            Surface(color = JadeSurface, border = BorderStroke(1.dp, JadeBorder)) {
                Column(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CompactSearchBar(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            placeholder = "搜索节点或标签",
                            modifier = Modifier.weight(1f)
                        )

                        if (uiState.isTestingLatency) {
                            MistSecondaryButton(
                                text = "停止",
                                icon = Icons.Outlined.Stop,
                                onClick = { viewModel.cancelLatencyTest() },
                                borderColor = JadeRoseBorder,
                                contentColor = JadeRoseInk,
                                height = 40.dp
                            )
                        } else {
                            MistSecondaryButton(
                                text = "测速",
                                icon = Icons.Outlined.Speed,
                                enabled = filteredNodes.isNotEmpty(),
                                onClick = { viewModel.testNodesLatency(filteredNodes.map { it.id }) },
                                contentColor = JadePrimary,
                                height = 40.dp
                            )
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        FilterChip(
                            selected = sortByLatency,
                            onClick = { sortByLatency = !sortByLatency },
                            leadingIcon = { Icon(Icons.Outlined.Sort, null, Modifier.size(14.dp)) },
                            label = { Text("按延迟", fontSize = 12.sp) },
                            modifier = Modifier.height(32.dp),
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = JadeTint,
                                selectedLabelColor = JadeTintInk
                            )
                        )
                        FilterChip(
                            selected = batchMode,
                            onClick = {
                                batchMode = !batchMode
                                if (!batchMode) selectedIds = emptySet()
                            },
                            leadingIcon = { Icon(Icons.Outlined.DoneAll, null, Modifier.size(14.dp)) },
                            label = { Text(if (batchMode) "退出多选" else "多选", fontSize = 12.sp) },
                            modifier = Modifier.height(32.dp),
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = JadeTint,
                                selectedLabelColor = JadeTintInk
                            )
                        )
                        if (allTags.size >= 2) {
                            FilterChip(
                                selected = false,
                                onClick = { showTagOrderDialog = true },
                                label = { Text("标签排序", fontSize = 12.sp) },
                                modifier = Modifier.height(32.dp)
                            )
                        }
                        filters.forEach { f ->
                            FilterChip(
                                selected = effectiveFilter == f,
                                onClick = { selectedFilter = f },
                                label = { Text(f, fontSize = 12.sp) },
                                modifier = Modifier.height(32.dp),
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = JadeTint,
                                    selectedLabelColor = JadeTintInk
                                )
                            )
                        }
                    }

                    uiState.latencyProgress?.let { (done, total) ->
                        if (total > 0) {
                            LinearProgressIndicator(
                                progress = { (done.toFloat() / total).coerceIn(0f, 1f) },
                                color = JadePrimary,
                                trackColor = JadeMist,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(3.dp)
                            )
                        }
                    }
                }
            }

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = 14.dp,
                    end = 14.dp,
                    top = 12.dp,
                    bottom = if (batchMode && selectedIds.isNotEmpty()) 118.dp else 84.dp
                ),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // External Subscriptions Card
                item(key = "external_subs_card") {
                    Surface(
                        color = JadeSurface,
                        border = BorderStroke(1.dp, JadeBorder),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { subsExpanded = !subsExpanded },
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(Icons.Outlined.CloudDownload, null, Modifier.size(17.dp), tint = JadePrimary)
                                    Text(
                                        text = "外部订阅 (${subs.size})",
                                        fontSize = 13.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = JadeInk
                                    )
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    if (subs.isNotEmpty()) {
                                        TextButton(
                                            onClick = { viewModel.refreshAllExternalSubscriptions() },
                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                                        ) {
                                            Text("全部更新", fontSize = 12.sp, color = JadePrimary)
                                        }
                                    }
                                    TextButton(
                                        onClick = {
                                            editingSub = null
                                            showSubDialog = true
                                        },
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                                    ) {
                                        Text("+ 添加", fontSize = 12.sp, color = JadePrimary)
                                    }
                                    Icon(
                                        imageVector = if (subsExpanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                                        contentDescription = null,
                                        tint = JadeMuted,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }

                            if (subsExpanded && subs.isNotEmpty()) {
                                subs.forEach { sub ->
                                    val quota = remember(sub.userinfo) { formatSubscriptionUserinfo(sub.userinfo) }
                                    Surface(
                                        color = JadeSoft,
                                        border = BorderStroke(1.dp, JadeBorder),
                                        shape = RoundedCornerShape(9.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable {
                                                editingSub = sub
                                                showSubDialog = true
                                            }
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                                ) {
                                                    Text(
                                                        text = sub.name,
                                                        fontSize = 13.sp,
                                                        fontWeight = FontWeight.SemiBold,
                                                        color = JadeInk,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                    Text(
                                                        text = "${sub.nodeCount} 节点",
                                                        fontSize = 11.sp,
                                                        color = JadeMuted
                                                    )
                                                }
                                                if (quota != null) {
                                                    Text(
                                                        text = quota.label,
                                                        fontSize = 11.sp,
                                                        color = if (quota.isExpired) JadeRoseInk else JadeMuted
                                                    )
                                                }
                                            }
                                            Row {
                                                IconButton(
                                                    onClick = { viewModel.refreshExternalSubscription(sub.id) },
                                                    modifier = Modifier.size(30.dp)
                                                ) {
                                                    Icon(Icons.Outlined.Refresh, null, Modifier.size(16.dp), tint = JadePrimary)
                                                }
                                                IconButton(
                                                    onClick = { deletingSub = sub },
                                                    modifier = Modifier.size(30.dp)
                                                ) {
                                                    Icon(Icons.Outlined.DeleteOutline, null, Modifier.size(16.dp), tint = JadeRoseInk)
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // Failed clean banner
                if (failedIds.isNotEmpty()) {
                    item(key = "clean_failed_bar") {
                        Surface(
                            color = JadeRoseBg,
                            border = BorderStroke(1.dp, JadeRoseBorder),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "${failedIds.size} 个节点测速超时",
                                    fontSize = 12.5.sp,
                                    color = JadeRoseInk
                                )
                                TextButton(onClick = { viewModel.deleteNodes(failedIds, "已清理 ${failedIds.size} 个超时节点") }) {
                                    Text("清理失效", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = JadeRoseInk)
                                }
                            }
                        }
                    }
                }

                // Global Node List
                if (filteredNodes.isEmpty()) {
                    item(key = "nodes_empty") {
                        Surface(
                            color = JadeSurface,
                            border = BorderStroke(1.dp, JadeBorder),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(22.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text("暂无节点", fontSize = 14.sp, color = JadeMuted)
                                Button(
                                    onClick = { showAddNodesDialog = true },
                                    colors = ButtonDefaults.buttonColors(containerColor = JadePrimary, contentColor = PureWhite),
                                    shape = RoundedCornerShape(10.dp)
                                ) {
                                    Text("添加节点", fontSize = 13.sp)
                                }
                            }
                        }
                    }
                }

                items(filteredNodes, key = { it.id }) { node ->
                    val checked = node.id in selectedIds
                    val lat = uiState.nodeLatencies[node.id]
                    val canRestoreDomain = NodeNetworkTools.isIpAddress(node.server) && !node.originalDomain.isNullOrBlank()

                    Surface(
                        color = if (checked) JadeTint.copy(alpha = 0.55f) else JadeSurface,
                        border = BorderStroke(1.dp, if (checked) JadeTintBorder else JadeBorder),
                        shape = RoundedCornerShape(11.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                if (batchMode) {
                                    selectedIds = if (checked) selectedIds - node.id else selectedIds + node.id
                                } else {
                                    editingNode = node
                                }
                            }
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                            verticalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(7.dp)
                            ) {
                                if (batchMode) {
                                    Checkbox(
                                        checked = checked,
                                        onCheckedChange = { ch ->
                                            selectedIds = if (ch) selectedIds + node.id else selectedIds - node.id
                                        }
                                    )
                                }
                                Surface(
                                    color = JadeIceBg,
                                    border = BorderStroke(1.dp, JadeIceBorder),
                                    shape = RoundedCornerShape(5.dp)
                                ) {
                                    Text(
                                        text = node.type.uppercase(),
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 10.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = JadeIceInk
                                    )
                                }
                                Text(
                                    text = node.name,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = JadeInk,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )

                                // Latency pill
                                Surface(
                                    color = when {
                                        lat == null || lat.testing -> JadeSoft
                                        lat.latencyMs != null && lat.latencyMs < 250 -> JadeEmeraldBg
                                        lat.latencyMs != null -> JadeAmberBg
                                        else -> JadeRoseBg
                                    },
                                    border = BorderStroke(1.dp, JadeBorder),
                                    shape = RoundedCornerShape(6.dp),
                                    modifier = Modifier.clickable { viewModel.testNodeLatency(node.id) }
                                ) {
                                    Text(
                                        text = when {
                                            lat == null -> "测速"
                                            lat.testing -> "..."
                                            lat.latencyMs != null -> "${lat.latencyMs}ms"
                                            else -> "超时"
                                        },
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 11.sp,
                                        color = when {
                                            lat == null || lat.testing -> JadeMuted
                                            lat.latencyMs != null && lat.latencyMs < 250 -> JadeEmeraldInk
                                            lat.latencyMs != null -> JadeAmberInk
                                            else -> JadeRoseInk
                                        }
                                    )
                                }
                            }

                            // Aligned host:port row with fixed-slot DNS restore button
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = "${node.server}:${node.port}",
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 12.sp,
                                    color = JadeMuted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Box(modifier = Modifier.size(24.dp), contentAlignment = Alignment.Center) {
                                    if (canRestoreDomain) {
                                        IconButton(
                                            onClick = { viewModel.restoreNodesDomain(listOf(node.id)) },
                                            modifier = Modifier.size(24.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Outlined.Dns,
                                                contentDescription = "恢复原域名",
                                                tint = JadePrimary,
                                                modifier = Modifier.size(15.dp)
                                            )
                                        }
                                    }
                                }
                            }

                            if (node.tags.isNotEmpty() || !node.dialerProxy.isNullOrBlank()) {
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    node.tags.forEach { tag ->
                                        Surface(
                                            color = JadeSoft,
                                            border = BorderStroke(1.dp, JadeBorder),
                                            shape = RoundedCornerShape(5.dp)
                                        ) {
                                            Text(
                                                text = tag,
                                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                                                fontSize = 10.5.sp,
                                                color = JadeMuted,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                    if (!node.dialerProxy.isNullOrBlank()) {
                                        Surface(
                                            color = JadeAmberBg,
                                            border = BorderStroke(1.dp, JadeAmberBorder),
                                            shape = RoundedCornerShape(5.dp)
                                        ) {
                                            Text(
                                                text = "中转: ${node.dialerProxy}",
                                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                                                fontSize = 10.5.sp,
                                                color = JadeAmberInk,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Batch Action Bottom Bar
        if (batchMode && selectedIds.isNotEmpty()) {
            Surface(
                color = JadeSurface,
                border = BorderStroke(1.dp, JadeBorder),
                shadowElevation = 4.dp,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("已选 ${selectedIds.size}", fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = JadeInk)
                    MistSecondaryButton(
                        text = "转IP",
                        icon = Icons.Outlined.SwapHoriz,
                        onClick = { viewModel.convertNodesDomainToIp(selectedIds) },
                        height = 34.dp
                    )
                    MistSecondaryButton(
                        text = "复原域名",
                        onClick = { viewModel.restoreNodesDomain(selectedIds) },
                        height = 34.dp
                    )
                    MistSecondaryButton(
                        text = "设标签",
                        onClick = { showBatchTagsDialog = true },
                        height = 34.dp
                    )
                    MistSecondaryButton(
                        text = "中转",
                        icon = Icons.Outlined.Link,
                        onClick = { showBatchRelayDialog = true },
                        height = 34.dp
                    )
                    MistSecondaryButton(
                        text = "删除",
                        onClick = { showBatchDeleteConfirm = true },
                        borderColor = JadeRoseBorder,
                        contentColor = JadeRoseInk,
                        height = 34.dp
                    )
                }
            }
        } else {
            FloatingActionButton(
                onClick = { showAddNodesDialog = true },
                containerColor = JadePrimary,
                contentColor = PureWhite,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(16.dp)
            ) {
                Icon(Icons.Outlined.Add, contentDescription = "添加节点")
            }
        }
    }

    if (showAddNodesDialog) {
        AddNodesDialog(
            existingTags = allTags,
            onDismiss = { showAddNodesDialog = false },
            onAdd = { raw, tags ->
                viewModel.importNodesText(raw, tags)
                showAddNodesDialog = false
            }
        )
    }

    if (showSubDialog) {
        ExternalSubDialog(
            initial = editingSub,
            onDismiss = { showSubDialog = false },
            onSave = { sub, fetchNow ->
                viewModel.saveExternalSubscription(sub, fetchNow)
                showSubDialog = false
            }
        )
    }

    deletingSub?.let { sub ->
        var removeNodes by remember { mutableStateOf(true) }
        MistModalDialog(
            onDismissRequest = { deletingSub = null },
            containerColor = JadeSurface,
            shape = RoundedCornerShape(16.dp),
            title = { Text("删除订阅", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = JadeInk) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("确定删除订阅源「${sub.name}」？", fontSize = 13.5.sp, color = JadeMuted)
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.clickable { removeNodes = !removeNodes }
                    ) {
                        Checkbox(checked = removeNodes, onCheckedChange = { removeNodes = it })
                        Text("同时删除关联节点 (${sub.nodeCount})", fontSize = 13.sp, color = JadeInk)
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.deleteExternalSubscription(sub.id, removeNodes)
                        deletingSub = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = JadeRoseInk, contentColor = PureWhite),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text("删除", fontSize = 13.sp)
                }
            },
            dismissButton = {
                TextButton(onClick = { deletingSub = null }) {
                    Text("取消", fontSize = 13.sp, color = JadeMuted)
                }
            }
        )
    }

    val workspaceSnapshot = remember(nodes, subs, uiState.templates, uiState.outputs) {
        WorkspaceData(
            nodes = nodes,
            externalSubscriptions = subs,
            templates = uiState.templates,
            outputs = uiState.outputs
        )
    }

    editingNode?.let { node ->
        val candidates = remember(workspaceSnapshot, uiState.activeOutputId, node.name) {
            ConfigEngine.collectRelayCandidates(
                workspace = workspaceSnapshot,
                activeOutputId = uiState.activeOutputId,
                excludedNodeNames = setOf(node.name)
            )
        }
        NodeEditDialog(
            node = node,
            relayGroups = candidates.groups,
            relayNodes = candidates.nodes,
            existingTags = allTags,
            onDismiss = { editingNode = null },
            onSave = { newName, newServer, newPort, newUdp, newDialer, newTags ->
                viewModel.updateNode(node.id, newName, newServer, newPort, newUdp, newDialer, newTags)
                editingNode = null
            },
            onSaveRawYaml = { rawYaml, newTags ->
                viewModel.updateNodeFromRawYaml(node.id, rawYaml, newTags)
                editingNode = null
            },
            onCopyUri = {
                val uri = viewModel.exportNodeToUri(node.id)
                if (uri != null) {
                    clipboard.setText(AnnotatedString(uri))
                    viewModel.postMessage("已复制节点链接")
                } else {
                    viewModel.postMessage("该节点不支持导出为链接", isError = true)
                }
            },
            onConvertIp = { viewModel.convertNodesDomainToIp(listOf(node.id)) },
            onRestoreDomain = { viewModel.restoreNodesDomain(listOf(node.id)) },
            onDelete = {
                viewModel.deleteNodes(listOf(node.id))
                editingNode = null
            }
        )
    }

    if (showTagOrderDialog) {
        TagOrderDialog(
            tags = allTags,
            onDismiss = { showTagOrderDialog = false },
            onApply = { ordered ->
                viewModel.reorderNodesByTagOrder(ordered)
                showTagOrderDialog = false
            }
        )
    }

    if (showBatchTagsDialog) {
        var tagsDraft by remember { mutableStateOf("") }
        var replaceExisting by remember { mutableStateOf(false) }
        val maxBodyH = (LocalConfiguration.current.screenHeightDp.dp * 0.52f).coerceIn(180.dp, 360.dp)
        MistModalDialog(
            onDismissRequest = { showBatchTagsDialog = false },
            containerColor = JadeSurface,
            shape = RoundedCornerShape(16.dp),
            title = { Text("设置标签", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = JadeInk) },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = maxBodyH)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = tagsDraft,
                        onValueChange = { tagsDraft = it },
                        label = { Text("标签 (逗号分隔)", fontSize = 12.sp) },
                        singleLine = true,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (allTags.isNotEmpty()) {
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            allTags.forEach { tag ->
                                Surface(
                                    color = JadeSoft,
                                    border = BorderStroke(1.dp, JadeBorder),
                                    shape = RoundedCornerShape(6.dp),
                                    modifier = Modifier.clickable {
                                        val cur = tagsDraft.split(',', '，').map { it.trim() }.filter { it.isNotEmpty() }
                                        tagsDraft = if (tag in cur) {
                                            cur.filterNot { it == tag }.joinToString(", ")
                                        } else {
                                            (cur + tag).joinToString(", ")
                                        }
                                    }
                                ) {
                                    Text(
                                        text = tag,
                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                                        fontSize = 11.sp,
                                        color = JadeMuted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.clickable { replaceExisting = !replaceExisting }
                    ) {
                        Checkbox(checked = replaceExisting, onCheckedChange = { replaceExisting = it })
                        Text("覆盖原有标签", fontSize = 13.sp, color = JadeInk)
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val tags = tagsDraft.split(',', '，').map { it.trim() }.filter { it.isNotEmpty() }
                        viewModel.setNodesTags(selectedIds, tags, replaceExisting)
                        showBatchTagsDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = JadePrimary, contentColor = PureWhite),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text("确定", fontSize = 13.sp)
                }
            },
            dismissButton = {
                TextButton(onClick = { showBatchTagsDialog = false }) {
                    Text("取消", fontSize = 13.sp, color = JadeMuted)
                }
            }
        )
    }

    if (showBatchRelayDialog) {
        val selectedNames = remember(nodes, selectedIds) {
            nodes.filter { it.id in selectedIds }.mapTo(HashSet()) { it.name }
        }
        val candidates = remember(workspaceSnapshot, uiState.activeOutputId, selectedNames) {
            ConfigEngine.collectRelayCandidates(
                workspace = workspaceSnapshot,
                activeOutputId = uiState.activeOutputId,
                excludedNodeNames = selectedNames
            )
        }
        RelayPickerDialog(
            title = "批量中转 (${selectedIds.size})",
            currentValue = "",
            groupNames = candidates.groups,
            nodeNames = candidates.nodes,
            onSelect = { chosen ->
                viewModel.bindDialerProxy(selectedIds, chosen)
                showBatchRelayDialog = false
            },
            onDismiss = { showBatchRelayDialog = false }
        )
    }

    if (showBatchDeleteConfirm) {
        MistModalDialog(
            onDismissRequest = { showBatchDeleteConfirm = false },
            containerColor = JadeSurface,
            shape = RoundedCornerShape(16.dp),
            title = { Text("批量删除", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = JadeInk) },
            text = { Text("确定删除已选 ${selectedIds.size} 个节点？", fontSize = 13.5.sp, color = JadeMuted) },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.deleteNodes(selectedIds)
                        selectedIds = emptySet()
                        batchMode = false
                        showBatchDeleteConfirm = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = JadeRoseInk, contentColor = PureWhite),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text("删除", fontSize = 13.sp)
                }
            },
            dismissButton = {
                TextButton(onClick = { showBatchDeleteConfirm = false }) {
                    Text("取消", fontSize = 13.sp, color = JadeMuted)
                }
            }
        )
    }
}

@Composable
private fun AddNodesDialog(
    existingTags: List<String>,
    onDismiss: () -> Unit,
    onAdd: (rawText: String, tags: List<String>) -> Unit
) {
    var rawText by remember { mutableStateOf("") }
    var tagInput by remember { mutableStateOf("") }

    val maxBodyHeight = (LocalConfiguration.current.screenHeightDp.dp * 0.56f).coerceIn(200.dp, 420.dp)

    MistModalDialog(
        onDismissRequest = onDismiss,
        containerColor = JadeSurface,
        shape = RoundedCornerShape(16.dp),
        title = { Text("添加节点", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = JadeInk) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = maxBodyHeight)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = rawText,
                    onValueChange = { rawText = it },
                    label = { Text("节点链接 / Base64 / YAML", fontSize = 12.sp) },
                    placeholder = { Text("vless://... 或 - name: ...", fontSize = 12.sp) },
                    minLines = 5,
                    maxLines = 9,
                    textStyle = androidx.compose.ui.text.TextStyle(fontFamily = FontFamily.Monospace, fontSize = 12.sp),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = tagInput,
                    onValueChange = { tagInput = it },
                    label = { Text("标签 (逗号分隔，可选)", fontSize = 12.sp) },
                    singleLine = true,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                if (existingTags.isNotEmpty()) {
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        existingTags.take(8).forEach { tag ->
                            Surface(
                                color = JadeSoft,
                                border = BorderStroke(1.dp, JadeBorder),
                                shape = RoundedCornerShape(6.dp),
                                modifier = Modifier.clickable {
                                    val cur = tagInput.split(',', '，').map { it.trim() }.filter { it.isNotEmpty() }
                                    if (tag !in cur) {
                                        tagInput = (cur + tag).joinToString(", ")
                                    }
                                }
                            ) {
                                Text(tag, modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp), fontSize = 11.sp, color = JadeMuted)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                enabled = rawText.isNotBlank(),
                onClick = {
                    val tags = tagInput.split(',', '，').map { it.trim() }.filter { it.isNotEmpty() }
                    onAdd(rawText, tags)
                },
                colors = ButtonDefaults.buttonColors(containerColor = JadePrimary, contentColor = PureWhite),
                shape = RoundedCornerShape(10.dp)
            ) {
                Text("添加", fontSize = 13.sp)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消", fontSize = 13.sp, color = JadeMuted)
            }
        }
    )
}

@Composable
private fun ExternalSubDialog(
    initial: ExternalSubscription?,
    onDismiss: () -> Unit,
    onSave: (ExternalSubscription, Boolean) -> Unit
) {
    var name by remember { mutableStateOf(initial?.name ?: "") }
    var url by remember { mutableStateOf(initial?.url ?: "") }
    var prefix by remember { mutableStateOf(initial?.namePrefix ?: "") }
    var tag by remember { mutableStateOf(initial?.tag ?: "") }
    var fetchNow by remember { mutableStateOf(true) }

    val maxBodyHeight = (LocalConfiguration.current.screenHeightDp.dp * 0.56f).coerceIn(200.dp, 420.dp)

    MistModalDialog(
        onDismissRequest = onDismiss,
        containerColor = JadeSurface,
        shape = RoundedCornerShape(16.dp),
        title = { Text(if (initial == null) "添加订阅" else "编辑订阅", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = JadeInk) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = maxBodyHeight)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("名称", fontSize = 12.sp) },
                    singleLine = true,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it },
                    label = { Text("订阅链接", fontSize = 12.sp) },
                    singleLine = true,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = tag,
                    onValueChange = { tag = it },
                    label = { Text("节点标签", fontSize = 12.sp) },
                    singleLine = true,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = prefix,
                    onValueChange = { prefix = it },
                    label = { Text("节点前缀 (可选)", fontSize = 12.sp) },
                    singleLine = true,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.clickable { fetchNow = !fetchNow }
                ) {
                    Checkbox(checked = fetchNow, onCheckedChange = { fetchNow = it })
                    Text("立即拉取节点", fontSize = 13.sp, color = JadeInk)
                }
            }
        },
        confirmButton = {
            Button(
                enabled = url.isNotBlank(),
                onClick = {
                    val sub = (initial ?: ExternalSubscription()).copy(
                        name = name.trim(),
                        url = url.trim(),
                        namePrefix = prefix,
                        tag = tag.trim()
                    )
                    onSave(sub, fetchNow)
                },
                colors = ButtonDefaults.buttonColors(containerColor = JadePrimary, contentColor = PureWhite),
                shape = RoundedCornerShape(10.dp)
            ) {
                Text("保存", fontSize = 13.sp)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消", fontSize = 13.sp, color = JadeMuted)
            }
        }
    )
}

@Composable
private fun NodeEditDialog(
    node: ProxyNode,
    relayGroups: List<String>,
    relayNodes: List<String>,
    existingTags: List<String>,
    onDismiss: () -> Unit,
    onSave: (String, String, Int, Boolean, String?, List<String>) -> Unit,
    onSaveRawYaml: (String, List<String>) -> Unit,
    onCopyUri: () -> Unit,
    onConvertIp: () -> Unit,
    onRestoreDomain: () -> Unit,
    onDelete: () -> Unit
) {
    var editTab by remember { mutableStateOf("basic") }
    var name by remember { mutableStateOf(node.name) }
    var server by remember { mutableStateOf(node.server) }
    var portText by remember { mutableStateOf(node.port.toString()) }
    var udp by remember { mutableStateOf(node.udp) }
    var dialer by remember { mutableStateOf(node.dialerProxy.orEmpty()) }
    var tagsText by remember { mutableStateOf(node.tags.joinToString(", ")) }
    var rawYamlText by remember { mutableStateOf(node.rawYaml) }

    val canRestore = NodeNetworkTools.isIpAddress(node.server) && !node.originalDomain.isNullOrBlank()
    val maxBodyHeight = (LocalConfiguration.current.screenHeightDp.dp * 0.56f).coerceIn(220.dp, 420.dp)

    MistModalDialog(
        onDismissRequest = onDismiss,
        containerColor = JadeSurface,
        shape = RoundedCornerShape(16.dp),
        title = { Text("编辑节点", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = JadeInk) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = maxBodyHeight)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                MistSegmentedTabs(
                    options = listOf("basic" to "基础", "yaml" to "YAML"),
                    selectedKey = editTab,
                    onSelect = { editTab = it },
                    fillWidth = true,
                    height = 34.dp
                )

                if (editTab == "basic") {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text("名称", fontSize = 12.sp) },
                        singleLine = true,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = server,
                            onValueChange = { server = it },
                            label = { Text("地址", fontSize = 12.sp) },
                            singleLine = true,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.weight(2f)
                        )
                        OutlinedTextField(
                            value = portText,
                            onValueChange = { portText = it.filter(Char::isDigit).take(5) },
                            label = { Text("端口", fontSize = 12.sp) },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.weight(1f)
                        )
                    }

                    RelaySelectorField(
                        label = "前置中转",
                        value = dialer,
                        groupNames = relayGroups,
                        nodeNames = relayNodes,
                        onValueChange = { dialer = it }
                    )

                    OutlinedTextField(
                        value = tagsText,
                        onValueChange = { tagsText = it },
                        label = { Text("标签 (逗号分隔)", fontSize = 12.sp) },
                        singleLine = true,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (existingTags.isNotEmpty()) {
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            existingTags.forEach { tag ->
                                val cur = tagsText.split(',', '，').map { it.trim() }.filter { it.isNotEmpty() }
                                val active = tag in cur
                                Surface(
                                    color = if (active) JadeTint else JadeSoft,
                                    border = BorderStroke(1.dp, if (active) JadeTintBorder else JadeBorder),
                                    shape = RoundedCornerShape(6.dp),
                                    modifier = Modifier.clickable {
                                        val next = if (active) cur.filterNot { it == tag } else cur + tag
                                        tagsText = next.joinToString(", ")
                                    }
                                ) {
                                    Text(
                                        text = tag,
                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                                        fontSize = 11.sp,
                                        color = if (active) JadeTintInk else JadeMuted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("启用 UDP", fontSize = 13.sp, color = JadeInk)
                        Switch(checked = udp, onCheckedChange = { udp = it })
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedButton(
                            onClick = onCopyUri,
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(1.dp, JadeBorder),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                        ) {
                            Text("复制链接", fontSize = 12.sp, color = JadeInk)
                        }
                        if (!NodeNetworkTools.isIpAddress(node.server)) {
                            OutlinedButton(
                                onClick = onConvertIp,
                                shape = RoundedCornerShape(8.dp),
                                border = BorderStroke(1.dp, JadeBorder),
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                            ) {
                                Text("转 IP", fontSize = 12.sp, color = JadePrimary)
                            }
                        } else if (canRestore) {
                            OutlinedButton(
                                onClick = onRestoreDomain,
                                shape = RoundedCornerShape(8.dp),
                                border = BorderStroke(1.dp, JadeBorder),
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                            ) {
                                Text("恢复域名", fontSize = 12.sp, color = JadePrimary)
                            }
                        }
                    }
                } else {
                    OutlinedTextField(
                        value = rawYamlText,
                        onValueChange = { rawYamlText = it },
                        label = { Text("节点 YAML", fontSize = 12.sp) },
                        minLines = 7,
                        maxLines = 14,
                        textStyle = androidx.compose.ui.text.TextStyle(fontFamily = FontFamily.Monospace, fontSize = 12.sp),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TextButton(onClick = onDelete) {
                    Text("删除", fontSize = 13.sp, color = JadeRoseInk)
                }
                val canSave = if (editTab == "basic") {
                    name.isNotBlank() && server.isNotBlank() && (portText.toIntOrNull() ?: 0) in 1..65535
                } else {
                    rawYamlText.isNotBlank()
                }
                Button(
                    enabled = canSave,
                    onClick = {
                        val tags = tagsText.split(',', '，').map { it.trim() }.filter { it.isNotEmpty() }
                        if (editTab == "basic") {
                            onSave(
                                name.trim(),
                                server.trim(),
                                portText.toIntOrNull() ?: node.port,
                                udp,
                                dialer.trim().ifBlank { null },
                                tags
                            )
                        } else {
                            onSaveRawYaml(rawYamlText, tags)
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = JadePrimary, contentColor = PureWhite),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text("保存", fontSize = 13.sp)
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消", fontSize = 13.sp, color = JadeMuted)
            }
        }
    )
}

@Composable
private fun TagOrderDialog(
    tags: List<String>,
    onDismiss: () -> Unit,
    onApply: (List<String>) -> Unit
) {
    var order by remember(tags) { mutableStateOf(tags) }
    val maxBodyHeight = (LocalConfiguration.current.screenHeightDp.dp * 0.52f).coerceIn(180.dp, 380.dp)
    MistModalDialog(
        onDismissRequest = onDismiss,
        containerColor = JadeSurface,
        shape = RoundedCornerShape(16.dp),
        title = { Text("按标签重排节点", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = JadeInk) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = maxBodyHeight)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                order.forEachIndexed { idx, tag ->
                    Surface(
                        color = JadeSoft,
                        border = BorderStroke(1.dp, JadeBorder),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = tag,
                                fontSize = 13.sp,
                                color = JadeInk,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Row {
                                IconButton(
                                    enabled = idx > 0,
                                    onClick = {
                                        val next = order.toMutableList()
                                        val moved = next.removeAt(idx)
                                        next.add(idx - 1, moved)
                                        order = next
                                    },
                                    modifier = Modifier.size(28.dp)
                                ) {
                                    Icon(Icons.Outlined.ArrowUpward, null, Modifier.size(14.dp), tint = JadeMuted)
                                }
                                IconButton(
                                    enabled = idx < order.lastIndex,
                                    onClick = {
                                        val next = order.toMutableList()
                                        val moved = next.removeAt(idx)
                                        next.add(idx + 1, moved)
                                        order = next
                                    },
                                    modifier = Modifier.size(28.dp)
                                ) {
                                    Icon(Icons.Outlined.ArrowDownward, null, Modifier.size(14.dp), tint = JadeMuted)
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onApply(order) },
                colors = ButtonDefaults.buttonColors(containerColor = JadePrimary, contentColor = PureWhite),
                shape = RoundedCornerShape(10.dp)
            ) {
                Text("应用", fontSize = 13.sp)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消", fontSize = 13.sp, color = JadeMuted)
            }
        }
    )
}
