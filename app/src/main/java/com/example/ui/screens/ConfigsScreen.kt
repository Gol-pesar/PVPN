package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.example.BuildConfig
import com.example.model.AmirConfigCodec
import com.example.model.ConfigLatencyState
import com.example.model.PerAppMode
import com.example.model.VpnProfile
import com.example.ui.i18n.AppStrings
import com.example.ui.theme.MonoFont
import com.example.ui.theme.StatusConnectedDark
import com.example.ui.theme.StatusConnectedLight
import com.example.ui.theme.StatusConnectingDark
import com.example.ui.theme.StatusConnectingLight
import com.example.ui.theme.StatusErrorDark
import com.example.ui.theme.StatusErrorLight

@Composable
fun ConfigsScreen(
    isDark: Boolean,
    strings: AppStrings,
    profiles: List<VpnProfile>,
    activeProfileId: String,
    configLatencies: Map<String, ConfigLatencyState>,
    isTestingAllLatencies: Boolean,
    perAppMode: PerAppMode,
    perAppCount: Int,
    isCheckingUpdate: Boolean,
    updateStatusMsg: String?,
    onSelectProfile: (String) -> Unit,
    onSaveProfile: (VpnProfile) -> Unit,
    onDeleteProfile: (String) -> Unit,
    onTestConfigLatency: (VpnProfile) -> Unit,
    onTestAllLatencies: () -> Unit,
    onImportClipboard: () -> Unit,
    onOpenQrScanner: () -> Unit,
    onCopyProfileUri: (VpnProfile) -> Unit,
    onExportProfileQr: (VpnProfile) -> Unit,
    onOpenPerAppDialog: () -> Unit,
    onCheckUpdates: () -> Unit
) {
    var editingProfile by remember { mutableStateOf<VpnProfile?>(null) }
    var showCreateDialog by remember { mutableStateOf(false) }

    val cardBg = MaterialTheme.colorScheme.surface.copy(alpha = if (isDark) 0.90f else 0.94f)
    val cardBorder = MaterialTheme.colorScheme.outline.copy(alpha = if (isDark) 0.65f else 0.55f)

    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 600.dp)
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Text(
                    text = strings.configsTitle,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground
                )
            }

            // Action row: Add Manual, Clipboard Import, QR Scan, Test All Real Delay
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = { showCreateDialog = true },
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("add_manual_config_button"),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(strings.addManualAction, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    FilledTonalButton(
                        onClick = onImportClipboard,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("import_clipboard_button"),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Icon(Icons.Filled.ContentPaste, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(strings.importClipboardAction, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = onOpenQrScanner,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("scan_qr_button"),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Icon(Icons.Filled.QrCodeScanner, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(strings.scanQrAction)
                }
                if (profiles.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    FilledTonalButton(
                        onClick = onTestAllLatencies,
                        enabled = !isTestingAllLatencies,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("test_all_real_delay_button"),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        if (isTestingAllLatencies) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(strings.testingDelay)
                        } else {
                            Icon(Icons.Filled.Speed, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(strings.testAllRealDelayAction)
                        }
                    }
                }
            }

            if (profiles.isEmpty()) {
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(18.dp),
                        colors = CardDefaults.cardColors(containerColor = cardBg),
                        border = BorderStroke(1.dp, cardBorder)
                    ) {
                        Column(
                            modifier = Modifier.padding(20.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                strings.noConfigTitle,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                strings.noConfigBody,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            } else {
                items(profiles, key = { it.id }) { profile ->
                    val isSelected = profile.id == activeProfileId
                    val latencyState = configLatencies[profile.id] ?: ConfigLatencyState.Idle
                    Card(
                        onClick = { onSelectProfile(profile.id) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("profile_card_${profile.id}"),
                        shape = RoundedCornerShape(18.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = if (isSelected) {
                                MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.94f)
                            } else {
                                cardBg
                            }
                        ),
                        border = BorderStroke(
                            width = if (isSelected) 1.5.dp else 1.dp,
                            color = if (isSelected) {
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.75f)
                            } else {
                                cardBorder
                            }
                        )
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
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
                                    if (isSelected) {
                                        Icon(
                                            Icons.Filled.CheckCircle,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                    Text(
                                        text = profile.name,
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false)
                                    )
                                    Surface(
                                        shape = RoundedCornerShape(7.dp),
                                        color = MaterialTheme.colorScheme.secondary.copy(alpha = 0.16f)
                                    ) {
                                        Text(
                                            text = strings.protocolName,
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                fontFamily = MonoFont,
                                                fontWeight = FontWeight.Bold
                                            ),
                                            color = MaterialTheme.colorScheme.secondary,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    }
                                }
                                Row {
                                    IconButton(onClick = { onCopyProfileUri(profile) }) {
                                        Icon(Icons.Filled.ContentCopy, contentDescription = strings.copyLinkAction)
                                    }
                                    IconButton(onClick = { onExportProfileQr(profile) }) {
                                        Icon(Icons.Filled.QrCode2, contentDescription = strings.shareQrAction)
                                    }
                                    IconButton(onClick = { editingProfile = profile }) {
                                        Icon(Icons.Filled.Edit, contentDescription = strings.editAction)
                                    }
                                    IconButton(onClick = { onDeleteProfile(profile.id) }) {
                                        Icon(
                                            Icons.Filled.Delete,
                                            contentDescription = strings.deleteAction,
                                            tint = MaterialTheme.colorScheme.error
                                        )
                                    }
                                }
                            }
                            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                Text(
                                    text = profile.workerHost,
                                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = MonoFont),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                val cleanSummary = when {
                                    !profile.useCleanIp || profile.cleanIpList.isEmpty() -> "Direct"
                                    profile.cleanIpList.size > 1 -> "${profile.cleanIpList.size} Clean IPs"
                                    else -> profile.cleanIpList.first()
                                }
                                Text(
                                    text = "Clean IP: $cleanSummary • :${profile.socksPort}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Spacer(Modifier.width(8.dp))
                                ConfigRealDelayPill(
                                    isDark = isDark,
                                    state = latencyState,
                                    strings = strings,
                                    profileId = profile.id,
                                    onClick = { onTestConfigLatency(profile) }
                                )
                            }
                        }
                    }
                }
            }

            // Per-App Proxy Card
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
                            Icons.Filled.Apps,
                            contentDescription = strings.perAppTitle,
                            tint = MaterialTheme.colorScheme.secondary
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = strings.perAppTitle,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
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
                            Icons.Filled.SystemUpdate,
                            contentDescription = strings.updateCheckAction,
                            tint = MaterialTheme.colorScheme.secondary
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = strings.updateCheckAction,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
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

            item { Spacer(Modifier.height(16.dp)) }
        }
    }

    if (showCreateDialog) {
        ProfileEditorDialog(
            initial = null,
            strings = strings,
            onSave = {
                onSaveProfile(it)
                showCreateDialog = false
            },
            onDismiss = { showCreateDialog = false }
        )
    }

    editingProfile?.let { current ->
        ProfileEditorDialog(
            initial = current,
            strings = strings,
            onSave = {
                onSaveProfile(it)
                editingProfile = null
            },
            onDismiss = { editingProfile = null }
        )
    }
}

@Composable
private fun ConfigRealDelayPill(
    isDark: Boolean,
    state: ConfigLatencyState,
    strings: AppStrings,
    profileId: String,
    onClick: () -> Unit
) {
    val goodColor = if (isDark) StatusConnectedDark else StatusConnectedLight
    val midColor = if (isDark) StatusConnectingDark else StatusConnectingLight
    val badColor = if (isDark) StatusErrorDark else StatusErrorLight

    val tint = when (state) {
        is ConfigLatencyState.Success -> when {
            state.latencyMs < 450L -> goodColor
            state.latencyMs < 900L -> midColor
            else -> badColor
        }
        is ConfigLatencyState.Failed -> badColor
        else -> MaterialTheme.colorScheme.secondary
    }

    Surface(
        onClick = onClick,
        enabled = state !is ConfigLatencyState.Testing,
        shape = RoundedCornerShape(10.dp),
        color = tint.copy(alpha = 0.12f),
        border = BorderStroke(1.dp, tint.copy(alpha = 0.35f)),
        modifier = Modifier
            .heightIn(min = 36.dp)
            .testTag("config_delay_$profileId")
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            when (state) {
                ConfigLatencyState.Testing -> {
                    CircularProgressIndicator(
                        modifier = Modifier.size(13.dp),
                        strokeWidth = 1.8.dp,
                        color = tint
                    )
                    Text(
                        text = strings.testingDelay,
                        style = MaterialTheme.typography.labelSmall,
                        color = tint
                    )
                }
                is ConfigLatencyState.Success -> {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(tint)
                    )
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        Text(
                            text = "${state.latencyMs} ms",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = MonoFont,
                                fontWeight = FontWeight.Bold
                            ),
                            color = tint
                        )
                    }
                }
                is ConfigLatencyState.Failed -> {
                    Text(
                        text = strings.delayFailed,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = tint
                    )
                }
                ConfigLatencyState.Idle -> {
                    Icon(
                        imageVector = Icons.Filled.Speed,
                        contentDescription = strings.testRealDelayAction,
                        tint = tint,
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = strings.testRealDelayAction,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Medium,
                        color = tint
                    )
                }
            }
        }
    }
}

@Composable
private fun ProfileEditorDialog(
    initial: VpnProfile?,
    strings: AppStrings,
    onSave: (VpnProfile) -> Unit,
    onDismiss: () -> Unit
) {
    var name by remember { mutableStateOf(initial?.name.orEmpty()) }
    var uuid by remember { mutableStateOf(initial?.uuid.orEmpty()) }
    var workerUrl by remember { mutableStateOf(initial?.workerUrl.orEmpty()) }
    var cleanIp by remember { mutableStateOf(initial?.cleanIp.orEmpty()) }
    var useCleanIp by remember { mutableStateOf(initial?.useCleanIp ?: true) }
    var socksPort by remember { mutableStateOf((initial?.socksPort ?: VpnProfile.DEFAULT_SOCKS_PORT).toString()) }

    val canSave = uuid.isNotBlank() && workerUrl.isNotBlank()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) strings.addManualAction else strings.editAction) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(strings.profileNameHint) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = uuid,
                    onValueChange = { uuid = it },
                    label = { Text(strings.uuidHint) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = workerUrl,
                    onValueChange = { workerUrl = it },
                    label = { Text(strings.workerUrlHint) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = cleanIp,
                    onValueChange = { cleanIp = it },
                    label = { Text(strings.cleanIpHint) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(strings.useCleanIpLabel, style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = useCleanIp, onCheckedChange = { useCleanIp = it })
                }
                OutlinedTextField(
                    value = socksPort,
                    onValueChange = { socksPort = it.filter { ch -> ch.isDigit() } },
                    label = { Text(strings.socksPortHint) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                enabled = canSave,
                onClick = {
                    val normUrl = AmirConfigCodec.normalizeWorkerUrl(workerUrl, "")
                    val host = AmirConfigCodec.extractHost(normUrl)
                    val resolvedCleanIp = cleanIp.trim().ifBlank {
                        if (useCleanIp) VpnProfile.DEFAULT_CLEAN_IP else ""
                    }
                    onSave(
                        VpnProfile(
                            id = initial?.id ?: java.util.UUID.randomUUID().toString(),
                            name = name.trim().ifEmpty { host.ifEmpty { "AMIR Config" } },
                            uuid = uuid.trim(),
                            workerHost = host,
                            workerUrl = normUrl,
                            cleanIp = resolvedCleanIp,
                            useCleanIp = useCleanIp && resolvedCleanIp.isNotBlank(),
                            socksPort = socksPort.toIntOrNull()?.coerceIn(1024, 65535)
                                ?: VpnProfile.DEFAULT_SOCKS_PORT,
                            subprotocol = initial?.subprotocol ?: VpnProfile.DEFAULT_SUBPROTO,
                            dnsServer = initial?.dnsServer ?: VpnProfile.DEFAULT_DNS
                        )
                    )
                },
                modifier = Modifier.testTag("save_profile_button")
            ) {
                Text(strings.saveAction)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(strings.cancelAction) }
        }
    )
}
