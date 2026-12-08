package com.configbox.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.Rule
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Sync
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
import com.configbox.app.ui.screens.ExportScreen
import com.configbox.app.ui.screens.GroupsScreen
import com.configbox.app.ui.screens.NodesScreen
import com.configbox.app.ui.screens.ProfilesScreen
import com.configbox.app.ui.screens.RulesScreen
import com.configbox.app.ui.screens.SyncScreen
import com.configbox.app.ui.theme.EmeraldActive
import com.configbox.app.ui.theme.GlassCardFill
import com.configbox.app.ui.theme.GlassCardRim
import com.configbox.app.ui.theme.GlassChromeFill
import com.configbox.app.ui.theme.LiquidGlassBackground
import com.configbox.app.ui.theme.PureWhite
import com.configbox.app.ui.theme.RoseDanger
import com.configbox.app.ui.theme.SkyAccent
import com.configbox.app.ui.theme.SkyAccentStrong
import com.configbox.app.ui.theme.SlateInk
import com.configbox.app.ui.theme.SlateMuted

private data class NavTab(val label: String, val icon: ImageVector)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConfigBoxApp(viewModel: ConfigBoxViewModel) {
    val uiState by viewModel.uiState.collectAsState()
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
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
        NavTab("节点", Icons.Outlined.Dns),
        NavTab("策略组", Icons.Outlined.Layers),
        NavTab("规则", Icons.Outlined.Rule),
        NavTab("导出", Icons.Outlined.Share),
        NavTab("同步", Icons.Outlined.Sync)
    )

    Box(modifier = Modifier.fillMaxSize()) {
        LiquidGlassBackground()

        Scaffold(
            containerColor = Color.Transparent,
            snackbarHost = {
                SnackbarHost(snackbarHostState) { data ->
                    val isError = uiState.toastEvent?.message == data.visuals.message &&
                        uiState.toastEvent?.isError == true
                    Snackbar(
                        snackbarData = data,
                        shape = RoundedCornerShape(14.dp),
                        containerColor = if (isError) RoseDanger else SlateInk,
                        contentColor = PureWhite,
                        actionColor = PureWhite
                    )
                }
            },
            topBar = {
                Column(modifier = Modifier.background(GlassChromeFill)) {
                    TopAppBar(
                        colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
                        title = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = "ConfigBox",
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = SlateInk
                                )
                                val active = uiState.activeProfile
                                if (active != null) {
                                    Spacer(Modifier.width(10.dp))
                                    Surface(
                                        color = GlassCardFill,
                                        border = BorderStroke(1.dp, GlassCardRim),
                                        shape = RoundedCornerShape(10.dp)
                                    ) {
                                        Text(
                                            text = active.meta.name,
                                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = SlateInk,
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
                                    color = EmeraldActive.copy(alpha = 0.14f),
                                    border = BorderStroke(1.dp, EmeraldActive.copy(alpha = 0.5f)),
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.padding(end = 12.dp)
                                ) {
                                    Text(
                                        text = "SUB :${uiState.serverPort}",
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = EmeraldActive
                                    )
                                }
                            }
                        }
                    )
                    HorizontalDivider(thickness = 1.dp, color = GlassCardRim)
                }
            },
            bottomBar = {
                Column(modifier = Modifier.background(GlassChromeFill)) {
                    HorizontalDivider(thickness = 1.dp, color = GlassCardRim)
                    NavigationBar(
                        containerColor = Color.Transparent,
                        tonalElevation = 0.dp
                    ) {
                        tabs.forEachIndexed { index, tab ->
                            val isSelected = selectedTab == index
                            NavigationBarItem(
                                selected = isSelected,
                                onClick = { selectedTab = index },
                                icon = {
                                    Icon(
                                        imageVector = tab.icon,
                                        contentDescription = tab.label,
                                        modifier = Modifier.size(21.dp)
                                    )
                                },
                                label = {
                                    Text(
                                        text = tab.label,
                                        fontSize = 12.sp,
                                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = SkyAccentStrong,
                                    selectedTextColor = SkyAccentStrong,
                                    unselectedIconColor = SlateMuted,
                                    unselectedTextColor = SlateMuted,
                                    indicatorColor = SkyAccent.copy(alpha = 0.16f)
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
            ) {
                when (selectedTab) {
                    0 -> ProfilesScreen(uiState = uiState, viewModel = viewModel)
                    1 -> NodesScreen(uiState = uiState, viewModel = viewModel)
                    2 -> GroupsScreen(uiState = uiState, viewModel = viewModel)
                    3 -> RulesScreen(uiState = uiState, viewModel = viewModel)
                    4 -> ExportScreen(uiState = uiState, viewModel = viewModel)
                    5 -> SyncScreen(uiState = uiState, viewModel = viewModel)
                }
            }
        }
    }
}
