package com.configbox.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.MergeType
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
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
import com.configbox.app.model.ProxyGroupEntry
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
import com.configbox.app.ui.theme.SoftSurface

private val GROUP_TYPES = listOf(
    "select" to "手动选择",
    "url-test" to "自动测速",
    "fallback" to "故障转移",
    "load-balance" to "负载均衡",
    "smart" to "智能选择"
)

private val PROBE_TYPES = setOf("url-test", "fallback", "load-balance", "smart")

private val DYNAMIC_GROUP_REGEX = Regex("""(?m)^\s*(use|include-all|include-all-proxies|include-all-providers)\s*:""")

private val EMOJI_CATEGORIES = listOf(
    "常用" to listOf("🚀", "✈️", "⚡", "♻️", "🎯", "🏠", "🛡️", "🔒", "🔗", "⭐", "🔥", "💎"),
    "地区" to listOf("🇭🇰", "🇸🇬", "🇯🇵", "🇺🇸", "🇬🇧", "🇩🇪", "🇹🇼", "🇰🇷", "🇫🇷", "🇳🇱", "🇨🇦", "🌍"),
    "场景" to listOf("🤖", "🎬", "📺", "🎮", "🎵", "💬", "☁️", "💼", "🛒", "📰", "📡", "🍎")
)

private val ALL_QUICK_EMOJIS = EMOJI_CATEGORIES.flatMap { it.second }

private fun applyLeadingEmoji(currentName: String, emoji: String): String {
    var rest = currentName.trimStart()
    for (known in ALL_QUICK_EMOJIS) {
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

@Composable
fun GroupsScreen(
    uiState: ConfigBoxUiState,
    viewModel: ConfigBoxViewModel
) {
    val active = uiState.activeProfile
    val activeId = active?.meta?.id
    val groups = active?.proxyGroups.orEmpty()
    val proxies = active?.proxies.orEmpty()

    var editingGroup by remember { mutableStateOf<ProxyGroupEntry?>(null) }
    var isNewGroup by remember { mutableStateOf(false) }
    var deletingGroup by remember { mutableStateOf<ProxyGroupEntry?>(null) }
    var disablingGroup by remember { mutableStateOf<ProxyGroupEntry?>(null) }
    var showMixinDialog by remember { mutableStateOf(false) }

    val donorProfiles = remember(uiState.allProfiles, activeId) {
        uiState.allProfiles.filter { it.meta.id != activeId && it.proxyGroups.isNotEmpty() }
    }

    val relayedNodeNames = remember(proxies) {
        proxies.filter { !it.dialerProxy.isNullOrBlank() }.map { it.name }.toSet()
    }

    val relayRefCountByGroup = remember(proxies) {
        proxies.mapNotNull { it.dialerProxy?.takeIf { dp -> dp.isNotBlank() } }
            .groupingBy { it }
            .eachCount()
    }

    val enabledCount = remember(groups) { groups.count { it.enabled } }

    Box(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 84.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item(key = "groups_hint") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "共 ${groups.size} 个策略组（启用 $enabledCount 个）",
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.weight(1f)
                    )
                    if (donorProfiles.isNotEmpty()) {
                        Spacer(Modifier.width(8.dp))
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

            if (groups.isEmpty()) {
                item(key = "groups_empty_card") {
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
                            Text("暂无策略组", style = MaterialTheme.typography.titleMedium)
                            Button(
                                onClick = {
                                    isNewGroup = true
                                    editingGroup = ProxyGroupEntry(
                                        name = "🚀 ",
                                        type = "select",
                                        proxies = emptyList(),
                                        rawYaml = ""
                                    )
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = SkyAccent)
                            ) {
                                Icon(Icons.Outlined.Add, null, Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("新建策略组", fontSize = 12.sp)
                            }
                        }
                    }
                }
            }

            itemsIndexed(groups, key = { _, it -> it.id }) { idx, group ->
                GroupCard(
                    group = group,
                    canMoveUp = idx > 0,
                    canMoveDown = idx < groups.lastIndex,
                    onClick = {
                        isNewGroup = false
                        editingGroup = group
                    },
                    onLongClick = { deletingGroup = group },
                    onDeleteClick = { deletingGroup = group },
                    onToggleEnabled = {
                        val refCount = relayRefCountByGroup[group.name] ?: 0
                        if (group.enabled && refCount > 0) {
                            disablingGroup = group
                        } else {
                            viewModel.toggleProxyGroup(group.id)
                        }
                    },
                    onMoveUp = { viewModel.moveProxyGroup(group.id, -1) },
                    onMoveDown = { viewModel.moveProxyGroup(group.id, 1) }
                )
            }
        }

        FloatingActionButton(
            onClick = {
                isNewGroup = true
                editingGroup = ProxyGroupEntry(
                    name = "🏠 ",
                    type = "select",
                    proxies = emptyList(),
                    rawYaml = ""
                )
            },
            containerColor = SkyAccent,
            contentColor = PureWhite,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(16.dp)
        ) {
            Icon(Icons.Outlined.Add, contentDescription = "新建策略组")
        }
    }

    if (showMixinDialog && donorProfiles.isNotEmpty()) {
        MixinFromPoolDialog(
            title = "从配置池混入策略组",
            modeGroupsOnly = true,
            donorProfiles = donorProfiles,
            onDismiss = { showMixinDialog = false },
            onConfirm = { donorId, groupNames, _, populateWithCurrentNodes ->
                showMixinDialog = false
                viewModel.mixinFromDonorProfile(
                    donorProfileId = donorId,
                    selectedGroupNames = groupNames,
                    selectedRuleIds = emptySet(),
                    autoPopulateWithCurrentNodes = populateWithCurrentNodes
                )
            }
        )
    }

    disablingGroup?.let { group ->
        val refCount = relayRefCountByGroup[group.name] ?: 0
        AlertDialog(
            onDismissRequest = { disablingGroup = null },
            containerColor = androidx.compose.ui.graphics.Color(0xF2F6FBFF),
            title = { Text("停用策略组") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "确定停用策略组「${group.name}」？",
                        fontSize = 13.sp,
                        color = SlateInk
                    )
                    if (refCount > 0) {
                        Surface(
                            color = AmberBadge.copy(alpha = 0.1f),
                            border = BorderStroke(1.dp, AmberBadge.copy(alpha = 0.4f)),
                            shape = MaterialTheme.shapes.small
                        ) {
                            Text(
                                text = "仍有 $refCount 个节点以此为中转，停用后将直连",
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                color = AmberBadge
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = AmberBadge),
                    onClick = {
                        disablingGroup = null
                        viewModel.toggleProxyGroup(group.id)
                    }
                ) {
                    Text("确认停用")
                }
            },
            dismissButton = {
                TextButton(onClick = { disablingGroup = null }) {
                    Text("取消")
                }
            }
        )
    }

    deletingGroup?.let { group ->
        val refCount = relayRefCountByGroup[group.name] ?: 0
        AlertDialog(
            onDismissRequest = { deletingGroup = null },
            containerColor = androidx.compose.ui.graphics.Color(0xF2F6FBFF),
            title = { Text("删除策略组") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "确定永久删除策略组「${group.name}」？若暂时不用，可改为停用。",
                        fontSize = 13.sp,
                        color = SlateInk
                    )
                    if (refCount > 0) {
                        Surface(
                            color = AmberBadge.copy(alpha = 0.1f),
                            border = BorderStroke(1.dp, AmberBadge.copy(alpha = 0.4f)),
                            shape = MaterialTheme.shapes.small
                        ) {
                            Text(
                                text = "仍有 $refCount 个节点以此为中转，停用或删除后将直连",
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                color = AmberBadge
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = RoseDanger),
                    onClick = {
                        deletingGroup = null
                        viewModel.deleteProxyGroup(group.id)
                    }
                ) {
                    Text("确认删除")
                }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (group.enabled) {
                        TextButton(
                            onClick = {
                                deletingGroup = null
                                viewModel.toggleProxyGroup(group.id)
                            }
                        ) {
                            Text("改为停用", color = SkyAccent)
                        }
                    }
                    TextButton(onClick = { deletingGroup = null }) {
                        Text("取消")
                    }
                }
            }
        )
    }

    editingGroup?.let { group ->
        val otherGroupNames = groups.filter { isNewGroup || it.id != group.id }.map { it.name }
        val allNodeNames = proxies.map { it.name }
        GroupEditDialog(
            initial = group,
            isNew = isNewGroup,
            otherGroupNames = otherGroupNames,
            allNodeNames = allNodeNames,
            relayedNodeNames = relayedNodeNames,
            onDismiss = { editingGroup = null },
            onSave = { name, type, members, url, interval ->
                editingGroup = null
                viewModel.upsertProxyGroup(
                    existingId = if (isNewGroup) null else group.id,
                    name = name,
                    type = type,
                    proxies = members,
                    url = url,
                    interval = interval
                )
            }
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun GroupCard(
    group: ProxyGroupEntry,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onDeleteClick: () -> Unit,
    onToggleEnabled: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit
) {
    val isDynamic = remember(group.rawYaml) { DYNAMIC_GROUP_REGEX.containsMatchIn(group.rawYaml) }
    val memberSummary = remember(group.proxies, isDynamic) {
        when {
            group.proxies.isEmpty() && isDynamic -> "动态成员"
            group.proxies.isEmpty() -> "0 项"
            else -> "${group.proxies.size} 项 · " +
                group.proxies.take(6).joinToString(" · ") +
                if (group.proxies.size > 6) " …" else ""
        }
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            ),
        colors = CardDefaults.cardColors(containerColor = if (group.enabled) GlassCardFill else GlassCardMutedFill),
        border = BorderStroke(1.dp, BorderGray),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = group.name,
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.weight(1f, fill = false),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(Modifier.width(6.dp))
                        Surface(
                            color = SkyAccent.copy(alpha = 0.1f),
                            shape = MaterialTheme.shapes.extraSmall
                        ) {
                            Text(
                                text = group.type,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                fontFamily = FontFamily.Monospace,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = SkyAccent
                            )
                        }
                        if (!group.enabled) {
                            Spacer(Modifier.width(6.dp))
                            Surface(
                                color = SlateMuted.copy(alpha = 0.14f),
                                shape = MaterialTheme.shapes.extraSmall
                            ) {
                                Text(
                                    text = "未启用",
                                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = SlateMuted
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = memberSummary,
                        fontSize = 12.sp,
                        color = SlateMuted,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(Modifier.width(8.dp))
                Switch(
                    checked = group.enabled,
                    onCheckedChange = { onToggleEnabled() }
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.End
            ) {
                IconButton(
                    onClick = onMoveUp,
                    enabled = canMoveUp,
                    modifier = Modifier.size(28.dp)
                ) {
                    Icon(
                        Icons.Outlined.ArrowUpward,
                        contentDescription = "上移",
                        tint = if (canMoveUp) SlateMuted else BorderGray,
                        modifier = Modifier.size(16.dp)
                    )
                }
                IconButton(
                    onClick = onMoveDown,
                    enabled = canMoveDown,
                    modifier = Modifier.size(28.dp)
                ) {
                    Icon(
                        Icons.Outlined.ArrowDownward,
                        contentDescription = "下移",
                        tint = if (canMoveDown) SlateMuted else BorderGray,
                        modifier = Modifier.size(16.dp)
                    )
                }
                IconButton(
                    onClick = onDeleteClick,
                    modifier = Modifier.size(28.dp)
                ) {
                    Icon(
                        Icons.Outlined.DeleteOutline,
                        contentDescription = "删除策略组",
                        tint = SlateMuted,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GroupEditDialog(
    initial: ProxyGroupEntry,
    isNew: Boolean,
    otherGroupNames: List<String>,
    allNodeNames: List<String>,
    relayedNodeNames: Set<String>,
    onDismiss: () -> Unit,
    onSave: (name: String, type: String, members: List<String>, url: String?, interval: Int?) -> Unit
) {
    var name by remember { mutableStateOf(initial.name) }
    var type by remember { mutableStateOf(initial.type) }
    val memberCandidates = remember(otherGroupNames, allNodeNames) {
        (otherGroupNames + allNodeNames + listOf("DIRECT", "REJECT")).distinct()
    }
    val validCandidateSet = remember(memberCandidates) { memberCandidates.toSet() }
    var selectedMembers by remember(initial.id, memberCandidates) {
        mutableStateOf(initial.proxies.filter { it in validCandidateSet }.distinct())
    }
    var candidateSearch by remember { mutableStateOf("") }
    var testUrl by remember { mutableStateOf(initial.url ?: "https://www.gstatic.com/generate_204") }
    var intervalText by remember { mutableStateOf((initial.interval ?: 300).toString()) }
    var emojiCatIdx by remember { mutableIntStateOf(0) }

    val filteredCandidates = remember(memberCandidates, candidateSearch) {
        val q = candidateSearch.trim()
        if (q.isEmpty()) {
            memberCandidates
        } else {
            memberCandidates.filter { it.contains(q, ignoreCase = true) }
        }
    }
    val candidateRows = remember(filteredCandidates) { filteredCandidates.chunked(2) }
    val selectedSet = remember(selectedMembers) { selectedMembers.toSet() }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = androidx.compose.ui.graphics.Color(0xF2F6FBFF),
        title = { Text(if (isNew) "新建策略组" else "编辑策略组") },
        text = {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 460.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                item(key = "emoji_picker") {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            EMOJI_CATEGORIES.forEachIndexed { idx, (catName, _) ->
                                FilterChip(
                                    selected = emojiCatIdx == idx,
                                    onClick = { emojiCatIdx = idx },
                                    label = { Text(catName, fontSize = 12.sp) }
                                )
                            }
                        }
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            EMOJI_CATEGORIES[emojiCatIdx].second.forEach { emoji ->
                                Surface(
                                    color = SoftSurface,
                                    border = BorderStroke(1.dp, BorderGray),
                                    shape = MaterialTheme.shapes.small,
                                    modifier = Modifier.clickable {
                                        name = applyLeadingEmoji(name, emoji)
                                    }
                                ) {
                                    Text(
                                        text = emoji,
                                        fontSize = 18.sp,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                item(key = "name_input") {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text("策略组名称") },
                        placeholder = { Text("🏠 美国家宽 / 🤖 AI 专用", fontSize = 12.sp) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                item(key = "type_selector") {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("策略组类型", style = MaterialTheme.typography.labelMedium)
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            GROUP_TYPES.forEach { (key, label) ->
                                FilterChip(
                                    selected = type == key,
                                    onClick = { type = key },
                                    label = { Text("$label $key", fontSize = 12.sp) }
                                )
                            }
                        }
                    }
                }

                if (type in PROBE_TYPES) {
                    item(key = "probe_fields") {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = testUrl,
                                onValueChange = { testUrl = it },
                                label = { Text("测速地址 (url)") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedTextField(
                                value = intervalText,
                                onValueChange = { intervalText = it.filter { ch -> ch.isDigit() } },
                                label = { Text("测速间隔（秒）") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }

                if (selectedMembers.isNotEmpty()) {
                    item(key = "selected_header") {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "已选成员（${selectedMembers.size} 项）",
                                style = MaterialTheme.typography.labelMedium
                            )
                            TextButton(
                                onClick = { selectedMembers = emptyList() },
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)
                            ) {
                                Text("清空", fontSize = 12.sp, color = RoseDanger)
                            }
                        }
                    }

                    itemsIndexed(selectedMembers, key = { _, m -> "sel_$m" }) { idx, member ->
                        Surface(
                            color = EmeraldActive.copy(alpha = 0.06f),
                            border = BorderStroke(1.dp, EmeraldActive.copy(alpha = 0.4f)),
                            shape = MaterialTheme.shapes.small,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "${idx + 1}. " + if (member in relayedNodeNames) "⛓ $member" else member,
                                    fontSize = 12.sp,
                                    color = SlateInk,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                IconButton(
                                    onClick = {
                                        if (idx > 0) {
                                            val m = selectedMembers.toMutableList()
                                            val item = m.removeAt(idx)
                                            m.add(idx - 1, item)
                                            selectedMembers = m
                                        }
                                    },
                                    enabled = idx > 0,
                                    modifier = Modifier.size(26.dp)
                                ) {
                                    Icon(Icons.Outlined.ArrowUpward, contentDescription = "上移", modifier = Modifier.size(14.dp))
                                }
                                IconButton(
                                    onClick = {
                                        if (idx < selectedMembers.lastIndex) {
                                            val m = selectedMembers.toMutableList()
                                            val item = m.removeAt(idx)
                                            m.add(idx + 1, item)
                                            selectedMembers = m
                                        }
                                    },
                                    enabled = idx < selectedMembers.lastIndex,
                                    modifier = Modifier.size(26.dp)
                                ) {
                                    Icon(Icons.Outlined.ArrowDownward, contentDescription = "下移", modifier = Modifier.size(14.dp))
                                }
                                IconButton(
                                    onClick = { selectedMembers = selectedMembers - member },
                                    modifier = Modifier.size(26.dp)
                                ) {
                                    Icon(Icons.Outlined.DeleteOutline, contentDescription = "移除", tint = RoseDanger, modifier = Modifier.size(14.dp))
                                }
                            }
                        }
                    }
                }

                item(key = "candidates_header") {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("成员列表（⛓ 已中转）", style = MaterialTheme.typography.labelMedium)
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                TextButton(
                                    onClick = {
                                        val toAdd = filteredCandidates
                                            .filter { it != "DIRECT" && it != "REJECT" }
                                            .ifEmpty { filteredCandidates }
                                        selectedMembers = (selectedMembers + toAdd).distinct()
                                    },
                                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)
                                ) {
                                    Text("全选", fontSize = 12.sp)
                                }
                                if (selectedMembers.isNotEmpty()) {
                                    TextButton(
                                        onClick = { selectedMembers = emptyList() },
                                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)
                                    ) {
                                        Text("清空", fontSize = 12.sp, color = RoseDanger)
                                    }
                                }
                            }
                        }
                        OutlinedTextField(
                            value = candidateSearch,
                            onValueChange = { candidateSearch = it },
                            placeholder = { Text("筛选节点或策略组...", fontSize = 12.sp) },
                            leadingIcon = { Icon(Icons.Outlined.Search, null, Modifier.size(16.dp)) },
                            trailingIcon = {
                                if (candidateSearch.isNotEmpty()) {
                                    IconButton(onClick = { candidateSearch = "" }) {
                                        Icon(Icons.Outlined.Close, contentDescription = "清除", modifier = Modifier.size(16.dp))
                                    }
                                }
                            },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }

                if (candidateRows.isEmpty()) {
                    item(key = "candidates_empty") {
                        Text("无匹配成员", fontSize = 12.sp, color = SlateMuted)
                    }
                } else {
                    items(candidateRows, key = { row -> "cand_${row.joinToString("|")}" }) { rowItems ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            rowItems.forEach { candidate ->
                                val isSelected = candidate in selectedSet
                                val label = if (candidate in relayedNodeNames) "⛓ $candidate" else candidate
                                Surface(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clickable {
                                            selectedMembers = if (isSelected) {
                                                selectedMembers - candidate
                                            } else {
                                                selectedMembers + candidate
                                            }
                                        },
                                    color = if (isSelected) EmeraldActive.copy(alpha = 0.1f) else SoftSurface,
                                    border = BorderStroke(1.dp, if (isSelected) EmeraldActive else BorderGray),
                                    shape = MaterialTheme.shapes.small
                                ) {
                                    Text(
                                        text = label,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                                        fontSize = 12.sp,
                                        color = if (isSelected) EmeraldActive else SlateInk,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            if (rowItems.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                colors = ButtonDefaults.buttonColors(containerColor = SkyAccent),
                onClick = {
                    onSave(
                        name.trim(),
                        type,
                        selectedMembers,
                        testUrl,
                        intervalText.toIntOrNull() ?: 300
                    )
                },
                enabled = name.trim().isNotBlank()
            ) {
                Text("保存策略组")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}
