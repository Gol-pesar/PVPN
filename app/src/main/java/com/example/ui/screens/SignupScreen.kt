package com.example.ui.screens

import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.AddTask
import androidx.compose.material.icons.filled.AutoAwesome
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
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import com.example.ui.i18n.AppStrings
import com.example.ui.theme.DisplayFont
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

    val cardBg = if (isDark) {
        MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.88f)
    } else {
        MaterialTheme.colorScheme.surface.copy(alpha = 0.96f)
    }
    val cardBorder = MaterialTheme.colorScheme.outline.copy(alpha = if (isDark) 0.40f else 0.48f)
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

    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 600.dp)
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(bottom = 24.dp)
        ) {
            // Header + Status Hero
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = strings.signupTitle,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground
                    )

                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = cardBg,
                        border = BorderStroke(1.2.dp, okColor.copy(alpha = 0.55f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(8.dp)
                                            .clip(CircleShape)
                                            .background(okColor)
                                    )
                                    Text(
                                        text = strings.signupBadge,
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = okColor
                                    )
                                }
                                Text(
                                    text = "${state.preset.id} • azure:${state.effectiveAzureRegion}",
                                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = MonoFont),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = okColor.copy(alpha = 0.14f),
                                border = BorderStroke(1.dp, okColor.copy(alpha = 0.35f))
                            ) {
                                Text(
                                    text = "AZURE",
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = DisplayFont),
                                    fontWeight = FontWeight.Bold,
                                    color = okColor,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                )
                            }
                        }
                    }
                }
            }

            // Persistent new Cloudflare account recommendation banner
            item {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = if (isDark) 0.55f else 0.78f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.45f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("signup_new_account_banner")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Info,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.size(22.dp)
                        )
                        Text(
                            text = strings.signupNewAccountNotice,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                    }
                }
            }

            // Step 1: In-App Cloudflare Login & Token Creation
            item {
                DeployStepCard(
                    title = strings.signupStep1Title,
                    icon = Icons.Filled.Cloud,
                    cardBg = cardBg,
                    cardBorder = cardBorder
                ) {
                    Text(
                        text = strings.signupStep1Hint,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(10.dp))
                    Button(
                        onClick = { showWebView = true },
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

            // Step 2: Token Entry & Verification
            item {
                DeployStepCard(
                    title = strings.signupStep2Title,
                    icon = Icons.Filled.Key,
                    cardBg = cardBg,
                    cardBorder = cardBorder
                ) {
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        OutlinedTextField(
                            value = state.token,
                            onValueChange = onUpdateToken,
                            label = { Text(strings.signupTokenLabel) },
                            placeholder = { Text(strings.signupTokenPlaceholder) },
                            singleLine = true,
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
                            Text(strings.signupVerifyAction, fontWeight = FontWeight.SemiBold)
                        }
                    }

                    AnimatedVisibility(visible = state.verifiedAccount != null) {
                        state.verifiedAccount?.let { acc ->
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Spacer(Modifier.height(10.dp))
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = okColor.copy(alpha = 0.12f),
                                    border = BorderStroke(1.dp, okColor.copy(alpha = 0.45f)),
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
                                        Text(
                                            text = "${strings.signupAccountId}: ${state.selectedAccountId.ifBlank { acc.accountId }}",
                                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont),
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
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

            // Step 3: Worker Setup & Microsoft Azure Region
            item {
                DeployStepCard(
                    title = strings.signupStep3Title,
                    icon = Icons.Filled.CloudUpload,
                    cardBg = cardBg,
                    cardBorder = cardBorder
                ) {
                    Text(
                        text = strings.signupProtocolLabel,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(6.dp))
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
                                onClick = { onSelectPreset(DeployPreset.AMIR1) },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("signup_preset_amir1")
                            )
                            PresetChip(
                                label = strings.signupPresetAmir2,
                                selected = state.preset == DeployPreset.AMIR2,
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
                                onClick = { onSelectPreset(DeployPreset.AMIR2_1) },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("signup_preset_amir21")
                            )
                            PresetChip(
                                label = strings.signupPresetAmir4,
                                selected = state.preset == DeployPreset.AMIR4,
                                onClick = { onSelectPreset(DeployPreset.AMIR4) },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("signup_preset_amir4")
                            )
                        }
                        PresetChip(
                            label = strings.signupPresetCustom,
                            selected = state.preset == DeployPreset.CUSTOM,
                            onClick = { onSelectPreset(DeployPreset.CUSTOM) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("signup_preset_custom")
                        )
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
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                FilterChip(
                                    selected = state.nat64Prefix.isBlank(),
                                    onClick = { onUpdateNat64Prefix("") },
                                    label = { Text(strings.nat64DisabledLabel, maxLines = 1) },
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("signup_nat64_disabled_chip")
                                )
                                VpnProfile.NAT64_PRESETS.forEachIndexed { idx, preset ->
                                    FilterChip(
                                        selected = state.nat64Prefix.trim().equals(preset.prefix, ignoreCase = true),
                                        onClick = { onUpdateNat64Prefix(preset.prefix) },
                                        label = {
                                            Text("${preset.flagEmoji} ${preset.shortLabel(lang)}", maxLines = 1)
                                        },
                                        modifier = Modifier
                                            .heightIn(min = 48.dp)
                                            .testTag("signup_nat64_preset_$idx")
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
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("signup_nat64_input")
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(12.dp))

                    // Azure Region Selector Button (opens searchable 55-region picker)
                    Text(
                        text = strings.signupAzureLabel,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(6.dp))
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 52.dp)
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
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "azure:${selectedRegionObj.code}",
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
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
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                            Spacer(Modifier.width(10.dp))
                            Text(
                                text = stageLabel(state.deployStage, strings),
                                fontWeight = FontWeight.Bold
                            )
                        } else {
                            Icon(Icons.Filled.RocketLaunch, contentDescription = null, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = strings.signupDeployAction,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }

            // Error banner
            if (!state.errorMessage.isNullOrBlank()) {
                item {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = errColor.copy(alpha = 0.14f),
                        border = BorderStroke(1.2.dp, errColor.copy(alpha = 0.6f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("signup_error_box")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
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
                                color = errColor
                            )
                        }
                    }
                }
            }

            // Result Card (Key + Auto-Saved Subscription + QR Code)
            state.deployResult?.let { result ->
                item {
                    DeployResultCard(
                        result = result,
                        savedSubscriptionName = state.savedSubscriptionName,
                        strings = strings,
                        cardBg = cardBg,
                        okColor = okColor,
                        onGoConnect = onGoConnect,
                        onViewConfigs = { onViewConfigs(state.savedSubscriptionId) },
                        onCopyKey = { onCopyText(result.configKey) }
                    )
                }
            }
        }
    }

    // Immediate notice dialog on first visit to Signup tab
    if (!state.noticeAcknowledged) {
        AlertDialog(
            onDismissRequest = onAcknowledgeNotice,
            icon = {
                Icon(
                    imageVector = Icons.Filled.Info,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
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

    // In-app Cloudflare WebView dialog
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

    // Searchable Microsoft Azure region picker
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
    title: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    cardBg: Color,
    cardBorder: Color,
    content: @Composable () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = cardBg,
        border = BorderStroke(1.dp, cardBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
            Spacer(Modifier.height(10.dp))
            content()
        }
    }
}

@Composable
private fun PresetChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = if (selected) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
        },
        border = BorderStroke(
            width = if (selected) 1.5.dp else 1.dp,
            color = if (selected) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)
            }
        ),
        modifier = modifier.heightIn(min = 48.dp)
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 8.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                color = if (selected) {
                    MaterialTheme.colorScheme.onPrimaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
private fun DeployResultCard(
    result: DeployResult,
    savedSubscriptionName: String?,
    strings: AppStrings,
    cardBg: Color,
    okColor: Color,
    onGoConnect: () -> Unit,
    onViewConfigs: () -> Unit,
    onCopyKey: () -> Unit
) {
    val qrBitmap = remember(result.configKey) {
        QrCodeUtils.generateQrBitmap(result.configKey, 720)
    }

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = cardBg,
        border = BorderStroke(1.5.dp, okColor.copy(alpha = 0.65f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("signup_result_card")
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.CheckCircle,
                    contentDescription = null,
                    tint = okColor,
                    modifier = Modifier.size(22.dp)
                )
                Text(
                    text = strings.signupSuccessTitle,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = okColor
                )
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

            ResultMetaRow(strings.protocolLabel, result.preset.id)
            ResultMetaRow(strings.signupWorkerNameLabel, result.workerName)
            ResultMetaRow(strings.signupWorkerLinkLabel, result.workerUrl)
            ResultMetaRow(strings.signupAccountId, result.accountId)
            ResultMetaRow(strings.signupPlacementLabel, result.placement)
            ResultMetaRow(
                if (result.preset.usesAmir2Worker) strings.secretHint else strings.uuidHint,
                result.authValue
            )
            if (result.nat64Prefix.isNotBlank()) {
                ResultMetaRow(strings.nat64ActiveLabel, result.nat64Prefix)
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))

            Text(
                text = strings.signupConfigKeyLabel,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold
            )

            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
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
                            .clip(RoundedCornerShape(16.dp))
                            .background(Color.White)
                            .padding(12.dp)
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
