package com.configbox.app.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import com.configbox.app.ui.ConfigBoxUiState
import com.configbox.app.ui.ConfigBoxViewModel
import com.configbox.app.ui.theme.BorderGray
import com.configbox.app.ui.theme.EmeraldActive
import com.configbox.app.ui.theme.GlassCardFill
import com.configbox.app.ui.theme.GlassCardMutedFill
import com.configbox.app.ui.theme.GlassCardRim
import com.configbox.app.ui.theme.PureWhite
import com.configbox.app.ui.theme.SkyAccent
import com.configbox.app.ui.theme.SlateInk
import com.configbox.app.ui.theme.SlateMuted
import com.configbox.app.ui.theme.SoftSurface
import kotlinx.coroutines.launch

private const val MAX_PREVIEW_LINES = 400
private const val MAX_CLIPBOARD_BYTES = 800 * 1024

@Composable
fun ExportScreen(
    uiState: ConfigBoxUiState,
    viewModel: ConfigBoxViewModel
) {
    val scope = rememberCoroutineScope()
    val active = uiState.activeProfile
    if (active == null) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Surface(
                color = GlassCardFill,
                border = BorderStroke(1.dp, BorderGray),
                shape = MaterialTheme.shapes.medium
            ) {
                Column(
                    modifier = Modifier.padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = "暂无可导出的配置",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Button(
                        onClick = {
                            scope.launch {
                                viewModel.createBlankProfile("自建配置", withStarterTemplate = true)
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = EmeraldActive)
                    ) {
                        Icon(Icons.Outlined.Add, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("新建空白配置")
                    }
                }
            }
        }
        return
    }

    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var selectedActiveAlias by remember { mutableStateOf(false) }
    var showFullYaml by remember { mutableStateOf(false) }

    val profileUrl = "http://127.0.0.1:${uiState.serverPort}/sub/${Uri.encode(active.meta.id)}.yaml"
    val activePointerUrl = "http://127.0.0.1:${uiState.serverPort}/sub/active.yaml"
    val chosenUrl = if (selectedActiveAlias) activePointerUrl else profileUrl

    val exportFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/yaml")
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                viewModel.exportYamlToUri(uri)
            }
        }
    }

    val (totalLines, previewText, isTruncated) = remember(uiState.compiledYaml, showFullYaml) {
        if (uiState.compiledYaml.isEmpty()) {
            Triple(0, "", false)
        } else {
            val allLines = uiState.compiledYaml.lines()
            if (showFullYaml || allLines.size <= MAX_PREVIEW_LINES) {
                Triple(allLines.size, uiState.compiledYaml, false)
            } else {
                val clipped = allLines.take(MAX_PREVIEW_LINES).joinToString("\n") +
                    "\n\n# ... 仅预览前 $MAX_PREVIEW_LINES 行（共 ${allLines.size} 行）"
                Triple(allLines.size, clipped, true)
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Local HTTP Subscription Server Card
        Card(
            colors = CardDefaults.cardColors(containerColor = GlassCardFill),
            border = BorderStroke(
                if (uiState.serverRunning) 1.5.dp else 1.dp,
                if (uiState.serverRunning) EmeraldActive else BorderGray
            ),
            elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("本机 HTTP 订阅", style = MaterialTheme.typography.titleMedium)
                        Surface(
                            color = if (uiState.serverRunning) EmeraldActive.copy(alpha = 0.1f) else SoftSurface,
                            border = BorderStroke(1.dp, if (uiState.serverRunning) EmeraldActive else BorderGray),
                            shape = MaterialTheme.shapes.extraSmall
                        ) {
                            Text(
                                text = if (uiState.serverRunning) "运行中 :${uiState.serverPort}" else "已停止",
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                fontFamily = FontFamily.Monospace,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                color = if (uiState.serverRunning) EmeraldActive else SlateMuted
                            )
                        }
                    }
                    Switch(
                        checked = uiState.serverRunning,
                        onCheckedChange = { viewModel.toggleLocalServer() }
                    )
                }

                SubUrlRow(
                    badge = "当前配置",
                    url = profileUrl,
                    selected = !selectedActiveAlias,
                    onSelect = { selectedActiveAlias = false },
                    onCopy = {
                        clipboard.setText(AnnotatedString(profileUrl))
                        viewModel.postMessage("已复制订阅链接")
                    }
                )

                SubUrlRow(
                    badge = "固定入口",
                    url = activePointerUrl,
                    selected = selectedActiveAlias,
                    onSelect = { selectedActiveAlias = true },
                    onCopy = {
                        clipboard.setText(AnnotatedString(activePointerUrl))
                        viewModel.postMessage("已复制固定入口链接")
                    }
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            clipboard.setText(AnnotatedString(chosenUrl))
                            viewModel.postMessage("已复制订阅链接")
                        },
                        border = BorderStroke(1.dp, BorderGray),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Outlined.ContentCopy, null, Modifier.size(16.dp), tint = SlateInk)
                        Spacer(Modifier.width(6.dp))
                        Text("复制链接", color = SlateInk, fontSize = 13.sp)
                    }

                    Button(
                        onClick = {
                            scope.launch {
                                val boundPort = viewModel.ensureLocalServerStarted() ?: return@launch
                                val targetUrl = if (selectedActiveAlias) {
                                    "http://127.0.0.1:$boundPort/sub/active.yaml"
                                } else {
                                    "http://127.0.0.1:$boundPort/sub/${Uri.encode(active.meta.id)}.yaml"
                                }
                                val clashUri = Uri.parse("clash://install-config?url=${Uri.encode(targetUrl)}")
                                runCatching {
                                    context.startActivity(Intent(Intent.ACTION_VIEW, clashUri))
                                }.onFailure {
                                    viewModel.postMessage("未找到支持的 Clash 客户端", isError = true)
                                }
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = SkyAccent),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.AutoMirrored.Outlined.OpenInNew, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("一键导入 Clash", fontSize = 13.sp)
                    }
                }
            }
        }

        // File & Clipboard Export
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = {
                    val safeName = active.meta.name
                        .replace(Regex("[\\\\/:*?\"<>|]+"), "_")
                        .trim()
                        .ifBlank { "config" }
                    exportFileLauncher.launch("$safeName.yaml")
                },
                colors = ButtonDefaults.buttonColors(containerColor = SkyAccent),
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Outlined.Download, null, Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("导出 .yaml 文件", fontSize = 13.sp)
            }
            OutlinedButton(
                onClick = {
                    val byteLen = uiState.compiledYaml.toByteArray(Charsets.UTF_8).size
                    if (byteLen > MAX_CLIPBOARD_BYTES) {
                        viewModel.postMessage("文件过大，请导出 .yaml 或使用本机订阅", isError = true)
                    } else {
                        clipboard.setText(AnnotatedString(uiState.compiledYaml))
                        viewModel.postMessage("已复制 YAML")
                    }
                },
                border = BorderStroke(1.dp, BorderGray),
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Outlined.ContentCopy, null, Modifier.size(16.dp), tint = SlateInk)
                Spacer(Modifier.width(6.dp))
                Text("复制 YAML", color = SlateInk, fontSize = 13.sp)
            }
        }

        // Live Compiled YAML Preview
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "YAML 预览 ($totalLines 行)",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Medium
            )
            if ((isTruncated || showFullYaml) && totalLines > MAX_PREVIEW_LINES) {
                TextButton(
                    onClick = { showFullYaml = !showFullYaml },
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                ) {
                    Text(
                        text = if (showFullYaml) "收起" else "展开全部",
                        fontSize = 12.sp,
                        color = SkyAccent
                    )
                }
            }
        }

        Surface(
            color = GlassCardFill,
            border = BorderStroke(1.dp, BorderGray),
            shape = MaterialTheme.shapes.medium,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 240.dp, max = 460.dp)
        ) {
            Text(
                text = previewText,
                modifier = Modifier
                    .padding(12.dp)
                    .verticalScroll(rememberScrollState())
                    .horizontalScroll(rememberScrollState()),
                fontFamily = FontFamily.Monospace,
                fontSize = 12.sp,
                lineHeight = 16.sp,
                color = SlateInk
            )
        }
    }
}

@Composable
private fun SubUrlRow(
    badge: String,
    url: String,
    selected: Boolean,
    onSelect: () -> Unit,
    onCopy: () -> Unit
) {
    Surface(
        color = if (selected) SkyAccent.copy(alpha = 0.08f) else SoftSurface,
        border = BorderStroke(1.dp, if (selected) SkyAccent else BorderGray),
        shape = MaterialTheme.shapes.small,
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onSelect() }
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 10.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Outlined.Link,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = if (selected) SkyAccent else SlateMuted
            )
            Spacer(Modifier.width(6.dp))
            Surface(
                color = GlassCardFill,
                border = BorderStroke(1.dp, BorderGray),
                shape = MaterialTheme.shapes.extraSmall
            ) {
                Text(
                    text = badge,
                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp),
                    fontSize = 12.sp,
                    color = SlateMuted
                )
            }
            Spacer(Modifier.width(6.dp))
            Text(
                text = url,
                fontFamily = FontFamily.Monospace,
                fontSize = 12.sp,
                color = SlateInk,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            IconButton(onClick = onCopy, modifier = Modifier.size(32.dp)) {
                Icon(
                    imageVector = Icons.Outlined.ContentCopy,
                    contentDescription = "复制",
                    modifier = Modifier.size(15.dp),
                    tint = SlateMuted
                )
            }
        }
    }
}
