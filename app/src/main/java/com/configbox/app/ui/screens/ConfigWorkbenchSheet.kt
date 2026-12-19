package com.configbox.app.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.automirrored.outlined.Rule
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.QrCode
import androidx.compose.material.icons.outlined.Save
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
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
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
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
import com.configbox.app.ui.components.CompactSearchBar
import com.configbox.app.ui.components.MistModalDialog
import com.configbox.app.ui.components.MistPrimaryButton
import com.configbox.app.ui.components.MistSecondaryButton
import com.configbox.app.ui.components.MistSegmentedTabs
import com.configbox.app.ui.theme.JadeAmberBg
import com.configbox.app.ui.theme.JadeAmberBorder
import com.configbox.app.ui.theme.JadeAmberInk
import com.configbox.app.ui.theme.JadeBorder
import com.configbox.app.ui.theme.JadeCanvas
import com.configbox.app.ui.theme.JadeChrome
import com.configbox.app.ui.theme.JadeIceBg
import com.configbox.app.ui.theme.JadeIceBorder
import com.configbox.app.ui.theme.JadeIceInk
import com.configbox.app.ui.theme.JadeInk
import com.configbox.app.ui.theme.JadeMuted
import com.configbox.app.ui.theme.JadePrimary
import com.configbox.app.ui.theme.JadeRoseInk
import com.configbox.app.ui.theme.JadeSoft
import com.configbox.app.ui.theme.JadeSurface
import com.configbox.app.ui.theme.JadeTint
import com.configbox.app.ui.theme.JadeTintBorder
import com.configbox.app.ui.theme.JadeTintInk
import com.configbox.app.ui.theme.PureWhite
import kotlinx.coroutines.launch

private val BUILTIN_POLICIES = setOf("DIRECT", "REJECT", "REJECT-DROP", "PASS", "COMPATIBLE")
private val BUILTIN_LIST = listOf("DIRECT", "REJECT")
private val STEP_TITLES = listOf("1.策略组", "2.选节点", "3.配节点", "4.生成")
private val WORKBENCH_RULE_TYPES = listOf(
    "DOMAIN-SUFFIX",
    "DOMAIN",
    "DOMAIN-KEYWORD",
    "IP-CIDR",
    "IP-CIDR6",
    "GEOIP",
    "GEOSITE",
    "PROCESS-NAME",
    "RULE-SET",
    "MATCH"
)
private const val CUSTOM_RULE_ID_PREFIX = "cr_"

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
    snackbarHostState: SnackbarHostState,
    onDismiss: () -> Unit
) {
    val isNew = initialOutput == null
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current

    BackHandler(onBack = onDismiss)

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
    var showRulesDialog by remember { mutableStateOf(false) }
    var showImportTemplateDialog by remember { mutableStateOf(false) }
    var overrideBaseExpanded by remember { mutableStateOf(defaultDraft.overrideBaseYaml.isNotBlank()) }

    // Step 1 state
    var groupSourceFilter by remember { mutableStateOf("ALL") }
    var groupSearch by remember { mutableStateOf("") }
    var editingGroup by remember { mutableStateOf<ProxyGroupEntry?>(null) }
    var addingNewGroup by remember { mutableStateOf(false) }

    // Step 2 state
    var nodeSearch by remember { mutableStateOf("") }

    // Step 3 state
    var focusedGroupName by remember { mutableStateOf(defaultDraft.customGroups.firstOrNull()?.name.orEmpty()) }
    var assignNodeSearch by remember { mutableStateOf("") }

    val selectedNodes = remember(draft.nodeSelectionMode, draft.selectedTags, draft.selectedNodeIds, uiState.nodes) {
        resolveDraftNodes(draft, uiState.nodes)
    }
    val selectedNodeNameSet = remember(selectedNodes) {
        selectedNodes.mapTo(HashSet()) { it.name }
    }
    var prevSelectedNodeNames by remember { mutableStateOf(selectedNodeNameSet) }

    val allTagsWithCount = remember(uiState.nodes) {
        val counts = LinkedHashMap<String, Int>()
        uiState.nodes.forEach { n ->
            n.tags.forEach { raw ->
                val t = raw.trim()
                if (t.isNotEmpty()) counts[t] = (counts[t] ?: 0) + 1
            }
        }
        counts.entries.sortedBy { it.key }.map { it.key to it.value }
    }

    val selectedGroups = draft.customGroups
    val selectedGroupNames = remember(selectedGroups) {
        selectedGroups.mapTo(HashSet()) { it.name }
    }

    val allPoolGroupNames = remember(uiState.templates, selectedGroups) {
        buildSet {
            uiState.templates.forEach { tpl -> tpl.proxyGroups.forEach { add(it.name) } }
            selectedGroups.forEach { add(it.name) }
        }
    }

    val allTemplateRuleKeys = remember(uiState.templates) {
        uiState.templates.flatMap { it.rules }.mapTo(HashSet()) { it.toClashRuleString() }
    }

    val primaryTpl = remember(uiState.templates, draft.templateId) {
        uiState.templates.firstOrNull { it.id == draft.templateId } ?: uiState.templates.firstOrNull()
    }

    val effectiveRuleCount = remember(draft.extraRules, primaryTpl) {
        val seen = HashSet<String>()
        var hasMatch = false
        for (r in draft.extraRules) {
            if (!r.enabled) continue
            if (r.type.equals("MATCH", ignoreCase = true)) {
                hasMatch = true
            } else {
                seen.add(r.toClashRuleString())
            }
        }
        for (r in primaryTpl?.rules.orEmpty()) {
            if (!r.enabled) continue
            if (r.type.equals("MATCH", ignoreCase = true)) {
                hasMatch = true
            } else {
                seen.add(r.toClashRuleString())
            }
        }
        seen.size + if (hasMatch || seen.isEmpty()) 1 else 0
    }

    fun isCustomRule(r: RuleEntry): Boolean =
        r.id.startsWith(CUSTOM_RULE_ID_PREFIX) || r.toClashRuleString() !in allTemplateRuleKeys

    fun addPoolGroup(tpl: ConfigTemplate, pg: ProxyGroupEntry) {
        val currentGroups = draft.customGroups
        if (currentGroups.any { it.name == pg.name }) return
        val knownNames = allPoolGroupNames + currentGroups.map { it.name }
        val expanded = ConfigEngine.expandGroupWithNodes(
            group = pg.copy(enabled = true),
            eligibleNodes = selectedNodes,
            knownGroupNames = knownNames
        )
        val tplRuleList = tpl.rules.filter { it.enabled && it.target == pg.name }
        val existingKeys = draft.extraRules.mapTo(HashSet()) { it.toClashRuleString() }
        val newRules = tplRuleList
            .filter { it.toClashRuleString() !in existingKeys }
            .map { it.copy(id = newShortId()) }
        val nextTplId = if (draft.templateId.isBlank() || currentGroups.isEmpty()) tpl.id else draft.templateId
        draft = draft.copy(
            templateId = nextTplId,
            customGroups = currentGroups + expanded,
            extraRules = draft.extraRules + newRules
        )
    }

    fun removeSelectedGroup(group: ProxyGroupEntry) {
        val nextGroups = draft.customGroups
            .filterNot { it.name == group.name }
            .map { g ->
                val prunedMembers = g.proxies.filterNot { it == group.name }
                val nextDialer = if (g.dialerProxyGroup == group.name) null else g.dialerProxyGroup
                if (prunedMembers.size != g.proxies.size || nextDialer != g.dialerProxyGroup) {
                    g.copy(proxies = prunedMembers, dialerProxyGroup = nextDialer)
                } else g
            }
        val nextRules = draft.extraRules.filter { r -> isCustomRule(r) || r.target != group.name }
        draft = draft.copy(customGroups = nextGroups, extraRules = nextRules)
    }

    LaunchedEffect(selectedGroups.map { it.name }) {
        if (selectedGroups.none { it.name == focusedGroupName }) {
            focusedGroupName = selectedGroups.firstOrNull()?.name.orEmpty()
        }
    }

    // Keep customGroups in sync when user changes node selection in Step 2:
    // 1) Prune deselected nodes; 2) Expand newly selected nodes into includeAllNodes / filterRegex groups.
    LaunchedEffect(selectedNodeNameSet, uiState.nodes) {
        val allNodeNames = uiState.nodes.mapTo(HashSet()) { it.name }
        val groupNames = draft.customGroups.mapTo(HashSet()) { it.name }
        val newlyAddedNames = selectedNodeNameSet - prevSelectedNodeNames
        val newlyAddedNodes = if (newlyAddedNames.isEmpty()) emptyList() else selectedNodes.filter { it.name in newlyAddedNames }

        var changed = false
        val updatedGroups = draft.customGroups.map { g ->
            val kept = g.proxies.filter { m ->
                if (m in BUILTIN_POLICIES || m in groupNames) true
                else if (m in allNodeNames) m in selectedNodeNameSet
                else true
            }
            var nextGroup = if (kept.size != g.proxies.size) {
                changed = true
                g.copy(proxies = kept)
            } else g

            if (newlyAddedNodes.isNotEmpty() && (nextGroup.includeAllNodes || nextGroup.filterRegex.isNotBlank())) {
                val expanded = ConfigEngine.expandGroupWithNodes(
                    group = nextGroup,
                    eligibleNodes = selectedNodes,
                    knownGroupNames = groupNames
                )
                if (expanded.proxies != nextGroup.proxies) {
                    changed = true
                    nextGroup = expanded
                }
            }
            nextGroup
        }
        prevSelectedNodeNames = selectedNodeNameSet
        if (changed) {
            draft = draft.copy(customGroups = updatedGroups)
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

    fun cleanDraft(): OutputSubscription = draft.copy(
        name = draft.name.trim().ifEmpty { "未命名配置" },
        alias = draft.alias.trim().removeSuffix(".yaml").removeSuffix(".yml"),
        groupMode = GroupOrchestrationMode.BOARD
    )

    fun persistDraft(closeAfter: Boolean = false) {
        val clean = cleanDraft()
        if (isNew && uiState.outputs.none { it.id == clean.id }) {
            viewModel.createOutput(clean, activate = true)
        } else {
            viewModel.updateOutput(clean)
        }
        if (closeAfter) onDismiss()
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = JadeCanvas
    ) {
        Scaffold(
            containerColor = Color.Transparent,
            snackbarHost = {
                SnackbarHost(snackbarHostState) { data ->
                    val isError = uiState.toastEvent?.message == data.visuals.message &&
                        uiState.toastEvent?.isError == true
                    Snackbar(
                        snackbarData = data,
                        shape = RoundedCornerShape(12.dp),
                        containerColor = if (isError) JadeRoseInk else JadeInk,
                        contentColor = PureWhite,
                        actionColor = PureWhite
                    )
                }
            },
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
                    // 4-column equal-width step bar — always fits 100% inside narrow phone screens
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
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
                                    .weight(1f)
                                    .clip(RoundedCornerShape(9.dp))
                                    .clickable { step = idx }
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 4.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.Center
                                ) {
                                    if (completed) {
                                        Icon(
                                            imageVector = Icons.Outlined.Check,
                                            contentDescription = null,
                                            modifier = Modifier.size(12.dp),
                                            tint = JadePrimary
                                        )
                                        Spacer(Modifier.width(2.dp))
                                    }
                                    Text(
                                        text = title,
                                        fontSize = 11.5.sp,
                                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                                        color = if (active) JadeTintInk else JadeMuted,
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                    HorizontalDivider(thickness = 1.dp, color = JadeBorder)
                }
            },
            bottomBar = {
                Column(
                    modifier = Modifier
                        .background(JadeChrome)
                        .navigationBarsPadding()
                        .imePadding()
                ) {
                    HorizontalDivider(thickness = 1.dp, color = JadeBorder)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 9.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        MistSecondaryButton(
                            text = "上一步",
                            icon = Icons.AutoMirrored.Outlined.ArrowBack,
                            enabled = step > 0,
                            onClick = { step = (step - 1).coerceAtLeast(0) },
                            height = 40.dp
                        )

                        Text(
                            text = "${selectedGroups.size} 组 · ${selectedNodes.size} 节点",
                            fontSize = 12.sp,
                            color = JadeMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.weight(1f)
                        )

                        if (step < 3) {
                            MistPrimaryButton(
                                text = "下一步",
                                icon = Icons.AutoMirrored.Outlined.ArrowForward,
                                onClick = { step = (step + 1).coerceAtMost(3) },
                                height = 40.dp
                            )
                        } else {
                            MistPrimaryButton(
                                text = "保存配置",
                                icon = Icons.Outlined.Save,
                                onClick = { persistDraft(closeAfter = true) },
                                height = 40.dp
                            )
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
                        val q = groupSearch.trim()
                        val poolCandidates = remember(uiState.templates, groupSourceFilter, q) {
                            uiState.templates.flatMap { tpl ->
                                if (groupSourceFilter != "ALL" && tpl.id != groupSourceFilter) emptyList()
                                else tpl.proxyGroups
                                    .filter {
                                        q.isEmpty() ||
                                            it.name.contains(q, ignoreCase = true) ||
                                            it.type.contains(q, ignoreCase = true) ||
                                            tpl.name.contains(q, ignoreCase = true)
                                    }
                                    .map { pg ->
                                        val ruleCnt = tpl.rules.count { it.enabled && it.target == pg.name }
                                        Triple(tpl, pg, ruleCnt)
                                    }
                            }
                        }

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
                                                color = JadeInk,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f)
                                            )
                                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                MistSecondaryButton(
                                                    text = "规则 ($effectiveRuleCount)",
                                                    icon = Icons.AutoMirrored.Outlined.Rule,
                                                    onClick = { showRulesDialog = true },
                                                    height = 32.dp,
                                                    contentColor = JadeTintInk
                                                )
                                                MistSecondaryButton(
                                                    text = "新建",
                                                    icon = Icons.Outlined.Add,
                                                    onClick = {
                                                        addingNewGroup = true
                                                        editingGroup = null
                                                    },
                                                    height = 32.dp,
                                                    contentColor = JadePrimary
                                                )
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
                                                        modifier = Modifier
                                                            .fillMaxWidth()
                                                            .padding(horizontal = 10.dp, vertical = 6.dp),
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
                                                                    color = JadeIceInk,
                                                                    maxLines = 1,
                                                                    softWrap = false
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
                                                                onClick = { removeSelectedGroup(g) },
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
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text("策略组池", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = JadeInk)
                                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                MistSecondaryButton(
                                                    text = "全选",
                                                    enabled = poolCandidates.isNotEmpty(),
                                                    onClick = {
                                                        for ((tpl, pg, _) in poolCandidates) {
                                                            if (pg.name !in draft.customGroups.map { it.name }) {
                                                                addPoolGroup(tpl, pg)
                                                            }
                                                        }
                                                    },
                                                    height = 30.dp
                                                )
                                                MistSecondaryButton(
                                                    text = "导入",
                                                    icon = Icons.Outlined.Download,
                                                    onClick = { showImportTemplateDialog = true },
                                                    height = 30.dp
                                                )
                                            }
                                        }

                                        CompactSearchBar(
                                            value = groupSearch,
                                            onValueChange = { groupSearch = it },
                                            placeholder = "搜索策略组",
                                            modifier = Modifier.fillMaxWidth()
                                        )

                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .horizontalScroll(rememberScrollState()),
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            FilterChip(
                                                selected = groupSourceFilter == "ALL",
                                                onClick = { groupSourceFilter = "ALL" },
                                                label = { Text("全部", fontSize = 12.sp, maxLines = 1) },
                                                modifier = Modifier.height(32.dp),
                                                colors = FilterChipDefaults.filterChipColors(
                                                    selectedContainerColor = JadeTint,
                                                    selectedLabelColor = JadeTintInk
                                                )
                                            )
                                            uiState.templates.forEach { tpl ->
                                                FilterChip(
                                                    selected = groupSourceFilter == tpl.id,
                                                    onClick = { groupSourceFilter = tpl.id },
                                                    label = {
                                                        Text(
                                                            text = tpl.name,
                                                            fontSize = 12.sp,
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis,
                                                            modifier = Modifier.widthIn(max = 150.dp)
                                                        )
                                                    },
                                                    modifier = Modifier.height(32.dp),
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

                            items(poolCandidates, key = { (tpl, pg, _) -> "${tpl.id}::${pg.id}::${pg.name}" }) { (tpl, pg, ruleCnt) ->
                                val isSelected = pg.name in selectedGroupNames
                                Surface(
                                    color = if (isSelected) JadeTint.copy(alpha = 0.65f) else JadeSurface,
                                    border = BorderStroke(1.dp, if (isSelected) JadeTintBorder else JadeBorder),
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .clickable {
                                            if (isSelected) {
                                                selectedGroups.firstOrNull { it.name == pg.name }?.let { removeSelectedGroup(it) }
                                            } else {
                                                addPoolGroup(tpl, pg)
                                            }
                                        }
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 10.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Checkbox(
                                            checked = isSelected,
                                            onCheckedChange = { checked ->
                                                if (!checked) {
                                                    selectedGroups.firstOrNull { it.name == pg.name }?.let { removeSelectedGroup(it) }
                                                } else {
                                                    addPoolGroup(tpl, pg)
                                                }
                                            }
                                        )
                                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                Text(
                                                    text = pg.name,
                                                    fontSize = 13.5.sp,
                                                    fontWeight = FontWeight.SemiBold,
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
                                                        text = groupTypeLabel(pg.type),
                                                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                                                        fontSize = 10.5.sp,
                                                        color = JadeIceInk,
                                                        maxLines = 1,
                                                        softWrap = false
                                                    )
                                                }
                                            }
                                            Text(
                                                text = if (ruleCnt > 0) "${tpl.name} · $ruleCnt 规则" else tpl.name,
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

                                        MistSegmentedTabs(
                                            options = listOf(
                                                "all" to "全部节点",
                                                "tags" to "按标签",
                                                "manual" to "手动勾选"
                                            ),
                                            selectedKey = when (draft.nodeSelectionMode) {
                                                NodeSelectionMode.ALL -> "all"
                                                NodeSelectionMode.TAGS -> "tags"
                                                NodeSelectionMode.MANUAL -> "manual"
                                            },
                                            onSelect = { key ->
                                                val nextMode = when (key) {
                                                    "all" -> NodeSelectionMode.ALL
                                                    "tags" -> NodeSelectionMode.TAGS
                                                    else -> NodeSelectionMode.MANUAL
                                                }
                                                draft = draft.copy(nodeSelectionMode = nextMode)
                                            },
                                            fillWidth = true,
                                            height = 36.dp
                                        )

                                        if (draft.nodeSelectionMode == NodeSelectionMode.TAGS) {
                                            if (allTagsWithCount.isEmpty()) {
                                                Text("暂无节点标签", fontSize = 12.5.sp, color = JadeMuted)
                                            } else {
                                                FlowRow(
                                                    modifier = Modifier.fillMaxWidth(),
                                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                                ) {
                                                    allTagsWithCount.forEach { (tag, cnt) ->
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
                                                            label = {
                                                                Text(
                                                                    text = "$tag ($cnt)",
                                                                    fontSize = 12.sp,
                                                                    maxLines = 1,
                                                                    overflow = TextOverflow.Ellipsis,
                                                                    modifier = Modifier.widthIn(max = 180.dp)
                                                                )
                                                            },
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
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                CompactSearchBar(
                                                    value = nodeSearch,
                                                    onValueChange = { nodeSearch = it },
                                                    placeholder = "搜索节点",
                                                    modifier = Modifier.weight(1f)
                                                )
                                                MistSecondaryButton(
                                                    text = "全选",
                                                    height = 40.dp,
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
                                                    }
                                                )
                                                if (draft.selectedNodeIds.isNotEmpty()) {
                                                    MistSecondaryButton(
                                                        text = "清空",
                                                        height = 40.dp,
                                                        contentColor = JadeRoseInk,
                                                        onClick = { draft = draft.copy(selectedNodeIds = emptyList()) }
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            val previewNodes = if (draft.nodeSelectionMode == NodeSelectionMode.MANUAL) filteredAllNodes else selectedNodes
                            if (previewNodes.isEmpty()) {
                                item(key = "step2_empty") {
                                    Surface(
                                        color = JadeSurface,
                                        border = BorderStroke(1.dp, JadeBorder),
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text(
                                            text = "暂无匹配节点",
                                            fontSize = 13.sp,
                                            color = JadeMuted,
                                            textAlign = TextAlign.Center,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(20.dp)
                                        )
                                    }
                                }
                            }
                            items(previewNodes, key = { it.id }) { node ->
                                val isManual = draft.nodeSelectionMode == NodeSelectionMode.MANUAL
                                val checked = node.id in draft.selectedNodeIds || node.name in draft.selectedNodeIds
                                Surface(
                                    color = if (isManual && checked) JadeTint.copy(alpha = 0.45f) else JadeSurface,
                                    border = BorderStroke(1.dp, if (isManual && checked) JadeTintBorder else JadeBorder),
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
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 10.dp, vertical = 8.dp),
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
                                                color = JadeIceInk,
                                                maxLines = 1,
                                                softWrap = false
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
                                        if (!node.dialerProxy.isNullOrBlank()) {
                                            Surface(
                                                color = JadeAmberBg,
                                                border = BorderStroke(1.dp, JadeAmberBorder),
                                                shape = RoundedCornerShape(5.dp)
                                            ) {
                                                Text(
                                                    text = "中转",
                                                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                                                    fontSize = 10.5.sp,
                                                    color = JadeAmberInk,
                                                    maxLines = 1,
                                                    softWrap = false
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // ========================================================
                    // STEP 3: 配节点 (LazyColumn — zero overflow & fast with 100+ nodes)
                    // ========================================================
                    2 -> {
                        val focusedGroup = selectedGroups.firstOrNull { it.name == focusedGroupName }
                            ?: selectedGroups.firstOrNull()
                        val filteredAssignNodes = remember(selectedNodes, assignNodeSearch) {
                            val q = assignNodeSearch.trim()
                            if (q.isEmpty()) selectedNodes
                            else selectedNodes.filter {
                                it.name.contains(q, ignoreCase = true) ||
                                    it.server.contains(q, ignoreCase = true) ||
                                    it.tags.any { t -> t.contains(q, ignoreCase = true) }
                            }
                        }

                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            // Quick orchestration bar
                            item(key = "step3_actions") {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    MistSecondaryButton(
                                        text = "填充当前组",
                                        enabled = focusedGroup != null && selectedNodes.isNotEmpty(),
                                        height = 34.dp,
                                        modifier = Modifier.weight(1f),
                                        onClick = {
                                            val target = focusedGroup ?: return@MistSecondaryButton
                                            val safeNodeNames = selectedNodes
                                                .filter { it.dialerProxy?.trim() != target.name }
                                                .map { it.name }
                                            val base = if (target.proxies == listOf("DIRECT") && safeNodeNames.isNotEmpty()) {
                                                emptyList()
                                            } else {
                                                target.proxies
                                            }
                                            val merged = (base + safeNodeNames).distinct()
                                            val updated = ConfigEngine.buildProxyGroup(
                                                id = target.id,
                                                name = target.name,
                                                type = target.type,
                                                proxies = merged,
                                                url = target.url,
                                                interval = target.interval,
                                                existingRawYaml = target.rawYaml,
                                                enabled = target.enabled,
                                                includeAllNodes = target.includeAllNodes,
                                                filterRegex = target.filterRegex,
                                                excludeRegex = target.excludeRegex,
                                                dialerProxyGroup = target.dialerProxyGroup
                                            )
                                            draft = draft.copy(
                                                customGroups = selectedGroups.map { if (it.name == target.name) updated else it }
                                            )
                                        }
                                    )

                                    MistSecondaryButton(
                                        text = "按地区分组",
                                        icon = Icons.Outlined.Public,
                                        enabled = selectedNodes.isNotEmpty(),
                                        contentColor = JadePrimary,
                                        height = 34.dp,
                                        modifier = Modifier.weight(1f),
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
                                        }
                                    )

                                    MistSecondaryButton(
                                        text = "清空组",
                                        enabled = focusedGroup != null,
                                        contentColor = JadeRoseInk,
                                        height = 34.dp,
                                        modifier = Modifier.weight(0.75f),
                                        onClick = {
                                            val target = focusedGroup ?: return@MistSecondaryButton
                                            val next = selectedGroups.map {
                                                if (it.name == target.name) it.copy(proxies = listOf("DIRECT")) else it
                                            }
                                            draft = draft.copy(customGroups = next)
                                        }
                                    )
                                }
                            }

                            if (selectedGroups.isEmpty()) {
                                item(key = "step3_no_groups") {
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
                                }
                            } else {
                                item(key = "step3_group_tabs") {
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
                                                        Text(
                                                            text = "${g.name} ($memberCount)",
                                                            fontSize = 12.sp,
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis,
                                                            modifier = Modifier.widthIn(max = 180.dp)
                                                        )
                                                    }
                                                },
                                                colors = FilterChipDefaults.filterChipColors(
                                                    selectedContainerColor = JadeTint,
                                                    selectedLabelColor = JadeTintInk
                                                )
                                            )
                                        }
                                    }
                                }

                                focusedGroup?.let { target ->
                                    item(key = "step3_focused_header") {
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
                                                            color = JadeInk,
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis
                                                        )
                                                        val dpText = target.dialerProxyGroup?.let { "中转: $it · " }.orEmpty()
                                                        Text(
                                                            text = "$dpText${groupTypeLabel(target.type)} · ${target.proxies.size} 成员",
                                                            fontSize = 11.5.sp,
                                                            color = JadeMuted,
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis
                                                        )
                                                    }
                                                    Spacer(Modifier.width(8.dp))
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
                                                        Text("属性/中转", fontSize = 12.sp, color = JadeInk, maxLines = 1)
                                                    }
                                                }

                                                HorizontalDivider(color = JadeBorder)

                                                if (target.proxies.isEmpty()) {
                                                    Text("点击下方节点或策略加入此组", fontSize = 12.5.sp, color = JadeMuted)
                                                } else {
                                                    target.proxies.forEachIndexed { idx, member ->
                                                        val kind = when {
                                                            member in BUILTIN_POLICIES -> "内置"
                                                            member in selectedGroupNames -> "组"
                                                            else -> "节点"
                                                        }
                                                        Surface(
                                                            color = JadeSoft,
                                                            border = BorderStroke(1.dp, JadeBorder),
                                                            shape = RoundedCornerShape(8.dp),
                                                            modifier = Modifier.fillMaxWidth()
                                                        ) {
                                                            Row(
                                                                modifier = Modifier
                                                                    .fillMaxWidth()
                                                                    .padding(horizontal = 9.dp, vertical = 5.dp),
                                                                verticalAlignment = Alignment.CenterVertically,
                                                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                                                            ) {
                                                                Surface(
                                                                    color = if (kind == "组") JadeTint else JadeIceBg,
                                                                    shape = RoundedCornerShape(4.dp)
                                                                ) {
                                                                    Text(
                                                                        text = kind,
                                                                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp),
                                                                        fontSize = 10.sp,
                                                                        color = if (kind == "组") JadeTintInk else JadeIceInk,
                                                                        maxLines = 1,
                                                                        softWrap = false
                                                                    )
                                                                }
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
                                    }

                                    item(key = "step3_refs_card") {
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
                                                    text = "引用策略组 / 内置策略",
                                                    fontSize = 13.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = JadeInk
                                                )
                                                val otherRefs = selectedGroups.map { it.name }.filter { it != target.name } + BUILTIN_LIST
                                                FlowRow(
                                                    modifier = Modifier.fillMaxWidth(),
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
                                                            label = {
                                                                Text(
                                                                    text = refName,
                                                                    fontSize = 12.sp,
                                                                    maxLines = 1,
                                                                    overflow = TextOverflow.Ellipsis,
                                                                    modifier = Modifier.widthIn(max = 200.dp)
                                                                )
                                                            },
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

                                    item(key = "step3_nodes_header") {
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
                                                    text = "已选节点 (${selectedNodes.size})",
                                                    fontSize = 13.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = JadeInk
                                                )
                                                if (selectedNodes.isEmpty()) {
                                                    Text("第 2 步未选择节点", fontSize = 12.5.sp, color = JadeMuted)
                                                } else {
                                                    CompactSearchBar(
                                                        value = assignNodeSearch,
                                                        onValueChange = { assignNodeSearch = it },
                                                        placeholder = "筛选节点加入当前组",
                                                        modifier = Modifier.fillMaxWidth()
                                                    )
                                                }
                                            }
                                        }
                                    }

                                    items(filteredAssignNodes, key = { "assign::${it.id}" }) { n ->
                                        val inGroup = n.name in target.proxies
                                        val isSelfRelayConflict = n.dialerProxy?.trim() == target.name
                                        Surface(
                                            color = if (inGroup) JadeTint.copy(alpha = 0.55f) else JadeSurface,
                                            border = BorderStroke(1.dp, if (inGroup) JadeTintBorder else JadeBorder),
                                            shape = RoundedCornerShape(9.dp),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(9.dp))
                                                .clickable(enabled = !isSelfRelayConflict || inGroup) {
                                                    val nextMembers = if (inGroup) {
                                                        target.proxies.filterNot { it == n.name }
                                                    } else {
                                                        val base = target.proxies.filterNot { it == "DIRECT" }
                                                        val trailingDirect = target.proxies.filter { it == "DIRECT" }
                                                        (base + n.name + trailingDirect).distinct()
                                                    }
                                                    draft = draft.copy(
                                                        customGroups = selectedGroups.map {
                                                            if (it.name == target.name) it.copy(proxies = nextMembers) else it
                                                        }
                                                    )
                                                }
                                        ) {
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(horizontal = 10.dp, vertical = 7.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                Checkbox(
                                                    checked = inGroup,
                                                    enabled = !isSelfRelayConflict || inGroup,
                                                    onCheckedChange = { ch ->
                                                        val nextMembers = if (!ch) {
                                                            target.proxies.filterNot { it == n.name }
                                                        } else {
                                                            val base = target.proxies.filterNot { it == "DIRECT" }
                                                            val trailingDirect = target.proxies.filter { it == "DIRECT" }
                                                            (base + n.name + trailingDirect).distinct()
                                                        }
                                                        draft = draft.copy(
                                                            customGroups = selectedGroups.map {
                                                                if (it.name == target.name) it.copy(proxies = nextMembers) else it
                                                            }
                                                        )
                                                    }
                                                )
                                                Text(
                                                    text = n.name,
                                                    fontSize = 13.sp,
                                                    color = if (isSelfRelayConflict) JadeMuted else JadeInk,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.weight(1f)
                                                )
                                                if (isSelfRelayConflict) {
                                                    Surface(
                                                        color = JadeAmberBg,
                                                        border = BorderStroke(1.dp, JadeAmberBorder),
                                                        shape = RoundedCornerShape(5.dp)
                                                    ) {
                                                        Text(
                                                            text = "中转冲突",
                                                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                                                            fontSize = 10.5.sp,
                                                            color = JadeAmberInk,
                                                            maxLines = 1,
                                                            softWrap = false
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

                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            item(key = "step4_meta") {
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
                                            label = { Text("路径别名 (可选)", fontSize = 12.sp) },
                                            singleLine = true,
                                            shape = RoundedCornerShape(10.dp),
                                            modifier = Modifier.fillMaxWidth()
                                        )

                                        // Summary + clickable rules entry
                                        Surface(
                                            color = JadeSoft,
                                            border = BorderStroke(1.dp, JadeBorder),
                                            shape = RoundedCornerShape(9.dp),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(9.dp))
                                                .clickable { showRulesDialog = true }
                                        ) {
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(
                                                    text = "${selectedGroups.size} 策略组 · ${selectedNodes.size} 节点 · $effectiveRuleCount 规则",
                                                    fontSize = 12.5.sp,
                                                    color = JadeInk,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.weight(1f)
                                                )
                                                Text(
                                                    text = "编辑规则 ›",
                                                    fontSize = 12.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = JadePrimary
                                                )
                                            }
                                        }

                                        // Collapsible override base YAML
                                        Surface(
                                            color = JadeSoft,
                                            border = BorderStroke(1.dp, JadeBorder),
                                            shape = RoundedCornerShape(9.dp),
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Column(
                                                modifier = Modifier.padding(10.dp),
                                                verticalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                Row(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .clickable { overrideBaseExpanded = !overrideBaseExpanded },
                                                    horizontalArrangement = Arrangement.SpaceBetween,
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    Text("基础配置 YAML", fontSize = 12.5.sp, fontWeight = FontWeight.Medium, color = JadeInk)
                                                    Icon(
                                                        imageVector = if (overrideBaseExpanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                                                        contentDescription = null,
                                                        tint = JadeMuted,
                                                        modifier = Modifier.size(18.dp)
                                                    )
                                                }
                                                if (overrideBaseExpanded) {
                                                    OutlinedTextField(
                                                        value = draft.overrideBaseYaml,
                                                        onValueChange = { draft = draft.copy(overrideBaseYaml = it) },
                                                        placeholder = { Text("mixed-port: 7890\nallow-lan: false", fontSize = 11.5.sp) },
                                                        minLines = 3,
                                                        maxLines = 7,
                                                        textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 12.sp),
                                                        shape = RoundedCornerShape(8.dp),
                                                        modifier = Modifier.fillMaxWidth()
                                                    )
                                                }
                                            }
                                        }

                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            MistSecondaryButton(
                                                text = "复制链接",
                                                icon = Icons.Outlined.ContentCopy,
                                                onClick = {
                                                    val clean = cleanDraft()
                                                    scope.launch {
                                                        val saved = viewModel.saveOutputNow(clean, activate = isNew) ?: return@launch
                                                        val url = viewModel.getLocalSubUrl(outputId = saved.id, activeAlias = false)
                                                        clipboard.setText(AnnotatedString(url))
                                                        viewModel.postMessage("已复制本机订阅链接")
                                                    }
                                                },
                                                height = 40.dp,
                                                modifier = Modifier.weight(1f)
                                            )
                                            MistPrimaryButton(
                                                text = "导入 Clash",
                                                icon = Icons.AutoMirrored.Outlined.OpenInNew,
                                                onClick = {
                                                    val clean = cleanDraft()
                                                    scope.launch {
                                                        val saved = viewModel.saveOutputNow(clean, activate = true) ?: return@launch
                                                        val port = viewModel.ensureLocalServerStarted() ?: return@launch
                                                        val key = saved.alias.trim().ifEmpty { saved.id }
                                                        val subUrl = "http://127.0.0.1:$port/sub/${Uri.encode(key)}.yaml"
                                                        val clashUri = Uri.parse("clash://install-config?url=${Uri.encode(subUrl)}")
                                                        runCatching {
                                                            context.startActivity(Intent(Intent.ACTION_VIEW, clashUri))
                                                        }.onFailure {
                                                            viewModel.postMessage("未找到 Clash 客户端", isError = true)
                                                        }
                                                    }
                                                },
                                                height = 40.dp,
                                                modifier = Modifier.weight(1f)
                                            )
                                        }

                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            MistSecondaryButton(
                                                text = "二维码",
                                                icon = Icons.Outlined.QrCode,
                                                onClick = {
                                                    val clean = cleanDraft()
                                                    scope.launch {
                                                        viewModel.saveOutputNow(clean, activate = isNew)
                                                        showQrDialog = true
                                                    }
                                                },
                                                height = 40.dp,
                                                modifier = Modifier.weight(1f)
                                            )
                                            MistSecondaryButton(
                                                text = "导出",
                                                icon = Icons.Outlined.Download,
                                                onClick = {
                                                    val safe = draft.name.replace(Regex("[\\\\/:*?\"<>|]+"), "_").ifBlank { "config" }
                                                    exportFileLauncher.launch("$safe.yaml")
                                                },
                                                height = 40.dp,
                                                modifier = Modifier.weight(1f)
                                            )
                                            MistSecondaryButton(
                                                text = "复制YAML",
                                                icon = Icons.Outlined.ContentCopy,
                                                onClick = {
                                                    clipboard.setText(AnnotatedString(compiledYaml))
                                                    viewModel.postMessage("已复制 YAML")
                                                },
                                                height = 40.dp,
                                                modifier = Modifier.weight(1f)
                                            )
                                        }
                                    }
                                }
                            }

                            item(key = "step4_yaml_preview") {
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
                                            Box(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .clipToBounds()
                                                    .horizontalScroll(rememberScrollState())
                                                    .padding(10.dp)
                                            ) {
                                                Text(
                                                    text = previewText,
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
    }

    if (addingNewGroup || editingGroup != null) {
        val relayGroupCandidates = remember(selectedGroups, uiState.templates) {
            (selectedGroups.map { it.name } + uiState.templates.flatMap { it.proxyGroups }.map { it.name })
                .filter { it.isNotBlank() && it !in BUILTIN_POLICIES }
                .distinct()
        }
        val relayNodeCandidates = remember(selectedNodes, uiState.nodes) {
            (selectedNodes.map { it.name } + uiState.nodes.map { it.name }).distinct()
        }
        GroupItemDialog(
            initialGroup = if (addingNewGroup) null else editingGroup,
            availableRelayGroups = relayGroupCandidates,
            availableRelayNodes = relayNodeCandidates,
            existingGroupNames = selectedGroupNames,
            onDismiss = {
                addingNewGroup = false
                editingGroup = null
            },
            onSave = { savedRaw ->
                val expandedSaved = if (savedRaw.includeAllNodes || savedRaw.filterRegex.isNotBlank()) {
                    ConfigEngine.expandGroupWithNodes(
                        group = savedRaw,
                        eligibleNodes = selectedNodes,
                        knownGroupNames = selectedGroupNames + savedRaw.name
                    )
                } else savedRaw

                var nextGroups = if (addingNewGroup) {
                    listOf(expandedSaved) + selectedGroups
                } else {
                    val orig = editingGroup!!
                    selectedGroups.map { g ->
                        if (g.name == orig.name) {
                            expandedSaved
                        } else if (orig.name != expandedSaved.name) {
                            g.copy(
                                proxies = g.proxies.map { if (it == orig.name) expandedSaved.name else it }.distinct(),
                                dialerProxyGroup = if (g.dialerProxyGroup == orig.name) expandedSaved.name else g.dialerProxyGroup
                            )
                        } else g
                    }
                }

                // If dialerProxyGroup refers to a template pool group not yet in selectedGroups, auto-add it
                val dpName = expandedSaved.dialerProxyGroup?.trim().orEmpty()
                if (dpName.isNotEmpty() && nextGroups.none { it.name == dpName }) {
                    val poolMatch = uiState.templates.firstNotNullOfOrNull { tpl ->
                        tpl.proxyGroups.firstOrNull { it.name == dpName }
                    }
                    if (poolMatch != null) {
                        val expandedRelay = ConfigEngine.expandGroupWithNodes(
                            group = poolMatch.copy(enabled = true),
                            eligibleNodes = selectedNodes,
                            knownGroupNames = nextGroups.mapTo(HashSet()) { it.name } + dpName
                        )
                        nextGroups = nextGroups + expandedRelay
                    }
                }

                val nextRules = if (!addingNewGroup && editingGroup != null && editingGroup!!.name != expandedSaved.name) {
                    val oldName = editingGroup!!.name
                    draft.extraRules.map { r -> if (r.target == oldName) r.copy(target = expandedSaved.name) else r }
                } else {
                    draft.extraRules
                }

                draft = draft.copy(customGroups = nextGroups, extraRules = nextRules)
                if (addingNewGroup || focusedGroupName == editingGroup?.name) {
                    focusedGroupName = expandedSaved.name
                }
                addingNewGroup = false
                editingGroup = null
            }
        )
    }

    if (showRulesDialog) {
        val ruleTargetChoices = remember(selectedGroups) {
            (selectedGroups.map { it.name } + BUILTIN_LIST).distinct()
        }
        WorkbenchRulesDialog(
            templates = uiState.templates,
            selectedTemplateId = draft.templateId,
            extraRules = draft.extraRules,
            targetChoices = ruleTargetChoices,
            onSelectTemplate = { tplId -> draft = draft.copy(templateId = tplId) },
            onUpdateRules = { nextRules -> draft = draft.copy(extraRules = nextRules) },
            onDismiss = { showRulesDialog = false }
        )
    }

    if (showImportTemplateDialog) {
        ImportSourceDialog(
            onDismiss = { showImportTemplateDialog = false },
            onImportUrl = { name, url, createOut ->
                viewModel.importFullClashUrl(url = url, name = name.ifBlank { null }, alsoCreateTemplate = true, alsoCreateOutput = createOut)
                showImportTemplateDialog = false
            },
            onImportYaml = { name, yaml, importNodes, createOut ->
                viewModel.importTemplateYaml(name = name, rawYaml = yaml, alsoImportNodes = importNodes, alsoCreateOutput = createOut)
                showImportTemplateDialog = false
            },
            onImportFile = { uri, createOut ->
                viewModel.importLocalYamlFile(uri = uri, alsoCreateOutput = createOut)
                showImportTemplateDialog = false
            }
        )
    }

    if (showQrDialog) {
        val qrUrl = viewModel.getLocalSubUrl(outputId = draft.id, activeAlias = false)
        MistModalDialog(
            onDismissRequest = { showQrDialog = false },
            containerColor = JadeSurface,
            shape = RoundedCornerShape(16.dp),
            title = {
                Text(
                    text = draft.name.ifBlank { "配置二维码" },
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = JadeInk,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            },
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WorkbenchRulesDialog(
    templates: List<ConfigTemplate>,
    selectedTemplateId: String,
    extraRules: List<RuleEntry>,
    targetChoices: List<String>,
    onSelectTemplate: (String) -> Unit,
    onUpdateRules: (List<RuleEntry>) -> Unit,
    onDismiss: () -> Unit
) {
    var addingRule by remember { mutableStateOf(false) }
    var newType by remember { mutableStateOf("DOMAIN-SUFFIX") }
    var newPayload by remember { mutableStateOf("") }
    var newTarget by remember(targetChoices) { mutableStateOf(targetChoices.firstOrNull() ?: "DIRECT") }
    var newNoResolve by remember { mutableStateOf(false) }

    val maxBodyHeight = (LocalConfiguration.current.screenHeightDp.dp * 0.56f).coerceIn(220.dp, 420.dp)

    MistModalDialog(
        onDismissRequest = onDismiss,
        containerColor = JadeSurface,
        shape = RoundedCornerShape(16.dp),
        title = { Text("分流规则", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = JadeInk) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = maxBodyHeight)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (templates.isNotEmpty()) {
                    Text("底板规则模板", fontSize = 12.sp, fontWeight = FontWeight.Medium, color = JadeMuted)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        templates.forEach { tpl ->
                            FilterChip(
                                selected = selectedTemplateId == tpl.id,
                                onClick = { onSelectTemplate(tpl.id) },
                                label = {
                                    Text(
                                        text = "${tpl.name} (${tpl.rules.size})",
                                        fontSize = 12.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.widthIn(max = 160.dp)
                                    )
                                },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = JadeTint,
                                    selectedLabelColor = JadeTintInk
                                )
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("附加规则 (${extraRules.size})", fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = JadeInk)
                    MistSecondaryButton(
                        text = if (addingRule) "收起" else "添加规则",
                        icon = if (addingRule) Icons.Outlined.Close else Icons.Outlined.Add,
                        onClick = { addingRule = !addingRule },
                        height = 30.dp,
                        contentColor = JadePrimary
                    )
                }

                if (addingRule) {
                    Surface(
                        color = JadeSoft,
                        border = BorderStroke(1.dp, JadeBorder),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                WORKBENCH_RULE_TYPES.forEach { t ->
                                    FilterChip(
                                        selected = newType == t,
                                        onClick = { newType = t },
                                        label = { Text(t, fontFamily = FontFamily.Monospace, fontSize = 10.5.sp) },
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = JadeTint,
                                            selectedLabelColor = JadeTintInk
                                        )
                                    )
                                }
                            }
                            if (!newType.equals("MATCH", ignoreCase = true)) {
                                OutlinedTextField(
                                    value = newPayload,
                                    onValueChange = { newPayload = it },
                                    label = { Text("匹配值 (如 openai.com)", fontSize = 12.sp) },
                                    singleLine = true,
                                    shape = RoundedCornerShape(8.dp),
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                            Text("目标策略", fontSize = 11.5.sp, color = JadeMuted)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                targetChoices.forEach { tgt ->
                                    FilterChip(
                                        selected = newTarget == tgt,
                                        onClick = { newTarget = tgt },
                                        label = {
                                            Text(
                                                text = tgt,
                                                fontSize = 11.5.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.widthIn(max = 160.dp)
                                            )
                                        },
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = JadeTint,
                                            selectedLabelColor = JadeTintInk
                                        )
                                    )
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.clickable { newNoResolve = !newNoResolve }
                                ) {
                                    Checkbox(checked = newNoResolve, onCheckedChange = { newNoResolve = it })
                                    Text("no-resolve", fontFamily = FontFamily.Monospace, fontSize = 12.sp, color = JadeInk)
                                }
                                MistPrimaryButton(
                                    text = "加入",
                                    enabled = newTarget.isNotBlank() && (newType.equals("MATCH", ignoreCase = true) || newPayload.isNotBlank()),
                                    onClick = {
                                        val created = RuleEntry(
                                            id = "$CUSTOM_RULE_ID_PREFIX${newShortId()}",
                                            type = newType.trim(),
                                            payload = if (newType.equals("MATCH", ignoreCase = true)) "" else newPayload.trim(),
                                            target = newTarget.trim(),
                                            noResolve = newNoResolve,
                                            enabled = true
                                        )
                                        onUpdateRules(listOf(created) + extraRules)
                                        newPayload = ""
                                        newNoResolve = false
                                        addingRule = false
                                    },
                                    height = 34.dp
                                )
                            }
                        }
                    }
                }

                if (extraRules.isEmpty()) {
                    Text("暂无附加规则", fontSize = 12.5.sp, color = JadeMuted)
                } else {
                    extraRules.forEachIndexed { idx, rule ->
                        Surface(
                            color = JadeSoft,
                            border = BorderStroke(1.dp, JadeBorder),
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 8.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = if (rule.payload.isNotBlank()) "${rule.type}, ${rule.payload}" else rule.type,
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 11.5.sp,
                                        color = JadeInk,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "-> ${rule.target}",
                                        fontSize = 11.sp,
                                        color = JadeTintInk,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                IconButton(
                                    enabled = idx > 0,
                                    onClick = {
                                        val list = extraRules.toMutableList()
                                        val moved = list.removeAt(idx)
                                        list.add(idx - 1, moved)
                                        onUpdateRules(list)
                                    },
                                    modifier = Modifier.size(26.dp)
                                ) {
                                    Icon(Icons.Outlined.ArrowUpward, null, Modifier.size(14.dp), tint = JadeMuted)
                                }
                                IconButton(
                                    enabled = idx < extraRules.lastIndex,
                                    onClick = {
                                        val list = extraRules.toMutableList()
                                        val moved = list.removeAt(idx)
                                        list.add(idx + 1, moved)
                                        onUpdateRules(list)
                                    },
                                    modifier = Modifier.size(26.dp)
                                ) {
                                    Icon(Icons.Outlined.ArrowDownward, null, Modifier.size(14.dp), tint = JadeMuted)
                                }
                                IconButton(
                                    onClick = { onUpdateRules(extraRules.filterNot { it.id == rule.id }) },
                                    modifier = Modifier.size(26.dp)
                                ) {
                                    Icon(Icons.Outlined.DeleteOutline, null, Modifier.size(14.dp), tint = JadeRoseInk)
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("完成", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = JadePrimary)
            }
        }
    )
}
