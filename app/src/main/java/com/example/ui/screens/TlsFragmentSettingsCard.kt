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
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.Radar
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.example.model.TlsFragmentConfig
import com.example.model.TlsFragmentMode
import com.example.ui.components.PalangHairlineDivider
import com.example.ui.components.PalangIconBadge
import com.example.ui.components.PalangPanel
import com.example.ui.components.PalangSegmentItem
import com.example.ui.components.PalangSegmentedBar
import com.example.ui.i18n.AppStrings
import com.example.ui.theme.MonoFont

@Composable
internal fun TlsFragmentSettingsCard(
    isDark: Boolean,
    strings: AppStrings,
    tlsFragment: TlsFragmentConfig,
    onToggleEnabled: (Boolean) -> Unit,
    onSave: (TlsFragmentConfig) -> Unit,
    onInvalid: () -> Unit,
    onOpenScanner: () -> Unit
) {
    var draftMode by remember(tlsFragment.mode) { mutableStateOf(tlsFragment.mode) }
    var draftLength by remember(tlsFragment.lengthMin, tlsFragment.lengthMax) {
        mutableStateOf(tlsFragment.lengthRangeText)
    }
    var draftInterval by remember(tlsFragment.intervalMinMs, tlsFragment.intervalMaxMs) {
        mutableStateOf(tlsFragment.intervalRangeText)
    }

    PalangPanel(
        isDark = isDark,
        accentBorder = if (tlsFragment.enabled) MaterialTheme.colorScheme.secondary.copy(alpha = 0.65f) else null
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
                        icon = Icons.Filled.ContentCut,
                        tint = if (tlsFragment.enabled) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant,
                        isDark = isDark,
                        contentDescription = strings.settingsTlsFragmentTitle
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = strings.settingsTlsFragmentTitle,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = strings.settingsTlsFragmentSubtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Spacer(Modifier.width(8.dp))
                Switch(
                    checked = tlsFragment.enabled,
                    onCheckedChange = onToggleEnabled,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = MaterialTheme.colorScheme.onSecondary,
                        checkedTrackColor = MaterialTheme.colorScheme.secondary
                    ),
                    modifier = Modifier.testTag("settings_tls_fragment_switch")
                )
            }

            // Always show active/saved summary badge + Scanner quick button
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.72f),
                border = BorderStroke(
                    width = 0.8.dp,
                    color = if (tlsFragment.enabled) {
                        MaterialTheme.colorScheme.secondary.copy(alpha = 0.45f)
                    } else {
                        MaterialTheme.colorScheme.outline.copy(alpha = 0.32f)
                    }
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Text(
                        text = tlsFragment.summaryText,
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontFamily = MonoFont,
                            fontWeight = FontWeight.SemiBold
                        ),
                        color = if (tlsFragment.enabled) {
                            MaterialTheme.colorScheme.secondary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                    )
                }
            }

            FilledTonalButton(
                onClick = onOpenScanner,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("settings_tls_fragment_scan_button")
            ) {
                Icon(
                    imageVector = Icons.Filled.Radar,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = strings.tlsFragmentScannerAction,
                    fontWeight = FontWeight.Bold
                )
            }

            AnimatedVisibility(
                visible = tlsFragment.enabled,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically()
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    PalangHairlineDivider(isDark = isDark)

                    Text(
                        text = strings.settingsTlsFragmentModeLabel,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    PalangSegmentedBar(
                        items = listOf(
                            PalangSegmentItem(
                                id = TlsFragmentMode.TLS_HELLO.name,
                                label = strings.settingsTlsFragmentModeHello,
                                icon = Icons.Filled.Security,
                                testTag = "tls_fragment_mode_tlshello"
                            ),
                            PalangSegmentItem(
                                id = TlsFragmentMode.TCP_SEGMENT.name,
                                label = strings.settingsTlsFragmentModeTcp,
                                icon = Icons.Filled.Tune,
                                testTag = "tls_fragment_mode_tcp"
                            )
                        ),
                        selectedId = draftMode.name,
                        isDark = isDark,
                        onSelect = { id ->
                            draftMode = if (id == TlsFragmentMode.TCP_SEGMENT.name) {
                                TlsFragmentMode.TCP_SEGMENT
                            } else {
                                TlsFragmentMode.TLS_HELLO
                            }
                        }
                    )

                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedTextField(
                                value = draftLength,
                                onValueChange = { raw ->
                                    draftLength = raw.filter { it.isDigit() || it == '-' }.take(9)
                                },
                                label = { Text(strings.settingsTlsFragmentLengthLabel) },
                                placeholder = { Text("10-20") },
                                singleLine = true,
                                shape = RoundedCornerShape(14.dp),
                                keyboardOptions = KeyboardOptions(
                                    keyboardType = KeyboardType.Ascii,
                                    imeAction = ImeAction.Next
                                ),
                                textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = MonoFont),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("tls_fragment_length_input")
                            )
                            OutlinedTextField(
                                value = draftInterval,
                                onValueChange = { raw ->
                                    draftInterval = raw.filter { it.isDigit() || it == '-' }.take(9)
                                },
                                label = { Text(strings.settingsTlsFragmentIntervalLabel) },
                                placeholder = { Text("10-20") },
                                singleLine = true,
                                shape = RoundedCornerShape(14.dp),
                                keyboardOptions = KeyboardOptions(
                                    keyboardType = KeyboardType.Ascii,
                                    imeAction = ImeAction.Done
                                ),
                                textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = MonoFont),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("tls_fragment_interval_input")
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                val def = TlsFragmentConfig(enabled = true)
                                draftMode = def.mode
                                draftLength = def.lengthRangeText
                                draftInterval = def.intervalRangeText
                                onSave(def)
                            },
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("tls_fragment_reset_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.RestartAlt,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = strings.settingsTlsFragmentResetAction,
                                fontWeight = FontWeight.SemiBold
                            )
                        }

                        Button(
                            onClick = {
                                val lenRange = TlsFragmentConfig.parseRange(
                                    draftLength,
                                    TlsFragmentConfig.MIN_LENGTH,
                                    TlsFragmentConfig.MAX_LENGTH
                                )
                                val intRange = TlsFragmentConfig.parseRange(
                                    draftInterval,
                                    TlsFragmentConfig.MIN_INTERVAL_MS,
                                    TlsFragmentConfig.MAX_INTERVAL_MS
                                )
                                if (lenRange == null || intRange == null) {
                                    onInvalid()
                                } else {
                                    onSave(
                                        TlsFragmentConfig(
                                            enabled = true,
                                            mode = draftMode,
                                            lengthMin = lenRange.first,
                                            lengthMax = lenRange.second,
                                            intervalMinMs = intRange.first,
                                            intervalMaxMs = intRange.second
                                        ).normalized()
                                    )
                                }
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.secondary,
                                contentColor = MaterialTheme.colorScheme.onSecondary
                            ),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("tls_fragment_save_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Check,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = strings.settingsTlsFragmentSaveApply,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
        }
    }
}
