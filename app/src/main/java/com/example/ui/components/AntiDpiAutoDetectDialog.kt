package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.model.AppLang
import com.example.model.AutoDetectProbeResult
import com.example.model.AutoDetectScanState
import com.example.ui.i18n.AppStrings
import com.example.ui.theme.MonoFont
import com.example.ui.theme.StatusConnectedDark
import com.example.ui.theme.StatusConnectedLight
import com.example.ui.theme.StatusErrorDark
import com.example.ui.theme.StatusErrorLight

@Composable
fun AntiDpiAutoDetectDialog(
    isDark: Boolean,
    lang: AppLang,
    strings: AppStrings,
    scanState: AutoDetectScanState,
    onStartScan: (autoApply: Boolean) -> Unit,
    onStopScan: () -> Unit,
    onApplyResult: (AutoDetectProbeResult) -> Unit,
    onDismiss: () -> Unit
) {
    var autoApply by remember { mutableStateOf(true) }
    val okAccent = if (isDark) StatusConnectedDark else StatusConnectedLight
    val errAccent = if (isDark) StatusErrorDark else StatusErrorLight

    Dialog(
        onDismissRequest = {
            if (!scanState.isScanning) onDismiss()
        },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            shape = RoundedCornerShape(4.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.2.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.72f)),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 24.dp)
                .testTag("anti_dpi_auto_detect_dialog")
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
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
                        PalangIconBadge(
                            icon = Icons.Filled.AutoAwesome,
                            tint = MaterialTheme.colorScheme.secondary,
                            isDark = isDark,
                            size = 40.dp,
                            iconSize = 20.dp,
                            contentDescription = strings.autoDetectTitle
                        )
                        Text(
                            text = strings.autoDetectTitle,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    IconButton(
                        onClick = {
                            if (scanState.isScanning) onStopScan()
                            onDismiss()
                        },
                        modifier = Modifier.testTag("auto_detect_close_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = strings.closeAction
                        )
                    }
                }

                Text(
                    text = strings.autoDetectSubtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                // Auto-apply toggle row
                Surface(
                    shape = RoundedCornerShape(3.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.70f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = strings.autoDetectAutoApplyLabel,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(Modifier.width(8.dp))
                        Switch(
                            checked = autoApply,
                            onCheckedChange = { autoApply = it },
                            enabled = !scanState.isScanning,
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = MaterialTheme.colorScheme.onSecondary,
                                checkedTrackColor = MaterialTheme.colorScheme.secondary
                            ),
                            modifier = Modifier.testTag("auto_detect_auto_apply_switch")
                        )
                    }
                }

                // Start / Stop button
                if (scanState.isScanning) {
                    OutlinedButton(
                        onClick = onStopScan,
                        shape = RoundedCornerShape(3.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("auto_detect_stop_button")
                    ) {
                        Icon(Icons.Filled.Stop, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "${strings.autoDetectStopAction} (${scanState.completed}/${scanState.total})",
                            fontWeight = FontWeight.Bold
                        )
                    }
                    LinearProgressIndicator(
                        progress = {
                            if (scanState.total > 0) {
                                (scanState.completed.toFloat() / scanState.total.toFloat()).coerceIn(0f, 1f)
                            } else 0f
                        },
                        color = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                    )
                } else {
                    Button(
                        onClick = { onStartScan(autoApply) },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.secondary,
                            contentColor = MaterialTheme.colorScheme.onSecondary
                        ),
                        shape = RoundedCornerShape(3.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("auto_detect_start_button")
                    ) {
                        Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = strings.autoDetectStartAction,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                // Auto-applied success banner
                if (scanState.statusNote == "auto_applied" && scanState.winner != null) {
                    Surface(
                        shape = RoundedCornerShape(3.dp),
                        color = okAccent.copy(alpha = if (isDark) 0.16f else 0.12f),
                        border = BorderStroke(1.dp, okAccent.copy(alpha = 0.60f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.CheckCircle,
                                contentDescription = null,
                                tint = okAccent,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "${strings.autoDetectAutoAppliedBanner}: ${scanState.winner.displayLabel(lang)} • ${scanState.winner.compactSummary()}",
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.SemiBold,
                                color = okAccent
                            )
                        }
                    }
                }

                // Status messages or live results list
                when {
                    scanState.statusNote == "no_profile" -> {
                        Text(
                            text = strings.autoDetectNoProfile,
                            style = MaterialTheme.typography.bodySmall,
                            color = errAccent
                        )
                    }
                    scanState.results.isEmpty() && !scanState.isScanning -> {
                        Text(
                            text = if (scanState.statusNote == "none_reachable") {
                                strings.autoDetectNoneReachable
                            } else {
                                strings.autoDetectNoResults
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = if (scanState.statusNote == "none_reachable") errAccent else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    else -> {
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 320.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            contentPadding = PaddingValues(vertical = 2.dp)
                        ) {
                            items(scanState.results, key = { it.id }) { probe ->
                                val isWinner = scanState.winner?.id == probe.id && probe.isReachable
                                AutoDetectResultRow(
                                    probe = probe,
                                    isWinner = isWinner,
                                    isDark = isDark,
                                    lang = lang,
                                    strings = strings,
                                    okAccent = okAccent,
                                    errAccent = errAccent,
                                    onApply = { onApplyResult(probe) }
                                )
                            }
                        }
                        if (!scanState.isScanning && scanState.winner == null && scanState.results.isNotEmpty()) {
                            Text(
                                text = strings.autoDetectNoneReachable,
                                style = MaterialTheme.typography.bodySmall,
                                color = errAccent
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AutoDetectResultRow(
    probe: AutoDetectProbeResult,
    isWinner: Boolean,
    isDark: Boolean,
    lang: AppLang,
    strings: AppStrings,
    okAccent: androidx.compose.ui.graphics.Color,
    errAccent: androidx.compose.ui.graphics.Color,
    onApply: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(3.dp),
        color = if (isWinner) {
            okAccent.copy(alpha = if (isDark) 0.15f else 0.10f)
        } else {
            MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.68f)
        },
        border = BorderStroke(
            width = if (isWinner) 1.3.dp else 1.dp,
            color = if (isWinner) okAccent.copy(alpha = 0.72f) else MaterialTheme.colorScheme.outline.copy(alpha = 0.48f)
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("auto_detect_row_${probe.id}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (isWinner) {
                        Icon(
                            imageVector = Icons.Filled.Star,
                            contentDescription = strings.autoDetectWinnerTag,
                            tint = okAccent,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                    Text(
                        text = probe.displayLabel(lang),
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = if (isWinner) FontWeight.Bold else FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        if (probe.isReachable) {
                            PalangStatusPill(
                                text = "${probe.latencyMs}ms",
                                accent = MaterialTheme.colorScheme.secondary,
                                isDark = isDark,
                                mono = true
                            )
                            PalangStatusPill(
                                text = "↓ ${probe.formattedDownload()}",
                                accent = if ((probe.downloadKbps ?: 0L) >= 20L) okAccent else errAccent,
                                isDark = isDark,
                                mono = true
                            )
                            PalangStatusPill(
                                text = "↑ ${probe.formattedUpload()}",
                                accent = if ((probe.uploadKbps ?: 0L) >= 15L) okAccent else errAccent,
                                isDark = isDark,
                                mono = true
                            )
                        } else {
                            PalangStatusPill(
                                text = strings.autoDetectUnreachable,
                                accent = errAccent,
                                isDark = isDark,
                                mono = false
                            )
                        }
                    }
                    if (isWinner) {
                        PalangStatusPill(
                            text = strings.autoDetectWinnerTag,
                            accent = okAccent,
                            isDark = isDark,
                            mono = false
                        )
                    }
                }
            }
            if (probe.isReachable) {
                FilledTonalButton(
                    onClick = onApply,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    shape = RoundedCornerShape(3.dp),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("auto_detect_apply_${probe.id}")
                ) {
                    Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = strings.autoDetectApplyAction,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}
