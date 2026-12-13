package com.configbox.app.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Rule
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import com.configbox.app.model.ConfigTemplate
import com.configbox.app.model.ProxyGroupEntry
import com.configbox.app.ui.ConfigBoxUiState
import com.configbox.app.ui.ConfigBoxViewModel
import com.configbox.app.ui.theme.JadeAmberBg
import com.configbox.app.ui.theme.JadeAmberBorder
import com.configbox.app.ui.theme.JadeAmberInk
import com.configbox.app.ui.theme.JadeBorder
import com.configbox.app.ui.theme.JadeIceBg
import com.configbox.app.ui.theme.JadeIceBorder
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

private data class PoolGroupEntry(
    val key: String,
    val template: ConfigTemplate,
    val group: ProxyGroupEntry,
    val indexInTemplate: Int,
    val ruleCount: Int
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun GroupPoolScreen(
    uiState: ConfigBoxUiState,
    viewModel: ConfigBoxViewModel,
    onOpenRulesForTemplate: (String) -> Unit
) {
    val templates = uiState.templates
    var sourceFilter by remember { mutableStateOf("ALL") }
    var searchQuery by remember { mutableStateOf("") }
    var presetMenuExpanded by remember { mutableStateOf(false) }
    var showImportDialog by remember { mutableStateOf(false) }
    var editingPair by remember { mutableStateOf<Pair<ConfigTemplate, ProxyGroupEntry?>?>(null) }
    var deletingPair by remember { mutableStateOf<Pair<ConfigTemplate, ProxyGroupEntry>?>(null) }
    var showSourceSettings by remember { mutableStateOf(false) }

    val activeSourceTemplate = remember(templates, sourceFilter) {
        if (sourceFilter == "ALL") templates.firstOrNull()
        else templates.firstOrNull { it.id == sourceFilter } ?: templates.firstOrNull()
    }

    val totalGroups = remember(templates) { templates.sumOf { it.proxyGroups.size } }

    val poolItems = remember(templates, sourceFilter, searchQuery) {
        val q = searchQuery.trim()
        buildList {
            for (tpl in templates) {
                if (sourceFilter != "ALL" && tpl.id != sourceFilter) continue
                tpl.proxyGroups.forEachIndexed { idx, group ->
                    if (q.isEmpty() ||
                        group.name.contains(q, ignoreCase = true) ||
                        group.type.contains(q, ignoreCase = true) ||
                        tpl.name.contains(q, ignoreCase = true)
                    ) {
                        val ruleCnt = tpl.rules.count { it.enabled && it.target == group.name }
                        add(
                            PoolGroupEntry(
                                key = "${tpl.id}::${group.id}",
                                template = tpl,
                                group = group,
                                indexInTemplate = idx,
                                ruleCount = ruleCnt
                            )
                        )
                    }
                }
            }
        }
    }

    val canReorder = sourceFilter != "ALL" && activeSourceTemplate != null && searchQuery.isBlank()

    Box(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Top bar: search + source chips + actions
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
                        OutlinedTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            placeholder = { Text("搜索策略组...", fontSize = 13.sp) },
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
                            modifier = Modifier.weight(1f)
                        )

                        OutlinedButton(
                            onClick = { showImportDialog = true },
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, JadeBorder),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
                        ) {
                            Icon(Icons.Outlined.Download, null, Modifier.size(16.dp), tint = JadeInk)
                            Spacer(Modifier.width(4.dp))
                            Text("导入", fontSize = 12.5.sp, color = JadeInk)
                        }

                        Box {
                            OutlinedButton(
                                onClick = { presetMenuExpanded = true },
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, JadeBorder),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
                            ) {
                                Text("预设", fontSize = 12.5.sp, color = JadeInk)
                            }
                            DropdownMenu(
                                expanded = presetMenuExpanded,
                                onDismissRequest = { presetMenuExpanded = false },
                                containerColor = JadeSurface
                            ) {
                                DropdownMenuItem(
                                    text = { Text("均衡分流", fontSize = 13.sp, color = JadeInk) },
                                    onClick = {
                                        presetMenuExpanded = false
                                        viewModel.createTemplateFromPreset("tpl_balanced")
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("极简分流", fontSize = 13.sp, color = JadeInk) },
                                    onClick = {
                                        presetMenuExpanded = false
                                        viewModel.createTemplateFromPreset("tpl_minimal")
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("空白来源", fontSize = 13.sp, color = JadeInk) },
                                    onClick = {
                                        presetMenuExpanded = false
                                        viewModel.createTemplateFromPreset("blank")
                                    }
                                )
                            }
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
                            selected = sourceFilter == "ALL",
                            onClick = { sourceFilter = "ALL" },
                            label = { Text("全部 ($totalGroups)", fontSize = 12.sp) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = JadeTint,
                                selectedLabelColor = JadeTintInk
                            )
                        )
                        templates.forEach { tpl ->
                            FilterChip(
                                selected = sourceFilter == tpl.id,
                                onClick = { sourceFilter = tpl.id },
                                label = { Text("${tpl.name} (${tpl.proxyGroups.size})", fontSize = 12.sp) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = JadeTint,
                                    selectedLabelColor = JadeTintInk
                                )
                            )
                        }
                        if (activeSourceTemplate != null && sourceFilter != "ALL") {
                            IconButton(
                                onClick = { showSourceSettings = true },
                                modifier = Modifier.size(32.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Settings,
                                    contentDescription = "来源设置",
                                    tint = JadeMuted,
                                    modifier = Modifier.size(17.dp)
                                )
                            }
                        }
                    }
                }
            }

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 84.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (poolItems.isEmpty()) {
                    item(key = "pool_empty") {
                        Surface(
                            color = JadeSurface,
                            border = BorderStroke(1.dp, JadeBorder),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(20.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text("暂无策略组", fontSize = 14.sp, fontWeight = FontWeight.Medium, color = JadeMuted)
                                if (activeSourceTemplate != null) {
                                    Button(
                                        onClick = { editingPair = activeSourceTemplate to null },
                                        colors = ButtonDefaults.buttonColors(containerColor = JadePrimary, contentColor = PureWhite),
                                        shape = RoundedCornerShape(10.dp)
                                    ) {
                                        Icon(Icons.Outlined.Add, null, Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("新建策略组", fontSize = 13.sp)
                                    }
                                }
                            }
                        }
                    }
                }

                items(poolItems, key = { it.key }) { item ->
                    val g = item.group
                    val tpl = item.template
                    Surface(
                        color = if (g.enabled) JadeSurface else JadeSoft,
                        border = BorderStroke(1.dp, JadeBorder),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { editingPair = tpl to g }
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 13.dp, vertical = 11.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text(
                                        text = g.name,
                                        fontSize = 14.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (g.enabled) JadeInk else JadeSubtle,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false)
                                    )
                                    Surface(
                                        color = JadeIceBg,
                                        border = BorderStroke(1.dp, JadeIceBorder),
                                        shape = RoundedCornerShape(6.dp)
                                    ) {
                                        Text(
                                            text = groupTypeLabel(g.type),
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Medium,
                                            color = JadeIceInk
                                        )
                                    }
                                }

                                Switch(
                                    checked = g.enabled,
                                    onCheckedChange = {
                                        val nextGroups = tpl.proxyGroups.map {
                                            if (it.id == g.id) it.copy(enabled = !g.enabled) else it
                                        }
                                        viewModel.saveTemplate(
                                            tpl.copy(proxyGroups = nextGroups),
                                            toastMsg = if (!g.enabled) "已启用" else "已停用"
                                        )
                                    }
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    if (sourceFilter == "ALL") {
                                        Surface(
                                            color = JadeSoft,
                                            border = BorderStroke(1.dp, JadeBorder),
                                            shape = RoundedCornerShape(6.dp)
                                        ) {
                                            Text(
                                                text = tpl.name,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                                fontSize = 11.sp,
                                                color = JadeMuted
                                            )
                                        }
                                    }
                                    if (!g.dialerProxyGroup.isNullOrBlank()) {
                                        Surface(
                                            color = JadeAmberBg,
                                            border = BorderStroke(1.dp, JadeAmberBorder),
                                            shape = RoundedCornerShape(6.dp)
                                        ) {
                                            Text(
                                                text = "中转: ${g.dialerProxyGroup}",
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                                fontSize = 11.sp,
                                                color = JadeAmberInk,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                    Surface(
                                        color = JadeTint,
                                        border = BorderStroke(1.dp, JadeTintBorder),
                                        shape = RoundedCornerShape(6.dp),
                                        modifier = Modifier.clickable { onOpenRulesForTemplate(tpl.id) }
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                                        ) {
                                            Icon(Icons.Outlined.Rule, null, Modifier.size(12.dp), tint = JadeTintInk)
                                            Text(
                                                text = "${item.ruleCount} 规则",
                                                fontSize = 11.sp,
                                                color = JadeTintInk
                                            )
                                        }
                                    }
                                }

                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    if (canReorder) {
                                        IconButton(
                                            enabled = item.indexInTemplate > 0,
                                            onClick = {
                                                val list = tpl.proxyGroups.toMutableList()
                                                val idx = item.indexInTemplate
                                                if (idx > 0) {
                                                    val moved = list.removeAt(idx)
                                                    list.add(idx - 1, moved)
                                                    viewModel.saveTemplate(tpl.copy(proxyGroups = list), toastMsg = null)
                                                }
                                            },
                                            modifier = Modifier.size(32.dp)
                                        ) {
                                            Icon(Icons.Outlined.ArrowUpward, null, Modifier.size(16.dp), tint = JadeMuted)
                                        }
                                        IconButton(
                                            enabled = item.indexInTemplate < tpl.proxyGroups.lastIndex,
                                            onClick = {
                                                val list = tpl.proxyGroups.toMutableList()
                                                val idx = item.indexInTemplate
                                                if (idx < list.lastIndex) {
                                                    val moved = list.removeAt(idx)
                                                    list.add(idx + 1, moved)
                                                    viewModel.saveTemplate(tpl.copy(proxyGroups = list), toastMsg = null)
                                                }
                                            },
                                            modifier = Modifier.size(32.dp)
                                        ) {
                                            Icon(Icons.Outlined.ArrowDownward, null, Modifier.size(16.dp), tint = JadeMuted)
                                        }
                                    }
                                    IconButton(
                                        onClick = { editingPair = tpl to g },
                                        modifier = Modifier.size(32.dp)
                                    ) {
                                        Icon(Icons.Outlined.Edit, null, Modifier.size(16.dp), tint = JadeMuted)
                                    }
                                    IconButton(
                                        onClick = { deletingPair = tpl to g },
                                        modifier = Modifier.size(32.dp)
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

        if (activeSourceTemplate != null) {
            FloatingActionButton(
                onClick = { editingPair = activeSourceTemplate to null },
                containerColor = JadePrimary,
                contentColor = PureWhite,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(16.dp)
            ) {
                Icon(Icons.Outlined.Add, contentDescription = "新建策略组")
            }
        }
    }

    editingPair?.let { (tpl, origGroup) ->
        GroupItemDialog(
            initialGroup = origGroup,
            availableRelayGroups = tpl.proxyGroups.map { it.name },
            onDismiss = { editingPair = null },
            onSave = { savedGroup ->
                val nextGroups = if (origGroup == null) {
                    listOf(savedGroup) + tpl.proxyGroups
                } else {
                    tpl.proxyGroups.map { group ->
                        if (group.id == origGroup.id) {
                            savedGroup
                        } else if (origGroup.name != savedGroup.name) {
                            val nextMembers = group.proxies.map { if (it == origGroup.name) savedGroup.name else it }.distinct()
                            val nextDialer = if (group.dialerProxyGroup == origGroup.name) savedGroup.name else group.dialerProxyGroup
                            group.copy(proxies = nextMembers, dialerProxyGroup = nextDialer)
                        } else group
                    }
                }
                val nextRules = if (origGroup != null && origGroup.name != savedGroup.name) {
                    tpl.rules.map { if (it.target == origGroup.name) it.copy(target = savedGroup.name) else it }
                } else tpl.rules
                viewModel.saveTemplate(tpl.copy(proxyGroups = nextGroups, rules = nextRules))
                editingPair = null
            }
        )
    }

    deletingPair?.let { (tpl, target) ->
        AlertDialog(
            onDismissRequest = { deletingPair = null },
            containerColor = JadeSurface,
            shape = RoundedCornerShape(16.dp),
            title = { Text("删除策略组", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = JadeInk) },
            text = { Text("确定删除「${target.name}」？", fontSize = 13.5.sp, color = JadeMuted) },
            confirmButton = {
                Button(
                    onClick = {
                        val nextGroups = tpl.proxyGroups
                            .filterNot { it.id == target.id }
                            .map { g ->
                                g.copy(
                                    proxies = g.proxies.filterNot { it == target.name },
                                    dialerProxyGroup = if (g.dialerProxyGroup == target.name) null else g.dialerProxyGroup
                                )
                            }
                        viewModel.saveTemplate(tpl.copy(proxyGroups = nextGroups), toastMsg = "已删除策略组")
                        deletingPair = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = JadeRoseInk, contentColor = PureWhite),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text("删除", fontSize = 13.sp)
                }
            },
            dismissButton = {
                TextButton(onClick = { deletingPair = null }) {
                    Text("取消", fontSize = 13.sp, color = JadeMuted)
                }
            }
        )
    }

    if (showSourceSettings && activeSourceTemplate != null) {
        SourceTemplateSettingsDialog(
            template = activeSourceTemplate,
            canDelete = templates.size > 1,
            onDismiss = { showSourceSettings = false },
            onSave = { updated ->
                viewModel.saveTemplate(updated, toastMsg = "来源设置已保存")
                showSourceSettings = false
            },
            onDelete = {
                viewModel.deleteTemplate(activeSourceTemplate.id)
                sourceFilter = "ALL"
                showSourceSettings = false
            }
        )
    }

    if (showImportDialog) {
        ImportSourceDialog(
            onDismiss = { showImportDialog = false },
            onImportUrl = { name, url, createOut ->
                viewModel.importFullClashUrl(url = url, name = name.ifBlank { null }, alsoCreateTemplate = true, alsoCreateOutput = createOut)
                showImportDialog = false
            },
            onImportYaml = { name, yaml, importNodes, createOut ->
                viewModel.importTemplateYaml(name = name, rawYaml = yaml, alsoImportNodes = importNodes, alsoCreateOutput = createOut)
                showImportDialog = false
            },
            onImportFile = { uri, createOut ->
                viewModel.importLocalYamlFile(uri = uri, alsoCreateOutput = createOut)
                showImportDialog = false
            }
        )
    }
}

@Composable
private fun SourceTemplateSettingsDialog(
    template: ConfigTemplate,
    canDelete: Boolean,
    onDismiss: () -> Unit,
    onSave: (ConfigTemplate) -> Unit,
    onDelete: () -> Unit
) {
    var name by remember { mutableStateOf(template.name) }
    var baseYaml by remember { mutableStateOf(template.baseConfigYaml) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = JadeSurface,
        shape = RoundedCornerShape(16.dp),
        title = { Text("来源设置", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = JadeInk) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("名称", fontSize = 12.sp) },
                    singleLine = true,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = baseYaml,
                    onValueChange = { baseYaml = it },
                    label = { Text("基础配置 YAML", fontSize = 12.sp) },
                    textStyle = androidx.compose.ui.text.TextStyle(fontFamily = FontFamily.Monospace, fontSize = 12.sp),
                    minLines = 5,
                    maxLines = 8,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (canDelete) {
                    TextButton(onClick = onDelete) {
                        Text("删除来源", fontSize = 13.sp, color = JadeRoseInk)
                    }
                }
                Button(
                    enabled = name.isNotBlank(),
                    onClick = { onSave(template.copy(name = name.trim(), baseConfigYaml = baseYaml)) },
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
fun ImportSourceDialog(
    onDismiss: () -> Unit,
    onImportUrl: (name: String, url: String, createOut: Boolean) -> Unit,
    onImportYaml: (name: String, yaml: String, importNodes: Boolean, createOut: Boolean) -> Unit,
    onImportFile: (uri: Uri, createOut: Boolean) -> Unit
) {
    var mode by remember { mutableIntStateOf(0) } // 0 = URL, 1 = YAML
    var name by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    var yamlText by remember { mutableStateOf("") }
    var alsoNodes by remember { mutableStateOf(true) }
    var alsoOutput by remember { mutableStateOf(true) }

    val fileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            onImportFile(uri, alsoOutput)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = JadeSurface,
        shape = RoundedCornerShape(16.dp),
        title = { Text("导入 Clash", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = JadeInk) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(
                        selected = mode == 0,
                        onClick = { mode = 0 },
                        label = { Text("订阅链接", fontSize = 12.sp) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = JadeTint,
                            selectedLabelColor = JadeTintInk
                        )
                    )
                    FilterChip(
                        selected = mode == 1,
                        onClick = { mode = 1 },
                        label = { Text("粘贴 YAML", fontSize = 12.sp) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = JadeTint,
                            selectedLabelColor = JadeTintInk
                        )
                    )
                    OutlinedButton(
                        onClick = { fileLauncher.launch(arrayOf("*/*")) },
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.dp, JadeBorder),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                    ) {
                        Text("选文件", fontSize = 12.sp, color = JadeInk)
                    }
                }

                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("名称 (可选)", fontSize = 12.sp) },
                    singleLine = true,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                )

                if (mode == 0) {
                    OutlinedTextField(
                        value = url,
                        onValueChange = { url = it },
                        label = { Text("订阅 URL", fontSize = 12.sp) },
                        placeholder = { Text("https://...", fontSize = 12.sp) },
                        singleLine = true,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                } else {
                    OutlinedTextField(
                        value = yamlText,
                        onValueChange = { yamlText = it },
                        label = { Text("YAML 内容", fontSize = 12.sp) },
                        textStyle = androidx.compose.ui.text.TextStyle(fontFamily = FontFamily.Monospace, fontSize = 12.sp),
                        minLines = 5,
                        maxLines = 8,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.clickable { alsoNodes = !alsoNodes }
                    ) {
                        Checkbox(checked = alsoNodes, onCheckedChange = { alsoNodes = it })
                        Text("同步提取节点至节点池", fontSize = 13.sp, color = JadeInk)
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.clickable { alsoOutput = !alsoOutput }
                ) {
                    Checkbox(checked = alsoOutput, onCheckedChange = { alsoOutput = it })
                    Text("同时生成输出配置", fontSize = 13.sp, color = JadeInk)
                }
            }
        },
        confirmButton = {
            Button(
                enabled = if (mode == 0) url.isNotBlank() else yamlText.isNotBlank(),
                onClick = {
                    if (mode == 0) {
                        onImportUrl(name.trim(), url.trim(), alsoOutput)
                    } else {
                        onImportYaml(name.trim().ifEmpty { "导入配置" }, yamlText, alsoNodes, alsoOutput)
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = JadePrimary, contentColor = PureWhite),
                shape = RoundedCornerShape(10.dp)
            ) {
                Text("导入", fontSize = 13.sp)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消", fontSize = 13.sp, color = JadeMuted)
            }
        }
    )
}
