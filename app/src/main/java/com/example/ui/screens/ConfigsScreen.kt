package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Radar
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.example.model.AmirConfigCodec
import com.example.model.AmirProtocolType
import com.example.model.AppLang
import com.example.model.ConfigLatencyState
import com.example.model.SubscriptionGroup
import com.example.model.VpnProfile
import com.example.ui.components.Amir2ProxyPickerDialog
import com.example.ui.components.PalangActionTile
import com.example.ui.components.PalangHairlineDivider
import com.example.ui.components.PalangIconBadge
import com.example.ui.components.PalangPanel
import com.example.ui.components.PalangSectionHeader
import com.example.ui.components.PalangStatusPill
import com.example.ui.i18n.AppStrings
import com.example.ui.theme.MonoFont
import com.example.ui.theme.StatusConnectedDark
import com.example.ui.theme.StatusConnectedLight
import com.example.ui.theme.StatusConnectingDark
import com.example.ui.theme.StatusConnectingLight
import com.example.ui.theme.StatusErrorDark
import com.example.ui.theme.StatusErrorLight
import java.util.UUID

const val SUB_FILTER_ALL = "__all__"
const val SUB_FILTER_MANUAL = "__manual__"

@Composable
fun ConfigsScreen(
    isDark: Boolean,
    lang: AppLang,
    strings: AppStrings,
    profiles: List<VpnProfile>,
    subscriptions: List<SubscriptionGroup>,
    activeProfileId: String,
    selectedSubscriptionFilter: String,
    updatingSubscriptionId: String?,
    configLatencies: Map<String, ConfigLatencyState>,
    isTestingAllLatencies: Boolean,
    isFindingFastest: Boolean,
    onSelectSubscriptionFilter: (String) -> Unit,
    onSelectProfile: (String) -> Unit,
    onSaveProfile: (VpnProfile) -> Unit,
    onDeleteProfile: (String) -> Unit,
    onSaveSubscription: (SubscriptionGroup, Boolean) -> Unit,
    onRefreshSubscription: (SubscriptionGroup) -> Unit,
    onDeleteSubscription: (String, Boolean) -> Unit,
    onTestConfigLatency: (VpnProfile) -> Unit,
    onTestAllLatencies: (List<VpnProfile>) -> Unit,
    onConnectFastest: (List<VpnProfile>) -> Unit,
    onRemoveFailedConfigs: (Set<String>) -> Unit,
    onOpenCleanIpScanner: () -> Unit,
    onImportClipboard: (String) -> Unit,
    onOpenQrScanner: (String) -> Unit,
    onCopyProfileUri: (VpnProfile) -> Unit,
    onExportProfileQr: (VpnProfile) -> Unit
) {
    var editingProfile by remember { mutableStateOf<VpnProfile?>(null) }
    var showCreateDialog by remember { mutableStateOf(false) }
    var showCreateSubDialog by remember { mutableStateOf(false) }
    var editingSub by remember { mutableStateOf<SubscriptionGroup?>(null) }
    var deletingSub by remember { mutableStateOf<SubscriptionGroup?>(null) }

    LaunchedEffect(subscriptions, selectedSubscriptionFilter) {
        if (selectedSubscriptionFilter != SUB_FILTER_ALL &&
            selectedSubscriptionFilter != SUB_FILTER_MANUAL &&
            subscriptions.none { it.id == selectedSubscriptionFilter }
        ) {
            onSelectSubscriptionFilter(SUB_FILTER_ALL)
        }
    }

    val validSubIds = remember(subscriptions) { subscriptions.map { it.id }.toSet() }
    val uncategorizedCount = remember(profiles, validSubIds) {
        profiles.count { it.subscriptionId.isBlank() || it.subscriptionId !in validSubIds }
    }

    val filteredProfiles = remember(profiles, selectedSubscriptionFilter, validSubIds) {
        when (selectedSubscriptionFilter) {
            SUB_FILTER_ALL -> profiles
            SUB_FILTER_MANUAL -> profiles.filter { it.subscriptionId.isBlank() || it.subscriptionId !in validSubIds }
            else -> profiles.filter { it.subscriptionId == selectedSubscriptionFilter }
        }
    }

    val activeSub = remember(subscriptions, selectedSubscriptionFilter) {
        subscriptions.firstOrNull { it.id == selectedSubscriptionFilter }
    }

    val targetSubIdForNewConfig = activeSub?.id.orEmpty()

    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 600.dp)
                .padding(horizontal = 16.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(bottom = 24.dp)
        ) {
            // 1. Editorial Command Header + Test All Action
            item {
                PalangSectionHeader(
                    index = "${profiles.size}".padStart(2, '0'),
                    title = strings.configsTitle,
                    isDark = isDark,
                    trailing = if (filteredProfiles.isNotEmpty()) {
                        {
                            Surface(
                                onClick = { onTestAllLatencies(filteredProfiles) },
                                enabled = !isTestingAllLatencies && !isFindingFastest,
                                shape = RoundedCornerShape(999.dp),
                                color = MaterialTheme.colorScheme.secondaryContainer,
                                border = BorderStroke(0.9.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.45f)),
                                modifier = Modifier
                                    .heightIn(min = 38.dp)
                                    .testTag("test_all_real_delay_button")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    if (isTestingAllLatencies) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(14.dp),
                                            strokeWidth = 2.dp,
                                            color = MaterialTheme.colorScheme.secondary
                                        )
                                        Text(
                                            text = strings.testingDelay,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onSecondaryContainer
                                        )
                                    } else {
                                        Icon(
                                            Icons.Filled.Speed,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.secondary,
                                            modifier = Modifier.size(15.dp)
                                        )
                                        Text(
                                            text = strings.testRealDelayAction,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onSecondaryContainer
                                        )
                                    }
                                }
                            }
                        }
                    } else null
                )
            }

            // 2. Architectural 3-Tile Quick-Import Bar
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    PalangActionTile(
                        icon = Icons.Filled.Add,
                        label = strings.addManualAction,
                        accent = MaterialTheme.colorScheme.secondary,
                        isDark = isDark,
                        highlighted = true,
                        onClick = { showCreateDialog = true },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("add_manual_config_button")
                    )
                    PalangActionTile(
                        icon = Icons.Filled.ContentPaste,
                        label = strings.importClipboardAction,
                        accent = MaterialTheme.colorScheme.onSurface,
                        isDark = isDark,
                        onClick = { onImportClipboard(targetSubIdForNewConfig) },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("import_clipboard_button")
                    )
                    PalangActionTile(
                        icon = Icons.Filled.QrCodeScanner,
                        label = strings.shareQrAction,
                        accent = MaterialTheme.colorScheme.onSurface,
                        isDark = isDark,
                        onClick = { onOpenQrScanner(targetSubIdForNewConfig) },
                        modifier = Modifier
                            .weight(0.92f)
                            .testTag("scan_qr_button")
                    )
                }
            }

            // 3. Smart Speed & Clean IP Strip
            if (filteredProfiles.isNotEmpty()) {
                val failedCount = filteredProfiles.count { configLatencies[it.id] is ConfigLatencyState.Failed }
                item {
                    PalangPanel(
                        isDark = isDark,
                        contentPadding = PaddingValues(8.dp),
                        shape = RoundedCornerShape(18.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Surface(
                                onClick = { onConnectFastest(filteredProfiles) },
                                enabled = !isFindingFastest && !isTestingAllLatencies,
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier
                                    .weight(1.05f)
                                    .heightIn(min = 42.dp)
                                    .testTag("connect_fastest_button")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.Center
                                ) {
                                    if (isFindingFastest) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(14.dp),
                                            strokeWidth = 2.dp,
                                            color = MaterialTheme.colorScheme.onSecondary
                                        )
                                        Spacer(Modifier.width(6.dp))
                                        Text(
                                            text = strings.findingFastestLabel,
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onSecondary,
                                            textAlign = TextAlign.Center
                                        )
                                    } else {
                                        Icon(
                                            Icons.Filled.Bolt,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onSecondary,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(Modifier.width(5.dp))
                                        Text(
                                            text = strings.connectFastestAction,
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onSecondary,
                                            textAlign = TextAlign.Center
                                        )
                                    }
                                }
                            }

                            Surface(
                                onClick = onOpenCleanIpScanner,
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                border = BorderStroke(0.8.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 46.dp)
                                    .testTag("configs_clean_ip_scanner_button")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.Center
                                ) {
                                    Icon(
                                        Icons.Filled.Radar,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.secondary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(Modifier.width(5.dp))
                                    Text(
                                        text = strings.cleanIpScannerAction,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        textAlign = TextAlign.Center
                                    )
                                }
                            }

                            if (failedCount > 0) {
                                Surface(
                                    onClick = { onRemoveFailedConfigs(filteredProfiles.map { it.id }.toSet()) },
                                    shape = RoundedCornerShape(12.dp),
                                    color = MaterialTheme.colorScheme.error.copy(alpha = 0.14f),
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.55f)),
                                    modifier = Modifier
                                        .heightIn(min = 42.dp)
                                        .testTag("remove_failed_configs_button")
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Icon(
                                            Icons.Filled.DeleteSweep,
                                            contentDescription = strings.removeDeadConfigsAction,
                                            tint = MaterialTheme.colorScheme.error,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Text(
                                            text = "$failedCount",
                                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont),
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.error
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 4. Sculpted Subscription / Folder Pill Strip
            item {
                LazyRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("subscription_chip_bar"),
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    item(key = SUB_FILTER_ALL) {
                        FolderPillTab(
                            label = strings.subAllLabel,
                            count = profiles.size,
                            selected = selectedSubscriptionFilter == SUB_FILTER_ALL,
                            isDark = isDark,
                            showFolderIcon = false,
                            onClick = { onSelectSubscriptionFilter(SUB_FILTER_ALL) },
                            modifier = Modifier.testTag("sub_chip_all")
                        )
                    }

                    if (uncategorizedCount > 0 || subscriptions.isNotEmpty()) {
                        item(key = SUB_FILTER_MANUAL) {
                            FolderPillTab(
                                label = strings.subUncategorizedLabel,
                                count = uncategorizedCount,
                                selected = selectedSubscriptionFilter == SUB_FILTER_MANUAL,
                                isDark = isDark,
                                showFolderIcon = false,
                                onClick = { onSelectSubscriptionFilter(SUB_FILTER_MANUAL) },
                                modifier = Modifier.testTag("sub_chip_manual")
                            )
                        }
                    }

                    items(subscriptions, key = { it.id }) { sub ->
                        val count = profiles.count { it.subscriptionId == sub.id }
                        FolderPillTab(
                            label = sub.name,
                            count = count,
                            selected = selectedSubscriptionFilter == sub.id,
                            isDark = isDark,
                            showFolderIcon = true,
                            onClick = { onSelectSubscriptionFilter(sub.id) },
                            modifier = Modifier.testTag("sub_chip_${sub.id}")
                        )
                    }

                    item(key = "add_sub_chip") {
                        Surface(
                            onClick = { showCreateSubDialog = true },
                            shape = RoundedCornerShape(999.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.85f),
                            border = BorderStroke(0.9.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.42f)),
                            modifier = Modifier
                                .heightIn(min = 38.dp)
                                .testTag("add_subscription_button")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.CreateNewFolder,
                                    contentDescription = strings.subNewAction,
                                    tint = MaterialTheme.colorScheme.secondary,
                                    modifier = Modifier.size(15.dp)
                                )
                                Text(
                                    text = strings.subNewAction,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer
                                )
                            }
                        }
                    }
                }
            }

            // 5. Active Subscription Control Bar
            if (activeSub != null) {
                item(key = "sub_manage_${activeSub.id}") {
                    val isUpdating = updatingSubscriptionId == activeSub.id
                    PalangPanel(
                        isDark = isDark,
                        shape = RoundedCornerShape(16.dp),
                        accentRailColor = MaterialTheme.colorScheme.secondary,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = activeSub.name,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                if (activeSub.url.isNotBlank()) {
                                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                        Text(
                                            text = activeSub.url,
                                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont),
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (activeSub.url.isNotBlank()) {
                                    IconButton(
                                        onClick = { onRefreshSubscription(activeSub) },
                                        enabled = !isUpdating,
                                        modifier = Modifier.testTag("sub_refresh_button")
                                    ) {
                                        if (isUpdating) {
                                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                        } else {
                                            Icon(
                                                Icons.Filled.Refresh,
                                                contentDescription = strings.subUpdateAction,
                                                tint = MaterialTheme.colorScheme.secondary,
                                                modifier = Modifier.size(19.dp)
                                            )
                                        }
                                    }
                                }
                                IconButton(
                                    onClick = { editingSub = activeSub },
                                    modifier = Modifier.testTag("sub_edit_button")
                                ) {
                                    Icon(
                                        Icons.Filled.Edit,
                                        contentDescription = strings.editAction,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                                IconButton(
                                    onClick = { deletingSub = activeSub },
                                    modifier = Modifier.testTag("sub_delete_button")
                                ) {
                                    Icon(
                                        Icons.Filled.Delete,
                                        contentDescription = strings.deleteAction,
                                        tint = MaterialTheme.colorScheme.error,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 6. Boarding-Pass / Blade Server List
            if (filteredProfiles.isEmpty()) {
                item {
                    PalangPanel(
                        isDark = isDark,
                        contentPadding = PaddingValues(20.dp)
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = if (profiles.isEmpty()) strings.noConfigTitle else strings.subEmptyCategory,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            if (profiles.isEmpty()) {
                                Text(
                                    text = strings.noConfigBody,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            } else {
                items(filteredProfiles, key = { it.id }) { profile ->
                    val isSelected = profile.id == activeProfileId
                    val latencyState = configLatencies[profile.id] ?: ConfigLatencyState.Idle
                    val subName = remember(subscriptions, profile.subscriptionId) {
                        subscriptions.firstOrNull { it.id == profile.subscriptionId }?.name
                    }
                    SlimProfileCard(
                        isDark = isDark,
                        profile = profile,
                        subscriptionName = if (selectedSubscriptionFilter == SUB_FILTER_ALL) subName else null,
                        isSelected = isSelected,
                        latencyState = latencyState,
                        strings = strings,
                        onSelect = { onSelectProfile(profile.id) },
                        onTestLatency = { onTestConfigLatency(profile) },
                        onCopy = { onCopyProfileUri(profile) },
                        onQr = { onExportProfileQr(profile) },
                        onEdit = { editingProfile = profile },
                        onDelete = { onDeleteProfile(profile.id) }
                    )
                }
            }
        }
    }

    if (showCreateDialog) {
        ProfileEditorDialog(
            isDark = isDark,
            lang = lang,
            initial = null,
            defaultSubscriptionId = targetSubIdForNewConfig,
            subscriptions = subscriptions,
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
            isDark = isDark,
            lang = lang,
            initial = current,
            defaultSubscriptionId = current.subscriptionId,
            subscriptions = subscriptions,
            strings = strings,
            onSave = {
                onSaveProfile(it)
                editingProfile = null
            },
            onDismiss = { editingProfile = null }
        )
    }

    if (showCreateSubDialog) {
        SubscriptionEditorDialog(
            initial = null,
            strings = strings,
            onSave = { sub, shouldFetch ->
                onSaveSubscription(sub, shouldFetch)
                onSelectSubscriptionFilter(sub.id)
                showCreateSubDialog = false
            },
            onDismiss = { showCreateSubDialog = false }
        )
    }

    editingSub?.let { currentSub ->
        SubscriptionEditorDialog(
            initial = currentSub,
            strings = strings,
            onSave = { updated, shouldFetch ->
                onSaveSubscription(updated, shouldFetch)
                editingSub = null
            },
            onDismiss = { editingSub = null }
        )
    }

    deletingSub?.let { targetSub ->
        AlertDialog(
            onDismissRequest = { deletingSub = null },
            title = { Text("${strings.subDeleteTitle}: ${targetSub.name}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            onDeleteSubscription(targetSub.id, false)
                            deletingSub = null
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(strings.subDeleteOnlyGroup)
                    }
                    Button(
                        onClick = {
                            onDeleteSubscription(targetSub.id, true)
                            deletingSub = null
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(strings.subDeleteWithConfigs)
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { deletingSub = null }) {
                    Text(strings.cancelAction)
                }
            }
        )
    }
}

@Composable
private fun FolderPillTab(
    label: String,
    count: Int,
    selected: Boolean,
    isDark: Boolean,
    showFolderIcon: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val bg = when {
        selected -> MaterialTheme.colorScheme.secondary
        isDark -> MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.88f)
        else -> MaterialTheme.colorScheme.surface
    }
    val fg = if (selected) MaterialTheme.colorScheme.onSecondary else MaterialTheme.colorScheme.onSurface
    val borderColor = if (selected) {
        MaterialTheme.colorScheme.secondary
    } else {
        MaterialTheme.colorScheme.outline.copy(alpha = if (isDark) 0.45f else 0.55f)
    }

    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(999.dp),
        color = bg,
        border = BorderStroke(1.dp, borderColor),
        modifier = modifier.heightIn(min = 38.dp)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (showFolderIcon) {
                Icon(
                    imageVector = Icons.Filled.Folder,
                    contentDescription = null,
                    tint = fg,
                    modifier = Modifier.size(14.dp)
                )
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                color = fg
            )
            Surface(
                shape = CircleShape,
                color = if (selected) {
                    MaterialTheme.colorScheme.onSecondary.copy(alpha = 0.22f)
                } else {
                    MaterialTheme.colorScheme.surfaceContainerHigh
                }
            ) {
                Text(
                    text = "$count",
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont),
                    fontWeight = FontWeight.Bold,
                    color = if (selected) fg else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SlimProfileCard(
    isDark: Boolean,
    profile: VpnProfile,
    subscriptionName: String?,
    isSelected: Boolean,
    latencyState: ConfigLatencyState,
    strings: AppStrings,
    onSelect: () -> Unit,
    onTestLatency: () -> Unit,
    onCopy: () -> Unit,
    onQr: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    val activeAccent = MaterialTheme.colorScheme.secondary

    PalangPanel(
        isDark = isDark,
        shape = RoundedCornerShape(20.dp),
        accentBorder = if (isSelected) activeAccent else null,
        accentRailColor = if (isSelected) activeAccent else MaterialTheme.colorScheme.outline.copy(alpha = 0.35f),
        containerColor = if (isSelected) {
            MaterialTheme.colorScheme.secondaryContainer.copy(alpha = if (isDark) 0.32f else 0.45f)
        } else {
            null
        },
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
        onClick = onSelect,
        modifier = Modifier.testTag("profile_card_${profile.id}")
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
            // Row 1: Full Profile Name + Active Badge + Protocol Pill + Latency Pill
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    if (isSelected) {
                        Icon(
                            Icons.Filled.CheckCircle,
                            contentDescription = null,
                            tint = activeAccent,
                            modifier = Modifier
                                .size(18.dp)
                                .align(Alignment.CenterVertically)
                        )
                    }
                    Text(
                        text = profile.name,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.align(Alignment.CenterVertically)
                    )
                    PalangStatusPill(
                        text = profile.protocol.displayName,
                        accent = activeAccent,
                        isDark = isDark,
                        mono = true,
                        modifier = Modifier.align(Alignment.CenterVertically)
                    )
                    if (profile.isMultiWorker) {
                        PalangStatusPill(
                            text = String.format(
                                strings.multiWorkerBadgeFormat,
                                profile.allWorkerHosts.size
                            ),
                            accent = if (isDark) StatusConnectedDark else StatusConnectedLight,
                            isDark = isDark,
                            mono = false,
                            modifier = Modifier.align(Alignment.CenterVertically)
                        )
                    }
                }

                Spacer(Modifier.width(8.dp))

                ConfigRealDelayPill(
                    isDark = isDark,
                    state = latencyState,
                    strings = strings,
                    profileId = profile.id,
                    onClick = onTestLatency
                )
            }

            // Row 2: Full Monospace Endpoint + Optional Folder Tag
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    val clusterSuffix = if (profile.isMultiWorker) {
                        " (+${profile.allWorkerHosts.size - 1})"
                    } else {
                        ""
                    }
                    val proxySuffix = if (profile.protocol.isV2Family && profile.proxyIp.isNotBlank()) {
                        "  •  ${profile.proxyIp}"
                    } else {
                        ""
                    }
                    Text(
                        text = "${profile.workerHost}$clusterSuffix$proxySuffix",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (!subscriptionName.isNullOrBlank()) {
                    Text(
                        text = subscriptionName,
                        style = MaterialTheme.typography.labelSmall,
                        color = activeAccent,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            PalangHairlineDivider(isDark = isDark)

            // Row 3: Recessed Action Bar (Copy / QR / Edit / Delete)
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    ProfileActionChip(
                        icon = Icons.Filled.ContentCopy,
                        contentDescription = strings.copyLinkAction,
                        tint = MaterialTheme.colorScheme.onSurface,
                        onClick = onCopy
                    )
                    ProfileActionChip(
                        icon = Icons.Filled.QrCode2,
                        contentDescription = strings.shareQrAction,
                        tint = MaterialTheme.colorScheme.onSurface,
                        onClick = onQr
                    )
                    ProfileActionChip(
                        icon = Icons.Filled.Edit,
                        contentDescription = strings.editAction,
                        tint = MaterialTheme.colorScheme.onSurface,
                        onClick = onEdit
                    )
                }

                ProfileActionChip(
                    icon = Icons.Filled.Delete,
                    contentDescription = strings.deleteAction,
                    tint = MaterialTheme.colorScheme.error,
                    onClick = onDelete
                )
            }
        }
    }
}

@Composable
private fun ProfileActionChip(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    tint: Color,
    onClick: () -> Unit
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(38.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.68f))
            .clickable(onClick = onClick)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = tint,
            modifier = Modifier.size(17.dp)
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
        shape = RoundedCornerShape(8.dp),
        color = tint.copy(alpha = 0.14f),
        border = BorderStroke(1.dp, tint.copy(alpha = 0.42f)),
        modifier = Modifier
            .heightIn(min = 30.dp)
            .testTag("config_delay_$profileId")
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            when (state) {
                ConfigLatencyState.Testing -> {
                    CircularProgressIndicator(
                        modifier = Modifier.size(11.dp),
                        strokeWidth = 1.6.dp,
                        color = tint
                    )
                    Text(
                        text = "...",
                        style = MaterialTheme.typography.labelSmall,
                        color = tint
                    )
                }
                is ConfigLatencyState.Success -> {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(tint)
                    )
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        Text(
                            text = "${state.latencyMs}ms",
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
                        modifier = Modifier.size(13.dp)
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
private fun SubscriptionEditorDialog(
    initial: SubscriptionGroup?,
    strings: AppStrings,
    onSave: (SubscriptionGroup, Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    var name by remember { mutableStateOf(initial?.name.orEmpty()) }
    var url by remember { mutableStateOf(initial?.url.orEmpty()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = if (initial == null) strings.subDialogCreateTitle else strings.subDialogEditTitle,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(strings.subNameHint) },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("sub_name_input")
                )
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    OutlinedTextField(
                        value = url,
                        onValueChange = { url = it },
                        label = { Text(strings.subUrlHint) },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("sub_url_input")
                    )
                }
                Text(
                    text = strings.subUrlOptionalHint,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            Button(
                enabled = name.isNotBlank(),
                onClick = {
                    val trimmedUrl = url.trim()
                    val sub = SubscriptionGroup(
                        id = initial?.id ?: UUID.randomUUID().toString(),
                        name = name.trim(),
                        url = trimmedUrl,
                        lastUpdatedMs = System.currentTimeMillis()
                    )
                    onSave(sub, trimmedUrl.isNotBlank())
                },
                modifier = Modifier.testTag("save_subscription_button")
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

@Composable
private fun ProfileEditorDialog(
    isDark: Boolean,
    lang: AppLang,
    initial: VpnProfile?,
    defaultSubscriptionId: String,
    subscriptions: List<SubscriptionGroup>,
    strings: AppStrings,
    onSave: (VpnProfile) -> Unit,
    onDismiss: () -> Unit
) {
    var protocol by remember { mutableStateOf(initial?.protocol ?: AmirProtocolType.AMIR) }
    var name by remember { mutableStateOf(initial?.name.orEmpty()) }
    var uuid by remember { mutableStateOf(initial?.uuid.orEmpty()) }
    var workerUrl by remember { mutableStateOf(initial?.workerUrl.orEmpty()) }
    var extraWorkerHosts by remember { mutableStateOf(initial?.workerHosts?.joinToString("\n").orEmpty()) }
    var cleanIp by remember { mutableStateOf(initial?.cleanIp.orEmpty()) }
    var useCleanIp by remember { mutableStateOf(initial?.useCleanIp ?: (protocol == AmirProtocolType.AMIR)) }
    var proxyDomain by remember { mutableStateOf(initial?.proxyDomain ?: VpnProfile.DEFAULT_PROXY_DOMAIN) }
    var proxyIp by remember { mutableStateOf(initial?.proxyIp.orEmpty()) }
    var socksPort by remember { mutableStateOf((initial?.socksPort ?: VpnProfile.DEFAULT_SOCKS_PORT).toString()) }
    var selectedSubId by remember { mutableStateOf(initial?.subscriptionId ?: defaultSubscriptionId) }
    var showProxyPicker by remember { mutableStateOf(false) }

    val canSave = uuid.isNotBlank() && workerUrl.isNotBlank()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = if (initial == null) strings.addManualAction else strings.editAction,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = strings.protocolSelectorTitle,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        FilterChip(
                            selected = protocol == AmirProtocolType.AMIR,
                            onClick = { protocol = AmirProtocolType.AMIR },
                            label = { Text(strings.protocolName, maxLines = 1) },
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("proto_amir_chip")
                        )
                        FilterChip(
                            selected = protocol == AmirProtocolType.AMIR2,
                            onClick = { protocol = AmirProtocolType.AMIR2 },
                            label = { Text(strings.protocolAmir2Name, maxLines = 1) },
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("proto_amir2_chip")
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        FilterChip(
                            selected = protocol == AmirProtocolType.AMIR2_1,
                            onClick = { protocol = AmirProtocolType.AMIR2_1 },
                            label = { Text(strings.protocolAmir21Name, maxLines = 1) },
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("proto_amir21_chip")
                        )
                        FilterChip(
                            selected = protocol == AmirProtocolType.AMIR4,
                            onClick = { protocol = AmirProtocolType.AMIR4 },
                            label = { Text(strings.protocolAmir4Name, maxLines = 1) },
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("proto_amir4_chip")
                        )
                    }
                }

                if (subscriptions.isNotEmpty()) {
                    Text(
                        text = strings.subCategoryLabel,
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        FilterChip(
                            selected = selectedSubId.isBlank(),
                            onClick = { selectedSubId = "" },
                            label = { Text(strings.subUncategorizedLabel) }
                        )
                        subscriptions.forEach { sub ->
                            FilterChip(
                                selected = selectedSubId == sub.id,
                                onClick = { selectedSubId = sub.id },
                                label = { Text(sub.name, maxLines = 1) }
                            )
                        }
                    }
                }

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
                    label = {
                        Text(if (protocol.isV2Family) strings.secretHint else strings.uuidHint)
                    },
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

                if (protocol == AmirProtocolType.AMIR4 || initial?.isMultiWorker == true) {
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        OutlinedTextField(
                            value = extraWorkerHosts,
                            onValueChange = { extraWorkerHosts = it },
                            label = { Text(strings.extraWorkerHostsHint) },
                            minLines = 2,
                            maxLines = 4,
                            textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = MonoFont),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("editor_extra_worker_hosts_input")
                        )
                    }
                }

                if (protocol.isV2Family) {
                    OutlinedTextField(
                        value = proxyDomain,
                        onValueChange = { proxyDomain = it },
                        label = { Text(strings.proxyDomainHint) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = proxyIp,
                        onValueChange = { proxyIp = it },
                        label = { Text(strings.proxyIpHint) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    FilledTonalButton(
                        onClick = { showProxyPicker = true },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("editor_pick_amir2_proxy_button"),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Filled.Language, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(strings.pickProxyIpAction)
                    }
                }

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
                    Text(
                        text = strings.useCleanIpLabel,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f)
                    )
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
                    val parsedExtraHosts = extraWorkerHosts
                        .split(',', ';', '\n', '\r', ' ', '\t')
                        .mapNotNull { token ->
                            val cleaned = AmirConfigCodec.extractHost(token.trim())
                            cleaned.takeIf { it.isNotBlank() && !it.equals(host, ignoreCase = true) }
                        }
                        .distinctBy { it.lowercase() }
                    val resolvedCleanIp = cleanIp.trim().ifBlank {
                        if (useCleanIp) VpnProfile.DEFAULT_CLEAN_IP else ""
                    }
                    onSave(
                        VpnProfile(
                            id = initial?.id ?: UUID.randomUUID().toString(),
                            name = name.trim().ifEmpty { host.ifEmpty { "${protocol.displayName} Config" } },
                            uuid = uuid.trim(),
                            workerHost = host,
                            workerUrl = normUrl,
                            workerHosts = parsedExtraHosts,
                            cleanIp = resolvedCleanIp,
                            useCleanIp = useCleanIp && resolvedCleanIp.isNotBlank(),
                            socksPort = socksPort.toIntOrNull()?.coerceIn(1024, 65535)
                                ?: VpnProfile.DEFAULT_SOCKS_PORT,
                            subprotocol = initial?.subprotocol ?: VpnProfile.DEFAULT_SUBPROTO,
                            dnsServer = initial?.dnsServer ?: VpnProfile.DEFAULT_DNS,
                            protocol = protocol,
                            proxyIp = if (protocol.isV2Family) proxyIp.trim() else "",
                            proxyDomain = proxyDomain.trim().ifBlank { VpnProfile.DEFAULT_PROXY_DOMAIN },
                            nat64Prefix = "",
                            subscriptionId = selectedSubId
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

    if (showProxyPicker) {
        Amir2ProxyPickerDialog(
            isDark = isDark,
            lang = lang,
            strings = strings,
            initialDomain = proxyDomain,
            currentProxyIp = proxyIp,
            onSelectProxy = { pickedIp, usedDomain ->
                proxyIp = pickedIp
                proxyDomain = usedDomain
                showProxyPicker = false
            },
            onDismiss = { showProxyPicker = false }
        )
    }
}
