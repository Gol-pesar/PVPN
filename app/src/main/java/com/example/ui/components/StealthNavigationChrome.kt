package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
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
import com.example.ui.theme.MonoFont
import com.example.ui.theme.specularBorderBrush

/**
 * Editorial floating top header with PalaNG double-bezel emblem, live connection status tag,
 * and smoked-glass unified utility capsule (Language | Color Theme | Light/Dark).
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
        MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.90f)
    } else {
        MaterialTheme.colorScheme.surface.copy(alpha = 0.95f)
    }
    val capsuleBorder = specularBorderBrush(isDark = isDark, outline = MaterialTheme.colorScheme.outline)
    val dividerColor = MaterialTheme.colorScheme.outline.copy(alpha = if (isDark) 0.35f else 0.45f)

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
        // Brand Lockup + Live Telemetry Tag
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(contentAlignment = Alignment.BottomEnd) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(
                            if (isDark) MaterialTheme.colorScheme.surfaceContainerHigh
                            else MaterialTheme.colorScheme.surface
                        )
                        .border(
                            width = 1.2.dp,
                            brush = specularBorderBrush(
                                isDark = isDark,
                                outline = MaterialTheme.colorScheme.outline,
                                accent = if (vpnState is VpnState.Connected) statusAccent else MaterialTheme.colorScheme.secondary
                            ),
                            shape = RoundedCornerShape(14.dp)
                        )
                        .padding(2.dp)
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.ic_palang_logo_fg),
                        contentDescription = strings.brandTitle,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(12.dp))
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
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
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
                            fontFamily = if (vpnState is VpnState.Disconnected) DisplayFont else MonoFont,
                            letterSpacing = if (vpnState is VpnState.Disconnected) 2.2.sp else 0.4.sp,
                            fontWeight = FontWeight.Bold,
                            fontSize = 10.sp
                        ),
                        color = if (vpnState is VpnState.Disconnected) {
                            MaterialTheme.colorScheme.secondary
                        } else {
                            statusAccent
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        // Floating Smoked-Glass Control Capsule
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = capsuleBg,
            border = BorderStroke(1.dp, capsuleBorder),
            shadowElevation = if (isDark) 5.dp else 2.dp
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.height(44.dp)
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .heightIn(min = 44.dp)
                        .widthIn(min = 44.dp)
                        .clip(RoundedCornerShape(topStart = 16.dp, bottomStart = 16.dp))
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
                        .size(44.dp)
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
                        .size(44.dp)
                        .clip(RoundedCornerShape(topEnd = 16.dp, bottomEnd = 16.dp))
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
 * Signature Expanding-Pill Floating Dock.
 * The active destination expands smoothly into a bold accent capsule with icon + label,
 * while inactive destinations stay crisp and minimal with accessible >=48dp touch targets.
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
            .padding(horizontal = 14.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = RoundedCornerShape(30.dp),
            color = dockBg,
            border = BorderStroke(1.dp, dockBorder),
            shadowElevation = if (isDark) 14.dp else 8.dp,
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 520.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 7.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                tabs.forEach { tab ->
                    val selected = selectedTab == tab.index
                    val pillColor by animateColorAsState(
                        targetValue = if (selected) {
                            MaterialTheme.colorScheme.secondary
                        } else {
                            Color.Transparent
                        },
                        animationSpec = tween(220),
                        label = "dock_pill_${tab.index}"
                    )
                    val iconTint by animateColorAsState(
                        targetValue = if (selected) {
                            MaterialTheme.colorScheme.onSecondary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.78f)
                        },
                        animationSpec = tween(220),
                        label = "dock_icon_${tab.index}"
                    )

                    val interactionSource = remember { MutableInteractionSource() }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                        modifier = Modifier
                            .animateContentSize(
                                animationSpec = spring(
                                    dampingRatio = Spring.DampingRatioNoBouncy,
                                    stiffness = Spring.StiffnessMediumLow
                                )
                            )
                            .heightIn(min = 48.dp)
                            .widthIn(min = 48.dp)
                            .clip(RoundedCornerShape(24.dp))
                            .background(pillColor)
                            .clickable(
                                interactionSource = interactionSource,
                                indication = ripple(bounded = true),
                                role = Role.Tab,
                                onClick = { onSelectTab(tab.index) }
                            )
                            .padding(
                                horizontal = if (selected) 16.dp else 12.dp,
                                vertical = 10.dp
                            )
                            .testTag(tab.testTag)
                    ) {
                        Icon(
                            imageVector = tab.icon,
                            contentDescription = tab.label,
                            tint = iconTint,
                            modifier = Modifier.size(21.dp)
                        )
                        AnimatedVisibility(
                            visible = selected,
                            enter = fadeIn(tween(180)) + expandHorizontally(tween(220)),
                            exit = fadeOut(tween(120)) + shrinkHorizontally(tween(180))
                        ) {
                            Text(
                                text = tab.label,
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontWeight = FontWeight.Bold
                                ),
                                color = MaterialTheme.colorScheme.onSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(start = 7.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}
