package com.configbox.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.ViewInAr
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.configbox.app.model.OutputSubscription
import com.configbox.app.ui.components.MistModalHost
import com.configbox.app.ui.screens.ConfigWorkbenchSheet
import com.configbox.app.ui.screens.NodesScreen
import com.configbox.app.ui.screens.OutputsScreen
import com.configbox.app.ui.screens.SyncScreen
import com.configbox.app.ui.theme.JadeBorder
import com.configbox.app.ui.theme.JadeChrome
import com.configbox.app.ui.theme.JadeEmeraldBg
import com.configbox.app.ui.theme.JadeEmeraldBorder
import com.configbox.app.ui.theme.JadeEmeraldInk
import com.configbox.app.ui.theme.JadeInk
import com.configbox.app.ui.theme.JadeMuted
import com.configbox.app.ui.theme.JadePrimary
import com.configbox.app.ui.theme.JadeRoseInk
import com.configbox.app.ui.theme.JadeSurface
import com.configbox.app.ui.theme.JadeTint
import com.configbox.app.ui.theme.JadeTintBorder
import com.configbox.app.ui.theme.JadeTintInk
import com.configbox.app.ui.theme.MistJadeBackground
import com.configbox.app.ui.theme.PureWhite

private data class NavTab(val label: String, val icon: ImageVector)

private sealed interface WorkbenchTarget {
    data object CreateNew : WorkbenchTarget
    data class Edit(val output: OutputSubscription) : WorkbenchTarget
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConfigBoxApp(viewModel: ConfigBoxViewModel) {
    val uiState by viewModel.uiState.collectAsState()
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    var workbenchTarget by remember { mutableStateOf<WorkbenchTarget?>(null) }
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(uiState.toastEvent?.id) {
        val event = uiState.toastEvent ?: return@LaunchedEffect
        val result = snackbarHostState.showSnackbar(
            message = event.message,
            actionLabel = event.actionLabel,
            withDismissAction = event.actionLabel != null,
            duration = if (event.actionLabel != null) SnackbarDuration.Long else SnackbarDuration.Short
        )
        if (result == SnackbarResult.ActionPerformed) {
            event.onAction?.invoke()
        }
        viewModel.clearToast(event.id)
    }

    val tabs = listOf(
        NavTab("配置", Icons.Outlined.FolderOpen),
        NavTab("节点池", Icons.Outlined.Dns),
        NavTab("多端同步", Icons.Outlined.Sync)
    )
    val safeTab = selectedTab.coerceIn(0, tabs.lastIndex)

    MistModalHost {
        Box(modifier = Modifier.fillMaxSize()) {
            MistJadeBackground()

        val activeWorkbench = workbenchTarget
        if (activeWorkbench != null) {
            ConfigWorkbenchSheet(
                initialOutput = (activeWorkbench as? WorkbenchTarget.Edit)?.output,
                uiState = uiState,
                viewModel = viewModel,
                snackbarHostState = snackbarHostState,
                onDismiss = { workbenchTarget = null }
            )
        } else {
            Scaffold(
                containerColor = Color.Transparent,
                snackbarHost = {
                    SnackbarHost(snackbarHostState) { data ->
                        val isError = uiState.toastEvent?.message == data.visuals.message &&
                            uiState.toastEvent?.isError == true
                        Snackbar(
                            snackbarData = data,
                            shape = RoundedCornerShape(12.dp),
                            containerColor = if (isError) JadeRoseInk else JadeInk,
                            contentColor = PureWhite,
                            actionColor = PureWhite
                        )
                    }
                },
                topBar = {
                    Column(modifier = Modifier.background(JadeChrome)) {
                        TopAppBar(
                            colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
                            title = {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Surface(
                                        shape = RoundedCornerShape(9.dp),
                                        color = JadeTint,
                                        border = BorderStroke(1.dp, JadeTintBorder),
                                        modifier = Modifier.size(30.dp)
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Icon(
                                                imageVector = Icons.Outlined.ViewInAr,
                                                contentDescription = null,
                                                tint = JadePrimary,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    }
                                    Text(
                                        text = "ConfigBox",
                                        style = MaterialTheme.typography.titleLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = JadeInk,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                    val active = uiState.activeOutput
                                    if (active != null) {
                                        Surface(
                                            color = JadeSurface,
                                            border = BorderStroke(1.dp, JadeBorder),
                                            shape = RoundedCornerShape(8.dp),
                                            modifier = Modifier.weight(1f, fill = false)
                                        ) {
                                            Text(
                                                text = active.name,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = JadeInk,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }
                            },
                            actions = {
                                if (uiState.serverRunning) {
                                    Surface(
                                        color = JadeEmeraldBg,
                                        border = BorderStroke(1.dp, JadeEmeraldBorder),
                                        shape = RoundedCornerShape(8.dp),
                                        modifier = Modifier.padding(end = 12.dp)
                                    ) {
                                        Text(
                                            text = "SUB :${uiState.serverPort}",
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = JadeEmeraldInk,
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    }
                                }
                            }
                        )
                        HorizontalDivider(thickness = 1.dp, color = JadeBorder)
                    }
                },
                bottomBar = {
                    Column(
                        modifier = Modifier
                            .background(JadeChrome)
                            .navigationBarsPadding()
                    ) {
                        HorizontalDivider(thickness = 1.dp, color = JadeBorder)
                        NavigationBar(
                            containerColor = Color.Transparent,
                            tonalElevation = 0.dp
                        ) {
                            tabs.forEachIndexed { index, tab ->
                                val isSelected = safeTab == index
                                NavigationBarItem(
                                    selected = isSelected,
                                    onClick = { selectedTab = index },
                                    icon = {
                                        Icon(
                                            imageVector = tab.icon,
                                            contentDescription = tab.label,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    },
                                    label = {
                                        Text(
                                            text = tab.label,
                                            fontSize = 11.5.sp,
                                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    },
                                    colors = NavigationBarItemDefaults.colors(
                                        selectedIconColor = JadeTintInk,
                                        selectedTextColor = JadeTintInk,
                                        unselectedIconColor = JadeMuted,
                                        unselectedTextColor = JadeMuted,
                                        indicatorColor = JadeTint
                                    )
                                )
                            }
                        }
                    }
                }
            ) { innerPadding ->
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .imePadding()
                ) {
                    when (safeTab) {
                        0 -> OutputsScreen(
                            uiState = uiState,
                            viewModel = viewModel,
                            onCreateOutput = { workbenchTarget = WorkbenchTarget.CreateNew },
                            onEditOutput = { out -> workbenchTarget = WorkbenchTarget.Edit(out) }
                        )
                        1 -> NodesScreen(uiState = uiState, viewModel = viewModel)
                        else -> SyncScreen(uiState = uiState, viewModel = viewModel)
                    }
                }
            }
        }
        }
    }
}
