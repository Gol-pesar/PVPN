package com.example.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Radar
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.model.AmirProtocolType
import com.example.model.AppLang
import com.example.model.AppUpdateInfo
import com.example.model.GeoLocationInfo
import com.example.model.VpnProfile
import com.example.model.VpnState
import com.example.model.VpnStats
import com.example.ui.components.BatteryGateCard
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

@Composable
fun HomeScreen(
    isDark: Boolean,
    lang: AppLang,
    strings: AppStrings,
    vpnState: VpnState,
    stats: VpnStats,
    activeProfile: VpnProfile?,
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
    onSelectNat64Prefix: (String) -> Unit,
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
        animationSpec = tween(350),
        label = "palang_accent"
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

    val cardBg = MaterialTheme.colorScheme.surface.copy(alpha = if (isDark) 0.95f else 0.97f)
    val cardBorder = MaterialTheme.colorScheme.outline.copy(alpha = if (isDark) 0.72f else 0.65f)

    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 600.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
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

            // Executive Full-Width Connection Control Bar with Integrated Real Delay
            ConnectionControlBar(
                isDark = isDark,
                vpnState = vpnState,
                activeProfile = activeProfile,
                stats = stats,
                elapsedSec = elapsedSec,
                isPinging = isPinging,
                realDelayError = realDelayError,
                accentColor = accentColor,
                connectedAccent = connectedAccent,
                errorAccent = errorAccent,
                strings = strings,
                onClick = onToggleConnect,
                onTestPing = onTestPing
            )

            // Compact Connection Geo-Location Bar (Slim & readable without extra scrolling)
            CompactGeoLocationCard(
                lang = lang,
                strings = strings,
                geoLocation = geoLocation,
                isTestingGeo = isTestingGeo,
                geoError = geoError,
                canTest = isConnected || activeProfile != null,
                cardBg = cardBg,
                cardBorder = cardBorder,
                errorAccent = errorAccent,
                onTestGeo = onTestGeoLocation
            )

            // Ultra-Compact Unified Download & Upload Traffic Strip
            CompactTrafficStrip(
                strings = strings,
                stats = stats,
                downloadTint = connectedAccent,
                uploadTint = MaterialTheme.colorScheme.secondary,
                cardBg = cardBg,
                cardBorder = cardBorder
            )

            // Clean IP Toggle Directly on Home Screen + Slow-Speed Hint
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = cardBg),
                border = BorderStroke(1.dp, cardBorder)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Dns,
                                contentDescription = strings.cleanIpToggleTitle,
                                tint = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.size(19.dp)
                            )
                            Text(
                                text = strings.cleanIpToggleTitle,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Switch(
                            checked = activeProfile?.useCleanIp == true,
                            enabled = activeProfile != null,
                            onCheckedChange = onToggleUseCleanIp,
                            modifier = Modifier.testTag("home_clean_ip_switch")
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = strings.cleanIpSlowHint,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(Modifier.width(8.dp))
                        FilledTonalButton(
                            onClick = onOpenCleanIpScanner,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            modifier = Modifier
                                .heightIn(min = 34.dp)
                                .testTag("home_clean_ip_scanner_button"),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Radar,
                                contentDescription = strings.cleanIpScannerAction,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = strings.cleanIpScannerAction,
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                    }
                }
            }

            // Active Config Card (compact)
            Card(
                onClick = onOpenConfigs,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("active_config_card"),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = cardBg),
                border = BorderStroke(1.dp, cardBorder)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 11.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Tune,
                                contentDescription = strings.activeConfigLabel,
                                tint = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.size(19.dp)
                            )
                            Text(
                                text = activeProfile?.name ?: strings.noConfigTitle,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(Modifier.width(6.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Surface(
                                shape = RoundedCornerShape(7.dp),
                                color = MaterialTheme.colorScheme.secondaryContainer,
                                border = BorderStroke(
                                    1.dp,
                                    MaterialTheme.colorScheme.secondary.copy(alpha = 0.55f)
                                )
                            ) {
                                Text(
                                    text = activeProfile?.protocol?.displayName ?: strings.protocolName,
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontFamily = MonoFont,
                                        fontWeight = FontWeight.Bold
                                    ),
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                )
                            }
                            TextButton(
                                onClick = onOpenConfigs,
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                            ) {
                                Text(strings.openConfigsAction)
                            }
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
                                text = "${activeProfile.workerHost}  •  $routeText  •  :${activeProfile.socksPort}",
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        if (activeProfile.protocol.isV2Family) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 10.dp, vertical = 6.dp),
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
                                        modifier = Modifier
                                            .heightIn(min = 42.dp)
                                            .testTag("home_amir2_proxy_button"),
                                        shape = RoundedCornerShape(10.dp)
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

                        if (activeProfile.protocol == AmirProtocolType.AMIR2_1) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 10.dp, vertical = 7.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(
                                            text = strings.nat64ActiveLabel,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                            Text(
                                                text = activeProfile.nat64Prefix.ifBlank { strings.nat64DisabledLabel },
                                                style = MaterialTheme.typography.labelSmall.copy(
                                                    fontFamily = if (activeProfile.nat64Prefix.isNotBlank()) MonoFont else MaterialTheme.typography.labelSmall.fontFamily,
                                                    fontWeight = FontWeight.SemiBold
                                                ),
                                                color = MaterialTheme.colorScheme.secondary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        FilterChip(
                                            selected = activeProfile.nat64Prefix.isBlank(),
                                            onClick = { onSelectNat64Prefix("") },
                                            label = { Text(strings.nat64DisabledLabel, maxLines = 1) },
                                            modifier = Modifier
                                                .heightIn(min = 40.dp)
                                                .testTag("home_nat64_disabled_chip")
                                        )
                                        VpnProfile.NAT64_PRESETS.forEachIndexed { idx, preset ->
                                            FilterChip(
                                                selected = activeProfile.nat64Prefix.trim().equals(preset.prefix, ignoreCase = true),
                                                onClick = { onSelectNat64Prefix(preset.prefix) },
                                                label = {
                                                    Text("${preset.flagEmoji} ${preset.shortLabel(lang)}", maxLines = 1)
                                                },
                                                modifier = Modifier
                                                    .heightIn(min = 40.dp)
                                                    .testTag("home_nat64_preset_$idx")
                                            )
                                        }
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
            }

            // Telegram 1-Tap SOCKS5 Proxy Button
            val socksPort = activeProfile?.socksPort ?: VpnProfile.DEFAULT_SOCKS_PORT
            OutlinedButton(
                onClick = { onOpenTelegramSocks(socksPort) },
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 46.dp)
                    .testTag("telegram_socks_button"),
                shape = RoundedCornerShape(14.dp)
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.Send,
                    contentDescription = strings.telegramProxyAction,
                    modifier = Modifier.size(17.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text("${strings.telegramProxyAction} (127.0.0.1:$socksPort)")
            }

            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun ConnectionControlBar(
    isDark: Boolean,
    vpnState: VpnState,
    activeProfile: VpnProfile?,
    stats: VpnStats,
    elapsedSec: Long,
    isPinging: Boolean,
    realDelayError: String?,
    accentColor: Color,
    connectedAccent: Color,
    errorAccent: Color,
    strings: AppStrings,
    onClick: () -> Unit,
    onTestPing: () -> Unit
) {
    val isConnected = vpnState is VpnState.Connected
    val isConnecting = vpnState is VpnState.Connecting

    val barContainer = MaterialTheme.colorScheme.surface.copy(alpha = if (isDark) 0.96f else 0.98f)
    val borderColor = when {
        isConnected || isConnecting || vpnState is VpnState.Error -> accentColor.copy(alpha = 0.72f)
        else -> MaterialTheme.colorScheme.outline.copy(alpha = 0.75f)
    }

    Card(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("vpn_connect_button"),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = barContainer),
        border = BorderStroke(if (isConnected) 1.5.dp else 1.dp, borderColor)
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // Primary Connection Header Row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Status Emblem
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(13.dp))
                        .background(accentColor.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center
                ) {
                    if (isConnecting) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.4.dp,
                            color = accentColor
                        )
                    } else {
                        Icon(
                            imageVector = if (isConnected) Icons.Filled.Shield else Icons.Filled.PowerSettingsNew,
                            contentDescription = if (isConnected) strings.disconnectAction else strings.connectAction,
                            tint = accentColor,
                            modifier = Modifier.size(23.dp)
                        )
                    }
                }

                // Status & Live Timer / Hint
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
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
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }

                    if (isConnected) {
                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                            val protoSuffix = activeProfile?.protocol?.displayName?.let { " • $it" }.orEmpty()
                            Text(
                                text = "${formatDuration(elapsedSec)}$protoSuffix",
                                style = MaterialTheme.typography.bodySmall.copy(
                                    fontFamily = MonoFont,
                                    fontWeight = FontWeight.SemiBold,
                                    letterSpacing = 0.6.sp
                                ),
                                color = connectedAccent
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
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                // Action Pill
                val pillBg = when {
                    isConnected -> errorAccent.copy(alpha = if (isDark) 0.24f else 0.14f)
                    isConnecting -> accentColor.copy(alpha = 0.18f)
                    else -> MaterialTheme.colorScheme.primary
                }
                val pillFg = when {
                    isConnected -> errorAccent
                    isConnecting -> accentColor
                    else -> MaterialTheme.colorScheme.onPrimary
                }
                Surface(
                    shape = RoundedCornerShape(13.dp),
                    color = pillBg
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 13.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.PowerSettingsNew,
                            contentDescription = null,
                            tint = pillFg,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = when {
                                isConnected -> strings.disconnectAction
                                isConnecting -> strings.cancelConnectAction
                                else -> strings.connectAction
                            },
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = pillFg
                        )
                    }
                }
            }

            // Integrated Real Delay Strip directly inside the Connection Card
            HorizontalDivider(
                color = MaterialTheme.colorScheme.outline.copy(alpha = 0.24f),
                modifier = Modifier.padding(horizontal = 14.dp)
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Speed,
                        contentDescription = strings.realDelayLabel,
                        tint = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.size(18.dp)
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = strings.realDelayLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                val pingVal = stats.lastPingMs?.let { "$it ms" } ?: "-- ms"
                                Text(
                                    text = "$pingVal • ${stats.activeTunnels} ${strings.activeTunnelsLabel}",
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontFamily = MonoFont,
                                        fontWeight = FontWeight.Bold
                                    ),
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                        if (realDelayError != null && !isPinging) {
                            Text(
                                text = "${strings.delayFailed}: $realDelayError",
                                style = MaterialTheme.typography.labelSmall,
                                color = errorAccent,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                Spacer(Modifier.width(8.dp))

                FilledTonalButton(
                    onClick = onTestPing,
                    enabled = !isPinging && activeProfile != null,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    modifier = Modifier
                        .heightIn(min = 38.dp)
                        .testTag("ping_test_button"),
                    shape = RoundedCornerShape(11.dp)
                ) {
                    if (isPinging) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(14.dp),
                            strokeWidth = 2.dp
                        )
                        Spacer(Modifier.width(5.dp))
                        Text(strings.testingPing, style = MaterialTheme.typography.labelSmall)
                    } else {
                        Text(strings.testRealDelayAction, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold)
                    }
                }
            }

            if (isConnecting) {
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.dp),
                    color = accentColor,
                    trackColor = accentColor.copy(alpha = 0.20f)
                )
            } else if (isConnected) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.dp)
                        .background(connectedAccent.copy(alpha = 0.85f))
                )
            }
        }
    }
}

@Composable
private fun CompactGeoLocationCard(
    lang: AppLang,
    strings: AppStrings,
    geoLocation: GeoLocationInfo?,
    isTestingGeo: Boolean,
    geoError: String?,
    canTest: Boolean,
    cardBg: Color,
    cardBorder: Color,
    errorAccent: Color,
    onTestGeo: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = cardBg),
        border = BorderStroke(1.dp, cardBorder)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                when {
                    geoLocation != null -> {
                        // Single sleek horizontal hop line: Flag Country -> Flag Country [Colo]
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
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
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
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                                )
                            }
                        }

                        // Compact secondary metadata line (IP / city)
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

                    isTestingGeo -> {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Public,
                                contentDescription = strings.geoLocationTitle,
                                tint = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = strings.geoTesting,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    geoError != null -> {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Public,
                                contentDescription = strings.geoLocationTitle,
                                tint = errorAccent,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = strings.geoFailed,
                                style = MaterialTheme.typography.bodySmall,
                                color = errorAccent
                            )
                        }
                    }

                    else -> {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Public,
                                contentDescription = strings.geoLocationTitle,
                                tint = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.size(18.dp)
                            )
                            Column {
                                Text(
                                    text = strings.geoLocationTitle,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = strings.geoTapToTest,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.width(8.dp))

            // 48dp accessible Globe action button
            FilledTonalIconButton(
                onClick = onTestGeo,
                enabled = canTest && !isTestingGeo,
                modifier = Modifier
                    .size(44.dp)
                    .testTag("geo_location_test_button")
            ) {
                if (isTestingGeo) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp
                    )
                } else {
                    Icon(
                        imageVector = Icons.Filled.Public,
                        contentDescription = strings.geoTestButtonDesc,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun CompactTrafficStrip(
    strings: AppStrings,
    stats: VpnStats,
    downloadTint: Color,
    uploadTint: Color,
    cardBg: Color,
    cardBorder: Color
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = cardBg),
        border = BorderStroke(1.dp, cardBorder)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Download half
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.ArrowDownward,
                    contentDescription = strings.downloadLabel,
                    tint = downloadTint,
                    modifier = Modifier.size(16.dp)
                )
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Column {
                        Text(
                            text = "${formatBytes(stats.rxBps)}/s",
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontFamily = MonoFont,
                                fontWeight = FontWeight.Bold
                            ),
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1
                        )
                        Text(
                            text = formatBytes(stats.rxBytes),
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1
                        )
                    }
                }
            }

            // Subtle vertical divider
            Box(
                modifier = Modifier
                    .padding(horizontal = 8.dp)
                    .width(1.dp)
                    .height(26.dp)
                    .background(MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
            )

            // Upload half
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.ArrowUpward,
                    contentDescription = strings.uploadLabel,
                    tint = uploadTint,
                    modifier = Modifier.size(16.dp)
                )
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Column {
                        Text(
                            text = "${formatBytes(stats.txBps)}/s",
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontFamily = MonoFont,
                                fontWeight = FontWeight.Bold
                            ),
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1
                        )
                        Text(
                            text = formatBytes(stats.txBytes),
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1
                        )
                    }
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
