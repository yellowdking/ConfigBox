package com.configbox.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.configbox.app.ui.theme.JadeAmberBg
import com.configbox.app.ui.theme.JadeAmberBorder
import com.configbox.app.ui.theme.JadeAmberInk
import com.configbox.app.ui.theme.JadeBorder
import com.configbox.app.ui.theme.JadeIceBg
import com.configbox.app.ui.theme.JadeIceBorder
import com.configbox.app.ui.theme.JadeIceInk
import com.configbox.app.ui.theme.JadeInk
import com.configbox.app.ui.theme.JadeMuted
import com.configbox.app.ui.theme.JadePrimary
import com.configbox.app.ui.theme.JadeSoft
import com.configbox.app.ui.theme.JadeSurface
import com.configbox.app.ui.theme.JadeTint
import com.configbox.app.ui.theme.JadeTintBorder
import com.configbox.app.ui.theme.JadeTintInk

private const val MAX_UNFILTERED_NODE_ROWS = 80

@Composable
fun RelaySelectorField(
    label: String,
    value: String,
    groupNames: List<String>,
    nodeNames: List<String>,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var pickerOpen by remember { mutableStateOf(false) }
    val groupSet = remember(groupNames) { groupNames.toHashSet() }
    val nodeSet = remember(nodeNames) { nodeNames.toHashSet() }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(
            text = label,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            color = JadeMuted
        )
        Surface(
            color = JadeSoft,
            border = BorderStroke(1.dp, if (pickerOpen || value.isNotBlank()) JadeTintBorder else JadeBorder),
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .clickable { pickerOpen = !pickerOpen }
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (value.isBlank()) {
                    Text(
                        text = if (pickerOpen) "收起" else "直连",
                        fontSize = 13.sp,
                        color = if (pickerOpen) JadePrimary else JadeMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                } else {
                    val isGroup = value in groupSet
                    val isNode = !isGroup && value in nodeSet
                    Surface(
                        color = when {
                            isGroup -> JadeTint
                            isNode -> JadeIceBg
                            else -> JadeAmberBg
                        },
                        border = BorderStroke(
                            1.dp,
                            when {
                                isGroup -> JadeTintBorder
                                isNode -> JadeIceBorder
                                else -> JadeAmberBorder
                            }
                        ),
                        shape = RoundedCornerShape(5.dp)
                    ) {
                        Text(
                            text = when {
                                isGroup -> "策略组"
                                isNode -> "节点"
                                else -> "自定义"
                            },
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = when {
                                isGroup -> JadeTintInk
                                isNode -> JadeIceInk
                                else -> JadeAmberInk
                            }
                        )
                    }
                    Text(
                        text = value,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        color = JadeInk,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(
                        onClick = { onValueChange("") },
                        modifier = Modifier.size(24.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Close,
                            contentDescription = "清除中转",
                            tint = JadeMuted,
                            modifier = Modifier.size(15.dp)
                        )
                    }
                }
                Icon(
                    imageVector = if (pickerOpen) Icons.Outlined.ExpandLess else Icons.Outlined.ChevronRight,
                    contentDescription = "选择中转",
                    tint = JadeMuted,
                    modifier = Modifier.size(18.dp)
                )
            }
        }

        if (pickerOpen) {
            Surface(
                color = JadeSurface,
                border = BorderStroke(1.dp, JadeTintBorder),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    RelayPickerBody(
                        currentValue = value,
                        groupNames = groupNames,
                        nodeNames = nodeNames,
                        onSelect = { chosen ->
                            onValueChange(chosen.orEmpty())
                            pickerOpen = false
                        }
                    )
                }
            }
        }
    }
}

@Composable
fun RelayPickerDialog(
    title: String = "选择前置中转",
    currentValue: String = "",
    groupNames: List<String>,
    nodeNames: List<String>,
    onSelect: (String?) -> Unit,
    onDismiss: () -> Unit
) {
    val screenHeightDp = LocalConfiguration.current.screenHeightDp
    val maxBodyHeight = (screenHeightDp.dp * 0.56f).coerceIn(220.dp, 420.dp)

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = JadeSurface,
        shape = RoundedCornerShape(16.dp),
        title = {
            Text(
                text = title,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                color = JadeInk,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = maxBodyHeight)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                RelayPickerBody(
                    currentValue = currentValue,
                    groupNames = groupNames,
                    nodeNames = nodeNames,
                    onSelect = onSelect
                )
            }
        },
        confirmButton = {
            if (currentValue.isNotBlank()) {
                TextButton(onClick = { onSelect(null) }) {
                    Text("解除中转", fontSize = 13.sp, color = JadePrimary)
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
private fun RelayPickerBody(
    currentValue: String,
    groupNames: List<String>,
    nodeNames: List<String>,
    onSelect: (String?) -> Unit
) {
    var searchQuery by remember { mutableStateOf("") }
    var tab by remember { mutableStateOf("all") }

    val q = searchQuery.trim()
    val filteredGroups = remember(groupNames, q) {
        if (q.isEmpty()) groupNames else groupNames.filter { it.contains(q, ignoreCase = true) }
    }
    val filteredNodes = remember(nodeNames, q) {
        if (q.isEmpty()) nodeNames else nodeNames.filter { it.contains(q, ignoreCase = true) }
    }
    val visibleNodes = remember(filteredNodes, q) {
        if (q.isEmpty() && filteredNodes.size > MAX_UNFILTERED_NODE_ROWS) {
            filteredNodes.take(MAX_UNFILTERED_NODE_ROWS)
        } else {
            filteredNodes
        }
    }

    val showGroups = tab == "all" || tab == "groups"
    val showNodes = tab == "all" || tab == "nodes"
    val exactMatch = q.isNotEmpty() && (groupNames.any { it == q } || nodeNames.any { it == q })

    CompactSearchBar(
        value = searchQuery,
        onValueChange = { searchQuery = it },
        placeholder = "搜索策略组或节点",
        height = 38.dp,
        modifier = Modifier.fillMaxWidth()
    )

    MistSegmentedTabs(
        options = listOf(
            "all" to "全部",
            "groups" to "策略组",
            "nodes" to "节点"
        ),
        selectedKey = tab,
        onSelect = { tab = it },
        fillWidth = true,
        height = 34.dp
    )

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        if (q.isEmpty()) {
            RelayOptionRow(
                name = "直连",
                badge = null,
                isGroup = false,
                selected = currentValue.isBlank(),
                onClick = { onSelect(null) }
            )
        }

        if (showGroups && filteredGroups.isNotEmpty()) {
            Text(
                text = "策略组 (${filteredGroups.size})",
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Medium,
                color = JadeMuted,
                modifier = Modifier.padding(top = 2.dp, start = 2.dp)
            )
            filteredGroups.forEach { groupName ->
                RelayOptionRow(
                    name = groupName,
                    badge = "组",
                    isGroup = true,
                    selected = currentValue == groupName,
                    onClick = { onSelect(groupName) }
                )
            }
        }

        if (showNodes && visibleNodes.isNotEmpty()) {
            Text(
                text = "节点 (${filteredNodes.size})",
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Medium,
                color = JadeMuted,
                modifier = Modifier.padding(top = 4.dp, start = 2.dp)
            )
            visibleNodes.forEach { nodeName ->
                RelayOptionRow(
                    name = nodeName,
                    badge = "节点",
                    isGroup = false,
                    selected = currentValue == nodeName,
                    onClick = { onSelect(nodeName) }
                )
            }
            if (visibleNodes.size < filteredNodes.size) {
                Text(
                    text = "输入关键词搜索其余 ${filteredNodes.size - visibleNodes.size} 个节点",
                    fontSize = 11.5.sp,
                    color = JadeMuted,
                    modifier = Modifier.padding(vertical = 4.dp, horizontal = 2.dp)
                )
            }
        }

        if (q.isNotEmpty() && !exactMatch) {
            RelayOptionRow(
                name = "使用「$q」",
                badge = "自定义",
                isGroup = false,
                selected = false,
                onClick = { onSelect(q) }
            )
        }

        val hasAny = (showGroups && filteredGroups.isNotEmpty()) || (showNodes && filteredNodes.isNotEmpty())
        if (!hasAny && q.isEmpty()) {
            Text(
                text = "暂无可选项",
                fontSize = 12.5.sp,
                color = JadeMuted,
                modifier = Modifier.padding(vertical = 12.dp, horizontal = 4.dp)
            )
        }
    }
}

@Composable
private fun RelayOptionRow(
    name: String,
    badge: String?,
    isGroup: Boolean,
    selected: Boolean,
    onClick: () -> Unit
) {
    Surface(
        color = if (selected) JadeTint else JadeSoft,
        border = BorderStroke(1.dp, if (selected) JadeTintBorder else JadeBorder),
        shape = RoundedCornerShape(9.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(9.dp))
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            if (badge != null) {
                Surface(
                    color = if (isGroup) JadeTint else JadeIceBg,
                    border = BorderStroke(1.dp, if (isGroup) JadeTintBorder else JadeIceBorder),
                    shape = RoundedCornerShape(5.dp)
                ) {
                    Text(
                        text = badge,
                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (isGroup) JadeTintInk else JadeIceInk
                    )
                }
            }
            Text(
                text = name,
                fontSize = 13.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                color = if (selected) JadeTintInk else JadeInk,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            if (selected) {
                Icon(
                    imageVector = Icons.Outlined.Check,
                    contentDescription = null,
                    tint = JadePrimary,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}
