package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AltRoute
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Http
import androidx.compose.material.icons.filled.Router
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.example.model.UpstreamProxyConfig
import com.example.model.UpstreamProxyType
import com.example.ui.i18n.AppStrings
import com.example.ui.theme.MonoFont

@Composable
internal fun ProxyEndpointRow(
    prefix: String,
    endpoint: String,
    highlight: Boolean,
    copyDesc: String,
    testTag: String,
    onCopy: () -> Unit
) {
    val textColor = if (highlight) {
        MaterialTheme.colorScheme.onSecondaryContainer
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Text(
                text = "$prefix$endpoint",
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontFamily = MonoFont,
                    fontWeight = FontWeight.Bold
                ),
                color = textColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
        }
        IconButton(
            onClick = onCopy,
            modifier = Modifier.testTag(testTag)
        ) {
            Icon(
                imageVector = Icons.Filled.ContentCopy,
                contentDescription = copyDesc,
                tint = textColor,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

@Composable
internal fun UpstreamProxySettingsCard(
    strings: AppStrings,
    upstreamProxy: UpstreamProxyConfig,
    cardBg: Color,
    cardBorder: Color,
    onToggleEnabled: (Boolean) -> Unit,
    onSave: (UpstreamProxyConfig) -> Unit,
    onInvalid: () -> Unit,
    onCopyHttpRelayWorker: () -> Unit
) {
    var draftType by remember(upstreamProxy.type) { mutableStateOf(upstreamProxy.type) }
    var draftHost by remember(upstreamProxy.host) { mutableStateOf(upstreamProxy.host) }
    var draftPort by remember(upstreamProxy.port) { mutableStateOf(upstreamProxy.port.toString()) }
    var draftUser by remember(upstreamProxy.username) { mutableStateOf(upstreamProxy.username) }
    var draftPass by remember(upstreamProxy.password) { mutableStateOf(upstreamProxy.password) }
    var draftHttpRelay by remember(upstreamProxy.httpRelayMode) { mutableStateOf(upstreamProxy.httpRelayMode) }
    var draftInsecureTls by remember(upstreamProxy.allowInsecureTls) { mutableStateOf(upstreamProxy.allowInsecureTls) }
    var showPassword by remember { mutableStateOf(false) }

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
                        imageVector = Icons.Filled.AltRoute,
                        contentDescription = strings.settingsUpstreamTitle,
                        tint = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.size(22.dp)
                    )
                    Text(
                        text = strings.settingsUpstreamTitle,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                Spacer(Modifier.width(8.dp))
                Switch(
                    checked = upstreamProxy.enabled,
                    onCheckedChange = onToggleEnabled,
                    modifier = Modifier.testTag("settings_upstream_switch")
                )
            }

            Text(
                text = strings.settingsUpstreamSubtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            // Show saved endpoint summary badge when toggled OFF so user sees it's ready
            if (!upstreamProxy.enabled && upstreamProxy.host.isNotBlank()) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        Text(
                            text = upstreamProxy.endpointSummary,
                            style = MaterialTheme.typography.labelMedium.copy(fontFamily = MonoFont),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                        )
                    }
                }
            }

            AnimatedVisibility(
                visible = upstreamProxy.enabled,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically()
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    // 1-Tap Quick Preset for MasterHttpRelayVPN
                    FilledTonalButton(
                        onClick = {
                            draftType = UpstreamProxyType.HTTP
                            if (draftHost.isBlank()) draftHost = "127.0.0.1"
                            draftPort = UpstreamProxyConfig.DEFAULT_MASTER_HTTP_RELAY_PORT.toString()
                            draftHttpRelay = true
                            draftInsecureTls = true
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("upstream_preset_master_relay")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.AutoFixHigh,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = strings.settingsUpstreamPresetMasterRelay,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Text(
                        text = strings.settingsUpstreamTypeLabel,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilterChip(
                            selected = draftType == UpstreamProxyType.HTTP,
                            onClick = {
                                draftType = UpstreamProxyType.HTTP
                                val p = draftPort.trim().toIntOrNull()
                                if (p == null || p == UpstreamProxyConfig.DEFAULT_SOCKS_UPSTREAM_PORT) {
                                    draftPort = UpstreamProxyConfig.DEFAULT_HTTP_UPSTREAM_PORT.toString()
                                }
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Filled.Http,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                            },
                            label = {
                                Text(
                                    text = "HTTP / HTTPS",
                                    style = MaterialTheme.typography.labelMedium,
                                    textAlign = TextAlign.Center
                                )
                            },
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("upstream_type_http")
                        )
                        FilterChip(
                            selected = draftType == UpstreamProxyType.SOCKS5,
                            onClick = {
                                draftType = UpstreamProxyType.SOCKS5
                                val p = draftPort.trim().toIntOrNull()
                                if (p == null || p == UpstreamProxyConfig.DEFAULT_HTTP_UPSTREAM_PORT) {
                                    draftPort = UpstreamProxyConfig.DEFAULT_SOCKS_UPSTREAM_PORT.toString()
                                }
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Filled.Router,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                            },
                            label = {
                                Text(
                                    text = "SOCKS5",
                                    style = MaterialTheme.typography.labelMedium,
                                    textAlign = TextAlign.Center
                                )
                            },
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("upstream_type_socks5")
                        )
                    }

                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedTextField(
                                value = draftHost,
                                onValueChange = { draftHost = it },
                                label = { Text(strings.settingsUpstreamHostHint) },
                                placeholder = { Text("127.0.0.1") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(
                                    keyboardType = KeyboardType.Uri,
                                    imeAction = ImeAction.Next
                                ),
                                textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = MonoFont),
                                modifier = Modifier
                                    .weight(1.75f)
                                    .testTag("upstream_host_input")
                            )
                            OutlinedTextField(
                                value = draftPort,
                                onValueChange = { raw ->
                                    draftPort = raw.filter { it.isDigit() }.take(5)
                                },
                                label = { Text(strings.settingsUpstreamPortHint) },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(
                                    keyboardType = KeyboardType.Number,
                                    imeAction = ImeAction.Next
                                ),
                                textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = MonoFont),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("upstream_port_input")
                            )
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.2f))

                    // Toggle 1: HTTP-Relay Mode (MasterHttpRelayVPN / Apps Script)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = strings.settingsUpstreamHttpRelayTitle,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = strings.settingsUpstreamHttpRelaySubtitle,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Switch(
                            checked = draftHttpRelay,
                            onCheckedChange = { checked ->
                                draftHttpRelay = checked
                                if (checked) draftInsecureTls = true
                            },
                            modifier = Modifier.testTag("upstream_http_relay_switch")
                        )
                    }

                    // Toggle 2: Accept Upstream MITM / Local CA TLS Certificate
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = strings.settingsUpstreamInsecureTlsTitle,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = strings.settingsUpstreamInsecureTlsSubtitle,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Switch(
                            checked = draftInsecureTls,
                            onCheckedChange = { draftInsecureTls = it },
                            modifier = Modifier.testTag("upstream_insecure_tls_switch")
                        )
                    }

                    AnimatedVisibility(visible = draftHttpRelay) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f),
                            border = BorderStroke(
                                1.dp,
                                MaterialTheme.colorScheme.secondary.copy(alpha = 0.4f)
                            ),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = strings.settingsUpstreamWorkerHint,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer
                                )
                                OutlinedButton(
                                    onClick = onCopyHttpRelayWorker,
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .testTag("upstream_copy_worker_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.ContentCopy,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = strings.settingsUpstreamCopyWorkerAction,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                        }
                    }

                    Text(
                        text = strings.settingsUpstreamAuthOptional,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedTextField(
                                value = draftUser,
                                onValueChange = { draftUser = it },
                                label = { Text(strings.settingsUpstreamUserHint) },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("upstream_user_input")
                            )
                            OutlinedTextField(
                                value = draftPass,
                                onValueChange = { draftPass = it },
                                label = { Text(strings.settingsUpstreamPassHint) },
                                singleLine = true,
                                visualTransformation = if (showPassword) {
                                    VisualTransformation.None
                                } else {
                                    PasswordVisualTransformation()
                                },
                                trailingIcon = {
                                    IconButton(
                                        onClick = { showPassword = !showPassword },
                                        modifier = Modifier.testTag("upstream_toggle_pass_visibility")
                                    ) {
                                        Icon(
                                            imageVector = if (showPassword) {
                                                Icons.Filled.VisibilityOff
                                            } else {
                                                Icons.Filled.Visibility
                                            },
                                            contentDescription = strings.settingsUpstreamPassHint,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                },
                                keyboardOptions = KeyboardOptions(
                                    keyboardType = KeyboardType.Password,
                                    imeAction = ImeAction.Done
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("upstream_pass_input")
                            )
                        }
                    }

                    Button(
                        onClick = {
                            val cleanHost = draftHost.trim()
                            val parsedPort = draftPort.trim().toIntOrNull()
                            if (cleanHost.isEmpty() || cleanHost.any { it.isWhitespace() } || parsedPort == null || parsedPort !in 1..65535) {
                                onInvalid()
                            } else {
                                onSave(
                                    UpstreamProxyConfig(
                                        enabled = true,
                                        type = draftType,
                                        host = cleanHost,
                                        port = parsedPort,
                                        username = draftUser.trim(),
                                        password = draftPass,
                                        httpRelayMode = draftHttpRelay,
                                        allowInsecureTls = draftInsecureTls
                                    )
                                )
                            }
                        },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("upstream_save_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Check,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = strings.settingsUpstreamSaveApply,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }
}
