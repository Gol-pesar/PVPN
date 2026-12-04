package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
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
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.example.model.AmirConfigCodec
import com.example.model.AmirProtocolType
import com.example.model.AppLang
import com.example.model.ConfigLatencyState
import com.example.model.SubscriptionGroup
import com.example.model.VpnProfile
import com.example.ui.components.Amir2ProxyPickerDialog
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

    val cardBg = MaterialTheme.colorScheme.surface.copy(alpha = if (isDark) 0.95f else 0.97f)
    val cardBorder = MaterialTheme.colorScheme.outline.copy(alpha = if (isDark) 0.72f else 0.65f)

    // Ensure selected filter still exists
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
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(bottom = 20.dp)
        ) {
            // Header + Compact Action Row
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = strings.configsTitle,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    if (filteredProfiles.isNotEmpty()) {
                        FilledTonalButton(
                            onClick = { onTestAllLatencies(filteredProfiles) },
                            enabled = !isTestingAllLatencies && !isFindingFastest,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                            modifier = Modifier
                                .heightIn(min = 38.dp)
                                .testTag("test_all_real_delay_button"),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            if (isTestingAllLatencies) {
                                CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                                Spacer(Modifier.width(5.dp))
                                Text(strings.testingDelay, style = MaterialTheme.typography.labelSmall)
                            } else {
                                Icon(Icons.Filled.Speed, contentDescription = null, modifier = Modifier.size(15.dp))
                                Spacer(Modifier.width(5.dp))
                                Text(strings.testRealDelayAction, style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
            }

            // Compact 3-button import/add strip
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Button(
                        onClick = { showCreateDialog = true },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 44.dp)
                            .testTag("add_manual_config_button"),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = strings.addManualAction,
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    FilledTonalButton(
                        onClick = { onImportClipboard(targetSubIdForNewConfig) },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 44.dp)
                            .testTag("import_clipboard_button"),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Filled.ContentPaste, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = strings.importClipboardAction,
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    OutlinedButton(
                        onClick = { onOpenQrScanner(targetSubIdForNewConfig) },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                        modifier = Modifier
                            .weight(0.85f)
                            .heightIn(min = 44.dp)
                            .testTag("scan_qr_button"),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Filled.QrCodeScanner, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = strings.shareQrAction,
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1
                        )
                    }
                }
            }

            // Smart Tools Strip: Connect to Fastest + Clean IP Scanner + Remove Dead Configs
            if (filteredProfiles.isNotEmpty()) {
                val failedCount = filteredProfiles.count { configLatencies[it.id] is ConfigLatencyState.Failed }
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        FilledTonalButton(
                            onClick = { onConnectFastest(filteredProfiles) },
                            enabled = !isFindingFastest && !isTestingAllLatencies,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 40.dp)
                                .testTag("connect_fastest_button"),
                            shape = RoundedCornerShape(11.dp)
                        ) {
                            if (isFindingFastest) {
                                CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    text = strings.findingFastestLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            } else {
                                Icon(Icons.Filled.Bolt, contentDescription = null, modifier = Modifier.size(15.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    text = strings.connectFastestAction,
                                    style = MaterialTheme.typography.labelSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        OutlinedButton(
                            onClick = onOpenCleanIpScanner,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 40.dp)
                                .testTag("configs_clean_ip_scanner_button"),
                            shape = RoundedCornerShape(11.dp)
                        ) {
                            Icon(Icons.Filled.Radar, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = strings.cleanIpScannerAction,
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        if (failedCount > 0) {
                            OutlinedButton(
                                onClick = { onRemoveFailedConfigs(filteredProfiles.map { it.id }.toSet()) },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.65f)),
                                modifier = Modifier
                                    .heightIn(min = 40.dp)
                                    .testTag("remove_failed_configs_button"),
                                shape = RoundedCornerShape(11.dp)
                            ) {
                                Icon(
                                    Icons.Filled.DeleteSweep,
                                    contentDescription = strings.removeDeadConfigsAction,
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(15.dp)
                                )
                                Spacer(Modifier.width(3.dp))
                                Text(
                                    text = "$failedCount",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                    }
                }
            }

            // Subscription / Category Horizontal Bar
            item {
                LazyRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("subscription_chip_bar"),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    item(key = SUB_FILTER_ALL) {
                        FilterChip(
                            selected = selectedSubscriptionFilter == SUB_FILTER_ALL,
                            onClick = { onSelectSubscriptionFilter(SUB_FILTER_ALL) },
                            label = {
                                Text(
                                    text = "${strings.subAllLabel} (${profiles.size})",
                                    style = MaterialTheme.typography.labelMedium
                                )
                            },
                            modifier = Modifier.testTag("sub_chip_all")
                        )
                    }

                    if (uncategorizedCount > 0 || subscriptions.isNotEmpty()) {
                        item(key = SUB_FILTER_MANUAL) {
                            FilterChip(
                                selected = selectedSubscriptionFilter == SUB_FILTER_MANUAL,
                                onClick = { onSelectSubscriptionFilter(SUB_FILTER_MANUAL) },
                                label = {
                                    Text(
                                        text = "${strings.subUncategorizedLabel} ($uncategorizedCount)",
                                        style = MaterialTheme.typography.labelMedium
                                    )
                                },
                                modifier = Modifier.testTag("sub_chip_manual")
                            )
                        }
                    }

                    items(subscriptions, key = { it.id }) { sub ->
                        val count = profiles.count { it.subscriptionId == sub.id }
                        FilterChip(
                            selected = selectedSubscriptionFilter == sub.id,
                            onClick = { onSelectSubscriptionFilter(sub.id) },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Filled.Folder,
                                    contentDescription = null,
                                    modifier = Modifier.size(15.dp)
                                )
                            },
                            label = {
                                Text(
                                    text = "${sub.name} ($count)",
                                    style = MaterialTheme.typography.labelMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            modifier = Modifier.testTag("sub_chip_${sub.id}")
                        )
                    }

                    item(key = "add_sub_chip") {
                        FilledTonalButton(
                            onClick = { showCreateSubDialog = true },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            modifier = Modifier
                                .heightIn(min = 34.dp)
                                .testTag("add_subscription_button"),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.CreateNewFolder,
                                contentDescription = strings.subNewAction,
                                modifier = Modifier.size(15.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(strings.subNewAction, style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }

            // Active Subscription Management Bar (only when a specific Subscription is selected)
            if (activeSub != null) {
                item(key = "sub_manage_${activeSub.id}") {
                    val isUpdating = updatingSubscriptionId == activeSub.id
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = activeSub.name,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (activeSub.url.isNotBlank()) {
                                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                        Text(
                                            text = activeSub.url,
                                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont),
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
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

            // Slim Config Items
            if (filteredProfiles.isEmpty()) {
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = cardBg),
                        border = BorderStroke(1.dp, cardBorder)
                    ) {
                        Column(
                            modifier = Modifier.padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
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
                        cardBg = cardBg,
                        cardBorder = cardBorder,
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
private fun SlimProfileCard(
    isDark: Boolean,
    profile: VpnProfile,
    subscriptionName: String?,
    isSelected: Boolean,
    latencyState: ConfigLatencyState,
    strings: AppStrings,
    cardBg: androidx.compose.ui.graphics.Color,
    cardBorder: androidx.compose.ui.graphics.Color,
    onSelect: () -> Unit,
    onTestLatency: () -> Unit,
    onCopy: () -> Unit,
    onQr: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    val titleColor = if (isSelected) {
        MaterialTheme.colorScheme.onSecondaryContainer
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    val subColor = if (isSelected) {
        MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.80f)
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }

    Card(
        onClick = onSelect,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("profile_card_${profile.id}"),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (isSelected) {
                MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.96f)
            } else {
                cardBg
            }
        ),
        border = BorderStroke(
            width = if (isSelected) 1.5.dp else 1.dp,
            color = if (isSelected) {
                MaterialTheme.colorScheme.secondary.copy(alpha = 0.85f)
            } else {
                cardBorder
            }
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            // Row 1: Active mark + Name + Protocol tag + Delay pill
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    if (isSelected) {
                        Icon(
                            Icons.Filled.CheckCircle,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                    Text(
                        text = profile.name,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = titleColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = MaterialTheme.colorScheme.secondary.copy(alpha = if (isDark) 0.24f else 0.16f)
                    ) {
                        Text(
                            text = profile.protocol.displayName,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = MonoFont,
                                fontWeight = FontWeight.Bold
                            ),
                            color = if (isSelected) titleColor else MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                        )
                    }
                }

                Spacer(Modifier.width(6.dp))

                ConfigRealDelayPill(
                    isDark = isDark,
                    state = latencyState,
                    strings = strings,
                    profileId = profile.id,
                    onClick = onTestLatency
                )
            }

            // Row 2: Compact host/category info + compact action icons
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        val proxySuffix = if (profile.protocol.isV2Family && profile.proxyIp.isNotBlank()) {
                            " • ${profile.proxyIp}"
                        } else {
                            ""
                        }
                        val nat64Suffix = if (profile.protocol == AmirProtocolType.AMIR2_1 && profile.nat64Prefix.isNotBlank()) {
                            val preset = VpnProfile.findNat64Preset(profile.nat64Prefix)
                            " • NAT64 ${preset?.shortLabelEn ?: profile.nat64Prefix}"
                        } else {
                            ""
                        }
                        Text(
                            text = "${profile.workerHost}$proxySuffix$nat64Suffix",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont),
                            color = subColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (!subscriptionName.isNullOrBlank()) {
                        Text(
                            text = subscriptionName,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.secondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = onCopy,
                        modifier = Modifier.size(36.dp)
                    ) {
                        Icon(
                            Icons.Filled.ContentCopy,
                            contentDescription = strings.copyLinkAction,
                            tint = titleColor,
                            modifier = Modifier.size(17.dp)
                        )
                    }
                    IconButton(
                        onClick = onQr,
                        modifier = Modifier.size(36.dp)
                    ) {
                        Icon(
                            Icons.Filled.QrCode2,
                            contentDescription = strings.shareQrAction,
                            tint = titleColor,
                            modifier = Modifier.size(17.dp)
                        )
                    }
                    IconButton(
                        onClick = onEdit,
                        modifier = Modifier.size(36.dp)
                    ) {
                        Icon(
                            Icons.Filled.Edit,
                            contentDescription = strings.editAction,
                            tint = titleColor,
                            modifier = Modifier.size(17.dp)
                        )
                    }
                    IconButton(
                        onClick = onDelete,
                        modifier = Modifier.size(36.dp)
                    ) {
                        Icon(
                            Icons.Filled.Delete,
                            contentDescription = strings.deleteAction,
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(17.dp)
                        )
                    }
                }
            }
        }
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
    var cleanIp by remember { mutableStateOf(initial?.cleanIp.orEmpty()) }
    var useCleanIp by remember { mutableStateOf(initial?.useCleanIp ?: (protocol == AmirProtocolType.AMIR)) }
    var proxyDomain by remember { mutableStateOf(initial?.proxyDomain ?: VpnProfile.DEFAULT_PROXY_DOMAIN) }
    var proxyIp by remember { mutableStateOf(initial?.proxyIp.orEmpty()) }
    var nat64Prefix by remember {
        mutableStateOf(
            initial?.nat64Prefix ?: if (protocol == AmirProtocolType.AMIR2_1) VpnProfile.DEFAULT_NAT64_PREFIX else ""
        )
    }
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
                    FilterChip(
                        selected = protocol == AmirProtocolType.AMIR2_1,
                        onClick = {
                            protocol = AmirProtocolType.AMIR2_1
                            if (nat64Prefix.isBlank() && initial == null) {
                                nat64Prefix = VpnProfile.DEFAULT_NAT64_PREFIX
                            }
                        },
                        label = { Text(strings.protocolAmir21Name, maxLines = 1) },
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("proto_amir21_chip")
                    )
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

                if (protocol == AmirProtocolType.AMIR2_1) {
                    Text(
                        text = strings.nat64SelectorTitle,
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
                            selected = nat64Prefix.isBlank(),
                            onClick = { nat64Prefix = "" },
                            label = { Text(strings.nat64DisabledLabel, maxLines = 1) },
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("editor_nat64_disabled_chip")
                        )
                        VpnProfile.NAT64_PRESETS.forEachIndexed { idx, preset ->
                            FilterChip(
                                selected = nat64Prefix.trim().equals(preset.prefix, ignoreCase = true),
                                onClick = { nat64Prefix = preset.prefix },
                                label = {
                                    Text("${preset.flagEmoji} ${preset.shortLabel(lang)}", maxLines = 1)
                                },
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("editor_nat64_preset_$idx")
                            )
                        }
                    }
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        OutlinedTextField(
                            value = nat64Prefix,
                            onValueChange = { nat64Prefix = it },
                            label = { Text(strings.nat64CustomHint) },
                            placeholder = { Text(VpnProfile.DEFAULT_NAT64_PREFIX) },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("editor_nat64_input")
                        )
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
                            cleanIp = resolvedCleanIp,
                            useCleanIp = useCleanIp && resolvedCleanIp.isNotBlank(),
                            socksPort = socksPort.toIntOrNull()?.coerceIn(1024, 65535)
                                ?: VpnProfile.DEFAULT_SOCKS_PORT,
                            subprotocol = initial?.subprotocol ?: VpnProfile.DEFAULT_SUBPROTO,
                            dnsServer = initial?.dnsServer ?: VpnProfile.DEFAULT_DNS,
                            protocol = protocol,
                            proxyIp = if (protocol.isV2Family) proxyIp.trim() else "",
                            proxyDomain = proxyDomain.trim().ifBlank { VpnProfile.DEFAULT_PROXY_DOMAIN },
                            nat64Prefix = if (protocol == AmirProtocolType.AMIR2_1) nat64Prefix.trim() else "",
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
