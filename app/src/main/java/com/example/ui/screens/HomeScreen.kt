package com.example.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.filled.Router
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.model.AmirProtocolType
import com.example.model.AppLang
import com.example.model.AppUpdateInfo
import com.example.model.GeoLocationInfo
import com.example.model.TunnelMode
import com.example.model.VpnProfile
import com.example.model.VpnState
import com.example.model.VpnStats
import com.example.ui.components.BatteryGateCard
import com.example.ui.components.PalangLeopardStage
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
    tunnelMode: TunnelMode,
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
    onSelectMode: (TunnelMode) -> Unit,
    onToggleUseCleanIp: (Boolean) -> Unit,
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
    val isConnecting = vpnState is VpnState.Connecting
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
                .padding(horizontal = 20.dp, vertical = 10.dp),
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

            // Animated Line-Art Leopard directly above the Connect Button Card
            PalangLeopardStage(
                isInternetAvailable = isInternetAvailable,
                vpnState = vpnState,
                pingMs = stats.lastPingMs,
                accentColor = accentColor,
                strings = strings
            )

            // Executive Full-Width Connection Control Bar
            ConnectionControlBar(
                isDark = isDark,
                vpnState = vpnState,
                activeProtocol = activeProfile?.protocol,
                elapsedSec = elapsedSec,
                accentColor = accentColor,
                connectedAccent = connectedAccent,
                errorAccent = errorAccent,
                strings = strings,
                onClick = onToggleConnect
            )

            // Connection Geo-Location Bar (Globe Icon + Country Flag Emoji & Name)
            GeoLocationCard(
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

            // Clean IP Toggle Directly on Home Screen + Slow-Speed Hint
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = cardBg),
                border = BorderStroke(1.dp, cardBorder)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Dns,
                                contentDescription = strings.cleanIpToggleTitle,
                                tint = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.size(20.dp)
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
                    Text(
                        text = strings.cleanIpSlowHint,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Tunnel Mode Selector (complete text, zero ellipsis)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = tunnelMode == TunnelMode.VPN_AND_SOCKS5,
                    enabled = !isConnected && !isConnecting,
                    onClick = { onSelectMode(TunnelMode.VPN_AND_SOCKS5) },
                    leadingIcon = { Icon(Icons.Filled.Shield, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    label = {
                        Text(
                            text = strings.modeFullVpn,
                            style = MaterialTheme.typography.labelMedium,
                            textAlign = TextAlign.Center
                        )
                    },
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 52.dp)
                        .testTag("mode_vpn_button")
                )
                FilterChip(
                    selected = tunnelMode == TunnelMode.SOCKS5_ONLY,
                    enabled = !isConnected && !isConnecting,
                    onClick = { onSelectMode(TunnelMode.SOCKS5_ONLY) },
                    leadingIcon = { Icon(Icons.Filled.Router, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    label = {
                        Text(
                            text = strings.modeSocksOnly,
                            style = MaterialTheme.typography.labelMedium,
                            textAlign = TextAlign.Center
                        )
                    },
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 52.dp)
                        .testTag("mode_socks_button")
                )
            }

            // Speed & Traffic Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                MetricCard(
                    modifier = Modifier.weight(1f),
                    icon = Icons.Filled.ArrowDownward,
                    iconTint = connectedAccent,
                    title = strings.downloadLabel,
                    speedText = "${formatBytes(stats.rxBps)}/s",
                    totalText = formatBytes(stats.rxBytes),
                    cardBg = cardBg,
                    cardBorder = cardBorder
                )
                MetricCard(
                    modifier = Modifier.weight(1f),
                    icon = Icons.Filled.ArrowUpward,
                    iconTint = MaterialTheme.colorScheme.secondary,
                    title = strings.uploadLabel,
                    speedText = "${formatBytes(stats.txBps)}/s",
                    totalText = formatBytes(stats.txBytes),
                    cardBg = cardBg,
                    cardBorder = cardBorder
                )
            }

            // Real Delay & Flows Card
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = cardBg),
                border = BorderStroke(1.dp, cardBorder)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Speed,
                            contentDescription = strings.realDelayLabel,
                            tint = MaterialTheme.colorScheme.secondary
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = strings.realDelayLabel,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                val pingVal = stats.lastPingMs?.let { "$it ms" } ?: "-- ms"
                                Text(
                                    text = "$pingVal • ${stats.activeTunnels} ${strings.activeTunnelsLabel}",
                                    style = MaterialTheme.typography.titleSmall.copy(fontFamily = MonoFont),
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                            if (realDelayError != null && !isPinging) {
                                Text(
                                    text = "${strings.delayFailed}: $realDelayError",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = errorAccent
                                )
                            }
                        }
                    }

                    Spacer(Modifier.width(8.dp))

                    FilledTonalButton(
                        onClick = onTestPing,
                        enabled = !isPinging && activeProfile != null,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("ping_test_button"),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        if (isPinging) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(strings.testingPing, style = MaterialTheme.typography.labelMedium)
                        } else {
                            Text(strings.testRealDelayAction)
                        }
                    }
                }
            }

            // Active Config Card (shows full profile name, protocol AMIR/AMIR2, worker host, route & AMIR2 Proxy IP)
            Card(
                onClick = onOpenConfigs,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("active_config_card"),
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = cardBg),
                border = BorderStroke(1.dp, cardBorder)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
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
                                modifier = Modifier.size(20.dp)
                            )
                            Text(
                                text = activeProfile?.name ?: strings.noConfigTitle,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Surface(
                                shape = RoundedCornerShape(8.dp),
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
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                )
                            }
                            TextButton(onClick = onOpenConfigs) {
                                Text(strings.openConfigsAction)
                            }
                        }
                    }

                    if (activeProfile != null) {
                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                            Text(
                                text = activeProfile.workerHost,
                                style = MaterialTheme.typography.bodySmall.copy(fontFamily = MonoFont),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            val ips = activeProfile.cleanIpList
                            val protos = activeProfile.subprotocolList
                            val edgeSummary = when {
                                !activeProfile.useCleanIp || ips.isEmpty() -> "Direct TLS"
                                ips.size > 1 -> "${ips.size} Clean IPs"
                                else -> ips.first()
                            }
                            val protoSummary = if (protos.size > 1) "${protos.size} protos" else protos.first()
                            val routeText = (vpnState as? VpnState.Connected)?.routeLabel
                                ?: stats.activeRoute.ifBlank { "$edgeSummary • $protoSummary" }
                            Text(
                                text = "$routeText • SOCKS5 :${activeProfile.socksPort}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.secondary
                            )
                        }

                        if (activeProfile.protocol == AmirProtocolType.AMIR2) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                modifier = Modifier.fillMaxWidth()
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
                                                fontWeight = FontWeight.SemiBold
                                            ),
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                    }
                                    Spacer(Modifier.width(8.dp))
                                    FilledTonalButton(
                                        onClick = onPickAmir2Proxy,
                                        modifier = Modifier
                                            .heightIn(min = 44.dp)
                                            .testTag("home_amir2_proxy_button"),
                                        shape = RoundedCornerShape(12.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.Language,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(Modifier.width(6.dp))
                                        Text(strings.pickProxyIpAction, style = MaterialTheme.typography.labelMedium)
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
                    .heightIn(min = 48.dp)
                    .testTag("telegram_socks_button"),
                shape = RoundedCornerShape(16.dp)
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.Send,
                    contentDescription = strings.telegramProxyAction,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text("${strings.telegramProxyAction} (127.0.0.1:$socksPort)")
            }

            Spacer(Modifier.height(12.dp))
        }
    }
}

@Composable
private fun ConnectionControlBar(
    isDark: Boolean,
    vpnState: VpnState,
    activeProtocol: AmirProtocolType?,
    elapsedSec: Long,
    accentColor: Color,
    connectedAccent: Color,
    errorAccent: Color,
    strings: AppStrings,
    onClick: () -> Unit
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
            .heightIn(min = 84.dp)
            .testTag("vpn_connect_button"),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = barContainer),
        border = BorderStroke(if (isConnected) 1.5.dp else 1.dp, borderColor)
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Status Emblem
                Box(
                    modifier = Modifier
                        .size(46.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(accentColor.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center
                ) {
                    if (isConnecting) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(22.dp),
                            strokeWidth = 2.5.dp,
                            color = accentColor
                        )
                    } else {
                        Icon(
                            imageVector = if (isConnected) Icons.Filled.Shield else Icons.Filled.PowerSettingsNew,
                            contentDescription = if (isConnected) strings.disconnectAction else strings.connectAction,
                            tint = accentColor,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }

                // Status & Live Timer / Hint (complete text, zero truncation)
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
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
                            val protoSuffix = activeProtocol?.displayName?.let { " • $it" }.orEmpty()
                            Text(
                                text = "${formatDuration(elapsedSec)}$protoSuffix",
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    fontFamily = MonoFont,
                                    fontWeight = FontWeight.SemiBold,
                                    letterSpacing = 0.8.sp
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
                            color = if (vpnState is VpnState.Error) errorAccent else MaterialTheme.colorScheme.onSurfaceVariant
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
                    shape = RoundedCornerShape(14.dp),
                    color = pillBg
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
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
private fun GeoLocationCard(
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
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = cardBg),
        border = BorderStroke(1.dp, cardBorder)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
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
                        imageVector = Icons.Filled.Public,
                        contentDescription = strings.geoLocationTitle,
                        tint = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = strings.geoLocationTitle,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }

                Spacer(Modifier.width(8.dp))

                // Globe Icon Action Button (48dp touch target)
                FilledTonalIconButton(
                    onClick = onTestGeo,
                    enabled = canTest && !isTestingGeo,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("geo_location_test_button")
                ) {
                    if (isTestingGeo) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Filled.Public,
                            contentDescription = strings.geoTestButtonDesc,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
            }

            when {
                isTestingGeo && geoLocation == null -> {
                    Text(
                        text = strings.geoTesting,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                geoLocation != null -> {
                    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                        val sideBySide = maxWidth >= 320.dp
                        if (sideBySide) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                GeoHopPill(
                                    label = strings.geoPrimaryLabel,
                                    info = geoLocation,
                                    lang = lang,
                                    fallbackText = strings.geoUnavailable,
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("geo_primary_node")
                                )
                                GeoHopArrowBadge(
                                    icon = Icons.AutoMirrored.Filled.ArrowForward,
                                    contentDescription = strings.geoArrowDesc
                                )
                                GeoHopPill(
                                    label = strings.geoCloudflareLabel,
                                    info = geoLocation.secondary,
                                    lang = lang,
                                    fallbackText = if (isTestingGeo) strings.geoTesting else strings.geoUnavailable,
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("geo_secondary_node")
                                )
                            }
                        } else {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                GeoHopPill(
                                    label = strings.geoPrimaryLabel,
                                    info = geoLocation,
                                    lang = lang,
                                    fallbackText = strings.geoUnavailable,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("geo_primary_node")
                                )
                                GeoHopArrowBadge(
                                    icon = Icons.Filled.ArrowDownward,
                                    contentDescription = strings.geoArrowDesc
                                )
                                GeoHopPill(
                                    label = strings.geoCloudflareLabel,
                                    info = geoLocation.secondary,
                                    lang = lang,
                                    fallbackText = if (isTestingGeo) strings.geoTesting else strings.geoUnavailable,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("geo_secondary_node")
                                )
                            }
                        }
                    }
                }
                geoError != null -> {
                    Text(
                        text = strings.geoFailed,
                        style = MaterialTheme.typography.bodySmall,
                        color = errorAccent
                    )
                }
                else -> {
                    Text(
                        text = strings.geoTapToTest,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun GeoHopArrowBadge(
    icon: ImageVector,
    contentDescription: String
) {
    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.secondaryContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.55f)),
        modifier = Modifier
            .size(32.dp)
            .testTag("geo_hop_arrow")
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = MaterialTheme.colorScheme.secondary,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

@Composable
private fun GeoHopPill(
    label: String,
    info: GeoLocationInfo?,
    lang: AppLang,
    fallbackText: String,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 9.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.secondary
            )
            if (info != null) {
                Text(
                    text = "${info.flagEmoji} ${info.displayCountry(lang)}",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                val detailMeta = buildString {
                    if (info.city.isNotBlank()) append(info.city)
                    if (info.colo.isNotBlank()) {
                        if (isNotEmpty()) append(" • ")
                        append(info.colo)
                    }
                }
                if (detailMeta.isNotEmpty()) {
                    Text(
                        text = detailMeta,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (info.ip.isNotBlank()) {
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        Text(
                            text = info.ip,
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                Text(
                    text = fallbackText,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun MetricCard(
    icon: ImageVector,
    iconTint: Color,
    title: String,
    speedText: String,
    totalText: String,
    cardBg: Color,
    cardBorder: Color,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier,
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = cardBg),
        border = BorderStroke(1.dp, cardBorder)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = title,
                    tint = iconTint,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Text(
                    text = speedText,
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontFamily = MonoFont,
                        fontWeight = FontWeight.Bold
                    ),
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = totalText,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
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
