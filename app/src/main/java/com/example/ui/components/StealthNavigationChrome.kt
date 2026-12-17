package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.BrightnessAuto
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.model.AppLang
import com.example.model.ThemePref
import com.example.model.VpnState
import com.example.ui.i18n.AppStrings
import com.example.ui.theme.BodyFont
import com.example.ui.theme.DisplayFont
import com.example.ui.theme.specularBorderBrush

/**
 * PALANG MONOLITH Architectural Top Bar:
 * crisp square logo block with square LED indicator, bold wordmark,
 * and a rectangular segmented utility bar (Language | Color Theme | Light/Dark).
 */
@Composable
fun StealthTopHeader(
    isDark: Boolean,
    lang: AppLang,
    themePref: ThemePref,
    vpnState: VpnState,
    statusAccent: Color,
    strings: AppStrings,
    onToggleLang: () -> Unit,
    onOpenColorTheme: () -> Unit,
    onCycleTheme: () -> Unit
) {
    val barBg = if (isDark) {
        MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.96f)
    } else {
        MaterialTheme.colorScheme.surface.copy(alpha = 0.99f)
    }
    val barBorder = specularBorderBrush(isDark = isDark, outline = MaterialTheme.colorScheme.outline)
    val dividerColor = MaterialTheme.colorScheme.outline.copy(alpha = if (isDark) 0.58f else 0.72f)

    val liveTagText = when (vpnState) {
        is VpnState.Connected -> strings.statusConnected
        is VpnState.Connecting -> strings.statusConnecting
        is VpnState.Error -> strings.statusError
        is VpnState.Disconnected -> strings.brandSubtitle
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                if (isDark) MaterialTheme.colorScheme.surface.copy(alpha = 0.88f)
                else MaterialTheme.colorScheme.surface.copy(alpha = 0.94f)
            )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            // Square Brand Emblem + Status Readout
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.weight(1f)
            ) {
                Box(contentAlignment = Alignment.BottomEnd) {
                    val logoShape = RoundedCornerShape(3.dp)
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(logoShape)
                            .background(
                                if (isDark) MaterialTheme.colorScheme.surfaceContainerHigh
                                else MaterialTheme.colorScheme.surface
                            )
                            .border(
                                width = 1.25.dp,
                                brush = specularBorderBrush(
                                    isDark = isDark,
                                    outline = MaterialTheme.colorScheme.outline,
                                    accent = if (vpnState is VpnState.Connected) statusAccent else MaterialTheme.colorScheme.secondary
                                ),
                                shape = logoShape
                            )
                            .padding(2.dp)
                    ) {
                        Image(
                            painter = painterResource(id = R.drawable.ic_palang_logo_fg),
                            contentDescription = strings.brandTitle,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(40.dp)
                                .clip(RoundedCornerShape(2.dp))
                        )
                    }

                    val ledColor = when (vpnState) {
                        is VpnState.Connected, is VpnState.Connecting, is VpnState.Error -> statusAccent
                        is VpnState.Disconnected -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
                    }
                    Box(
                        modifier = Modifier
                            .size(11.dp)
                            .clip(RoundedCornerShape(1.dp))
                            .background(MaterialTheme.colorScheme.background)
                            .padding(2.dp)
                            .clip(RoundedCornerShape(1.dp))
                            .background(ledColor)
                    )
                }

                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = strings.brandTitle,
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontFamily = DisplayFont,
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = 0.6.sp
                        ),
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(RoundedCornerShape(1.dp))
                                .background(
                                    if (vpnState is VpnState.Disconnected) MaterialTheme.colorScheme.secondary
                                    else statusAccent
                                )
                        )
                        Text(
                            text = liveTagText,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = if (vpnState is VpnState.Disconnected) DisplayFont else BodyFont,
                                letterSpacing = if (vpnState is VpnState.Disconnected) 2.0.sp else 0.sp,
                                fontWeight = FontWeight.Bold,
                                fontSize = 11.sp
                            ),
                            color = if (vpnState is VpnState.Disconnected) {
                                MaterialTheme.colorScheme.secondary
                            } else {
                                statusAccent
                            }
                        )
                    }
                }
            }

            Spacer(Modifier.width(8.dp))

            // Crisp Rectangular Utility Bar (48.dp touch targets, sharp vertical rules)
            Surface(
                shape = RoundedCornerShape(3.dp),
                color = barBg,
                border = BorderStroke(1.dp, barBorder),
                shadowElevation = if (isDark) 2.dp else 1.dp
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.height(48.dp)
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .widthIn(min = 48.dp)
                            .clickable(
                                role = Role.Button,
                                onClick = onToggleLang
                            )
                            .padding(horizontal = 10.dp)
                            .testTag("toggle_lang_button")
                    ) {
                        Text(
                            text = if (lang == AppLang.FA) "EN" else "فا",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }

                    Box(
                        modifier = Modifier
                            .width(1.dp)
                            .height(24.dp)
                            .background(dividerColor)
                    )

                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(48.dp)
                            .clickable(
                                role = Role.Button,
                                onClick = onOpenColorTheme
                            )
                            .testTag("open_color_theme_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Palette,
                            contentDescription = strings.colorThemeButtonDesc,
                            tint = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.size(19.dp)
                        )
                    }

                    Box(
                        modifier = Modifier
                            .width(1.dp)
                            .height(24.dp)
                            .background(dividerColor)
                    )

                    val (themeIcon, themeDesc) = when (themePref) {
                        ThemePref.SYSTEM -> Icons.Filled.BrightnessAuto to strings.themeSystemDesc
                        ThemePref.DARK -> Icons.Filled.DarkMode to strings.themeDarkDesc
                        ThemePref.LIGHT -> Icons.Filled.LightMode to strings.themeLightDesc
                    }
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(48.dp)
                            .clickable(
                                role = Role.Button,
                                onClick = onCycleTheme
                            )
                            .testTag("toggle_theme_button")
                    ) {
                        Icon(
                            imageVector = themeIcon,
                            contentDescription = themeDesc,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                }
            }
        }

        // Sharp architectural hairline divider under top header
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(MaterialTheme.colorScheme.outline.copy(alpha = if (isDark) 0.55f else 0.70f))
        )
    }
}

private data class DockTabItem(
    val index: Int,
    val label: String,
    val icon: ImageVector,
    val testTag: String
)

/**
 * PALANG MONOLITH Full-Width Crisp Rectangular Bottom Navigation Bar:
 * Zero rounded capsule corners — anchored edge-to-edge with safe WindowInsets.navigationBars,
 * a sharp 1.dp architectural top rule, and a 3.dp top rectangular accent stripe per active tab.
 */
@Composable
fun FloatingCapsuleDock(
    isDark: Boolean,
    selectedTab: Int,
    strings: AppStrings,
    onSelectTab: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val tabs = remember(strings) {
        listOf(
            DockTabItem(0, strings.navHome, Icons.Filled.PowerSettingsNew, "nav_home"),
            DockTabItem(1, strings.navConfigs, Icons.Filled.Tune, "nav_configs"),
            DockTabItem(2, strings.navSignup, Icons.Filled.CloudUpload, "nav_signup"),
            DockTabItem(3, strings.navSettings, Icons.Filled.Settings, "nav_settings"),
            DockTabItem(4, strings.navGuide, Icons.AutoMirrored.Filled.MenuBook, "nav_guide")
        )
    }

    val barBg = if (isDark) {
        MaterialTheme.colorScheme.surface.copy(alpha = 0.98f)
    } else {
        MaterialTheme.colorScheme.surface.copy(alpha = 0.99f)
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(0.dp),
        color = barBg,
        shadowElevation = if (isDark) 8.dp else 4.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.navigationBars)
        ) {
            // Crisp architectural top rule
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(MaterialTheme.colorScheme.outline.copy(alpha = if (isDark) 0.72f else 0.85f))
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 640.dp)
                    .align(Alignment.CenterHorizontally)
                    .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                tabs.forEach { tab ->
                    val selected = selectedTab == tab.index
                    val blockBg by animateColorAsState(
                        targetValue = if (selected) {
                            MaterialTheme.colorScheme.secondary.copy(alpha = if (isDark) 0.14f else 0.10f)
                        } else {
                            Color.Transparent
                        },
                        animationSpec = tween(180),
                        label = "dock_block_${tab.index}"
                    )
                    val contentColor by animateColorAsState(
                        targetValue = if (selected) {
                            MaterialTheme.colorScheme.secondary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        animationSpec = tween(180),
                        label = "dock_fg_${tab.index}"
                    )

                    val interactionSource = remember { MutableInteractionSource() }
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 58.dp)
                            .background(blockBg)
                            .clickable(
                                interactionSource = interactionSource,
                                indication = ripple(bounded = true),
                                role = Role.Tab,
                                onClick = { onSelectTab(tab.index) }
                            )
                            .testTag(tab.testTag)
                    ) {
                        // Crisp 3.dp rectangular top indicator stripe
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(3.dp)
                                .background(
                                    if (selected) MaterialTheme.colorScheme.secondary else Color.Transparent
                                )
                        )
                        Spacer(Modifier.height(6.dp))
                        Icon(
                            imageVector = tab.icon,
                            contentDescription = tab.label,
                            tint = contentColor,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(Modifier.height(3.dp))
                        Text(
                            text = tab.label,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = BodyFont,
                                fontSize = 11.sp,
                                lineHeight = 14.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                            ),
                            color = contentColor,
                            textAlign = TextAlign.Center,
                            softWrap = true,
                            modifier = Modifier.padding(horizontal = 2.dp, vertical = 2.dp)
                        )
                        Spacer(Modifier.height(4.dp))
                    }
                }
            }
        }
    }
}
