package com.configbox.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Inbox
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Laptop
import androidx.compose.material.icons.outlined.QrCode
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Send
import androidx.compose.material.icons.outlined.Smartphone
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.configbox.app.sync.CrispQrCodeBox
import com.configbox.app.sync.QrScannerDialog
import com.configbox.app.sync.SyncFlowUiState
import com.configbox.app.sync.SyncPairedDeviceUi
import com.configbox.app.ui.ConfigBoxUiState
import com.configbox.app.ui.components.MistModalDialog
import com.configbox.app.ui.ConfigBoxViewModel
import com.configbox.app.ui.components.CompactTextInput
import com.configbox.app.ui.components.MistPrimaryButton
import com.configbox.app.ui.components.MistSecondaryButton
import com.configbox.app.ui.components.MistSegmentedTabs
import com.configbox.app.ui.theme.JadeBorder
import com.configbox.app.ui.theme.JadeEmeraldBg
import com.configbox.app.ui.theme.JadeEmeraldBorder
import com.configbox.app.ui.theme.JadeEmeraldInk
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
import kotlinx.coroutines.delay

private const val RELAY_INIT_CMD =
    "docker run --rm -v synctool_data:/data -e SYNCTOOL_PUBLIC_HOST=1.2.3.4 bbplin/synctool:latest init"
private const val RELAY_RUN_CMD =
    "docker run -d --name synctool-relay --restart unless-stopped -p 54843:54843 -v synctool_data:/data -e SYNCTOOL_PUBLIC_HOST=1.2.3.4 bbplin/synctool:latest"
private const val RELAY_REPO_URL = "https://github.com/yellowdking/synctool"

private fun formatRoomDisplay(raw: String): String {
    val clean = raw.filter { it.isLetterOrDigit() }.uppercase()
    return if (clean.length == 8) "${clean.substring(0, 4)}-${clean.substring(4)}" else raw
}

private fun formatCodeOrUriDraft(raw: String): String {
    val trimmed = raw.trim()
    if (trimmed.lowercase().startsWith("synctool://")) {
        return trimmed.filterNot { it.isWhitespace() }
    }
    val clean = raw.filter { it.isLetterOrDigit() }.uppercase().take(8)
    return if (clean.length > 4) "${clean.substring(0, 4)}-${clean.substring(4)}" else clean
}

private fun isSyncInputReady(raw: String): Boolean {
    val trimmed = raw.trim()
    if (trimmed.lowercase().startsWith("synctool://pair") || trimmed.lowercase().startsWith("synctool://oneshot")) {
        return trimmed.length > 18
    }
    return trimmed.filter { it.isLetterOrDigit() }.length == 8
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SyncScreen(
    uiState: ConfigBoxUiState,
    viewModel: ConfigBoxViewModel
) {
    val syncState by viewModel.syncManager.state.collectAsState()
    val clipboard = LocalClipboardManager.current

    var subTab by rememberSaveable { mutableStateOf("send") }
    var autoPickedTab by rememberSaveable { mutableStateOf(false) }

    var showCustomPanel by rememberSaveable { mutableStateOf(false) }
    var customUriDraft by rememberSaveable { mutableStateOf("") }
    var showSetupGuide by rememberSaveable { mutableStateOf(false) }

    var defaultTapCount by remember { mutableIntStateOf(0) }
    var lastDefaultTapMs by remember { mutableLongStateOf(0L) }
    var showUnlockDialog by remember { mutableStateOf(false) }
    var unlockCodeDraft by remember { mutableStateOf("") }
    var unlockingRelay by remember { mutableStateOf(false) }

    var editingLabel by remember { mutableStateOf(false) }
    var labelDraft by remember { mutableStateOf("") }

    var syncScope by rememberSaveable { mutableStateOf("all") }
    var sendMode by rememberSaveable { mutableIntStateOf(1) }
    var includeRelay by rememberSaveable { mutableStateOf(true) }

    var receiveInput by rememberSaveable { mutableStateOf("") }
    var importMode by rememberSaveable { mutableStateOf("merge") }

    var showPairPanel by rememberSaveable { mutableStateOf(false) }
    var pairRole by rememberSaveable { mutableStateOf("create") }
    var pairMode by rememberSaveable { mutableIntStateOf(1) }
    var pairJoinInput by rememberSaveable { mutableStateOf("") }

    var sasDraft by remember { mutableStateOf("") }
    var scannerTarget by remember { mutableStateOf<String?>(null) }

    val officialUnlocked = syncState.relay.officialUnlocked
    val hasCustom = syncState.relay.hasCustom
    val relayConfigured = officialUnlocked || hasCustom
    val relayMode = if (syncState.relay.mode == "custom") "custom" else "default"

    LaunchedEffect(syncState.relay.mode, officialUnlocked) {
        if (!officialUnlocked && syncState.relay.mode == "custom") {
            showCustomPanel = true
        }
    }

    LaunchedEffect(syncState.pairedDevices.size) {
        if (!autoPickedTab && syncState.pairedDevices.isNotEmpty()) {
            autoPickedTab = true
            subTab = "devices"
        }
    }

    DisposableEffect(Unit) {
        viewModel.syncManager.startWatchingInbox()
        onDispose { viewModel.syncManager.stopWatchingInbox() }
    }

    val flow = syncState.flow
    var remainingSec by remember { mutableLongStateOf(0L) }
    LaunchedEffect(flow.expiresAtEpochSec) {
        if (flow.expiresAtEpochSec <= 0L) {
            remainingSec = 0L
        } else {
            while (true) {
                val rem = (flow.expiresAtEpochSec - (System.currentTimeMillis() / 1000L)).coerceAtLeast(0L)
                remainingSec = rem
                if (rem <= 0L) break
                delay(1000L)
            }
        }
    }

    val hasContent = uiState.outputs.isNotEmpty() || uiState.nodes.isNotEmpty() || uiState.templates.isNotEmpty()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 14.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 1. Relay & Local Device Card
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = JadeSurface,
            border = BorderStroke(1.dp, JadeBorder),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (officialUnlocked) {
                        MistSegmentedTabs(
                            options = listOf("default" to "内置中继", "custom" to "自定义中继"),
                            selectedKey = if (showCustomPanel || relayMode == "custom") "custom" else "default",
                            onSelect = { key ->
                                if (key == "custom") {
                                    showCustomPanel = true
                                    if (hasCustom && relayMode != "custom") {
                                        viewModel.syncManager.setRelayMode("custom")
                                    }
                                } else {
                                    showCustomPanel = false
                                    if (relayMode != "default") {
                                        viewModel.syncManager.setRelayMode("default")
                                    }
                                }
                            },
                            fillWidth = false,
                            height = 36.dp
                        )
                    } else {
                        MistSecondaryButton(
                            text = if (hasCustom) "自定义中继" else "配置中继",
                            onClick = { showCustomPanel = !showCustomPanel },
                            height = 36.dp,
                            borderColor = if (showCustomPanel) JadeTintBorder else JadeBorder
                        )
                    }

                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = JadeSoft,
                        border = BorderStroke(1.dp, JadeBorder),
                        modifier = Modifier
                            .height(36.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable {
                                labelDraft = syncState.localDeviceLabel
                                editingLabel = !editingLabel
                            }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Smartphone,
                                contentDescription = null,
                                tint = JadePrimary,
                                modifier = Modifier.size(15.dp)
                            )
                            Text(
                                text = syncState.localDeviceLabel.ifBlank { "本机" },
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                color = JadeInk,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Icon(
                                imageVector = Icons.Outlined.Edit,
                                contentDescription = null,
                                tint = JadeMuted,
                                modifier = Modifier.size(13.dp)
                            )
                        }
                    }
                }

                if (editingLabel) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        CompactTextInput(
                            value = labelDraft,
                            onValueChange = { labelDraft = it },
                            placeholder = "设备名称",
                            height = 42.dp,
                            modifier = Modifier.weight(1f)
                        )
                        MistPrimaryButton(
                            text = "保存",
                            onClick = {
                                viewModel.syncManager.setDeviceLabel(labelDraft)
                                editingLabel = false
                            },
                            height = 42.dp
                        )
                    }
                }

                // Relay status row — stealth mode when !officialUnlocked && !hasCustom
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (!officialUnlocked && !(relayMode == "custom" && hasCustom)) {
                        val stealthInteraction = remember { MutableInteractionSource() }
                        Text(
                            text = "未配置中继",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            color = JadeSubtle,
                            modifier = Modifier.clickable(
                                interactionSource = stealthInteraction,
                                indication = null
                            ) {
                                val now = System.currentTimeMillis()
                                defaultTapCount = if (now - lastDefaultTapMs > 3000L) 1 else defaultTapCount + 1
                                lastDefaultTapMs = now
                                if (defaultTapCount >= 7) {
                                    defaultTapCount = 0
                                    unlockCodeDraft = ""
                                    showUnlockDialog = true
                                }
                            }
                        )
                    } else {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(7.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(
                                        when (syncState.pingOk) {
                                            true -> JadeEmeraldInk
                                            false -> JadeRoseInk
                                            null -> JadePrimary
                                        }
                                    )
                            )
                            Text(
                                text = syncState.pingText,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                color = if (syncState.pingOk == false) JadeRoseInk else JadeInk,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    if (relayConfigured || (showCustomPanel && customUriDraft.isNotBlank())) {
                        TextButton(
                            enabled = !syncState.testingPing,
                            onClick = {
                                val draft = if (showCustomPanel && customUriDraft.isNotBlank()) customUriDraft else ""
                                viewModel.syncManager.testRelay(draft)
                            }
                        ) {
                            if (syncState.testingPing) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(14.dp),
                                    strokeWidth = 2.dp,
                                    color = JadePrimary
                                )
                                Spacer(Modifier.width(6.dp))
                            }
                            Text(
                                text = "测试",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = JadeTintInk
                            )
                        }
                    }
                }

                if (showCustomPanel) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            CompactTextInput(
                                value = customUriDraft,
                                onValueChange = { customUriDraft = it },
                                placeholder = "synctool://relay?...",
                                isPassword = true,
                                height = 42.dp,
                                modifier = Modifier.weight(1f)
                            )
                            MistPrimaryButton(
                                text = "保存",
                                enabled = customUriDraft.isNotBlank(),
                                onClick = {
                                    viewModel.syncManager.setRelayMode("custom", customUriDraft)
                                    customUriDraft = ""
                                },
                                height = 42.dp
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End
                        ) {
                            TextButton(onClick = { showSetupGuide = !showSetupGuide }) {
                                Text(
                                    text = if (showSetupGuide) "收起说明" else "搭建说明",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = JadeTintInk
                                )
                            }
                        }

                        if (showSetupGuide) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = JadeSoft,
                                border = BorderStroke(1.dp, JadeBorder),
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
                                            text = "1. 初始化并输出链接",
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = JadeInk,
                                            modifier = Modifier.weight(1f)
                                        )
                                        TextButton(
                                            onClick = {
                                                clipboard.setText(AnnotatedString(RELAY_INIT_CMD))
                                                viewModel.postMessage("已复制")
                                            }
                                        ) {
                                            Text("复制", fontSize = 12.sp, color = JadeTintInk)
                                        }
                                    }
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = JadeMist,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text(
                                            text = RELAY_INIT_CMD,
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 11.5.sp,
                                            color = JadeInk,
                                            modifier = Modifier
                                                .horizontalScroll(rememberScrollState())
                                                .padding(horizontal = 10.dp, vertical = 7.dp)
                                        )
                                    }

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "2. 启动中继服务 (TCP 54843)",
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = JadeInk,
                                            modifier = Modifier.weight(1f)
                                        )
                                        TextButton(
                                            onClick = {
                                                clipboard.setText(AnnotatedString(RELAY_RUN_CMD))
                                                viewModel.postMessage("已复制")
                                            }
                                        ) {
                                            Text("复制", fontSize = 12.sp, color = JadeTintInk)
                                        }
                                    }
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = JadeMist,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text(
                                            text = RELAY_RUN_CMD,
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 11.5.sp,
                                            color = JadeInk,
                                            modifier = Modifier
                                                .horizontalScroll(rememberScrollState())
                                                .padding(horizontal = 10.dp, vertical = 7.dp)
                                        )
                                    }

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "3. 将输出链接粘贴至上方保存",
                                            fontSize = 12.sp,
                                            color = JadeMuted,
                                            modifier = Modifier.weight(1f)
                                        )
                                        TextButton(
                                            onClick = {
                                                clipboard.setText(AnnotatedString(RELAY_REPO_URL))
                                                viewModel.postMessage("已复制")
                                            }
                                        ) {
                                            Text("仓库", fontSize = 12.sp, color = JadeTintInk)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // 2. Sub-tabs + Scope Selector
        val devBadge = when {
            syncState.inboxItems.isNotEmpty() -> "设备 (${syncState.inboxItems.size})"
            syncState.pairedDevices.isNotEmpty() -> "设备 (${syncState.pairedDevices.size})"
            else -> "设备"
        }
        MistSegmentedTabs(
            options = listOf(
                "send" to "发送",
                "receive" to "接收",
                "devices" to devBadge
            ),
            selectedKey = subTab,
            onSelect = {
                autoPickedTab = true
                subTab = it
            },
            fillWidth = true,
            height = 38.dp
        )

        if (subTab == "send" || subTab == "devices") {
            MistSegmentedTabs(
                options = listOf(
                    "all" to "全部 (${uiState.outputs.size}配置·${uiState.nodes.size}节点)",
                    "active" to "当前配置"
                ),
                selectedKey = syncScope,
                onSelect = { syncScope = it },
                fillWidth = true,
                height = 36.dp
            )
        }

        // Last import summary
        syncState.lastImportSummary?.let { sum ->
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = JadeEmeraldBg,
                border = BorderStroke(1.dp, JadeEmeraldBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 13.dp, vertical = 9.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val summaryText = if (sum.nodesAdded > 0 || sum.nodesUpdated > 0 || sum.templatesAdded > 0) {
                        "已同步（节点 +${sum.nodesAdded}/~${sum.nodesUpdated} · 配置 ${sum.totalProfiles}）"
                    } else {
                        "已同步（新增 ${sum.profilesAdded}，更新 ${sum.profilesUpdated}，共 ${sum.totalProfiles} 套）"
                    }
                    Text(
                        text = summaryText,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = JadeEmeraldInk,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = { viewModel.syncManager.clearLastImportSummary() }) {
                        Text("关闭", fontSize = 12.sp, color = JadeMuted)
                    }
                }
            }
        }

        // Active Interactive Flow Card
        if (flow.state != "idle") {
            ActiveFlowCard(
                flow = flow,
                remainingSec = remainingSec,
                importMode = importMode,
                onImportModeChange = { importMode = it },
                sasDraft = sasDraft,
                onSasDraftChange = { sasDraft = it.filter(Char::isDigit).take(6) },
                onSubmitSas = {
                    viewModel.syncManager.submitSasInput(sasDraft)
                    sasDraft = ""
                },
                onConfirmSas = { viewModel.syncManager.confirmSas(it) },
                onApplyPreview = { pid -> viewModel.syncManager.applyStagedPreview(pid, importMode) },
                onCopyRoom = { code ->
                    clipboard.setText(AnnotatedString(code))
                    viewModel.postMessage("已复制")
                },
                onCopyUri = { uri ->
                    clipboard.setText(AnnotatedString(uri))
                    viewModel.postMessage("已复制")
                },
                onCancelOrDone = { viewModel.syncManager.cancelActiveFlow() }
            )
        }

        // Tab 1: 发送
        if (subTab == "send" && flow.state == "idle") {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = JadeSurface,
                border = BorderStroke(1.dp, JadeBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        ModeChoiceCard(
                            selected = sendMode == 1,
                            title = "二维码",
                            icon = Icons.Outlined.QrCode,
                            onClick = { sendMode = 1 },
                            modifier = Modifier.weight(1f)
                        )
                        ModeChoiceCard(
                            selected = sendMode == 2,
                            title = "房间码",
                            icon = Icons.Outlined.Key,
                            onClick = { sendMode = 2 },
                            modifier = Modifier.weight(1f)
                        )
                    }

                    if (relayMode == "custom" && sendMode == 1) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("携带自定义中继", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = JadeInk)
                            Switch(checked = includeRelay, onCheckedChange = { includeRelay = it })
                        }
                    }

                    Button(
                        enabled = hasContent,
                        onClick = { viewModel.syncManager.startOneshotSend(sendMode, includeRelay, syncScope) },
                        shape = RoundedCornerShape(11.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = JadePrimary, contentColor = PureWhite),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(44.dp)
                    ) {
                        Icon(
                            imageVector = if (sendMode == 1) Icons.Outlined.QrCode else Icons.Outlined.Key,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = if (sendMode == 1) "生成二维码" else "生成房间码",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }

        // Tab 2: 接收
        if (subTab == "receive" && flow.state == "idle") {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = JadeSurface,
                border = BorderStroke(1.dp, JadeBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    CompactTextInput(
                        value = receiveInput,
                        onValueChange = { receiveInput = formatCodeOrUriDraft(it) },
                        placeholder = "XXXX-XXXX 或配对链接",
                        monospace = receiveInput.isNotBlank(),
                        height = 42.dp,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                        keyboardActions = KeyboardActions(
                            onGo = {
                                if (isSyncInputReady(receiveInput)) {
                                    viewModel.syncManager.startSmartAccept(receiveInput, preferPair = false)
                                    receiveInput = ""
                                }
                            }
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        MistSecondaryButton(
                            text = "扫码",
                            icon = Icons.Outlined.QrCodeScanner,
                            onClick = { scannerTarget = "receive" },
                            height = 42.dp,
                            contentColor = JadeTintInk,
                            modifier = Modifier.weight(1f)
                        )

                        MistPrimaryButton(
                            text = "连接接收",
                            enabled = isSyncInputReady(receiveInput),
                            onClick = {
                                viewModel.syncManager.startSmartAccept(receiveInput, preferPair = false)
                                receiveInput = ""
                            },
                            height = 42.dp,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }

        // Tab 3: 设备 & 收件箱
        if (subTab == "devices") {
            if (syncState.inboxItems.isNotEmpty()) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = JadeSurface,
                    border = BorderStroke(1.dp, JadeBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Inbox,
                                    contentDescription = null,
                                    tint = JadePrimary,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = "收件箱 (${syncState.inboxItems.size})",
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = JadeInk
                                )
                            }

                            MistSegmentedTabs(
                                options = listOf("merge" to "合并", "overwrite" to "覆盖"),
                                selectedKey = importMode,
                                onSelect = { importMode = it },
                                fillWidth = false,
                                height = 32.dp
                            )
                        }

                        syncState.inboxItems.forEach { item ->
                            val countDesc = if (item.bundleSchemaVersion >= 2) {
                                "${item.nodeCount} 节点 · ${item.templateCount} 模板 · ${item.outputCount} 配置"
                            } else {
                                "${item.profileCount} 套配置"
                            }
                            Surface(
                                shape = RoundedCornerShape(11.dp),
                                color = JadeSoft,
                                border = BorderStroke(1.dp, JadeBorder),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "${item.senderLabel.ifBlank { "已配对设备" }} · $countDesc",
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = JadeInk,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        if (item.profileNames.isNotEmpty()) {
                                            Text(
                                                text = item.profileNames.joinToString(" · "),
                                                fontSize = 12.sp,
                                                color = JadeMuted,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }

                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        MistPrimaryButton(
                                            text = "应用",
                                            onClick = { viewModel.syncManager.applyInboxItem(item.itemId, importMode) },
                                            height = 34.dp
                                        )
                                        IconButton(
                                            onClick = { viewModel.syncManager.dismissInboxItem(item.itemId) },
                                            modifier = Modifier.size(34.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Outlined.DeleteOutline,
                                                contentDescription = "删除",
                                                tint = JadeRoseInk,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Paired Devices Card
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = JadeSurface,
                border = BorderStroke(1.dp, JadeBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "已配对设备 (${syncState.pairedDevices.size})",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = JadeInk
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            IconButton(
                                enabled = !syncState.loadingInbox,
                                onClick = { viewModel.refreshSyncInbox() },
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Refresh,
                                    contentDescription = "刷新收件箱",
                                    tint = JadeMuted,
                                    modifier = Modifier.size(19.dp)
                                )
                            }
                            MistPrimaryButton(
                                text = "配对新设备",
                                onClick = { showPairPanel = !showPairPanel },
                                height = 36.dp
                            )
                        }
                    }

                    if (showPairPanel && flow.state == "idle") {
                        Surface(
                            shape = RoundedCornerShape(11.dp),
                            color = JadeSoft,
                            border = BorderStroke(1.dp, JadeBorder),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                MistSegmentedTabs(
                                    options = listOf("create" to "生成配对码", "join" to "输入配对码"),
                                    selectedKey = pairRole,
                                    onSelect = { pairRole = it },
                                    fillWidth = true,
                                    height = 36.dp
                                )

                                if (pairRole == "create") {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        MistSegmentedTabs(
                                            options = listOf("1" to "二维码", "2" to "房间码"),
                                            selectedKey = pairMode.toString(),
                                            onSelect = { pairMode = it.toIntOrNull() ?: 1 },
                                            fillWidth = false,
                                            height = 36.dp
                                        )
                                        MistPrimaryButton(
                                            text = "开始配对",
                                            onClick = { viewModel.syncManager.startPairCreate(pairMode, includeRelay) },
                                            height = 36.dp
                                        )
                                    }
                                } else {
                                    CompactTextInput(
                                        value = pairJoinInput,
                                        onValueChange = { pairJoinInput = formatCodeOrUriDraft(it) },
                                        placeholder = "XXXX-XXXX 或配对链接",
                                        monospace = pairJoinInput.isNotBlank(),
                                        height = 42.dp,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        MistSecondaryButton(
                                            text = "扫码",
                                            icon = Icons.Outlined.QrCodeScanner,
                                            onClick = { scannerTarget = "pair" },
                                            height = 40.dp,
                                            contentColor = JadeTintInk,
                                            modifier = Modifier.weight(1f)
                                        )
                                        MistPrimaryButton(
                                            text = "连接",
                                            enabled = isSyncInputReady(pairJoinInput),
                                            onClick = {
                                                viewModel.syncManager.startSmartAccept(pairJoinInput, preferPair = true)
                                                pairJoinInput = ""
                                            },
                                            height = 40.dp,
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if (syncState.pairedDevices.isEmpty()) {
                        Text(
                            text = "暂无已配对设备",
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 18.dp),
                            textAlign = TextAlign.Center,
                            fontSize = 13.sp,
                            color = JadeMuted
                        )
                    } else {
                        syncState.pairedDevices.forEach { dev ->
                            PairedDeviceRow(
                                device = dev,
                                canPush = hasContent,
                                onPush = { viewModel.syncManager.pushToDevice(dev, syncScope) },
                                onRevoke = { viewModel.syncManager.revokeDevice(dev) }
                            )
                        }
                    }
                }
            }
        }
    }

    if (scannerTarget != null) {
        val target = scannerTarget
        QrScannerDialog(
            onScanned = { scanned ->
                scannerTarget = null
                viewModel.syncManager.startSmartAccept(
                    rawInput = scanned,
                    preferPair = target == "pair"
                )
            },
            onDismiss = { scannerTarget = null }
        )
    }

    if (showUnlockDialog) {
        MistModalDialog(
            onDismissRequest = {
                if (!unlockingRelay) showUnlockDialog = false
            },
            title = {
                Text("验证", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = JadeInk)
            },
            text = {
                CompactTextInput(
                    value = unlockCodeDraft,
                    onValueChange = { unlockCodeDraft = it },
                    placeholder = "请输入验证码",
                    isPassword = true,
                    height = 42.dp,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(
                        onDone = {
                            if (!unlockingRelay && unlockCodeDraft.isNotBlank()) {
                                unlockingRelay = true
                                viewModel.syncManager.unlockOfficialRelay(unlockCodeDraft) { ok ->
                                    unlockingRelay = false
                                    if (ok) {
                                        showCustomPanel = false
                                        showUnlockDialog = false
                                        unlockCodeDraft = ""
                                    }
                                }
                            }
                        }
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    enabled = !unlockingRelay && unlockCodeDraft.isNotBlank(),
                    onClick = {
                        unlockingRelay = true
                        viewModel.syncManager.unlockOfficialRelay(unlockCodeDraft) { ok ->
                            unlockingRelay = false
                            if (ok) {
                                showCustomPanel = false
                                showUnlockDialog = false
                                unlockCodeDraft = ""
                            }
                        }
                    },
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = JadePrimary, contentColor = PureWhite)
                ) {
                    Text("确定", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(
                    enabled = !unlockingRelay,
                    onClick = { showUnlockDialog = false }
                ) {
                    Text("取消", fontSize = 13.sp, color = JadeMuted)
                }
            },
            containerColor = JadeSurface,
            shape = RoundedCornerShape(16.dp)
        )
    }
}

@Composable
private fun ModeChoiceCard(
    selected: Boolean,
    title: String,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(11.dp),
        color = if (selected) JadeTint else JadeSoft,
        border = BorderStroke(1.dp, if (selected) JadeTintBorder else JadeBorder),
        modifier = modifier
            .clip(RoundedCornerShape(11.dp))
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (selected) JadeTintInk else JadeInk,
                modifier = Modifier.size(18.dp)
            )
            Text(
                text = title,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                color = if (selected) JadeTintInk else JadeInk
            )
        }
    }
}

@Composable
private fun PairedDeviceRow(
    device: SyncPairedDeviceUi,
    canPush: Boolean,
    onPush: () -> Unit,
    onRevoke: () -> Unit
) {
    val isMobile = device.platform.lowercase() in setOf("android", "ios")
    Surface(
        shape = RoundedCornerShape(11.dp),
        color = JadeSoft,
        border = BorderStroke(1.dp, JadeBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f)
            ) {
                Surface(
                    shape = RoundedCornerShape(9.dp),
                    color = JadeTint,
                    border = BorderStroke(1.dp, JadeTintBorder),
                    modifier = Modifier.size(36.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = if (isMobile) Icons.Outlined.Smartphone else Icons.Outlined.Laptop,
                            contentDescription = null,
                            tint = JadeTintInk,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
                Column {
                    Text(
                        text = device.label,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = JadeInk,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = device.platform.ifBlank { "设备" },
                        fontSize = 12.sp,
                        color = JadeMuted
                    )
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                MistPrimaryButton(
                    text = "推送",
                    icon = Icons.Outlined.Send,
                    enabled = canPush,
                    onClick = onPush,
                    height = 34.dp
                )
                IconButton(
                    onClick = onRevoke,
                    modifier = Modifier.size(34.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.DeleteOutline,
                        contentDescription = "移除",
                        tint = JadeRoseInk,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ActiveFlowCard(
    flow: SyncFlowUiState,
    remainingSec: Long,
    importMode: String,
    onImportModeChange: (String) -> Unit,
    sasDraft: String,
    onSasDraftChange: (String) -> Unit,
    onSubmitSas: () -> Unit,
    onConfirmSas: (Boolean) -> Unit,
    onApplyPreview: (String) -> Unit,
    onCopyRoom: (String) -> Unit,
    onCopyUri: (String) -> Unit,
    onCancelOrDone: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = JadeSurface,
        border = BorderStroke(1.dp, JadeBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            when (flow.state) {
                "ready_preview" -> {
                    val pv = flow.preview
                    if (pv != null) {
                        val pvDesc = if (pv.bundleSchemaVersion >= 2) {
                            "${pv.sourceDevice} · ${pv.nodeCount} 节点 · ${pv.templateCount} 模板 · ${pv.outputCount} 配置"
                        } else {
                            "${pv.sourceDevice} · ${pv.profileCount} 套配置"
                        }
                        Text(
                            text = pvDesc,
                            fontSize = 14.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = JadeInk
                        )
                        if (pv.profileNames.isNotEmpty()) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                pv.profileNames.forEach { name ->
                                    Surface(
                                        shape = RoundedCornerShape(7.dp),
                                        color = JadeTint,
                                        border = BorderStroke(1.dp, JadeTintBorder)
                                    ) {
                                        Text(
                                            text = name,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Medium,
                                            color = JadeTintInk
                                        )
                                    }
                                }
                            }
                        }

                        MistSegmentedTabs(
                            options = listOf("merge" to "合并", "overwrite" to "覆盖"),
                            selectedKey = importMode,
                            onSelect = onImportModeChange,
                            fillWidth = false,
                            height = 34.dp
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            MistSecondaryButton(
                                text = "放弃",
                                onClick = onCancelOrDone,
                                height = 40.dp,
                                contentColor = JadeMuted,
                                modifier = Modifier.weight(1f)
                            )
                            MistPrimaryButton(
                                text = "应用",
                                onClick = { onApplyPreview(pv.previewId) },
                                height = 40.dp,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }

                "completed" -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Check,
                                contentDescription = null,
                                tint = JadeEmeraldInk
                            )
                            Text(
                                text = flow.message.ifBlank { "已完成" },
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = JadeEmeraldInk
                            )
                        }
                        TextButton(onClick = onCancelOrDone) {
                            Text("完成", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = JadeTintInk)
                        }
                    }
                }

                "error" -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = flow.message.ifBlank { "同步失败" },
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            color = JadeRoseInk,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = onCancelOrDone) {
                            Text("返回", fontSize = 13.sp, color = JadeInk)
                        }
                    }
                }

                else -> {
                    if (flow.role == "initiator") {
                        if (flow.pairUri.isNotBlank() && flow.mode != 2) {
                            CrispQrCodeBox(value = flow.pairUri, size = 184.dp)
                        }
                        if (flow.roomCode.isNotBlank()) {
                            val formattedCode = formatRoomDisplay(flow.roomCode)
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = JadeSoft,
                                    border = BorderStroke(1.dp, JadeBorder)
                                ) {
                                    Text(
                                        text = formattedCode,
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 21.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = JadeInk
                                    )
                                }
                                IconButton(onClick = { onCopyRoom(formattedCode) }) {
                                    Icon(
                                        imageVector = Icons.Outlined.ContentCopy,
                                        contentDescription = "复制房间码",
                                        tint = JadeTintInk
                                    )
                                }
                            }
                        }

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (flow.pairUri.isNotBlank() && flow.mode != 2) {
                                MistSecondaryButton(
                                    text = "复制链接",
                                    onClick = { onCopyUri(flow.pairUri) },
                                    height = 34.dp
                                )
                            }
                            if (remainingSec > 0L) {
                                val m = remainingSec / 60L
                                val s = remainingSec % 60L
                                Text(
                                    text = "%d:%02d".format(m, s),
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = JadeTintInk
                                )
                            }
                        }
                    }

                    if (flow.state == "awaiting_sas_input") {
                        Text(
                            text = flow.message.ifBlank { "输入对端 6 位核验码" },
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = JadeInk
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            CompactTextInput(
                                value = sasDraft,
                                onValueChange = onSasDraftChange,
                                placeholder = "000000",
                                monospace = true,
                                height = 42.dp,
                                keyboardOptions = KeyboardOptions(
                                    keyboardType = KeyboardType.Number,
                                    imeAction = ImeAction.Done
                                ),
                                keyboardActions = KeyboardActions(onDone = { if (sasDraft.length == 6) onSubmitSas() }),
                                modifier = Modifier.width(148.dp)
                            )
                            MistPrimaryButton(
                                text = "确认",
                                enabled = sasDraft.length == 6,
                                onClick = onSubmitSas,
                                height = 42.dp
                            )
                        }
                    } else if (flow.state == "awaiting_sas_confirm") {
                        Text("核验码", fontSize = 13.sp, color = JadeMuted)
                        Text(
                            text = flow.sasCode.ifBlank { "------" },
                            fontFamily = FontFamily.Monospace,
                            fontSize = 26.sp,
                            fontWeight = FontWeight.Bold,
                            color = JadeTintInk
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            MistSecondaryButton(
                                text = "拒绝",
                                onClick = { onConfirmSas(false) },
                                height = 40.dp,
                                contentColor = JadeRoseInk,
                                modifier = Modifier.weight(1f)
                            )
                            MistPrimaryButton(
                                text = "一致，确认",
                                onClick = { onConfirmSas(true) },
                                height = 40.dp,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = JadePrimary
                                )
                                Text(
                                    text = if (flow.state == "transferring") "传输中..." else "等待连接...",
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = JadeMuted
                                )
                            }
                            TextButton(onClick = onCancelOrDone) {
                                Text("取消", fontSize = 13.sp, color = JadeRoseInk)
                            }
                        }
                    }
                }
            }
        }
    }
}
