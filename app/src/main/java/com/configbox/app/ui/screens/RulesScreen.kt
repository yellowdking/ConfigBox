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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.DoneAll
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.configbox.app.model.RuleEntry
import com.configbox.app.ui.ConfigBoxUiState
import com.configbox.app.ui.ConfigBoxViewModel
import com.configbox.app.ui.theme.JadeBorder
import com.configbox.app.ui.theme.JadeIceBg
import com.configbox.app.ui.theme.JadeIceBorder
import com.configbox.app.ui.theme.JadeIceInk
import com.configbox.app.ui.theme.JadeInk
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
    "COMPATIBLE",
    "GLOBAL"
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RulesScreen(
    uiState: ConfigBoxUiState,
    viewModel: ConfigBoxViewModel,
    initialTemplateId: String? = null
) {
    val templates = uiState.templates
    var selectedTplId by remember { mutableStateOf(initialTemplateId ?: templates.firstOrNull()?.id.orEmpty()) }

    LaunchedEffect(initialTemplateId) {
        if (!initialTemplateId.isNullOrBlank()) {
            selectedTplId = initialTemplateId
        }
    }

    val currentTpl = remember(templates, selectedTplId) {
        templates.firstOrNull { it.id == selectedTplId } ?: templates.firstOrNull()
    }
    val rules = currentTpl?.rules.orEmpty()
    val groups = currentTpl?.proxyGroups.orEmpty()

    var searchQuery by remember { mutableStateOf("") }
    var onlyBrokenTargets by remember { mutableStateOf(false) }
    var batchMode by remember { mutableStateOf(false) }
    var selectedRuleIds by remember { mutableStateOf(setOf<String>()) }
    var editingRule by remember { mutableStateOf<RuleEntry?>(null) }
    var addingNew by remember { mutableStateOf(false) }
    var showBatchRetargetDialog by remember { mutableStateOf(false) }

    LaunchedEffect(currentTpl?.id) {
        batchMode = false
        selectedRuleIds = emptySet()
    }

    val validTargets = remember(groups, uiState.nodes) {
        groups.filter { it.enabled }.mapTo(HashSet()) { it.name }.apply {
            addAll(BUILTIN_RULE_TARGETS)
            uiState.nodes.forEach { add(it.name) }
        }
    }

    val targetChoices = remember(groups) {
        (groups.map { it.name } + listOf("DIRECT", "REJECT")).distinct()
    }

    val filteredRules = remember(rules, searchQuery, onlyBrokenTargets, validTargets) {
        val q = searchQuery.trim()
        rules.filter { r ->
            val matchQuery = q.isEmpty() ||
                r.payload.contains(q, ignoreCase = true) ||
                r.target.contains(q, ignoreCase = true) ||
                r.type.contains(q, ignoreCase = true)
            val isBroken = !r.type.equals("SUB-RULE", ignoreCase = true) &&
                r.target.isNotBlank() &&
                r.target.trim() !in validTargets
            matchQuery && (!onlyBrokenTargets || isBroken)
        }
    }

    val canReorder = searchQuery.isBlank() && !onlyBrokenTargets && !batchMode

    Box(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
            Surface(color = JadeSurface, border = BorderStroke(1.dp, JadeBorder)) {
                Column(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        placeholder = { Text("搜索域名、类型或目标...", fontSize = 13.sp) },
                        leadingIcon = { Icon(Icons.Outlined.Search, null, Modifier.size(18.dp)) },
                        trailingIcon = {
                            if (searchQuery.isNotEmpty()) {
                                IconButton(onClick = { searchQuery = "" }) {
                                    Icon(Icons.Outlined.Close, null, Modifier.size(17.dp))
                                }
                            }
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    )

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        templates.forEach { tpl ->
                            FilterChip(
                                selected = currentTpl?.id == tpl.id,
                                onClick = { selectedTplId = tpl.id },
                                label = { Text("${tpl.name} (${tpl.rules.size})", fontSize = 12.sp) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = JadeTint,
                                    selectedLabelColor = JadeTintInk
                                )
                            )
                        }
                        FilterChip(
                            selected = onlyBrokenTargets,
                            onClick = { onlyBrokenTargets = !onlyBrokenTargets },
                            label = { Text("仅失效目标", fontSize = 12.sp) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = JadeRoseBg,
                                selectedLabelColor = JadeRoseInk
                            )
                        )
                        FilterChip(
                            selected = batchMode,
                            onClick = {
                                batchMode = !batchMode
                                if (!batchMode) selectedRuleIds = emptySet()
                            },
                            leadingIcon = { Icon(Icons.Outlined.DoneAll, null, Modifier.size(14.dp)) },
                            label = { Text(if (batchMode) "退出多选" else "多选", fontSize = 12.sp) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = JadeTint,
                                selectedLabelColor = JadeTintInk
                            )
                        )
                    }
                }
            }

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = 14.dp,
                    end = 14.dp,
                    top = 12.dp,
                    bottom = if (batchMode && selectedRuleIds.isNotEmpty()) 112.dp else 84.dp
                ),
                verticalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                itemsIndexed(filteredRules, key = { _, r -> r.id }) { idx, rule ->
                    val checked = rule.id in selectedRuleIds
                    val isBroken = !rule.type.equals("SUB-RULE", ignoreCase = true) &&
                        rule.target.isNotBlank() &&
                        rule.target.trim() !in validTargets

                    Surface(
                        color = if (rule.enabled) JadeSurface else JadeSoft,
                        border = BorderStroke(
                            1.dp,
                            if (checked) JadeTintBorder else if (isBroken) JadeRoseBorder else JadeBorder
                        ),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                if (batchMode) {
                                    selectedRuleIds = if (checked) selectedRuleIds - rule.id else selectedRuleIds + rule.id
                                } else {
                                    addingNew = false
                                    editingRule = rule
                                }
                            }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (batchMode) {
                                Checkbox(
                                    checked = checked,
                                    onCheckedChange = { ch ->
                                        selectedRuleIds = if (ch) selectedRuleIds + rule.id else selectedRuleIds - rule.id
                                    }
                                )
                            }
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Surface(
                                        color = JadeIceBg,
                                        border = BorderStroke(1.dp, JadeIceBorder),
                                        shape = RoundedCornerShape(5.dp)
                                    ) {
                                        Text(
                                            text = rule.type,
                                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 10.5.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = JadeIceInk
                                        )
                                    }
                                    if (rule.payload.isNotBlank()) {
                                        Text(
                                            text = rule.payload,
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 12.5.sp,
                                            color = if (rule.enabled) JadeInk else JadeSubtle,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false)
                                        )
                                    }
                                }
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Surface(
                                        color = if (isBroken) JadeRoseBg else JadeTint,
                                        border = BorderStroke(1.dp, if (isBroken) JadeRoseBorder else JadeTintBorder),
                                        shape = RoundedCornerShape(5.dp)
                                    ) {
                                        Text(
                                            text = rule.target.ifBlank { "-" },
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Medium,
                                            color = if (isBroken) JadeRoseInk else JadeTintInk
                                        )
                                    }
                                    if (rule.noResolve) {
                                        Text("no-resolve", fontFamily = FontFamily.Monospace, fontSize = 10.5.sp, color = JadeMuted)
                                    }
                                }
                            }

                            if (canReorder && currentTpl != null) {
                                IconButton(
                                    enabled = idx > 0,
                                    onClick = {
                                        val list = currentTpl.rules.toMutableList()
                                        val moved = list.removeAt(idx)
                                        list.add(idx - 1, moved)
                                        viewModel.saveTemplate(currentTpl.copy(rules = list), toastMsg = null)
                                    },
                                    modifier = Modifier.size(28.dp)
                                ) {
                                    Icon(Icons.Outlined.ArrowUpward, null, Modifier.size(14.dp), tint = JadeMuted)
                                }
                                IconButton(
                                    enabled = idx < filteredRules.lastIndex,
                                    onClick = {
                                        val list = currentTpl.rules.toMutableList()
                                        val moved = list.removeAt(idx)
                                        list.add(idx + 1, moved)
                                        viewModel.saveTemplate(currentTpl.copy(rules = list), toastMsg = null)
                                    },
                                    modifier = Modifier.size(28.dp)
                                ) {
                                    Icon(Icons.Outlined.ArrowDownward, null, Modifier.size(14.dp), tint = JadeMuted)
                                }
                            }

                            Switch(
                                checked = rule.enabled,
                                onCheckedChange = {
                                    val tpl = currentTpl ?: return@Switch
                                    val next = tpl.rules.map { if (it.id == rule.id) it.copy(enabled = !it.enabled) else it }
                                    viewModel.saveTemplate(tpl.copy(rules = next), toastMsg = null)
                                }
                            )
                        }
                    }
                }
            }
        }

        if (batchMode && selectedRuleIds.isNotEmpty() && currentTpl != null) {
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
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("已选 ${selectedRuleIds.size}", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = JadeInk, modifier = Modifier.weight(1f))
                    OutlinedButton(
                        onClick = { showBatchRetargetDialog = true },
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.dp, JadeBorder)
                    ) {
                        Text("修改目标", fontSize = 12.sp, color = JadeInk)
                    }
                    OutlinedButton(
                        onClick = {
                            val next = currentTpl.rules.filterNot { it.id in selectedRuleIds }
                            viewModel.saveTemplate(currentTpl.copy(rules = next), toastMsg = "已删除 ${selectedRuleIds.size} 条规则")
                            selectedRuleIds = emptySet()
                            batchMode = false
                        },
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.dp, JadeRoseBorder)
                    ) {
                        Icon(Icons.Outlined.DeleteOutline, null, Modifier.size(14.dp), tint = JadeRoseInk)
                        Spacer(Modifier.width(3.dp))
                        Text("删除", fontSize = 12.sp, color = JadeRoseInk)
                    }
                }
            }
        } else if (currentTpl != null) {
            FloatingActionButton(
                onClick = {
                    addingNew = true
                    editingRule = RuleEntry(
                        type = "DOMAIN-SUFFIX",
                        payload = "",
                        target = targetChoices.firstOrNull() ?: "DIRECT"
                    )
                },
                containerColor = JadePrimary,
                contentColor = PureWhite,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(16.dp)
            ) {
                Icon(Icons.Outlined.Add, contentDescription = "添加规则")
            }
        }
    }

    editingRule?.let { rule ->
        val tpl = currentTpl ?: return@let
        RuleEditDialog(
            isNew = addingNew,
            initial = rule,
            targetChoices = targetChoices,
            onDismiss = { editingRule = null },
            onSave = { saved ->
                val next = if (addingNew) {
                    listOf(saved) + tpl.rules
                } else {
                    tpl.rules.map { if (it.id == saved.id) saved else it }
                }
                viewModel.saveTemplate(tpl.copy(rules = next), toastMsg = "规则已保存")
                editingRule = null
            },
            onDelete = if (addingNew) null else {
                {
                    val next = tpl.rules.filterNot { it.id == rule.id }
                    viewModel.saveTemplate(tpl.copy(rules = next), toastMsg = "已删除规则")
                    editingRule = null
                }
            }
        )
    }

    if (showBatchRetargetDialog && currentTpl != null) {
        var newTarget by remember { mutableStateOf(targetChoices.firstOrNull() ?: "DIRECT") }
        AlertDialog(
            onDismissRequest = { showBatchRetargetDialog = false },
            containerColor = JadeSurface,
            shape = RoundedCornerShape(16.dp),
            title = { Text("修改规则目标", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = JadeInk) },
            text = {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    targetChoices.forEach { t ->
                        FilterChip(
                            selected = newTarget == t,
                            onClick = { newTarget = t },
                            label = { Text(t, fontSize = 12.sp) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = JadeTint,
                                selectedLabelColor = JadeTintInk
                            )
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val next = currentTpl.rules.map { if (it.id in selectedRuleIds) it.copy(target = newTarget) else it }
                        viewModel.saveTemplate(currentTpl.copy(rules = next), toastMsg = "已修改目标")
                        showBatchRetargetDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = JadePrimary, contentColor = PureWhite),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text("应用", fontSize = 13.sp)
                }
            },
            dismissButton = {
                TextButton(onClick = { showBatchRetargetDialog = false }) {
                    Text("取消", fontSize = 13.sp, color = JadeMuted)
                }
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RuleEditDialog(
    isNew: Boolean,
    initial: RuleEntry,
    targetChoices: List<String>,
    onDismiss: () -> Unit,
    onSave: (RuleEntry) -> Unit,
    onDelete: (() -> Unit)?
) {
    var type by remember { mutableStateOf(initial.type) }
    var payload by remember { mutableStateOf(initial.payload) }
    var target by remember { mutableStateOf(initial.target) }
    var noResolve by remember { mutableStateOf(initial.noResolve) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = JadeSurface,
        shape = RoundedCornerShape(16.dp),
        title = { Text(if (isNew) "添加规则" else "编辑规则", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = JadeInk) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    COMMON_RULE_TYPES.forEach { t ->
                        FilterChip(
                            selected = type.equals(t, ignoreCase = true),
                            onClick = { type = t },
                            label = { Text(t, fontFamily = FontFamily.Monospace, fontSize = 11.sp) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = JadeTint,
                                selectedLabelColor = JadeTintInk
                            )
                        )
                    }
                }
                if (!type.equals("MATCH", ignoreCase = true)) {
                    OutlinedTextField(
                        value = payload,
                        onValueChange = { payload = it },
                        label = { Text("匹配值 (如 openai.com / CN)", fontSize = 12.sp) },
                        singleLine = true,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                OutlinedTextField(
                    value = target,
                    onValueChange = { target = it },
                    label = { Text("策略目标", fontSize = 12.sp) },
                    singleLine = true,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    targetChoices.forEach { cand ->
                        FilterChip(
                            selected = target == cand,
                            onClick = { target = cand },
                            label = { Text(cand, fontSize = 11.5.sp) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = JadeTint,
                                selectedLabelColor = JadeTintInk
                            )
                        )
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.clickable { noResolve = !noResolve }
                ) {
                    Checkbox(checked = noResolve, onCheckedChange = { noResolve = it })
                    Text("no-resolve", fontFamily = FontFamily.Monospace, fontSize = 12.5.sp, color = JadeInk)
                }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (onDelete != null) {
                    TextButton(onClick = onDelete) {
                        Text("删除", fontSize = 13.sp, color = JadeRoseInk)
                    }
                }
                Button(
                    enabled = target.isNotBlank() && (type.equals("MATCH", ignoreCase = true) || payload.isNotBlank()),
                    onClick = {
                        onSave(
                            initial.copy(
                                type = type.trim(),
                                payload = if (type.equals("MATCH", ignoreCase = true)) "" else payload.trim(),
                                target = target.trim(),
                                noResolve = noResolve
                            )
                        )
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
