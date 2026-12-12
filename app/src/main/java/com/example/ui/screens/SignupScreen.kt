package com.example.ui.screens

import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.AddTask
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.RocketLaunch
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.example.model.AppLang
import com.example.model.VpnProfile
import com.example.ui.SignupUiState
import com.example.ui.components.AzureRegionPickerDialog
import com.example.ui.components.CloudflareWebViewDialog
import com.example.ui.components.PalangHairlineDivider
import com.example.ui.components.PalangIconBadge
import com.example.ui.components.PalangPanel
import com.example.ui.components.PalangSectionHeader
import com.example.ui.components.PalangStatusPill
import com.example.ui.i18n.AppStrings
import com.example.ui.theme.MonoFont
import com.example.ui.theme.StatusConnectedDark
import com.example.ui.theme.StatusConnectedLight
import com.example.ui.theme.StatusErrorDark
import com.example.ui.theme.StatusErrorLight
import com.example.util.QrCodeUtils
import com.example.vpn.CloudflareDeployer
import com.example.vpn.DeployPreset
import com.example.vpn.DeployResult
import com.example.vpn.DeployStage

@Composable
fun SignupScreen(
    isDark: Boolean,
    lang: AppLang,
    strings: AppStrings,
    state: SignupUiState,
    onAcknowledgeNotice: () -> Unit,
    onUpdateToken: (String) -> Unit,
    onSelectAccount: (String) -> Unit,
    onVerifyToken: (String?) -> Unit,
    onSelectPreset: (DeployPreset) -> Unit,
    onUpdateWorkerName: (String) -> Unit,
    onUpdateWorkerUrl: (String) -> Unit,
    onUpdateAuthValue: (String) -> Unit,
    onGenerateUuid: () -> Unit,
    onUpdateProxyIp: (String) -> Unit,
    onUpdateNat64Prefix: (String) -> Unit,
    onSelectAzureRegion: (String) -> Unit,
    onUpdateCustomAzureRegion: (String) -> Unit,
    onDeployWorker: () -> Unit,
    onGoConnect: () -> Unit,
    onViewConfigs: (String?) -> Unit,
    onCopyText: (String) -> Unit,
    onShowMessage: (String) -> Unit
) {
    val context = LocalContext.current
    val listState = rememberLazyListState()

    var showWebView by remember { mutableStateOf(false) }
    var showRegionPicker by remember { mutableStateOf(false) }
    var tokenVisible by remember { mutableStateOf(false) }

    val okColor = if (isDark) StatusConnectedDark else StatusConnectedLight
    val errColor = if (isDark) StatusErrorDark else StatusErrorLight

    val readClipboardText: () -> String = {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        cm?.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString()?.trim().orEmpty()
    }

    val openExternalBrowser: (String) -> Unit = { url ->
        runCatching {
            val uri = Uri.parse(url)
            if (uri.scheme.equals("https", ignoreCase = true)) {
                context.startActivity(Intent(Intent.ACTION_VIEW, uri))
            }
        }
    }

    LaunchedEffect(state.deployResult) {
        if (state.deployResult != null) {
            listState.animateScrollToItem(listState.layoutInfo.totalItemsCount.coerceAtLeast(1) - 1)
        }
    }

    val selectedRegionObj = remember(state.azureRegion) {
        CloudflareDeployer.AZURE_REGIONS.firstOrNull { it.code == state.azureRegion }
            ?: CloudflareDeployer.AZURE_REGIONS.first { it.code == CloudflareDeployer.DEFAULT_AZURE_REGION }
    }

    val isStep1Done = state.token.isNotBlank() || state.verifiedAccount != null
    val isStep2Done = state.verifiedAccount != null
    val isStep3Done = state.deployResult != null

    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 600.dp)
                .padding(horizontal = 16.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(bottom = 26.dp)
        ) {
            // Header + Live Azure Placement Hero
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    PalangSectionHeader(
                        index = "CF",
                        title = strings.signupTitle,
                        isDark = isDark,
                        trailing = {
                            PalangStatusPill(
                                text = "AZURE",
                                accent = okColor,
                                isDark = isDark,
                                showDot = true
                            )
                        }
                    )

                    PalangPanel(
                        isDark = isDark,
                        accentRailColor = okColor,
                        accentBorder = okColor.copy(alpha = 0.50f),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = strings.signupBadge,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = okColor
                                )
                                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                    Text(
                                        text = "${state.preset.id}  •  azure:${state.effectiveAzureRegion}",
                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            PalangStatusPill(
                                text = state.preset.id,
                                accent = MaterialTheme.colorScheme.secondary,
                                isDark = isDark
                            )
                        }
                    }
                }
            }

            // New Cloudflare account advisory strip
            item {
                PalangPanel(
                    isDark = isDark,
                    containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = if (isDark) 0.36f else 0.65f),
                    accentBorder = MaterialTheme.colorScheme.secondary.copy(alpha = 0.45f),
                    contentPadding = PaddingValues(13.dp),
                    modifier = Modifier.testTag("signup_new_account_banner")
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(11.dp)
                    ) {
                        PalangIconBadge(
                            icon = Icons.Filled.Info,
                            tint = MaterialTheme.colorScheme.secondary,
                            isDark = isDark,
                            size = 36.dp,
                            iconSize = 18.dp
                        )
                        Text(
                            text = strings.signupNewAccountNotice,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }

            // Step 01: Cloudflare Login & Token Creation
            item {
                DeployStepCard(
                    stepNumber = "01",
                    title = strings.signupStep1Title,
                    icon = Icons.Filled.Cloud,
                    isCompleted = isStep1Done,
                    okColor = okColor,
                    isDark = isDark
                ) {
                    Text(
                        text = strings.signupStep1Hint,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(12.dp))
                    Button(
                        onClick = { showWebView = true },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.secondary,
                            contentColor = MaterialTheme.colorScheme.onSecondary
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 50.dp)
                            .testTag("signup_open_in_app_cf_button"),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Icon(Icons.Filled.Public, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = strings.signupOpenInAppBrowser,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        TextButton(
                            onClick = { openExternalBrowser(CloudflareDeployer.CF_TOKEN_URL) },
                            modifier = Modifier.testTag("signup_open_external_browser_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(strings.signupOpenExternalBrowser)
                        }
                    }
                }
            }

            // Step 02: Token Verification
            item {
                DeployStepCard(
                    stepNumber = "02",
                    title = strings.signupStep2Title,
                    icon = Icons.Filled.Key,
                    isCompleted = isStep2Done,
                    okColor = okColor,
                    isDark = isDark
                ) {
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        OutlinedTextField(
                            value = state.token,
                            onValueChange = onUpdateToken,
                            label = { Text(strings.signupTokenLabel) },
                            placeholder = { Text(strings.signupTokenPlaceholder) },
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = MonoFont),
                            visualTransformation = if (tokenVisible) VisualTransformation.None else PasswordVisualTransformation(),
                            trailingIcon = {
                                Row {
                                    IconButton(
                                        onClick = {
                                            val clip = readClipboardText()
                                            if (clip.isNotEmpty()) {
                                                onUpdateToken(clip)
                                                onShowMessage(strings.signupTokenPastedToast)
                                            } else {
                                                onShowMessage(strings.signupNoTokenInClipboardToast)
                                            }
                                        },
                                        modifier = Modifier.testTag("signup_paste_token_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.ContentPaste,
                                            contentDescription = strings.signupPasteToken
                                        )
                                    }
                                    IconButton(
                                        onClick = { tokenVisible = !tokenVisible },
                                        modifier = Modifier.testTag("signup_toggle_token_visibility")
                                    ) {
                                        Icon(
                                            imageVector = if (tokenVisible) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                                            contentDescription = null
                                        )
                                    }
                                }
                            },
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("signup_token_input")
                        )
                    }

                    Spacer(Modifier.height(10.dp))

                    FilledTonalButton(
                        onClick = { onVerifyToken(null) },
                        enabled = !state.isVerifying && !state.isDeploying && state.token.isNotBlank(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("signup_verify_token_button"),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        if (state.isVerifying) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(strings.signupVerifying)
                        } else {
                            Icon(Icons.Filled.VerifiedUser, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(strings.signupVerifyAction, fontWeight = FontWeight.Bold)
                        }
                    }

                    AnimatedVisibility(visible = state.verifiedAccount != null) {
                        state.verifiedAccount?.let { acc ->
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Spacer(Modifier.height(10.dp))
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = okColor.copy(alpha = 0.12f),
                                    border = BorderStroke(1.dp, okColor.copy(alpha = 0.48f)),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(
                                        modifier = Modifier.padding(12.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Filled.CheckCircle,
                                                contentDescription = null,
                                                tint = okColor,
                                                modifier = Modifier.size(18.dp)
                                            )
                                            Text(
                                                text = "${strings.signupVerifiedStatus} (${acc.tokenStatus})",
                                                style = MaterialTheme.typography.labelLarge,
                                                fontWeight = FontWeight.Bold,
                                                color = okColor
                                            )
                                        }
                                        Text(
                                            text = "${strings.signupAccountName}: ${acc.accountName}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                            Text(
                                                text = "${strings.signupAccountId}: ${state.selectedAccountId.ifBlank { acc.accountId }}",
                                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont),
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                }

                                if (acc.accounts.size > 1) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        acc.accounts.take(3).forEach { item ->
                                            FilterChip(
                                                selected = state.selectedAccountId == item.id,
                                                onClick = { onSelectAccount(item.id) },
                                                label = { Text(item.name, maxLines = 1) }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Step 03: Worker Setup & Microsoft Azure Placement
            item {
                DeployStepCard(
                    stepNumber = "03",
                    title = strings.signupStep3Title,
                    icon = Icons.Filled.CloudUpload,
                    isCompleted = isStep3Done,
                    okColor = okColor,
                    isDark = isDark
                ) {
                    Text(
                        text = strings.signupProtocolLabel,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(8.dp))

                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            PresetChip(
                                label = strings.signupPresetAmir1,
                                selected = state.preset == DeployPreset.AMIR1,
                                isDark = isDark,
                                onClick = { onSelectPreset(DeployPreset.AMIR1) },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("signup_preset_amir1")
                            )
                            PresetChip(
                                label = strings.signupPresetAmir2,
                                selected = state.preset == DeployPreset.AMIR2,
                                isDark = isDark,
                                onClick = { onSelectPreset(DeployPreset.AMIR2) },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("signup_preset_amir2")
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            PresetChip(
                                label = strings.signupPresetAmir21,
                                selected = state.preset == DeployPreset.AMIR2_1,
                                isDark = isDark,
                                onClick = { onSelectPreset(DeployPreset.AMIR2_1) },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("signup_preset_amir21")
                            )
                            PresetChip(
                                label = strings.signupPresetAmir4,
                                selected = state.preset == DeployPreset.AMIR4,
                                isDark = isDark,
                                onClick = { onSelectPreset(DeployPreset.AMIR4) },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("signup_preset_amir4")
                            )
                        }
                        PresetChip(
                            label = strings.signupPresetCustom,
                            selected = state.preset == DeployPreset.CUSTOM,
                            isDark = isDark,
                            onClick = { onSelectPreset(DeployPreset.CUSTOM) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("signup_preset_custom")
                        )
                    }

                    AnimatedVisibility(visible = state.preset.deploysWorkerCluster) {
                        PalangPanel(
                            isDark = isDark,
                            containerColor = okColor.copy(alpha = if (isDark) 0.14f else 0.10f),
                            accentBorder = okColor.copy(alpha = 0.45f),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                            modifier = Modifier
                                .padding(top = 10.dp)
                                .testTag("signup_amir4_cluster_note")
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.Top,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.RocketLaunch,
                                    contentDescription = null,
                                    tint = okColor,
                                    modifier = Modifier
                                        .padding(top = 2.dp)
                                        .size(17.dp)
                                )
                                Text(
                                    text = strings.signupAmir4ClusterNote,
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.Medium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }

                    AnimatedVisibility(visible = state.preset.supportsWorkerNat64) {
                        Text(
                            text = strings.nat64WorkerNote,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.padding(top = 8.dp)
                        )
                    }

                    Spacer(Modifier.height(12.dp))

                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        OutlinedTextField(
                            value = state.workerName,
                            onValueChange = onUpdateWorkerName,
                            label = { Text(strings.signupWorkerNameLabel) },
                            placeholder = { Text(CloudflareDeployer.DEFAULT_WORKER_NAME) },
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = MonoFont),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("signup_worker_name_input")
                        )
                    }

                    Spacer(Modifier.height(10.dp))

                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        OutlinedTextField(
                            value = state.workerUrl,
                            onValueChange = onUpdateWorkerUrl,
                            label = { Text(strings.signupWorkerUrlLabel) },
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = MonoFont),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("signup_worker_url_input")
                        )
                    }

                    Spacer(Modifier.height(10.dp))

                    val isAmir2 = state.preset.usesAmir2Worker
                    val supportsNat64 = state.preset.supportsWorkerNat64
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        OutlinedTextField(
                            value = state.authValue,
                            onValueChange = onUpdateAuthValue,
                            label = { Text(if (isAmir2) strings.signupSecretLabel else strings.signupUuidLabel) },
                            placeholder = {
                                Text(if (isAmir2) CloudflareDeployer.DEFAULT_AMIR2_SECRET else "63ae8279-fafa-4dd0-b2ef-9d6a4ec3ffdd")
                            },
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = MonoFont),
                            trailingIcon = if (!isAmir2) {
                                {
                                    IconButton(
                                        onClick = onGenerateUuid,
                                        modifier = Modifier.testTag("signup_generate_uuid_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.AutoAwesome,
                                            contentDescription = strings.signupGenerateUuidDesc
                                        )
                                    }
                                }
                            } else null,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("signup_auth_value_input")
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = if (isAmir2) strings.signupSecretHint else strings.signupUuidHint,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    AnimatedVisibility(visible = isAmir2) {
                        Column {
                            Spacer(Modifier.height(10.dp))
                            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                OutlinedTextField(
                                    value = state.proxyIp,
                                    onValueChange = onUpdateProxyIp,
                                    label = { Text(strings.signupProxyIpLabel) },
                                    placeholder = { Text(CloudflareDeployer.DEFAULT_PROXY_IP) },
                                    singleLine = true,
                                    textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = MonoFont),
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("signup_proxy_ip_input")
                                )
                            }
                        }
                    }

                    AnimatedVisibility(visible = supportsNat64) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = strings.nat64SelectorTitle,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(7.dp)
                            ) {
                                Nat64PillButton(
                                    label = strings.nat64DisabledLabel,
                                    selected = state.nat64Prefix.isBlank(),
                                    isDark = isDark,
                                    onClick = { onUpdateNat64Prefix("") },
                                    modifier = Modifier.testTag("signup_nat64_disabled_chip")
                                )
                                VpnProfile.NAT64_PRESETS.forEachIndexed { idx, preset ->
                                    Nat64PillButton(
                                        label = "${preset.flagEmoji} ${preset.shortLabel(lang)}",
                                        selected = state.nat64Prefix.trim().equals(preset.prefix, ignoreCase = true),
                                        isDark = isDark,
                                        onClick = { onUpdateNat64Prefix(preset.prefix) },
                                        modifier = Modifier.testTag("signup_nat64_preset_$idx")
                                    )
                                }
                            }
                            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                OutlinedTextField(
                                    value = state.nat64Prefix,
                                    onValueChange = onUpdateNat64Prefix,
                                    label = { Text(strings.nat64CustomHint) },
                                    placeholder = { Text(VpnProfile.DEFAULT_NAT64_PREFIX) },
                                    singleLine = true,
                                    textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = MonoFont),
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("signup_nat64_input")
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(12.dp))

                    // Azure Region Selector Button
                    Text(
                        text = strings.signupAzureLabel,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(6.dp))
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.72f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 54.dp)
                            .clickable { showRegionPicker = true }
                            .testTag("signup_azure_region_selector")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = if (lang == AppLang.FA) selectedRegionObj.nameFa else selectedRegionObj.nameEn,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                    Text(
                                        text = "azure:${selectedRegionObj.code}",
                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont),
                                        color = MaterialTheme.colorScheme.secondary
                                    )
                                }
                            }
                            Icon(
                                imageVector = Icons.Filled.KeyboardArrowDown,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    Spacer(Modifier.height(10.dp))

                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        OutlinedTextField(
                            value = state.customAzureRegion,
                            onValueChange = onUpdateCustomAzureRegion,
                            label = { Text(strings.signupCustomAzureLabel) },
                            placeholder = { Text(CloudflareDeployer.DEFAULT_AZURE_REGION) },
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = MonoFont),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("signup_custom_azure_input")
                        )
                    }

                    Spacer(Modifier.height(14.dp))

                    Button(
                        onClick = onDeployWorker,
                        enabled = !state.isDeploying && !state.isVerifying,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.secondary,
                            contentColor = MaterialTheme.colorScheme.onSecondary
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 54.dp)
                            .testTag("signup_deploy_button"),
                        shape = RoundedCornerShape(16.dp)
                    ) {
                        if (state.isDeploying) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                strokeWidth = 2.2.dp,
                                color = MaterialTheme.colorScheme.onSecondary
                            )
                            Spacer(Modifier.width(10.dp))
                            val deployLabel = if (state.deployTotalCount > 1 &&
                                state.deployStage == DeployStage.DEPLOYING_WORKER
                            ) {
                                String.format(
                                    strings.signupClusterProgressFormat,
                                    state.deployCompletedCount.coerceIn(0, state.deployTotalCount),
                                    state.deployTotalCount
                                )
                            } else {
                                stageLabel(state.deployStage, strings)
                            }
                            Text(
                                text = deployLabel,
                                fontWeight = FontWeight.Bold
                            )
                        } else {
                            Icon(Icons.Filled.RocketLaunch, contentDescription = null, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = if (state.preset.deploysWorkerCluster) {
                                    strings.signupDeployClusterAction
                                } else {
                                    strings.signupDeployAction
                                },
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    AnimatedVisibility(visible = state.isDeploying && state.deployTotalCount > 1) {
                        val rawProgress = if (state.deployTotalCount > 0) {
                            (state.deployCompletedCount.toFloat() / state.deployTotalCount.toFloat()).coerceIn(0f, 1f)
                        } else 0f
                        val animatedProgress by animateFloatAsState(
                            targetValue = rawProgress,
                            animationSpec = tween(250),
                            label = "cluster_deploy_progress"
                        )
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 10.dp)
                                .testTag("signup_cluster_progress_box"),
                            verticalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            LinearProgressIndicator(
                                progress = { animatedProgress },
                                color = okColor,
                                trackColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(7.dp)
                                    .clip(RoundedCornerShape(999.dp))
                            )
                            if (state.deployCurrentWorker.isNotBlank()) {
                                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                    Text(
                                        text = "${state.deployCompletedCount}/${state.deployTotalCount}  •  ${state.deployCurrentWorker}",
                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Error banner
            if (!state.errorMessage.isNullOrBlank()) {
                item {
                    PalangPanel(
                        isDark = isDark,
                        containerColor = errColor.copy(alpha = 0.14f),
                        accentBorder = errColor.copy(alpha = 0.65f),
                        accentRailColor = errColor,
                        contentPadding = PaddingValues(14.dp),
                        modifier = Modifier.testTag("signup_error_box")
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.Top,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.ErrorOutline,
                                contentDescription = null,
                                tint = errColor,
                                modifier = Modifier.size(20.dp)
                            )
                            Text(
                                text = state.errorMessage,
                                style = MaterialTheme.typography.bodySmall,
                                color = errColor,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                }
            }

            // Sculpted Result Boarding Pass
            state.deployResult?.let { result ->
                item {
                    DeployResultCard(
                        isDark = isDark,
                        result = result,
                        savedSubscriptionName = state.savedSubscriptionName,
                        strings = strings,
                        okColor = okColor,
                        onGoConnect = onGoConnect,
                        onViewConfigs = { onViewConfigs(state.savedSubscriptionId) },
                        onCopyKey = { onCopyText(result.configKey) }
                    )
                }
            }
        }
    }

    if (!state.noticeAcknowledged) {
        AlertDialog(
            onDismissRequest = onAcknowledgeNotice,
            icon = {
                Icon(
                    imageVector = Icons.Filled.Info,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.secondary
                )
            },
            title = {
                Text(
                    text = strings.signupNoticeTitle,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Text(
                    text = strings.signupNewAccountNotice,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium
                )
            },
            confirmButton = {
                Button(
                    onClick = onAcknowledgeNotice,
                    modifier = Modifier.testTag("signup_notice_ack_button")
                ) {
                    Text(strings.signupNoticeAcknowledge)
                }
            }
        )
    }

    if (showWebView) {
        CloudflareWebViewDialog(
            initialUrl = CloudflareDeployer.CF_TOKEN_URL,
            strings = strings,
            onDoneAndPasteToken = {
                showWebView = false
                val clip = readClipboardText()
                if (clip.isNotEmpty()) {
                    onUpdateToken(clip)
                    onShowMessage(strings.signupTokenPastedToast)
                    if (CloudflareDeployer.looksLikeCloudflareToken(clip)) {
                        onVerifyToken(clip)
                    }
                } else {
                    onShowMessage(strings.signupNoTokenInClipboardToast)
                }
            },
            onOpenExternalBrowser = { url ->
                showWebView = false
                openExternalBrowser(url)
            },
            onDismiss = { showWebView = false }
        )
    }

    if (showRegionPicker) {
        AzureRegionPickerDialog(
            lang = lang,
            strings = strings,
            selectedCode = state.azureRegion,
            onSelect = { region ->
                onSelectAzureRegion(region.code)
                showRegionPicker = false
            },
            onDismiss = { showRegionPicker = false }
        )
    }
}

@Composable
private fun DeployStepCard(
    stepNumber: String,
    title: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    isCompleted: Boolean,
    okColor: Color,
    isDark: Boolean,
    content: @Composable () -> Unit
) {
    val stepAccent = if (isCompleted) okColor else MaterialTheme.colorScheme.secondary

    PalangPanel(
        isDark = isDark,
        accentRailColor = stepAccent,
        accentBorder = if (isCompleted) okColor.copy(alpha = 0.48f) else null
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(stepAccent.copy(alpha = if (isDark) 0.22f else 0.14f))
                ) {
                    if (isCompleted) {
                        Icon(
                            imageVector = Icons.Filled.Check,
                            contentDescription = null,
                            tint = stepAccent,
                            modifier = Modifier.size(16.dp)
                        )
                    } else {
                        Text(
                            text = stepNumber,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = MonoFont,
                                fontWeight = FontWeight.Bold
                            ),
                            color = stepAccent
                        )
                    }
                }
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = stepAccent.copy(alpha = 0.85f),
                    modifier = Modifier.size(19.dp)
                )
            }
            Spacer(Modifier.height(10.dp))
            PalangHairlineDivider(isDark = isDark)
            Spacer(Modifier.height(12.dp))
            content()
        }
    }
}

@Composable
private fun PresetChip(
    label: String,
    selected: Boolean,
    isDark: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val bg = when {
        selected -> MaterialTheme.colorScheme.secondary
        isDark -> MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.72f)
        else -> MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.65f)
    }
    val fg = if (selected) MaterialTheme.colorScheme.onSecondary else MaterialTheme.colorScheme.onSurface

    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(13.dp),
        color = bg,
        border = BorderStroke(
            width = if (selected) 1.4.dp else 0.9.dp,
            color = if (selected) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.outline.copy(alpha = 0.42f)
        ),
        modifier = modifier.heightIn(min = 48.dp)
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 9.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                color = fg,
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
private fun Nat64PillButton(
    label: String,
    selected: Boolean,
    isDark: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = if (selected) {
            MaterialTheme.colorScheme.secondary
        } else {
            MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = if (isDark) 0.75f else 0.7f)
        },
        border = BorderStroke(
            width = 1.dp,
            color = if (selected) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.outline.copy(alpha = 0.42f)
        ),
        modifier = modifier.heightIn(min = 44.dp)
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                color = if (selected) MaterialTheme.colorScheme.onSecondary else MaterialTheme.colorScheme.onSurface,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun DeployResultCard(
    isDark: Boolean,
    result: DeployResult,
    savedSubscriptionName: String?,
    strings: AppStrings,
    okColor: Color,
    onGoConnect: () -> Unit,
    onViewConfigs: () -> Unit,
    onCopyKey: () -> Unit
) {
    val qrBitmap = remember(result.configKey) {
        QrCodeUtils.generateQrBitmap(result.configKey, 720)
    }

    PalangPanel(
        isDark = isDark,
        accentRailColor = okColor,
        accentBorder = okColor.copy(alpha = 0.70f),
        modifier = Modifier.testTag("signup_result_card")
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                PalangIconBadge(
                    icon = Icons.Filled.CheckCircle,
                    tint = okColor,
                    isDark = isDark,
                    size = 36.dp,
                    iconSize = 20.dp
                )
                Text(
                    text = strings.signupSuccessTitle,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = okColor,
                    modifier = Modifier.weight(1f)
                )
                if (result.isCluster) {
                    PalangStatusPill(
                        text = String.format(strings.multiWorkerBadgeFormat, result.workerHosts.size),
                        accent = okColor,
                        isDark = isDark
                    )
                }
            }

            if (!savedSubscriptionName.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = okColor.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, okColor.copy(alpha = 0.45f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("signup_saved_subscription_badge")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.AddTask,
                            contentDescription = null,
                            tint = okColor,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "${strings.signupSavedInSubscriptionLabel}: $savedSubscriptionName",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }

            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.65f),
                border = BorderStroke(0.8.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ResultMetaRow(strings.protocolLabel, result.preset.id)
                    ResultMetaRow(strings.signupWorkerNameLabel, result.workerName)
                    if (result.isCluster && result.workerHosts.isNotEmpty()) {
                        val hostListText = result.workerHosts
                            .mapIndexed { idx, h -> "${idx + 1}. $h" }
                            .joinToString("\n")
                        ResultMetaRow(
                            String.format(strings.signupClusterWorkersLabel, result.workerHosts.size),
                            hostListText
                        )
                    } else {
                        ResultMetaRow(strings.signupWorkerLinkLabel, result.workerUrl)
                    }
                    ResultMetaRow(strings.signupAccountId, result.accountId)
                    ResultMetaRow(strings.signupPlacementLabel, result.placement)
                    ResultMetaRow(
                        if (result.preset.usesAmir2Worker) strings.secretHint else strings.uuidHint,
                        result.authValue
                    )
                    if (result.nat64Prefix.isNotBlank()) {
                        ResultMetaRow(strings.nat64ActiveLabel, result.nat64Prefix)
                    }
                }
            }

            PalangHairlineDivider(isDark = isDark)

            Text(
                text = strings.signupConfigKeyLabel,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold
            )

            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surface.copy(alpha = if (isDark) 0.9f else 0.96f),
                    border = BorderStroke(1.dp, okColor.copy(alpha = 0.45f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = result.configKey,
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = MonoFont),
                        color = okColor,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = onGoConnect,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.secondary,
                        contentColor = MaterialTheme.colorScheme.onSecondary
                    ),
                    modifier = Modifier
                        .weight(1.2f)
                        .heightIn(min = 48.dp)
                        .testTag("signup_go_connect_button"),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Icon(Icons.Filled.RocketLaunch, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = strings.signupGoConnectAction,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center
                    )
                }
                FilledTonalButton(
                    onClick = onViewConfigs,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("signup_view_configs_button"),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Text(
                        text = strings.signupViewConfigsAction,
                        fontWeight = FontWeight.SemiBold,
                        textAlign = TextAlign.Center
                    )
                }
            }

            OutlinedButton(
                onClick = onCopyKey,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 46.dp)
                    .testTag("signup_copy_key_button"),
                shape = RoundedCornerShape(14.dp)
            ) {
                Icon(Icons.Filled.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(strings.copyLinkAction, textAlign = TextAlign.Center)
            }

            if (qrBitmap != null) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = strings.signupQrLabel,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold
                )
                Box(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.68f)
                            .aspectRatio(1f)
                            .clip(RoundedCornerShape(18.dp))
                            .background(Color.White)
                            .padding(14.dp)
                    ) {
                        Image(
                            bitmap = qrBitmap.asImageBitmap(),
                            contentDescription = strings.signupQrLabel,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ResultMetaRow(label: String, value: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Text(
                text = value,
                style = MaterialTheme.typography.bodySmall.copy(fontFamily = MonoFont),
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

private fun stageLabel(stage: DeployStage?, strings: AppStrings): String = when (stage) {
    DeployStage.VERIFYING_TOKEN -> strings.signupStageVerifying
    DeployStage.FETCHING_SCRIPT -> strings.signupStageFetching
    DeployStage.PREPARING_SUBDOMAIN -> strings.signupStageSubdomain
    DeployStage.DEPLOYING_WORKER -> strings.signupStageDeploying
    DeployStage.ENABLING_SUBDOMAIN -> strings.signupStageEnabling
    null -> strings.signupDeploying
}
