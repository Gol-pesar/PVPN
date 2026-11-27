package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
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
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.example.BuildConfig
import com.example.model.AppLanguage
import com.example.model.AppThemeMode
import com.example.model.PerAppProxyMode
import com.example.model.VpnProfile
import com.example.ui.VpnUiState
import com.example.ui.components.PerAppProxyDialog
import com.example.ui.components.QrExportDialog
import com.example.ui.i18n.AppStrings
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalPalaNgColors
import java.util.UUID

@Composable
fun ConfigScreen(
    uiState: VpnUiState,
    strings: AppStrings,
    isBatteryExempt: Boolean,
    onSelectProfile: (String) -> Unit,
    onSaveProfile: (VpnProfile) -> Unit,
    onDeleteProfile: (String) -> Unit,
    onSetLanguage: (AppLanguage) -> Unit,
    onSetThemeMode: (AppThemeMode) -> Unit,
    onSetPerAppProxy: (PerAppProxyMode, Set<String>) -> Unit,
    onExportAmirUri: (VpnProfile) -> String,
    onImportClipboard: () -> Unit,
    onRequestScanQr: () -> Unit,
    onRequestPickQrFromGallery: () -> Unit,
    onOpenBatterySettings: () -> Unit,
    onCheckUpdates: () -> Unit,
    onOpenReleasesPage: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val colors = LocalPalaNgColors.current
    val scrollState = rememberScrollState()
    var editingProfile by remember { mutableStateOf<VpnProfile?>(null) }
    var isCreatingNew by remember { mutableStateOf(false) }
    var qrExportProfile by remember { mutableStateOf<VpnProfile?>(null) }
    var showPerAppDialog by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(scrollState)
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Header + Add button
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
                Text(
                    text = strings.profilesTitle,
                    style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurface
                )
                FilledTonalButton(
                    onClick = {
                        isCreatingNew = true
                        editingProfile = VpnProfile(
                            id = "amir-${UUID.randomUUID().toString().take(8)}",
                            name = "",
                            uuid = "",
                            workerHost = "",
                            workerUrl = "",
                            cleanIp = "",
                            useCleanIp = false,
                            subprotocol = VpnProfile.DEFAULT_SUBPROTO,
                            socksPort = VpnProfile.DEFAULT_SOCKS_PORT,
                            dnsServer = VpnProfile.DEFAULT_DNS_SERVER
                        )
                    },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("add_profile_button"),
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = colors.pumpkin,
                        contentColor = Color(0xFF1A0E00)
                    )
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = strings.addProfileAction, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = strings.addProfileAction,
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold)
                    )
                }
            }
        }

        // AMIR Import Toolbar (Clipboard + Camera QR + Gallery QR)
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.medium,
            colors = CardDefaults.cardColors(containerColor = colors.cardBg),
            border = BorderStroke(1.5.dp, colors.pumpkinBorder)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = strings.importExportTitle,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurface
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilledTonalButton(
                        onClick = onImportClipboard,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("import_clipboard_button"),
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = colors.pumpkinContainer,
                            contentColor = colors.pumpkinText
                        )
                    ) {
                        Icon(Icons.Rounded.ContentPaste, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = strings.importClipboardAction,
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    FilledTonalButton(
                        onClick = onRequestScanQr,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("scan_qr_button"),
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = colors.pumpkinContainer,
                            contentColor = colors.pumpkinText
                        )
                    ) {
                        Icon(Icons.Rounded.QrCodeScanner, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = strings.scanQrAction,
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    OutlinedButton(
                        onClick = onRequestPickQrFromGallery,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("import_qr_gallery_button"),
                        border = BorderStroke(1.dp, colors.pumpkinBorder)
                    ) {
                        Icon(
                            Icons.Rounded.PhotoLibrary,
                            contentDescription = null,
                            tint = colors.pumpkinText,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = strings.importQrGalleryAction,
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                            color = colors.pumpkinText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        if (uiState.isConnected) {
            Surface(
                shape = MaterialTheme.shapes.small,
                color = colors.pumpkinContainer,
                border = BorderStroke(1.dp, colors.pumpkinBorder)
            ) {
                Text(
                    text = strings.reconnectToApplyHint,
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                    color = colors.pumpkinText,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp)
                )
            }
        }

        // Profiles List OR Empty Prompt
        if (uiState.settings.profiles.isEmpty()) {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("empty_profiles_card"),
                shape = MaterialTheme.shapes.medium,
                colors = CardDefaults.cardColors(containerColor = colors.cardBg),
                border = BorderStroke(1.dp, colors.cardBorder)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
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
                }
            }
        } else {
            uiState.settings.profiles.forEach { profile ->
                val selected = profile.id == uiState.settings.selectedProfileId
                ProfileItemCard(
                    profile = profile,
                    selected = selected,
                    strings = strings,
                    onSelect = { onSelectProfile(profile.id) },
                    onCopyAmir = {
                        val uri = onExportAmirUri(profile)
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cm.setPrimaryClip(ClipData.newPlainText("AMIR Config", uri))
                        Toast.makeText(context, "${strings.copiedToClipboard} (AMIR)", Toast.LENGTH_SHORT).show()
                    },
                    onShowQr = { qrExportProfile = profile },
                    onEdit = {
                        isCreatingNew = false
                        editingProfile = profile
                    },
                    onDelete = { onDeleteProfile(profile.id) }
                )
            }
        }

        // Per-App Proxy Card (with guaranteed Self-Bypass)
        val perAppSummary = when (uiState.settings.perAppMode) {
            PerAppProxyMode.ALL -> strings.perAppModeAll
            PerAppProxyMode.BYPASS_SELECTED ->
                "${strings.perAppModeBypass} (${uiState.settings.perAppPackages.size})"
            PerAppProxyMode.ONLY_SELECTED ->
                "${strings.perAppModeOnly} (${uiState.settings.perAppPackages.size})"
        }
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .clip(MaterialTheme.shapes.medium)
                .clickable { showPerAppDialog = true }
                .testTag("per_app_proxy_card"),
            shape = MaterialTheme.shapes.medium,
            colors = CardDefaults.cardColors(containerColor = colors.cardBg),
            border = BorderStroke(1.5.dp, colors.pumpkinBorder)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Apps,
                        contentDescription = strings.perAppTitle,
                        tint = colors.pumpkinText
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(
                            text = strings.perAppTitle,
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = perAppSummary,
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                            color = colors.pumpkinText
                        )
                    }
                }
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = colors.connectedBg
                ) {
                    Text(
                        text = "Self-Bypass",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = colors.connected,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }
        }

        // Theme Mode Card (Light / Dark / System)
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.medium,
            colors = CardDefaults.cardColors(containerColor = colors.cardBg),
            border = BorderStroke(1.dp, colors.cardBorder)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Palette,
                        contentDescription = strings.themeTitle,
                        tint = colors.pumpkinText
                    )
                    Text(
                        text = strings.themeTitle,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OptionChip(
                        label = strings.themeLight,
                        selected = uiState.settings.themeMode == AppThemeMode.LIGHT,
                        testTag = "theme_light_button",
                        onClick = { onSetThemeMode(AppThemeMode.LIGHT) },
                        modifier = Modifier.weight(1f)
                    )
                    OptionChip(
                        label = strings.themeDark,
                        selected = uiState.settings.themeMode == AppThemeMode.DARK,
                        testTag = "theme_dark_button",
                        onClick = { onSetThemeMode(AppThemeMode.DARK) },
                        modifier = Modifier.weight(1f)
                    )
                    OptionChip(
                        label = strings.themeSystem,
                        selected = uiState.settings.themeMode == AppThemeMode.SYSTEM,
                        testTag = "theme_system_button",
                        onClick = { onSetThemeMode(AppThemeMode.SYSTEM) },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        // Language Switcher Card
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
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Language,
                        contentDescription = strings.languageTitle,
                        tint = colors.pumpkinText
                    )
                    Text(
                        text = strings.languageTitle,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OptionChip(
                        label = "فارسی",
                        selected = uiState.settings.language == AppLanguage.PERSIAN,
                        testTag = "lang_persian_button",
                        onClick = { onSetLanguage(AppLanguage.PERSIAN) }
                    )
                    OptionChip(
                        label = "English",
                        selected = uiState.settings.language == AppLanguage.ENGLISH,
                        testTag = "lang_english_button",
                        onClick = { onSetLanguage(AppLanguage.ENGLISH) }
                    )
                }
            }
        }

        // Battery Optimization Status Card
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .clip(MaterialTheme.shapes.medium)
                .clickable(onClick = onOpenBatterySettings)
                .testTag("battery_status_card"),
            shape = MaterialTheme.shapes.medium,
            colors = CardDefaults.cardColors(containerColor = colors.cardBg),
            border = BorderStroke(1.dp, if (isBatteryExempt) colors.connected else colors.error)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Rounded.BatteryChargingFull,
                    contentDescription = strings.batteryStatusTitle,
                    tint = if (isBatteryExempt) colors.connected else colors.error
                )
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = strings.batteryStatusTitle,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = if (isBatteryExempt) strings.batteryStatusExempt else strings.batteryStatusRequired,
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = if (isBatteryExempt) colors.connected else colors.error
                    )
                }
            }
        }

        // GitHub Releases Update Card (https://github.com/Gol-pesar/PVPN/releases)
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.medium,
            colors = CardDefaults.cardColors(containerColor = colors.cardBg),
            border = BorderStroke(1.dp, colors.cardBorder)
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
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SystemUpdate,
                            contentDescription = strings.checkUpdateAction,
                            tint = colors.pumpkinText
                        )
                        Column {
                            Text(
                                text = strings.checkUpdateAction,
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "${strings.currentVersionLabel}: v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    FilledTonalButton(
                        onClick = onCheckUpdates,
                        enabled = !uiState.updateState.isChecking,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("check_update_button"),
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = colors.pumpkin,
                            contentColor = Color(0xFF1A0E00)
                        )
                    ) {
                        if (uiState.updateState.isChecking) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = Color(0xFF1A0E00)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(strings.checkingUpdate, style = MaterialTheme.typography.labelMedium)
                        } else {
                            Text(
                                text = strings.checkUpdateAction,
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold)
                            )
                        }
                    }
                }

                OutlinedButton(
                    onClick = onOpenReleasesPage,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 44.dp)
                        .testTag("open_github_releases_button"),
                    border = BorderStroke(1.dp, colors.cardBorder)
                ) {
                    Text(
                        text = strings.updateOpenReleasesAction,
                        color = MaterialTheme.colorScheme.onSurface,
                        style = MaterialTheme.typography.labelMedium
                    )
                }
            }
        }

        // AMIR Protocol Info Card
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
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Rounded.Lock,
                    contentDescription = strings.protocolSpecTitle,
                    tint = colors.pumpkinText
                )
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = strings.protocolSpecTitle,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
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

    qrExportProfile?.let { profile ->
        val amirUri = remember(profile) { onExportAmirUri(profile) }
        QrExportDialog(
            profileName = profile.name,
            amirUri = amirUri,
            strings = strings,
            onCopyUri = {
                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("AMIR Config", amirUri))
                Toast.makeText(context, "${strings.copiedToClipboard} (AMIR)", Toast.LENGTH_SHORT).show()
            },
            onDismiss = { qrExportProfile = null }
        )
    }

    if (showPerAppDialog) {
        PerAppProxyDialog(
            initialMode = uiState.settings.perAppMode,
            initialPackages = uiState.settings.perAppPackages,
            strings = strings,
            onSave = { mode, packages ->
                onSetPerAppProxy(mode, packages)
                showPerAppDialog = false
            },
            onDismiss = { showPerAppDialog = false }
        )
    }
}

@Composable
private fun ProfileItemCard(
    profile: VpnProfile,
    selected: Boolean,
    strings: AppStrings,
    onSelect: () -> Unit,
    onCopyAmir: () -> Unit,
    onShowQr: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    val colors = LocalPalaNgColors.current
    val border = if (selected) colors.pumpkin else colors.cardBorder
    val bg = if (selected) colors.pumpkinContainer else colors.cardBg

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .clickable(onClick = onSelect)
            .testTag("profile_card_${profile.id}"),
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = bg),
        border = BorderStroke(if (selected) 2.dp else 1.dp, border)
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
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = if (selected) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                        contentDescription = if (selected) "Selected profile" else "Select profile",
                        tint = if (selected) colors.pumpkinText else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = profile.name,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = colors.cardBg,
                    border = BorderStroke(1.dp, colors.pumpkinBorder)
                ) {
                    Text(
                        text = VpnProfile.PROTOCOL_NAME,
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = colors.pumpkinText,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            }

            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(
                        text = profile.workerUrl,
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "Clean IP: ${if (profile.useCleanIp && profile.cleanIp.isNotBlank()) profile.cleanIp else "Direct"}  •  SOCKS5 :${profile.socksPort}",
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

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onCopyAmir,
                    modifier = Modifier.testTag("export_copy_profile_${profile.id}")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ContentCopy,
                        contentDescription = strings.exportCopyAction,
                        tint = colors.pumpkinText
                    )
                }
                IconButton(
                    onClick = onShowQr,
                    modifier = Modifier.testTag("export_qr_profile_${profile.id}")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.QrCode2,
                        contentDescription = strings.exportQrAction,
                        tint = colors.pumpkinText
                    )
                }
                IconButton(
                    onClick = onEdit,
                    modifier = Modifier.testTag("edit_profile_${profile.id}")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Edit,
                        contentDescription = strings.editProfileTitle,
                        tint = colors.info
                    )
                }
                IconButton(
                    onClick = onDelete,
                    modifier = Modifier.testTag("delete_profile_${profile.id}")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = strings.deleteProfileAction,
                        tint = colors.error
                    )
                }
            }
        }
    }
}

@Composable
private fun OptionChip(
    label: String,
    selected: Boolean,
    testTag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalPalaNgColors.current
    Surface(
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .testTag(testTag),
        shape = RoundedCornerShape(12.dp),
        color = if (selected) colors.pumpkin else colors.cardElevated,
        border = BorderStroke(1.dp, if (selected) colors.pumpkin else colors.cardBorder)
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                color = if (selected) Color(0xFF1A0E00) else MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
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
    val colors = LocalPalaNgColors.current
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
        containerColor = colors.cardBg,
        title = {
            Text(
                text = if (isNew) strings.newProfileTitle else strings.editProfileTitle,
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface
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
                            onValueChange = {
                                cleanIp = it
                                if (it.isNotBlank() && !useCleanIp) {
                                    useCleanIp = true
                                }
                            },
                            label = { Text(strings.fieldCleanIp) },
                            singleLine = true,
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
                        Text(
                            text = strings.fieldUseCleanIp,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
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
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = subprotocol,
                            onValueChange = { subprotocol = it },
                            label = { Text("Subproto") },
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = socksPortText,
                            onValueChange = { socksPortText = it.filter { ch -> ch.isDigit() } },
                            label = { Text("SOCKS5") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                            modifier = Modifier.weight(1f)
                        )
                    }

                    OutlinedTextField(
                        value = dnsServer,
                        onValueChange = { dnsServer = it },
                        label = { Text(strings.fieldDnsServer) },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                errorText?.let { err ->
                    Text(
                        text = err,
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.error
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
                                    useCleanIp = useCleanIp && cleanIp.isNotBlank(),
                                    subprotocol = subprotocol.trim().ifEmpty { VpnProfile.DEFAULT_SUBPROTO },
                                    socksPort = parsedPort,
                                    dnsServer = dnsServer.trim().ifEmpty { VpnProfile.DEFAULT_DNS_SERVER }
                                )
                            )
                        }
                    }
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = colors.pumpkin,
                    contentColor = Color(0xFF1A0E00)
                ),
                modifier = Modifier.testTag("save_profile_button")
            ) {
                Text(strings.saveAction, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(strings.cancelAction, color = MaterialTheme.colorScheme.onSurface)
            }
        }
    )
}
