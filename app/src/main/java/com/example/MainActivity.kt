package com.example

import android.Manifest
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.BrightnessAuto
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.model.AmirConfigCodec
import com.example.model.AppLang
import com.example.model.ThemePref
import com.example.model.TunnelMode
import com.example.model.VpnProfile
import com.example.model.VpnState
import com.example.ui.VpnViewModel
import com.example.ui.components.Amir2ProxyPickerDialog
import com.example.ui.components.CleanIpScannerDialog
import com.example.ui.components.PerAppProxyDialog
import com.example.ui.components.QrExportDialog
import com.example.ui.components.QrScannerDialog
import com.example.ui.components.ThemePickerDialog
import com.example.ui.components.UpdateDialog
import com.example.ui.components.buildBatteryExemptionIntent
import com.example.ui.components.isBatteryOptimizationIgnored
import com.example.ui.i18n.stringsFor
import com.example.ui.screens.ConfigsScreen
import com.example.ui.screens.GuideScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.LogsScreen
import com.example.ui.screens.SUB_FILTER_ALL
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.SignupScreen
import com.example.ui.theme.DisplayFont
import com.example.ui.theme.LeopardBackdrop
import com.example.ui.theme.PalangTheme
import com.example.vpn.PalangTileService
import com.example.vpn.WorkerVpnService
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    private val autoConnectSignal = mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        consumeTileIntent(intent)
        setContent {
            PalangApp(autoConnectTrigger = autoConnectSignal.intValue)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        consumeTileIntent(intent)
    }

    private fun consumeTileIntent(intent: Intent?) {
        if (intent?.getBooleanExtra(PalangTileService.EXTRA_AUTO_CONNECT, false) == true) {
            intent.removeExtra(PalangTileService.EXTRA_AUTO_CONNECT)
            autoConnectSignal.intValue += 1
        }
    }
}

@Composable
private fun PalangApp(
    autoConnectTrigger: Int = 0,
    vm: VpnViewModel = viewModel()
) {
    val context = LocalContext.current
    val view = LocalView.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val snackbar = remember { SnackbarHostState() }
    val uiScope = rememberCoroutineScope()

    val settings by vm.settings.collectAsState()
    val vpnState by vm.vpnState.collectAsState()
    val stats by vm.stats.collectAsState()
    val logs by vm.logs.collectAsState()
    val isInternetAvailable by vm.isInternetAvailable.collectAsState()
    val isPinging by vm.isPinging.collectAsState()
    val realDelayError by vm.realDelayError.collectAsState()
    val configLatencies by vm.configLatencies.collectAsState()
    val isTestingAllLatencies by vm.isTestingAllLatencies.collectAsState()
    val isFindingFastest by vm.isFindingFastest.collectAsState()
    val cleanIpScanState by vm.cleanIpScanState.collectAsState()
    val geoLocation by vm.geoLocation.collectAsState()
    val isTestingGeo by vm.isTestingGeo.collectAsState()
    val geoError by vm.geoError.collectAsState()
    val availableUpdate by vm.availableUpdate.collectAsState()
    val isCheckingUpdate by vm.isCheckingUpdate.collectAsState()
    val updateStatusMsg by vm.updateStatusMsg.collectAsState()
    val updateDismissed by vm.updateDismissed.collectAsState()
    val signupState by vm.signupState.collectAsState()
    val updatingSubscriptionId by vm.updatingSubscriptionId.collectAsState()

    val strings = remember(settings.lang) { stringsFor(settings.lang) }
    val layoutDir = if (settings.lang == AppLang.FA) LayoutDirection.Rtl else LayoutDirection.Ltr
    val isDark = when (settings.themePref) {
        ThemePref.DARK -> true
        ThemePref.LIGHT -> false
        ThemePref.SYSTEM -> isSystemInDarkTheme()
    }

    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            val controller = WindowCompat.getInsetsController(window, view)
            controller.isAppearanceLightStatusBars = !isDark
            controller.isAppearanceLightNavigationBars = !isDark
        }
    }

    var selectedTab by remember { mutableIntStateOf(0) }
    var selectedSubFilter by remember { mutableStateOf(SUB_FILTER_ALL) }
    var qrImportSubId by remember { mutableStateOf("") }
    var batteryExempt by remember { mutableStateOf(isBatteryOptimizationIgnored(context)) }
    var pendingConnectAfterNotif by remember { mutableStateOf(false) }
    var pendingVpnModeForPerm by remember { mutableStateOf<TunnelMode?>(null) }
    var pendingRestartAfterPerm by remember { mutableStateOf(false) }
    var showQrScanner by remember { mutableStateOf(false) }
    var exportQrProfile by remember { mutableStateOf<VpnProfile?>(null) }
    var showPerAppDialog by remember { mutableStateOf(false) }
    var showUpdateDialog by remember { mutableStateOf(false) }
    var showThemePicker by remember { mutableStateOf(false) }
    var showHomeAmir2Picker by remember { mutableStateOf(false) }
    var showCleanIpScanner by remember { mutableStateOf(false) }
    var showSettingsLogs by remember { mutableStateOf(false) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                batteryExempt = isBatteryOptimizationIgnored(context)
                vm.refreshInternetState()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val startServiceWithMode: (TunnelMode, Boolean) -> Unit = { mode, isRestart ->
        val intent = if (isRestart) {
            WorkerVpnService.createRestartIntent(context, mode)
        } else {
            WorkerVpnService.createConnectIntent(context, mode)
        }
        runCatching {
            ContextCompat.startForegroundService(context, intent)
        }.onFailure { err ->
            uiScope.launch {
                snackbar.showSnackbar(err.message ?: strings.statusError)
            }
        }
    }

    val vpnPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val mode = pendingVpnModeForPerm ?: settings.tunnelMode
        val restart = pendingRestartAfterPerm
        pendingVpnModeForPerm = null
        pendingRestartAfterPerm = false
        if (result.resultCode == Activity.RESULT_OK) {
            startServiceWithMode(mode, restart)
        }
    }

    val proceedToVpnConnect: (TunnelMode, Boolean) -> Unit = { mode, isRestart ->
        if (mode == TunnelMode.VPN_AND_SOCKS5) {
            val prepare = runCatching { VpnService.prepare(context) }.getOrNull()
            if (prepare != null) {
                pendingVpnModeForPerm = mode
                pendingRestartAfterPerm = isRestart
                runCatching { vpnPermLauncher.launch(prepare) }.onFailure { err ->
                    pendingVpnModeForPerm = null
                    pendingRestartAfterPerm = false
                    uiScope.launch { snackbar.showSnackbar(err.message ?: strings.statusError) }
                }
            } else {
                startServiceWithMode(mode, isRestart)
            }
        } else {
            startServiceWithMode(mode, isRestart)
        }
    }

    val restartVpnIfActive: (TunnelMode?) -> Unit = { overrideMode ->
        if (vpnState is VpnState.Connected || vpnState is VpnState.Connecting) {
            val targetMode = overrideMode ?: settings.tunnelMode
            proceedToVpnConnect(targetMode, true)
            uiScope.launch {
                snackbar.showSnackbar(strings.vpnRestartingOnChangeToast)
            }
        }
    }

    val notifPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ ->
        if (pendingConnectAfterNotif) {
            pendingConnectAfterNotif = false
            proceedToVpnConnect(settings.tunnelMode, false)
        }
    }

    val batteryLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        batteryExempt = isBatteryOptimizationIgnored(context)
    }

    val exportBackupLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        vm.exportBackupJson { res ->
            uiScope.launch {
                res.fold(
                    onSuccess = { json ->
                        val written = withContext(Dispatchers.IO) {
                            runCatching {
                                context.contentResolver.openOutputStream(uri)?.use { out ->
                                    out.write(json.toByteArray(Charsets.UTF_8))
                                    out.flush()
                                } ?: error("Cannot open output stream")
                            }
                        }
                        snackbar.showSnackbar(
                            if (written.isSuccess) strings.settingsBackupExportedToast
                            else "${strings.settingsBackupFailedToast}: ${written.exceptionOrNull()?.message.orEmpty()}"
                        )
                    },
                    onFailure = { err ->
                        snackbar.showSnackbar("${strings.settingsBackupFailedToast}: ${err.message.orEmpty()}")
                    }
                )
            }
        }
    }

    val importBackupLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        uiScope.launch {
            val raw = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        input.bufferedReader(Charsets.UTF_8).readText()
                    } ?: error("Cannot read backup file")
                }
            }
            raw.fold(
                onSuccess = { text ->
                    vm.importBackupJson(text) { restoreRes ->
                        uiScope.launch {
                            restoreRes.fold(
                                onSuccess = { summary ->
                                    snackbar.showSnackbar(
                                        "${strings.settingsBackupImportedToast} (${summary.profileCount})"
                                    )
                                    restartVpnIfActive(null)
                                },
                                onFailure = { err ->
                                    snackbar.showSnackbar("${strings.settingsBackupFailedToast}: ${err.message.orEmpty()}")
                                }
                            )
                        }
                    }
                },
                onFailure = { err ->
                    snackbar.showSnackbar("${strings.settingsBackupFailedToast}: ${err.message.orEmpty()}")
                }
            )
        }
    }

    val startConnectFlow: () -> Unit = {
        if (settings.activeProfile == null) {
            selectedTab = 1
            uiScope.launch { snackbar.showSnackbar(strings.noConfigBody) }
        } else {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
                PackageManager.PERMISSION_GRANTED
            ) {
                pendingConnectAfterNotif = true
                runCatching {
                    notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                }.onFailure {
                    pendingConnectAfterNotif = false
                    proceedToVpnConnect(settings.tunnelMode, false)
                }
            } else {
                proceedToVpnConnect(settings.tunnelMode, false)
            }
        }
    }

    val onToggleConnect: () -> Unit = {
        if (vpnState is VpnState.Connected || vpnState is VpnState.Connecting) {
            runCatching {
                context.startService(WorkerVpnService.createDisconnectIntent(context))
            }
        } else {
            startConnectFlow()
        }
    }

    LaunchedEffect(autoConnectTrigger) {
        if (autoConnectTrigger > 0 && vpnState !is VpnState.Connected && vpnState !is VpnState.Connecting) {
            selectedTab = 0
            startConnectFlow()
        }
    }

    BackHandler(enabled = selectedTab != 0 && !showSettingsLogs) {
        selectedTab = 0
    }

    PalangTheme(themePref = settings.themePref, colorTheme = settings.colorTheme) {
        CompositionLocalProvider(LocalLayoutDirection provides layoutDir) {
            LeopardBackdrop(isDark = isDark) {
                Scaffold(
                    containerColor = Color.Transparent,
                    contentWindowInsets = WindowInsets(0, 0, 0, 0),
                    snackbarHost = { SnackbarHost(snackbar) },
                    topBar = {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .statusBarsPadding()
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Image(
                                    painter = painterResource(id = R.drawable.ic_palang_logo_fg),
                                    contentDescription = strings.brandTitle,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .size(42.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .border(
                                            width = 1.dp,
                                            color = MaterialTheme.colorScheme.outline.copy(alpha = 0.65f),
                                            shape = RoundedCornerShape(12.dp)
                                        )
                                )
                                Column {
                                    Text(
                                        text = strings.brandTitle,
                                        style = MaterialTheme.typography.headlineSmall.copy(
                                            fontFamily = DisplayFont,
                                            fontWeight = FontWeight.Bold
                                        ),
                                        color = MaterialTheme.colorScheme.onBackground
                                    )
                                    Text(
                                        text = strings.brandSubtitle,
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontFamily = DisplayFont,
                                            letterSpacing = 2.5.sp,
                                            fontWeight = FontWeight.SemiBold
                                        ),
                                        color = MaterialTheme.colorScheme.secondary
                                    )
                                }
                            }

                            Row(verticalAlignment = Alignment.CenterVertically) {
                                TextButton(
                                    onClick = { vm.toggleLang() },
                                    modifier = Modifier.testTag("toggle_lang_button")
                                ) {
                                    Text(
                                        text = if (settings.lang == AppLang.FA) "EN" else "فا",
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onBackground
                                    )
                                }
                                IconButton(
                                    onClick = { showThemePicker = true },
                                    modifier = Modifier.testTag("open_color_theme_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Palette,
                                        contentDescription = strings.colorThemeButtonDesc,
                                        tint = MaterialTheme.colorScheme.secondary
                                    )
                                }
                                val (themeIcon, themeDesc) = when (settings.themePref) {
                                    ThemePref.SYSTEM -> Icons.Filled.BrightnessAuto to strings.themeSystemDesc
                                    ThemePref.DARK -> Icons.Filled.DarkMode to strings.themeDarkDesc
                                    ThemePref.LIGHT -> Icons.Filled.LightMode to strings.themeLightDesc
                                }
                                IconButton(
                                    onClick = { vm.cycleTheme() },
                                    modifier = Modifier.testTag("toggle_theme_button")
                                ) {
                                    Icon(
                                        imageVector = themeIcon,
                                        contentDescription = themeDesc,
                                        tint = MaterialTheme.colorScheme.secondary
                                    )
                                }
                            }
                        }
                    },
                    bottomBar = {
                        NavigationBar(
                            containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.98f)
                        ) {
                            NavigationBarItem(
                                selected = selectedTab == 0,
                                onClick = {
                                    showSettingsLogs = false
                                    selectedTab = 0
                                },
                                icon = { Icon(Icons.Filled.PowerSettingsNew, contentDescription = strings.navHome) },
                                label = { Text(strings.navHome, maxLines = 1) },
                                modifier = Modifier.testTag("nav_home")
                            )
                            NavigationBarItem(
                                selected = selectedTab == 1,
                                onClick = {
                                    showSettingsLogs = false
                                    selectedTab = 1
                                },
                                icon = { Icon(Icons.Filled.Tune, contentDescription = strings.navConfigs) },
                                label = { Text(strings.navConfigs, maxLines = 1) },
                                modifier = Modifier.testTag("nav_configs")
                            )
                            NavigationBarItem(
                                selected = selectedTab == 2,
                                onClick = {
                                    showSettingsLogs = false
                                    selectedTab = 2
                                },
                                icon = { Icon(Icons.Filled.CloudUpload, contentDescription = strings.navSignup) },
                                label = { Text(strings.navSignup, maxLines = 1) },
                                modifier = Modifier.testTag("nav_signup")
                            )
                            NavigationBarItem(
                                selected = selectedTab == 3,
                                onClick = {
                                    showSettingsLogs = false
                                    selectedTab = 3
                                },
                                icon = { Icon(Icons.Filled.Settings, contentDescription = strings.navSettings) },
                                label = { Text(strings.navSettings, maxLines = 1) },
                                modifier = Modifier.testTag("nav_settings")
                            )
                            NavigationBarItem(
                                selected = selectedTab == 4,
                                onClick = {
                                    showSettingsLogs = false
                                    selectedTab = 4
                                },
                                icon = { Icon(Icons.AutoMirrored.Filled.MenuBook, contentDescription = strings.navGuide) },
                                label = { Text(strings.navGuide, maxLines = 1) },
                                modifier = Modifier.testTag("nav_guide")
                            )
                        }
                    }
                ) { innerPadding ->
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding)
                    ) {
                        when (selectedTab) {
                            0 -> HomeScreen(
                                isDark = isDark,
                                lang = settings.lang,
                                strings = strings,
                                vpnState = vpnState,
                                stats = stats,
                                activeProfile = settings.activeProfile,
                                isInternetAvailable = isInternetAvailable,
                                isPinging = isPinging,
                                realDelayError = realDelayError,
                                geoLocation = geoLocation,
                                isTestingGeo = isTestingGeo,
                                geoError = geoError,
                                batteryExempt = batteryExempt,
                                availableUpdate = availableUpdate,
                                updateDismissed = updateDismissed,
                                onToggleConnect = onToggleConnect,
                                onToggleUseCleanIp = { enabled ->
                                    vm.setActiveProfileUseCleanIp(enabled) {
                                        restartVpnIfActive(null)
                                    }
                                },
                                onOpenCleanIpScanner = { showCleanIpScanner = true },
                                onPickAmir2Proxy = { showHomeAmir2Picker = true },
                                onSelectNat64Prefix = { prefix ->
                                    vm.setActiveProfileNat64Prefix(prefix) {
                                        restartVpnIfActive(null)
                                    }
                                },
                                onTestPing = { vm.testActiveProfileLatency() },
                                onTestGeoLocation = { vm.testConnectionLocation() },
                                onRequestBatteryExempt = {
                                    runCatching { batteryLauncher.launch(buildBatteryExemptionIntent(context)) }
                                },
                                onOpenUpdateDialog = { showUpdateDialog = true },
                                onDismissUpdate = { vm.dismissUpdateBanner() },
                                onOpenConfigs = { selectedTab = 1 },
                                onOpenTelegramSocks = { port ->
                                    val tgUri = Uri.parse("tg://socks?server=127.0.0.1&port=$port")
                                    val opened = runCatching {
                                        context.startActivity(Intent(Intent.ACTION_VIEW, tgUri))
                                    }.isSuccess
                                    if (!opened) {
                                        copyToClipboard(context, "127.0.0.1:$port")
                                        uiScope.launch {
                                            snackbar.showSnackbar("${strings.telegramNotFoundToast}: 127.0.0.1:$port")
                                        }
                                    }
                                }
                            )

                            1 -> ConfigsScreen(
                                isDark = isDark,
                                lang = settings.lang,
                                strings = strings,
                                profiles = settings.profiles,
                                subscriptions = settings.subscriptions,
                                activeProfileId = settings.activeProfile?.id.orEmpty(),
                                selectedSubscriptionFilter = selectedSubFilter,
                                updatingSubscriptionId = updatingSubscriptionId,
                                configLatencies = configLatencies,
                                isTestingAllLatencies = isTestingAllLatencies,
                                isFindingFastest = isFindingFastest,
                                onSelectSubscriptionFilter = { selectedSubFilter = it },
                                onSelectProfile = { vm.selectProfile(it) },
                                onSaveProfile = { vm.saveProfile(it) },
                                onDeleteProfile = { vm.deleteProfile(it) },
                                onSaveSubscription = { sub, shouldFetch ->
                                    vm.saveSubscription(sub)
                                    if (shouldFetch && sub.url.isNotBlank()) {
                                        vm.refreshSubscription(sub) { res ->
                                            uiScope.launch {
                                                res.fold(
                                                    onSuccess = { count ->
                                                        snackbar.showSnackbar("${strings.subUpdatedToast} ($count)")
                                                    },
                                                    onFailure = { err ->
                                                        snackbar.showSnackbar("${strings.subUpdateFailedToast}: ${err.message.orEmpty()}")
                                                    }
                                                )
                                            }
                                        }
                                    }
                                },
                                onRefreshSubscription = { sub ->
                                    vm.refreshSubscription(sub) { res ->
                                        uiScope.launch {
                                            res.fold(
                                                onSuccess = { count ->
                                                    snackbar.showSnackbar("${strings.subUpdatedToast} ($count)")
                                                },
                                                onFailure = { err ->
                                                    snackbar.showSnackbar("${strings.subUpdateFailedToast}: ${err.message.orEmpty()}")
                                                }
                                            )
                                        }
                                    }
                                },
                                onDeleteSubscription = { subId, deleteConfigs ->
                                    vm.deleteSubscription(subId, deleteProfiles = deleteConfigs)
                                    if (selectedSubFilter == subId) {
                                        selectedSubFilter = SUB_FILTER_ALL
                                    }
                                },
                                onTestConfigLatency = { vm.testConfigRealDelay(it) },
                                onTestAllLatencies = { targetList ->
                                    vm.testAllConfigsRealDelay(targetProfiles = targetList) { working ->
                                        uiScope.launch {
                                            if (working > 0) {
                                                snackbar.showSnackbar(strings.sortedByLatencyToast)
                                            }
                                        }
                                    }
                                },
                                onConnectFastest = { targetList ->
                                    vm.findAndSelectFastestConfig(targetList) { best ->
                                        if (best != null) {
                                            selectedTab = 0
                                            val isRunning = vpnState is VpnState.Connected || vpnState is VpnState.Connecting
                                            proceedToVpnConnect(settings.tunnelMode, isRunning)
                                            uiScope.launch {
                                                snackbar.showSnackbar("${strings.fastestConnectedToast}: ${best.name}")
                                            }
                                        } else {
                                            uiScope.launch {
                                                snackbar.showSnackbar(strings.noWorkingConfigToast)
                                            }
                                        }
                                    }
                                },
                                onRemoveFailedConfigs = { scopeIds ->
                                    vm.removeFailedConfigs(scopeProfileIds = scopeIds) { removed ->
                                        if (removed > 0) {
                                            uiScope.launch {
                                                snackbar.showSnackbar("${strings.removedDeadConfigsToast} ($removed)")
                                            }
                                        }
                                    }
                                },
                                onOpenCleanIpScanner = { showCleanIpScanner = true },
                                onImportClipboard = { targetSubId ->
                                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                    val clip = cm?.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
                                    val count = vm.importFromText(clip, subscriptionId = targetSubId)
                                    uiScope.launch {
                                        snackbar.showSnackbar(
                                            if (count > 0) "${strings.importedToast} ($count)" else strings.invalidConfigToast
                                        )
                                    }
                                },
                                onOpenQrScanner = { targetSubId ->
                                    qrImportSubId = targetSubId
                                    showQrScanner = true
                                },
                                onCopyProfileUri = { profile ->
                                    val uri = AmirConfigCodec.encode(profile)
                                    copyToClipboard(context, uri)
                                    uiScope.launch { snackbar.showSnackbar(strings.copiedToast) }
                                },
                                onExportProfileQr = { exportQrProfile = it }
                            )

                            2 -> SignupScreen(
                                isDark = isDark,
                                lang = settings.lang,
                                strings = strings,
                                state = signupState,
                                onAcknowledgeNotice = { vm.acknowledgeSignupNotice() },
                                onUpdateToken = { vm.updateSignupToken(it) },
                                onSelectAccount = { vm.selectSignupAccount(it) },
                                onVerifyToken = { vm.verifyCloudflareToken(it) },
                                onSelectPreset = { vm.selectSignupPreset(it) },
                                onUpdateWorkerName = { vm.updateSignupWorkerName(it) },
                                onUpdateWorkerUrl = { vm.updateSignupWorkerUrl(it) },
                                onUpdateAuthValue = { vm.updateSignupAuthValue(it) },
                                onGenerateUuid = { vm.generateSignupUuid() },
                                onUpdateProxyIp = { vm.updateSignupProxyIp(it) },
                                onUpdateNat64Prefix = { vm.updateSignupNat64Prefix(it) },
                                onSelectAzureRegion = { vm.selectSignupAzureRegion(it) },
                                onUpdateCustomAzureRegion = { vm.updateSignupCustomAzureRegion(it) },
                                onDeployWorker = { vm.deployCloudflareWorker() },
                                onGoConnect = {
                                    selectedTab = 0
                                    uiScope.launch {
                                        snackbar.showSnackbar(strings.signupImportedAndActiveToast)
                                    }
                                },
                                onViewConfigs = { savedSubId ->
                                    if (!savedSubId.isNullOrBlank()) {
                                        selectedSubFilter = savedSubId
                                    }
                                    selectedTab = 1
                                },
                                onCopyText = { text ->
                                    copyToClipboard(context, text)
                                    uiScope.launch { snackbar.showSnackbar(strings.copiedToast) }
                                },
                                onShowMessage = { msg ->
                                    uiScope.launch { snackbar.showSnackbar(msg) }
                                }
                            )

                            3 -> if (showSettingsLogs) {
                                LogsScreen(
                                    isDark = isDark,
                                    strings = strings,
                                    logs = logs,
                                    onClearLogs = { vm.clearLogs() },
                                    onBack = { showSettingsLogs = false },
                                    onCopyLogs = { text ->
                                        copyToClipboard(context, text)
                                        uiScope.launch { snackbar.showSnackbar(strings.logsCopiedToast) }
                                    }
                                )
                            } else {
                                SettingsScreen(
                                    isDark = isDark,
                                    strings = strings,
                                    vpnState = vpnState,
                                    tunnelMode = settings.tunnelMode,
                                    allowLan = settings.allowLan,
                                    bypassIran = settings.bypassIran,
                                    autoReconnect = settings.autoReconnect,
                                    autoFailover = settings.autoFailover,
                                    upstreamProxy = settings.upstreamProxy,
                                    activeProfile = settings.activeProfile,
                                    perAppMode = settings.perAppMode,
                                    perAppCount = settings.perAppPackages.size,
                                    isCheckingUpdate = isCheckingUpdate,
                                    updateStatusMsg = updateStatusMsg,
                                    logsCount = logs.size,
                                    onSelectMode = { mode ->
                                        vm.setTunnelMode(mode) {
                                            restartVpnIfActive(mode)
                                        }
                                    },
                                    onToggleAllowLan = { enabled ->
                                        vm.setAllowLan(enabled) {
                                            restartVpnIfActive(null)
                                        }
                                    },
                                    onToggleBypassIran = { enabled ->
                                        vm.setBypassIran(enabled) {
                                            restartVpnIfActive(null)
                                        }
                                    },
                                    onToggleAutoReconnect = { enabled ->
                                        vm.setAutoReconnect(enabled) {
                                            restartVpnIfActive(null)
                                        }
                                    },
                                    onToggleAutoFailover = { enabled ->
                                        vm.setAutoFailover(enabled) {
                                            restartVpnIfActive(null)
                                        }
                                    },
                                    onToggleUpstreamProxy = { enabled ->
                                        val hasValidEndpoint = settings.upstreamProxy.host.isNotBlank() &&
                                            settings.upstreamProxy.port in 1..65535
                                        vm.setUpstreamProxyEnabled(enabled) {
                                            if (!enabled || hasValidEndpoint) {
                                                restartVpnIfActive(null)
                                            }
                                        }
                                    },
                                    onSaveUpstreamProxy = { config ->
                                        vm.setUpstreamProxy(config) {
                                            uiScope.launch {
                                                snackbar.showSnackbar(strings.settingsUpstreamSavedToast)
                                            }
                                            restartVpnIfActive(null)
                                        }
                                    },
                                    onInvalidUpstreamInput = {
                                        uiScope.launch {
                                            snackbar.showSnackbar(strings.settingsUpstreamInvalidToast)
                                        }
                                    },
                                    onOpenPerAppDialog = { showPerAppDialog = true },
                                    onOpenLogs = { showSettingsLogs = true },
                                    onExportBackup = {
                                        val stamp = SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(Date())
                                        runCatching {
                                            exportBackupLauncher.launch("palang-backup-$stamp.json")
                                        }
                                    },
                                    onImportBackup = {
                                        runCatching {
                                            importBackupLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
                                        }
                                    },
                                    onCheckUpdates = { vm.checkForUpdates(silent = false) },
                                    onOpenPlayStore = {
                                        if (!openGooglePlayListing(context)) {
                                            uiScope.launch {
                                                snackbar.showSnackbar(strings.settingsPlayStoreOpenErrorToast)
                                            }
                                        }
                                    },
                                    onSharePlayStoreLink = {
                                        shareGooglePlayLink(
                                            context = context,
                                            chooserTitle = strings.settingsPlayStoreShareChooser,
                                            url = googlePlayStoreUrl()
                                        )
                                    },
                                    onCopyPlayStoreLink = {
                                        copyToClipboard(context, googlePlayStoreUrl())
                                        uiScope.launch {
                                            snackbar.showSnackbar(strings.settingsPlayStoreCopiedToast)
                                        }
                                    },
                                    onCopyText = { text ->
                                        copyToClipboard(context, text)
                                        uiScope.launch { snackbar.showSnackbar(strings.copiedToast) }
                                    }
                                )
                            }

                            else -> GuideScreen(
                                isDark = isDark,
                                lang = settings.lang,
                                strings = strings,
                                onOpenConfigs = {
                                    showSettingsLogs = false
                                    selectedTab = 1
                                },
                                onOpenSignup = {
                                    showSettingsLogs = false
                                    selectedTab = 2
                                },
                                onOpenLogsInSettings = {
                                    selectedTab = 3
                                    showSettingsLogs = true
                                },
                                onOpenPlayStore = {
                                    if (!openGooglePlayListing(context)) {
                                        uiScope.launch {
                                            snackbar.showSnackbar(strings.settingsPlayStoreOpenErrorToast)
                                        }
                                    }
                                }
                            )
                        }
                    }
                }
            }

            if (showThemePicker) {
                ThemePickerDialog(
                    isDark = isDark,
                    currentThemePref = settings.themePref,
                    currentColorTheme = settings.colorTheme,
                    strings = strings,
                    onSelectThemePref = { vm.setThemePref(it) },
                    onSelectColorTheme = { vm.setColorTheme(it) },
                    onDismiss = { showThemePicker = false }
                )
            }

            if (showCleanIpScanner) {
                CleanIpScannerDialog(
                    isDark = isDark,
                    strings = strings,
                    scanState = cleanIpScanState,
                    hasActiveProfile = settings.activeProfile != null,
                    hasAnyProfiles = settings.profiles.isNotEmpty(),
                    onStartScan = { vm.startCleanIpScan() },
                    onStopScan = { vm.stopCleanIpScan() },
                    onApplyToActive = { ip ->
                        vm.stopCleanIpScan()
                        showCleanIpScanner = false
                        vm.applyCleanIpToActive(ip) {
                            uiScope.launch {
                                snackbar.showSnackbar("${strings.cleanIpAppliedToast}: $ip")
                            }
                            restartVpnIfActive(null)
                        }
                    },
                    onApplyToAll = { ip ->
                        vm.stopCleanIpScan()
                        showCleanIpScanner = false
                        vm.applyCleanIpToAll(ip) {
                            uiScope.launch {
                                snackbar.showSnackbar("${strings.cleanIpAppliedToast}: $ip")
                            }
                            restartVpnIfActive(null)
                        }
                    },
                    onDismiss = { showCleanIpScanner = false }
                )
            }

            if (showHomeAmir2Picker && settings.activeProfile != null) {
                val active = settings.activeProfile!!
                Amir2ProxyPickerDialog(
                    isDark = isDark,
                    lang = settings.lang,
                    strings = strings,
                    initialDomain = active.proxyDomain,
                    currentProxyIp = active.proxyIp,
                    onSelectProxy = { proxyIp, domain ->
                        showHomeAmir2Picker = false
                        vm.setActiveProfileProxyIp(proxyIp, domain) {
                            restartVpnIfActive(null)
                        }
                    },
                    onDismiss = { showHomeAmir2Picker = false }
                )
            }

            exportQrProfile?.let { profile ->
                QrExportDialog(
                    profile = profile,
                    strings = strings,
                    onCopyLink = { uri ->
                        copyToClipboard(context, uri)
                        exportQrProfile = null
                        uiScope.launch { snackbar.showSnackbar(strings.copiedToast) }
                    },
                    onDismiss = { exportQrProfile = null }
                )
            }

            if (showQrScanner) {
                QrScannerDialog(
                    strings = strings,
                    onDecoded = { text ->
                        showQrScanner = false
                        val count = vm.importFromText(text, subscriptionId = qrImportSubId)
                        uiScope.launch {
                            snackbar.showSnackbar(
                                if (count > 0) "${strings.importedToast} ($count)" else strings.invalidConfigToast
                            )
                        }
                    },
                    onDismiss = { showQrScanner = false }
                )
            }

            if (showPerAppDialog) {
                PerAppProxyDialog(
                    initialMode = settings.perAppMode,
                    initialSelected = settings.perAppPackages,
                    strings = strings,
                    onSave = { mode, pkgs ->
                        showPerAppDialog = false
                        vm.setPerAppProxy(mode, pkgs) {
                            restartVpnIfActive(null)
                        }
                    },
                    onDismiss = { showPerAppDialog = false }
                )
            }

            if (showUpdateDialog && availableUpdate != null) {
                UpdateDialog(
                    update = availableUpdate!!,
                    strings = strings,
                    onDownload = { url ->
                        showUpdateDialog = false
                        runCatching {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                        }
                    },
                    onDismiss = { showUpdateDialog = false }
                )
            }
        }
    }
}

private fun copyToClipboard(context: Context, text: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    cm.setPrimaryClip(ClipData.newPlainText("PalaNG", text))
}

private fun googlePlayStoreUrl(): String =
    "https://play.google.com/store/apps/details?id=${BuildConfig.APPLICATION_ID}"

private fun openGooglePlayListing(context: Context): Boolean {
    val pkg = BuildConfig.APPLICATION_ID
    val marketIntent = Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$pkg")).apply {
        setPackage("com.android.vending")
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    if (runCatching { context.startActivity(marketIntent) }.isSuccess) {
        return true
    }
    val genericMarketIntent = Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$pkg")).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    if (runCatching { context.startActivity(genericMarketIntent) }.isSuccess) {
        return true
    }
    val webIntent = Intent(Intent.ACTION_VIEW, Uri.parse(googlePlayStoreUrl())).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    return runCatching { context.startActivity(webIntent) }.isSuccess
}

private fun shareGooglePlayLink(context: Context, chooserTitle: String, url: String) {
    val sendIntent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, url)
    }
    runCatching {
        context.startActivity(
            Intent.createChooser(sendIntent, chooserTitle).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        )
    }
}
