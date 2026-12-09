package com.example.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Radar
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.model.AppLang
import com.example.model.AppUpdateInfo
import com.example.model.GeoLocationInfo
import com.example.model.VpnProfile
import com.example.model.VpnState
import com.example.model.VpnStats
import com.example.ui.components.BatteryGateCard
import com.example.ui.components.ChronometerPowerDial
import com.example.ui.components.UpdateBannerCard
import com.example.ui.i18n.AppStrings
import com.example.ui.theme.MonoFont
import com.example.ui.theme.StatusConnectedDark
import com.example.ui.theme.StatusConnectedLight
import com.example.ui.theme.StatusConnectingDark
import com.example.ui.theme.StatusConnectingLight
import com.example.ui.theme.StatusErrorDark
import com.example.ui.theme.StatusErrorLight
import com.example.ui.theme.specularBorderBrush
import kotlinx.coroutines.delay
import java.util.Locale

@Composable
fun HomeScreen(
    isDark: Boolean,
    lang: AppLang,
    strings: AppStrings,
    vpnState: VpnState,
    stats: VpnStats,
    activeProfile: VpnProfile?,
    localSocksPort: Int,
    isInternetAvailable: Boolean,
    isPinging: Boolean,
    realDelayError: String?,
    geoLocation: GeoLocationInfo?,
    isTestingGeo: Boolean,
    geoError: String?,
    batteryExempt: Boolean,
    availableUpdate: AppUpdateInfo?,
    updateDismissed: Boolean,
    onToggleConnect: () -> Unit,
    onToggleUseCleanIp: (Boolean) -> Unit,
    onOpenCleanIpScanner: () -> Unit,
    onPickAmir2Proxy: () -> Unit,
    onTestPing: () -> Unit,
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

    val panelBg = if (isDark) {
        MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.88f)
    } else {
        MaterialTheme.colorScheme.surface.copy(alpha = 0.96f)
    }
    val panelBorder = specularBorderBrush(
        isDark = isDark,
        outline = MaterialTheme.colorScheme.outline
    )

    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 600.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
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

            // 1. Centerpiece Hero: Obsidian Chronometer Dial + Status Readout
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp, bottom = 2.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                ChronometerPowerDial(
                    isDark = isDark,
                    vpnState = vpnState,
                    accentColor = accentColor,
                    strings = strings,
                    onClick = onToggleConnect
                )

                // Status Capsule + Live Session Clock
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Surface(
                        shape = CircleShape,
                        color = accentColor.copy(alpha = if (isDark) 0.14f else 0.11f),
                        border = BorderStroke(1.dp, accentColor.copy(alpha = 0.34f))
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(7.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(accentColor)
                            )
                            Text(
                                text = when (vpnState) {
                                    is VpnState.Connected -> strings.statusConnected
                                    is VpnState.Connecting -> strings.statusConnecting
                                    is VpnState.Error -> strings.statusError
                                    is VpnState.Disconnected -> strings.statusDisconnected
                                },
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = accentColor
                            )
                            if (isConnected && activeProfile != null) {
                                Text(
                                    text = "• ${activeProfile.protocol.displayName}",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontFamily = MonoFont,
                                        fontWeight = FontWeight.Bold
                                    ),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    if (isConnected) {
                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                            Text(
                                text = formatDuration(elapsedSec),
                                style = MaterialTheme.typography.headlineMedium.copy(
                                    fontFamily = MonoFont,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = 1.6.sp,
                                    fontSize = 26.sp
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
                            style = MaterialTheme.typography.bodySmall,
                            color = if (vpnState is VpnState.Error) errorAccent else MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 16.dp)
                        )
                    }
                }
            }

            // 2. Dual Quick-Diagnostics Ribbon (Real Delay & Exit Geo-Location)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Min),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Real Delay Interactive Capsule
                Surface(
                    onClick = onTestPing,
                    enabled = !isPinging && activeProfile != null,
                    shape = RoundedCornerShape(18.dp),
                    color = panelBg,
                    border = BorderStroke(1.dp, panelBorder),
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .heightIn(min = 66.dp)
                        .testTag("ping_test_button")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(36.dp)
                                .clip(RoundedCornerShape(11.dp))
                                .background(MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.78f))
                        ) {
                            if (isPinging) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.secondary
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Filled.Speed,
                                    contentDescription = strings.realDelayLabel,
                                    tint = MaterialTheme.colorScheme.secondary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = strings.realDelayLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (realDelayError != null && !isPinging) {
                                Text(
                                    text = strings.delayFailed,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = errorAccent,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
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
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }

                // Exit Geo-Location Interactive Capsule
                val canTestGeo = isConnected || activeProfile != null
                Surface(
                    onClick = onTestGeoLocation,
                    enabled = canTestGeo && !isTestingGeo,
                    shape = RoundedCornerShape(18.dp),
                    color = panelBg,
                    border = BorderStroke(1.dp, panelBorder),
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .heightIn(min = 66.dp)
                        .testTag("geo_location_test_button")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(36.dp)
                                .clip(RoundedCornerShape(11.dp))
                                .background(
                                    if (geoError != null) errorAccent.copy(alpha = 0.14f)
                                    else MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.78f)
                                )
                        ) {
                            if (isTestingGeo) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.secondary
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Filled.Public,
                                    contentDescription = strings.geoTestButtonDesc,
                                    tint = if (geoError != null) errorAccent else MaterialTheme.colorScheme.secondary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = strings.geoLocationTitle,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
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
                                color = if (geoError != null && geoLocation == null) errorAccent else MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            // Dual-Hop Geo Route Strip (shown smoothly whenever geo info has been fetched)
            if (geoLocation != null) {
                GeoHopBanner(
                    lang = lang,
                    strings = strings,
                    geoLocation = geoLocation,
                    isTestingGeo = isTestingGeo,
                    panelBg = panelBg,
                    panelBorder = panelBorder
                )
            }

            // 3. 2-Column Live Bandwidth Telemetry Bento Tiles
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                TelemetryBentoTile(
                    label = strings.downloadLabel,
                    speedText = "${formatBytes(stats.rxBps)}/s",
                    totalText = formatBytes(stats.rxBytes),
                    icon = Icons.Filled.ArrowDownward,
                    tint = connectedAccent,
                    isDark = isDark,
                    panelBg = panelBg,
                    panelBorder = panelBorder,
                    modifier = Modifier.weight(1f)
                )
                TelemetryBentoTile(
                    label = strings.uploadLabel,
                    speedText = "${formatBytes(stats.txBps)}/s",
                    totalText = formatBytes(stats.txBytes),
                    icon = Icons.Filled.ArrowUpward,
                    tint = MaterialTheme.colorScheme.secondary,
                    isDark = isDark,
                    panelBg = panelBg,
                    panelBorder = panelBorder,
                    modifier = Modifier.weight(1f)
                )
            }

            // 4. Active Server Spotlight Card (Sculpted with vertical start accent ribbon)
            ActiveProfileSpotlightCard(
                isDark = isDark,
                strings = strings,
                vpnState = vpnState,
                stats = stats,
                activeProfile = activeProfile,
                localSocksPort = localSocksPort,
                accentColor = accentColor,
                panelBg = panelBg,
                panelBorder = panelBorder,
                onOpenConfigs = onOpenConfigs,
                onPickAmir2Proxy = onPickAmir2Proxy
            )

            // 5. Dual Utility Bento Row (Clean IP Shield + Telegram Direct Proxy)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Min),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Clean IP Bento Tile
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = panelBg,
                    border = BorderStroke(1.dp, panelBorder),
                    modifier = Modifier
                        .weight(1.15f)
                        .fillMaxHeight()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(13.dp),
                        verticalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(7.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Dns,
                                    contentDescription = strings.cleanIpToggleTitle,
                                    tint = MaterialTheme.colorScheme.secondary,
                                    modifier = Modifier.size(17.dp)
                                )
                                Text(
                                    text = strings.cleanIpToggleTitle,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Switch(
                                checked = activeProfile?.useCleanIp == true,
                                enabled = activeProfile != null,
                                onCheckedChange = onToggleUseCleanIp,
                                modifier = Modifier.testTag("home_clean_ip_switch")
                            )
                        }

                        Spacer(Modifier.height(6.dp))

                        FilledTonalButton(
                            onClick = onOpenCleanIpScanner,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            shape = RoundedCornerShape(11.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 38.dp)
                                .testTag("home_clean_ip_scanner_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Radar,
                                contentDescription = strings.cleanIpScannerAction,
                                modifier = Modifier.size(15.dp)
                            )
                            Spacer(Modifier.width(5.dp))
                            Text(
                                text = strings.cleanIpScannerAction,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                // Telegram 1-Tap SOCKS5 Bento Tile
                Surface(
                    onClick = { onOpenTelegramSocks(localSocksPort) },
                    shape = RoundedCornerShape(20.dp),
                    color = panelBg,
                    border = BorderStroke(1.dp, panelBorder),
                    modifier = Modifier
                        .weight(0.85f)
                        .fillMaxHeight()
                        .testTag("telegram_socks_button")
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(13.dp),
                        verticalArrangement = Arrangement.SpaceBetween
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(34.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.8f))
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Send,
                                contentDescription = strings.telegramProxyAction,
                                tint = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.size(17.dp)
                            )
                        }

                        Spacer(Modifier.height(8.dp))

                        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(
                                text = strings.telegramProxyAction,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                Text(
                                    text = "127.0.0.1:$localSocksPort",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontFamily = MonoFont,
                                        fontSize = 10.5.sp
                                    ),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(10.dp))
        }
    }
}

@Composable
private fun TelemetryBentoTile(
    label: String,
    speedText: String,
    totalText: String,
    icon: ImageVector,
    tint: Color,
    isDark: Boolean,
    panelBg: Color,
    panelBorder: Brush,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = panelBg,
        border = BorderStroke(1.dp, panelBorder),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        listOf(
                            tint.copy(alpha = if (isDark) 0.08f else 0.05f),
                            Color.Transparent
                        )
                    )
                )
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontWeight = FontWeight.Medium
                )
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(26.dp)
                        .clip(CircleShape)
                        .background(tint.copy(alpha = if (isDark) 0.16f else 0.12f))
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
                        text = speedText,
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontFamily = MonoFont,
                            fontWeight = FontWeight.Bold,
                            fontSize = 16.sp
                        ),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = totalText,
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1
                    )
                }
            }

            // Minimal instrument hairline accent bar
            Box(
                modifier = Modifier
                    .fillMaxWidth(0.45f)
                    .height(2.5.dp)
                    .clip(CircleShape)
                    .background(tint.copy(alpha = 0.65f))
            )
        }
    }
}

@Composable
private fun ActiveProfileSpotlightCard(
    isDark: Boolean,
    strings: AppStrings,
    vpnState: VpnState,
    stats: VpnStats,
    activeProfile: VpnProfile?,
    localSocksPort: Int,
    accentColor: Color,
    panelBg: Color,
    panelBorder: Brush,
    onOpenConfigs: () -> Unit,
    onPickAmir2Proxy: () -> Unit
) {
    Surface(
        onClick = onOpenConfigs,
        shape = RoundedCornerShape(20.dp),
        color = panelBg,
        border = BorderStroke(1.dp, panelBorder),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("active_config_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Min),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(11.dp)
            ) {
                // Signature Vertical Accent Ribbon
                Box(
                    modifier = Modifier
                        .width(3.5.dp)
                        .fillMaxHeight()
                        .clip(CircleShape)
                        .background(accentColor)
                )

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = activeProfile?.name ?: strings.noConfigTitle,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            border = BorderStroke(
                                0.8.dp,
                                MaterialTheme.colorScheme.secondary.copy(alpha = 0.45f)
                            )
                        ) {
                            Text(
                                text = activeProfile?.protocol?.displayName ?: strings.protocolName,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontFamily = MonoFont,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 10.5.sp
                                ),
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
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
                            Text(
                                text = "${activeProfile.workerHost}  •  $routeText  •  :$localSocksPort",
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    } else {
                        Text(
                            text = strings.noConfigBody,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Icon(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = strings.openConfigsAction,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp)
                )
            }

            // V2-family Proxy IP integrated bar
            if (activeProfile != null && activeProfile.protocol.isV2Family) {
                Surface(
                    shape = RoundedCornerShape(13.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = if (isDark) 0.78f else 0.9f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 11.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(1.dp)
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
                                    fontWeight = FontWeight.SemiBold
                                ),
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        FilledTonalButton(
                            onClick = onPickAmir2Proxy,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .heightIn(min = 40.dp)
                                .testTag("home_amir2_proxy_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Language,
                                contentDescription = null,
                                modifier = Modifier.size(15.dp)
                            )
                            Spacer(Modifier.width(5.dp))
                            Text(strings.pickProxyIpAction, style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun GeoHopBanner(
    lang: AppLang,
    strings: AppStrings,
    geoLocation: GeoLocationInfo,
    isTestingGeo: Boolean,
    panelBg: Color,
    panelBorder: Brush
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = panelBg,
        border = BorderStroke(1.dp, panelBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 9.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Surface(
                    shape = RoundedCornerShape(9.dp),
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
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp)
                    )
                }

                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                    contentDescription = strings.geoArrowDesc,
                    tint = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier
                        .size(16.dp)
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
                    shape = RoundedCornerShape(9.dp),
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
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp)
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
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

private fun formatDuration(totalSeconds: Long): String {
    val h = totalSeconds / 3600
    val m = (totalSeconds % 3600) / 60
    val s = totalSeconds % 60
    return String.format(Locale.US, "%02d:%02d:%02d", h, m, s)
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
