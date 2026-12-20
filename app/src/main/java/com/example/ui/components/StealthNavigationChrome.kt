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
 * Classic rounded PalaNG top header with circular status badge and rounded pill utility bar.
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
        MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.86f)
    } else {
        MaterialTheme.colorScheme.surface.copy(alpha = 0.94f)
    }
    val barBorder = specularBorderBrush(isDark = isDark, outline = MaterialTheme.colorScheme.outline)
    val dividerColor = MaterialTheme.colorScheme.outline.copy(alpha = if (isDark) 0.50f else 0.65f)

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
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        // Rounded Brand Emblem + Live Status
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.weight(1f)
        ) {
            Box(contentAlignment = Alignment.BottomEnd) {
                val logoShape = RoundedCornerShape(14.dp)
                Box(
                    modifier = Modifier
                        .size(46.dp)
                        .clip(logoShape)
                        .background(
                            if (isDark) MaterialTheme.colorScheme.surfaceContainerHigh
                            else MaterialTheme.colorScheme.surface
                        )
                        .border(
                            width = 1.4.dp,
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
                            .size(42.dp)
                            .clip(RoundedCornerShape(12.dp))
                    )
                }

                val ledColor = when (vpnState) {
                    is VpnState.Connected, is VpnState.Connecting, is VpnState.Error -> statusAccent
                    is VpnState.Disconnected -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
                }
                Box(
                    modifier = Modifier
                        .size(13.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.background)
                        .padding(2.dp)
                        .clip(CircleShape)
                        .background(ledColor)
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = strings.brandTitle,
                    style = MaterialTheme.typography.titleLarge.copy(
                        fontFamily = DisplayFont,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 0.5.sp
                    ),
                    color = MaterialTheme.colorScheme.onBackground
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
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
                            letterSpacing = if (vpnState is VpnState.Disconnected) 1.6.sp else 0.sp,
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

        // Rounded Pill Utility Bar (48.dp touch targets)
        Surface(
            shape = RoundedCornerShape(50),
            color = barBg,
            border = BorderStroke(1.dp, barBorder),
            shadowElevation = if (isDark) 4.dp else 2.dp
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
                        .clip(RoundedCornerShape(topStart = 24.dp, bottomStart = 24.dp))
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
                        .height(22.dp)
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
                        .height(22.dp)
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
                        .clip(RoundedCornerShape(topEnd = 24.dp, bottomEnd = 24.dp))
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
 * Classic Floating Rounded Capsule Bottom Navigation Dock.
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
        MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.88f)
    } else {
        MaterialTheme.colorScheme.surface.copy(alpha = 0.95f)
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.navigationBars)
            .padding(horizontal = 12.dp, vertical = 8.dp)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 580.dp),
            shape = RoundedCornerShape(26.dp),
            color = barBg,
            border = BorderStroke(
                1.dp,
                specularBorderBrush(isDark = isDark, outline = MaterialTheme.colorScheme.outline)
            ),
            shadowElevation = if (isDark) 12.dp else 7.dp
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
                            MaterialTheme.colorScheme.secondary.copy(alpha = if (isDark) 0.22f else 0.14f)
                        } else {
                            Color.Transparent
                        },
                        animationSpec = tween(180),
                        label = "dock_pill_${tab.index}"
                    )
                    val pillBorder by animateColorAsState(
                        targetValue = if (selected) {
                            MaterialTheme.colorScheme.secondary.copy(alpha = if (isDark) 0.45f else 0.30f)
                        } else {
                            Color.Transparent
                        },
                        animationSpec = tween(180),
                        label = "dock_border_${tab.index}"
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
                        verticalArrangement = Arrangement.Center,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 54.dp)
                            .clip(RoundedCornerShape(20.dp))
                            .background(pillBg)
                            .border(1.dp, pillBorder, RoundedCornerShape(20.dp))
                            .clickable(
                                interactionSource = interactionSource,
                                indication = ripple(bounded = true),
                                role = Role.Tab,
                                onClick = { onSelectTab(tab.index) }
                            )
                            .padding(horizontal = 4.dp, vertical = 6.dp)
                            .testTag(tab.testTag)
                    ) {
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
                            softWrap = true
                        )
                    }
                }
            }
        }
    }
}
