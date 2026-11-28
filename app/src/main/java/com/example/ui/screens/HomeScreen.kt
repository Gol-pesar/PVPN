package com.example.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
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
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Router
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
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
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
import com.example.ui.theme.StatusErrorDark
import com.example.ui.theme.StatusErrorLight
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
        animationSpec = tween(400),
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

            // Status pill
            Surface(
                shape = RoundedCornerShape(50),
                color = accentColor.copy(alpha = 0.14f),
                border = BorderStroke(1.dp, accentColor.copy(alpha = 0.45f))
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(9.dp)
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
                        color = accentColor
                    )
                }
            }

            // Power Button
            PalangPowerOrb(
                isConnected = isConnected,
                isConnecting = isConnecting,
                accentColor = accentColor,
                onClick = onToggleConnect
            )

            // Timer / hint
            if (isConnected) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Text(
                        text = formatDuration(elapsedSec),
                        style = MaterialTheme.typography.displaySmall.copy(
                            fontFamily = MonoFont,
                            fontSize = 26.sp
                        ),
                        color = connectedAccent
                    )
                }
                Text(
                    text = strings.tapToDisconnect,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                val hint = when (vpnState) {
                    is VpnState.Connecting -> strings.connectingHint
                    is VpnState.Error -> vpnState.message
                    else -> strings.tapToConnect
                }
                Text(
                    text = hint,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (vpnState is VpnState.Error) errorAccent else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            // Tunnel Mode Toggle
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = tunnelMode == TunnelMode.VPN_AND_SOCKS5,
                    enabled = !isConnected && !isConnecting,
                    onClick = { onSelectMode(TunnelMode.VPN_AND_SOCKS5) },
                    leadingIcon = { Icon(Icons.Filled.Shield, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    label = { Text(strings.modeFullVpn, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("mode_vpn_button")
                )
                FilterChip(
                    selected = tunnelMode == TunnelMode.SOCKS5_ONLY,
                    enabled = !isConnected && !isConnecting,
                    onClick = { onSelectMode(TunnelMode.SOCKS5_ONLY) },
                    leadingIcon = { Icon(Icons.Filled.Router, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    label = { Text(strings.modeSocksOnly, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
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
                    totalText = formatBytes(stats.rxBytes)
                )
                MetricCard(
                    modifier = Modifier.weight(1f),
                    icon = Icons.Filled.ArrowUpward,
                    iconTint = MaterialTheme.colorScheme.secondary,
                    title = strings.uploadLabel,
                    speedText = "${formatBytes(stats.txBps)}/s",
                    totalText = formatBytes(stats.txBytes)
                )
            }

            // Latency & Flows Card
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f)
                ),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f))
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
                            contentDescription = strings.pingLabel,
                            tint = MaterialTheme.colorScheme.secondary
                        )
                        Column {
                            Text(
                                text = strings.pingLabel,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                val pingVal = stats.lastPingMs?.let { "$it ms" } ?: "-- ms"
                                Text(
                                    text = "$pingVal • ${stats.activeTunnels} ${strings.activeTunnelsLabel}",
                                    style = MaterialTheme.typography.titleSmall.copy(fontFamily = MonoFont),
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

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
                            Text(strings.testPingAction)
                        }
                    }
                }
            }

            // Active Config Card
            Card(
                onClick = onOpenConfigs,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("active_config_card"),
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f)
                ),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f))
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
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
                                imageVector = Icons.Filled.Public,
                                contentDescription = strings.activeConfigLabel,
                                tint = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.size(20.dp)
                            )
                            Text(
                                text = activeProfile?.name ?: strings.noConfigTitle,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        TextButton(onClick = onOpenConfigs) {
                            Text(strings.openConfigsAction)
                        }
                    }

                    if (activeProfile != null) {
                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                            Text(
                                text = activeProfile.workerHost,
                                style = MaterialTheme.typography.bodySmall.copy(fontFamily = MonoFont),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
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
                                color = MaterialTheme.colorScheme.secondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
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
private fun PalangPowerOrb(
    isConnected: Boolean,
    isConnecting: Boolean,
    accentColor: Color,
    onClick: () -> Unit
) {
    val infiniteTransition = rememberInfiniteTransition(label = "orb_transition")
    val rotation by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = if (isConnecting) 1500 else if (isConnected) 6500 else 13000,
                easing = LinearEasing
            ),
            repeatMode = RepeatMode.Restart
        ),
        label = "orb_rot"
    )
    val pulse by infiniteTransition.animateFloat(
        initialValue = 0.93f,
        targetValue = 1.05f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = if (isConnecting) 900 else 2200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "orb_pulse"
    )
    val coreScale by animateFloatAsState(
        targetValue = if (isConnected) 1.03f else 1.0f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy),
        label = "orb_scale"
    )

    val surfaceColor = MaterialTheme.colorScheme.surface
    val surfaceHighColor = MaterialTheme.colorScheme.surfaceVariant

    Box(
        modifier = Modifier.size(204.dp),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val center = Offset(size.width / 2f, size.height / 2f)
            val outerR = (size.minDimension / 2f) - 10.dp.toPx()
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        accentColor.copy(alpha = if (isConnected) 0.28f else 0.14f),
                        Color.Transparent
                    ),
                    center = center,
                    radius = outerR * pulse
                ),
                radius = outerR * pulse,
                center = center
            )
            drawCircle(
                color = accentColor.copy(alpha = 0.22f),
                radius = outerR,
                center = center,
                style = Stroke(width = 1.5.dp.toPx())
            )
            drawArc(
                color = accentColor,
                startAngle = rotation,
                sweepAngle = if (isConnecting) 210f else 120f,
                useCenter = false,
                topLeft = Offset(center.x - outerR, center.y - outerR),
                size = Size(outerR * 2f, outerR * 2f),
                style = Stroke(width = 3.5.dp.toPx(), cap = StrokeCap.Round)
            )
        }

        Box(
            modifier = Modifier
                .size(138.dp)
                .scale(coreScale)
                .clip(CircleShape)
                .background(
                    brush = Brush.verticalGradient(
                        colors = listOf(surfaceHighColor, surfaceColor)
                    )
                )
                .border(2.dp, accentColor, CircleShape)
                .clickable(onClick = onClick)
                .testTag("vpn_connect_button"),
            contentAlignment = Alignment.Center
        ) {
            if (isConnecting) {
                CircularProgressIndicator(
                    modifier = Modifier.size(50.dp),
                    strokeWidth = 4.dp,
                    color = accentColor
                )
            } else {
                Icon(
                    imageVector = Icons.Filled.PowerSettingsNew,
                    contentDescription = if (isConnected) "Disconnect" else "Connect",
                    tint = accentColor,
                    modifier = Modifier.size(54.dp)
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
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier,
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f)
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f))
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
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1
                )
                Text(
                    text = totalText,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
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
