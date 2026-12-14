package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.Radar
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.example.model.TlsFragmentProbe
import com.example.model.TlsFragmentScanState
import com.example.ui.i18n.AppStrings
import com.example.ui.theme.MonoFont
import com.example.ui.theme.StatusConnectedDark
import com.example.ui.theme.StatusConnectedLight
import com.example.ui.theme.StatusConnectingDark
import com.example.ui.theme.StatusConnectingLight
import com.example.ui.theme.StatusErrorDark
import com.example.ui.theme.StatusErrorLight

@Composable
fun TlsFragmentScannerDialog(
    isDark: Boolean,
    strings: AppStrings,
    scanState: TlsFragmentScanState,
    onStartScan: (autoApplyFastest: Boolean) -> Unit,
    onStopScan: () -> Unit,
    onApplyProbe: (TlsFragmentProbe) -> Unit,
    onDismiss: () -> Unit
) {
    val goodColor = if (isDark) StatusConnectedDark else StatusConnectedLight
    val midColor = if (isDark) StatusConnectingDark else StatusConnectingLight
    val badColor = if (isDark) StatusErrorDark else StatusErrorLight
    var autoApplyFastest by remember { mutableStateOf(true) }

    AlertDialog(
        onDismissRequest = {
            if (scanState.isScanning) onStopScan()
            onDismiss()
        },
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.ContentCut,
                    contentDescription = strings.tlsFragmentScannerTitle,
                    tint = MaterialTheme.colorScheme.secondary
                )
                Text(
                    text = strings.tlsFragmentScannerTitle,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            }
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = strings.tlsFragmentScannerSubtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                if (scanState.targetHost.isNotBlank()) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = strings.tlsFragmentScannerTargetLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                Text(
                                    text = scanState.targetHost,
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontFamily = MonoFont,
                                        fontWeight = FontWeight.SemiBold
                                    ),
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                }

                // Auto-apply fastest checkbox
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Checkbox(
                        checked = autoApplyFastest,
                        onCheckedChange = { autoApplyFastest = it },
                        enabled = !scanState.isScanning,
                        modifier = Modifier.testTag("tls_fragment_auto_apply_checkbox")
                    )
                    Text(
                        text = strings.tlsFragmentScannerAutoApply,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f)
                    )
                }

                // Start / Stop button
                if (scanState.isScanning) {
                    OutlinedButton(
                        onClick = onStopScan,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("tls_fragment_stop_button"),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Filled.Stop, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("${strings.tlsFragmentScannerStop} (${scanState.testedCount}/${scanState.totalTarget})")
                    }
                } else {
                    Button(
                        onClick = { onStartScan(autoApplyFastest) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("tls_fragment_start_button"),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Filled.Radar, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(strings.tlsFragmentScannerStart)
                    }
                }

                if (scanState.isScanning) {
                    val progress = if (scanState.totalTarget > 0) {
                        (scanState.testedCount.toFloat() / scanState.totalTarget.toFloat()).coerceIn(0f, 1f)
                    } else {
                        0f
                    }
                    LinearProgressIndicator(
                        progress = { progress },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(5.dp)
                            .clip(RoundedCornerShape(3.dp))
                    )
                }

                val autoApplied = scanState.autoApplied
                if (autoApplied != null && !scanState.isScanning) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = goodColor.copy(alpha = 0.14f),
                        border = BorderStroke(1.dp, goodColor.copy(alpha = 0.45f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.CheckCircle,
                                contentDescription = null,
                                tint = goodColor,
                                modifier = Modifier.size(18.dp)
                            )
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = strings.tlsFragmentScannerAutoAppliedBanner,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = goodColor
                                )
                                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                    Text(
                                        text = "${autoApplied.label} (${autoApplied.latencyMs}ms)",
                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont),
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                        }
                    }
                }

                if (scanState.error != null) {
                    Text(
                        text = scanState.error,
                        style = MaterialTheme.typography.bodySmall,
                        color = badColor
                    )
                }

                if (scanState.results.isEmpty() && !scanState.isScanning) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Bolt,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = strings.tlsFragmentScannerNoResults,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                } else if (scanState.results.isNotEmpty()) {
                    val fastest = scanState.results.first()
                    if (!scanState.isScanning && scanState.autoApplied == null) {
                        FilledTonalButton(
                            onClick = { onApplyProbe(fastest) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 44.dp)
                                .testTag("tls_fragment_apply_fastest_button"),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(Icons.Filled.Bolt, contentDescription = null, modifier = Modifier.size(17.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = "${strings.tlsFragmentScannerApplyFastest} (${fastest.latencyMs}ms)",
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 260.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        itemsIndexed(scanState.results, key = { _, item -> item.label }) { index, probe ->
                            val tint = when {
                                probe.latencyMs < 450L -> goodColor
                                probe.latencyMs < 900L -> midColor
                                else -> badColor
                            }
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                border = BorderStroke(
                                    width = if (index == 0) 1.2.dp else 1.dp,
                                    color = if (index == 0) goodColor.copy(alpha = 0.55f) else MaterialTheme.colorScheme.outline.copy(alpha = 0.28f)
                                ),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                            Text(
                                                text = probe.label,
                                                style = MaterialTheme.typography.bodySmall.copy(
                                                    fontFamily = MonoFont,
                                                    fontWeight = FontWeight.Bold
                                                ),
                                                color = MaterialTheme.colorScheme.onSurface
                                            )
                                        }
                                        Surface(
                                            shape = RoundedCornerShape(7.dp),
                                            color = tint.copy(alpha = 0.16f)
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                                            ) {
                                                Box(
                                                    modifier = Modifier
                                                        .size(6.dp)
                                                        .clip(CircleShape)
                                                        .background(tint)
                                                )
                                                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                                    Text(
                                                        text = "${probe.latencyMs}ms",
                                                        style = MaterialTheme.typography.labelSmall.copy(
                                                            fontFamily = MonoFont,
                                                            fontWeight = FontWeight.Bold
                                                        ),
                                                        color = tint
                                                    )
                                                }
                                            }
                                        }
                                    }

                                    FilledTonalButton(
                                        onClick = { onApplyProbe(probe) },
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                        modifier = Modifier
                                            .heightIn(min = 40.dp)
                                            .testTag("tls_fragment_apply_row_$index"),
                                        shape = RoundedCornerShape(10.dp)
                                    ) {
                                        Text(
                                            text = strings.tlsFragmentScannerApplyAction,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    if (scanState.isScanning) onStopScan()
                    onDismiss()
                },
                modifier = Modifier.testTag("tls_fragment_close_button")
            ) {
                Text(strings.closeAction)
            }
        }
    )
}
