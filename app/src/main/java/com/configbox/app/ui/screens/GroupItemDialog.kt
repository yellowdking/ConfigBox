package com.configbox.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.configbox.app.engine.ConfigEngine
import com.configbox.app.model.ProxyGroupEntry
import com.configbox.app.ui.theme.JadeBorder
import com.configbox.app.ui.theme.JadeInk
import com.configbox.app.ui.theme.JadeMist
import com.configbox.app.ui.theme.JadeMuted
import com.configbox.app.ui.theme.JadePrimary
import com.configbox.app.ui.theme.JadeSoft
import com.configbox.app.ui.theme.JadeSurface
import com.configbox.app.ui.theme.JadeTint
import com.configbox.app.ui.theme.JadeTintBorder
import com.configbox.app.ui.theme.JadeTintInk
import com.configbox.app.ui.theme.PureWhite

val GROUP_TYPE_OPTIONS = listOf(
    "select" to "手动选择",
    "url-test" to "自动测速",
    "fallback" to "故障转移",
    "load-balance" to "负载均衡",
    "smart" to "智能选择"
)

private val PROBE_GROUP_TYPES = setOf("url-test", "fallback", "load-balance", "smart")

private val EMOJI_CATEGORIES = listOf(
    "常用" to listOf("🚀", "✈️", "⚡", "♻️", "🎯", "🏠", "🛡️", "🔒", "🔗", "⭐", "🔥", "💎"),
    "地区" to listOf("🇭🇰", "🇸🇬", "🇯🇵", "🇺🇸", "🇬🇧", "🇩🇪", "🇹🇼", "🇰🇷", "🇫🇷", "🇳🇱", "🇨🇦", "🌍"),
    "场景" to listOf("🤖", "🎬", "📺", "🎮", "🎵", "💬", "☁️", "💼", "🛒", "📰", "📡", "🍎")
)

private val ALL_EMOJIS = EMOJI_CATEGORIES.flatMap { it.second }

fun groupTypeLabel(key: String): String =
    GROUP_TYPE_OPTIONS.firstOrNull { it.first == key }?.second ?: key

private fun applyLeadingEmoji(currentName: String, emoji: String): String {
    var rest = currentName.trimStart()
    for (known in ALL_EMOJIS) {
        if (rest == known) {
            rest = ""
            break
        }
        if (rest.startsWith("$known ")) {
            rest = rest.removePrefix(known).trimStart()
            break
        }
    }
    return if (rest.isNotEmpty()) "$emoji $rest" else "$emoji "
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun GroupItemDialog(
    initialGroup: ProxyGroupEntry?,
    availableRelayGroups: List<String>,
    onDismiss: () -> Unit,
    onSave: (ProxyGroupEntry) -> Unit
) {
    var emojiTab by remember { mutableIntStateOf(0) }
    var name by remember { mutableStateOf(initialGroup?.name ?: "🚀 ") }
    var type by remember { mutableStateOf(initialGroup?.type ?: "select") }
    var url by remember { mutableStateOf(initialGroup?.url ?: "https://www.gstatic.com/generate_204") }
    var intervalText by remember { mutableStateOf((initialGroup?.interval ?: 300).toString()) }
    var includeAllNodes by remember { mutableStateOf(initialGroup?.includeAllNodes ?: false) }
    var filterRegex by remember { mutableStateOf(initialGroup?.filterRegex ?: "") }
    var dialerProxyGroup by remember { mutableStateOf(initialGroup?.dialerProxyGroup.orEmpty()) }

    val cleanName = name.trim()
    val relayChoices = remember(availableRelayGroups, cleanName) {
        availableRelayGroups.filter { it.isNotBlank() && it != cleanName }.distinct()
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = JadeSurface,
        shape = RoundedCornerShape(16.dp),
        title = {
            Text(
                text = if (initialGroup == null) "新建策略组" else "编辑策略组",
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                color = JadeInk
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 460.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    EMOJI_CATEGORIES.forEachIndexed { idx, (cat, _) ->
                        FilterChip(
                            selected = emojiTab == idx,
                            onClick = { emojiTab = idx },
                            label = { Text(cat, fontSize = 12.sp) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = JadeTint,
                                selectedLabelColor = JadeTintInk
                            )
                        )
                    }
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    EMOJI_CATEGORIES[emojiTab].second.forEach { em ->
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = JadeSoft,
                            border = BorderStroke(1.dp, JadeBorder),
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { name = applyLeadingEmoji(name, em) }
                        ) {
                            Text(
                                text = em,
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                                fontSize = 16.sp
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("名称", fontSize = 12.sp) },
                    singleLine = true,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                )

                Text("类型", fontSize = 12.sp, fontWeight = FontWeight.Medium, color = JadeMuted)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    GROUP_TYPE_OPTIONS.forEach { (key, label) ->
                        FilterChip(
                            selected = type == key,
                            onClick = { type = key },
                            label = { Text(label, fontSize = 12.sp) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = JadeTint,
                                selectedLabelColor = JadeTintInk
                            )
                        )
                    }
                }

                if (type in PROBE_GROUP_TYPES) {
                    OutlinedTextField(
                        value = url,
                        onValueChange = { url = it },
                        label = { Text("测速链接", fontSize = 12.sp) },
                        singleLine = true,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = intervalText,
                        onValueChange = { intervalText = it.filter(Char::isDigit).take(5) },
                        label = { Text("间隔 (秒)", fontSize = 12.sp) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                if (relayChoices.isNotEmpty()) {
                    Text("前置中转组", fontSize = 12.sp, fontWeight = FontWeight.Medium, color = JadeMuted)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        FilterChip(
                            selected = dialerProxyGroup.isBlank(),
                            onClick = { dialerProxyGroup = "" },
                            label = { Text("直连", fontSize = 12.sp) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = JadeTint,
                                selectedLabelColor = JadeTintInk
                            )
                        )
                        relayChoices.forEach { cand ->
                            FilterChip(
                                selected = dialerProxyGroup == cand,
                                onClick = { dialerProxyGroup = if (dialerProxyGroup == cand) "" else cand },
                                label = { Text(cand, fontSize = 12.sp) },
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
                    Text("默认纳入已选节点", fontSize = 13.sp, color = JadeInk)
                    Switch(checked = includeAllNodes, onCheckedChange = { includeAllNodes = it })
                }

                OutlinedTextField(
                    value = filterRegex,
                    onValueChange = { filterRegex = it },
                    label = { Text("匹配过滤", fontSize = 12.sp) },
                    placeholder = { Text("香港|HK", fontSize = 12.sp) },
                    singleLine = true,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                enabled = cleanName.isNotEmpty(),
                onClick = {
                    val saved = ConfigEngine.buildProxyGroup(
                        id = initialGroup?.id.orEmpty(),
                        name = cleanName,
                        type = type,
                        proxies = initialGroup?.proxies ?: listOf("DIRECT"),
                        url = if (type in PROBE_GROUP_TYPES) url else null,
                        interval = if (type in PROBE_GROUP_TYPES) intervalText.toIntOrNull() ?: 300 else null,
                        existingRawYaml = initialGroup?.rawYaml,
                        enabled = initialGroup?.enabled ?: true,
                        includeAllNodes = includeAllNodes,
                        filterRegex = filterRegex,
                        excludeRegex = initialGroup?.excludeRegex.orEmpty(),
                        dialerProxyGroup = dialerProxyGroup.trim().ifBlank { null }
                    )
                    onSave(saved)
                },
                colors = ButtonDefaults.buttonColors(containerColor = JadePrimary, contentColor = PureWhite),
                shape = RoundedCornerShape(10.dp)
            ) {
                Text("保存", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消", fontSize = 13.sp, color = JadeMuted)
            }
        }
    )
}
