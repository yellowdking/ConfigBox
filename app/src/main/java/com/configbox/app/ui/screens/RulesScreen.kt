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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.DoneAll
import androidx.compose.material.icons.outlined.MergeType
import androidx.compose.material.icons.outlined.Search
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
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.configbox.app.engine.YamlCodec
import com.configbox.app.model.RuleEntry
import com.configbox.app.ui.ConfigBoxUiState
import com.configbox.app.ui.ConfigBoxViewModel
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
import kotlinx.coroutines.delay

private val COMMON_RULE_TYPES = listOf(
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

private val BUILTIN_RULE_TARGETS = setOf(
    "DIRECT",
    "REJECT",
    "REJECT-DROP",
    "PASS",
    "COMPATIBLE"
)

@Composable
fun RulesScreen(
    uiState: ConfigBoxUiState,
    viewModel: ConfigBoxViewModel
) {
    val active = uiState.activeProfile
    val activeId = active?.meta?.id
    val rules = active?.rules.orEmpty()
    val proxyGroups = active?.proxyGroups.orEmpty()
    val proxies = active?.proxies.orEmpty()

    var searchQuery by remember { mutableStateOf("") }
    var debouncedQuery by remember { mutableStateOf("") }
    var editingRule by remember { mutableStateOf<RuleEntry?>(null) }
    var isAddingNew by remember { mutableStateOf(false) }
    var showMixinDialog by remember { mutableStateOf(false) }
    var batchMode by remember { mutableStateOf(false) }
    var selectedRuleIds by remember { mutableStateOf(setOf<String>()) }
    var showBatchRetargetDialog by remember { mutableStateOf(false) }
    var showBatchDeleteConfirm by remember { mutableStateOf(false) }

    LaunchedEffect(activeId) {
        batchMode = false
        selectedRuleIds = emptySet()
    }

    LaunchedEffect(searchQuery) {
        if (searchQuery.isBlank()) {
            debouncedQuery = ""
        } else {
            delay(180)
            debouncedQuery = searchQuery
        }
    }

    val donorProfiles = remember(uiState.allProfiles, activeId) {
        uiState.allProfiles.filter { it.meta.id != activeId && it.rules.isNotEmpty() }
    }

    val availableTargets = remember(proxyGroups) {
        (proxyGroups.map { it.name } + listOf("DIRECT", "REJECT")).distinct()
    }

    val enabledGroupNames = remember(proxyGroups) {
        proxyGroups.filter { it.enabled }.map { it.name }.toSet()
    }
    val disabledGroupNames = remember(proxyGroups) {
        proxyGroups.filter { !it.enabled }.map { it.name }.toSet()
    }
    val validNodeNames = remember(proxies) {
        proxies.map { it.name }.toSet()
    }

    val ruleProviderNames = remember(active?.ruleProvidersYaml) {
        val raw = active?.ruleProvidersYaml.orEmpty()
        if (raw.isBlank()) {
            emptyList()
        } else {
            runCatching { YamlCodec.parseMap(raw).keys.toList() }.getOrDefault(emptyList())
        }
    }
    val ruleProviderSet = remember(ruleProviderNames) { ruleProviderNames.toSet() }

    val enabledCount = remember(rules) { rules.count { it.enabled } }

    val truncatedRuleIds = remember(rules) {
        val firstMatchIdx = rules.indexOfFirst { it.enabled && it.type.equals("MATCH", ignoreCase = true) }
        if (firstMatchIdx < 0) emptySet() else rules.drop(firstMatchIdx + 1).map { it.id }.toSet()
    }

    val filteredRules = remember(rules, debouncedQuery) {
        val q = debouncedQuery.trim()
        if (q.isEmpty()) {
            rules
        } else {
            rules.filter { rule ->
                rule.payload.contains(q, ignoreCase = true) ||
                    rule.target.contains(q, ignoreCase = true) ||
                    rule.type.contains(q, ignoreCase = true)
            }
        }
    }

    val isFiltered = debouncedQuery.isNotBlank()

    Box(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
            Surface(color = GlassCardFill) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text("搜索域名、IP、规则类型或目标...", fontSize = 13.sp) },
                    leadingIcon = { Icon(Icons.Outlined.Search, null, Modifier.size(18.dp)) },
                    trailingIcon = {
                        if (searchQuery.isNotEmpty()) {
                            IconButton(onClick = { searchQuery = "" }) {
                                Icon(Icons.Outlined.Close, contentDescription = "清除搜索", modifier = Modifier.size(18.dp))
                            }
                        }
                    },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp)
                )
            }

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    top = 12.dp,
                    bottom = if (batchMode && selectedRuleIds.isNotEmpty()) 112.dp else 84.dp
                ),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                item(key = "rules_header") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = buildString {
                                append("共 ${rules.size} 条规则（启用 $enabledCount 条）")
                                if (isFiltered) append(" · 匹配 ${filteredRules.size} 条")
                            },
                            style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier.weight(1f)
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (rules.isNotEmpty()) {
                                FilterChip(
                                    selected = batchMode,
                                    onClick = {
                                        batchMode = !batchMode
                                        if (!batchMode) selectedRuleIds = emptySet()
                                    },
                                    leadingIcon = { Icon(Icons.Outlined.DoneAll, null, Modifier.size(14.dp)) },
                                    label = { Text(if (batchMode) "退出多选" else "多选", fontSize = 12.sp) }
                                )
                            }
                            if (donorProfiles.isNotEmpty()) {
                                OutlinedButton(
                                    onClick = { showMixinDialog = true },
                                    border = BorderStroke(1.dp, BorderGray),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                                ) {
                                    Icon(Icons.Outlined.MergeType, null, Modifier.size(15.dp), tint = SkyAccent)
                                    Spacer(Modifier.width(4.dp))
                                    Text("从配置池混入", fontSize = 12.sp, color = SlateInk)
                                }
                            }
                        }
                    }
                }

                if (batchMode && filteredRules.isNotEmpty()) {
                    item(key = "rules_batch_select_row") {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "已选 ${selectedRuleIds.size} 条",
                                fontSize = 12.sp,
                                color = SlateMuted
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                TextButton(
                                    onClick = { selectedRuleIds = selectedRuleIds + filteredRules.map { it.id } },
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                                ) {
                                    Text("全选当前", fontSize = 12.sp)
                                }
                                if (selectedRuleIds.isNotEmpty()) {
                                    TextButton(
                                        onClick = { selectedRuleIds = emptySet() },
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                                    ) {
                                        Text("清空", fontSize = 12.sp, color = RoseDanger)
                                    }
                                }
                            }
                        }
                    }
                }

                if (rules.isEmpty()) {
                    item(key = "rules_empty") {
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
                                Text("暂无分流规则", style = MaterialTheme.typography.titleMedium)
                                Button(
                                    onClick = {
                                        isAddingNew = true
                                        editingRule = RuleEntry(
                                            type = "DOMAIN-SUFFIX",
                                            payload = "",
                                            target = availableTargets.firstOrNull() ?: "DIRECT"
                                        )
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = SkyAccent)
                                ) {
                                    Icon(Icons.Outlined.Add, null, Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("添加规则", fontSize = 12.sp)
                                }
                            }
                        }
                    }
                } else if (filteredRules.isEmpty()) {
                    item(key = "rules_no_match") {
                        Surface(
                            color = GlassCardFill,
                            border = BorderStroke(1.dp, BorderGray),
                            shape = MaterialTheme.shapes.medium,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "无匹配规则",
                                modifier = Modifier.padding(24.dp),
                                fontSize = 13.sp,
                                color = SlateMuted
                            )
                        }
                    }
                } else {
                    items(filteredRules, key = { it.id }) { rule ->
                        val isTargetDisabled = rule.target in disabledGroupNames
                        val isTargetMissing = !isTargetDisabled &&
                            rule.target.isNotBlank() &&
                            rule.target !in enabledGroupNames &&
                            rule.target !in validNodeNames &&
                            rule.target.uppercase() !in BUILTIN_RULE_TARGETS
                        val isTruncated = rule.id in truncatedRuleIds
                        val isUndefinedRuleSet = rule.type.equals("RULE-SET", ignoreCase = true) &&
                            rule.payload.isNotBlank() &&
                            ruleProviderSet.isNotEmpty() &&
                            rule.payload !in ruleProviderSet
                        val isSelected = rule.id in selectedRuleIds

                        RuleCard(
                            rule = rule,
                            batchMode = batchMode,
                            isSelected = isSelected,
                            canReorder = !isFiltered && !batchMode,
                            isTargetDisabled = isTargetDisabled,
                            isTargetMissing = isTargetMissing,
                            isTruncated = isTruncated,
                            isUndefinedRuleSet = isUndefinedRuleSet,
                            onClick = {
                                if (batchMode) {
                                    selectedRuleIds = if (isSelected) selectedRuleIds - rule.id else selectedRuleIds + rule.id
                                } else {
                                    isAddingNew = false
                                    editingRule = rule
                                }
                            },
                            onToggle = { viewModel.toggleRule(rule.id) },
                            onMoveUp = { viewModel.moveRule(rule.id, -1) },
                            onMoveDown = { viewModel.moveRule(rule.id, 1) },
                            onDelete = { viewModel.deleteRule(rule.id) }
                        )
                    }
                }
            }
        }

        if (batchMode && selectedRuleIds.isNotEmpty()) {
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
                            text = "已选 ${selectedRuleIds.size} 条规则",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = SlateInk
                        )
                        TextButton(
                            onClick = {
                                batchMode = false
                                selectedRuleIds = emptySet()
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
                                viewModel.batchToggleRules(selectedRuleIds, true)
                                selectedRuleIds = emptySet()
                            },
                            border = BorderStroke(1.dp, EmeraldActive),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                        ) {
                            Text("启用", fontSize = 12.sp, color = EmeraldActive)
                        }
                        OutlinedButton(
                            onClick = {
                                viewModel.batchToggleRules(selectedRuleIds, false)
                                selectedRuleIds = emptySet()
                            },
                            border = BorderStroke(1.dp, BorderGray),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                        ) {
                            Text("停用", fontSize = 12.sp, color = SlateInk)
                        }
                        OutlinedButton(
                            onClick = { showBatchRetargetDialog = true },
                            border = BorderStroke(1.dp, SkyAccent),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                        ) {
                            Text("改策略", fontSize = 12.sp, color = SkyAccent)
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
        } else {
            FloatingActionButton(
                onClick = {
                    isAddingNew = true
                    editingRule = RuleEntry(
                        type = "DOMAIN-SUFFIX",
                        payload = "",
                        target = availableTargets.firstOrNull() ?: "DIRECT"
                    )
                },
                containerColor = SkyAccent,
                contentColor = PureWhite,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(16.dp)
            ) {
                Icon(Icons.Outlined.Add, contentDescription = "添加规则")
            }
        }
    }

    if (showMixinDialog && donorProfiles.isNotEmpty()) {
        MixinFromPoolDialog(
            title = "从配置池混入规则",
            modeGroupsOnly = false,
            donorProfiles = donorProfiles,
            onDismiss = { showMixinDialog = false },
            onConfirm = { donorId, _, ruleIds, _ ->
                showMixinDialog = false
                viewModel.mixinFromDonorProfile(
                    donorProfileId = donorId,
                    selectedGroupNames = emptySet(),
                    selectedRuleIds = ruleIds,
                    autoPopulateWithCurrentNodes = false
                )
            }
        )
    }

    if (showBatchRetargetDialog && selectedRuleIds.isNotEmpty()) {
        BatchRetargetDialog(
            count = selectedRuleIds.size,
            availableTargets = availableTargets,
            onDismiss = { showBatchRetargetDialog = false },
            onConfirm = { newTarget ->
                showBatchRetargetDialog = false
                viewModel.batchRetargetRules(selectedRuleIds, newTarget)
                selectedRuleIds = emptySet()
            }
        )
    }

    if (showBatchDeleteConfirm && selectedRuleIds.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { showBatchDeleteConfirm = false },
            containerColor = androidx.compose.ui.graphics.Color(0xF2F6FBFF),
            title = { Text("批量删除规则") },
            text = {
                Text("确定删除已选的 ${selectedRuleIds.size} 条规则？", fontSize = 13.sp, color = SlateInk)
            },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = RoseDanger),
                    onClick = {
                        showBatchDeleteConfirm = false
                        viewModel.batchDeleteRules(selectedRuleIds)
                        selectedRuleIds = emptySet()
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

    editingRule?.let { rule ->
        RuleEditDialog(
            initial = rule,
            isNew = isAddingNew,
            availableTargets = availableTargets,
            ruleProviderNames = ruleProviderNames,
            onDismiss = { editingRule = null },
            onSave = { saved ->
                editingRule = null
                if (isAddingNew) viewModel.addRule(saved) else viewModel.updateRule(saved)
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RuleCard(
    rule: RuleEntry,
    batchMode: Boolean,
    isSelected: Boolean,
    canReorder: Boolean,
    isTargetDisabled: Boolean,
    isTargetMissing: Boolean,
    isTruncated: Boolean,
    isUndefinedRuleSet: Boolean,
    onClick: () -> Unit,
    onToggle: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onDelete: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() },
        colors = CardDefaults.cardColors(
            containerColor = when {
                isSelected -> SkyAccent.copy(alpha = 0.14f)
                rule.enabled -> GlassCardFill
                else -> GlassCardMutedFill
            }
        ),
        border = BorderStroke(if (isSelected) 1.5.dp else 1.dp, if (isSelected) SkyAccent else BorderGray),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (batchMode) {
                Checkbox(
                    checked = isSelected,
                    onCheckedChange = { onClick() },
                    colors = CheckboxDefaults.colors(checkedColor = SkyAccent),
                    modifier = Modifier.size(32.dp)
                )
                Spacer(Modifier.width(4.dp))
            }
            Column(modifier = Modifier.weight(1f)) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    RuleBadge(rule.type, SkyAccent, monospace = true)
                    RuleBadge("→ ${rule.target}", EmeraldActive, monospace = false)
                    if (isTargetDisabled) {
                        RuleBadge("目标已停用", AmberBadge, monospace = false)
                    } else if (isTargetMissing) {
                        RuleBadge("目标缺失", RoseDanger, monospace = false)
                    }
                    if (isTruncated) {
                        RuleBadge("已截断", AmberBadge, monospace = false)
                    }
                    if (isUndefinedRuleSet) {
                        RuleBadge("未定义", AmberBadge, monospace = false)
                    }
                }
                if (rule.payload.isNotBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = rule.payload + if (rule.noResolve) "  [no-resolve]" else "",
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.sp,
                        color = SlateMuted,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (!batchMode) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (canReorder) {
                            IconButton(onClick = onMoveUp, modifier = Modifier.size(32.dp)) {
                                Icon(Icons.Outlined.ArrowUpward, contentDescription = "上移", modifier = Modifier.size(16.dp))
                            }
                            IconButton(onClick = onMoveDown, modifier = Modifier.size(32.dp)) {
                                Icon(Icons.Outlined.ArrowDownward, contentDescription = "下移", modifier = Modifier.size(16.dp))
                            }
                        }
                        IconButton(onClick = onDelete, modifier = Modifier.size(32.dp)) {
                            Icon(Icons.Outlined.DeleteOutline, contentDescription = "删除", tint = RoseDanger, modifier = Modifier.size(16.dp))
                        }
                    }
                }
            }
            if (!batchMode) {
                Spacer(Modifier.width(6.dp))
                Switch(checked = rule.enabled, onCheckedChange = { onToggle() })
            }
        }
    }
}

@Composable
private fun RuleBadge(text: String, color: Color, monospace: Boolean) {
    Surface(
        color = color.copy(alpha = 0.1f),
        shape = MaterialTheme.shapes.extraSmall
    ) {
        Text(
            text = text,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
            fontFamily = if (monospace) FontFamily.Monospace else FontFamily.SansSerif,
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
private fun BatchRetargetDialog(
    count: Int,
    availableTargets: List<String>,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var target by remember { mutableStateOf(availableTargets.firstOrNull() ?: "DIRECT") }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = androidx.compose.ui.graphics.Color(0xF2F6FBFF),
        title = { Text("批量修改目标策略 ($count 条)") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (availableTargets.isNotEmpty()) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        availableTargets.forEach { candidate ->
                            FilterChip(
                                selected = target == candidate,
                                onClick = { target = candidate },
                                label = { Text(candidate, fontSize = 12.sp) }
                            )
                        }
                    }
                }
                OutlinedTextField(
                    value = target,
                    onValueChange = { target = it },
                    label = { Text("目标策略名") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                colors = ButtonDefaults.buttonColors(containerColor = SkyAccent),
                enabled = target.isNotBlank(),
                onClick = { onConfirm(target.trim()) }
            ) {
                Text("确认修改")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RuleEditDialog(
    initial: RuleEntry,
    isNew: Boolean,
    availableTargets: List<String>,
    ruleProviderNames: List<String>,
    onDismiss: () -> Unit,
    onSave: (RuleEntry) -> Unit
) {
    var type by remember { mutableStateOf(initial.type) }
    var payload by remember { mutableStateOf(initial.payload) }
    var target by remember { mutableStateOf(initial.target) }
    var noResolve by remember { mutableStateOf(initial.noResolve) }

    val isMatch = type.equals("MATCH", ignoreCase = true)
    val isRuleSet = type.equals("RULE-SET", ignoreCase = true)
    val unknownProvider = isRuleSet &&
        ruleProviderNames.isNotEmpty() &&
        payload.isNotBlank() &&
        payload.trim() !in ruleProviderNames

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = androidx.compose.ui.graphics.Color(0xF2F6FBFF),
        title = { Text(if (isNew) "添加规则" else "编辑规则") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("规则类型", style = MaterialTheme.typography.labelMedium)
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    COMMON_RULE_TYPES.forEach { ruleType ->
                        FilterChip(
                            selected = type.equals(ruleType, ignoreCase = true),
                            onClick = { type = ruleType },
                            label = { Text(ruleType, fontSize = 12.sp) }
                        )
                    }
                }
                if (!isMatch) {
                    OutlinedTextField(
                        value = payload,
                        onValueChange = { payload = it },
                        label = { Text("匹配内容") },
                        placeholder = { Text("openai.com / 192.168.0.0/16 / CN", fontSize = 12.sp) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (isRuleSet && ruleProviderNames.isNotEmpty()) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text("规则集", style = MaterialTheme.typography.labelMedium)
                            if (unknownProvider) {
                                RuleBadge("未定义", AmberBadge, monospace = false)
                            }
                        }
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            ruleProviderNames.forEach { providerName ->
                                FilterChip(
                                    selected = payload.trim() == providerName,
                                    onClick = { payload = providerName },
                                    label = { Text(providerName, fontSize = 12.sp) }
                                )
                            }
                        }
                    }
                }
                Text("目标策略", style = MaterialTheme.typography.labelMedium)
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    availableTargets.forEach { candidate ->
                        FilterChip(
                            selected = target == candidate,
                            onClick = { target = candidate },
                            label = { Text(candidate, fontSize = 12.sp) }
                        )
                    }
                }
                OutlinedTextField(
                    value = target,
                    onValueChange = { target = it },
                    label = { Text("目标策略名") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (!isMatch) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("附加 no-resolve", fontSize = 13.sp)
                        Switch(checked = noResolve, onCheckedChange = { noResolve = it })
                    }
                }
            }
        },
        confirmButton = {
            Button(
                colors = ButtonDefaults.buttonColors(containerColor = SkyAccent),
                onClick = {
                    onSave(
                        initial.copy(
                            type = type.trim(),
                            payload = if (isMatch) "" else payload.trim(),
                            target = target.trim(),
                            noResolve = if (isMatch) false else noResolve
                        )
                    )
                },
                enabled = target.isNotBlank() && (isMatch || payload.isNotBlank())
            ) {
                Text("保存")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}
