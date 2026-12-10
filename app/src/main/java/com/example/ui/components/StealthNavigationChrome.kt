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
 * Couture Luxury Top Header:
 * satin jewel emblem with live status dot, bold PalaNG wordmark, full clear status label,
 * and smoked-glass utility capsule (Language | Color Theme | Light/Dark).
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
        MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.92f)
    } else {
        MaterialTheme.colorScheme.surface.copy(alpha = 0.96f)
    }
    val capsuleBorder = specularBorderBrush(isDark = isDark, outline = MaterialTheme.colorScheme.outline)
    val dividerColor = MaterialTheme.colorScheme.outline.copy(alpha = if (isDark) 0.38f else 0.48f)

    val liveTagText = when (vpnState) {
        is VpnState.Connected -> strings.statusConnected
        is VpnState.Connecting -> strings.statusConnecting
        is VpnState.Error -> strings.statusError
        is VpnState.Disconnected -> strings.brandSubtitle
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        // Brand Lockup + Clear Status Readout
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(11.dp),
            modifier = Modifier.weight(1f)
        ) {
            Box(contentAlignment = Alignment.BottomEnd) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(15.dp))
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
                            shape = RoundedCornerShape(15.dp)
                        )
                        .padding(2.dp)
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.ic_palang_logo_fg),
                        contentDescription = strings.brandTitle,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(13.dp))
                    )
                }

                val dotColor = when (vpnState) {
                    is VpnState.Connected, is VpnState.Connecting, is VpnState.Error -> statusAccent
                    is VpnState.Disconnected -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
                }
                Box(
                    modifier = Modifier
                        .size(12.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.background)
                        .padding(2.dp)
                        .clip(CircleShape)
                        .background(dotColor)
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = strings.brandTitle,
                    style = MaterialTheme.typography.titleLarge.copy(
                        fontFamily = DisplayFont,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 0.4.sp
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
                            .clip(CircleShape)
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

        // Satin-Glass Control Capsule
        Surface(
            shape = RoundedCornerShape(999.dp),
            color = capsuleBg,
            border = BorderStroke(1.dp, capsuleBorder),
            shadowElevation = if (isDark) 6.dp else 2.dp
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.height(46.dp)
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .heightIn(min = 46.dp)
                        .widthIn(min = 46.dp)
                        .clip(RoundedCornerShape(topStart = 999.dp, bottomStart = 999.dp))
                        .clickable(
                            role = Role.Button,
                            onClick = onToggleLang
                        )
                        .padding(horizontal = 12.dp)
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
                        .height(18.dp)
                        .background(dividerColor)
                )

                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(46.dp)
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
                        .height(18.dp)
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
                        .size(46.dp)
                        .clip(RoundedCornerShape(topEnd = 999.dp, bottomEnd = 999.dp))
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
}

private data class DockTabItem(
    val index: Int,
    val label: String,
    val icon: ImageVector,
    val testTag: String
)

/**
 * Couture Frosted Floating 5-Tab Navigation Bar:
 * Every destination clearly shows its icon AND full readable label (never hidden, never truncated),
 * with a luminous satin-accent pill illuminating the active destination.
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
        MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.96f)
    } else {
        MaterialTheme.colorScheme.surface.copy(alpha = 0.98f)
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
            .padding(horizontal = 12.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = dockBg,
            border = BorderStroke(1.dp, dockBorder),
            shadowElevation = if (isDark) 16.dp else 9.dp,
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 560.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                tabs.forEach { tab ->
                    val selected = selectedTab == tab.index
                    val pillBg by animateColorAsState(
                        targetValue = if (selected) {
                            MaterialTheme.colorScheme.secondary.copy(alpha = if (isDark) 0.20f else 0.14f)
                        } else {
                            Color.Transparent
                        },
                        animationSpec = tween(220),
                        label = "dock_pill_${tab.index}"
                    )
                    val contentColor by animateColorAsState(
                        targetValue = if (selected) {
                            MaterialTheme.colorScheme.secondary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        animationSpec = tween(220),
                        label = "dock_fg_${tab.index}"
                    )

                    val interactionSource = remember { MutableInteractionSource() }
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 54.dp)
                            .clip(RoundedCornerShape(20.dp))
                            .background(pillBg)
                            .clickable(
                                interactionSource = interactionSource,
                                indication = ripple(bounded = true),
                                role = Role.Tab,
                                onClick = { onSelectTab(tab.index) }
                            )
                            .padding(horizontal = 2.dp, vertical = 6.dp)
                            .testTag(tab.testTag)
                    ) {
                        Icon(
                            imageVector = tab.icon,
                            contentDescription = tab.label,
                            tint = contentColor,
                            modifier = Modifier.size(21.dp)
                        )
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
                            softWrap = true
                        )
                    }
                }
            }
        }
    }
}
