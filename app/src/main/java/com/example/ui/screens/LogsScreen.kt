package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.model.LogEntry
import com.example.model.LogLevel
import com.example.ui.components.PalangHairlineDivider
import com.example.ui.components.PalangIconBadge
import com.example.ui.components.PalangPanel
import com.example.ui.components.PalangStatusPill
import com.example.ui.i18n.AppStrings
import com.example.ui.theme.DisplayFont
import com.example.ui.theme.MonoFont
import com.example.ui.theme.StatusConnectedDark
import com.example.ui.theme.StatusConnectedLight
import com.example.ui.theme.StatusConnectingDark
import com.example.ui.theme.StatusConnectingLight

@Composable
fun LogsScreen(
    isDark: Boolean,
    strings: AppStrings,
    logs: List<LogEntry>,
    onClearLogs: () -> Unit,
    onBack: (() -> Unit)? = null,
    onCopyLogs: ((String) -> Unit)? = null
) {
    val okColor = if (isDark) StatusConnectedDark else StatusConnectedLight
    val warnColor = if (isDark) StatusConnectingDark else StatusConnectingLight
    val errColor = MaterialTheme.colorScheme.error
    val terminalBg = if (isDark) Color(0xFF070A0F) else Color(0xFFF4F7FB)
    val terminalChromeBg = if (isDark) Color(0xFF0D131D) else Color(0xFFE9EFF7)

    if (onBack != null) {
        BackHandler(onBack = onBack)
    }

    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 620.dp)
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Editorial Console Action Header
            PalangPanel(
                isDark = isDark,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        if (onBack != null) {
                            Surface(
                                onClick = onBack,
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = if (isDark) 0.72f else 0.9f),
                                border = BorderStroke(0.8.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
                                modifier = Modifier
                                    .size(44.dp)
                                    .testTag("logs_back_button")
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                        contentDescription = strings.logsBackAction,
                                        tint = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = strings.logsTitle,
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontFamily = DisplayFont,
                                    fontWeight = FontWeight.Bold
                                ),
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            PalangStatusPill(
                                text = "${logs.size} EVENTS",
                                accent = if (logs.isEmpty()) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.secondary,
                                isDark = isDark,
                                showDot = logs.isNotEmpty()
                            )
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (onCopyLogs != null && logs.isNotEmpty()) {
                            Surface(
                                onClick = {
                                    val text = logs.joinToString("\n") {
                                        "${it.timeText} [${it.tag}] ${it.message}"
                                    }
                                    onCopyLogs(text)
                                },
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = if (isDark) 0.78f else 0.92f),
                                border = BorderStroke(0.8.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.35f)),
                                modifier = Modifier
                                    .heightIn(min = 42.dp)
                                    .testTag("copy_logs_button")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    Icon(
                                        Icons.Filled.ContentCopy,
                                        contentDescription = strings.copyLogsAction,
                                        tint = MaterialTheme.colorScheme.secondary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Text(
                                        text = strings.copyLogsAction,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.secondary
                                    )
                                }
                            }
                        }
                        Surface(
                            onClick = onClearLogs,
                            shape = RoundedCornerShape(12.dp),
                            color = errColor.copy(alpha = if (isDark) 0.14f else 0.10f),
                            border = BorderStroke(0.8.dp, errColor.copy(alpha = 0.35f)),
                            modifier = Modifier
                                .heightIn(min = 42.dp)
                                .testTag("clear_logs_button")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Icon(
                                    Icons.Filled.DeleteSweep,
                                    contentDescription = strings.clearLogsAction,
                                    tint = errColor,
                                    modifier = Modifier.size(17.dp)
                                )
                                Text(
                                    text = strings.clearLogsAction,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = errColor
                                )
                            }
                        }
                    }
                }
            }

            // Recessed Monospace Console Viewport
            PalangPanel(
                isDark = isDark,
                containerColor = terminalBg,
                accentBorder = MaterialTheme.colorScheme.outline.copy(alpha = if (isDark) 0.55f else 0.65f),
                contentPadding = PaddingValues(0.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            ) {
                // Terminal Top Chrome Bar
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(terminalChromeBg)
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(errColor.copy(alpha = 0.85f))
                            )
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(warnColor.copy(alpha = 0.85f))
                            )
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(okColor.copy(alpha = 0.85f))
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = "PALANG // CORE CONSOLE",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontFamily = MonoFont,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = 0.9.sp
                                ),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Icon(
                            imageVector = Icons.Filled.Terminal,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.secondary.copy(alpha = 0.8f),
                            modifier = Modifier.size(15.dp)
                        )
                    }
                }

                PalangHairlineDivider(isDark = isDark)

                if (logs.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            PalangIconBadge(
                                icon = Icons.Filled.Terminal,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                isDark = isDark,
                                size = 48.dp,
                                iconSize = 24.dp
                            )
                            Text(
                                text = strings.noLogsYet,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                } else {
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            items(logs, key = { it.id }) { entry ->
                                val (tagColor, levelLabel) = when (entry.level) {
                                    LogLevel.SUCCESS -> okColor to "OK"
                                    LogLevel.WARN -> warnColor to "WARN"
                                    LogLevel.ERROR -> errColor to "ERR"
                                    LogLevel.INFO -> MaterialTheme.colorScheme.secondary to "INFO"
                                }
                                Surface(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(10.dp),
                                    color = if (isDark) {
                                        Color(0xFF0E141F)
                                    } else {
                                        Color.White.copy(alpha = 0.88f)
                                    },
                                    border = BorderStroke(
                                        0.7.dp,
                                        tagColor.copy(alpha = if (isDark) 0.24f else 0.20f)
                                    )
                                ) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 10.dp, vertical = 8.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(7.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(5.dp))
                                                    .background(tagColor.copy(alpha = if (isDark) 0.18f else 0.13f))
                                                    .padding(horizontal = 5.dp, vertical = 1.dp)
                                            ) {
                                                Text(
                                                    text = levelLabel,
                                                    style = MaterialTheme.typography.labelSmall.copy(
                                                        fontFamily = MonoFont,
                                                        fontSize = 10.sp,
                                                        fontWeight = FontWeight.Bold
                                                    ),
                                                    color = tagColor
                                                )
                                            }
                                            Text(
                                                text = entry.timeText,
                                                style = MaterialTheme.typography.labelSmall.copy(
                                                    fontFamily = MonoFont,
                                                    fontSize = 10.5.sp
                                                ),
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                            Text(
                                                text = "[${entry.tag}]",
                                                style = MaterialTheme.typography.labelSmall.copy(
                                                    fontFamily = MonoFont,
                                                    fontSize = 10.5.sp,
                                                    fontWeight = FontWeight.Bold
                                                ),
                                                color = tagColor,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        Text(
                                            text = entry.message,
                                            style = MaterialTheme.typography.bodySmall.copy(
                                                fontFamily = MonoFont,
                                                fontSize = 12.sp,
                                                lineHeight = 17.sp
                                            ),
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
