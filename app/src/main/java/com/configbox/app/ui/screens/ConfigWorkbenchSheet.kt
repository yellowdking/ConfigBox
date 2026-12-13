package com.configbox.app.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.QrCode
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.configbox.app.engine.ConfigEngine
import com.configbox.app.model.ConfigTemplate
import com.configbox.app.model.GroupOrchestrationMode
import com.configbox.app.model.NodeSelectionMode
import com.configbox.app.model.OutputSubscription
import com.configbox.app.model.ProxyGroupEntry
import com.configbox.app.model.ProxyNode
import com.configbox.app.model.RuleEntry
import com.configbox.app.model.newShortId
import com.configbox.app.sync.CrispQrCodeBox
import com.configbox.app.ui.ConfigBoxUiState
import com.configbox.app.ui.ConfigBoxViewModel
import com.configbox.app.ui.theme.JadeAmberInk
import com.configbox.app.ui.theme.JadeBorder
import com.configbox.app.ui.theme.JadeCanvas
import com.configbox.app.ui.theme.JadeChrome
import com.configbox.app.ui.theme.JadeEmeraldBg
import com.configbox.app.ui.theme.JadeEmeraldInk
import com.configbox.app.ui.theme.JadeIceBg
import com.configbox.app.ui.theme.JadeIceInk
import com.configbox.app.ui.theme.JadeInk
import com.configbox.app.ui.theme.JadeMist
import com.configbox.app.ui.theme.JadeMuted
import com.configbox.app.ui.theme.JadePrimary
import com.configbox.app.ui.theme.JadeRoseInk
import com.configbox.app.ui.theme.JadeSoft
import com.configbox.app.ui.theme.JadeSubtle
import com.configbox.app.ui.theme.JadeSurface
import com.configbox.app.ui.theme.JadeTint
import com.configbox.app.ui.theme.JadeTintBorder
import com.configbox.app.ui.theme.JadeTintInk
import com.configbox.app.ui.theme.PureWhite
import kotlinx.coroutines.launch

private val BUILTIN_POLICIES = setOf("DIRECT", "REJECT", "REJECT-DROP", "PASS", "COMPATIBLE")
private val BUILTIN_LIST = listOf("DIRECT", "REJECT")
private val STEP_TITLES = listOf("1. 选策略组", "2. 选节点", "3. 配节点", "4. 最终配置")

private fun resolveDraftNodes(draft: OutputSubscription, allNodes: List<ProxyNode>): List<ProxyNode> =
    when (draft.nodeSelectionMode) {
        NodeSelectionMode.ALL -> allNodes
        NodeSelectionMode.TAGS -> {
            val tagSet = draft.selectedTags.map { it.trim() }.filter { it.isNotEmpty() }.toSet()
            if (tagSet.isEmpty()) emptyList()
            else allNodes.filter { n -> n.tags.any { it.trim() in tagSet } }
        }
        NodeSelectionMode.MANUAL -> {
            val idSet = draft.selectedNodeIds.map { it.trim() }.filter { it.isNotEmpty() }.toSet()
            allNodes.filter { it.id in idSet || it.name in idSet }
        }
    }

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ConfigWorkbenchSheet(
    initialOutput: OutputSubscription?,
    uiState: ConfigBoxUiState,
    viewModel: ConfigBoxViewModel,
    onDismiss: () -> Unit
) {
    val isNew = initialOutput == null
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current

    val defaultDraft = remember(initialOutput, uiState.templates) {
        if (initialOutput != null) {
            val tpl = uiState.templates.firstOrNull { it.id == initialOutput.templateId } ?: uiState.templates.firstOrNull()
            val groups = if (initialOutput.groupMode == GroupOrchestrationMode.BOARD && initialOutput.customGroups.isNotEmpty()) {
                initialOutput.customGroups
            } else {
                val eligible = resolveDraftNodes(initialOutput, uiState.nodes)
                if (tpl != null) ConfigEngine.expandTemplateGroups(tpl.proxyGroups, eligible) else emptyList()
            }
            initialOutput.copy(
                groupMode = GroupOrchestrationMode.BOARD,
                customGroups = groups
            )
        } else {
            val firstTpl = uiState.templates.firstOrNull()
            OutputSubscription(
                id = newShortId(),
                name = "新配置 ${uiState.outputs.size + 1}",
                templateId = firstTpl?.id.orEmpty(),
                nodeSelectionMode = NodeSelectionMode.MANUAL,
                groupMode = GroupOrchestrationMode.BOARD,
                customGroups = emptyList()
            )
        }
    }

    var draft by remember { mutableStateOf(defaultDraft) }
    var step by remember { mutableIntStateOf(0) }
    var compiledYaml by remember { mutableStateOf("") }
    var showFullYaml by remember { mutableStateOf(false) }
    var showQrDialog by remember { mutableStateOf(false) }

    // Step 1 state
    var groupSourceFilter by remember { mutableStateOf("ALL") }
    var groupSearch by remember { mutableStateOf("") }
    var editingGroup by remember { mutableStateOf<ProxyGroupEntry?>(null) }
    var addingNewGroup by remember { mutableStateOf(false) }

    // Step 2 state
    var nodeSearch by remember { mutableStateOf("") }

    // Step 3 state
    var focusedGroupName by remember { mutableStateOf(defaultDraft.customGroups.firstOrNull()?.name.orEmpty()) }

    val selectedNodes = remember(draft.nodeSelectionMode, draft.selectedTags, draft.selectedNodeIds, uiState.nodes) {
        resolveDraftNodes(draft, uiState.nodes)
    }

    val selectedNodeNameSet = remember(selectedNodes) {
        selectedNodes.mapTo(HashSet()) { it.name }
    }

    val allTags = remember(uiState.nodes) {
        uiState.nodes.flatMap { it.tags }.distinct().sorted()
    }

    val selectedGroups = draft.customGroups
    val selectedGroupNames = remember(selectedGroups) {
        selectedGroups.mapTo(HashSet()) { it.name }
    }

    LaunchedEffect(selectedGroups.map { it.name }) {
        if (selectedGroups.none { it.name == focusedGroupName }) {
            focusedGroupName = selectedGroups.firstOrNull()?.name.orEmpty()
        }
    }

    LaunchedEffect(selectedNodeNameSet, uiState.nodes) {
        val allNodeNames = uiState.nodes.mapTo(HashSet()) { it.name }
        val groupNames = draft.customGroups.mapTo(HashSet()) { it.name }
        var changed = false
        val pruned = draft.customGroups.map { g ->
            val kept = g.proxies.filter { m ->
                if (m in BUILTIN_POLICIES || m in groupNames) true
                else if (m in allNodeNames) m in selectedNodeNameSet
                else true
            }
            if (kept.size != g.proxies.size) {
                changed = true
                g.copy(proxies = kept)
            } else {
                g
            }
        }
        if (changed) {
            draft = draft.copy(customGroups = pruned)
        }
    }

    LaunchedEffect(step, draft) {
        if (step == 3) {
            compiledYaml = viewModel.compileOutputPreview(draft)
        }
    }

    val exportFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/yaml")
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                val yaml = compiledYaml.ifBlank { viewModel.compileOutputPreview(draft) }
                viewModel.exportYamlToUri(uri, yamlOverride = yaml)
            }
        }
    }

    fun persistDraft(closeAfter: Boolean = false) {
        val clean = draft.copy(
            name = draft.name.trim().ifEmpty { "未命名配置" },
            groupMode = GroupOrchestrationMode.BOARD
        )
        if (isNew && uiState.outputs.none { it.id == clean.id }) {
            viewModel.createOutput(clean, activate = true)
        } else {
            viewModel.updateOutput(clean)
        }
        if (closeAfter) onDismiss()
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnBackPress = true)
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = JadeCanvas
        ) {
            Scaffold(
                containerColor = Color.Transparent,
                topBar = {
                    Column(modifier = Modifier.background(JadeChrome)) {
                        TopAppBar(
                            colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
                            navigationIcon = {
                                IconButton(onClick = onDismiss) {
                                    Icon(Icons.Outlined.Close, contentDescription = "关闭", tint = JadeInk)
                                }
                            },
                            title = {
                                Text(
                                    text = draft.name.ifBlank { "配置编排" },
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = JadeInk,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            actions = {
                                TextButton(onClick = { persistDraft(closeAfter = true) }) {
                                    Icon(Icons.Outlined.Save, null, Modifier.size(16.dp), tint = JadePrimary)
                                    Spacer(Modifier.width(4.dp))
                                    Text("保存", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = JadePrimary)
                                }
                            }
                        )
                        // 4-step indicator bar
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            STEP_TITLES.forEachIndexed { idx, title ->
                                val active = step == idx
                                val completed = idx < step
                                Surface(
                                    shape = RoundedCornerShape(9.dp),
                                    color = when {
                                        active -> JadeTint
                                        completed -> JadeSurface
                                        else -> JadeSoft
                                    },
                                    border = BorderStroke(
                                        1.dp,
                                        if (active) JadeTintBorder else JadeBorder
                                    ),
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(9.dp))
                                        .clickable { step = idx }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        if (completed) {
                                            Icon(Icons.Outlined.Check, null, Modifier.size(13.dp), tint = JadePrimary)
                                        }
                                        Text(
                                            text = title,
                                            fontSize = 12.sp,
                                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                                            color = if (active) JadeTintInk else JadeMuted
                                        )
                                    }
                                }
                            }
                        }
                        HorizontalDivider(thickness = 1.dp, color = JadeBorder)
                    }
                },
                bottomBar = {
                    Column(modifier = Modifier.background(JadeChrome)) {
                        HorizontalDivider(thickness = 1.dp, color = JadeBorder)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedButton(
                                enabled = step > 0,
                                onClick = { step = (step - 1).coerceAtLeast(0) },
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, JadeBorder)
                            ) {
                                Icon(Icons.AutoMirrored.Outlined.ArrowBack, null, Modifier.size(16.dp), tint = JadeInk)
                                Spacer(Modifier.width(4.dp))
                                Text("上一步", fontSize = 13.sp, color = JadeInk)
                            }

                            Text(
                                text = "${selectedGroups.size} 策略组 · ${selectedNodes.size} 节点",
                                fontSize = 12.sp,
                                color = JadeMuted
                            )

                            if (step < 3) {
                                Button(
                                    onClick = { step = (step + 1).coerceAtMost(3) },
                                    colors = ButtonDefaults.buttonColors(containerColor = JadePrimary, contentColor = PureWhite),
                                    shape = RoundedCornerShape(10.dp)
                                ) {
                                    Text("下一步", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                    Spacer(Modifier.width(4.dp))
                                    Icon(Icons.AutoMirrored.Outlined.ArrowForward, null, Modifier.size(16.dp))
                                }
                            } else {
                                Button(
                                    onClick = { persistDraft(closeAfter = true) },
                                    colors = ButtonDefaults.buttonColors(containerColor = JadePrimary, contentColor = PureWhite),
                                    shape = RoundedCornerShape(10.dp)
                                ) {
                                    Icon(Icons.Outlined.Save, null, Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("保存配置", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                    }
                }
            ) { innerPadding ->
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) {
                    when (step) {
                        // ========================================================
                        // STEP 1: 选策略组
                        // ========================================================
                        0 -> {
                            LazyColumn(
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(14.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                item(key = "step1_selected_header") {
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
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(
                                                    text = "已选策略组 (${selectedGroups.size})",
                                                    fontSize = 14.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = JadeInk
                                                )
                                                OutlinedButton(
                                                    onClick = {
                                                        addingNewGroup = true
                                                        editingGroup = null
                                                    },
                                                    shape = RoundedCornerShape(8.dp),
                                                    border = BorderStroke(1.dp, JadeBorder),
                                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                                                ) {
                                                    Icon(Icons.Outlined.Add, null, Modifier.size(14.dp), tint = JadePrimary)
                                                    Spacer(Modifier.width(3.dp))
                                                    Text("新建", fontSize = 12.sp, color = JadePrimary)
                                                }
                                            }

                                            if (selectedGroups.isEmpty()) {
                                                Text(
                                                    text = "从下方策略组池点选需要使用的策略组",
                                                    fontSize = 12.5.sp,
                                                    color = JadeMuted
                                                )
                                            } else {
                                                selectedGroups.forEachIndexed { idx, g ->
                                                    Surface(
                                                        color = JadeSoft,
                                                        border = BorderStroke(1.dp, JadeBorder),
                                                        shape = RoundedCornerShape(9.dp),
                                                        modifier = Modifier.fillMaxWidth()
                                                    ) {
                                                        Row(
                                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                                            verticalAlignment = Alignment.CenterVertically,
                                                            horizontalArrangement = Arrangement.SpaceBetween
                                                        ) {
                                                            Row(
                                                                verticalAlignment = Alignment.CenterVertically,
                                                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                                modifier = Modifier.weight(1f)
                                                            ) {
                                                                Text(
                                                                    text = g.name,
                                                                    fontSize = 13.sp,
                                                                    fontWeight = FontWeight.Medium,
                                                                    color = JadeInk,
                                                                    maxLines = 1,
                                                                    overflow = TextOverflow.Ellipsis,
                                                                    modifier = Modifier.weight(1f, fill = false)
                                                                )
                                                                Surface(
                                                                    color = JadeIceBg,
                                                                    shape = RoundedCornerShape(5.dp)
                                                                ) {
                                                                    Text(
                                                                        text = g.type,
                                                                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                                                                        fontFamily = FontFamily.Monospace,
                                                                        fontSize = 10.5.sp,
                                                                        color = JadeIceInk
                                                                    )
                                                                }
                                                            }
                                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                                IconButton(
                                                                    enabled = idx > 0,
                                                                    onClick = {
                                                                        val list = selectedGroups.toMutableList()
                                                                        val moved = list.removeAt(idx)
                                                                        list.add(idx - 1, moved)
                                                                        draft = draft.copy(customGroups = list)
                                                                    },
                                                                    modifier = Modifier.size(28.dp)
                                                                ) {
                                                                    Icon(Icons.Outlined.ArrowUpward, null, Modifier.size(14.dp), tint = JadeMuted)
                                                                }
                                                                IconButton(
                                                                    enabled = idx < selectedGroups.lastIndex,
                                                                    onClick = {
                                                                        val list = selectedGroups.toMutableList()
                                                                        val moved = list.removeAt(idx)
                                                                        list.add(idx + 1, moved)
                                                                        draft = draft.copy(customGroups = list)
                                                                    },
                                                                    modifier = Modifier.size(28.dp)
                                                                ) {
                                                                    Icon(Icons.Outlined.ArrowDownward, null, Modifier.size(14.dp), tint = JadeMuted)
                                                                }
                                                                IconButton(
                                                                    onClick = {
                                                                        addingNewGroup = false
                                                                        editingGroup = g
                                                                    },
                                                                    modifier = Modifier.size(28.dp)
                                                                ) {
                                                                    Icon(Icons.Outlined.Edit, null, Modifier.size(14.dp), tint = JadeMuted)
                                                                }
                                                                IconButton(
                                                                    onClick = {
                                                                        draft = draft.copy(
                                                                            customGroups = selectedGroups.filterNot { it.name == g.name }
                                                                        )
                                                                    },
                                                                    modifier = Modifier.size(28.dp)
                                                                ) {
                                                                    Icon(Icons.Outlined.Close, null, Modifier.size(14.dp), tint = JadeRoseInk)
                                                                }
                                                            }
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }

                                item(key = "step1_pool_filter") {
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
                                            Text("策略组池", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = JadeInk)
                                            OutlinedTextField(
                                                value = groupSearch,
                                                onValueChange = { groupSearch = it },
                                                placeholder = { Text("搜索策略组池...", fontSize = 12.5.sp) },
                                                leadingIcon = { Icon(Icons.Outlined.Search, null, Modifier.size(17.dp)) },
                                                singleLine = true,
                                                shape = RoundedCornerShape(10.dp),
                                                modifier = Modifier.fillMaxWidth()
                                            )
                                            Row(
                                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                FilterChip(
                                                    selected = groupSourceFilter == "ALL",
                                                    onClick = { groupSourceFilter = "ALL" },
                                                    label = { Text("全部", fontSize = 12.sp) },
                                                    colors = FilterChipDefaults.filterChipColors(
                                                        selectedContainerColor = JadeTint,
                                                        selectedLabelColor = JadeTintInk
                                                    )
                                                )
                                                uiState.templates.forEach { tpl ->
                                                    FilterChip(
                                                        selected = groupSourceFilter == tpl.id,
                                                        onClick = { groupSourceFilter = tpl.id },
                                                        label = { Text(tpl.name, fontSize = 12.sp) },
                                                        colors = FilterChipDefaults.filterChipColors(
                                                            selectedContainerColor = JadeTint,
                                                            selectedLabelColor = JadeTintInk
                                                        )
                                                    )
                                                }
                                            }

                                            val q = groupSearch.trim()
                                            val candidates = uiState.templates.flatMap { tpl ->
                                                if (groupSourceFilter != "ALL" && tpl.id != groupSourceFilter) emptyList()
                                                else tpl.proxyGroups
                                                    .filter { q.isEmpty() || it.name.contains(q, ignoreCase = true) || tpl.name.contains(q, ignoreCase = true) }
                                                    .map { tpl to it }
                                            }

                                            FlowRow(
                                                horizontalArrangement = Arrangement.spacedBy(7.dp),
                                                verticalArrangement = Arrangement.spacedBy(7.dp)
                                            ) {
                                                candidates.forEach { (tpl, pg) ->
                                                    val isSelected = pg.name in selectedGroupNames
                                                    FilterChip(
                                                        selected = isSelected,
                                                        onClick = {
                                                            if (isSelected) {
                                                                draft = draft.copy(
                                                                    customGroups = selectedGroups.filterNot { it.name == pg.name }
                                                                )
                                                            } else {
                                                                val groupRefs = pg.proxies.filter { it in BUILTIN_POLICIES || tpl.proxyGroups.any { gg -> gg.name == it } }
                                                                val added = ConfigEngine.buildProxyGroup(
                                                                    name = pg.name,
                                                                    type = pg.type,
                                                                    proxies = groupRefs.ifEmpty { listOf("DIRECT") },
                                                                    url = pg.url,
                                                                    interval = pg.interval,
                                                                    existingRawYaml = pg.rawYaml,
                                                                    enabled = true,
                                                                    dialerProxyGroup = pg.dialerProxyGroup
                                                                )
                                                                val tplRuleList = tpl.rules.filter { it.enabled && it.target == pg.name }
                                                                val existingKeys = draft.extraRules.mapTo(HashSet()) { it.toClashRuleString() }
                                                                val newRules = tplRuleList.filter { it.toClashRuleString() !in existingKeys }
                                                                val nextTplId = if (draft.templateId.isBlank()) tpl.id else draft.templateId
                                                                draft = draft.copy(
                                                                    templateId = nextTplId,
                                                                    customGroups = selectedGroups + added,
                                                                    extraRules = draft.extraRules + newRules
                                                                )
                                                            }
                                                        },
                                                        leadingIcon = if (isSelected) {
                                                            { Icon(Icons.Outlined.Check, null, Modifier.size(14.dp)) }
                                                        } else null,
                                                        label = { Text("${pg.name} · ${tpl.name}", fontSize = 12.sp) },
                                                        colors = FilterChipDefaults.filterChipColors(
                                                            selectedContainerColor = JadeTint,
                                                            selectedLabelColor = JadeTintInk
                                                        )
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // ========================================================
                        // STEP 2: 选节点
                        // ========================================================
                        1 -> {
                            val filteredAllNodes = remember(uiState.nodes, nodeSearch) {
                                val q = nodeSearch.trim()
                                if (q.isEmpty()) uiState.nodes
                                else uiState.nodes.filter {
                                    it.name.contains(q, ignoreCase = true) ||
                                        it.server.contains(q, ignoreCase = true) ||
                                        it.tags.any { t -> t.contains(q, ignoreCase = true) }
                                }
                            }

                            LazyColumn(
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                item(key = "step2_mode") {
                                    Surface(
                                        color = JadeSurface,
                                        border = BorderStroke(1.dp, JadeBorder),
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(12.dp),
                                            verticalArrangement = Arrangement.spacedBy(10.dp)
                                        ) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text("节点范围", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = JadeInk)
                                                Surface(
                                                    color = JadeTint,
                                                    border = BorderStroke(1.dp, JadeTintBorder),
                                                    shape = RoundedCornerShape(6.dp)
                                                ) {
                                                    Text(
                                                        text = "已选 ${selectedNodes.size} / ${uiState.nodes.size}",
                                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                                        fontSize = 12.sp,
                                                        fontWeight = FontWeight.SemiBold,
                                                        color = JadeTintInk
                                                    )
                                                }
                                            }

                                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                listOf(
                                                    NodeSelectionMode.ALL to "全部节点",
                                                    NodeSelectionMode.TAGS to "按标签",
                                                    NodeSelectionMode.MANUAL to "手动勾选"
                                                ).forEach { (m, label) ->
                                                    FilterChip(
                                                        selected = draft.nodeSelectionMode == m,
                                                        onClick = { draft = draft.copy(nodeSelectionMode = m) },
                                                        label = { Text(label, fontSize = 12.sp) },
                                                        colors = FilterChipDefaults.filterChipColors(
                                                            selectedContainerColor = JadeTint,
                                                            selectedLabelColor = JadeTintInk
                                                        )
                                                    )
                                                }
                                            }

                                            if (draft.nodeSelectionMode == NodeSelectionMode.TAGS) {
                                                if (allTags.isEmpty()) {
                                                    Text("暂无节点标签", fontSize = 12.5.sp, color = JadeMuted)
                                                } else {
                                                    FlowRow(
                                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                                    ) {
                                                        allTags.forEach { tag ->
                                                            val picked = tag in draft.selectedTags
                                                            FilterChip(
                                                                selected = picked,
                                                                onClick = {
                                                                    val nextTags = if (picked) {
                                                                        draft.selectedTags.filterNot { it == tag }
                                                                    } else {
                                                                        draft.selectedTags + tag
                                                                    }
                                                                    draft = draft.copy(selectedTags = nextTags)
                                                                },
                                                                label = { Text(tag, fontSize = 12.sp) },
                                                                colors = FilterChipDefaults.filterChipColors(
                                                                    selectedContainerColor = JadeTint,
                                                                    selectedLabelColor = JadeTintInk
                                                                )
                                                            )
                                                        }
                                                    }
                                                }
                                            }

                                            if (draft.nodeSelectionMode == NodeSelectionMode.MANUAL) {
                                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                    OutlinedTextField(
                                                        value = nodeSearch,
                                                        onValueChange = { nodeSearch = it },
                                                        placeholder = { Text("搜索节点...", fontSize = 12.5.sp) },
                                                        leadingIcon = { Icon(Icons.Outlined.Search, null, Modifier.size(16.dp)) },
                                                        singleLine = true,
                                                        shape = RoundedCornerShape(10.dp),
                                                        modifier = Modifier.weight(1f)
                                                    )
                                                    OutlinedButton(
                                                        onClick = {
                                                            val allIds = filteredAllNodes.map { it.id }
                                                            val curSet = draft.selectedNodeIds.toSet()
                                                            val allPicked = filteredAllNodes.isNotEmpty() && filteredAllNodes.all { it.id in curSet }
                                                            val nextIds = if (allPicked) {
                                                                draft.selectedNodeIds.filterNot { it in allIds.toSet() }
                                                            } else {
                                                                (draft.selectedNodeIds + allIds).distinct()
                                                            }
                                                            draft = draft.copy(selectedNodeIds = nextIds)
                                                        },
                                                        shape = RoundedCornerShape(10.dp),
                                                        border = BorderStroke(1.dp, JadeBorder)
                                                    ) {
                                                        Text("全选", fontSize = 12.sp, color = JadeInk)
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }

                                val previewNodes = if (draft.nodeSelectionMode == NodeSelectionMode.MANUAL) filteredAllNodes else selectedNodes
                                items(previewNodes, key = { it.id }) { node ->
                                    val isManual = draft.nodeSelectionMode == NodeSelectionMode.MANUAL
                                    val checked = node.id in draft.selectedNodeIds || node.name in draft.selectedNodeIds
                                    Surface(
                                        color = JadeSurface,
                                        border = BorderStroke(1.dp, JadeBorder),
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .let { mod ->
                                                if (isManual) {
                                                    mod.clickable {
                                                        val next = if (checked) {
                                                            draft.selectedNodeIds.filterNot { it == node.id || it == node.name }
                                                        } else {
                                                            (draft.selectedNodeIds + node.id).distinct()
                                                        }
                                                        draft = draft.copy(selectedNodeIds = next)
                                                    }
                                                } else mod
                                            }
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            if (isManual) {
                                                Checkbox(
                                                    checked = checked,
                                                    onCheckedChange = { ch ->
                                                        val next = if (!ch) {
                                                            draft.selectedNodeIds.filterNot { it == node.id || it == node.name }
                                                        } else {
                                                            (draft.selectedNodeIds + node.id).distinct()
                                                        }
                                                        draft = draft.copy(selectedNodeIds = next)
                                                    }
                                                )
                                            }
                                            Surface(
                                                color = JadeIceBg,
                                                shape = RoundedCornerShape(5.dp)
                                            ) {
                                                Text(
                                                    text = node.type.uppercase(),
                                                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp),
                                                    fontFamily = FontFamily.Monospace,
                                                    fontSize = 10.5.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = JadeIceInk
                                                )
                                            }
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = node.name,
                                                    fontSize = 13.5.sp,
                                                    fontWeight = FontWeight.Medium,
                                                    color = JadeInk,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Text(
                                                    text = "${node.server}:${node.port}",
                                                    fontFamily = FontFamily.Monospace,
                                                    fontSize = 11.5.sp,
                                                    color = JadeMuted,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // ========================================================
                        // STEP 3: 配节点 (ONLY selected groups x ONLY selected nodes)
                        // ========================================================
                        2 -> {
                            val focusedGroup = selectedGroups.firstOrNull { it.name == focusedGroupName }
                                ?: selectedGroups.firstOrNull()

                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .verticalScroll(rememberScrollState())
                                    .padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                // Quick orchestration bar
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    OutlinedButton(
                                        enabled = selectedGroups.isNotEmpty() && selectedNodes.isNotEmpty(),
                                        onClick = {
                                            val first = selectedGroups.first()
                                            val nodeNames = selectedNodes.map { it.name }
                                            val merged = (first.proxies + nodeNames).distinct()
                                            val updatedFirst = ConfigEngine.buildProxyGroup(
                                                id = first.id,
                                                name = first.name,
                                                type = first.type,
                                                proxies = merged,
                                                url = first.url,
                                                interval = first.interval,
                                                existingRawYaml = first.rawYaml,
                                                enabled = first.enabled,
                                                dialerProxyGroup = first.dialerProxyGroup
                                            )
                                            draft = draft.copy(
                                                customGroups = listOf(updatedFirst) + selectedGroups.drop(1)
                                            )
                                            focusedGroupName = first.name
                                        },
                                        shape = RoundedCornerShape(8.dp),
                                        border = BorderStroke(1.dp, JadeBorder),
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                                    ) {
                                        Text("一键填充到首组", fontSize = 12.sp, color = JadeInk)
                                    }

                                    OutlinedButton(
                                        enabled = selectedNodes.isNotEmpty(),
                                        onClick = {
                                            val regionGroups = ConfigEngine.autoGroupNodesByRegion(selectedNodes)
                                            if (regionGroups.isEmpty()) {
                                                viewModel.postMessage("未识别到地区节点")
                                            } else {
                                                val merged = selectedGroups.toMutableList()
                                                for (rg in regionGroups) {
                                                    val idx = merged.indexOfFirst { it.name == rg.name }
                                                    if (idx >= 0) {
                                                        merged[idx] = merged[idx].copy(proxies = rg.proxies)
                                                    } else {
                                                        merged.add(rg)
                                                    }
                                                }
                                                if (merged.isNotEmpty()) {
                                                    val rNames = regionGroups.map { it.name }
                                                    val first = merged[0]
                                                    val nextProxies = (rNames.filter { it != first.name && it !in first.proxies } + first.proxies).distinct()
                                                    merged[0] = first.copy(proxies = nextProxies)
                                                }
                                                draft = draft.copy(customGroups = merged)
                                            }
                                        },
                                        shape = RoundedCornerShape(8.dp),
                                        border = BorderStroke(1.dp, JadeBorder),
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                                    ) {
                                        Icon(Icons.Outlined.Public, null, Modifier.size(14.dp), tint = JadePrimary)
                                        Spacer(Modifier.width(4.dp))
                                        Text("按地区补充分组", fontSize = 12.sp, color = JadePrimary)
                                    }

                                    OutlinedButton(
                                        enabled = focusedGroup != null,
                                        onClick = {
                                            val target = focusedGroup ?: return@OutlinedButton
                                            val next = selectedGroups.map {
                                                if (it.name == target.name) it.copy(proxies = listOf("DIRECT")) else it
                                            }
                                            draft = draft.copy(customGroups = next)
                                        },
                                        shape = RoundedCornerShape(8.dp),
                                        border = BorderStroke(1.dp, JadeBorder),
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                                    ) {
                                        Text("清空当前组", fontSize = 12.sp, color = JadeRoseInk)
                                    }
                                }

                                if (selectedGroups.isEmpty()) {
                                    Surface(
                                        color = JadeSurface,
                                        border = BorderStroke(1.dp, JadeBorder),
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(20.dp),
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            verticalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Text("尚未选择策略组", fontSize = 13.5.sp, color = JadeMuted)
                                            TextButton(onClick = { step = 0 }) {
                                                Text("返回选策略组", fontSize = 13.sp, color = JadePrimary)
                                            }
                                        }
                                    }
                                } else {
                                    // Selected group selector strip
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        selectedGroups.forEach { g ->
                                            val active = g.name == focusedGroup?.name
                                            val memberCount = g.proxies.count { it in selectedNodeNameSet }
                                            FilterChip(
                                                selected = active,
                                                onClick = { focusedGroupName = g.name },
                                                label = {
                                                    Row(
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                                    ) {
                                                        if (!g.dialerProxyGroup.isNullOrBlank()) {
                                                            Box(
                                                                modifier = Modifier
                                                                    .size(6.dp)
                                                                    .clip(CircleShape)
                                                                    .background(JadeAmberInk)
                                                            )
                                                        }
                                                        Text("${g.name} ($memberCount)", fontSize = 12.sp)
                                                    }
                                                },
                                                colors = FilterChipDefaults.filterChipColors(
                                                    selectedContainerColor = JadeTint,
                                                    selectedLabelColor = JadeTintInk
                                                )
                                            )
                                        }
                                    }

                                    // Focused group members card
                                    focusedGroup?.let { target ->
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
                                                    modifier = Modifier.fillMaxWidth(),
                                                    horizontalArrangement = Arrangement.SpaceBetween,
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    Column(modifier = Modifier.weight(1f)) {
                                                        Text(
                                                            text = target.name,
                                                            fontSize = 14.5.sp,
                                                            fontWeight = FontWeight.SemiBold,
                                                            color = JadeInk
                                                        )
                                                        val dpText = target.dialerProxyGroup?.let { "前置中转: $it · " }.orEmpty()
                                                        Text(
                                                            text = "$dpText${groupTypeLabel(target.type)} · ${target.proxies.size} 成员",
                                                            fontSize = 11.5.sp,
                                                            color = JadeMuted
                                                        )
                                                    }
                                                    OutlinedButton(
                                                        onClick = {
                                                            addingNewGroup = false
                                                            editingGroup = target
                                                        },
                                                        shape = RoundedCornerShape(8.dp),
                                                        border = BorderStroke(1.dp, JadeBorder),
                                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                                                    ) {
                                                        Icon(Icons.Outlined.Edit, null, Modifier.size(14.dp), tint = JadeInk)
                                                        Spacer(Modifier.width(3.dp))
                                                        Text("属性/中转", fontSize = 12.sp, color = JadeInk)
                                                    }
                                                }

                                                HorizontalDivider(color = JadeBorder)

                                                if (target.proxies.isEmpty()) {
                                                    Text("点击下方节点或策略加入此组", fontSize = 12.5.sp, color = JadeMuted)
                                                } else {
                                                    target.proxies.forEachIndexed { idx, member ->
                                                        Surface(
                                                            color = JadeSoft,
                                                            border = BorderStroke(1.dp, JadeBorder),
                                                            shape = RoundedCornerShape(8.dp),
                                                            modifier = Modifier.fillMaxWidth()
                                                        ) {
                                                            Row(
                                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                                                verticalAlignment = Alignment.CenterVertically,
                                                                horizontalArrangement = Arrangement.SpaceBetween
                                                            ) {
                                                                Text(
                                                                    text = member,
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
                                                                            val list = target.proxies.toMutableList()
                                                                            val moved = list.removeAt(idx)
                                                                            list.add(idx - 1, moved)
                                                                            draft = draft.copy(
                                                                                customGroups = selectedGroups.map {
                                                                                    if (it.name == target.name) it.copy(proxies = list) else it
                                                                                }
                                                                            )
                                                                        },
                                                                        modifier = Modifier.size(28.dp)
                                                                    ) {
                                                                        Icon(Icons.Outlined.ArrowUpward, null, Modifier.size(14.dp), tint = JadeMuted)
                                                                    }
                                                                    IconButton(
                                                                        enabled = idx < target.proxies.lastIndex,
                                                                        onClick = {
                                                                            val list = target.proxies.toMutableList()
                                                                            val moved = list.removeAt(idx)
                                                                            list.add(idx + 1, moved)
                                                                            draft = draft.copy(
                                                                                customGroups = selectedGroups.map {
                                                                                    if (it.name == target.name) it.copy(proxies = list) else it
                                                                                }
                                                                            )
                                                                        },
                                                                        modifier = Modifier.size(28.dp)
                                                                    ) {
                                                                        Icon(Icons.Outlined.ArrowDownward, null, Modifier.size(14.dp), tint = JadeMuted)
                                                                    }
                                                                    IconButton(
                                                                        onClick = {
                                                                            val filtered = target.proxies.filterNot { it == member }
                                                                            draft = draft.copy(
                                                                                customGroups = selectedGroups.map {
                                                                                    if (it.name == target.name) it.copy(proxies = filtered) else it
                                                                                }
                                                                            )
                                                                        },
                                                                        modifier = Modifier.size(28.dp)
                                                                    ) {
                                                                        Icon(Icons.Outlined.Close, null, Modifier.size(14.dp), tint = JadeRoseInk)
                                                                    }
                                                                }
                                                            }
                                                        }
                                                    }
                                                }
                                            }
                                        }

                                        // Tap-to-assign Selected Nodes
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
                                                Text(
                                                    text = "已选节点 (${selectedNodes.size}) — 点选加入当前组",
                                                    fontSize = 13.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = JadeInk
                                                )
                                                if (selectedNodes.isEmpty()) {
                                                    Text("第 2 步未选择节点", fontSize = 12.5.sp, color = JadeMuted)
                                                } else {
                                                    FlowRow(
                                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                                    ) {
                                                        selectedNodes.forEach { n ->
                                                            val inGroup = n.name in target.proxies
                                                            FilterChip(
                                                                selected = inGroup,
                                                                onClick = {
                                                                    val nextMembers = if (inGroup) {
                                                                        target.proxies.filterNot { it == n.name }
                                                                    } else {
                                                                        (target.proxies.filterNot { it == "DIRECT" } + n.name + target.proxies.filter { it == "DIRECT" }).distinct()
                                                                    }
                                                                    draft = draft.copy(
                                                                        customGroups = selectedGroups.map {
                                                                            if (it.name == target.name) it.copy(proxies = nextMembers) else it
                                                                        }
                                                                    )
                                                                },
                                                                leadingIcon = if (inGroup) {
                                                                    { Icon(Icons.Outlined.Check, null, Modifier.size(14.dp)) }
                                                                } else null,
                                                                label = { Text(n.name, fontSize = 12.sp) },
                                                                colors = FilterChipDefaults.filterChipColors(
                                                                    selectedContainerColor = JadeTint,
                                                                    selectedLabelColor = JadeTintInk
                                                                )
                                                            )
                                                        }
                                                    }
                                                }

                                                HorizontalDivider(color = JadeBorder)
                                                Text(
                                                    text = "引用其它策略组 / 内置策略",
                                                    fontSize = 12.5.sp,
                                                    fontWeight = FontWeight.Medium,
                                                    color = JadeMuted
                                                )
                                                val otherRefs = selectedGroups.map { it.name }.filter { it != target.name } + BUILTIN_LIST
                                                FlowRow(
                                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                                ) {
                                                    otherRefs.forEach { refName ->
                                                        val inGroup = refName in target.proxies
                                                        FilterChip(
                                                            selected = inGroup,
                                                            onClick = {
                                                                val nextMembers = if (inGroup) {
                                                                    target.proxies.filterNot { it == refName }
                                                                } else {
                                                                    (target.proxies + refName).distinct()
                                                                }
                                                                draft = draft.copy(
                                                                    customGroups = selectedGroups.map {
                                                                        if (it.name == target.name) it.copy(proxies = nextMembers) else it
                                                                    }
                                                                )
                                                            },
                                                            leadingIcon = if (inGroup) {
                                                                { Icon(Icons.Outlined.Check, null, Modifier.size(14.dp)) }
                                                            } else null,
                                                            label = { Text(refName, fontSize = 12.sp) },
                                                            colors = FilterChipDefaults.filterChipColors(
                                                                selectedContainerColor = JadeIceBg,
                                                                selectedLabelColor = JadeIceInk
                                                            )
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // ========================================================
                        // STEP 4: 最终配置
                        // ========================================================
                        else -> {
                            val lines = remember(compiledYaml) {
                                if (compiledYaml.isEmpty()) emptyList() else compiledYaml.lines()
                            }
                            val previewText = remember(lines, showFullYaml) {
                                if (showFullYaml || lines.size <= 240) compiledYaml
                                else lines.take(240).joinToString("\n") + "\n\n# ... 共 ${lines.size} 行"
                            }

                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .verticalScroll(rememberScrollState())
                                    .padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Surface(
                                    color = JadeSurface,
                                    border = BorderStroke(1.dp, JadeBorder),
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(
                                        modifier = Modifier.padding(12.dp),
                                        verticalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        OutlinedTextField(
                                            value = draft.name,
                                            onValueChange = { draft = draft.copy(name = it) },
                                            label = { Text("配置名称", fontSize = 12.sp) },
                                            singleLine = true,
                                            shape = RoundedCornerShape(10.dp),
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                        OutlinedTextField(
                                            value = draft.alias,
                                            onValueChange = { draft = draft.copy(alias = it) },
                                            label = { Text("订阅路径别名 (可选，如 main)", fontSize = 12.sp) },
                                            singleLine = true,
                                            shape = RoundedCornerShape(10.dp),
                                            modifier = Modifier.fillMaxWidth()
                                        )

                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            OutlinedButton(
                                                onClick = {
                                                    val url = viewModel.getLocalSubUrl(outputId = draft.id, activeAlias = false)
                                                    clipboard.setText(AnnotatedString(url))
                                                    viewModel.postMessage("已复制本机订阅链接")
                                                },
                                                shape = RoundedCornerShape(10.dp),
                                                border = BorderStroke(1.dp, JadeBorder),
                                                modifier = Modifier.weight(1f)
                                            ) {
                                                Icon(Icons.Outlined.ContentCopy, null, Modifier.size(15.dp), tint = JadeInk)
                                                Spacer(Modifier.width(4.dp))
                                                Text("复制链接", fontSize = 12.5.sp, color = JadeInk)
                                            }
                                            Button(
                                                onClick = {
                                                    val clean = draft.copy(
                                                        name = draft.name.trim().ifEmpty { "未命名配置" },
                                                        groupMode = GroupOrchestrationMode.BOARD
                                                    )
                                                    scope.launch {
                                                        val saved = viewModel.saveOutputNow(clean, activate = true) ?: return@launch
                                                        val port = viewModel.ensureLocalServerStarted() ?: return@launch
                                                        val subUrl = "http://127.0.0.1:$port/sub/${Uri.encode(saved.id)}.yaml"
                                                        val clashUri = Uri.parse("clash://install-config?url=${Uri.encode(subUrl)}")
                                                        runCatching {
                                                            context.startActivity(Intent(Intent.ACTION_VIEW, clashUri))
                                                        }.onFailure {
                                                            viewModel.postMessage("未找到 Clash 客户端", isError = true)
                                                        }
                                                    }
                                                },
                                                colors = ButtonDefaults.buttonColors(containerColor = JadePrimary, contentColor = PureWhite),
                                                shape = RoundedCornerShape(10.dp),
                                                modifier = Modifier.weight(1f)
                                            ) {
                                                Icon(Icons.AutoMirrored.Outlined.OpenInNew, null, Modifier.size(15.dp))
                                                Spacer(Modifier.width(4.dp))
                                                Text("导入 Clash", fontSize = 12.5.sp)
                                            }
                                        }

                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            OutlinedButton(
                                                onClick = {
                                                    persistDraft(closeAfter = false)
                                                    showQrDialog = true
                                                },
                                                shape = RoundedCornerShape(10.dp),
                                                border = BorderStroke(1.dp, JadeBorder),
                                                modifier = Modifier.weight(1f)
                                            ) {
                                                Icon(Icons.Outlined.QrCode, null, Modifier.size(15.dp), tint = JadeInk)
                                                Spacer(Modifier.width(4.dp))
                                                Text("二维码", fontSize = 12.sp, color = JadeInk)
                                            }
                                            OutlinedButton(
                                                onClick = {
                                                    val safe = draft.name.replace(Regex("[\\\\/:*?\"<>|]+"), "_").ifBlank { "config" }
                                                    exportFileLauncher.launch("$safe.yaml")
                                                },
                                                shape = RoundedCornerShape(10.dp),
                                                border = BorderStroke(1.dp, JadeBorder),
                                                modifier = Modifier.weight(1f)
                                            ) {
                                                Icon(Icons.Outlined.Download, null, Modifier.size(15.dp), tint = JadeInk)
                                                Spacer(Modifier.width(4.dp))
                                                Text(".yaml", fontSize = 12.sp, color = JadeInk)
                                            }
                                            OutlinedButton(
                                                onClick = {
                                                    clipboard.setText(AnnotatedString(compiledYaml))
                                                    viewModel.postMessage("已复制 YAML")
                                                },
                                                shape = RoundedCornerShape(10.dp),
                                                border = BorderStroke(1.dp, JadeBorder),
                                                modifier = Modifier.weight(1f)
                                            ) {
                                                Icon(Icons.Outlined.ContentCopy, null, Modifier.size(15.dp), tint = JadeInk)
                                                Spacer(Modifier.width(4.dp))
                                                Text("复制 YAML", fontSize = 12.sp, color = JadeInk)
                                            }
                                        }
                                    }
                                }

                                Surface(
                                    color = JadeSurface,
                                    border = BorderStroke(1.dp, JadeBorder),
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text("YAML 预览 (${lines.size} 行)", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = JadeInk)
                                            if (lines.size > 240) {
                                                TextButton(onClick = { showFullYaml = !showFullYaml }) {
                                                    Text(if (showFullYaml) "收起" else "展开全部", fontSize = 12.sp, color = JadePrimary)
                                                }
                                            }
                                        }
                                        Surface(
                                            color = JadeSoft,
                                            border = BorderStroke(1.dp, JadeBorder),
                                            shape = RoundedCornerShape(8.dp),
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Text(
                                                text = previewText,
                                                modifier = Modifier
                                                    .padding(10.dp)
                                                    .horizontalScroll(rememberScrollState()),
                                                fontFamily = FontFamily.Monospace,
                                                fontSize = 11.5.sp,
                                                lineHeight = 16.sp,
                                                color = JadeInk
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
    }

    if (addingNewGroup || editingGroup != null) {
        GroupItemDialog(
            initialGroup = if (addingNewGroup) null else editingGroup,
            availableRelayGroups = selectedGroups.map { it.name },
            onDismiss = {
                addingNewGroup = false
                editingGroup = null
            },
            onSave = { savedGroup ->
                if (addingNewGroup) {
                    draft = draft.copy(customGroups = listOf(savedGroup) + selectedGroups)
                    focusedGroupName = savedGroup.name
                } else if (editingGroup != null) {
                    val orig = editingGroup!!
                    val nextGroups = selectedGroups.map { g ->
                        if (g.name == orig.name) {
                            savedGroup
                        } else if (orig.name != savedGroup.name) {
                            g.copy(
                                proxies = g.proxies.map { if (it == orig.name) savedGroup.name else it }.distinct(),
                                dialerProxyGroup = if (g.dialerProxyGroup == orig.name) savedGroup.name else g.dialerProxyGroup
                            )
                        } else g
                    }
                    draft = draft.copy(customGroups = nextGroups)
                    if (focusedGroupName == orig.name) focusedGroupName = savedGroup.name
                }
                addingNewGroup = false
                editingGroup = null
            }
        )
    }

    if (showQrDialog) {
        val qrUrl = viewModel.getLocalSubUrl(outputId = draft.id, activeAlias = false)
        AlertDialog(
            onDismissRequest = { showQrDialog = false },
            containerColor = JadeSurface,
            shape = RoundedCornerShape(16.dp),
            title = { Text(draft.name, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = JadeInk) },
            text = {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    CrispQrCodeBox(value = qrUrl, size = 188.dp)
                    Text(
                        text = qrUrl,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.5.sp,
                        color = JadeMuted
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { showQrDialog = false }) {
                    Text("关闭", fontSize = 13.sp, color = JadePrimary)
                }
            }
        )
    }
}
