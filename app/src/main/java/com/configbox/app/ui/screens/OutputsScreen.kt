package com.configbox.app.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.QrCode
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.configbox.app.model.GroupOrchestrationMode
import com.configbox.app.model.OutputSubscription
import com.configbox.app.sync.CrispQrCodeBox
import com.configbox.app.ui.ConfigBoxUiState
import com.configbox.app.ui.ConfigBoxViewModel
import com.configbox.app.ui.theme.JadeBorder
import com.configbox.app.ui.theme.JadeEmeraldBg
import com.configbox.app.ui.theme.JadeEmeraldBorder
import com.configbox.app.ui.theme.JadeEmeraldInk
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

@Composable
fun OutputsScreen(
    uiState: ConfigBoxUiState,
    viewModel: ConfigBoxViewModel
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current

    var editingOutput by remember { mutableStateOf<OutputSubscription?>(null) }
    var creatingNew by remember { mutableStateOf(false) }
    var showImportDialog by remember { mutableStateOf(false) }
    var deletingOutput by remember { mutableStateOf<OutputSubscription?>(null) }
    var qrTargetOutput by remember { mutableStateOf<OutputSubscription?>(null) }
    var useActiveAliasUrl by remember { mutableStateOf(true) }

    val activeOut = uiState.activeOutput
    val exportFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/yaml")
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch { viewModel.exportYamlToUri(uri) }
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // 1. Local HTTP Subscription Strip
        item(key = "local_sub_card") {
            Surface(
                color = JadeSurface,
                border = BorderStroke(
                    if (uiState.serverRunning) 1.5.dp else 1.dp,
                    if (uiState.serverRunning) JadePrimary else JadeBorder
                ),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(13.dp),
                    verticalArrangement = Arrangement.spacedBy(9.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text("本机订阅", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = JadeInk)
                            Surface(
                                color = if (uiState.serverRunning) JadeEmeraldBg else JadeSoft,
                                border = BorderStroke(1.dp, if (uiState.serverRunning) JadeEmeraldBorder else JadeBorder),
                                shape = RoundedCornerShape(7.dp)
                            ) {
                                Text(
                                    text = if (uiState.serverRunning) ":${uiState.serverPort}" else "未启动",
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (uiState.serverRunning) JadeEmeraldInk else JadeMuted
                                )
                            }
                        }
                        Switch(
                            checked = uiState.serverRunning,
                            onCheckedChange = { viewModel.toggleLocalServer() }
                        )
                    }

                    val subUrl = if (useActiveAliasUrl || activeOut == null) {
                        viewModel.getLocalSubUrl(activeAlias = true)
                    } else {
                        viewModel.getLocalSubUrl(outputId = activeOut.id, activeAlias = false)
                    }

                    Surface(
                        color = JadeSoft,
                        border = BorderStroke(1.dp, JadeBorder),
                        shape = RoundedCornerShape(9.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { useActiveAliasUrl = !useActiveAliasUrl }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = if (useActiveAliasUrl) "固定入口" else (activeOut?.name ?: "当前配置"),
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = JadePrimary
                                )
                                Text(
                                    text = subUrl,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 12.sp,
                                    color = JadeInk,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            IconButton(
                                onClick = {
                                    clipboard.setText(AnnotatedString(subUrl))
                                    viewModel.postMessage("已复制链接")
                                },
                                modifier = Modifier.size(32.dp)
                            ) {
                                Icon(Icons.Outlined.ContentCopy, null, Modifier.size(16.dp), tint = JadeMuted)
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                val safeName = (activeOut?.name ?: "config")
                                    .replace(Regex("[\\\\/:*?\"<>|]+"), "_")
                                    .ifBlank { "config" }
                                exportFileLauncher.launch("$safeName.yaml")
                            },
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, JadeBorder),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Outlined.Download, null, Modifier.size(15.dp), tint = JadeInk)
                            Spacer(Modifier.width(4.dp))
                            Text(".yaml", fontSize = 12.5.sp, color = JadeInk)
                        }

                        OutlinedButton(
                            enabled = activeOut != null,
                            onClick = { qrTargetOutput = activeOut },
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, JadeBorder),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Outlined.QrCode, null, Modifier.size(15.dp), tint = JadeInk)
                            Spacer(Modifier.width(4.dp))
                            Text("二维码", fontSize = 12.5.sp, color = JadeInk)
                        }

                        Button(
                            onClick = {
                                scope.launch {
                                    val boundPort = viewModel.ensureLocalServerStarted() ?: return@launch
                                    val targetUrl = if (useActiveAliasUrl || activeOut == null) {
                                        "http://127.0.0.1:$boundPort/sub/active.yaml"
                                    } else {
                                        "http://127.0.0.1:$boundPort/sub/${Uri.encode(activeOut.id)}.yaml"
                                    }
                                    val clashUri = Uri.parse("clash://install-config?url=${Uri.encode(targetUrl)}")
                                    runCatching {
                                        context.startActivity(Intent(Intent.ACTION_VIEW, clashUri))
                                    }.onFailure {
                                        viewModel.postMessage("未找到 Clash 客户端", isError = true)
                                    }
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = JadePrimary, contentColor = PureWhite),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.weight(1.3f)
                        ) {
                            Icon(Icons.AutoMirrored.Outlined.OpenInNew, null, Modifier.size(15.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("导入 Clash", fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }

        // 2. Action Strip
        item(key = "outputs_actions") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = { creatingNew = true },
                    colors = ButtonDefaults.buttonColors(containerColor = JadePrimary, contentColor = PureWhite),
                    shape = RoundedCornerShape(11.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Outlined.Add, null, Modifier.size(17.dp))
                    Spacer(Modifier.width(5.dp))
                    Text("新建配置", fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                }
                OutlinedButton(
                    onClick = { showImportDialog = true },
                    shape = RoundedCornerShape(11.dp),
                    border = BorderStroke(1.dp, JadeBorder),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Outlined.Download, null, Modifier.size(16.dp), tint = JadeInk)
                    Spacer(Modifier.width(5.dp))
                    Text("导入 Clash", fontSize = 13.5.sp, color = JadeInk)
                }
            }
        }

        // 3. Output Subscription Cards
        items(uiState.outputs, key = { it.id }) { output ->
            val isActive = output.id == uiState.activeOutputId
            val tpl = uiState.templates.firstOrNull { it.id == output.templateId }
            val nodeCount = uiState.compiledNodeCounts[output.id] ?: 0
            val groupCount = if (output.groupMode == GroupOrchestrationMode.BOARD) {
                output.customGroups.count { it.enabled }
            } else {
                tpl?.proxyGroups?.count { it.enabled } ?: 0
            }

            Surface(
                color = JadeSurface,
                border = BorderStroke(if (isActive) 1.5.dp else 1.dp, if (isActive) JadePrimary else JadeBorder),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { editingOutput = output }
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(7.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(
                                text = output.name,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = JadeInk,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            if (isActive) {
                                Surface(
                                    color = JadeTint,
                                    border = BorderStroke(1.dp, JadeTintBorder),
                                    shape = RoundedCornerShape(6.dp)
                                ) {
                                    Text(
                                        text = "当前",
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = JadeTintInk
                                    )
                                }
                            }
                            if (output.alias.isNotBlank()) {
                                Surface(
                                    color = JadeIceBg,
                                    border = BorderStroke(1.dp, JadeIceBorder),
                                    shape = RoundedCornerShape(6.dp)
                                ) {
                                    Text(
                                        text = "/${output.alias}",
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 11.sp,
                                        color = JadeIceInk
                                    )
                                }
                            }
                        }

                        if (!isActive) {
                            TextButton(
                                onClick = { viewModel.selectOutput(output.id) },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                            ) {
                                Icon(Icons.Outlined.Check, null, Modifier.size(14.dp), tint = JadePrimary)
                                Spacer(Modifier.width(3.dp))
                                Text("启用", fontSize = 12.sp, color = JadePrimary)
                            }
                        }
                    }

                    Text(
                        text = "$groupCount 策略组 · $nodeCount 节点",
                        fontSize = 12.5.sp,
                        color = JadeMuted
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Button(
                            onClick = { editingOutput = output },
                            colors = ButtonDefaults.buttonColors(containerColor = JadePrimary, contentColor = PureWhite),
                            shape = RoundedCornerShape(9.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Icon(Icons.Outlined.Tune, null, Modifier.size(15.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("编排", fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                        }

                        OutlinedButton(
                            onClick = {
                                val url = viewModel.getLocalSubUrl(outputId = output.id, activeAlias = false)
                                clipboard.setText(AnnotatedString(url))
                                viewModel.postMessage("已复制链接")
                            },
                            shape = RoundedCornerShape(9.dp),
                            border = BorderStroke(1.dp, JadeBorder),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Icon(Icons.Outlined.ContentCopy, null, Modifier.size(14.dp), tint = JadeInk)
                            Spacer(Modifier.width(4.dp))
                            Text("复制链接", fontSize = 12.sp, color = JadeInk)
                        }

                        Spacer(Modifier.weight(1f))

                        if (uiState.outputs.size > 1) {
                            IconButton(
                                onClick = { deletingOutput = output },
                                modifier = Modifier.size(34.dp)
                            ) {
                                Icon(Icons.Outlined.DeleteOutline, null, Modifier.size(18.dp), tint = JadeRoseInk)
                            }
                        }
                    }
                }
            }
        }
    }

    if (creatingNew || editingOutput != null) {
        ConfigWorkbenchSheet(
            initialOutput = if (creatingNew) null else editingOutput,
            uiState = uiState,
            viewModel = viewModel,
            onDismiss = {
                creatingNew = false
                editingOutput = null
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

    deletingOutput?.let { target ->
        AlertDialog(
            onDismissRequest = { deletingOutput = null },
            containerColor = JadeSurface,
            shape = RoundedCornerShape(16.dp),
            title = { Text("删除配置", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = JadeInk) },
            text = { Text("确定删除「${target.name}」？", fontSize = 13.5.sp, color = JadeMuted) },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.deleteOutput(target.id)
                        deletingOutput = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = JadeRoseInk, contentColor = PureWhite),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text("删除", fontSize = 13.sp)
                }
            },
            dismissButton = {
                TextButton(onClick = { deletingOutput = null }) {
                    Text("取消", fontSize = 13.sp, color = JadeMuted)
                }
            }
        )
    }

    qrTargetOutput?.let { out ->
        val qrUrl = viewModel.getLocalSubUrl(outputId = out.id, activeAlias = false)
        AlertDialog(
            onDismissRequest = { qrTargetOutput = null },
            containerColor = JadeSurface,
            shape = RoundedCornerShape(16.dp),
            title = { Text(out.name, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = JadeInk) },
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
                TextButton(onClick = { qrTargetOutput = null }) {
                    Text("关闭", fontSize = 13.sp, color = JadePrimary)
                }
            }
        )
    }
}
