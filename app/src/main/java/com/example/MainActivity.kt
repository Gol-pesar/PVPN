package com.example

import android.Manifest
import android.app.Activity
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color as AndroidColor
import android.net.Uri
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.model.AppLanguage
import com.example.model.AppThemeMode
import com.example.model.TunnelMode
import com.example.ui.VpnViewModel
import com.example.ui.components.BatteryOptimizationGate
import com.example.ui.components.QrCameraScannerDialog
import com.example.ui.components.UpdateAvailableDialog
import com.example.ui.components.isBatteryOptimizationDisabled
import com.example.ui.components.launchBatteryOptimizationExemption
import com.example.ui.i18n.stringsFor
import com.example.ui.screens.ConfigScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.LogsScreen
import com.example.ui.theme.LeopardPatternBackground
import com.example.ui.theme.LocalPalaNgColors
import com.example.ui.theme.PalaNgTheme
import com.example.util.QrCodeUtils
import com.example.util.UpdateChecker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class AppTab {
    CONNECT,
    CONFIG,
    LOGS
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
        )
        setContent {
            PngVpnApp(
                onUpdateSystemBars = { isDark ->
                    enableEdgeToEdge(
                        statusBarStyle = if (isDark) {
                            SystemBarStyle.dark(AndroidColor.TRANSPARENT)
                        } else {
                            SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
                        },
                        navigationBarStyle = if (isDark) {
                            SystemBarStyle.dark(AndroidColor.TRANSPARENT)
                        } else {
                            SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
                        }
                    )
                }
            )
        }
    }
}

@Composable
private fun PngVpnApp(
    onUpdateSystemBars: (Boolean) -> Unit,
    viewModel: VpnViewModel = viewModel()
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val coroutineScope = rememberCoroutineScope()
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    val isSystemDark = isSystemInDarkTheme()
    val isDarkTheme = when (uiState.settings.themeMode) {
        AppThemeMode.LIGHT -> false
        AppThemeMode.DARK -> true
        AppThemeMode.SYSTEM -> isSystemDark
    }

    LaunchedEffect(isDarkTheme) {
        onUpdateSystemBars(isDarkTheme)
    }

    val strings = remember(uiState.settings.language) {
        stringsFor(uiState.settings.language)
    }
    val layoutDir = if (uiState.settings.language == AppLanguage.PERSIAN) {
        LayoutDirection.Rtl
    } else {
        LayoutDirection.Ltr
    }

    var isBatteryExempt by remember {
        mutableStateOf(isBatteryOptimizationDisabled(context))
    }

    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                isBatteryExempt = isBatteryOptimizationDisabled(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    var currentTab by rememberSaveable { mutableStateOf(AppTab.CONNECT) }
    var pendingConnectMode by remember { mutableStateOf<TunnelMode?>(null) }
    var showQrScanner by remember { mutableStateOf(false) }
    var showUpdateDialog by remember { mutableStateOf(false) }

    fun openExternalUrl(url: String) {
        runCatching {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }
    }

    fun importAmirRawText(rawText: String, showEmptyAsInvalid: Boolean = true) {
        val trimmed = rawText.trim()
        if (trimmed.isEmpty()) {
            Toast.makeText(
                context,
                if (showEmptyAsInvalid) strings.importInvalidError else strings.clipboardEmptyError,
                Toast.LENGTH_SHORT
            ).show()
            return
        }
        val count = viewModel.importAmirConfigText(trimmed)
        if (count > 0) {
            Toast.makeText(context, "${strings.importSuccessMsg} ($count)", Toast.LENGTH_SHORT).show()
        } else {
            Toast.makeText(context, strings.importInvalidError, Toast.LENGTH_LONG).show()
        }
    }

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

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            showQrScanner = true
        } else {
            Toast.makeText(context, strings.cameraPermissionDenied, Toast.LENGTH_SHORT).show()
        }
    }

    val qrPhotoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            coroutineScope.launch {
                val decoded = withContext(Dispatchers.IO) {
                    QrCodeUtils.decodeQrFromUri(context, uri)
                }
                if (decoded != null) {
                    importAmirRawText(decoded, showEmptyAsInvalid = true)
                } else {
                    Toast.makeText(context, strings.qrNotFoundError, Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    fun handleRequestScanQr() {
        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED
        if (granted) {
            showQrScanner = true
        } else {
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    fun handlePickQrFromGallery() {
        qrPhotoPickerLauncher.launch(
            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
        )
    }

    fun handleImportFromClipboard() {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val clip = cm.primaryClip
        val text = if (clip != null && clip.itemCount > 0) {
            clip.getItemAt(0).coerceToText(context)?.toString().orEmpty()
        } else {
            ""
        }
        importAmirRawText(text, showEmptyAsInvalid = false)
    }

    fun handleManualCheckUpdates() {
        viewModel.checkForUpdates { result ->
            result.fold(
                onSuccess = { info ->
                    if (info != null) {
                        showUpdateDialog = true
                    } else {
                        Toast.makeText(context, strings.upToDateMsg, Toast.LENGTH_SHORT).show()
                    }
                },
                onFailure = {
                    Toast.makeText(context, strings.updateCheckError, Toast.LENGTH_SHORT).show()
                }
            )
        }
    }

    fun handleToggleConnection() {
        if (uiState.isConnected || uiState.isConnecting) {
            viewModel.disconnectVpn(context)
            return
        }
        // Mandatory battery optimization check
        val exemptNow = isBatteryOptimizationDisabled(context)
        isBatteryExempt = exemptNow
        if (!exemptNow) {
            launchBatteryOptimizationExemption(context)
            return
        }
        // Require at least one configured AMIR profile (default config removed)
        if (uiState.activeProfile == null) {
            Toast.makeText(context, strings.noConfigConnectError, Toast.LENGTH_SHORT).show()
            currentTab = AppTab.CONFIG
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

    PalaNgTheme(darkTheme = isDarkTheme) {
        val colors = LocalPalaNgColors.current
        CompositionLocalProvider(LocalLayoutDirection provides layoutDir) {
            Box(modifier = Modifier.fillMaxSize()) {
                LeopardPatternBackground(isDark = isDarkTheme)

                BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                    val useRail = maxWidth >= 600.dp

                    Scaffold(
                        modifier = Modifier.fillMaxSize(),
                        containerColor = Color.Transparent,
                        contentWindowInsets = WindowInsets.safeDrawing,
                        bottomBar = {
                            if (!useRail) {
                                NavigationBar(
                                    containerColor = colors.navBarBg,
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
                                                selectedIconColor = colors.pumpkinText,
                                                selectedTextColor = colors.pumpkinText,
                                                indicatorColor = colors.pumpkinContainer,
                                                unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                                unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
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
                                    containerColor = colors.navBarBg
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
                                                selectedIconColor = colors.pumpkinText,
                                                selectedTextColor = colors.pumpkinText,
                                                indicatorColor = colors.pumpkinContainer,
                                                unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                                unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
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
                                        onToggleTheme = { viewModel.toggleLightDark(isDarkTheme) },
                                        onOpenUpdateDialog = { showUpdateDialog = true },
                                        onDismissUpdateBanner = viewModel::dismissUpdateBanner,
                                        modifier = contentModifier
                                    )

                                    AppTab.CONFIG -> ConfigScreen(
                                        uiState = uiState,
                                        strings = strings,
                                        isBatteryExempt = isBatteryExempt,
                                        onSelectProfile = viewModel::selectProfile,
                                        onSaveProfile = viewModel::saveProfile,
                                        onDeleteProfile = viewModel::deleteProfile,
                                        onSetLanguage = viewModel::setLanguage,
                                        onSetThemeMode = viewModel::setThemeMode,
                                        onSetPerAppProxy = viewModel::setPerAppProxy,
                                        onExportAmirUri = viewModel::exportAmirConfig,
                                        onImportClipboard = ::handleImportFromClipboard,
                                        onRequestScanQr = ::handleRequestScanQr,
                                        onRequestPickQrFromGallery = ::handlePickQrFromGallery,
                                        onOpenBatterySettings = {
                                            launchBatteryOptimizationExemption(context)
                                        },
                                        onCheckUpdates = ::handleManualCheckUpdates,
                                        onOpenReleasesPage = { openExternalUrl(UpdateChecker.RELEASES_PAGE_URL) },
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

                // Mandatory Battery Optimization Exemption Gate
                if (!isBatteryExempt) {
                    BatteryOptimizationGate(
                        strings = strings,
                        onRequestDisable = { launchBatteryOptimizationExemption(context) },
                        onRecheck = { isBatteryExempt = isBatteryOptimizationDisabled(context) }
                    )
                }

                // Live CameraX QR Scanner Dialog
                if (showQrScanner) {
                    QrCameraScannerDialog(
                        strings = strings,
                        onQrDecoded = { decoded ->
                            showQrScanner = false
                            importAmirRawText(decoded, showEmptyAsInvalid = true)
                        },
                        onPickFromGallery = ::handlePickQrFromGallery,
                        onDismiss = { showQrScanner = false }
                    )
                }

                // GitHub Releases Update Dialog
                val updateInfo = uiState.updateState.availableUpdate
                if (showUpdateDialog && updateInfo != null) {
                    UpdateAvailableDialog(
                        updateInfo = updateInfo,
                        strings = strings,
                        onDownloadClick = { url ->
                            showUpdateDialog = false
                            openExternalUrl(url)
                        },
                        onDismiss = { showUpdateDialog = false }
                    )
                }
            }
        }
    }
}
