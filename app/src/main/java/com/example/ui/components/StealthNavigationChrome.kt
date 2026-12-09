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
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.model.AppLang
import com.example.model.ThemePref
import com.example.model.VpnState
import com.example.ui.i18n.AppStrings
import com.example.ui.theme.DisplayFont
import com.example.ui.theme.specularBorderBrush

/**
 * Airy, borderless floating top header that blends seamlessly into the obsidian backdrop,
 * pairing a circular emblem + live status beacon with a single unified smoked-glass control capsule.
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
    val capsuleBg = if (isDark) {
        MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.86f)
    } else {
        MaterialTheme.colorScheme.surface.copy(alpha = 0.92f)
    }
    val capsuleBorder = specularBorderBrush(isDark = isDark, outline = MaterialTheme.colorScheme.outline)
    val dividerColor = MaterialTheme.colorScheme.outline.copy(alpha = if (isDark) 0.35f else 0.45f)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 18.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        // Brand Lockup with Live Status Beacon
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(contentAlignment = Alignment.BottomEnd) {
                Image(
                    painter = painterResource(id = R.drawable.ic_palang_logo_fg),
                    contentDescription = strings.brandTitle,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .border(
                            width = 1.2.dp,
                            brush = specularBorderBrush(
                                isDark = isDark,
                                outline = MaterialTheme.colorScheme.outline,
                                accent = if (vpnState is VpnState.Connected) statusAccent else null
                            ),
                            shape = CircleShape
                        )
                )
                // Live connection beacon dot
                val dotColor = when (vpnState) {
                    is VpnState.Connected, is VpnState.Connecting, is VpnState.Error -> statusAccent
                    is VpnState.Disconnected -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
                }
                Box(
                    modifier = Modifier
                        .size(11.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.background)
                        .padding(2.dp)
                        .clip(CircleShape)
                        .background(dotColor)
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(
                    text = strings.brandTitle,
                    style = MaterialTheme.typography.titleLarge.copy(
                        fontFamily = DisplayFont,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.4.sp
                    ),
                    color = MaterialTheme.colorScheme.onBackground
                )
                Text(
                    text = strings.brandSubtitle,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontFamily = DisplayFont,
                        letterSpacing = 2.8.sp,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 10.sp
                    ),
                    color = MaterialTheme.colorScheme.secondary.copy(alpha = 0.92f)
                )
            }
        }

        // Unified Smoked-Glass Control Capsule (Language | Palette | Mode)
        Surface(
            shape = CircleShape,
            color = capsuleBg,
            border = BorderStroke(1.dp, capsuleBorder),
            shadowElevation = if (isDark) 4.dp else 2.dp
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.height(42.dp)
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .heightIn(min = 42.dp)
                        .clip(CircleShape)
                        .clickable(
                            role = Role.Button,
                            onClick = onToggleLang
                        )
                        .padding(horizontal = 13.dp)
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
                        .height(16.dp)
                        .background(dividerColor)
                )

                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(42.dp)
                        .clip(CircleShape)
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
                        modifier = Modifier.size(18.dp)
                    )
                }

                Box(
                    modifier = Modifier
                        .width(1.dp)
                        .height(16.dp)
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
                        .size(42.dp)
                        .clip(CircleShape)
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
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

private data class DockTabItem(
    val index: Int,
    val label: String,
    val icon: ImageVector,
    val testTag: String
)

/**
 * Floating Smoked-Glass Capsule Dock hovering cleanly above the system navigation bar.
 * Respects WindowInsets.navigationBars and enforces accessible >=48dp touch targets.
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

    val dockBg = if (isDark) {
        MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.94f)
    } else {
        MaterialTheme.colorScheme.surface.copy(alpha = 0.97f)
    }
    val dockBorder = specularBorderBrush(
        isDark = isDark,
        outline = MaterialTheme.colorScheme.outline,
        accent = null
    )

    Box(
        modifier = modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.navigationBars)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = dockBg,
            border = BorderStroke(1.dp, dockBorder),
            shadowElevation = if (isDark) 12.dp else 7.dp,
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 520.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                tabs.forEach { tab ->
                    val selected = selectedTab == tab.index
                    val pillColor by animateColorAsState(
                        targetValue = if (selected) {
                            MaterialTheme.colorScheme.secondaryContainer.copy(alpha = if (isDark) 0.92f else 0.95f)
                        } else {
                            Color.Transparent
                        },
                        animationSpec = tween(220),
                        label = "dock_pill_${tab.index}"
                    )
                    val iconTint by animateColorAsState(
                        targetValue = if (selected) {
                            MaterialTheme.colorScheme.secondary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f)
                        },
                        animationSpec = tween(220),
                        label = "dock_icon_${tab.index}"
                    )
                    val textTint by animateColorAsState(
                        targetValue = if (selected) {
                            MaterialTheme.colorScheme.onSurface
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f)
                        },
                        animationSpec = tween(220),
                        label = "dock_text_${tab.index}"
                    )

                    val interactionSource = remember { MutableInteractionSource() }
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 52.dp)
                            .clip(RoundedCornerShape(22.dp))
                            .background(pillColor)
                            .then(
                                if (selected) {
                                    Modifier.border(
                                        width = 0.8.dp,
                                        color = MaterialTheme.colorScheme.secondary.copy(alpha = 0.35f),
                                        shape = RoundedCornerShape(22.dp)
                                    )
                                } else {
                                    Modifier
                                }
                            )
                            .clickable(
                                interactionSource = interactionSource,
                                indication = ripple(bounded = true),
                                role = Role.Tab,
                                onClick = { onSelectTab(tab.index) }
                            )
                            .padding(horizontal = 4.dp, vertical = 5.dp)
                            .testTag(tab.testTag)
                    ) {
                        Icon(
                            imageVector = tab.icon,
                            contentDescription = tab.label,
                            tint = iconTint,
                            modifier = Modifier.size(if (selected) 21.dp else 19.dp)
                        )
                        Text(
                            text = tab.label,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 10.sp,
                                lineHeight = 13.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                            ),
                            color = textTint,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}
