package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.example.model.AppLanguage
import com.example.model.VpnProfile
import com.example.ui.VpnUiState
import com.example.ui.i18n.AppStrings
import com.example.ui.theme.CoralError
import com.example.ui.theme.CyanAccent
import com.example.ui.theme.EmeraldBright
import com.example.ui.theme.EmeraldPrimary
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.ObsidianBorder
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.ObsidianSurfaceElevated
import com.example.ui.theme.TwilightIndigoSoft
import java.util.UUID

@Composable
fun ConfigScreen(
    uiState: VpnUiState,
    strings: AppStrings,
    onSelectProfile: (String) -> Unit,
    onSaveProfile: (VpnProfile) -> Unit,
    onDeleteProfile: (String) -> Unit,
    onResetDefault: () -> Unit,
    onSetLanguage: (AppLanguage) -> Unit,
    modifier: Modifier = Modifier
) {
    val scrollState = rememberScrollState()
    var editingProfile by remember { mutableStateOf<VpnProfile?>(null) }
    var isCreatingNew by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(scrollState)
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Header + Add button
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = strings.profilesTitle,
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onBackground
            )
            FilledTonalButton(
                onClick = {
                    isCreatingNew = true
                    editingProfile = VpnProfile(
                        id = "worker-${UUID.randomUUID().toString().take(8)}",
                        name = "",
                        uuid = VpnProfile.DEFAULT_UUID,
                        workerHost = VpnProfile.DEFAULT_WORKER_HOST,
                        workerUrl = VpnProfile.DEFAULT_WORKER_URL,
                        cleanIp = VpnProfile.DEFAULT_CLEAN_IP,
                        useCleanIp = true,
                        subprotocol = VpnProfile.DEFAULT_SUBPROTO,
                        socksPort = VpnProfile.DEFAULT_SOCKS_PORT,
                        dnsServer = VpnProfile.DEFAULT_DNS_SERVER
                    )
                },
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("add_profile_button"),
                colors = ButtonDefaults.filledTonalButtonColors(
                    containerColor = EmeraldPrimary.copy(alpha = 0.16f),
                    contentColor = EmeraldBright
                )
            ) {
                Icon(Icons.Rounded.Add, contentDescription = strings.addProfileAction, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(text = strings.addProfileAction, style = MaterialTheme.typography.labelLarge)
            }
        }

        if (uiState.isConnected) {
            Surface(
                shape = MaterialTheme.shapes.small,
                color = CyanAccent.copy(alpha = 0.12f),
                border = BorderStroke(1.dp, CyanAccent.copy(alpha = 0.35f))
            ) {
                Text(
                    text = strings.reconnectToApplyHint,
                    style = MaterialTheme.typography.bodyMedium,
                    color = CyanAccent,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp)
                )
            }
        }

        // Profiles List
        uiState.settings.profiles.forEach { profile ->
            val selected = profile.id == uiState.settings.selectedProfileId
            ProfileItemCard(
                profile = profile,
                selected = selected,
                canDelete = uiState.settings.profiles.size > 1,
                strings = strings,
                onSelect = { onSelectProfile(profile.id) },
                onEdit = {
                    isCreatingNew = false
                    editingProfile = profile
                },
                onDelete = { onDeleteProfile(profile.id) }
            )
        }

        // Reset Default button
        OutlinedButton(
            onClick = onResetDefault,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .testTag("reset_default_profile_button"),
            border = BorderStroke(1.dp, ObsidianBorder)
        ) {
            Icon(Icons.Rounded.Restore, contentDescription = strings.resetDefaultAction, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Text(text = strings.resetDefaultAction)
        }

        // Language Switcher Card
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
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Language,
                        contentDescription = strings.languageTitle,
                        tint = TwilightIndigoSoft
                    )
                    Text(
                        text = strings.languageTitle,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    LanguageChip(
                        label = "فارسی",
                        selected = uiState.settings.language == AppLanguage.PERSIAN,
                        testTag = "lang_persian_button",
                        onClick = { onSetLanguage(AppLanguage.PERSIAN) }
                    )
                    LanguageChip(
                        label = "English",
                        selected = uiState.settings.language == AppLanguage.ENGLISH,
                        testTag = "lang_english_button",
                        onClick = { onSetLanguage(AppLanguage.ENGLISH) }
                    )
                }
            }
        }

        // Protocol Info Card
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
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Rounded.Lock,
                    contentDescription = strings.protocolSpecTitle,
                    tint = EmeraldBright
                )
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = strings.protocolSpecTitle,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = strings.protocolSpecDesc,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))
    }

    editingProfile?.let { draft ->
        ProfileEditorDialog(
            initial = draft,
            isNew = isCreatingNew,
            strings = strings,
            onDismiss = { editingProfile = null },
            onSave = { saved ->
                onSaveProfile(saved)
                editingProfile = null
            }
        )
    }
}

@Composable
private fun ProfileItemCard(
    profile: VpnProfile,
    selected: Boolean,
    canDelete: Boolean,
    strings: AppStrings,
    onSelect: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    val border = if (selected) EmeraldPrimary else ObsidianBorder
    val bg = if (selected) EmeraldPrimary.copy(alpha = 0.08f) else ObsidianSurface
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .clickable(onClick = onSelect)
            .testTag("profile_card_${profile.id}"),
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = bg),
        border = BorderStroke(if (selected) 1.5.dp else 1.dp, border)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = if (selected) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                        contentDescription = if (selected) "Selected profile" else "Select profile",
                        tint = if (selected) EmeraldBright else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = profile.name,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Row {
                    IconButton(
                        onClick = onEdit,
                        modifier = Modifier.testTag("edit_profile_${profile.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Edit,
                            contentDescription = strings.editProfileTitle,
                            tint = CyanAccent
                        )
                    }
                    if (canDelete) {
                        IconButton(
                            onClick = onDelete,
                            modifier = Modifier.testTag("delete_profile_${profile.id}")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.DeleteOutline,
                                contentDescription = strings.deleteProfileAction,
                                tint = CoralError
                            )
                        }
                    }
                }
            }

            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(
                        text = profile.workerUrl,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    val ips = profile.cleanIpList
                    val protos = profile.subprotocolList
                    val ipSummary = when {
                        !profile.useCleanIp || ips.isEmpty() -> "Disabled"
                        ips.size == 1 -> ips.first()
                        else -> "${ips.size} IPs (${ips.first()}…)"
                    }
                    val protoSummary = if (protos.size == 1) protos.first() else "${protos.size} protos"
                    Text(
                        text = "Clean IP: $ipSummary  •  SOCKS5 :${profile.socksPort}  •  $protoSummary",
                        style = MaterialTheme.typography.labelSmall,
                        color = EmeraldBright.copy(alpha = 0.85f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun LanguageChip(
    label: String,
    selected: Boolean,
    testTag: String,
    onClick: () -> Unit
) {
    Surface(
        modifier = Modifier
            .heightIn(min = 40.dp)
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .testTag(testTag),
        shape = RoundedCornerShape(10.dp),
        color = if (selected) EmeraldPrimary.copy(alpha = 0.2f) else ObsidianSurfaceElevated,
        border = BorderStroke(1.dp, if (selected) EmeraldPrimary else ObsidianBorder)
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = if (selected) EmeraldBright else MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun ProfileEditorDialog(
    initial: VpnProfile,
    isNew: Boolean,
    strings: AppStrings,
    onDismiss: () -> Unit,
    onSave: (VpnProfile) -> Unit
) {
    var name by remember { mutableStateOf(initial.name) }
    var workerHost by remember { mutableStateOf(initial.workerHost) }
    var workerUrl by remember { mutableStateOf(initial.workerUrl) }
    var uuid by remember { mutableStateOf(initial.uuid) }
    var cleanIp by remember { mutableStateOf(initial.cleanIp) }
    var useCleanIp by remember { mutableStateOf(initial.useCleanIp) }
    var subprotocol by remember { mutableStateOf(initial.subprotocol) }
    var socksPortText by remember { mutableStateOf(initial.socksPort.toString()) }
    var dnsServer by remember { mutableStateOf(initial.dnsServer) }
    var errorText by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ObsidianSurface,
        title = {
            Text(
                text = if (isNew) strings.newProfileTitle else strings.editProfileTitle,
                style = MaterialTheme.typography.titleLarge
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(strings.fieldProfileName) },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("input_profile_name")
                )

                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            value = workerHost,
                            onValueChange = {
                                workerHost = it
                                if (workerUrl.isBlank() || workerUrl.startsWith("wss://")) {
                                    val clean = it.trim()
                                    if (clean.isNotEmpty()) {
                                        workerUrl = "wss://$clean/"
                                    }
                                }
                            },
                            label = { Text(strings.fieldWorkerHost) },
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("input_worker_host")
                        )
                        OutlinedTextField(
                            value = workerUrl,
                            onValueChange = { workerUrl = it },
                            label = { Text(strings.fieldWorkerUrl) },
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("input_worker_url")
                        )
                        OutlinedTextField(
                            value = uuid,
                            onValueChange = { uuid = it },
                            label = { Text(strings.fieldUuid) },
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("input_uuid")
                        )
                        OutlinedTextField(
                            value = cleanIp,
                            onValueChange = { cleanIp = it },
                            label = { Text(strings.fieldCleanIp) },
                            minLines = 1,
                            maxLines = 3,
                            textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("input_clean_ip")
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(text = strings.fieldUseCleanIp, style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = strings.fieldUseCleanIpDesc,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = useCleanIp,
                        onCheckedChange = { useCleanIp = it },
                        modifier = Modifier.testTag("switch_use_clean_ip")
                    )
                }

                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            value = subprotocol,
                            onValueChange = { subprotocol = it },
                            label = { Text(strings.fieldSubprotocol) },
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("input_subprotocols")
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedTextField(
                                value = socksPortText,
                                onValueChange = { socksPortText = it.filter { ch -> ch.isDigit() } },
                                label = { Text("SOCKS5") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = dnsServer,
                                onValueChange = { dnsServer = it },
                                label = { Text(strings.fieldDnsServer) },
                                singleLine = true,
                                textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }

                errorText?.let { err ->
                    Text(
                        text = err,
                        style = MaterialTheme.typography.bodyMedium,
                        color = CoralError
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val trimmedName = name.trim()
                    val trimmedHost = workerHost.trim()
                    val trimmedUuid = uuid.trim()
                    val parsedPort = socksPortText.toIntOrNull()
                    when {
                        trimmedName.isEmpty() || trimmedHost.isEmpty() || trimmedUuid.isEmpty() -> {
                            errorText = strings.validationRequiredError
                        }
                        parsedPort == null || parsedPort !in 1024..65535 -> {
                            errorText = strings.validationPortError
                        }
                        else -> {
                            val normalizedUrl = workerUrl.trim().ifEmpty { "wss://$trimmedHost/" }
                            onSave(
                                initial.copy(
                                    name = trimmedName,
                                    workerHost = trimmedHost,
                                    workerUrl = normalizedUrl,
                                    uuid = trimmedUuid,
                                    cleanIp = cleanIp.trim(),
                                    useCleanIp = useCleanIp,
                                    subprotocol = subprotocol.trim().ifEmpty { VpnProfile.DEFAULT_SUBPROTO },
                                    socksPort = parsedPort,
                                    dnsServer = dnsServer.trim().ifEmpty { VpnProfile.DEFAULT_DNS_SERVER }
                                )
                            )
                        }
                    }
                },
                modifier = Modifier.testTag("save_profile_button")
            ) {
                Text(strings.saveAction)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(strings.cancelAction)
            }
        }
    )
}
