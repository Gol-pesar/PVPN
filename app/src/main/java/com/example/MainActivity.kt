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
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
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
import com.example.ui.components.PerAppProxyDialog
import com.example.ui.components.QrExportDialog
import com.example.ui.components.QrScannerDialog
import com.example.ui.components.ThemePickerDialog
import com.example.ui.components.UpdateDialog
import com.example.ui.components.buildBatteryExemptionIntent
import com.example.ui.components.isBatteryOptimizationIgnored
import com.example.ui.i18n.stringsFor
import com.example.ui.screens.ConfigsScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.LogsScreen
import com.example.ui.screens.SUB_FILTER_ALL
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.SignupScreen
import com.example.ui.theme.DisplayFont
import com.example.ui.theme.LeopardBackdrop
import com.example.ui.theme.PalangTheme
import com.example.vpn.WorkerVpnService
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            PalangApp()
        }
    }
}

@Composable
private fun PalangApp(vm: VpnViewModel = viewModel()) {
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
    var showQrScanner by remember { mutableStateOf(false) }
    var exportQrProfile by remember { mutableStateOf<VpnProfile?>(null) }
    var showPerAppDialog by remember { mutableStateOf(false) }
    var showUpdateDialog by remember { mutableStateOf(false) }
    var showThemePicker by remember { mutableStateOf(false) }
    var showHomeAmir2Picker by remember { mutableStateOf(false) }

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

    val startServiceNow: () -> Unit = {
        val intent = WorkerVpnService.createConnectIntent(context, settings.tunnelMode)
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
        if (result.resultCode == Activity.RESULT_OK) {
            startServiceNow()
        }
    }

    val proceedToVpnConnect: () -> Unit = {
        if (settings.tunnelMode == TunnelMode.VPN_AND_SOCKS5) {
            val prepare = runCatching { VpnService.prepare(context) }.getOrNull()
            if (prepare != null) {
                runCatching { vpnPermLauncher.launch(prepare) }.onFailure { err ->
                    uiScope.launch { snackbar.showSnackbar(err.message ?: strings.statusError) }
                }
            } else {
                startServiceNow()
            }
        } else {
            startServiceNow()
        }
    }

    val notifPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ ->
        if (pendingConnectAfterNotif) {
            pendingConnectAfterNotif = false
            proceedToVpnConnect()
        }
    }

    val batteryLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        batteryExempt = isBatteryOptimizationIgnored(context)
    }

    val onToggleConnect: () -> Unit = {
        if (vpnState is VpnState.Connected || vpnState is VpnState.Connecting) {
            runCatching {
                context.startService(WorkerVpnService.createDisconnectIntent(context))
            }
        } else if (settings.activeProfile == null) {
            selectedTab = 1
            uiScope.launch { snackbar.showSnackbar(strings.noConfigBody) }
        } else {
            // Sequence POST_NOTIFICATIONS before VpnService.prepare() so dialogs never collide on Android 13-16
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
                PackageManager.PERMISSION_GRANTED
            ) {
                pendingConnectAfterNotif = true
                runCatching {
                    notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                }.onFailure {
                    pendingConnectAfterNotif = false
                    proceedToVpnConnect()
                }
            } else {
                proceedToVpnConnect()
            }
        }
    }

    BackHandler(enabled = selectedTab != 0) {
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
                                onClick = { selectedTab = 0 },
                                icon = { Icon(Icons.Filled.PowerSettingsNew, contentDescription = strings.navHome) },
                                label = { Text(strings.navHome, maxLines = 1) },
                                modifier = Modifier.testTag("nav_home")
                            )
                            NavigationBarItem(
                                selected = selectedTab == 1,
                                onClick = { selectedTab = 1 },
                                icon = { Icon(Icons.Filled.Tune, contentDescription = strings.navConfigs) },
                                label = { Text(strings.navConfigs, maxLines = 1) },
                                modifier = Modifier.testTag("nav_configs")
                            )
                            NavigationBarItem(
                                selected = selectedTab == 2,
                                onClick = { selectedTab = 2 },
                                icon = { Icon(Icons.Filled.CloudUpload, contentDescription = strings.navSignup) },
                                label = { Text(strings.navSignup, maxLines = 1) },
                                modifier = Modifier.testTag("nav_signup")
                            )
                            NavigationBarItem(
                                selected = selectedTab == 3,
                                onClick = { selectedTab = 3 },
                                icon = { Icon(Icons.Filled.Settings, contentDescription = strings.navSettings) },
                                label = { Text(strings.navSettings, maxLines = 1) },
                                modifier = Modifier.testTag("nav_settings")
                            )
                            NavigationBarItem(
                                selected = selectedTab == 4,
                                onClick = { selectedTab = 4 },
                                icon = { Icon(Icons.AutoMirrored.Filled.ReceiptLong, contentDescription = strings.navLogs) },
                                label = { Text(strings.navLogs, maxLines = 1) },
                                modifier = Modifier.testTag("nav_logs")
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
                                    val wasConnected = vpnState is VpnState.Connected
                                    vm.setActiveProfileUseCleanIp(enabled) {
                                        if (wasConnected) startServiceNow()
                                    }
                                },
                                onPickAmir2Proxy = { showHomeAmir2Picker = true },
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
                                onTestAllLatencies = { vm.testAllConfigsRealDelay() },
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

                            3 -> SettingsScreen(
                                isDark = isDark,
                                strings = strings,
                                vpnState = vpnState,
                                tunnelMode = settings.tunnelMode,
                                allowLan = settings.allowLan,
                                upstreamProxy = settings.upstreamProxy,
                                activeProfile = settings.activeProfile,
                                perAppMode = settings.perAppMode,
                                perAppCount = settings.perAppPackages.size,
                                isCheckingUpdate = isCheckingUpdate,
                                updateStatusMsg = updateStatusMsg,
                                onSelectMode = { vm.setTunnelMode(it) },
                                onToggleAllowLan = { enabled ->
                                    val wasConnected = vpnState is VpnState.Connected
                                    vm.setAllowLan(enabled) {
                                        if (wasConnected) startServiceNow()
                                    }
                                },
                                onToggleUpstreamProxy = { enabled ->
                                    val wasConnected = vpnState is VpnState.Connected
                                    val hasValidEndpoint = settings.upstreamProxy.host.isNotBlank() &&
                                        settings.upstreamProxy.port in 1..65535
                                    vm.setUpstreamProxyEnabled(enabled) {
                                        if (wasConnected && (!enabled || hasValidEndpoint)) {
                                            startServiceNow()
                                        }
                                    }
                                },
                                onSaveUpstreamProxy = { config ->
                                    val wasConnected = vpnState is VpnState.Connected
                                    vm.setUpstreamProxy(config) {
                                        uiScope.launch {
                                            snackbar.showSnackbar(strings.settingsUpstreamSavedToast)
                                        }
                                        if (wasConnected) startServiceNow()
                                    }
                                },
                                onInvalidUpstreamInput = {
                                    uiScope.launch {
                                        snackbar.showSnackbar(strings.settingsUpstreamInvalidToast)
                                    }
                                },
                                onCopyHttpRelayWorker = {
                                    val uuid = settings.activeProfile?.uuid.orEmpty()
                                    val script = com.example.vpn.AmirHttpRelayWorker.generateScript(uuid)
                                    copyToClipboard(context, script)
                                    uiScope.launch {
                                        snackbar.showSnackbar(strings.settingsUpstreamWorkerCopiedToast)
                                    }
                                },
                                onOpenPerAppDialog = { showPerAppDialog = true },
                                onCheckUpdates = { vm.checkForUpdates(silent = false) },
                                onCopyText = { text ->
                                    copyToClipboard(context, text)
                                    uiScope.launch { snackbar.showSnackbar(strings.copiedToast) }
                                }
                            )

                            else -> LogsScreen(
                                isDark = isDark,
                                strings = strings,
                                logs = logs,
                                onClearLogs = { vm.clearLogs() }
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
                        val wasConnected = vpnState is VpnState.Connected
                        vm.setActiveProfileProxyIp(proxyIp, domain) {
                            if (wasConnected) startServiceNow()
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
                        vm.setPerAppProxy(mode, pkgs)
                        showPerAppDialog = false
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
    cm.setPrimaryClip(ClipData.newPlainText("AMIR Config", text))
}
