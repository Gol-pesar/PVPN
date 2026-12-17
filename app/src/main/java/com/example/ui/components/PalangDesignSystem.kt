package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.BodyFont
import com.example.ui.theme.MonoFont
import com.example.ui.theme.specularBorderBrush

/**
 * PALANG MONOLITH Architectural Rectangular Panel:
 * crisp 4.dp corners, sharp hairline rim, and optional flush full-height 4.dp solid accent rail.
 */
@Composable
fun PalangPanel(
    isDark: Boolean,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(4.dp),
    accentBorder: Color? = null,
    accentRailColor: Color? = null,
    containerColor: Color? = null,
    contentPadding: PaddingValues = PaddingValues(16.dp),
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val bg = containerColor ?: if (isDark) {
        MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.96f)
    } else {
        MaterialTheme.colorScheme.surface.copy(alpha = 0.99f)
    }
    val borderBrush = specularBorderBrush(
        isDark = isDark,
        outline = MaterialTheme.colorScheme.outline,
        accent = accentBorder
    )

    val clickMod = if (onClick != null) {
        Modifier.clickable(
            interactionSource = remember { MutableInteractionSource() },
            indication = ripple(bounded = true),
            onClick = onClick
        )
    } else {
        Modifier
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = shape,
        color = bg,
        border = BorderStroke(if (accentBorder != null) 1.4.dp else 1.dp, borderBrush),
        shadowElevation = if (isDark) 2.dp else 1.dp
    ) {
        if (accentRailColor != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Min)
                    .then(clickMod)
            ) {
                Box(
                    modifier = Modifier
                        .width(4.dp)
                        .fillMaxHeight()
                        .background(accentRailColor)
                )
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(contentPadding),
                    content = content
                )
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(clickMod)
                    .padding(contentPadding),
                content = content
            )
        }
    }
}

/**
 * Swiss-industrial numbered section header with a sharp square index block and hairline rule.
 */
@Composable
fun PalangSectionHeader(
    index: String,
    title: String,
    isDark: Boolean,
    modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 2.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Surface(
            shape = RoundedCornerShape(2.dp),
            color = MaterialTheme.colorScheme.secondary,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary)
        ) {
            Text(
                text = index,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontFamily = MonoFont,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 0.8.sp
                ),
                color = MaterialTheme.colorScheme.onSecondary,
                modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp)
            )
        }
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium.copy(
                fontFamily = BodyFont,
                fontWeight = FontWeight.Bold
            ),
            color = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.weight(1f)
        )
        if (trailing != null) {
            trailing()
        }
    }
}

/**
 * Crisp square icon block with sharp 1.dp machined frame.
 */
@Composable
fun PalangIconBadge(
    icon: ImageVector,
    tint: Color,
    isDark: Boolean,
    modifier: Modifier = Modifier,
    size: Dp = 40.dp,
    iconSize: Dp = 20.dp,
    contentDescription: String? = null
) {
    val squareShape = RoundedCornerShape(3.dp)
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(size)
            .clip(squareShape)
            .background(tint.copy(alpha = if (isDark) 0.16f else 0.10f))
            .border(
                width = 1.dp,
                color = tint.copy(alpha = if (isDark) 0.42f else 0.34f),
                shape = squareShape
            )
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = tint,
            modifier = Modifier.size(iconSize)
        )
    }
}

/**
 * Crisp rectangular telemetry tag (square 6.dp LED, zero pills, never truncates).
 */
@Composable
fun PalangStatusPill(
    text: String,
    accent: Color,
    isDark: Boolean,
    modifier: Modifier = Modifier,
    showDot: Boolean = false,
    mono: Boolean = true
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(2.dp),
        color = accent.copy(alpha = if (isDark) 0.15f else 0.11f),
        border = BorderStroke(1.dp, accent.copy(alpha = if (isDark) 0.50f else 0.38f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (showDot) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(RoundedCornerShape(1.dp))
                        .background(accent)
                )
            }
            Text(
                text = text,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontFamily = if (mono) MonoFont else BodyFont,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = if (mono) 0.5.sp else 0.sp
                ),
                color = accent
            )
        }
    }
}

/**
 * Recessed rectangular segmented control item.
 */
data class PalangSegmentItem(
    val id: String,
    val label: String,
    val icon: ImageVector? = null,
    val testTag: String? = null
)

/**
 * Crisp rectangular segmented selector matrix (strict >= 48.dp touch height, never truncates).
 */
@Composable
fun PalangSegmentedBar(
    items: List<PalangSegmentItem>,
    selectedId: String,
    isDark: Boolean,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val trackBg = if (isDark) {
        MaterialTheme.colorScheme.surface.copy(alpha = 0.96f)
    } else {
        MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.90f)
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(3.dp),
        color = trackBg,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = if (isDark) 0.72f else 0.78f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min)
                .padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(3.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            items.forEach { item ->
                val selected = item.id == selectedId
                val blockBg by animateColorAsState(
                    targetValue = if (selected) {
                        MaterialTheme.colorScheme.secondary
                    } else {
                        Color.Transparent
                    },
                    animationSpec = tween(180),
                    label = "seg_bg_${item.id}"
                )
                val fg by animateColorAsState(
                    targetValue = if (selected) {
                        MaterialTheme.colorScheme.onSecondary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    animationSpec = tween(180),
                    label = "seg_fg_${item.id}"
                )

                val tagMod = if (item.testTag != null) Modifier.testTag(item.testTag) else Modifier
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(blockBg)
                        .clickable(
                            role = Role.Tab,
                            onClick = { onSelect(item.id) }
                        )
                        .padding(horizontal = 8.dp, vertical = 8.dp)
                        .then(tagMod),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (item.icon != null) {
                        Icon(
                            imageVector = item.icon,
                            contentDescription = null,
                            tint = fg,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                    }
                    Text(
                        text = item.label,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                        color = fg,
                        textAlign = TextAlign.Center,
                        softWrap = true
                    )
                }
            }
        }
    }
}

/**
 * Unified architectural toggle row with square icon emblem and full readable descriptions.
 */
@Composable
fun PalangToggleRow(
    icon: ImageVector,
    iconTint: Color,
    title: String,
    subtitle: String,
    checked: Boolean,
    isDark: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    switchTestTag: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 60.dp)
            .clickable(enabled = enabled) { onCheckedChange(!checked) }
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        PalangIconBadge(
            icon = icon,
            tint = if (checked) iconTint else MaterialTheme.colorScheme.onSurfaceVariant,
            isDark = isDark
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(
            checked = checked,
            enabled = enabled,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = MaterialTheme.colorScheme.onSecondary,
                checkedTrackColor = MaterialTheme.colorScheme.secondary,
                uncheckedTrackColor = MaterialTheme.colorScheme.surfaceContainerHigh
            ),
            modifier = Modifier.testTag(switchTestTag)
        )
    }
}

/**
 * Tactile rectangular command tile with a crisp 3.dp top accent stripe when highlighted.
 */
@Composable
fun PalangActionTile(
    icon: ImageVector,
    label: String,
    accent: Color,
    isDark: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    highlighted: Boolean = false
) {
    val bg = when {
        highlighted -> accent.copy(alpha = if (isDark) 0.18f else 0.11f)
        isDark -> MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.96f)
        else -> MaterialTheme.colorScheme.surface
    }
    val borderColor = if (highlighted) {
        accent.copy(alpha = 0.72f)
    } else {
        MaterialTheme.colorScheme.outline.copy(alpha = if (isDark) 0.70f else 0.78f)
    }
    Surface(
        modifier = modifier.heightIn(min = 78.dp),
        shape = RoundedCornerShape(3.dp),
        color = bg,
        border = BorderStroke(if (highlighted) 1.25.dp else 1.dp, borderColor),
        shadowElevation = if (isDark) 1.dp else 1.dp,
        onClick = onClick,
        enabled = enabled
    ) {
        Column(
            modifier = Modifier.fillMaxWidth()
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(3.dp)
                    .background(if (highlighted) accent else accent.copy(alpha = if (isDark) 0.30f else 0.24f))
            )
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(7.dp, Alignment.CenterVertically)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = label,
                    tint = if (enabled) accent else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f),
                    modifier = Modifier.size(21.dp)
                )
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                    textAlign = TextAlign.Center,
                    softWrap = true
                )
            }
        }
    }
}

@Composable
fun PalangHairlineDivider(
    isDark: Boolean,
    modifier: Modifier = Modifier
) {
    HorizontalDivider(
        modifier = modifier.fillMaxWidth(),
        thickness = 1.dp,
        color = MaterialTheme.colorScheme.outline.copy(alpha = if (isDark) 0.45f else 0.55f)
    )
}
