package com.example.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Radar
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.model.AppLang
import com.example.model.AppUpdateInfo
import com.example.model.GeoLocationInfo
import com.example.model.SpeedTestStage
import com.example.model.TlsFragmentConfig
import com.example.model.TunnelSpeedTestState
import com.example.model.VpnProfile
import com.example.model.VpnState
import com.example.model.VpnStats
import com.example.model.WebCamouflageConfig
import com.example.model.WebCamouflageLevel
import com.example.ui.components.BatteryGateCard
import com.example.ui.components.ChronometerPowerDial
import com.example.ui.components.PalangHairlineDivider
import com.example.ui.components.PalangIconBadge
import com.example.ui.components.PalangPanel
import com.example.ui.components.PalangStatusPill
import com.example.ui.components.UpdateBannerCard
import com.example.ui.i18n.AppStrings
import com.example.ui.theme.MonoFont
import com.example.ui.theme.StatusConnectedDark
import com.example.ui.theme.StatusConnectedLight
import com.example.ui.theme.StatusConnectingDark
import com.example.ui.theme.StatusConnectingLight
import com.example.ui.theme.StatusErrorDark
import com.example.ui.theme.StatusErrorLight
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.math.ln

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HomeScreen(
    isDark: Boolean,
    lang: AppLang,
    strings: AppStrings,
    vpnState: VpnState,
    stats: VpnStats,
    activeProfile: VpnProfile?,
    tlsFragment: TlsFragmentConfig,
    webCamouflage: WebCamouflageConfig,
    localSocksPort: Int,
    isInternetAvailable: Boolean,
    isPinging: Boolean,
    realDelayError: String?,
    speedTestState: TunnelSpeedTestState,
    geoLocation: GeoLocationInfo?,
    isTestingGeo: Boolean,
    geoError: String?,
    batteryExempt: Boolean,
    availableUpdate: AppUpdateInfo?,
    updateDismissed: Boolean,
    onToggleConnect: () -> Unit,
    onToggleUseCleanIp: (Boolean) -> Unit,
    onOpenCleanIpScanner: () -> Unit,
    onToggleTlsFragment: (Boolean) -> Unit,
    onOpenTlsFragmentScanner: () -> Unit,
    onToggleWebCamouflage: (Boolean) -> Unit,
    onOpenWebCamouflageSettings: () -> Unit,
    onOpenAutoDetect: () -> Unit,
    onPickAmir2Proxy: () -> Unit,
    onTestPing: () -> Unit,
    onRunSpeedTest: () -> Unit,
    onStopSpeedTest: () -> Unit,
    onTestGeoLocation: () -> Unit,
    onRequestBatteryExempt: () -> Unit,
    onOpenUpdateDialog: () -> Unit,
    onDismissUpdate: () -> Unit,
    onOpenConfigs: () -> Unit,
    onOpenTelegramSocks: (Int) -> Unit
) {
    val isConnected = vpnState is VpnState.Connected
    val connectedAccent = if (isDark) StatusConnectedDark else StatusConnectedLight
    val connectingAccent = if (isDark) StatusConnectingDark else StatusConnectingLight
    val errorAccent = if (isDark) StatusErrorDark else StatusErrorLight
    val idleAccent = MaterialTheme.colorScheme.secondary

    val accentColor by animateColorAsState(
        targetValue = when (vpnState) {
            is VpnState.Connected -> connectedAccent
            is VpnState.Connecting -> connectingAccent
            is VpnState.Error -> errorAccent
            is VpnState.Disconnected -> idleAccent
        },
        animationSpec = tween(380),
        label = "palang_cockpit_accent"
    )

    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(isConnected, stats.connectedSinceMs) {
        while (isConnected && stats.connectedSinceMs != null) {
            nowMs = System.currentTimeMillis()
            delay(1_000L)
        }
    }
    val elapsedSec = if (isConnected && stats.connectedSinceMs != null) {
        ((nowMs - stats.connectedSinceMs) / 1_000L).coerceAtLeast(0L)
    } else {
        0L
    }

    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 600.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            if (availableUpdate != null && !updateDismissed) {
                UpdateBannerCard(
                    update = availableUpdate,
                    strings = strings,
                    onOpenDetails = onOpenUpdateDialog,
                    onDismiss = onDismissUpdate
                )
            }

            if (!batteryExempt) {
                BatteryGateCard(
                    strings = strings,
                    onRequestDisable = onRequestBatteryExempt
                )
            }

            // 1. Centerpiece Hero: Couture Orbital Power Core + Crisp Status Readout
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp, bottom = 2.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                ChronometerPowerDial(
                    isDark = isDark,
                    vpnState = vpnState,
                    accentColor = accentColor,
                    strings = strings,
                    onClick = onToggleConnect
                )

                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        PalangStatusPill(
                            text = when (vpnState) {
                                is VpnState.Connected -> strings.statusConnected
                                is VpnState.Connecting -> strings.statusConnecting
                                is VpnState.Error -> strings.statusError
                                is VpnState.Disconnected -> strings.statusDisconnected
                            },
                            accent = accentColor,
                            isDark = isDark,
                            showDot = true,
                            mono = false
                        )
                        if (activeProfile != null) {
                            PalangStatusPill(
                                text = activeProfile.protocol.displayName,
                                accent = MaterialTheme.colorScheme.secondary,
                                isDark = isDark,
                                mono = true
                            )
                        }
                        if (tlsFragment.isUsable) {
                            PalangStatusPill(
                                text = "TLS Fragment",
                                accent = connectedAccent,
                                isDark = isDark,
                                mono = true
                            )
                        }
                        if (webCamouflage.isActive) {
                            PalangStatusPill(
                                text = when (webCamouflage.level) {
                                    WebCamouflageLevel.AUTO -> strings.webCamoHomeAutoPill
                                    WebCamouflageLevel.WARFARE -> strings.webCamoHomeWarfarePill
                                    else -> strings.webCamoHomeActivePill
                                },
                                accent = connectedAccent,
                                isDark = isDark,
                                mono = false
                            )
                        }
                    }

                    if (isConnected) {
                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                            Text(
                                text = formatDuration(elapsedSec),
                                style = MaterialTheme.typography.headlineMedium.copy(
                                    fontFamily = MonoFont,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = 2.sp,
                                    fontSize = 28.sp
                                ),
                                color = MaterialTheme.colorScheme.onBackground
                            )
                        }
                    } else {
                        val subtitle = when (vpnState) {
                            is VpnState.Connecting -> strings.connectingHint
                            is VpnState.Error -> vpnState.message
                            else -> strings.tapToConnect
                        }
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (vpnState is VpnState.Error) errorAccent else MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(horizontal = 16.dp)
                        )
                    }
                }
            }

            // 2. Active Server Card (Placed prominently with full, untruncated details)
            ActiveProfileBoardingCard(
                isDark = isDark,
                strings = strings,
                vpnState = vpnState,
                stats = stats,
                activeProfile = activeProfile,
                localSocksPort = localSocksPort,
                accentColor = accentColor,
                onOpenConfigs = onOpenConfigs,
                onPickAmir2Proxy = onPickAmir2Proxy
            )

            // 3. Precision 2x2 Telemetry Instrument Panel (Full labels & values, zero ellipsis)
            PalangPanel(
                isDark = isDark,
                accentBorder = if (isConnected) connectedAccent.copy(alpha = 0.60f) else null,
                contentPadding = PaddingValues(0.dp)
            ) {
                val dividerColor = MaterialTheme.colorScheme.outline.copy(alpha = if (isDark) 0.34f else 0.46f)

                // Top Row: Real Delay & Exit Geo-Location
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(IntrinsicSize.Min)
                ) {
                    // Real Delay Action Cell
                    val pingEnabled = !isPinging && activeProfile != null
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 76.dp)
                            .clickable(enabled = pingEnabled, onClick = onTestPing)
                            .padding(horizontal = 13.dp, vertical = 13.dp)
                            .testTag("ping_test_button"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (isPinging) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(38.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(MaterialTheme.colorScheme.secondary.copy(alpha = 0.14f))
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(17.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.secondary
                                )
                            }
                        } else {
                            PalangIconBadge(
                                icon = Icons.Filled.Speed,
                                tint = if (realDelayError != null) errorAccent else MaterialTheme.colorScheme.secondary,
                                isDark = isDark,
                                size = 38.dp,
                                iconSize = 19.dp,
                                contentDescription = strings.realDelayLabel
                            )
                        }
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Text(
                                text = strings.realDelayLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (realDelayError != null && !isPinging) {
                                Text(
                                    text = strings.delayFailed,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = errorAccent
                                )
                            } else {
                                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                    val pingVal = if (isPinging) "..." else (stats.lastPingMs?.let { "$it ms" } ?: "-- ms")
                                    Text(
                                        text = "$pingVal · ${stats.activeTunnels}",
                                        style = MaterialTheme.typography.titleSmall.copy(
                                            fontFamily = MonoFont,
                                            fontWeight = FontWeight.Bold
                                        ),
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                        }
                    }

                    VerticalDivider(
                        modifier = Modifier.fillMaxHeight(),
                        thickness = 0.75.dp,
                        color = dividerColor
                    )

                    // Exit Geo-Location Action Cell
                    val canTestGeo = isConnected || activeProfile != null
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 76.dp)
                            .clickable(enabled = canTestGeo && !isTestingGeo, onClick = onTestGeoLocation)
                            .padding(horizontal = 13.dp, vertical = 13.dp)
                            .testTag("geo_location_test_button"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (isTestingGeo) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(38.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(MaterialTheme.colorScheme.secondary.copy(alpha = 0.14f))
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(17.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.secondary
                                )
                            }
                        } else {
                            PalangIconBadge(
                                icon = Icons.Filled.Public,
                                tint = if (geoError != null) errorAccent else MaterialTheme.colorScheme.secondary,
                                isDark = isDark,
                                size = 38.dp,
                                iconSize = 19.dp,
                                contentDescription = strings.geoTestButtonDesc
                            )
                        }
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Text(
                                text = strings.geoLocationTitle,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            val geoSummary = when {
                                isTestingGeo -> strings.geoTesting
                                geoLocation != null -> "${geoLocation.flagEmoji} ${geoLocation.displayCountry(lang)}"
                                geoError != null -> strings.geoFailed
                                else -> strings.geoTapToTest
                            }
                            Text(
                                text = geoSummary,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = if (geoError != null && geoLocation == null) errorAccent else MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }

                PalangHairlineDivider(isDark = isDark)

                // Bottom Row: Dual-Channel Live Speed Meters with Activity Gauges
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(IntrinsicSize.Min)
                ) {
                    SpeedMeterCell(
                        label = strings.downloadLabel,
                        bps = stats.rxBps,
                        totalBytes = stats.rxBytes,
                        icon = Icons.Filled.ArrowDownward,
                        tint = connectedAccent,
                        isDark = isDark,
                        modifier = Modifier.weight(1f)
                    )
                    VerticalDivider(
                        modifier = Modifier.fillMaxHeight(),
                        thickness = 0.75.dp,
                        color = dividerColor
                    )
                    SpeedMeterCell(
                        label = strings.uploadLabel,
                        bps = stats.txBps,
                        totalBytes = stats.txBytes,
                        icon = Icons.Filled.ArrowUpward,
                        tint = MaterialTheme.colorScheme.secondary,
                        isDark = isDark,
                        modifier = Modifier.weight(1f)
                    )
                }

                // Integrated Dual-Hop Geo Strip if available
                if (geoLocation != null) {
                    PalangHairlineDivider(isDark = isDark)
                    GeoHopInlineSection(
                        lang = lang,
                        strings = strings,
                        geoLocation = geoLocation,
                        isTestingGeo = isTestingGeo
                    )
                }

                // Integrated 1-Tap Real Download + Upload + Ping Speed Test Strip
                PalangHairlineDivider(isDark = isDark)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 13.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = strings.speedTestTitle,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            val subText = when {
                                speedTestState.isRunning && speedTestState.stage == SpeedTestStage.PING ->
                                    strings.speedTestStagePing
                                speedTestState.isRunning && speedTestState.stage == SpeedTestStage.DOWNLOAD ->
                                    strings.speedTestStageDownload
                                speedTestState.isRunning && speedTestState.stage == SpeedTestStage.UPLOAD ->
                                    strings.speedTestStageUpload
                                speedTestState.error != null ->
                                    "${strings.speedTestFailed}: ${speedTestState.error}"
                                else -> strings.speedTestHint
                            }
                            Text(
                                text = subText,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (speedTestState.error != null && !speedTestState.isRunning) {
                                    errorAccent
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        if (speedTestState.isRunning) {
                            OutlinedButton(
                                onClick = onStopSpeedTest,
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("home_speed_test_stop_button")
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(14.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.secondary
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = strings.speedTestStopAction,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        } else {
                            FilledTonalButton(
                                onClick = onRunSpeedTest,
                                enabled = activeProfile != null,
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("home_speed_test_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.PlayArrow,
                                    contentDescription = strings.speedTestStartAction,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(5.dp))
                                Text(
                                    text = if (speedTestState.result != null) {
                                        strings.speedTestRetestAction
                                    } else {
                                        strings.speedTestStartAction
                                    },
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }

                    speedTestState.result?.let { res ->
                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("home_speed_test_results")
                            ) {
                                PalangStatusPill(
                                    text = "Ping ${res.pingMs?.let { "$it ms" } ?: "--"}",
                                    accent = MaterialTheme.colorScheme.secondary,
                                    isDark = isDark,
                                    mono = true
                                )
                                PalangStatusPill(
                                    text = "↓ ${res.formattedDownload()}",
                                    accent = if ((res.downloadKbps ?: 0L) >= 20L) connectedAccent else errorAccent,
                                    isDark = isDark,
                                    mono = true
                                )
                                PalangStatusPill(
                                    text = "↑ ${res.formattedUpload()}",
                                    accent = if ((res.uploadKbps ?: 0L) >= 15L) connectedAccent else errorAccent,
                                    isDark = isDark,
                                    mono = true
                                )
                            }
                        }
                    }
                }
            }

            // 4. Full-Width Clean IP Shield Control Card (zero squeezed or truncated labels)
            PalangPanel(
                isDark = isDark,
                contentPadding = PaddingValues(15.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        PalangIconBadge(
                            icon = Icons.Filled.Dns,
                            tint = if (activeProfile?.useCleanIp == true) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant,
                            isDark = isDark,
                            size = 40.dp,
                            iconSize = 20.dp,
                            contentDescription = strings.cleanIpToggleTitle
                        )
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = strings.cleanIpToggleTitle,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = strings.cleanIpSlowHint,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = activeProfile?.useCleanIp == true,
                            enabled = activeProfile != null,
                            onCheckedChange = onToggleUseCleanIp,
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = MaterialTheme.colorScheme.onSecondary,
                                checkedTrackColor = MaterialTheme.colorScheme.secondary
                            ),
                            modifier = Modifier.testTag("home_clean_ip_switch")
                        )
                    }

                    FilledTonalButton(
                        onClick = onOpenCleanIpScanner,
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 46.dp)
                            .testTag("home_clean_ip_scanner_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Radar,
                            contentDescription = strings.cleanIpScannerAction,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = strings.cleanIpScannerAction,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

            // 4b. TLS Fragment Shield Control & Fastest-Preset Scanner Card
            PalangPanel(
                isDark = isDark,
                accentBorder = if (tlsFragment.enabled) MaterialTheme.colorScheme.secondary.copy(alpha = 0.55f) else null,
                contentPadding = PaddingValues(15.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        PalangIconBadge(
                            icon = Icons.Filled.ContentCut,
                            tint = if (tlsFragment.enabled) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant,
                            isDark = isDark,
                            size = 40.dp,
                            iconSize = 20.dp,
                            contentDescription = strings.settingsTlsFragmentTitle
                        )
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = strings.settingsTlsFragmentTitle,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            if (tlsFragment.enabled) {
                                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                    Text(
                                        text = tlsFragment.summaryText,
                                        style = MaterialTheme.typography.bodySmall.copy(
                                            fontFamily = MonoFont,
                                            fontWeight = FontWeight.SemiBold
                                        ),
                                        color = MaterialTheme.colorScheme.secondary
                                    )
                                }
                            } else {
                                Text(
                                    text = strings.tlsFragmentHomeOffHint,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Switch(
                            checked = tlsFragment.enabled,
                            onCheckedChange = onToggleTlsFragment,
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = MaterialTheme.colorScheme.onSecondary,
                                checkedTrackColor = MaterialTheme.colorScheme.secondary
                            ),
                            modifier = Modifier.testTag("home_tls_fragment_switch")
                        )
                    }

                    FilledTonalButton(
                        onClick = onOpenTlsFragmentScanner,
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 46.dp)
                            .testTag("home_tls_fragment_scanner_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Radar,
                            contentDescription = strings.tlsFragmentScannerAction,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = strings.tlsFragmentScannerAction,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

            // 4c. Phantom Anti-DPI & Real-Ping Auto-Detect Card
            PalangPanel(
                isDark = isDark,
                accentBorder = if (webCamouflage.enabled) MaterialTheme.colorScheme.secondary.copy(alpha = 0.65f) else null,
                contentPadding = PaddingValues(15.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        PalangIconBadge(
                            icon = when {
                                webCamouflage.enabled && webCamouflage.level == WebCamouflageLevel.AUTO -> Icons.Filled.AutoAwesome
                                webCamouflage.enabled && webCamouflage.level == WebCamouflageLevel.WARFARE -> Icons.Filled.LocalFireDepartment
                                else -> Icons.Filled.Shield
                            },
                            tint = if (webCamouflage.enabled) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant,
                            isDark = isDark,
                            size = 40.dp,
                            iconSize = 20.dp,
                            contentDescription = strings.settingsWebCamoTitle
                        )
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = strings.settingsWebCamoTitle,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            if (webCamouflage.enabled) {
                                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                    Text(
                                        text = webCamouflage.summaryBadgeText(),
                                        style = MaterialTheme.typography.bodySmall.copy(
                                            fontFamily = MonoFont,
                                            fontWeight = FontWeight.SemiBold
                                        ),
                                        color = MaterialTheme.colorScheme.secondary
                                    )
                                }
                                val detected = stats.antiDpi.detectedModeLabel
                                if (detected.isNotBlank()) {
                                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                        Text(
                                            text = "Active: $detected",
                                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont),
                                            color = connectedAccent
                                        )
                                    }
                                }
                            } else {
                                Text(
                                    text = strings.webCamoHomeOffHint,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Switch(
                            checked = webCamouflage.enabled,
                            onCheckedChange = onToggleWebCamouflage,
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = MaterialTheme.colorScheme.onSecondary,
                                checkedTrackColor = MaterialTheme.colorScheme.secondary
                            ),
                            modifier = Modifier.testTag("home_web_camo_switch")
                        )
                    }

                    // Live Phantom Engine Telemetry Strip when active & connected
                    if (webCamouflage.enabled && isConnected && stats.antiDpi.totalActions > 0L) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = if (isDark) 0.72f else 0.88f),
                            border = BorderStroke(0.8.dp, connectedAccent.copy(alpha = 0.45f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("home_anti_dpi_telemetry")
                        ) {
                            Column(
                                modifier = Modifier.padding(horizontal = 11.dp, vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = strings.webCamoLiveTelemetryLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = connectedAccent
                                )
                                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalArrangement = Arrangement.spacedBy(5.dp)
                                    ) {
                                        val d = stats.antiDpi
                                        if (d.hedgedWins > 0L) {
                                            PalangStatusPill(
                                                text = "Race Wins ${d.hedgedWins}",
                                                accent = connectedAccent,
                                                isDark = isDark,
                                                mono = true
                                            )
                                        }
                                        if (d.ipv6Escapes > 0L) {
                                            PalangStatusPill(
                                                text = "IPv6 ${d.ipv6Escapes}",
                                                accent = MaterialTheme.colorScheme.secondary,
                                                isDark = isDark,
                                                mono = true
                                            )
                                        }
                                        if (d.sniSplits > 0L) {
                                            PalangStatusPill(
                                                text = "SNI Split ${d.sniSplits}",
                                                accent = MaterialTheme.colorScheme.secondary,
                                                isDark = isDark,
                                                mono = true
                                            )
                                        }
                                        if (d.quarantinedIps > 0L) {
                                            PalangStatusPill(
                                                text = "/24 Guard ${d.quarantinedIps}",
                                                accent = errorAccent,
                                                isDark = isDark,
                                                mono = true
                                            )
                                        }
                                        if (d.coverSessions > 0L) {
                                            PalangStatusPill(
                                                text = "Cover ${d.coverSessions}",
                                                accent = connectedAccent,
                                                isDark = isDark,
                                                mono = true
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = onOpenAutoDetect,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.secondary,
                                contentColor = MaterialTheme.colorScheme.onSecondary
                            ),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .weight(1.15f)
                                .heightIn(min = 48.dp)
                                .testTag("home_auto_detect_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.AutoAwesome,
                                contentDescription = strings.autoDetectAction,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = strings.autoDetectAction,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                textAlign = TextAlign.Center
                            )
                        }

                        OutlinedButton(
                            onClick = onOpenWebCamouflageSettings,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("home_web_camo_settings_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Tune,
                                contentDescription = strings.webCamoHomeConfigureAction,
                                modifier = Modifier.size(17.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = strings.webCamoHomeConfigureAction,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }
            }

            // 5. Full-Width 1-Tap Telegram SOCKS5 Proxy Card (full readable title + full address)
            PalangPanel(
                isDark = isDark,
                contentPadding = PaddingValues(15.dp),
                onClick = { onOpenTelegramSocks(localSocksPort) },
                modifier = Modifier.testTag("telegram_socks_button")
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    PalangIconBadge(
                        icon = Icons.AutoMirrored.Filled.Send,
                        tint = MaterialTheme.colorScheme.secondary,
                        isDark = isDark,
                        size = 42.dp,
                        iconSize = 20.dp,
                        contentDescription = strings.telegramProxyAction
                    )
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Text(
                            text = strings.telegramProxyAction,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                            Text(
                                text = "SOCKS5  •  127.0.0.1:$localSocksPort",
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontFamily = MonoFont,
                                    fontWeight = FontWeight.SemiBold
                                ),
                                color = MaterialTheme.colorScheme.secondary
                            )
                        }
                    }
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }

            Spacer(Modifier.height(10.dp))
        }
    }
}

@Composable
private fun SpeedMeterCell(
    label: String,
    bps: Long,
    totalBytes: Long,
    icon: ImageVector,
    tint: Color,
    isDark: Boolean,
    modifier: Modifier = Modifier
) {
    val targetFraction = remember(bps) {
        if (bps <= 0L) 0.12f
        else (ln(bps.toDouble() + 1.0) / ln(20_000_000.0)).toFloat().coerceIn(0.18f, 1.0f)
    }
    val barFraction by animateFloatAsState(
        targetValue = targetFraction,
        animationSpec = tween(420),
        label = "speed_bar_$label"
    )

    Column(
        modifier = modifier.padding(horizontal = 13.dp, vertical = 13.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontWeight = FontWeight.SemiBold
            )
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(24.dp)
                    .clip(CircleShape)
                    .background(tint.copy(alpha = if (isDark) 0.18f else 0.12f))
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = label,
                    tint = tint,
                    modifier = Modifier.size(14.dp)
                )
            }
        }

        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "${formatBytes(bps)}/s",
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontFamily = MonoFont,
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.5.sp
                    ),
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = formatBytes(totalBytes),
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(3.5.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(barFraction)
                    .fillMaxHeight()
                    .clip(CircleShape)
                    .background(tint.copy(alpha = 0.88f))
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ActiveProfileBoardingCard(
    isDark: Boolean,
    strings: AppStrings,
    vpnState: VpnState,
    stats: VpnStats,
    activeProfile: VpnProfile?,
    localSocksPort: Int,
    accentColor: Color,
    onOpenConfigs: () -> Unit,
    onPickAmir2Proxy: () -> Unit
) {
    PalangPanel(
        isDark = isDark,
        accentRailColor = accentColor,
        accentBorder = if (vpnState is VpnState.Connected) accentColor.copy(alpha = 0.65f) else null,
        contentPadding = PaddingValues(15.dp),
        onClick = onOpenConfigs,
        modifier = Modifier.testTag("active_config_card")
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Text(
                            text = activeProfile?.name ?: strings.noConfigTitle,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.align(Alignment.CenterVertically)
                        )
                        PalangStatusPill(
                            text = activeProfile?.protocol?.displayName ?: strings.protocolName,
                            accent = MaterialTheme.colorScheme.secondary,
                            isDark = isDark,
                            mono = true,
                            modifier = Modifier.align(Alignment.CenterVertically)
                        )
                    }

                    if (activeProfile != null) {
                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                            val ips = activeProfile.cleanIpList
                            val edgeSummary = when {
                                !activeProfile.useCleanIp || ips.isEmpty() -> "Direct TLS"
                                ips.size > 1 -> "${ips.size} Clean IPs"
                                else -> ips.first()
                            }
                            val routeText = (vpnState as? VpnState.Connected)?.routeLabel
                                ?: stats.activeRoute.ifBlank { edgeSummary }

                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    text = activeProfile.workerHost,
                                    style = MaterialTheme.typography.bodySmall.copy(
                                        fontFamily = MonoFont,
                                        fontWeight = FontWeight.Medium
                                    ),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = MaterialTheme.colorScheme.surfaceContainerHigh
                                    ) {
                                        Text(
                                            text = routeText,
                                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont),
                                            color = MaterialTheme.colorScheme.onSurface,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                        )
                                    }
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = MaterialTheme.colorScheme.surfaceContainerHigh
                                    ) {
                                        Text(
                                            text = "SOCKS :$localSocksPort",
                                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont),
                                            color = MaterialTheme.colorScheme.secondary,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                        )
                                    }
                                }
                            }
                        }
                    } else {
                        Text(
                            text = strings.noConfigBody,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Spacer(Modifier.width(8.dp))
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = strings.openConfigsAction,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(22.dp)
                )
            }

            if (activeProfile != null && activeProfile.protocol.isV2Family) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = if (isDark) 0.80f else 0.92f),
                    border = BorderStroke(0.85.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.38f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = strings.amir2ActiveProxyLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = activeProfile.proxyIp.ifBlank { strings.amir2NoProxyDirect },
                                style = MaterialTheme.typography.bodySmall.copy(
                                    fontFamily = if (activeProfile.proxyIp.isNotBlank()) MonoFont else MaterialTheme.typography.bodySmall.fontFamily,
                                    fontWeight = FontWeight.Bold
                                ),
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        FilledTonalButton(
                            onClick = onPickAmir2Proxy,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                            shape = RoundedCornerShape(11.dp),
                            modifier = Modifier
                                .heightIn(min = 42.dp)
                                .testTag("home_amir2_proxy_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Language,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = strings.pickProxyIpAction,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun GeoHopInlineSection(
    lang: AppLang,
    strings: AppStrings,
    geoLocation: GeoLocationInfo,
    isTestingGeo: Boolean
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier
                    .weight(1f)
                    .testTag("geo_primary_node")
            ) {
                Text(
                    text = "${geoLocation.flagEmoji} ${geoLocation.displayCountry(lang)}",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                )
            }

            Icon(
                imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                contentDescription = strings.geoArrowDesc,
                tint = MaterialTheme.colorScheme.secondary,
                modifier = Modifier
                    .size(17.dp)
                    .testTag("geo_hop_arrow")
            )

            val sec = geoLocation.secondary
            val secText = if (sec != null) {
                val coloTag = if (sec.colo.isNotBlank()) " • ${sec.colo}" else ""
                "${sec.flagEmoji} ${sec.displayCountry(lang)}$coloTag"
            } else {
                if (isTestingGeo) strings.geoTesting else strings.geoUnavailable
            }
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier
                    .weight(1f)
                    .testTag("geo_secondary_node")
            ) {
                Text(
                    text = secText,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = if (sec != null) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                )
            }
        }

        val metaLine = buildString {
            if (geoLocation.ip.isNotBlank()) append(geoLocation.ip)
            if (geoLocation.city.isNotBlank()) {
                if (isNotEmpty()) append(" • ")
                append(geoLocation.city)
            }
            val secIp = geoLocation.secondary?.ip.orEmpty()
            if (secIp.isNotBlank() && secIp != geoLocation.ip) {
                if (isNotEmpty()) append("  →  ")
                append(secIp)
            }
        }
        if (metaLine.isNotEmpty()) {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Text(
                    text = metaLine,
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

private fun formatDuration(totalSeconds: Long): String {
    val hours = totalSeconds / 3600
    val minutes = (totalSeconds % 3600) / 60
    val seconds = totalSeconds % 60
    return String.format(Locale.US, "%02d:%02d:%02d", hours, minutes, seconds)
}

private fun formatBytes(bytes: Long): String {
    if (bytes < 1024L) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return String.format(Locale.US, "%.1f KB", kb)
    val mb = kb / 1024.0
    if (mb < 1024.0) return String.format(Locale.US, "%.2f MB", mb)
    val gb = mb / 1024.0
    return String.format(Locale.US, "%.2f GB", gb)
}
