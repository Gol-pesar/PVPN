package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.BuildConfig
import com.example.model.AmirConfigCodec
import com.example.model.PerAppMode
import com.example.model.VpnProfile
import com.example.ui.i18n.AppStrings
import com.example.ui.theme.MonoFont

@Composable
fun ConfigsScreen(
    strings: AppStrings,
    profiles: List<VpnProfile>,
    activeProfileId: String,
    perAppMode: PerAppMode,
    perAppCount: Int,
    isCheckingUpdate: Boolean,
    updateStatusMsg: String?,
    onSelectProfile: (String) -> Unit,
    onSaveProfile: (VpnProfile) -> Unit,
    onDeleteProfile: (String) -> Unit,
    onImportClipboard: () -> Unit,
    onOpenQrScanner: () -> Unit,
    onCopyProfileUri: (VpnProfile) -> Unit,
    onExportProfileQr: (VpnProfile) -> Unit,
    onOpenPerAppDialog: () -> Unit,
    onCheckUpdates: () -> Unit
) {
    var editingProfile by remember { mutableStateOf<VpnProfile?>(null) }
    var showCreateDialog by remember { mutableStateOf(false) }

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

            // Action row: Add Manual, Clipboard Import, QR Scan
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = { showCreateDialog = true },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("add_manual_config_button"),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.padding(horizontal = 2.dp))
                        Text(strings.addManualAction, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    FilledTonalButton(
                        onClick = onImportClipboard,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("import_clipboard_button"),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Icon(Icons.Filled.ContentPaste, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.padding(horizontal = 2.dp))
                        Text(strings.importClipboardAction, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = onOpenQrScanner,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("scan_qr_button"),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Icon(Icons.Filled.QrCodeScanner, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.padding(horizontal = 4.dp))
                    Text(strings.scanQrAction)
                }
            }

            if (profiles.isEmpty()) {
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(18.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f)
                        )
                    ) {
                        Column(
                            modifier = Modifier.padding(20.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(strings.noConfigTitle, style = MaterialTheme.typography.titleMedium)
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
                    Card(
                        onClick = { onSelectProfile(profile.id) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("profile_card_${profile.id}"),
                        shape = RoundedCornerShape(18.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = if (isSelected) {
                                MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.92f)
                            } else {
                                MaterialTheme.colorScheme.surface.copy(alpha = 0.92f)
                            }
                        ),
                        border = BorderStroke(
                            width = if (isSelected) 2.dp else 1.dp,
                            color = if (isSelected) {
                                MaterialTheme.colorScheme.secondary
                            } else {
                                MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)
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
                                            tint = MaterialTheme.colorScheme.secondary,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                    Text(
                                        text = profile.name,
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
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
                            Text(
                                text = profile.workerHost,
                                style = MaterialTheme.typography.bodySmall.copy(fontFamily = MonoFont),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "Clean IP: ${profile.cleanIp.ifBlank { "Direct" }} • SOCKS5 :${profile.socksPort}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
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
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f)
                    ),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f))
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
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f)
                    ),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f))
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
    var dnsServer by remember { mutableStateOf(initial?.dnsServer ?: VpnProfile.DEFAULT_DNS) }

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
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = socksPort,
                        onValueChange = { socksPort = it.filter { ch -> ch.isDigit() } },
                        label = { Text(strings.socksPortHint) },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = dnsServer,
                        onValueChange = { dnsServer = it },
                        label = { Text(strings.dnsServerHint) },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        },
        confirmButton = {
            Button(
                enabled = canSave,
                onClick = {
                    val normUrl = AmirConfigCodec.normalizeWorkerUrl(workerUrl, "")
                    val host = AmirConfigCodec.extractHost(normUrl)
                    onSave(
                        VpnProfile(
                            id = initial?.id ?: java.util.UUID.randomUUID().toString(),
                            name = name.trim().ifEmpty { host.ifEmpty { "AMIR Config" } },
                            uuid = uuid.trim(),
                            workerHost = host,
                            workerUrl = normUrl,
                            cleanIp = cleanIp.trim(),
                            useCleanIp = useCleanIp && cleanIp.isNotBlank(),
                            socksPort = socksPort.toIntOrNull()?.coerceIn(1024, 65535)
                                ?: VpnProfile.DEFAULT_SOCKS_PORT,
                            dnsServer = dnsServer.trim().ifEmpty { VpnProfile.DEFAULT_DNS }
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
