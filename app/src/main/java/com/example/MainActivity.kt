package com.example

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Article
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.rounded.Article
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.model.AppLanguage
import com.example.model.TunnelMode
import com.example.ui.VpnViewModel
import com.example.ui.i18n.stringsFor
import com.example.ui.screens.ConfigScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.LogsScreen
import com.example.ui.theme.EmeraldBright
import com.example.ui.theme.EmeraldContainer
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.TwilightVpnTheme

private enum class AppTab {
    CONNECT,
    CONFIG,
    LOGS
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )
        setContent {
            TwilightVpnTheme {
                TwilightVpnApp()
            }
        }
    }
}

@Composable
private fun TwilightVpnApp(
    viewModel: VpnViewModel = viewModel()
) {
    val context = LocalContext.current
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val strings = remember(uiState.settings.language) {
        stringsFor(uiState.settings.language)
    }
    val layoutDir = if (uiState.settings.language == AppLanguage.PERSIAN) {
        LayoutDirection.Rtl
    } else {
        LayoutDirection.Ltr
    }

    var currentTab by rememberSaveable { mutableStateOf(AppTab.CONNECT) }
    var pendingConnectMode by remember { mutableStateOf<TunnelMode?>(null) }

    val vpnPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val mode = pendingConnectMode ?: uiState.settings.tunnelMode
        pendingConnectMode = null
        if (result.resultCode == Activity.RESULT_OK) {
            viewModel.startVpnService(context, mode)
        } else {
            viewModel.onVpnPermissionDenied(strings.vpnPermissionDenied)
        }
    }

    fun proceedWithVpnConsent(mode: TunnelMode) {
        if (mode == TunnelMode.SOCKS5_ONLY) {
            viewModel.startVpnService(context, mode)
            return
        }
        val prepareIntent = VpnService.prepare(context)
        if (prepareIntent != null) {
            pendingConnectMode = mode
            vpnPermissionLauncher.launch(prepareIntent)
        } else {
            viewModel.startVpnService(context, mode)
        }
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { _ ->
        val mode = pendingConnectMode ?: uiState.settings.tunnelMode
        proceedWithVpnConsent(mode)
    }

    fun handleToggleConnection() {
        if (uiState.isConnected || uiState.isConnecting) {
            viewModel.disconnectVpn(context)
            return
        }
        val mode = uiState.settings.tunnelMode
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                pendingConnectMode = mode
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                return
            }
        }
        proceedWithVpnConsent(mode)
    }

    if (currentTab != AppTab.CONNECT) {
        BackHandler {
            currentTab = AppTab.CONNECT
        }
    }

    data class NavEntry(
        val tab: AppTab,
        val label: String,
        val selectedIcon: ImageVector,
        val unselectedIcon: ImageVector,
        val testTag: String
    )

    val navEntries = listOf(
        NavEntry(AppTab.CONNECT, strings.navConnect, Icons.Rounded.Shield, Icons.Outlined.Shield, "nav_connect"),
        NavEntry(AppTab.CONFIG, strings.navConfig, Icons.Rounded.Tune, Icons.Outlined.Tune, "nav_config"),
        NavEntry(AppTab.LOGS, strings.navLogs, Icons.Rounded.Article, Icons.Outlined.Article, "nav_logs")
    )

    CompositionLocalProvider(LocalLayoutDirection provides layoutDir) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val useRail = maxWidth >= 600.dp

            Scaffold(
                modifier = Modifier.fillMaxSize(),
                containerColor = ObsidianBg,
                contentWindowInsets = WindowInsets.safeDrawing,
                bottomBar = {
                    if (!useRail) {
                        NavigationBar(
                            containerColor = ObsidianSurface,
                            tonalElevation = 0.dp
                        ) {
                            navEntries.forEach { item ->
                                val selected = currentTab == item.tab
                                NavigationBarItem(
                                    selected = selected,
                                    onClick = { currentTab = item.tab },
                                    modifier = Modifier.testTag(item.testTag),
                                    icon = {
                                        Icon(
                                            imageVector = if (selected) item.selectedIcon else item.unselectedIcon,
                                            contentDescription = item.label
                                        )
                                    },
                                    label = {
                                        Text(
                                            text = item.label,
                                            style = MaterialTheme.typography.labelMedium
                                        )
                                    },
                                    colors = NavigationBarItemDefaults.colors(
                                        selectedIconColor = EmeraldBright,
                                        selectedTextColor = EmeraldBright,
                                        indicatorColor = EmeraldContainer,
                                        unselectedIconColor = TextSecondary,
                                        unselectedTextColor = TextSecondary
                                    )
                                )
                            }
                        }
                    }
                }
            ) { innerPadding ->
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) {
                    if (useRail) {
                        NavigationRail(
                            modifier = Modifier.fillMaxHeight(),
                            containerColor = ObsidianSurface
                        ) {
                            navEntries.forEach { item ->
                                val selected = currentTab == item.tab
                                NavigationRailItem(
                                    selected = selected,
                                    onClick = { currentTab = item.tab },
                                    modifier = Modifier.testTag(item.testTag),
                                    icon = {
                                        Icon(
                                            imageVector = if (selected) item.selectedIcon else item.unselectedIcon,
                                            contentDescription = item.label
                                        )
                                    },
                                    label = {
                                        Text(
                                            text = item.label,
                                            style = MaterialTheme.typography.labelMedium
                                        )
                                    },
                                    colors = NavigationRailItemDefaults.colors(
                                        selectedIconColor = EmeraldBright,
                                        selectedTextColor = EmeraldBright,
                                        indicatorColor = EmeraldContainer,
                                        unselectedIconColor = TextSecondary,
                                        unselectedTextColor = TextSecondary
                                    )
                                )
                            }
                        }
                    }

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                        contentAlignment = Alignment.TopCenter
                    ) {
                        val contentModifier = Modifier
                            .fillMaxSize()
                            .widthIn(max = 680.dp)

                        when (currentTab) {
                            AppTab.CONNECT -> HomeScreen(
                                uiState = uiState,
                                strings = strings,
                                onToggleConnection = ::handleToggleConnection,
                                onSelectMode = viewModel::setTunnelMode,
                                onRunPingTest = viewModel::runLatencyTest,
                                onOpenConfig = { currentTab = AppTab.CONFIG },
                                modifier = contentModifier
                            )

                            AppTab.CONFIG -> ConfigScreen(
                                uiState = uiState,
                                strings = strings,
                                onSelectProfile = viewModel::selectProfile,
                                onSaveProfile = viewModel::saveProfile,
                                onDeleteProfile = viewModel::deleteProfile,
                                onResetDefault = viewModel::resetDefaultProfile,
                                onSetLanguage = viewModel::setLanguage,
                                modifier = contentModifier
                            )

                            AppTab.LOGS -> LogsScreen(
                                logs = uiState.logs,
                                strings = strings,
                                onClearLogs = viewModel::clearLogs,
                                modifier = contentModifier
                            )
                        }
                    }
                }
            }
        }
    }
}
