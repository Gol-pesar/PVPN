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
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Http
import androidx.compose.material.icons.filled.Router
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.example.model.UpstreamProxyConfig
import com.example.model.UpstreamProxyType
import com.example.ui.components.PalangHairlineDivider
import com.example.ui.components.PalangIconBadge
import com.example.ui.components.PalangPanel
import com.example.ui.components.PalangSegmentItem
import com.example.ui.components.PalangSegmentedBar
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
        MaterialTheme.colorScheme.secondary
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
                style = MaterialTheme.typography.bodySmall.copy(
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
                modifier = Modifier.size(17.dp)
            )
        }
    }
}

@Composable
internal fun UpstreamProxySettingsCard(
    isDark: Boolean,
    strings: AppStrings,
    upstreamProxy: UpstreamProxyConfig,
    onToggleEnabled: (Boolean) -> Unit,
    onSave: (UpstreamProxyConfig) -> Unit,
    onInvalid: () -> Unit
) {
    var draftType by remember(upstreamProxy.type) { mutableStateOf(upstreamProxy.type) }
    var draftHost by remember(upstreamProxy.host) { mutableStateOf(upstreamProxy.host) }
    var draftPort by remember(upstreamProxy.port) { mutableStateOf(upstreamProxy.port.toString()) }
    var draftUser by remember(upstreamProxy.username) { mutableStateOf(upstreamProxy.username) }
    var draftPass by remember(upstreamProxy.password) { mutableStateOf(upstreamProxy.password) }
    var showPassword by remember { mutableStateOf(false) }

    PalangPanel(
        isDark = isDark,
        accentBorder = if (upstreamProxy.enabled) MaterialTheme.colorScheme.secondary.copy(alpha = 0.65f) else null
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    PalangIconBadge(
                        icon = Icons.Filled.AltRoute,
                        tint = if (upstreamProxy.enabled) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant,
                        isDark = isDark,
                        contentDescription = strings.settingsUpstreamTitle
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = strings.settingsUpstreamTitle,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = strings.settingsUpstreamSubtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Spacer(Modifier.width(8.dp))
                Switch(
                    checked = upstreamProxy.enabled,
                    onCheckedChange = onToggleEnabled,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = MaterialTheme.colorScheme.onSecondary,
                        checkedTrackColor = MaterialTheme.colorScheme.secondary
                    ),
                    modifier = Modifier.testTag("settings_upstream_switch")
                )
            }

            if (!upstreamProxy.enabled && upstreamProxy.host.isNotBlank()) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.72f),
                    border = BorderStroke(0.8.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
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
                    PalangHairlineDivider(isDark = isDark)

                    Text(
                        text = strings.settingsUpstreamTypeLabel,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    PalangSegmentedBar(
                        items = listOf(
                            PalangSegmentItem(
                                id = UpstreamProxyType.HTTP.name,
                                label = "HTTP / HTTPS",
                                icon = Icons.Filled.Http,
                                testTag = "upstream_type_http"
                            ),
                            PalangSegmentItem(
                                id = UpstreamProxyType.SOCKS5.name,
                                label = "SOCKS5",
                                icon = Icons.Filled.Router,
                                testTag = "upstream_type_socks5"
                            )
                        ),
                        selectedId = draftType.name,
                        isDark = isDark,
                        onSelect = { id ->
                            val picked = if (id == UpstreamProxyType.HTTP.name) UpstreamProxyType.HTTP else UpstreamProxyType.SOCKS5
                            draftType = picked
                            val p = draftPort.trim().toIntOrNull()
                            if (picked == UpstreamProxyType.HTTP && (p == null || p == UpstreamProxyConfig.DEFAULT_SOCKS_UPSTREAM_PORT)) {
                                draftPort = UpstreamProxyConfig.DEFAULT_HTTP_UPSTREAM_PORT.toString()
                            } else if (picked == UpstreamProxyType.SOCKS5 && (p == null || p == UpstreamProxyConfig.DEFAULT_HTTP_UPSTREAM_PORT)) {
                                draftPort = UpstreamProxyConfig.DEFAULT_SOCKS_UPSTREAM_PORT.toString()
                            }
                        }
                    )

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
                                shape = RoundedCornerShape(14.dp),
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
                                shape = RoundedCornerShape(14.dp),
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
                                shape = RoundedCornerShape(14.dp),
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
                                shape = RoundedCornerShape(14.dp),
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
                                        password = draftPass
                                    )
                                )
                            }
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.secondary,
                            contentColor = MaterialTheme.colorScheme.onSecondary
                        ),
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
