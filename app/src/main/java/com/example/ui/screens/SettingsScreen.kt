package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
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
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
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
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.example.BuildConfig
import com.example.model.AppLang
import com.example.model.AutoDetectProbeResult
import com.example.model.AutoDetectScanState
import com.example.model.PerAppMode
import com.example.model.TlsFragmentConfig
import com.example.model.TunnelMode
import com.example.model.UpstreamProxyConfig
import com.example.model.VpnProfile
import com.example.model.VpnState
import com.example.model.WebCamouflageConfig
import com.example.ui.components.PalangHairlineDivider
import com.example.ui.components.PalangIconBadge
import com.example.ui.components.PalangPanel
import com.example.ui.components.PalangSectionHeader
import com.example.ui.components.PalangSegmentItem
import com.example.ui.components.PalangSegmentedBar
import com.example.ui.components.PalangStatusPill
import com.example.ui.components.PalangToggleRow
import com.example.ui.i18n.AppStrings
import com.example.ui.theme.MonoFont
import java.net.Inet4Address
import java.net.NetworkInterface

@Composable
fun SettingsScreen(
    isDark: Boolean,
    lang: AppLang,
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
    tlsFragment: TlsFragmentConfig,
    webCamouflage: WebCamouflageConfig,
    autoDetectScanState: AutoDetectScanState,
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
    onToggleTlsFragment: (Boolean) -> Unit,
    onSaveTlsFragment: (TlsFragmentConfig) -> Unit,
    onInvalidTlsFragment: () -> Unit,
    onOpenTlsFragmentScanner: () -> Unit,
    onToggleWebCamouflage: (Boolean) -> Unit,
    onSaveWebCamouflage: (WebCamouflageConfig) -> Unit,
    onStartAutoDetect: () -> Unit,
    onStopAutoDetect: () -> Unit,
    onApplyAutoDetectResult: (AutoDetectProbeResult) -> Unit,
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
                .padding(horizontal = 16.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(bottom = 26.dp)
        ) {
            // Chapter 01: Network & Routing
            item {
                PalangSectionHeader(
                    index = "01",
                    title = strings.settingsRoutingSection,
                    isDark = isDark,
                    trailing = {
                        PalangStatusPill(
                            text = if (tunnelMode == TunnelMode.VPN_AND_SOCKS5) "VPN" else "SOCKS",
                            accent = MaterialTheme.colorScheme.secondary,
                            isDark = isDark
                        )
                    }
                )
            }

            // Tunnel Mode Segmented Panel
            item {
                PalangPanel(isDark = isDark) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            PalangIconBadge(
                                icon = Icons.Filled.Tune,
                                tint = MaterialTheme.colorScheme.secondary,
                                isDark = isDark,
                                contentDescription = strings.settingsTunnelModeTitle
                            )
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = strings.settingsTunnelModeTitle,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = strings.settingsTunnelModeHint,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        PalangSegmentedBar(
                            items = listOf(
                                PalangSegmentItem(
                                    id = TunnelMode.VPN_AND_SOCKS5.name,
                                    label = strings.modeFullVpn,
                                    icon = Icons.Filled.Shield,
                                    testTag = "mode_vpn_button"
                                ),
                                PalangSegmentItem(
                                    id = TunnelMode.SOCKS5_ONLY.name,
                                    label = strings.modeSocksOnly,
                                    icon = Icons.Filled.Router,
                                    testTag = "mode_socks_button"
                                )
                            ),
                            selectedId = tunnelMode.name,
                            isDark = isDark,
                            onSelect = { id ->
                                val picked = if (id == TunnelMode.VPN_AND_SOCKS5.name) {
                                    TunnelMode.VPN_AND_SOCKS5
                                } else {
                                    TunnelMode.SOCKS5_ONLY
                                }
                                if (picked != tunnelMode) {
                                    onSelectMode(picked)
                                }
                            }
                        )
                    }
                }
            }

            // Grouped Routing Panel: Bypass Iran + Allow LAN & Local Endpoints + Per-App Proxy
            item {
                PalangPanel(
                    isDark = isDark,
                    contentPadding = PaddingValues(horizontal = 15.dp, vertical = 10.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        PalangToggleRow(
                            icon = Icons.Filled.PublicOff,
                            iconTint = MaterialTheme.colorScheme.secondary,
                            title = strings.settingsBypassIranTitle,
                            subtitle = strings.settingsBypassIranSubtitle,
                            checked = bypassIran,
                            isDark = isDark,
                            onCheckedChange = onToggleBypassIran,
                            switchTestTag = "settings_bypass_iran_switch"
                        )

                        PalangHairlineDivider(isDark = isDark)

                        PalangToggleRow(
                            icon = Icons.Filled.Lan,
                            iconTint = MaterialTheme.colorScheme.secondary,
                            title = strings.settingsAllowLanTitle,
                            subtitle = strings.settingsAllowLanSubtitle,
                            checked = allowLan,
                            isDark = isDark,
                            onCheckedChange = onToggleAllowLan,
                            switchTestTag = "settings_allow_lan_switch"
                        )

                        val socksEndpoint = "$bindHostDisplay:$socksPort"
                        val httpEndpoint = "$bindHostDisplay:$httpPort"
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = if (allowLan) {
                                MaterialTheme.colorScheme.secondaryContainer.copy(alpha = if (isDark) 0.45f else 0.72f)
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.72f)
                            },
                            border = BorderStroke(
                                0.9.dp,
                                if (allowLan) {
                                    MaterialTheme.colorScheme.secondary.copy(alpha = 0.48f)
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
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                ProxyEndpointRow(
                                    prefix = "socks5://",
                                    endpoint = socksEndpoint,
                                    highlight = allowLan,
                                    copyDesc = strings.copyLinkAction,
                                    testTag = "settings_copy_socks_endpoint",
                                    onCopy = { onCopyText(socksEndpoint) }
                                )
                                PalangHairlineDivider(isDark = isDark)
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

                        PalangHairlineDivider(isDark = isDark)

                        // Per-App Proxy Row
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 54.dp)
                                .clickable(onClick = onOpenPerAppDialog)
                                .padding(vertical = 6.dp)
                                .testTag("per_app_proxy_card"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            PalangIconBadge(
                                icon = Icons.Filled.Apps,
                                tint = MaterialTheme.colorScheme.secondary,
                                isDark = isDark,
                                contentDescription = strings.perAppTitle
                            )
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Text(
                                    text = strings.perAppTitle,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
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
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            // Chapter 02: Local Ports & Upstream Proxy
            item {
                Spacer(Modifier.height(2.dp))
                PalangSectionHeader(
                    index = "02",
                    title = strings.settingsLocalPortsTitle,
                    isDark = isDark,
                    trailing = {
                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                            PalangStatusPill(
                                text = ":$socksPort / :$httpPort",
                                accent = MaterialTheme.colorScheme.secondary,
                                isDark = isDark
                            )
                        }
                    }
                )
            }

            item {
                LocalPortsSettingsCard(
                    isDark = isDark,
                    strings = strings,
                    localSocksPort = localSocksPort,
                    localHttpPort = localHttpPort,
                    onSavePorts = onSaveLocalPorts,
                    onInvalidPorts = onInvalidLocalPorts
                )
            }

            item {
                TlsFragmentSettingsCard(
                    isDark = isDark,
                    strings = strings,
                    tlsFragment = tlsFragment,
                    onToggleEnabled = onToggleTlsFragment,
                    onSave = onSaveTlsFragment,
                    onInvalid = onInvalidTlsFragment,
                    onOpenScanner = onOpenTlsFragmentScanner
                )
            }

            item {
                WebCamouflageSettingsCard(
                    isDark = isDark,
                    lang = lang,
                    strings = strings,
                    webCamouflage = webCamouflage,
                    autoDetectScanState = autoDetectScanState,
                    onToggleEnabled = onToggleWebCamouflage,
                    onSave = onSaveWebCamouflage,
                    onStartAutoDetect = onStartAutoDetect,
                    onStopAutoDetect = onStopAutoDetect,
                    onApplyAutoDetectResult = onApplyAutoDetectResult
                )
            }

            item {
                UpstreamProxySettingsCard(
                    isDark = isDark,
                    strings = strings,
                    upstreamProxy = upstreamProxy,
                    onToggleEnabled = onToggleUpstreamProxy,
                    onSave = onSaveUpstreamProxy,
                    onInvalid = onInvalidUpstreamInput
                )
            }

            // Chapter 03: Reliability & Smart Connect
            item {
                Spacer(Modifier.height(2.dp))
                PalangSectionHeader(
                    index = "03",
                    title = strings.settingsReliabilitySection,
                    isDark = isDark
                )
            }

            item {
                PalangPanel(
                    isDark = isDark,
                    contentPadding = PaddingValues(horizontal = 15.dp, vertical = 8.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        PalangToggleRow(
                            icon = Icons.Filled.Autorenew,
                            iconTint = MaterialTheme.colorScheme.secondary,
                            title = strings.settingsAutoReconnectTitle,
                            subtitle = strings.settingsAutoReconnectSubtitle,
                            checked = autoReconnect,
                            isDark = isDark,
                            onCheckedChange = onToggleAutoReconnect,
                            switchTestTag = "settings_auto_reconnect_switch"
                        )
                        PalangHairlineDivider(isDark = isDark)
                        PalangToggleRow(
                            icon = Icons.Filled.SwapHoriz,
                            iconTint = MaterialTheme.colorScheme.secondary,
                            title = strings.settingsAutoFailoverTitle,
                            subtitle = strings.settingsAutoFailoverSubtitle,
                            checked = autoFailover,
                            isDark = isDark,
                            onCheckedChange = onToggleAutoFailover,
                            switchTestTag = "settings_auto_failover_switch"
                        )
                    }
                }
            }

            // Chapter 04: App, Backup, Logs & Distribution
            item {
                Spacer(Modifier.height(2.dp))
                PalangSectionHeader(
                    index = "04",
                    title = strings.settingsAppSection,
                    isDark = isDark,
                    trailing = {
                        PalangStatusPill(
                            text = "v${BuildConfig.VERSION_NAME}",
                            accent = MaterialTheme.colorScheme.secondary,
                            isDark = isDark
                        )
                    }
                )
            }

            // Backup & Restore Panel
            item {
                PalangPanel(isDark = isDark) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            PalangIconBadge(
                                icon = Icons.Filled.Backup,
                                tint = MaterialTheme.colorScheme.secondary,
                                isDark = isDark,
                                contentDescription = strings.settingsBackupTitle
                            )
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = strings.settingsBackupTitle,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = strings.settingsBackupSubtitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FilledTonalButton(
                                onClick = onExportBackup,
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 46.dp)
                                    .testTag("settings_export_backup_button"),
                                shape = RoundedCornerShape(13.dp)
                            ) {
                                Icon(Icons.Filled.Upload, contentDescription = null, modifier = Modifier.size(17.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = strings.settingsBackupExport,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    textAlign = TextAlign.Center
                                )
                            }
                            OutlinedButton(
                                onClick = onImportBackup,
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("settings_import_backup_button"),
                                shape = RoundedCornerShape(13.dp)
                            ) {
                                Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(17.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = strings.settingsBackupImport,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    }
                }
            }

            // Grouped System Utility Panel: Live Engine Logs + GitHub Releases Check
            item {
                PalangPanel(
                    isDark = isDark,
                    contentPadding = PaddingValues(horizontal = 15.dp, vertical = 8.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 58.dp)
                                .clickable(onClick = onOpenLogs)
                                .padding(vertical = 6.dp)
                                .testTag("settings_open_logs_card"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            PalangIconBadge(
                                icon = Icons.AutoMirrored.Filled.ReceiptLong,
                                tint = MaterialTheme.colorScheme.secondary,
                                isDark = isDark,
                                contentDescription = strings.settingsLogsTitle
                            )
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Text(
                                    text = strings.settingsLogsTitle,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = strings.settingsLogsSubtitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            PalangStatusPill(
                                text = "$logsCount",
                                accent = MaterialTheme.colorScheme.secondary,
                                isDark = isDark
                            )
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        PalangHairlineDivider(isDark = isDark)

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 58.dp)
                                .clickable(onClick = onCheckUpdates)
                                .padding(vertical = 6.dp)
                                .testTag("check_updates_card"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            PalangIconBadge(
                                icon = Icons.Filled.SystemUpdate,
                                tint = MaterialTheme.colorScheme.secondary,
                                isDark = isDark,
                                contentDescription = strings.updateCheckAction
                            )
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Text(
                                    text = strings.updateCheckAction,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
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
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            // Google Play Official Distribution Card
            item {
                val playStoreDisplayUrl = "play.google.com/store/apps/details?id=${BuildConfig.APPLICATION_ID}"
                PalangPanel(
                    isDark = isDark,
                    accentRailColor = MaterialTheme.colorScheme.secondary,
                    accentBorder = MaterialTheme.colorScheme.secondary.copy(alpha = 0.45f),
                    modifier = Modifier.testTag("settings_play_store_card")
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(11.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            PalangIconBadge(
                                icon = Icons.Filled.Shop,
                                tint = MaterialTheme.colorScheme.secondary,
                                isDark = isDark,
                                contentDescription = strings.settingsPlayStoreTitle
                            )
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = strings.settingsPlayStoreTitle,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = strings.settingsPlayStoreSubtitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.72f),
                            border = BorderStroke(0.8.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.38f)),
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
                                        modifier = Modifier
                                            .weight(1f)
                                            .padding(vertical = 8.dp)
                                    )
                                }
                                IconButton(
                                    onClick = onCopyPlayStoreLink,
                                    modifier = Modifier.testTag("settings_copy_play_store_link")
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.ContentCopy,
                                        contentDescription = strings.copyLinkAction,
                                        tint = MaterialTheme.colorScheme.secondary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = onOpenPlayStore,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.secondary,
                                    contentColor = MaterialTheme.colorScheme.onSecondary
                                ),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                                modifier = Modifier
                                    .weight(1.2f)
                                    .heightIn(min = 48.dp)
                                    .testTag("settings_open_play_store_button"),
                                shape = RoundedCornerShape(13.dp)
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
                                    fontWeight = FontWeight.Bold,
                                    textAlign = TextAlign.Center
                                )
                            }
                            OutlinedButton(
                                onClick = onSharePlayStoreLink,
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("settings_share_play_store_button"),
                                shape = RoundedCornerShape(13.dp)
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
                                    fontWeight = FontWeight.SemiBold,
                                    textAlign = TextAlign.Center
                                )
                            }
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
            if (addr is Inet4Address && !addr.isLoopbackAddress && !addr.isLinkLocalAddress) {
                val host = addr.hostAddress ?: continue
                if (name.startsWith("wlan") || name.startsWith("ap") || name.startsWith("swlan")) {
                    return host
                }
                candidates += host
            }
        }
    }
    candidates.firstOrNull()
}.getOrNull()
