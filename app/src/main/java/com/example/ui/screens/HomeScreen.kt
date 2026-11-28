package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Router
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.VpnKey
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.model.TunnelMode
import com.example.model.VpnConnectionState
import com.example.ui.VpnUiState
import com.example.ui.i18n.AppStrings
import com.example.ui.theme.AmberConnecting
import com.example.ui.theme.CoralError
import com.example.ui.theme.CyanAccent
import com.example.ui.theme.EmeraldBright
import com.example.ui.theme.EmeraldPrimary
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.ObsidianBorder
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.ObsidianSurfaceElevated
import com.example.ui.theme.SpaceGroteskFontFamily
import com.example.ui.theme.TwilightIndigo
import com.example.ui.theme.TwilightIndigoSoft
import kotlinx.coroutines.delay
import java.util.Locale

@Composable
fun HomeScreen(
    uiState: VpnUiState,
    strings: AppStrings,
    onToggleConnection: () -> Unit,
    onSelectMode: (TunnelMode) -> Unit,
    onRunPingTest: () -> Unit,
    onOpenConfig: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scrollState = rememberScrollState()

    val accentColor by animateColorAsState(
        targetValue = when (uiState.connectionState) {
            is VpnConnectionState.Connected -> EmeraldPrimary
            is VpnConnectionState.Connecting -> AmberConnecting
            is VpnConnectionState.Error -> CoralError
            is VpnConnectionState.Disconnected -> TwilightIndigo
        },
        animationSpec = tween(450),
        label = "accent_color"
    )

    val secondaryAccent by animateColorAsState(
        targetValue = when (uiState.connectionState) {
            is VpnConnectionState.Connected -> CyanAccent
            is VpnConnectionState.Connecting -> Color(0xFFFBBF24)
            is VpnConnectionState.Error -> Color(0xFFFB7185)
            is VpnConnectionState.Disconnected -> TwilightIndigoSoft
        },
        animationSpec = tween(450),
        label = "secondary_accent"
    )

    var nowMillis by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(uiState.isConnected, uiState.stats.connectedAtMillis) {
        while (uiState.isConnected && uiState.stats.connectedAtMillis > 0L) {
            nowMillis = System.currentTimeMillis()
            delay(1000L)
        }
    }
    val elapsedSec = if (uiState.isConnected && uiState.stats.connectedAtMillis > 0L) {
        ((nowMillis - uiState.stats.connectedAtMillis) / 1000L).coerceAtLeast(0L)
    } else {
        0L
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .drawBehind {
                drawRect(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            accentColor.copy(alpha = 0.20f),
                            secondaryAccent.copy(alpha = 0.06f),
                            Color.Transparent
                        ),
                        center = Offset(size.width * 0.5f, size.height * 0.22f),
                        radius = size.maxDimension * 0.62f
                    )
                )
            }
            .verticalScroll(scrollState)
            .padding(horizontal = 20.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Header bar
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(
                    text = strings.appTitle,
                    style = MaterialTheme.typography.headlineMedium.copy(
                        fontFamily = SpaceGroteskFontFamily,
                        fontWeight = FontWeight.Bold
                    ),
                    color = MaterialTheme.colorScheme.onBackground
                )
                Text(
                    text = strings.appSubtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Surface(
                shape = RoundedCornerShape(50),
                color = accentColor.copy(alpha = 0.14f),
                border = BorderStroke(1.dp, accentColor.copy(alpha = 0.4f))
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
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
                        text = when (uiState.connectionState) {
                            is VpnConnectionState.Connected -> strings.statusConnected
                            is VpnConnectionState.Connecting -> strings.statusConnecting
                            is VpnConnectionState.Error -> strings.statusError
                            is VpnConnectionState.Disconnected -> strings.statusDisconnected
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = accentColor
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(24.dp))

        // Hero Power Core
        OrbitalPowerButton(
            state = uiState.connectionState,
            accentColor = accentColor,
            secondaryAccent = secondaryAccent,
            onClick = onToggleConnection
        )

        Spacer(modifier = Modifier.height(14.dp))

        // Timer & Action hint
        if (uiState.isConnected) {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Text(
                    text = formatDuration(elapsedSec),
                    style = MaterialTheme.typography.displaySmall.copy(
                        fontFamily = JetBrainsMonoFontFamily,
                        fontSize = 28.sp
                    ),
                    color = EmeraldBright
                )
            }
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = strings.tapToDisconnect,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            val hint = when (val st = uiState.connectionState) {
                is VpnConnectionState.Connecting -> strings.connectingHint
                is VpnConnectionState.Error -> st.message
                else -> strings.tapToConnect
            }
            Text(
                text = hint,
                style = MaterialTheme.typography.bodyMedium,
                color = if (uiState.connectionState is VpnConnectionState.Error) CoralError else MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        Spacer(modifier = Modifier.height(24.dp))

        // Live Speed & Traffic Row
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            TelemetryCard(
                modifier = Modifier.weight(1f),
                icon = Icons.Rounded.ArrowDownward,
                iconTint = EmeraldBright,
                title = strings.downloadLabel,
                primaryValue = "${formatBytes(uiState.stats.rxSpeedBps)}/s",
                secondaryValue = formatBytes(uiState.stats.rxBytes)
            )
            TelemetryCard(
                modifier = Modifier.weight(1f),
                icon = Icons.Rounded.ArrowUpward,
                iconTint = CyanAccent,
                title = strings.uploadLabel,
                primaryValue = "${formatBytes(uiState.stats.txSpeedBps)}/s",
                secondaryValue = formatBytes(uiState.stats.txBytes)
            )
        }

        Spacer(modifier = Modifier.height(12.dp))

        // Latency & Active Tunnels Card
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.medium,
            colors = CardDefaults.cardColors(containerColor = ObsidianSurface),
            border = BorderStroke(1.dp, ObsidianBorder)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(CyanAccent.copy(alpha = 0.12f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Speed,
                            contentDescription = strings.pingLabel,
                            tint = CyanAccent
                        )
                    }
                    Column {
                        Text(
                            text = strings.pingLabel,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                            val pingText = uiState.stats.lastPingMs?.let { "${it} ms" } ?: "-- ms"
                            Text(
                                text = "$pingText  •  ${uiState.stats.activeTunnels} ${if (uiState.stats.activeTunnels == 1) "flow" else "flows"}",
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontFamily = JetBrainsMonoFontFamily
                                ),
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }

                FilledTonalButton(
                    onClick = onRunPingTest,
                    enabled = !uiState.isTestingPing,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("ping_test_button"),
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = ObsidianSurfaceElevated,
                        contentColor = CyanAccent
                    )
                ) {
                    if (uiState.isTestingPing) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = CyanAccent
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(text = strings.testingPing, style = MaterialTheme.typography.labelMedium)
                    } else {
                        Text(text = strings.testPingAction, style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        // Active Worker Profile Summary Card
        val profile = uiState.activeProfile
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .clip(MaterialTheme.shapes.medium)
                .clickable(onClick = onOpenConfig)
                .testTag("active_server_card"),
            shape = MaterialTheme.shapes.medium,
            colors = CardDefaults.cardColors(containerColor = ObsidianSurface),
            border = BorderStroke(1.dp, ObsidianBorder)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Public,
                            contentDescription = strings.activeServerTitle,
                            tint = EmeraldBright,
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            text = profile.name,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = if (profile.useCleanIp) EmeraldPrimary.copy(alpha = 0.14f) else TwilightIndigo.copy(alpha = 0.18f)
                    ) {
                        Text(
                            text = if (profile.useCleanIp) strings.cleanIpTag else strings.directRouteTag,
                            style = MaterialTheme.typography.labelMedium,
                            color = if (profile.useCleanIp) EmeraldBright else TwilightIndigoSoft,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }

                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = profile.workerHost,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val ips = profile.cleanIpList
                        val protos = profile.subprotocolList
                        val edgeLabel = when {
                            !profile.useCleanIp || ips.isEmpty() -> "Direct TLS"
                            ips.size == 1 -> "Edge: ${ips.first()}"
                            else -> "Edge: ${ips.size} Clean IPs"
                        }
                        val protoLabel = if (protos.size == 1) protos.first() else "${protos.size} protos"
                        val routeInfo = uiState.stats.lastRouteUsed.takeIf { uiState.isConnected && it.isNotBlank() }
                            ?: "$edgeLabel  •  Proto: $protoLabel  •  DNS: ${profile.dnsServer}"
                        Text(
                            text = routeInfo,
                            style = MaterialTheme.typography.labelSmall,
                            color = CyanAccent.copy(alpha = 0.85f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        // Tunnel Mode Selector
        Text(
            text = strings.tunnelModeTitle,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 8.dp)
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            ModeChoiceCard(
                modifier = Modifier.weight(1f),
                icon = Icons.Rounded.Shield,
                title = strings.modeFullVpn,
                subtitle = strings.modeFullVpnDesc,
                selected = uiState.settings.tunnelMode == TunnelMode.VPN_AND_SOCKS5,
                enabled = !uiState.isConnected && !uiState.isConnecting,
                testTag = "mode_vpn_button",
                onClick = { onSelectMode(TunnelMode.VPN_AND_SOCKS5) }
            )
            ModeChoiceCard(
                modifier = Modifier.weight(1f),
                icon = Icons.Rounded.Router,
                title = strings.modeSocksOnly,
                subtitle = strings.modeSocksOnlyDesc,
                selected = uiState.settings.tunnelMode == TunnelMode.SOCKS5_ONLY,
                enabled = !uiState.isConnected && !uiState.isConnecting,
                testTag = "mode_socks_button",
                onClick = { onSelectMode(TunnelMode.SOCKS5_ONLY) }
            )
        }

        Spacer(modifier = Modifier.height(14.dp))

        // Local SOCKS5 Endpoint Copy Card
        val socksEndpoint = "127.0.0.1:${profile.socksPort}"
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.medium,
            colors = CardDefaults.cardColors(containerColor = ObsidianSurface),
            border = BorderStroke(1.dp, ObsidianBorder)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Hub,
                        contentDescription = strings.localSocksTitle,
                        tint = TwilightIndigoSoft
                    )
                    Column {
                        Text(
                            text = strings.localSocksTitle,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                            Text(
                                text = "socks5://$socksEndpoint",
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontFamily = JetBrainsMonoFontFamily
                                ),
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
                IconButton(
                    onClick = {
                        copyText(context, "SOCKS5", socksEndpoint, strings.copiedToClipboard)
                    },
                    modifier = Modifier.testTag("copy_socks_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ContentCopy,
                        contentDescription = strings.copyAction,
                        tint = EmeraldBright
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(24.dp))
    }
}

@Composable
private fun OrbitalPowerButton(
    state: VpnConnectionState,
    accentColor: Color,
    secondaryAccent: Color,
    onClick: () -> Unit
) {
    val isConnecting = state is VpnConnectionState.Connecting
    val isConnected = state is VpnConnectionState.Connected

    val infiniteTransition = rememberInfiniteTransition(label = "orbital_transition")
    val rotation by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = if (isConnecting) 1600 else if (isConnected) 7000 else 14000,
                easing = LinearEasing
            ),
            repeatMode = RepeatMode.Restart
        ),
        label = "orbit_rotation"
    )
    val pulse by infiniteTransition.animateFloat(
        initialValue = 0.92f,
        targetValue = 1.06f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = if (isConnecting) 900 else 2200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulse_scale"
    )

    val coreScale by animateFloatAsState(
        targetValue = if (isConnected) 1.03f else 1.0f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy),
        label = "core_scale"
    )

    Box(
        modifier = Modifier.size(216.dp),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val center = Offset(size.width / 2f, size.height / 2f)
            val outerRadius = (size.minDimension / 2f) - 10.dp.toPx()
            val midRadius = outerRadius - 14.dp.toPx()

            // Outer ambient halo
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        accentColor.copy(alpha = if (isConnected) 0.28f else 0.14f),
                        Color.Transparent
                    ),
                    center = center,
                    radius = outerRadius * pulse
                ),
                radius = outerRadius * pulse,
                center = center
            )

            // Subtle static orbital track
            drawCircle(
                color = accentColor.copy(alpha = 0.18f),
                radius = outerRadius,
                center = center,
                style = Stroke(width = 1.5.dp.toPx())
            )

            // Rotating active orbital arc 1
            drawArc(
                brush = Brush.sweepGradient(
                    colors = listOf(Color.Transparent, accentColor, secondaryAccent, Color.Transparent)
                ),
                startAngle = rotation,
                sweepAngle = if (isConnecting) 220f else 130f,
                useCenter = false,
                topLeft = Offset(center.x - outerRadius, center.y - outerRadius),
                size = Size(outerRadius * 2f, outerRadius * 2f),
                style = Stroke(width = 3.5.dp.toPx(), cap = StrokeCap.Round)
            )

            // Counter-rotating inner telemetry arc
            drawArc(
                color = secondaryAccent.copy(alpha = if (isConnected) 0.55f else 0.25f),
                startAngle = -rotation * 1.3f,
                sweepAngle = 80f,
                useCenter = false,
                topLeft = Offset(center.x - midRadius, center.y - midRadius),
                size = Size(midRadius * 2f, midRadius * 2f),
                style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round)
            )
        }

        // Tactile circular connect core
        Box(
            modifier = Modifier
                .size(144.dp)
                .scale(coreScale)
                .clip(CircleShape)
                .background(
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            ObsidianSurfaceElevated,
                            ObsidianSurface
                        )
                    )
                )
                .border(
                    width = 2.dp,
                    brush = Brush.linearGradient(
                        colors = listOf(accentColor, secondaryAccent.copy(alpha = 0.6f))
                    ),
                    shape = CircleShape
                )
                .clickable(onClick = onClick)
                .testTag("vpn_connect_button"),
            contentAlignment = Alignment.Center
        ) {
            if (isConnecting) {
                CircularProgressIndicator(
                    modifier = Modifier.size(54.dp),
                    strokeWidth = 4.dp,
                    color = accentColor
                )
            } else {
                Icon(
                    imageVector = Icons.Rounded.PowerSettingsNew,
                    contentDescription = if (isConnected) "Disconnect VPN" else "Connect VPN",
                    tint = accentColor,
                    modifier = Modifier.size(56.dp)
                )
            }
        }
    }
}

@Composable
private fun TelemetryCard(
    icon: ImageVector,
    iconTint: Color,
    title: String,
    primaryValue: String,
    secondaryValue: String,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier,
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = ObsidianSurface),
        border = BorderStroke(1.dp, ObsidianBorder)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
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
                    text = primaryValue,
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontFamily = JetBrainsMonoFontFamily,
                        fontWeight = FontWeight.Bold
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1
                )
                Text(
                    text = secondaryValue,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun ModeChoiceCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    selected: Boolean,
    enabled: Boolean,
    testTag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val borderColor = if (selected) EmeraldPrimary else ObsidianBorder
    val bgColor = if (selected) EmeraldPrimary.copy(alpha = 0.12f) else ObsidianSurface
    Card(
        modifier = modifier
            .heightIn(min = 96.dp)
            .clip(MaterialTheme.shapes.medium)
            .clickable(enabled = enabled, onClick = onClick)
            .testTag(testTag),
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = bgColor),
        border = BorderStroke(if (selected) 1.5.dp else 1.dp, borderColor)
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = title,
                tint = if (selected) EmeraldBright else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp)
            )
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge,
                color = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 11.sp, lineHeight = 15.sp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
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

private fun copyText(context: Context, label: String, text: String, toastMsg: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    cm.setPrimaryClip(ClipData.newPlainText(label, text))
    Toast.makeText(context, "$toastMsg: $text", Toast.LENGTH_SHORT).show()
}
