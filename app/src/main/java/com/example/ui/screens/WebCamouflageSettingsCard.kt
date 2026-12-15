package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.filled.Autorenew
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Http
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.filled.Radar
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.example.model.WebCamouflageConfig
import com.example.model.WebCamouflageLevel
import com.example.ui.components.PalangHairlineDivider
import com.example.ui.components.PalangIconBadge
import com.example.ui.components.PalangPanel
import com.example.ui.components.PalangToggleRow
import com.example.ui.i18n.AppStrings
import com.example.ui.theme.MonoFont

@Composable
internal fun WebCamouflageSettingsCard(
    isDark: Boolean,
    strings: AppStrings,
    webCamouflage: WebCamouflageConfig,
    onToggleEnabled: (Boolean) -> Unit,
    onSave: (WebCamouflageConfig) -> Unit
) {
    var draftLevel by remember(webCamouflage.level) { mutableStateOf(webCamouflage.level) }
    var draftSniSplit by remember(webCamouflage.sniSurgicalSplit) { mutableStateOf(webCamouflage.sniSurgicalSplit) }
    var draftWarmup by remember(webCamouflage.sameSocketWarmup) { mutableStateOf(webCamouflage.sameSocketWarmup) }
    var draftAntiTls2 by remember(webCamouflage.antiTlsInTlsChaff) { mutableStateOf(webCamouflage.antiTlsInTlsChaff) }
    var draftQuarantine by remember(webCamouflage.adaptiveIpQuarantine) { mutableStateOf(webCamouflage.adaptiveIpQuarantine) }
    var draftCoverTraffic by remember(webCamouflage.sendCoverTraffic) { mutableStateOf(webCamouflage.sendCoverTraffic) }
    var draftShapePackets by remember(webCamouflage.shapePackets) { mutableStateOf(webCamouflage.shapePackets) }
    var draftRecyclePool by remember(webCamouflage.recycleIdlePool) { mutableStateOf(webCamouflage.recycleIdlePool) }
    var draftCoverPath by remember(webCamouflage.customCoverPath) { mutableStateOf(webCamouflage.customCoverPath) }

    val previewConfig = WebCamouflageConfig(
        enabled = webCamouflage.enabled,
        level = draftLevel,
        sendCoverTraffic = draftCoverTraffic,
        shapePackets = draftShapePackets,
        recycleIdlePool = draftRecyclePool,
        customCoverPath = draftCoverPath,
        sniSurgicalSplit = draftSniSplit,
        sameSocketWarmup = draftWarmup,
        antiTlsInTlsChaff = draftAntiTls2,
        adaptiveIpQuarantine = draftQuarantine
    )

    PalangPanel(
        isDark = isDark,
        accentBorder = if (webCamouflage.enabled) MaterialTheme.colorScheme.secondary.copy(alpha = 0.70f) else null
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
                        icon = if (draftLevel == WebCamouflageLevel.WARFARE && webCamouflage.enabled) {
                            Icons.Filled.LocalFireDepartment
                        } else {
                            Icons.Filled.Shield
                        },
                        tint = if (webCamouflage.enabled) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant,
                        isDark = isDark,
                        contentDescription = strings.settingsWebCamoTitle
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = strings.settingsWebCamoTitle,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = strings.settingsWebCamoSubtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Spacer(Modifier.width(8.dp))
                Switch(
                    checked = webCamouflage.enabled,
                    onCheckedChange = onToggleEnabled,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = MaterialTheme.colorScheme.onSecondary,
                        checkedTrackColor = MaterialTheme.colorScheme.secondary
                    ),
                    modifier = Modifier.testTag("settings_web_camo_switch")
                )
            }

            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.72f),
                border = BorderStroke(
                    width = 0.8.dp,
                    color = if (webCamouflage.enabled) {
                        MaterialTheme.colorScheme.secondary.copy(alpha = 0.45f)
                    } else {
                        MaterialTheme.colorScheme.outline.copy(alpha = 0.32f)
                    }
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Text(
                        text = previewConfig.summaryBadgeText(),
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontFamily = MonoFont,
                            fontWeight = FontWeight.SemiBold
                        ),
                        color = if (webCamouflage.enabled) {
                            MaterialTheme.colorScheme.secondary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                    )
                }
            }

            AnimatedVisibility(
                visible = webCamouflage.enabled,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically()
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    PalangHairlineDivider(isDark = isDark)

                    Text(
                        text = strings.settingsWebCamoLevelLabel,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    // 2x2 Tactile Preset Grid (generous room, zero truncation)
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            WarfareLevelChip(
                                label = strings.settingsWebCamoLevelLight,
                                icon = Icons.Filled.Bolt,
                                selected = draftLevel == WebCamouflageLevel.LIGHT,
                                isDark = isDark,
                                testTag = "web_camo_level_light",
                                onClick = { draftLevel = WebCamouflageLevel.LIGHT },
                                modifier = Modifier.weight(1f)
                            )
                            WarfareLevelChip(
                                label = strings.settingsWebCamoLevelBalanced,
                                icon = Icons.Filled.Tune,
                                selected = draftLevel == WebCamouflageLevel.BALANCED,
                                isDark = isDark,
                                testTag = "web_camo_level_balanced",
                                onClick = { draftLevel = WebCamouflageLevel.BALANCED },
                                modifier = Modifier.weight(1f)
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            WarfareLevelChip(
                                label = strings.settingsWebCamoLevelStrict,
                                icon = Icons.Filled.Shield,
                                selected = draftLevel == WebCamouflageLevel.STRICT,
                                isDark = isDark,
                                testTag = "web_camo_level_strict",
                                onClick = { draftLevel = WebCamouflageLevel.STRICT },
                                modifier = Modifier.weight(1f)
                            )
                            WarfareLevelChip(
                                label = strings.settingsWebCamoLevelWarfare,
                                icon = Icons.Filled.LocalFireDepartment,
                                selected = draftLevel == WebCamouflageLevel.WARFARE,
                                isDark = isDark,
                                testTag = "web_camo_level_warfare",
                                onClick = { draftLevel = WebCamouflageLevel.WARFARE },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    PalangHairlineDivider(isDark = isDark)

                    PalangToggleRow(
                        icon = Icons.Filled.ContentCut,
                        iconTint = MaterialTheme.colorScheme.secondary,
                        title = strings.settingsWebCamoSniSplitTitle,
                        subtitle = strings.settingsWebCamoSniSplitSubtitle,
                        checked = draftSniSplit,
                        isDark = isDark,
                        onCheckedChange = { draftSniSplit = it },
                        switchTestTag = "web_camo_sni_split_switch"
                    )

                    PalangHairlineDivider(isDark = isDark)

                    PalangToggleRow(
                        icon = Icons.Filled.SwapHoriz,
                        iconTint = MaterialTheme.colorScheme.secondary,
                        title = strings.settingsWebCamoWarmupTitle,
                        subtitle = strings.settingsWebCamoWarmupSubtitle,
                        checked = draftWarmup,
                        isDark = isDark,
                        onCheckedChange = { draftWarmup = it },
                        switchTestTag = "web_camo_warmup_switch"
                    )

                    PalangHairlineDivider(isDark = isDark)

                    PalangToggleRow(
                        icon = Icons.Filled.Security,
                        iconTint = MaterialTheme.colorScheme.secondary,
                        title = strings.settingsWebCamoAntiTlsInTlsTitle,
                        subtitle = strings.settingsWebCamoAntiTlsInTlsSubtitle,
                        checked = draftAntiTls2,
                        isDark = isDark,
                        onCheckedChange = { draftAntiTls2 = it },
                        switchTestTag = "web_camo_anti_tls2_switch"
                    )

                    PalangHairlineDivider(isDark = isDark)

                    PalangToggleRow(
                        icon = Icons.Filled.Radar,
                        iconTint = MaterialTheme.colorScheme.secondary,
                        title = strings.settingsWebCamoIpQuarantineTitle,
                        subtitle = strings.settingsWebCamoIpQuarantineSubtitle,
                        checked = draftQuarantine,
                        isDark = isDark,
                        onCheckedChange = { draftQuarantine = it },
                        switchTestTag = "web_camo_quarantine_switch"
                    )

                    PalangHairlineDivider(isDark = isDark)

                    PalangToggleRow(
                        icon = Icons.Filled.GraphicEq,
                        iconTint = MaterialTheme.colorScheme.secondary,
                        title = strings.settingsWebCamoPacketShapingTitle,
                        subtitle = strings.settingsWebCamoPacketShapingSubtitle,
                        checked = draftShapePackets,
                        isDark = isDark,
                        onCheckedChange = { draftShapePackets = it },
                        switchTestTag = "web_camo_packet_shaping_switch"
                    )

                    PalangHairlineDivider(isDark = isDark)

                    PalangToggleRow(
                        icon = Icons.Filled.Http,
                        iconTint = MaterialTheme.colorScheme.secondary,
                        title = strings.settingsWebCamoCoverTrafficTitle,
                        subtitle = strings.settingsWebCamoCoverTrafficSubtitle,
                        checked = draftCoverTraffic,
                        isDark = isDark,
                        onCheckedChange = { draftCoverTraffic = it },
                        switchTestTag = "web_camo_cover_traffic_switch"
                    )

                    PalangHairlineDivider(isDark = isDark)

                    PalangToggleRow(
                        icon = Icons.Filled.Autorenew,
                        iconTint = MaterialTheme.colorScheme.secondary,
                        title = strings.settingsWebCamoPoolRecycleTitle,
                        subtitle = strings.settingsWebCamoPoolRecycleSubtitle,
                        checked = draftRecyclePool,
                        isDark = isDark,
                        onCheckedChange = { draftRecyclePool = it },
                        switchTestTag = "web_camo_pool_recycle_switch"
                    )

                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        OutlinedTextField(
                            value = draftCoverPath,
                            onValueChange = { raw ->
                                draftCoverPath = raw.replace("\n", "").replace("\r", "").take(96)
                            },
                            label = { Text(strings.settingsWebCamoCoverPathLabel) },
                            placeholder = { Text(strings.settingsWebCamoCoverPathHint) },
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Uri,
                                imeAction = ImeAction.Done
                            ),
                            textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = MonoFont),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("web_camo_cover_path_input")
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                val def = WebCamouflageConfig(enabled = true)
                                draftLevel = def.level
                                draftSniSplit = def.sniSurgicalSplit
                                draftWarmup = def.sameSocketWarmup
                                draftAntiTls2 = def.antiTlsInTlsChaff
                                draftQuarantine = def.adaptiveIpQuarantine
                                draftCoverTraffic = def.sendCoverTraffic
                                draftShapePackets = def.shapePackets
                                draftRecyclePool = def.recycleIdlePool
                                draftCoverPath = def.customCoverPath
                                onSave(def)
                            },
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("web_camo_reset_button")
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
                                onSave(
                                    WebCamouflageConfig(
                                        enabled = true,
                                        level = draftLevel,
                                        sendCoverTraffic = draftCoverTraffic,
                                        shapePackets = draftShapePackets,
                                        recycleIdlePool = draftRecyclePool,
                                        customCoverPath = draftCoverPath.trim(),
                                        sniSurgicalSplit = draftSniSplit,
                                        sameSocketWarmup = draftWarmup,
                                        antiTlsInTlsChaff = draftAntiTls2,
                                        adaptiveIpQuarantine = draftQuarantine
                                    )
                                )
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.secondary,
                                contentColor = MaterialTheme.colorScheme.onSecondary
                            ),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("web_camo_save_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Check,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = strings.settingsWebCamoSaveApply,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun WarfareLevelChip(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    isDark: Boolean,
    testTag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(13.dp),
        color = if (selected) {
            MaterialTheme.colorScheme.secondaryContainer.copy(alpha = if (isDark) 0.72f else 0.92f)
        } else {
            MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.65f)
        },
        border = BorderStroke(
            width = if (selected) 1.3.dp else 0.8.dp,
            color = if (selected) {
                MaterialTheme.colorScheme.secondary
            } else {
                MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
            }
        ),
        modifier = modifier
            .heightIn(min = 48.dp)
            .clickable(onClick = onClick)
            .testTag(testTag)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (selected) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(17.dp)
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                color = if (selected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center
            )
        }
    }
}
