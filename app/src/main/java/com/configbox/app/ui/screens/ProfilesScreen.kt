package com.configbox.app.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FileOpen
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Science
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.configbox.app.engine.YamlCodec
import com.configbox.app.model.ProfileMeta
import com.configbox.app.model.SplitProfile
import com.configbox.app.ui.ConfigBoxUiState
import com.configbox.app.ui.ConfigBoxViewModel
import com.configbox.app.ui.formatSubscriptionUserinfo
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

@Composable
fun ProfilesScreen(
    uiState: ConfigBoxUiState,
    viewModel: ConfigBoxViewModel
) {
    val scope = rememberCoroutineScope()
    var showUrlDialog by remember { mutableStateOf(false) }
    var showPasteDialog by remember { mutableStateOf(false) }
    var showComposeDialog by remember { mutableStateOf(false) }
    var showBlankDialog by remember { mutableStateOf(false) }
    var renamingProfile by remember { mutableStateOf<ProfileMeta?>(null) }
    var editingBaseProfile by remember { mutableStateOf<SplitProfile?>(null) }
    var deletingProfile by remember { mutableStateOf<ProfileMeta?>(null) }

    val filePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                viewModel.importFromLocalFile(uri)
            }
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        if (uiState.isLoading) {
            LinearProgressIndicator(
                modifier = Modifier.fillMaxWidth(),
                color = SkyAccent
            )
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                ImportActionsCard(
                    profileCount = uiState.profiles.size,
                    poolNodeCount = uiState.globalNodePool.size,
                    canCompose = uiState.allProfiles.isNotEmpty(),
                    onPickFile = { filePickerLauncher.launch(arrayOf("*/*")) },
                    onImportUrl = { showUrlDialog = true },
                    onPasteYaml = { showPasteDialog = true },
                    onCreateBlank = { showBlankDialog = true },
                    onImportDemo = { viewModel.importDemoProfile() },
                    onComposeNew = { showComposeDialog = true }
                )
            }

            if (uiState.profiles.isEmpty()) {
                item {
                    Surface(
                        color = GlassCardFill,
                        border = BorderStroke(1.dp, BorderGray),
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = "暂无配置",
                                style = MaterialTheme.typography.titleMedium
                            )
                            Button(
                                onClick = { showBlankDialog = true },
                                colors = ButtonDefaults.buttonColors(containerColor = EmeraldActive)
                            ) {
                                Icon(Icons.Outlined.Add, null, Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("新建空白配置")
                            }
                        }
                    }
                }
            } else {
                item {
                    Text(
                        text = "配置池 (${uiState.profiles.size}) · 全局节点池 (${uiState.globalNodePool.size})",
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }

                items(uiState.profiles, key = { it.id }) { profile ->
                    val isActive = uiState.activeProfile?.meta?.id == profile.id
                    ProfileCard(
                        profile = profile,
                        isActive = isActive,
                        onSelect = { viewModel.selectProfile(profile.id) },
                        onRename = { renamingProfile = profile },
                        onEditBaseConfig = {
                            val full = uiState.allProfiles.firstOrNull { it.meta.id == profile.id }
                            if (full != null) {
                                editingBaseProfile = full
                            }
                        },
                        onRefreshSub = { viewModel.refreshSubscriptionNodes(profile.id) },
                        onSyncPool = { viewModel.syncProfileFromGlobalPool(profile.id) },
                        onDelete = { deletingProfile = profile }
                    )
                }
            }
        }
    }

    if (showComposeDialog && uiState.allProfiles.isNotEmpty()) {
        ComposeProfileDialog(
            allProfiles = uiState.allProfiles,
            globalNodePool = uiState.globalNodePool,
            poolLatencies = uiState.poolLatencies,
            onDismiss = { showComposeDialog = false },
            onCompose = { name, baseId, incBaseGroups, incBaseRules, donorGroups, donorRules, poolKeys, autoGroups ->
                viewModel.composeCustomProfile(
                    profileName = name,
                    baseProfileId = baseId,
                    includeBaseGroups = incBaseGroups,
                    includeBaseRules = incBaseRules,
                    donorGroupMap = donorGroups,
                    donorRuleMap = donorRules,
                    selectedPoolKeys = poolKeys,
                    autoPopulateGroups = autoGroups
                )
            }
        )
    }

    if (showBlankDialog) {
        CreateBlankProfileDialog(
            onDismiss = { showBlankDialog = false },
            onConfirm = { name, withStarter ->
                viewModel.createBlankProfile(name, withStarter)
            }
        )
    }

    if (showUrlDialog) {
        ImportUrlDialog(
            onDismiss = { showUrlDialog = false },
            onConfirm = { name, url ->
                viewModel.importFromUrl(name, url)
            }
        )
    }

    if (showPasteDialog) {
        ImportPasteDialog(
            onDismiss = { showPasteDialog = false },
            onConfirm = { name, yaml ->
                viewModel.importFromYaml(name, yaml)
            }
        )
    }

    renamingProfile?.let { target ->
        RenameProfileDialog(
            currentName = target.name,
            onDismiss = { renamingProfile = null },
            onConfirm = { nextName ->
                renamingProfile = null
                viewModel.renameProfile(target.id, nextName)
            }
        )
    }

    editingBaseProfile?.let { target ->
        BaseConfigDialog(
            profileName = target.meta.name,
            initialBaseYaml = target.baseConfigYaml,
            onDismiss = { editingBaseProfile = null },
            onSave = { nextYaml ->
                viewModel.updateBaseConfig(nextYaml, target.meta.id)
            }
        )
    }

    deletingProfile?.let { target ->
        AlertDialog(
            onDismissRequest = { deletingProfile = null },
            containerColor = androidx.compose.ui.graphics.Color(0xF2F6FBFF),
            title = { Text("删除配置") },
            text = { Text("确认删除「${target.name}」？", fontSize = 13.sp, color = SlateInk) },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = RoseDanger),
                    onClick = {
                        deletingProfile = null
                        viewModel.deleteProfile(target.id)
                    }
                ) {
                    Text("删除")
                }
            },
            dismissButton = {
                TextButton(onClick = { deletingProfile = null }) { Text("取消") }
            }
        )
    }
}

@Composable
private fun ImportActionsCard(
    profileCount: Int,
    poolNodeCount: Int,
    canCompose: Boolean,
    onPickFile: () -> Unit,
    onImportUrl: () -> Unit,
    onPasteYaml: () -> Unit,
    onCreateBlank: () -> Unit,
    onImportDemo: () -> Unit,
    onComposeNew: () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = GlassCardFill),
        border = BorderStroke(1.dp, BorderGray),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = onPickFile,
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(containerColor = SkyAccent)
                ) {
                    Icon(Icons.Outlined.FileOpen, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("本地 YAML", fontSize = 13.sp)
                }
                OutlinedButton(
                    onClick = onImportUrl,
                    modifier = Modifier.weight(1f),
                    border = BorderStroke(1.dp, BorderGray)
                ) {
                    Icon(Icons.Outlined.CloudDownload, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("订阅链接", fontSize = 13.sp, color = SlateInk)
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = onPasteYaml,
                    modifier = Modifier.weight(1f),
                    border = BorderStroke(1.dp, BorderGray)
                ) {
                    Icon(Icons.Outlined.ContentPaste, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("粘贴文本", fontSize = 13.sp, color = SlateInk)
                }
                OutlinedButton(
                    onClick = onCreateBlank,
                    modifier = Modifier.weight(1f),
                    border = BorderStroke(1.dp, EmeraldActive)
                ) {
                    Icon(Icons.Outlined.Add, null, Modifier.size(16.dp), tint = EmeraldActive)
                    Spacer(Modifier.width(6.dp))
                    Text("空白配置", fontSize = 13.sp, color = EmeraldActive)
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = onComposeNew,
                    enabled = canCompose,
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = EmeraldActive,
                        contentColor = PureWhite
                    )
                ) {
                    Icon(Icons.Outlined.AutoAwesome, null, Modifier.size(17.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = if (canCompose) "撮合新建（池 $profileCount · 节点 $poolNodeCount）" else "撮合新建",
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                OutlinedButton(
                    onClick = onImportDemo,
                    border = BorderStroke(1.dp, BorderGray),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
                ) {
                    Icon(Icons.Outlined.Science, null, Modifier.size(16.dp), tint = SlateMuted)
                    Spacer(Modifier.width(4.dp))
                    Text("示例", fontSize = 12.sp, color = SlateInk)
                }
            }
        }
    }
}

@Composable
private fun ProfileCard(
    profile: ProfileMeta,
    isActive: Boolean,
    onSelect: () -> Unit,
    onRename: () -> Unit,
    onEditBaseConfig: () -> Unit,
    onRefreshSub: () -> Unit,
    onSyncPool: () -> Unit,
    onDelete: () -> Unit
) {
    val quota = remember(profile.subscriptionUserinfo) {
        formatSubscriptionUserinfo(profile.subscriptionUserinfo)
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onSelect() },
        colors = CardDefaults.cardColors(containerColor = GlassCardFill),
        border = BorderStroke(if (isActive) 1.5.dp else 1.dp, if (isActive) EmeraldActive else BorderGray),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = profile.name,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        if (profile.isComposed) {
                            Spacer(Modifier.width(6.dp))
                            Surface(
                                color = SkyAccent.copy(alpha = 0.12f),
                                shape = MaterialTheme.shapes.extraSmall
                            ) {
                                Text(
                                    text = "撮合",
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = SkyAccent
                                )
                            }
                        }
                        if (isActive) {
                            Spacer(Modifier.width(6.dp))
                            Surface(
                                color = EmeraldActive.copy(alpha = 0.12f),
                                shape = MaterialTheme.shapes.extraSmall
                            ) {
                                Text(
                                    text = "当前",
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = EmeraldActive
                                )
                            }
                        }
                    }
                    if (profile.isComposed && profile.baseProfileName.isNotBlank()) {
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = "基底：${profile.baseProfileName}",
                            fontSize = 12.sp,
                            color = SlateMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    } else if (profile.subscriptionUrl.isNotBlank()) {
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = profile.subscriptionUrl,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 12.sp,
                            color = SlateMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                IconButton(onClick = onRename, modifier = Modifier.size(34.dp)) {
                    Icon(Icons.Outlined.Edit, contentDescription = "重命名", tint = SlateMuted, modifier = Modifier.size(18.dp))
                }
                IconButton(onClick = onEditBaseConfig, modifier = Modifier.size(34.dp)) {
                    Icon(Icons.Outlined.Tune, contentDescription = "基础配置", tint = SlateMuted, modifier = Modifier.size(18.dp))
                }
                if (profile.isComposed) {
                    IconButton(onClick = onSyncPool, modifier = Modifier.size(34.dp)) {
                        Icon(Icons.Outlined.Sync, contentDescription = "同步节点池", tint = EmeraldActive, modifier = Modifier.size(18.dp))
                    }
                }
                if (profile.subscriptionUrl.isNotBlank()) {
                    IconButton(onClick = onRefreshSub, modifier = Modifier.size(34.dp)) {
                        Icon(Icons.Outlined.Refresh, contentDescription = "更新订阅", tint = SkyAccent, modifier = Modifier.size(18.dp))
                    }
                }
                IconButton(onClick = onDelete, modifier = Modifier.size(34.dp)) {
                    Icon(Icons.Outlined.DeleteOutline, contentDescription = "删除配置", tint = RoseDanger, modifier = Modifier.size(18.dp))
                }
            }

            if (quota != null) {
                Spacer(Modifier.height(6.dp))
                Surface(
                    color = if (quota.isExpired) RoseDanger.copy(alpha = 0.08f) else SoftSurface,
                    border = BorderStroke(1.dp, if (quota.isExpired) RoseDanger.copy(alpha = 0.35f) else BorderGray),
                    shape = MaterialTheme.shapes.extraSmall
                ) {
                    Text(
                        text = quota.label,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.sp,
                        fontWeight = if (quota.isExpired) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (quota.isExpired) RoseDanger else SlateInk,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                StatChip("${profile.nodeCount} 节点")
                if (profile.subscriptionCount > 0) {
                    StatChip("${profile.subscriptionCount} 订阅")
                }
                StatChip("${profile.groupCount} 策略组")
                StatChip("${profile.ruleCount} 规则")
                StatChip("${profile.relayBoundCount} 中转")
            }
        }
    }
}

@Composable
private fun StatChip(text: String) {
    Surface(
        color = SoftSurface,
        border = BorderStroke(1.dp, BorderGray),
        shape = MaterialTheme.shapes.extraSmall
    ) {
        Text(
            text = text,
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
            fontFamily = FontFamily.Monospace,
            fontSize = 12.sp,
            color = SlateMuted
        )
    }
}

@Composable
private fun RenameProfileDialog(
    currentName: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var name by remember(currentName) { mutableStateOf(currentName) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = androidx.compose.ui.graphics.Color(0xF2F6FBFF),
        title = { Text("重命名配置") },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("配置名称") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(name.trim()) },
                enabled = name.isNotBlank(),
                colors = ButtonDefaults.buttonColors(containerColor = SkyAccent)
            ) {
                Text("保存")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BaseConfigDialog(
    profileName: String,
    initialBaseYaml: String,
    onDismiss: () -> Unit,
    onSave: suspend (String) -> Boolean
) {
    val scope = rememberCoroutineScope()
    var activeTab by remember { mutableIntStateOf(0) } // 0 = 常用项, 1 = 原始 YAML
    var rawYaml by remember(initialBaseYaml) { mutableStateOf(initialBaseYaml) }
    var submitting by remember { mutableStateOf(false) }

    val parsedInit = remember(initialBaseYaml) {
        runCatching { YamlCodec.parseMap(initialBaseYaml) }.getOrDefault(linkedMapOf())
    }
    var mixedPort by remember(initialBaseYaml) {
        mutableStateOf(parsedInit["mixed-port"]?.toString()?.trim().orEmpty())
    }
    var allowLan by remember(initialBaseYaml) {
        mutableStateOf(parsedInit["allow-lan"]?.toString()?.toBooleanStrictOrNull() ?: false)
    }
    var mode by remember(initialBaseYaml) {
        mutableStateOf(parsedInit["mode"]?.toString()?.trim()?.ifBlank { "rule" } ?: "rule")
    }
    var ipv6 by remember(initialBaseYaml) {
        mutableStateOf(parsedInit["ipv6"]?.toString()?.toBooleanStrictOrNull() ?: true)
    }
    var tunEnabled by remember(initialBaseYaml) {
        val tunMap = parsedInit["tun"] as? Map<*, *>
        mutableStateOf(tunMap?.get("enable")?.toString()?.toBooleanStrictOrNull() ?: false)
    }
    var parseError by remember { mutableStateOf<String?>(null) }

    fun applyFormToYaml(sourceYaml: String): String {
        val map = runCatching { YamlCodec.parseMap(sourceYaml) }.getOrDefault(linkedMapOf())
        mixedPort.trim().toIntOrNull()?.takeIf { it in 1..65535 }?.let {
            map["mixed-port"] = it
        }
        map["allow-lan"] = allowLan
        map["mode"] = mode.ifBlank { "rule" }
        map["ipv6"] = ipv6
        @Suppress("UNCHECKED_CAST")
        val existingTun = (map["tun"] as? MutableMap<String, Any?>)
        if (tunEnabled) {
            val tunMap = existingTun ?: linkedMapOf<String, Any?>().also { map["tun"] = it }
            tunMap["enable"] = true
        } else if (existingTun != null) {
            existingTun["enable"] = false
        }
        return YamlCodec.dump(map)
    }

    fun syncYamlToForm(yamlText: String): Boolean {
        val parsed = runCatching { YamlCodec.parseMap(yamlText) }.getOrElse { err ->
            parseError = "YAML 语法有误：${err.message}"
            return false
        }
        parseError = null
        mixedPort = parsed["mixed-port"]?.toString()?.trim().orEmpty()
        allowLan = parsed["allow-lan"]?.toString()?.toBooleanStrictOrNull() ?: false
        mode = parsed["mode"]?.toString()?.trim()?.ifBlank { "rule" } ?: "rule"
        ipv6 = parsed["ipv6"]?.toString()?.toBooleanStrictOrNull() ?: true
        val tunMap = parsed["tun"] as? Map<*, *>
        tunEnabled = tunMap?.get("enable")?.toString()?.toBooleanStrictOrNull() ?: false
        return true
    }

    AlertDialog(
        onDismissRequest = { if (!submitting) onDismiss() },
        containerColor = androidx.compose.ui.graphics.Color(0xF2F6FBFF),
        title = {
            Text(
                text = "基础配置 · $profileName",
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                TabRow(selectedTabIndex = activeTab, containerColor = GlassCardFill) {
                    Tab(
                        selected = activeTab == 0,
                        onClick = {
                            if (activeTab == 1) {
                                if (syncYamlToForm(rawYaml)) activeTab = 0
                            }
                        },
                        text = { Text("常用项", fontSize = 12.sp) }
                    )
                    Tab(
                        selected = activeTab == 1,
                        onClick = {
                            if (activeTab == 0) {
                                rawYaml = applyFormToYaml(rawYaml)
                                parseError = null
                                activeTab = 1
                            }
                        },
                        text = { Text("原始 YAML", fontSize = 12.sp) }
                    )
                }
                Spacer(Modifier.height(10.dp))

                if (parseError != null) {
                    Text(
                        text = parseError.orEmpty(),
                        fontSize = 12.sp,
                        color = RoseDanger,
                        modifier = Modifier.padding(bottom = 6.dp)
                    )
                }

                if (activeTab == 0) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedTextField(
                            value = mixedPort,
                            onValueChange = { mixedPort = it.filter { ch -> ch.isDigit() } },
                            label = { Text("mixed-port") },
                            placeholder = { Text("7890") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.fillMaxWidth()
                        )

                        Text("mode", fontSize = 12.sp, color = SlateMuted)
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            listOf("rule", "global", "direct").forEach { item ->
                                FilterChip(
                                    selected = mode.equals(item, ignoreCase = true),
                                    onClick = { mode = item },
                                    label = { Text(item, fontSize = 12.sp) }
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("allow-lan", fontSize = 13.sp, color = SlateInk)
                            Switch(checked = allowLan, onCheckedChange = { allowLan = it })
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("ipv6", fontSize = 13.sp, color = SlateInk)
                            Switch(checked = ipv6, onCheckedChange = { ipv6 = it })
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("tun", fontSize = 13.sp, color = SlateInk)
                            Switch(checked = tunEnabled, onCheckedChange = { tunEnabled = it })
                        }
                    }
                } else {
                    OutlinedTextField(
                        value = rawYaml,
                        onValueChange = {
                            rawYaml = it
                            parseError = null
                        },
                        minLines = 8,
                        maxLines = 14,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(
                            fontFamily = FontFamily.Monospace,
                            fontSize = 12.sp
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        },
        confirmButton = {
            Button(
                enabled = !submitting,
                colors = ButtonDefaults.buttonColors(containerColor = SkyAccent),
                onClick = {
                    if (submitting) return@Button
                    val nextYaml = if (activeTab == 0) applyFormToYaml(rawYaml) else rawYaml
                    submitting = true
                    scope.launch {
                        val ok = onSave(nextYaml)
                        submitting = false
                        if (ok) onDismiss()
                    }
                }
            ) {
                Text(if (submitting) "保存中..." else "保存")
            }
        },
        dismissButton = {
            TextButton(enabled = !submitting, onClick = onDismiss) { Text("取消") }
        }
    )
}

@Composable
private fun ImportUrlDialog(
    onDismiss: () -> Unit,
    onConfirm: suspend (name: String, url: String) -> Boolean
) {
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    var submitting by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = { if (!submitting) onDismiss() },
        containerColor = androidx.compose.ui.graphics.Color(0xF2F6FBFF),
        title = { Text("订阅链接导入") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("配置名称") },
                    placeholder = { Text("例如：主力机场") },
                    singleLine = true,
                    enabled = !submitting,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it },
                    label = { Text("订阅链接") },
                    placeholder = { Text("https://...") },
                    minLines = 2,
                    enabled = !submitting,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (submitting) return@Button
                    submitting = true
                    scope.launch {
                        val ok = onConfirm(name.trim().ifBlank { "远程订阅" }, url)
                        submitting = false
                        if (ok) onDismiss()
                    }
                },
                enabled = url.isNotBlank() && !submitting
            ) {
                Text(if (submitting) "拉取中..." else "导入")
            }
        },
        dismissButton = {
            TextButton(enabled = !submitting, onClick = onDismiss) { Text("取消") }
        }
    )
}

@Composable
private fun ImportPasteDialog(
    onDismiss: () -> Unit,
    onConfirm: suspend (name: String, yaml: String) -> Boolean
) {
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf("") }
    var yaml by remember { mutableStateOf("") }
    var submitting by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = { if (!submitting) onDismiss() },
        containerColor = androidx.compose.ui.graphics.Color(0xF2F6FBFF),
        title = { Text("粘贴配置") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("配置名称") },
                    singleLine = true,
                    enabled = !submitting,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = yaml,
                    onValueChange = { yaml = it },
                    label = { Text("YAML / 节点列表") },
                    minLines = 6,
                    maxLines = 12,
                    enabled = !submitting,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (submitting) return@Button
                    submitting = true
                    scope.launch {
                        val ok = onConfirm(name.trim().ifBlank { "粘贴配置" }, yaml)
                        submitting = false
                        if (ok) onDismiss()
                    }
                },
                enabled = yaml.isNotBlank() && !submitting
            ) {
                Text(if (submitting) "导入中..." else "导入")
            }
        },
        dismissButton = {
            TextButton(enabled = !submitting, onClick = onDismiss) { Text("取消") }
        }
    )
}

@Composable
private fun CreateBlankProfileDialog(
    onDismiss: () -> Unit,
    onConfirm: suspend (name: String, withStarterTemplate: Boolean) -> Boolean
) {
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf("") }
    var withStarter by remember { mutableStateOf(true) }
    var submitting by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = { if (!submitting) onDismiss() },
        containerColor = androidx.compose.ui.graphics.Color(0xF2F6FBFF),
        title = { Text("新建空白配置") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("配置名称") },
                    placeholder = { Text("自建配置") },
                    singleLine = true,
                    enabled = !submitting,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("预置默认策略组与规则", fontSize = 13.sp, color = SlateInk)
                    Switch(checked = withStarter, onCheckedChange = { withStarter = it }, enabled = !submitting)
                }
            }
        },
        confirmButton = {
            Button(
                enabled = !submitting,
                colors = ButtonDefaults.buttonColors(containerColor = EmeraldActive),
                onClick = {
                    if (submitting) return@Button
                    submitting = true
                    scope.launch {
                        val ok = onConfirm(name.trim().ifBlank { "自建配置" }, withStarter)
                        submitting = false
                        if (ok) onDismiss()
                    }
                }
            ) {
                Text(if (submitting) "创建中..." else "创建")
            }
        },
        dismissButton = {
            TextButton(enabled = !submitting, onClick = onDismiss) { Text("取消") }
        }
    )
}
