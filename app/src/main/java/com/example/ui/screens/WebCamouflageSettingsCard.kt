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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AltRoute
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Autorenew
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Http
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Radar
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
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
import com.example.model.AppLang
import com.example.model.AutoDetectProbeResult
import com.example.model.AutoDetectScanState
import com.example.model.WebCamouflageConfig
import com.example.model.WebCamouflageLevel
import com.example.ui.components.AutoDetectResultRow
import com.example.ui.components.PalangHairlineDivider
import com.example.ui.components.PalangIconBadge
import com.example.ui.components.PalangPanel
import com.example.ui.components.PalangToggleRow
import com.example.ui.i18n.AppStrings
import com.example.ui.theme.MonoFont
import com.example.ui.theme.StatusConnectedDark
import com.example.ui.theme.StatusConnectedLight
import com.example.ui.theme.StatusErrorDark
import com.example.ui.theme.StatusErrorLight

@Composable
internal fun WebCamouflageSettingsCard(
    isDark: Boolean,
    lang: AppLang,
    strings: AppStrings,
    webCamouflage: WebCamouflageConfig,
    autoDetectScanState: AutoDetectScanState,
    onToggleEnabled: (Boolean) -> Unit,
    onSave: (WebCamouflageConfig) -> Unit,
    onStartAutoDetect: () -> Unit,
    onStopAutoDetect: () -> Unit,
    onApplyAutoDetectResult: (AutoDetectProbeResult) -> Unit
) {
    var draftLevel by remember(webCamouflage.level) { mutableStateOf(webCamouflage.level) }
    var draftSpeedtestTls by remember(webCamouflage.speedtestTlsMimic) { mutableStateOf(webCamouflage.speedtestTlsMimic) }
    var draftCaseSni by remember(webCamouflage.caseMutatedSni) { mutableStateOf(webCamouflage.caseMutatedSni) }
    var draftDirectFronting by remember(webCamouflage.enableDirectFronting) { mutableStateOf(webCamouflage.enableDirectFronting) }
    var draftFrontingSni by remember(webCamouflage.frontingSni) { mutableStateOf(webCamouflage.frontingSni) }
    var draftMultiPortHop by remember(webCamouflage.cfMultiPortHop) { mutableStateOf(webCamouflage.cfMultiPortHop) }
    var draftNovaH2Stream by remember(webCamouflage.novaHttp2Stream) { mutableStateOf(webCamouflage.novaHttp2Stream) }
    var draftHybridDesync by remember(webCamouflage.hybridTcpDesync) { mutableStateOf(webCamouflage.hybridTcpDesync) }
    var draftTrojanPrelude by remember(webCamouflage.sameSocketWebPrelude) { mutableStateOf(webCamouflage.sameSocketWebPrelude) }
    var draftGhostMorph by remember(webCamouflage.ghostTlsMorphing) { mutableStateOf(webCamouflage.ghostTlsMorphing) }
    var draftZapretByte1 by remember(webCamouflage.zapretByte1Split) { mutableStateOf(webCamouflage.zapretByte1Split) }
    var draftHedgedRace by remember(webCamouflage.hedgedRace) { mutableStateOf(webCamouflage.hedgedRace) }
    var draftSubnetDiv by remember(webCamouflage.subnetDiversity) { mutableStateOf(webCamouflage.subnetDiversity) }
    var draftHydraStriping by remember(webCamouflage.hydraEdgeStriping) { mutableStateOf(webCamouflage.hydraEdgeStriping) }
    var draftMssUploadShield by remember(webCamouflage.mssUploadShield) { mutableStateOf(webCamouflage.mssUploadShield) }
    var draftIpv6Escape by remember(webCamouflage.ipv6Escape) { mutableStateOf(webCamouflage.ipv6Escape) }
    var draftSniSplit by remember(webCamouflage.sniSurgicalSplit) { mutableStateOf(webCamouflage.sniSurgicalSplit) }
    var draftForceSni by remember(webCamouflage.forceSniSplit) { mutableStateOf(webCamouflage.forceSniSplit) }
    var draftQuarantine by remember(webCamouflage.adaptiveIpQuarantine) { mutableStateOf(webCamouflage.adaptiveIpQuarantine) }
    var draftCoverTraffic by remember(webCamouflage.sendCoverTraffic) { mutableStateOf(webCamouflage.sendCoverTraffic) }
    var draftShapePackets by remember(webCamouflage.shapePackets) { mutableStateOf(webCamouflage.shapePackets) }
    var draftRecyclePool by remember(webCamouflage.recycleIdlePool) { mutableStateOf(webCamouflage.recycleIdlePool) }
    var draftCoverPath by remember(webCamouflage.customCoverPath) { mutableStateOf(webCamouflage.customCoverPath) }
    var showAdvancedEngine by remember { mutableStateOf(false) }

    val okAccent = if (isDark) StatusConnectedDark else StatusConnectedLight
    val errAccent = if (isDark) StatusErrorDark else StatusErrorLight

    val previewConfig = WebCamouflageConfig(
        enabled = webCamouflage.enabled,
        level = draftLevel,
        sendCoverTraffic = draftCoverTraffic,
        shapePackets = draftShapePackets,
        recycleIdlePool = draftRecyclePool,
        customCoverPath = draftCoverPath,
        sniSurgicalSplit = draftSniSplit,
        hedgedRace = draftHedgedRace,
        subnetDiversity = draftSubnetDiv,
        ipv6Escape = draftIpv6Escape,
        adaptiveIpQuarantine = draftQuarantine,
        forceSniSplit = draftForceSni,
        hydraEdgeStriping = draftHydraStriping,
        mssUploadShield = draftMssUploadShield,
        sameSocketWebPrelude = draftTrojanPrelude,
        ghostTlsMorphing = draftGhostMorph,
        zapretByte1Split = draftZapretByte1,
        cfMultiPortHop = draftMultiPortHop,
        novaHttp2Stream = draftNovaH2Stream,
        hybridTcpDesync = draftHybridDesync,
        speedtestTlsMimic = draftSpeedtestTls,
        caseMutatedSni = draftCaseSni,
        enableDirectFronting = draftDirectFronting,
        frontingSni = draftFrontingSni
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
                        icon = when {
                            webCamouflage.enabled && draftLevel == WebCamouflageLevel.AUTO -> Icons.Filled.AutoAwesome
                            webCamouflage.enabled && draftLevel == WebCamouflageLevel.WARFARE -> Icons.Filled.LocalFireDepartment
                            else -> Icons.Filled.Shield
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
                shape = RoundedCornerShape(3.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.78f),
                border = BorderStroke(
                    width = 1.dp,
                    color = if (webCamouflage.enabled) {
                        MaterialTheme.colorScheme.secondary.copy(alpha = 0.55f)
                    } else {
                        MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)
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

            // Always-available 1-Tap Real-Ping Auto-Detect Runner inside Settings
            Surface(
                shape = RoundedCornerShape(3.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = if (isDark) 0.56f else 0.72f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.48f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.AutoAwesome,
                            contentDescription = strings.autoDetectTitle,
                            tint = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = strings.autoDetectTitle,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }

                    if (autoDetectScanState.isScanning) {
                        OutlinedButton(
                            onClick = onStopAutoDetect,
                            shape = RoundedCornerShape(3.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("settings_auto_detect_stop")
                        ) {
                            Icon(Icons.Filled.Stop, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "${strings.autoDetectStopAction} (${autoDetectScanState.completed}/${autoDetectScanState.total})",
                                fontWeight = FontWeight.Bold
                            )
                        }
                        LinearProgressIndicator(
                            progress = {
                                if (autoDetectScanState.total > 0) {
                                    (autoDetectScanState.completed.toFloat() / autoDetectScanState.total.toFloat()).coerceIn(0f, 1f)
                                } else 0f
                            },
                            color = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(5.dp)
                        )
                    } else {
                        FilledTonalButton(
                            onClick = onStartAutoDetect,
                            shape = RoundedCornerShape(3.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("settings_auto_detect_start")
                        ) {
                            Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = strings.autoDetectStartAction,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    if (autoDetectScanState.results.isNotEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            autoDetectScanState.results.forEach { probe ->
                                val isWinner = autoDetectScanState.winner?.id == probe.id && probe.isReachable
                                AutoDetectResultRow(
                                    probe = probe,
                                    isWinner = isWinner,
                                    isDark = isDark,
                                    lang = lang,
                                    strings = strings,
                                    okAccent = okAccent,
                                    errAccent = errAccent,
                                    onApply = { onApplyAutoDetectResult(probe) }
                                )
                            }
                        }
                    } else if (autoDetectScanState.statusNote == "no_profile") {
                        Text(
                            text = strings.autoDetectNoProfile,
                            style = MaterialTheme.typography.bodySmall,
                            color = errAccent
                        )
                    } else if (autoDetectScanState.statusNote == "none_reachable") {
                        Text(
                            text = strings.autoDetectNoneReachable,
                            style = MaterialTheme.typography.bodySmall,
                            color = errAccent
                        )
                    }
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

                    // Highlighted full-width AUTO chip + 2x2 manual preset grid
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        WarfareLevelChip(
                            label = strings.settingsWebCamoLevelAuto,
                            icon = Icons.Filled.AutoAwesome,
                            selected = draftLevel == WebCamouflageLevel.AUTO,
                            isDark = isDark,
                            testTag = "web_camo_level_auto",
                            onClick = { draftLevel = WebCamouflageLevel.AUTO },
                            modifier = Modifier.fillMaxWidth()
                        )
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
                        icon = Icons.Filled.Security,
                        iconTint = MaterialTheme.colorScheme.secondary,
                        title = strings.settingsWebCamoSpeedtestTlsTitle,
                        subtitle = strings.settingsWebCamoSpeedtestTlsSubtitle,
                        checked = draftSpeedtestTls,
                        isDark = isDark,
                        onCheckedChange = { draftSpeedtestTls = it },
                        switchTestTag = "web_camo_speedtest_tls_switch"
                    )

                    PalangHairlineDivider(isDark = isDark)

                    PalangToggleRow(
                        icon = Icons.Filled.Tune,
                        iconTint = MaterialTheme.colorScheme.secondary,
                        title = strings.settingsWebCamoCaseSniTitle,
                        subtitle = strings.settingsWebCamoCaseSniSubtitle,
                        checked = draftCaseSni,
                        isDark = isDark,
                        onCheckedChange = { draftCaseSni = it },
                        switchTestTag = "web_camo_case_sni_switch"
                    )

                    PalangHairlineDivider(isDark = isDark)

                    PalangToggleRow(
                        icon = Icons.Filled.Public,
                        iconTint = MaterialTheme.colorScheme.secondary,
                        title = strings.settingsWebCamoFrontingTitle,
                        subtitle = strings.settingsWebCamoFrontingSubtitle,
                        checked = draftDirectFronting,
                        isDark = isDark,
                        onCheckedChange = { draftDirectFronting = it },
                        switchTestTag = "web_camo_fronting_switch"
                    )

                    if (draftDirectFronting || draftSpeedtestTls) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            val activeDecoy = draftFrontingSni.trim().ifEmpty { WebCamouflageConfig.DEFAULT_DECOY_SNI }
                            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    WebCamouflageConfig.PRESET_DECOY_SNIS.forEachIndexed { idx, presetHost ->
                                        val isPicked = activeDecoy.equals(presetHost, ignoreCase = true)
                                        Surface(
                                            shape = RoundedCornerShape(3.dp),
                                            color = if (isPicked) {
                                                MaterialTheme.colorScheme.secondaryContainer.copy(alpha = if (isDark) 0.72f else 0.90f)
                                            } else {
                                                MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.65f)
                                            },
                                            border = BorderStroke(
                                                width = if (isPicked) 1.4.dp else 1.dp,
                                                color = if (isPicked) {
                                                    MaterialTheme.colorScheme.secondary
                                                } else {
                                                    MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)
                                                }
                                            ),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .heightIn(min = 48.dp)
                                                .clickable { draftFrontingSni = presetHost }
                                                .testTag("web_camo_fronting_preset_$idx")
                                        ) {
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.SpaceBetween
                                            ) {
                                                Text(
                                                    text = presetHost,
                                                    style = MaterialTheme.typography.labelLarge.copy(
                                                        fontFamily = MonoFont,
                                                        fontWeight = if (isPicked) FontWeight.Bold else FontWeight.Medium
                                                    ),
                                                    color = if (isPicked) {
                                                        MaterialTheme.colorScheme.onSecondaryContainer
                                                    } else {
                                                        MaterialTheme.colorScheme.onSurface
                                                    }
                                                )
                                                if (isPicked) {
                                                    Icon(
                                                        imageVector = Icons.Filled.Check,
                                                        contentDescription = null,
                                                        tint = MaterialTheme.colorScheme.secondary,
                                                        modifier = Modifier.size(18.dp)
                                                    )
                                                }
                                            }
                                        }
                                    }
                                    OutlinedTextField(
                                        value = draftFrontingSni,
                                        onValueChange = { raw ->
                                            draftFrontingSni = raw.replace("\n", "").replace("\r", "").replace(" ", "").take(96)
                                        },
                                        label = { Text(strings.settingsWebCamoFrontingSniLabel) },
                                        placeholder = { Text(strings.settingsWebCamoFrontingSniHint) },
                                        singleLine = true,
                                        shape = RoundedCornerShape(3.dp),
                                        keyboardOptions = KeyboardOptions(
                                            keyboardType = KeyboardType.Uri,
                                            imeAction = ImeAction.Done
                                        ),
                                        textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = MonoFont),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("web_camo_fronting_sni_input")
                                    )
                                }
                            }
                        }
                    }

                    PalangHairlineDivider(isDark = isDark)

                    // Collapsible Advanced Engine Parameters drawer (keeps Settings clean & focused)
                    Surface(
                        shape = RoundedCornerShape(3.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = if (isDark) 0.52f else 0.78f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 52.dp)
                            .clickable { showAdvancedEngine = !showAdvancedEngine }
                            .testTag("web_camo_advanced_toggle")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Text(
                                    text = strings.settingsAdvancedEngineTitle,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = strings.settingsAdvancedEngineSubtitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            Icon(
                                imageVector = if (showAdvancedEngine) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                                contentDescription = strings.settingsAdvancedEngineTitle,
                                tint = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }

                    AnimatedVisibility(
                        visible = showAdvancedEngine,
                        enter = fadeIn() + expandVertically(),
                        exit = fadeOut() + shrinkVertically()
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            PalangToggleRow(
                                icon = Icons.Filled.AltRoute,
                        iconTint = MaterialTheme.colorScheme.secondary,
                        title = strings.settingsWebCamoMultiPortTitle,
                        subtitle = strings.settingsWebCamoMultiPortSubtitle,
                        checked = draftMultiPortHop,
                        isDark = isDark,
                        onCheckedChange = { draftMultiPortHop = it },
                        switchTestTag = "web_camo_multi_port_switch"
                    )

                    PalangHairlineDivider(isDark = isDark)

                    PalangToggleRow(
                        icon = Icons.Filled.Bolt,
                        iconTint = MaterialTheme.colorScheme.secondary,
                        title = strings.settingsWebCamoH2StreamTitle,
                        subtitle = strings.settingsWebCamoH2StreamSubtitle,
                        checked = draftNovaH2Stream,
                        isDark = isDark,
                        onCheckedChange = { draftNovaH2Stream = it },
                        switchTestTag = "web_camo_h2_stream_switch"
                    )

                    PalangHairlineDivider(isDark = isDark)

                    PalangToggleRow(
                        icon = Icons.Filled.ContentCut,
                        iconTint = MaterialTheme.colorScheme.secondary,
                        title = strings.settingsWebCamoHybridDesyncTitle,
                        subtitle = strings.settingsWebCamoHybridDesyncSubtitle,
                        checked = draftHybridDesync,
                        isDark = isDark,
                        onCheckedChange = { draftHybridDesync = it },
                        switchTestTag = "web_camo_hybrid_desync_switch"
                    )

                    PalangHairlineDivider(isDark = isDark)

                    PalangToggleRow(
                        icon = Icons.Filled.Http,
                        iconTint = MaterialTheme.colorScheme.secondary,
                        title = strings.settingsWebCamoTrojanPreludeTitle,
                        subtitle = strings.settingsWebCamoTrojanPreludeSubtitle,
                        checked = draftTrojanPrelude,
                        isDark = isDark,
                        onCheckedChange = { draftTrojanPrelude = it },
                        switchTestTag = "web_camo_trojan_prelude_switch"
                    )

                    PalangHairlineDivider(isDark = isDark)

                    PalangToggleRow(
                        icon = Icons.Filled.AutoAwesome,
                        iconTint = MaterialTheme.colorScheme.secondary,
                        title = strings.settingsWebCamoGhostMorphTitle,
                        subtitle = strings.settingsWebCamoGhostMorphSubtitle,
                        checked = draftGhostMorph,
                        isDark = isDark,
                        onCheckedChange = { draftGhostMorph = it },
                        switchTestTag = "web_camo_ghost_morph_switch"
                    )

                    PalangHairlineDivider(isDark = isDark)

                    PalangToggleRow(
                        icon = Icons.Filled.AltRoute,
                        iconTint = MaterialTheme.colorScheme.secondary,
                        title = strings.settingsWebCamoHedgedRaceTitle,
                        subtitle = strings.settingsWebCamoHedgedRaceSubtitle,
                        checked = draftHedgedRace,
                        isDark = isDark,
                        onCheckedChange = { draftHedgedRace = it },
                        switchTestTag = "web_camo_hedged_race_switch"
                    )

                    PalangHairlineDivider(isDark = isDark)

                    PalangToggleRow(
                        icon = Icons.Filled.Hub,
                        iconTint = MaterialTheme.colorScheme.secondary,
                        title = strings.settingsWebCamoSubnetDivTitle,
                        subtitle = strings.settingsWebCamoSubnetDivSubtitle,
                        checked = draftSubnetDiv,
                        isDark = isDark,
                        onCheckedChange = { draftSubnetDiv = it },
                        switchTestTag = "web_camo_subnet_div_switch"
                    )

                    PalangHairlineDivider(isDark = isDark)

                    PalangToggleRow(
                        icon = Icons.Filled.Layers,
                        iconTint = MaterialTheme.colorScheme.secondary,
                        title = strings.settingsWebCamoHydraTitle,
                        subtitle = strings.settingsWebCamoHydraSubtitle,
                        checked = draftHydraStriping,
                        isDark = isDark,
                        onCheckedChange = { draftHydraStriping = it },
                        switchTestTag = "web_camo_hydra_switch"
                    )

                    PalangHairlineDivider(isDark = isDark)

                    PalangToggleRow(
                        icon = Icons.Filled.Upload,
                        iconTint = MaterialTheme.colorScheme.secondary,
                        title = strings.settingsWebCamoMssUploadTitle,
                        subtitle = strings.settingsWebCamoMssUploadSubtitle,
                        checked = draftMssUploadShield,
                        isDark = isDark,
                        onCheckedChange = { draftMssUploadShield = it },
                        switchTestTag = "web_camo_mss_upload_switch"
                    )

                    PalangHairlineDivider(isDark = isDark)

                    PalangToggleRow(
                        icon = Icons.Filled.Public,
                        iconTint = MaterialTheme.colorScheme.secondary,
                        title = strings.settingsWebCamoIpv6EscapeTitle,
                        subtitle = strings.settingsWebCamoIpv6EscapeSubtitle,
                        checked = draftIpv6Escape,
                        isDark = isDark,
                        onCheckedChange = { draftIpv6Escape = it },
                        switchTestTag = "web_camo_ipv6_escape_switch"
                    )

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

                    if (draftSniSplit) {
                        PalangHairlineDivider(isDark = isDark)

                        PalangToggleRow(
                            icon = Icons.Filled.Security,
                            iconTint = MaterialTheme.colorScheme.secondary,
                            title = strings.settingsWebCamoForceSniTitle,
                            subtitle = strings.settingsWebCamoForceSniSubtitle,
                            checked = draftForceSni,
                            isDark = isDark,
                            onCheckedChange = { draftForceSni = it },
                            switchTestTag = "web_camo_force_sni_switch"
                        )

                        PalangHairlineDivider(isDark = isDark)

                        PalangToggleRow(
                            icon = Icons.Filled.Bolt,
                            iconTint = MaterialTheme.colorScheme.secondary,
                            title = strings.settingsWebCamoZapretByte1Title,
                            subtitle = strings.settingsWebCamoZapretByte1Subtitle,
                            checked = draftZapretByte1,
                            isDark = isDark,
                            onCheckedChange = { draftZapretByte1 = it },
                            switchTestTag = "web_camo_zapret_byte1_switch"
                        )
                    }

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
                        icon = Icons.Filled.Autorenew,
                        iconTint = MaterialTheme.colorScheme.secondary,
                        title = strings.settingsWebCamoPoolRecycleTitle,
                        subtitle = strings.settingsWebCamoPoolRecycleSubtitle,
                        checked = draftRecyclePool,
                        isDark = isDark,
                        onCheckedChange = { draftRecyclePool = it },
                        switchTestTag = "web_camo_pool_recycle_switch"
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

                    if (draftCoverTraffic) {
                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                            OutlinedTextField(
                                value = draftCoverPath,
                                onValueChange = { raw ->
                                    draftCoverPath = raw.replace("\n", "").replace("\r", "").take(96)
                                },
                                label = { Text(strings.settingsWebCamoCoverPathLabel) },
                                placeholder = { Text(strings.settingsWebCamoCoverPathHint) },
                                singleLine = true,
                                shape = RoundedCornerShape(3.dp),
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
                    }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                val def = WebCamouflageConfig(enabled = true)
                                draftLevel = def.level
                                draftSpeedtestTls = def.speedtestTlsMimic
                                draftCaseSni = def.caseMutatedSni
                                draftDirectFronting = def.enableDirectFronting
                                draftFrontingSni = def.frontingSni
                                draftMultiPortHop = def.cfMultiPortHop
                                draftNovaH2Stream = def.novaHttp2Stream
                                draftHybridDesync = def.hybridTcpDesync
                                draftTrojanPrelude = def.sameSocketWebPrelude
                                draftGhostMorph = def.ghostTlsMorphing
                                draftZapretByte1 = def.zapretByte1Split
                                draftHedgedRace = def.hedgedRace
                                draftSubnetDiv = def.subnetDiversity
                                draftHydraStriping = def.hydraEdgeStriping
                                draftMssUploadShield = def.mssUploadShield
                                draftIpv6Escape = def.ipv6Escape
                                draftSniSplit = def.sniSurgicalSplit
                                draftForceSni = def.forceSniSplit
                                draftQuarantine = def.adaptiveIpQuarantine
                                draftCoverTraffic = def.sendCoverTraffic
                                draftShapePackets = def.shapePackets
                                draftRecyclePool = def.recycleIdlePool
                                draftCoverPath = def.customCoverPath
                                onSave(def)
                            },
                            shape = RoundedCornerShape(3.dp),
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
                                        hedgedRace = draftHedgedRace,
                                        subnetDiversity = draftSubnetDiv,
                                        ipv6Escape = draftIpv6Escape,
                                        adaptiveIpQuarantine = draftQuarantine,
                                        forceSniSplit = draftForceSni,
                                        hydraEdgeStriping = draftHydraStriping,
                                        mssUploadShield = draftMssUploadShield,
                                        sameSocketWebPrelude = draftTrojanPrelude,
                                        ghostTlsMorphing = draftGhostMorph,
                                        zapretByte1Split = draftZapretByte1,
                                        cfMultiPortHop = draftMultiPortHop,
                                        novaHttp2Stream = draftNovaH2Stream,
                                        hybridTcpDesync = draftHybridDesync,
                                        speedtestTlsMimic = draftSpeedtestTls,
                                        caseMutatedSni = draftCaseSni,
                                        enableDirectFronting = draftDirectFronting,
                                        frontingSni = draftFrontingSni.trim()
                                    )
                                )
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.secondary,
                                contentColor = MaterialTheme.colorScheme.onSecondary
                            ),
                            shape = RoundedCornerShape(3.dp),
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
        shape = RoundedCornerShape(3.dp),
        color = if (selected) {
            MaterialTheme.colorScheme.secondaryContainer.copy(alpha = if (isDark) 0.72f else 0.92f)
        } else {
            MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.65f)
        },
        border = BorderStroke(
            width = if (selected) 1.4.dp else 1.dp,
            color = if (selected) {
                MaterialTheme.colorScheme.secondary
            } else {
                MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)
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
