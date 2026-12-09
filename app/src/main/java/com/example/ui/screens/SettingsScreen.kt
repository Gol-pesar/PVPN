package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Autorenew
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Lan
import androidx.compose.material.icons.filled.PublicOff
import androidx.compose.material.icons.filled.Router
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Shop
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.example.BuildConfig
import com.example.model.PerAppMode
import com.example.model.TunnelMode
import com.example.model.UpstreamProxyConfig
import com.example.model.VpnProfile
import com.example.model.VpnState
import com.example.ui.i18n.AppStrings
import com.example.ui.theme.MonoFont
import java.net.Inet4Address
import java.net.NetworkInterface

@Composable
fun SettingsScreen(
    isDark: Boolean,
    strings: AppStrings,
    vpnState: VpnState,
    tunnelMode: TunnelMode,
    localSocksPort: Int,
    localHttpPort: Int,
    allowLan: Boolean,
    bypassIran: Boolean,
    autoReconnect: Boolean,
    autoFailover: Boolean,
    upstreamProxy: UpstreamProxyConfig,
    activeProfile: VpnProfile?,
    perAppMode: PerAppMode,
    perAppCount: Int,
    isCheckingUpdate: Boolean,
    updateStatusMsg: String?,
    logsCount: Int,
    onSelectMode: (TunnelMode) -> Unit,
    onSaveLocalPorts: (Int, Int) -> Unit,
    onInvalidLocalPorts: () -> Unit,
    onToggleAllowLan: (Boolean) -> Unit,
    onToggleBypassIran: (Boolean) -> Unit,
    onToggleAutoReconnect: (Boolean) -> Unit,
    onToggleAutoFailover: (Boolean) -> Unit,
    onToggleUpstreamProxy: (Boolean) -> Unit,
    onSaveUpstreamProxy: (UpstreamProxyConfig) -> Unit,
    onInvalidUpstreamInput: () -> Unit,
    onOpenPerAppDialog: () -> Unit,
    onOpenLogs: () -> Unit,
    onExportBackup: () -> Unit,
    onImportBackup: () -> Unit,
    onCheckUpdates: () -> Unit,
    onOpenPlayStore: () -> Unit,
    onSharePlayStoreLink: () -> Unit,
    onCopyPlayStoreLink: () -> Unit,
    onCopyText: (String) -> Unit
) {
    val cardBg = if (isDark) {
        MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.88f)
    } else {
        MaterialTheme.colorScheme.surface.copy(alpha = 0.96f)
    }
    val cardBorder = MaterialTheme.colorScheme.outline.copy(alpha = if (isDark) 0.40f else 0.48f)
    val socksPort = localSocksPort
    val httpPort = localHttpPort
    val lanIp = remember(allowLan, vpnState) { detectDeviceLanIpv4() }
    val bindHostDisplay = if (allowLan) (lanIp ?: "0.0.0.0") else "127.0.0.1"

    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 600.dp)
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(bottom = 24.dp)
        ) {
            item {
                Text(
                    text = strings.settingsTitle,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground
                )
            }

            // Section label: Network & Routing
            item {
                Text(
                    text = strings.settingsRoutingSection,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.secondary
                )
            }

            // Tunnel Mode Selector Card (always interactive — changing auto-restarts active VPN)
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = cardBg),
                    border = BorderStroke(1.dp, cardBorder)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Tune,
                                contentDescription = strings.settingsTunnelModeTitle,
                                tint = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.size(20.dp)
                            )
                            Text(
                                text = strings.settingsTunnelModeTitle,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        Text(
                            text = strings.settingsTunnelModeHint,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FilterChip(
                                selected = tunnelMode == TunnelMode.VPN_AND_SOCKS5,
                                onClick = {
                                    if (tunnelMode != TunnelMode.VPN_AND_SOCKS5) {
                                        onSelectMode(TunnelMode.VPN_AND_SOCKS5)
                                    }
                                },
                                leadingIcon = {
                                    Icon(
                                        Icons.Filled.Shield,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                },
                                label = {
                                    Text(
                                        text = strings.modeFullVpn,
                                        style = MaterialTheme.typography.labelMedium,
                                        textAlign = TextAlign.Center
                                    )
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 50.dp)
                                    .testTag("mode_vpn_button")
                            )
                            FilterChip(
                                selected = tunnelMode == TunnelMode.SOCKS5_ONLY,
                                onClick = {
                                    if (tunnelMode != TunnelMode.SOCKS5_ONLY) {
                                        onSelectMode(TunnelMode.SOCKS5_ONLY)
                                    }
                                },
                                leadingIcon = {
                                    Icon(
                                        Icons.Filled.Router,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                },
                                label = {
                                    Text(
                                        text = strings.modeSocksOnly,
                                        style = MaterialTheme.typography.labelMedium,
                                        textAlign = TextAlign.Center
                                    )
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 50.dp)
                                    .testTag("mode_socks_button")
                            )
                        }
                    }
                }
            }

            // Smart Bypass Iranian Domains (.ir) Card
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = cardBg),
                    border = BorderStroke(1.dp, cardBorder)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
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
                                    imageVector = Icons.Filled.PublicOff,
                                    contentDescription = strings.settingsBypassIranTitle,
                                    tint = MaterialTheme.colorScheme.secondary,
                                    modifier = Modifier.size(21.dp)
                                )
                                Text(
                                    text = strings.settingsBypassIranTitle,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            Switch(
                                checked = bypassIran,
                                onCheckedChange = onToggleBypassIran,
                                modifier = Modifier.testTag("settings_bypass_iran_switch")
                            )
                        }
                        Text(
                            text = strings.settingsBypassIranSubtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // Allow Connections from the LAN + Local SOCKS5 & HTTP Proxy Ports Card
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = cardBg),
                    border = BorderStroke(1.dp, cardBorder)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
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
                                    imageVector = Icons.Filled.Lan,
                                    contentDescription = strings.settingsAllowLanTitle,
                                    tint = MaterialTheme.colorScheme.secondary,
                                    modifier = Modifier.size(22.dp)
                                )
                                Text(
                                    text = strings.settingsAllowLanTitle,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            Switch(
                                checked = allowLan,
                                onCheckedChange = onToggleAllowLan,
                                modifier = Modifier.testTag("settings_allow_lan_switch")
                            )
                        }

                        Text(
                            text = strings.settingsAllowLanSubtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        val socksEndpoint = "$bindHostDisplay:$socksPort"
                        val httpEndpoint = "$bindHostDisplay:$httpPort"
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (allowLan) {
                                MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f)
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
                            },
                            border = BorderStroke(
                                1.dp,
                                if (allowLan) {
                                    MaterialTheme.colorScheme.secondary.copy(alpha = 0.45f)
                                } else {
                                    MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
                                }
                            ),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Text(
                                    text = if (allowLan) strings.settingsAllowLanAddressLabel else strings.settingsLocalProxiesLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (allowLan) {
                                        MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.85f)
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    }
                                )
                                ProxyEndpointRow(
                                    prefix = "socks5://",
                                    endpoint = socksEndpoint,
                                    highlight = allowLan,
                                    copyDesc = strings.copyLinkAction,
                                    testTag = "settings_copy_socks_endpoint",
                                    onCopy = { onCopyText(socksEndpoint) }
                                )
                                HorizontalDivider(
                                    color = MaterialTheme.colorScheme.outline.copy(alpha = 0.22f)
                                )
                                ProxyEndpointRow(
                                    prefix = "http://",
                                    endpoint = httpEndpoint,
                                    highlight = allowLan,
                                    copyDesc = strings.copyLinkAction,
                                    testTag = "settings_copy_http_endpoint",
                                    onCopy = { onCopyText(httpEndpoint) }
                                )
                            }
                        }
                    }
                }
            }

            // Local Proxy Ports Customization Card (SOCKS5 & HTTP)
            item {
                LocalPortsSettingsCard(
                    strings = strings,
                    localSocksPort = localSocksPort,
                    localHttpPort = localHttpPort,
                    cardBg = cardBg,
                    cardBorder = cardBorder,
                    onSavePorts = onSaveLocalPorts,
                    onInvalidPorts = onInvalidLocalPorts
                )
            }

            // Psiphon-style Upstream Proxy Card (HTTP / SOCKS5)
            item {
                UpstreamProxySettingsCard(
                    strings = strings,
                    upstreamProxy = upstreamProxy,
                    cardBg = cardBg,
                    cardBorder = cardBorder,
                    onToggleEnabled = onToggleUpstreamProxy,
                    onSave = onSaveUpstreamProxy,
                    onInvalid = onInvalidUpstreamInput
                )
            }

            // Per-App Proxy Card (Connected to Settings tab)
            item {
                Card(
                    onClick = onOpenPerAppDialog,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("per_app_proxy_card"),
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = cardBg),
                    border = BorderStroke(1.dp, cardBorder)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Apps,
                            contentDescription = strings.perAppTitle,
                            tint = MaterialTheme.colorScheme.secondary
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = strings.perAppTitle,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            val modeLabel = when (perAppMode) {
                                PerAppMode.ALL -> strings.perAppAll
                                PerAppMode.BYPASS_SELECTED -> "${strings.perAppBypass} ($perAppCount)"
                                PerAppMode.ONLY_SELECTED -> "${strings.perAppOnly} ($perAppCount)"
                            }
                            Text(
                                text = modeLabel,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            // Section label: Reliability & Smart Connect
            item {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = strings.settingsReliabilitySection,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.secondary
                )
            }

            // Reliability Card: Auto-Reconnect + Auto-Failover
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = cardBg),
                    border = BorderStroke(1.dp, cardBorder)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        // Auto-Reconnect
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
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
                                        imageVector = Icons.Filled.Autorenew,
                                        contentDescription = strings.settingsAutoReconnectTitle,
                                        tint = MaterialTheme.colorScheme.secondary,
                                        modifier = Modifier.size(21.dp)
                                    )
                                    Text(
                                        text = strings.settingsAutoReconnectTitle,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                                Spacer(Modifier.width(8.dp))
                                Switch(
                                    checked = autoReconnect,
                                    onCheckedChange = onToggleAutoReconnect,
                                    modifier = Modifier.testTag("settings_auto_reconnect_switch")
                                )
                            }
                            Text(
                                text = strings.settingsAutoReconnectSubtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))

                        // Auto-Failover
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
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
                                        imageVector = Icons.Filled.SwapHoriz,
                                        contentDescription = strings.settingsAutoFailoverTitle,
                                        tint = MaterialTheme.colorScheme.secondary,
                                        modifier = Modifier.size(21.dp)
                                    )
                                    Text(
                                        text = strings.settingsAutoFailoverTitle,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                                Spacer(Modifier.width(8.dp))
                                Switch(
                                    checked = autoFailover,
                                    onCheckedChange = onToggleAutoFailover,
                                    modifier = Modifier.testTag("settings_auto_failover_switch")
                                )
                            }
                            Text(
                                text = strings.settingsAutoFailoverSubtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            // Section label: App, Backup & Updates
            item {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = strings.settingsAppSection,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.secondary
                )
            }

            // Backup & Restore JSON Card
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = cardBg),
                    border = BorderStroke(1.dp, cardBorder)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Backup,
                                contentDescription = strings.settingsBackupTitle,
                                tint = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.size(21.dp)
                            )
                            Text(
                                text = strings.settingsBackupTitle,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        Text(
                            text = strings.settingsBackupSubtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FilledTonalButton(
                                onClick = onExportBackup,
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 44.dp)
                                    .testTag("settings_export_backup_button"),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Icon(Icons.Filled.Upload, contentDescription = null, modifier = Modifier.size(17.dp))
                                Spacer(Modifier.width(5.dp))
                                Text(strings.settingsBackupExport, style = MaterialTheme.typography.labelMedium)
                            }
                            OutlinedButton(
                                onClick = onImportBackup,
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 44.dp)
                                    .testTag("settings_import_backup_button"),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(17.dp))
                                Spacer(Modifier.width(5.dp))
                                Text(strings.settingsBackupImport, style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                }
            }

            // Live Engine Logs Card (moved from bottom nav into Settings)
            item {
                Card(
                    onClick = onOpenLogs,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("settings_open_logs_card"),
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = cardBg),
                    border = BorderStroke(1.dp, cardBorder)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ReceiptLong,
                            contentDescription = strings.settingsLogsTitle,
                            tint = MaterialTheme.colorScheme.secondary
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = strings.settingsLogsTitle,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "${strings.settingsLogsSubtitle} • $logsCount ${strings.settingsLogsCountSuffix}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // Google Play Official Install & Share Card
            item {
                val playStoreDisplayUrl = "play.google.com/store/apps/details?id=${BuildConfig.APPLICATION_ID}"
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("settings_play_store_card"),
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = cardBg),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f))
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f),
                                modifier = Modifier.size(36.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Filled.Shop,
                                        contentDescription = strings.settingsPlayStoreTitle,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                            Text(
                                text = strings.settingsPlayStoreTitle,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        Text(
                            text = strings.settingsPlayStoreSubtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 12.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                    Text(
                                        text = playStoreDisplayUrl,
                                        style = MaterialTheme.typography.bodySmall.copy(
                                            fontFamily = MonoFont,
                                            fontWeight = FontWeight.SemiBold
                                        ),
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                                IconButton(
                                    onClick = onCopyPlayStoreLink,
                                    modifier = Modifier.testTag("settings_copy_play_store_link")
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.ContentCopy,
                                        contentDescription = strings.copyLinkAction,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FilledTonalButton(
                                onClick = onOpenPlayStore,
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                                modifier = Modifier
                                    .weight(1.2f)
                                    .heightIn(min = 48.dp)
                                    .testTag("settings_open_play_store_button"),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                                    contentDescription = null,
                                    modifier = Modifier.size(17.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = strings.settingsPlayStoreOpenAction,
                                    style = MaterialTheme.typography.labelMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            OutlinedButton(
                                onClick = onSharePlayStoreLink,
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("settings_share_play_store_button"),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Share,
                                    contentDescription = null,
                                    modifier = Modifier.size(17.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = strings.settingsPlayStoreShareAction,
                                    style = MaterialTheme.typography.labelMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }

            // GitHub Releases Update Card
            item {
                Card(
                    onClick = onCheckUpdates,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("check_updates_card"),
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = cardBg),
                    border = BorderStroke(1.dp, cardBorder)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.SystemUpdate,
                            contentDescription = strings.updateCheckAction,
                            tint = MaterialTheme.colorScheme.secondary
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = strings.updateCheckAction,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            val detail = when {
                                isCheckingUpdate -> strings.updateChecking
                                updateStatusMsg == "up_to_date" -> "${strings.updateUpToDate} (v${BuildConfig.VERSION_NAME})"
                                !updateStatusMsg.isNullOrBlank() -> updateStatusMsg
                                else -> "v${BuildConfig.VERSION_NAME} • Gol-pesar/PVPN"
                            }
                            Text(
                                text = detail,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }
}

internal fun detectDeviceLanIpv4(): String? = runCatching {
    val ifaces = NetworkInterface.getNetworkInterfaces() ?: return null
    val candidates = mutableListOf<String>()
    while (ifaces.hasMoreElements()) {
        val iface = ifaces.nextElement()
        if (!iface.isUp || iface.isLoopback || iface.isVirtual) continue
        val name = iface.name.orEmpty().lowercase()
        if (name.startsWith("tun") || name.startsWith("ppp") || name.startsWith("rmnet")) continue
        val addrs = iface.inetAddresses
        while (addrs.hasMoreElements()) {
            val addr = addrs.nextElement()
            if (addr is Inet4Address && !addr.isLoopbackAddress && addr.isSiteLocalAddress) {
                val ip = addr.hostAddress ?: continue
                if (name.startsWith("wlan") || name.startsWith("ap") || name.startsWith("eth")) {
                    return ip
                }
                candidates.add(ip)
            }
        }
    }
    candidates.firstOrNull()
}.getOrNull()
