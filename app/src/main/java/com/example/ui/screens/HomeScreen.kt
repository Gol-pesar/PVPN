package com.example.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.model.AppUpdateInfo
import com.example.model.TunnelMode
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
import com.example.vpn.RustCoreBridge
import kotlinx.coroutines.delay
import java.util.Locale

@Composable
fun HomeScreen(
    isDark: Boolean,
    strings: AppStrings,
    vpnState: VpnState,
    stats: VpnStats,
    activeProfile: VpnProfile?,
    tunnelMode: TunnelMode,
    isPinging: Boolean,
    batteryExempt: Boolean,
    availableUpdate: AppUpdateInfo?,
    updateDismissed: Boolean,
    onToggleConnect: () -> Unit,
    onSelectMode: (TunnelMode) -> Unit,
    onTestPing: () -> Unit,
    onRequestBatteryExempt: () -> Unit,
    onOpenUpdateDialog: () -> Unit,
    onDismissUpdate: () -> Unit,
    onOpenConfigs: () -> Unit,
    onOpenTelegramSocks: (Int) -> Unit
) {
    val connectedColor = if (isDark) StatusConnectedDark else StatusConnectedLight
    val connectingColor = if (isDark) StatusConnectingDark else StatusConnectingLight
    val isConnected = vpnState is VpnState.Connected
    val isConnecting = vpnState is VpnState.Connecting

    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(isConnected) {
        while (isConnected) {
            nowMs = System.currentTimeMillis()
            delay(1_000L)
        }
    }

    val statusColor by animateColorAsState(
        targetValue = when (vpnState) {
            is VpnState.Connected -> connectedColor
            is VpnState.Connecting -> connectingColor
            is VpnState.Error -> MaterialTheme.colorScheme.error
            VpnState.Disconnected -> MaterialTheme.colorScheme.secondary
        },
        label = "statusColor"
    )

    val orbScale by animateFloatAsState(
        targetValue = if (isConnected) 1.04f else 1f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy),
        label = "orbScale"
    )

    val pulseTransition = rememberInfiniteTransition(label = "pulse")
    val pulseScale by pulseTransition.animateFloat(
        initialValue = 1f,
        targetValue = 1.18f,
        animationSpec = infiniteRepeatable(
            animation = tween(1400, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulseScale"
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
                .padding(horizontal = 20.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp)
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

            // Protocol badge pill
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.90f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.55f))
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Bolt,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = if (RustCoreBridge.isAvailable) strings.protocolBadgeRust else strings.protocolBadge,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }

            // Central Power Orb
            Box(
                modifier = Modifier
                    .padding(vertical = 8.dp)
                    .size(204.dp),
                contentAlignment = Alignment.Center
            ) {
                if (isConnected || isConnecting) {
                    Box(
                        modifier = Modifier
                            .size(182.dp)
                            .scale(pulseScale)
                            .clip(CircleShape)
                            .background(statusColor.copy(alpha = 0.16f))
                    )
                }

                Box(
                    modifier = Modifier
                        .size(164.dp)
                        .scale(orbScale)
                        .clip(CircleShape)
                        .background(
                            Brush.radialGradient(
                                colors = listOf(
                                    statusColor.copy(alpha = if (isDark) 0.30f else 0.18f),
                                    MaterialTheme.colorScheme.surface.copy(alpha = 0.96f)
                                )
                            )
                        )
                        .border(
                            width = 3.dp,
                            color = statusColor,
                            shape = CircleShape
                        )
                        .clickable(enabled = !isConnecting) { onToggleConnect() }
                        .testTag("vpn_connect_button"),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (isConnecting) {
                            CircularProgressIndicator(
                                color = statusColor,
                                strokeWidth = 3.dp,
                                modifier = Modifier.size(44.dp)
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Filled.PowerSettingsNew,
                                contentDescription = if (isConnected) strings.tapToDisconnect else strings.tapToConnect,
                                tint = statusColor,
                                modifier = Modifier.size(52.dp)
                            )
                        }
                        Text(
                            text = when (vpnState) {
                                is VpnState.Connected -> {
                                    val elapsedSec = ((nowMs - (stats.connectedSinceMs ?: nowMs)) / 1000L).coerceAtLeast(0L)
                                    formatDuration(elapsedSec)
                                }
                                is VpnState.Connecting -> strings.statusConnecting
                                is VpnState.Error -> strings.statusError
                                VpnState.Disconnected -> strings.statusDisconnected
                            },
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontFamily = if (isConnected) MonoFont else MaterialTheme.typography.labelLarge.fontFamily
                            ),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }

            // Status / Error caption
            val subtitleText = when (vpnState) {
                is VpnState.Connected -> "${vpnState.routeLabel} • ${vpnState.socksEndpoint}"
                is VpnState.Error -> vpnState.message
                is VpnState.Connecting -> vpnState.profileName
                VpnState.Disconnected -> strings.tapToConnect
            }
            Text(
                text = subtitleText,
                style = MaterialTheme.typography.bodyMedium,
                color = if (vpnState is VpnState.Error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )

            // Tunnel Mode Switch
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                FilterChip(
                    selected = tunnelMode == TunnelMode.VPN_AND_SOCKS5,
                    onClick = { onSelectMode(TunnelMode.VPN_AND_SOCKS5) },
                    label = { Text(strings.modeFullVpn, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("mode_full_vpn_chip")
                )
                FilterChip(
                    selected = tunnelMode == TunnelMode.SOCKS5_ONLY,
                    onClick = { onSelectMode(TunnelMode.SOCKS5_ONLY) },
                    label = { Text(strings.modeSocksOnly, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("mode_socks5_chip")
                )
            }

            if (isConnected) {
                val socksPort = activeProfile?.socksPort ?: VpnProfile.DEFAULT_SOCKS_PORT
                FilledTonalButton(
                    onClick = { onOpenTelegramSocks(socksPort) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("telegram_socks5_button"),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.Send,
                        contentDescription = strings.connectTelegramSocksAction,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.size(8.dp))
                    Text("${strings.connectTelegramSocksAction} (:$socksPort)")
                }
            }

            // Live Speed Telemetry Cards
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                MetricTile(
                    title = strings.downloadLabel,
                    value = formatSpeed(stats.rxBps),
                    sub = "${strings.totalDownLabel}: ${formatBytes(stats.rxBytes)}",
                    icon = Icons.Filled.ArrowDownward,
                    accent = connectedColor,
                    modifier = Modifier.weight(1f)
                )
                MetricTile(
                    title = strings.uploadLabel,
                    value = formatSpeed(stats.txBps),
                    sub = "${strings.totalUpLabel}: ${formatBytes(stats.txBytes)}",
                    icon = Icons.Filled.ArrowUpward,
                    accent = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.weight(1f)
                )
            }

            // Ping + Active Tunnels Strip
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f)
                ),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f))
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Speed,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.secondary
                        )
                        Column {
                            Text(
                                text = strings.latencyLabel,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = stats.lastPingMs?.let { "${it} ms" } ?: "—",
                                style = MaterialTheme.typography.titleMedium.copy(fontFamily = MonoFont),
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.SwapVert,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "${stats.activeTunnels}",
                            style = MaterialTheme.typography.titleSmall.copy(fontFamily = MonoFont),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }

                    FilledTonalButton(
                        onClick = onTestPing,
                        enabled = activeProfile != null && !isPinging,
                        modifier = Modifier.testTag("test_ping_button"),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text(if (isPinging) strings.testingPing else strings.testPingAction)
                    }
                }
            }

            // Active Config Card
            Card(
                onClick = onOpenConfigs,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("active_config_card"),
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f)
                ),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f))
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = strings.activeConfigLabel,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.secondary
                    )
                    if (activeProfile != null) {
                        Text(
                            text = activeProfile.name,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = activeProfile.workerHost,
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = MonoFont),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (activeProfile.useCleanIp && activeProfile.cleanIp.isNotBlank()) {
                            Text(
                                text = "Clean IP: ${activeProfile.cleanIp} • SOCKS5 :${activeProfile.socksPort}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    } else {
                        Text(
                            text = strings.noConfigTitle,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.error
                        )
                        Text(
                            text = strings.noConfigBody,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
        }
    }
}

@Composable
private fun MetricTile(
    title: String,
    value: String,
    sub: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    accent: Color,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier,
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f)
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f))
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(icon, contentDescription = title, tint = accent, modifier = Modifier.size(18.dp))
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium.copy(fontFamily = MonoFont),
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1
            )
            Text(
                text = sub,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

private fun formatSpeed(bps: Long): String {
    return when {
        bps >= 1024L * 1024L -> String.format(Locale.US, "%.2f MB/s", bps / (1024.0 * 1024.0))
        bps >= 1024L -> String.format(Locale.US, "%.1f KB/s", bps / 1024.0)
        else -> "$bps B/s"
    }
}

private fun formatBytes(bytes: Long): String {
    return when {
        bytes >= 1024L * 1024L * 1024L -> String.format(Locale.US, "%.2f GB", bytes / (1024.0 * 1024.0 * 1024.0))
        bytes >= 1024L * 1024L -> String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
        bytes >= 1024L -> String.format(Locale.US, "%.1f KB", bytes / 1024.0)
        else -> "$bytes B"
    }
}

private fun formatDuration(totalSeconds: Long): String {
    val h = totalSeconds / 3600
    val m = (totalSeconds % 3600) / 60
    val s = totalSeconds % 60
    return if (h > 0) {
        String.format(Locale.US, "%02d:%02d:%02d", h, m, s)
    } else {
        String.format(Locale.US, "%02d:%02d", m, s)
    }
}
