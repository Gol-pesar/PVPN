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
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Router
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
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
import com.example.model.VpnProfile
import com.example.ui.VpnUiState
import com.example.ui.components.UpdateBannerCard
import com.example.ui.i18n.AppStrings
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalPalaNgColors
import com.example.ui.theme.SpaceGroteskFontFamily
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
    onToggleTheme: () -> Unit,
    onOpenUpdateDialog: () -> Unit,
    onDismissUpdateBanner: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val colors = LocalPalaNgColors.current
    val scrollState = rememberScrollState()
    val profile = uiState.activeProfile

    val accentColor by animateColorAsState(
        targetValue = when (uiState.connectionState) {
            is VpnConnectionState.Connected -> colors.connected
            is VpnConnectionState.Connecting -> colors.connecting
            is VpnConnectionState.Error -> colors.error
            is VpnConnectionState.Disconnected -> colors.pumpkin
        },
        animationSpec = tween(400),
        label = "accent_color"
    )

    val secondaryAccent by animateColorAsState(
        targetValue = when (uiState.connectionState) {
            is VpnConnectionState.Connected -> colors.pumpkin
            is VpnConnectionState.Connecting -> colors.pumpkin
            is VpnConnectionState.Error -> colors.error
            is VpnConnectionState.Disconnected -> colors.pumpkinText
        },
        animationSpec = tween(400),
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
            .verticalScroll(scrollState)
            .padding(horizontal = 20.dp, vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Top Header: PalaNG / ALAAN + Status + Theme Switch
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.medium,
            color = colors.cardBg,
            border = BorderStroke(1.dp, colors.cardBorder)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = strings.appTitle,
                            style = MaterialTheme.typography.headlineMedium.copy(
                                fontFamily = SpaceGroteskFontFamily,
                                fontWeight = FontWeight.ExtraBold,
                                letterSpacing = 0.5.sp
                            ),
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.testTag("header_title_palang")
                        )
                        Text(
                            text = strings.appSubtitle,
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontFamily = SpaceGroteskFontFamily,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 3.sp
                            ),
                            color = colors.pumpkinText,
                            modifier = Modifier.testTag("header_subtitle_alaan")
                        )
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val statusTextColor = when (uiState.connectionState) {
                        is VpnConnectionState.Connected -> colors.connected
                        is VpnConnectionState.Connecting -> colors.pumpkinText
                        is VpnConnectionState.Error -> colors.error
                        is VpnConnectionState.Disconnected -> colors.pumpkinText
                    }
                    val statusBgColor = when (uiState.connectionState) {
                        is VpnConnectionState.Connected -> colors.connectedBg
                        is VpnConnectionState.Error -> colors.errorBg
                        else -> colors.pumpkinContainer
                    }
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = statusBgColor,
                        border = BorderStroke(1.dp, accentColor.copy(alpha = 0.55f))
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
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
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                color = statusTextColor
                            )
                        }
                    }

                    Surface(
                        shape = CircleShape,
                        color = colors.pumpkinContainer,
                        border = BorderStroke(1.dp, colors.pumpkinBorder)
                    ) {
                        IconButton(
                            onClick = onToggleTheme,
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("theme_toggle_button")
                        ) {
                            Icon(
                                imageVector = if (colors.isDark) Icons.Rounded.LightMode else Icons.Rounded.DarkMode,
                                contentDescription = strings.toggleThemeDesc,
                                tint = colors.pumpkinText
                            )
                        }
                    }
                }
            }
        }

        // GitHub Release Update Banner (when newer release exists on Gol-pesar/PVPN)
        val availableUpdate = uiState.updateState.availableUpdate
        if (availableUpdate != null && !uiState.updateState.bannerDismissed) {
            Spacer(modifier = Modifier.height(10.dp))
            UpdateBannerCard(
                updateInfo = availableUpdate,
                strings = strings,
                onOpenDetails = onOpenUpdateDialog,
                onDismiss = onDismissUpdateBanner
            )
        }

        Spacer(modifier = Modifier.height(20.dp))

        // Hero Orbital Power Button
        OrbitalPowerButton(
            state = uiState.connectionState,
            accentColor = accentColor,
            secondaryAccent = secondaryAccent,
            onClick = onToggleConnection
        )

        Spacer(modifier = Modifier.height(12.dp))

        // Timer & Action Hint pill
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = colors.cardBg,
            border = BorderStroke(1.dp, colors.cardBorder)
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                if (uiState.isConnected) {
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        Text(
                            text = formatDuration(elapsedSec),
                            style = MaterialTheme.typography.displaySmall.copy(
                                fontFamily = JetBrainsMonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 26.sp
                            ),
                            color = colors.connected
                        )
                    }
                    Text(
                        text = strings.tapToDisconnect,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    val hint = when (val st = uiState.connectionState) {
                        is VpnConnectionState.Connecting -> strings.connectingHint
                        is VpnConnectionState.Error -> st.message
                        else -> if (profile == null) strings.noConfigConnectError else strings.tapToConnect
                    }
                    Text(
                        text = hint,
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                        color = if (uiState.connectionState is VpnConnectionState.Error) {
                            colors.error
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        }
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(18.dp))

        // Live Speed & Traffic Row
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            TelemetryCard(
                modifier = Modifier.weight(1f),
                icon = Icons.Rounded.ArrowDownward,
                iconTint = colors.connected,
                title = strings.downloadLabel,
                primaryValue = "${formatBytes(uiState.stats.rxSpeedBps)}/s",
                secondaryValue = formatBytes(uiState.stats.rxBytes)
            )
            TelemetryCard(
                modifier = Modifier.weight(1f),
                icon = Icons.Rounded.ArrowUpward,
                iconTint = colors.pumpkinText,
                title = strings.uploadLabel,
                primaryValue = "${formatBytes(uiState.stats.txSpeedBps)}/s",
                secondaryValue = formatBytes(uiState.stats.txBytes)
            )
        }

        Spacer(modifier = Modifier.height(12.dp))

        // Latency & Active Flows Card
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.medium,
            colors = CardDefaults.cardColors(containerColor = colors.cardBg),
            border = BorderStroke(1.dp, colors.cardBorder)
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
                            .size(42.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(colors.pumpkinContainer),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Speed,
                            contentDescription = strings.pingLabel,
                            tint = colors.pumpkinText
                        )
                    }
                    Column {
                        Text(
                            text = strings.pingLabel,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                            val pingText = uiState.stats.lastPingMs?.let { "$it ms" } ?: "-- ms"
                            Text(
                                text = "$pingText  •  ${uiState.stats.activeTunnels} ${if (uiState.stats.activeTunnels == 1) "flow" else "flows"}",
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontFamily = JetBrainsMonoFontFamily,
                                    fontWeight = FontWeight.Bold
                                ),
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }

                FilledTonalButton(
                    onClick = onRunPingTest,
                    enabled = !uiState.isTestingPing && profile != null,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("ping_test_button"),
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = colors.pumpkin,
                        contentColor = Color(0xFF1A0E00)
                    )
                ) {
                    if (uiState.isTestingPing) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = Color(0xFF1A0E00)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = strings.testingPing,
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold)
                        )
                    } else {
                        Text(
                            text = strings.testPingAction,
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold)
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        // Active AMIR Profile Summary Card OR Empty State Prompt
        if (profile != null) {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(MaterialTheme.shapes.medium)
                    .clickable(onClick = onOpenConfig)
                    .testTag("active_server_card"),
                shape = MaterialTheme.shapes.medium,
                colors = CardDefaults.cardColors(containerColor = colors.cardBg),
                border = BorderStroke(1.5.dp, colors.pumpkinBorder)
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
                            modifier = Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Public,
                                contentDescription = strings.activeServerTitle,
                                tint = colors.pumpkinText,
                                modifier = Modifier.size(20.dp)
                            )
                            Text(
                                text = profile.name,
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = colors.pumpkinContainer,
                                border = BorderStroke(1.dp, colors.pumpkinBorder)
                            ) {
                                Text(
                                    text = VpnProfile.PROTOCOL_NAME,
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                    color = colors.pumpkinText,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = if (profile.useCleanIp && profile.cleanIp.isNotBlank()) colors.connectedBg else colors.cardElevated
                            ) {
                                Text(
                                    text = if (profile.useCleanIp && profile.cleanIp.isNotBlank()) strings.cleanIpTag else strings.directRouteTag,
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = if (profile.useCleanIp && profile.cleanIp.isNotBlank()) colors.connected else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }

                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = profile.workerHost,
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            val routeInfo = if (profile.useCleanIp && profile.cleanIp.isNotBlank()) {
                                "Edge: ${profile.cleanIp}  •  AMIR (${profile.subprotocol})  •  DNS: ${profile.dnsServer}"
                            } else {
                                "Direct TLS  •  AMIR (${profile.subprotocol})  •  DNS: ${profile.dnsServer}"
                            }
                            Text(
                                text = routeInfo,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontFamily = JetBrainsMonoFontFamily,
                                    fontWeight = FontWeight.Medium
                                ),
                                color = colors.pumpkinText,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        } else {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("empty_config_home_card"),
                shape = MaterialTheme.shapes.medium,
                colors = CardDefaults.cardColors(containerColor = colors.cardBg),
                border = BorderStroke(1.5.dp, colors.pumpkinBorder)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = strings.noConfigTitle,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = strings.noConfigHint,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Button(
                        onClick = onOpenConfig,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("home_add_config_button"),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = colors.pumpkin,
                            contentColor = Color(0xFF1A0E00)
                        )
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(strings.noConfigAction, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        // Tunnel Mode Selector Header
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = colors.cardBg,
            modifier = Modifier
                .align(Alignment.Start)
                .padding(bottom = 8.dp)
        ) {
            Text(
                text = strings.tunnelModeTitle,
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
            )
        }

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

        if (profile != null) {
            Spacer(modifier = Modifier.height(14.dp))

            val socksEndpoint = "127.0.0.1:${profile.socksPort}"
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.medium,
                colors = CardDefaults.cardColors(containerColor = colors.cardBg),
                border = BorderStroke(1.dp, colors.cardBorder)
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
                            tint = colors.pumpkinText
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
                                        fontFamily = JetBrainsMonoFontFamily,
                                        fontWeight = FontWeight.Bold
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
                            tint = colors.pumpkinText
                        )
                    }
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
    val colors = LocalPalaNgColors.current
    val isConnecting = state is VpnConnectionState.Connecting
    val isConnected = state is VpnConnectionState.Connected

    val infiniteTransition = rememberInfiniteTransition(label = "orbital_transition")
    val rotation by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = if (isConnecting) 1400 else if (isConnected) 6500 else 12000,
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
            animation = tween(durationMillis = if (isConnecting) 850 else 2200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulse_scale"
    )

    val coreScale by animateFloatAsState(
        targetValue = if (isConnected) 1.04f else 1.0f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy),
        label = "core_scale"
    )

    Box(
        modifier = Modifier.size(214.dp),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val center = Offset(size.width / 2f, size.height / 2f)
            val outerRadius = (size.minDimension / 2f) - 10.dp.toPx()
            val midRadius = outerRadius - 14.dp.toPx()

            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        accentColor.copy(alpha = if (isConnected) 0.30f else 0.20f),
                        Color.Transparent
                    ),
                    center = center,
                    radius = outerRadius * pulse
                ),
                radius = outerRadius * pulse,
                center = center
            )

            drawCircle(
                color = accentColor.copy(alpha = 0.25f),
                radius = outerRadius,
                center = center,
                style = Stroke(width = 2.dp.toPx())
            )

            drawArc(
                brush = Brush.sweepGradient(
                    colors = listOf(Color.Transparent, accentColor, secondaryAccent, Color.Transparent)
                ),
                startAngle = rotation,
                sweepAngle = if (isConnecting) 220f else 140f,
                useCenter = false,
                topLeft = Offset(center.x - outerRadius, center.y - outerRadius),
                size = Size(outerRadius * 2f, outerRadius * 2f),
                style = Stroke(width = 4.dp.toPx(), cap = StrokeCap.Round)
            )

            drawArc(
                color = secondaryAccent.copy(alpha = if (isConnected) 0.65f else 0.32f),
                startAngle = -rotation * 1.3f,
                sweepAngle = 85f,
                useCenter = false,
                topLeft = Offset(center.x - midRadius, center.y - midRadius),
                size = Size(midRadius * 2f, midRadius * 2f),
                style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round)
            )
        }

        val coreTop = if (colors.isDark) colors.cardElevated else Color.White
        val coreBottom = if (colors.isDark) colors.cardBg else colors.pumpkinContainer

        Box(
            modifier = Modifier
                .size(144.dp)
                .scale(coreScale)
                .clip(CircleShape)
                .background(
                    brush = Brush.verticalGradient(colors = listOf(coreTop, coreBottom))
                )
                .border(
                    width = 3.dp,
                    brush = Brush.linearGradient(
                        colors = listOf(accentColor, secondaryAccent)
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
                    modifier = Modifier.size(58.dp)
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
    val colors = LocalPalaNgColors.current
    Card(
        modifier = modifier,
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = colors.cardBg),
        border = BorderStroke(1.dp, colors.cardBorder)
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
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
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
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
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
    val colors = LocalPalaNgColors.current
    val borderColor = if (selected) colors.pumpkin else colors.cardBorder
    val bgColor = if (selected) colors.pumpkinContainer else colors.cardBg
    Card(
        modifier = modifier
            .heightIn(min = 96.dp)
            .clip(MaterialTheme.shapes.medium)
            .clickable(enabled = enabled, onClick = onClick)
            .testTag(testTag),
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = bgColor),
        border = BorderStroke(if (selected) 2.dp else 1.dp, borderColor)
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = title,
                tint = if (selected) colors.pumpkinText else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp)
            )
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface,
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
