package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.RocketLaunch
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Shop
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.model.AppLang
import com.example.ui.components.PalangHairlineDivider
import com.example.ui.components.PalangIconBadge
import com.example.ui.components.PalangPanel
import com.example.ui.components.PalangSectionHeader
import com.example.ui.i18n.AppStrings
import com.example.ui.theme.DisplayFont
import com.example.ui.theme.MonoFont

private data class GuideItem(
    val title: String,
    val body: String
)

private data class GuideSection(
    val id: String,
    val title: String,
    val summary: String,
    val icon: ImageVector,
    val items: List<GuideItem>
)

private data class QuickStep(
    val badge: String,
    val title: String,
    val body: String
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun GuideScreen(
    isDark: Boolean,
    lang: AppLang,
    strings: AppStrings,
    onOpenConfigs: () -> Unit,
    onOpenSignup: () -> Unit,
    onOpenLogsInSettings: () -> Unit,
    onOpenPlayStore: () -> Unit
) {
    val sections = remember(lang) { buildGuideSections(lang) }
    val quickSteps = remember(lang) { buildQuickSteps(lang) }

    // Keep the first section open by default so new users immediately see clear guidance
    var expandedIds by remember { mutableStateOf(setOf(sections.first().id)) }
    val allExpanded = expandedIds.size == sections.size

    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 620.dp)
                .padding(horizontal = 16.dp, vertical = 10.dp)
                .testTag("guide_screen_list"),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(bottom = 28.dp)
        ) {
            // Editorial Chapter Header with Expand/Collapse pill
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    PalangSectionHeader(
                        index = "05",
                        title = strings.guideTitle,
                        isDark = isDark,
                        trailing = {
                            Surface(
                                onClick = {
                                    expandedIds = if (allExpanded) {
                                        emptySet()
                                    } else {
                                        sections.map { it.id }.toSet()
                                    }
                                },
                                shape = RoundedCornerShape(999.dp),
                                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = if (isDark) 0.78f else 0.9f),
                                border = BorderStroke(0.8.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.35f)),
                                modifier = Modifier
                                    .heightIn(min = 34.dp)
                                    .testTag("guide_toggle_all_button")
                            ) {
                                Text(
                                    text = if (allExpanded) strings.guideCollapseAll else strings.guideExpandAll,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.secondary,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                                )
                            }
                        }
                    )
                    Text(
                        text = strings.guideSubtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        lineHeight = 20.sp,
                        modifier = Modifier.padding(horizontal = 4.dp)
                    )
                }
            }

            // Quick-Start 3-Step Hero Panel with start accent rail
            item {
                PalangPanel(
                    isDark = isDark,
                    accentBorder = MaterialTheme.colorScheme.secondary.copy(alpha = 0.45f),
                    accentRailColor = MaterialTheme.colorScheme.secondary,
                    containerColor = if (isDark) {
                        MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.82f)
                    } else {
                        MaterialTheme.colorScheme.surface.copy(alpha = 0.98f)
                    },
                    contentPadding = PaddingValues(16.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            PalangIconBadge(
                                icon = Icons.Filled.RocketLaunch,
                                tint = MaterialTheme.colorScheme.secondary,
                                isDark = isDark,
                                size = 38.dp,
                                iconSize = 19.dp
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = if (lang == AppLang.FA) "شروع سریع در ۳ قدم ساده" else "Quick Start in 3 Easy Steps",
                                    style = MaterialTheme.typography.titleSmall.copy(
                                        fontFamily = DisplayFont,
                                        fontWeight = FontWeight.Bold
                                    ),
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = if (lang == AppLang.FA) "مسیر استاندارد راه‌اندازی تا اتصال پایدار" else "Standard setup path to a stable tunnel",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        PalangHairlineDivider(isDark = isDark)

                        Column(verticalArrangement = Arrangement.spacedBy(11.dp)) {
                            quickSteps.forEachIndexed { idx, step ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    verticalAlignment = Alignment.Top
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(28.dp)
                                            .clip(RoundedCornerShape(9.dp))
                                            .background(MaterialTheme.colorScheme.secondary.copy(alpha = if (isDark) 0.18f else 0.12f))
                                            .border(
                                                width = 1.dp,
                                                color = MaterialTheme.colorScheme.secondary.copy(alpha = 0.45f),
                                                shape = RoundedCornerShape(9.dp)
                                            ),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = "0${idx + 1}",
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                fontFamily = MonoFont,
                                                fontWeight = FontWeight.Bold
                                            ),
                                            color = MaterialTheme.colorScheme.secondary
                                        )
                                    }
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(3.dp)
                                    ) {
                                        Text(
                                            text = step.title,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        Text(
                                            text = step.body,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            lineHeight = 19.sp
                                        )
                                    }
                                }
                            }
                        }

                        PalangHairlineDivider(isDark = isDark)

                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            GuideQuickJumpPill(
                                icon = Icons.Filled.CloudUpload,
                                label = if (lang == AppLang.FA) "ساخت سرور رایگان" else "Create Free Server",
                                accent = MaterialTheme.colorScheme.secondary,
                                isDark = isDark,
                                testTag = "guide_jump_signup",
                                onClick = onOpenSignup
                            )
                            GuideQuickJumpPill(
                                icon = Icons.Filled.Tune,
                                label = if (lang == AppLang.FA) "افزودن کانفیگ" else "Add Config",
                                accent = MaterialTheme.colorScheme.primary,
                                isDark = isDark,
                                testTag = "guide_jump_configs",
                                onClick = onOpenConfigs
                            )
                            GuideQuickJumpPill(
                                icon = Icons.AutoMirrored.Filled.ReceiptLong,
                                label = if (lang == AppLang.FA) "مشاهده گزارش‌ها" else "Open Logs",
                                accent = MaterialTheme.colorScheme.tertiary,
                                isDark = isDark,
                                testTag = "guide_jump_logs",
                                onClick = onOpenLogsInSettings
                            )
                            GuideQuickJumpPill(
                                icon = Icons.Filled.Shop,
                                label = strings.guideOpenPlayStoreChip,
                                accent = MaterialTheme.colorScheme.secondary,
                                isDark = isDark,
                                testTag = "guide_open_play_store",
                                onClick = onOpenPlayStore
                            )
                        }
                    }
                }
            }

            // Expandable Numbered Topic Cards
            itemsIndexed(sections, key = { _, section -> section.id }) { index, section ->
                val isExpanded = section.id in expandedIds
                GuideSectionCard(
                    index = index + 1,
                    section = section,
                    expanded = isExpanded,
                    isDark = isDark,
                    onToggle = {
                        expandedIds = if (isExpanded) {
                            expandedIds - section.id
                        } else {
                            expandedIds + section.id
                        }
                    }
                )
            }
        }
    }
}

@Composable
private fun GuideQuickJumpPill(
    icon: ImageVector,
    label: String,
    accent: Color,
    isDark: Boolean,
    testTag: String,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = if (isDark) {
            MaterialTheme.colorScheme.surface.copy(alpha = 0.72f)
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        },
        border = BorderStroke(0.9.dp, accent.copy(alpha = if (isDark) 0.36f else 0.28f)),
        modifier = Modifier
            .heightIn(min = 38.dp)
            .testTag(testTag)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 11.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(15.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun GuideSectionCard(
    index: Int,
    section: GuideSection,
    expanded: Boolean,
    isDark: Boolean,
    onToggle: () -> Unit
) {
    val accent = MaterialTheme.colorScheme.secondary
    PalangPanel(
        isDark = isDark,
        accentBorder = if (expanded) accent.copy(alpha = 0.50f) else null,
        accentRailColor = if (expanded) accent else null,
        contentPadding = PaddingValues(0.dp)
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 64.dp)
                    .clickable(onClick = onToggle)
                    .padding(horizontal = 16.dp, vertical = 14.dp)
                    .testTag("guide_section_${section.id}"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                PalangIconBadge(
                    icon = section.icon,
                    tint = if (expanded) accent else MaterialTheme.colorScheme.onSurfaceVariant,
                    isDark = isDark,
                    size = 40.dp,
                    iconSize = 19.dp,
                    contentDescription = section.title
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "0$index",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = MonoFont,
                                fontWeight = FontWeight.Bold
                            ),
                            color = if (expanded) accent else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = section.title,
                            style = MaterialTheme.typography.titleSmall.copy(
                                fontFamily = DisplayFont,
                                fontWeight = FontWeight.Bold
                            ),
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Text(
                        text = section.summary,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Box(
                    modifier = Modifier
                        .size(30.dp)
                        .clip(CircleShape)
                        .background(
                            if (expanded) accent.copy(alpha = if (isDark) 0.18f else 0.12f)
                            else MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.65f)
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                        contentDescription = null,
                        tint = if (expanded) accent else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            AnimatedVisibility(
                visible = expanded,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    PalangHairlineDivider(isDark = isDark)
                    section.items.forEachIndexed { idx, item ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            Box(
                                modifier = Modifier
                                    .padding(top = 7.dp)
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(accent)
                            )
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Text(
                                    text = item.title,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = item.body,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    lineHeight = 20.sp
                                )
                            }
                        }
                        if (idx < section.items.lastIndex) {
                            Spacer(Modifier.height(2.dp))
                        }
                    }
                }
            }
        }
    }
}

private fun buildQuickSteps(lang: AppLang): List<QuickStep> = if (lang == AppLang.FA) {
    listOf(
        QuickStep(
            badge = "۱",
            title = "کانفیگ اضافه کن یا رایگان بساز",
            body = "اگر لینک کانفیگ (amir:// یا amir2://) یا کد QR داری، از تب «کانفیگ‌ها» واردش کن. اگر نداری، از تب «ثبت‌نام» ظرف یک دقیقه سرور رایگان شخصی خودت را روی Cloudflare بساز."
        ),
        QuickStep(
            badge = "۲",
            title = "دکمه اتصال را بزن",
            body = "به تب «اتصال» برگرد و دکمه بزرگ اتصال را لمس کن. بار اول اندروید اجازه ساخت VPN را می‌پرسد؛ روی تایید (OK) بزن."
        ),
        QuickStep(
            badge = "۳",
            title = "اگر کند بود، آی‌پی تمیز را تست کن",
            body = "هر وقت سرعت کم شد یا صفحه باز نشد، کلید «آی‌پی تمیز (Clean IP)» را خاموش/روشن کن یا با «اسکنر آی‌پی تمیز» بهترین آی‌پی را برای اینترنت خودت پیدا کن."
        )
    )
} else {
    listOf(
        QuickStep(
            badge = "1",
            title = "Add a Config or Create One Free",
            body = "Paste an amir:// or amir2:// link or scan a QR code in Configs. Don't have one? Open Signup to deploy your own free personal Cloudflare Worker in under a minute."
        ),
        QuickStep(
            badge = "2",
            title = "Tap Connect",
            body = "Switch to the Connect tab and tap the main Connect button. On the first launch, approve Android's VPN permission prompt."
        ),
        QuickStep(
            badge = "3",
            title = "Boost Speed with Clean IP",
            body = "If speeds ever drop, toggle Use Clean IP on the Connect screen or run the built-in Clean IP Scanner to apply the fastest Cloudflare edge IP for your network."
        )
    )
}

private fun buildGuideSections(lang: AppLang): List<GuideSection> = if (lang == AppLang.FA) {
    listOf(
        GuideSection(
            id = "home",
            title = "صفحه اتصال و ابزارهای سرعت",
            summary = "اتصال، تست تأخیر واقعی، تشخیص کشور و آی‌پی تمیز",
            icon = Icons.Filled.PowerSettingsNew,
            items = listOf(
                GuideItem(
                    title = "دکمه اصلی اتصال و وضعیت زنده",
                    body = "با لمس نوار اتصال می‌توانید وصل یا قطع شوید. وقتی متصل هستید، مدت زمان اتصال، حجم دانلود و آپلود و سرعت لحظه‌ای زیر آن نمایش داده می‌شود."
                ),
                GuideItem(
                    title = "تست تأخیر واقعی (Real Delay)",
                    body = "با زدن آیکون تست کنار دکمه اتصال، سرعت واقعی عبور اینترنت از داخل تونل اندازه‌گیری می‌شود. هرچه عدد میلی‌ثانیه (ms) کمتر باشد، سرعت و واکنش اتصال بهتر است."
                ),
                GuideItem(
                    title = "موقعیت مکانی اتصال (آیکون کره)",
                    body = "با لمس آیکون کره می‌توانید ببینید اینترنت شما از کدام کشور و با چه آی‌پی خارج می‌شود (هم آی‌پی اول و هم مسیر Cloudflare Trace)."
                ),
                GuideItem(
                    title = "کلید آی‌پی تمیز (Clean IP) و اسکنر",
                    body = "آی‌پی تمیز کمک می‌کند اتصال شما روی اینترنت ایران پایدارتر و سریع‌تر باشد. اگر اتصال کند شد، این کلید را یک‌بار خاموش یا روشن کنید یا با دکمه اسکن، سریع‌ترین آی‌پی تمیز را پیدا کنید."
                ),
                GuideItem(
                    title = "تغییر کشور خروجی در پروتکل AMIR2",
                    body = "اگر کانفیگ شما از نوع AMIR2 است، از کارت «Proxy IP فعال» می‌توانید کشور و آی‌پی خروجی را اسکن و تغییر دهید تا به کشور دلخواه یا سریع‌ترین مسیر وصل شوید."
                ),
                GuideItem(
                    title = "اتصال سریع پروکسی تلگرام و معافیت باتری",
                    body = "هنگام اتصال می‌توانید با یک لمس پروکسی محلی را مستقیماً در تلگرام تنظیم کنید. همچنین اگر کارت «معافیت باتری» را دیدید، آن را فعال کنید تا گوشی در پس‌زمینه برنامه را نبندد."
                )
            )
        ),
        GuideSection(
            id = "configs",
            title = "مدیریت کانفیگ‌ها و اشتراک‌ها",
            summary = "افزودن، گروه‌بندی، تست همزمان و انتخاب سریع‌ترین سرور",
            icon = Icons.Filled.Tune,
            items = listOf(
                GuideItem(
                    title = "روش‌های افزودن کانفیگ",
                    body = "می‌توانید لینک کانفیگ (amir:// یا amir2://) را از کلیپ‌بورد پیست کنید، کد QR را با دوربین یا از عکس گالری اسکن کنید، یا مشخصات سرور را به‌صورت دستی وارد کنید."
                ),
                GuideItem(
                    title = "گروه‌بندی و لینک اشتراک (Subscription)",
                    body = "با افزودن لینک اشتراک می‌توانید چند کانفیگ را در یک گروه مرتب نگه دارید و هر زمان خواستید با یک دکمه همه سرورهای آن گروه را به‌روزرسانی کنید."
                ),
                GuideItem(
                    title = "تست گروهی و اتصال به سریع‌ترین",
                    body = "دکمه «تست تأخیر واقعی کانفیگ‌ها» سرعت تمام سرورها را می‌سنجد و از سریع‌ترین به کندترین مرتب می‌کند. دکمه «اتصال به سریع‌ترین» خودکار بهترین سرور سالم را انتخاب و وصل می‌کند."
                ),
                GuideItem(
                    title = "حذف کانفیگ‌های خراب و اشتراک‌گذاری",
                    body = "پس از تست، می‌توانید سرورهایی که پاسخ نداده‌اند را یکجا حذف کنید. برای فرستادن کانفیگ به دیگران هم روی آیکون کپی لینک یا کد QR هر کانفیگ بزنید."
                )
            )
        ),
        GuideSection(
            id = "signup",
            title = "ساخت سرور رایگان شخصی (ثبت‌نام)",
            summary = "راه‌اندازی آسان ورکر اختصاصی روی کلودفلر بدون نیاز به دانش فنی",
            icon = Icons.Filled.CloudUpload,
            items = listOf(
                GuideItem(
                    title = "قدم ۱: ورود به Cloudflare و ساخت Token",
                    body = "در تب «ثبت‌نام» روی دکمه ورود درون برنامه بزنید. توصیه می‌شود از یک اکانت جدید Cloudflare استفاده کنید. پس از ورود، توکن PalaNG-Deployer-Token ساخته می‌شود؛ آن را کپی کنید و دکمه ادامه را بزنید."
                ),
                GuideItem(
                    title = "قدم ۲: تایید توکن",
                    body = "توکن کپی‌شده را پیست و تایید کنید تا اکانت کلودفلر شما به‌صورت خودکار شناسایی شود."
                ),
                GuideItem(
                    title = "قدم ۳: انتخاب پروتکل و ساخت خودکار",
                    body = "پروتکل AMIR یا AMIR2، نام دلخواه ورکر و در صورت نیاز منطقه سرور (Azure Placement) را انتخاب کنید و دکمه ساخت را بزنید. پس از چند ثانیه کانفیگ اختصاصی شما آماده شده و خودکار به لیست کانفیگ‌ها اضافه می‌شود."
                )
            )
        ),
        GuideSection(
            id = "settings",
            title = "تنظیمات کاربردی و گزارش‌ها",
            summary = "حالت اتصال، سایت‌های ایرانی، شبکه محلی، بکاپ و لاگ‌های زنده",
            icon = Icons.Filled.Settings,
            items = listOf(
                GuideItem(
                    title = "VPN کامل در برابر فقط SOCKS5 محلی",
                    body = "در حالت «VPN کامل + SOCKS5» اینترنت کل گوشی از تونل عبور می‌کند. در حالت «فقط SOCKS5 محلی» آیکون VPN بالای گوشی ظاهر نمی‌شود و فقط یک پروکسی محلی (مثلاً برای تلگرام یا مرورگر) فعال می‌شود."
                ),
                GuideItem(
                    title = "بایپس سایت‌ها و برنامه‌های ایرانی",
                    body = "با روشن کردن «بایپس سایت‌های ایرانی (.ir)» سایت‌های داخلی بدون نیاز به قطع فیلترشکن باز می‌شوند. همچنین در «پروکسی هوشمند برنامه‌ها» می‌توانید با یک لمس اپ‌های بانکی و ایرانی گوشی را مستثنی کنید."
                ),
                GuideItem(
                    title = "اشتراک‌گذاری در شبکه محلی (LAN)",
                    body = "اگر می‌خواهید لپ‌تاپ، کامپیوتر یا گوشی دیگری که به وای‌فای یا هات‌اسپات شما وصل است از فیلترشکن استفاده کند، این گزینه را روشن کنید و آدرس socks5:// یا http:// نمایش داده‌شده را در دستگاه دوم وارد کنید."
                ),
                GuideItem(
                    title = "اتصال مجدد خودکار و جابه‌جایی هوشمند",
                    body = "«اتصال مجدد خودکار» هنگام جابه‌جایی بین وای‌فای و اینترنت موبایل، اتصال را زنده نگه می‌دارد. «Failover» هم اگر کانفیگ فعلی از کار بیفتد، خودکار سراغ کانفیگ سالم بعدی می‌رود."
                ),
                GuideItem(
                    title = "پروکسی بالادستی (Upstream) و پشتیبان‌گیری",
                    body = "در صورت نیاز می‌توانید ترافیک را از یک پروکسی HTTP/SOCKS5 دیگر عبور دهید. همچنین با بخش «پشتیبان‌گیری (Backup)» همه کانفیگ‌ها و تنظیماتتان را در یک فایل JSON ذخیره و هر زمان خواستید بازیابی کنید."
                ),
                GuideItem(
                    title = "گزارش‌های زنده هسته (Logs)",
                    body = "بخش گزارش‌ها اکنون در پایین صفحه «تنظیمات» قرار دارد. برای دیدن وضعیت دقیق اتصال، علت خطاها یا کپی کردن لاگ برای ارسال به پشتیبانی از آنجا وارد شوید."
                )
            )
        ),
        GuideSection(
            id = "appearance",
            title = "ظاهر، زبان و میانبر سریع",
            summary = "تم‌های رنگی، حالت شب و روز، تغییر زبان و کاشی اعلان",
            icon = Icons.Filled.Palette,
            items = listOf(
                GuideItem(
                    title = "شخصی‌سازی از نوار بالای صفحه",
                    body = "از بالای برنامه می‌توانید هر لحظه زبان را بین فارسی و انگلیسی عوض کنید، حالت نمایش را روی روشن، تاریک یا خودکار سیستم بگذارید و از بین ۵ تم رنگی (زرد، سبز، آبی، قرمز و بنفش) رنگ دلخواهتان را انتخاب کنید."
                ),
                GuideItem(
                    title = "میانبر سریع در نوار اعلان اندروید (Quick Tile)",
                    body = "پنل سریع بالای گوشی (محل وای‌فای و چراغ‌قوه) را پایین بکشید، روی ویرایش بزنید و کاشی PalaNG را اضافه کنید تا فقط با یک لمس و بدون باز کردن برنامه وصل یا قطع شوید."
                )
            )
        ),
        GuideSection(
            id = "troubleshoot",
            title = "رفع سریع مشکلات رایج",
            summary = "راه‌حل فوری کندی سرعت، قطعی پس‌زمینه و خطاهای اتصال",
            icon = Icons.Filled.Build,
            items = listOf(
                GuideItem(
                    title = "وصل می‌شود ولی اینترنت باز نمی‌شود یا خیلی کند است",
                    body = "۱) در صفحه اتصال کلید «آی‌پی تمیز (Clean IP)» را خاموش یا روشن کنید.\n۲) روی «اسکن آی‌پی تمیز» بزنید و سریع‌ترین آی‌پی جدید را روی کانفیگ فعال اعمال کنید.\n۳) اگر پروتکل شما AMIR2 است، یک Proxy IP از کشور دیگر انتخاب کنید."
                ),
                GuideItem(
                    title = "بعد از خاموش شدن صفحه، اتصال خودبه‌خود قطع می‌شود",
                    body = "اندروید برای صرفه‌جویی در باتری برنامه‌های پس‌زمینه را می‌بندد. از صفحه اتصال روی «فعال‌سازی مجوز پس‌زمینه» بزنید و به PalaNG اجازه فعالیت بدون محدودیت باتری بدهید."
                ),
                GuideItem(
                    title = "سایت‌های بانکی یا همراه بانک باز نمی‌شوند",
                    body = "در تب «تنظیمات»، گزینه «بایپس سایت‌های ایرانی (.ir)» را روشن کنید و در بخش «پروکسی هوشمند برنامه‌ها» روی دکمه انتخاب خودکار اپ‌های ایرانی و بانکی بزنید."
                ),
                GuideItem(
                    title = "چطور بفهمم مشکل اتصال دقیقاً از چیست؟",
                    body = "وارد تب «تنظیمات» شوید و گزینه «گزارش‌های زنده هسته (Logs)» را باز کنید. پیام‌های قرمز یا زرد علت دقیق خطا (مثل نامعتبر بودن آی‌پی یا قطع شدن اینترنت) را نشان می‌دهند و می‌توانید با دکمه «کپی» آن‌ها را ذخیره کنید."
                )
            )
        )
    )
} else {
    listOf(
        GuideSection(
            id = "home",
            title = "Connect Screen & Speed Tools",
            summary = "Connecting, real delay tests, exit country check, and Clean IP",
            icon = Icons.Filled.PowerSettingsNew,
            items = listOf(
                GuideItem(
                    title = "Main Connection Bar & Live Stats",
                    body = "Tap the connection bar to connect or disconnect. While connected, you'll see session duration, live download/upload speeds, and total traffic right below."
                ),
                GuideItem(
                    title = "Real Delay Test",
                    body = "Tap the speed icon next to the Connect button to measure real round-trip delay through the tunnel. Lower milliseconds (ms) mean faster response."
                ),
                GuideItem(
                    title = "Connection Location (Globe Icon)",
                    body = "Tap the globe icon to check your current exit country and IP address, including both Primary IP and Cloudflare Trace routing."
                ),
                GuideItem(
                    title = "Clean IP Toggle & Scanner",
                    body = "Clean IPs keep connections fast and stable on restricted networks. If browsing slows down, toggle Use Clean IP or open the Clean IP Scanner to apply the fastest edge IP."
                ),
                GuideItem(
                    title = "Switching AMIR2 Proxy IP",
                    body = "For AMIR2 configs, tap the Active Proxy IP card to scan countries and pick a faster or preferred exit IP."
                ),
                GuideItem(
                    title = "One-Tap Telegram Proxy & Battery Exemption",
                    body = "Tap Connect Telegram SOCKS5 while connected to configure Telegram automatically. Approve Battery Optimization Exemption when prompted so Android never kills the tunnel in the background."
                )
            )
        ),
        GuideSection(
            id = "configs",
            title = "Managing Configs & Subscriptions",
            summary = "Importing, grouping, batch latency tests, and fastest auto-connect",
            icon = Icons.Filled.Tune,
            items = listOf(
                GuideItem(
                    title = "Ways to Add Configs",
                    body = "Paste amir:// or amir2:// links from your clipboard, scan a QR code with your camera or from a gallery image, or add server details manually."
                ),
                GuideItem(
                    title = "Subscriptions & Groups",
                    body = "Organize configs under subscription groups and refresh an entire group's servers with a single tap."
                ),
                GuideItem(
                    title = "Batch Testing & Connect Fastest",
                    body = "Run Test All Real Delays to benchmark and sort your servers from fastest to slowest, or tap Connect Fastest to automatically switch to the best working config."
                ),
                GuideItem(
                    title = "Cleanup & Sharing",
                    body = "Remove dead configs in one tap after testing, or share any working config with friends as a link or QR code."
                )
            )
        ),
        GuideSection(
            id = "signup",
            title = "Create a Free Personal Server (Signup)",
            summary = "Deploy your own Cloudflare Worker in minutes with no coding",
            icon = Icons.Filled.CloudUpload,
            items = listOf(
                GuideItem(
                    title = "Step 1: Sign In to Cloudflare & Create Token",
                    body = "Tap Open Cloudflare In-App (using a fresh Cloudflare account is recommended), create PalaNG-Deployer-Token, copy it, and tap Continue."
                ),
                GuideItem(
                    title = "Step 2: Verify Token",
                    body = "Paste and verify your API token so PalaNG can load your Cloudflare account automatically."
                ),
                GuideItem(
                    title = "Step 3: Pick Protocol & Deploy",
                    body = "Choose AMIR or AMIR2, enter a worker name (and optional Azure placement region), and tap Deploy. Your new config is imported and activated automatically."
                )
            )
        ),
        GuideSection(
            id = "settings",
            title = "Useful Settings & Live Logs",
            summary = "Tunnel modes, domain bypass, LAN sharing, backups, and diagnostics",
            icon = Icons.Filled.Settings,
            items = listOf(
                GuideItem(
                    title = "System VPN vs. Local SOCKS5 Only",
                    body = "System VPN + SOCKS5 routes your whole phone through the tunnel. SOCKS5 Proxy Only runs a local proxy without enabling Android's system VPN (great for Telegram or a single browser)."
                ),
                GuideItem(
                    title = "Bypass Domestic Domains & Per-App Proxy",
                    body = "Enable Bypass Iranian Domains (.ir) to access local sites directly without disconnecting, and use Per-App Proxy to exclude banking or local apps in one tap."
                ),
                GuideItem(
                    title = "Share Over Local Network (Allow LAN)",
                    body = "Turn on Allow LAN to share your phone's tunnel with a laptop or another phone on the same Wi-Fi or hotspot using the displayed socks5:// or http:// address."
                ),
                GuideItem(
                    title = "Auto-Reconnect & Auto-Failover",
                    body = "Auto-Reconnect restores the tunnel when switching between Wi-Fi and Mobile Data. Auto-Failover automatically moves to the next working config if the active server fails."
                ),
                GuideItem(
                    title = "Upstream Proxy & JSON Backup",
                    body = "Chain through an external HTTP/SOCKS5 proxy if needed, and export/restore all your configs and settings anytime using Backup & Restore (JSON)."
                ),
                GuideItem(
                    title = "Live Engine Logs",
                    body = "Logs now live right inside the Settings tab. Open Live Engine Logs anytime to inspect detailed connection events or copy logs for troubleshooting."
                )
            )
        ),
        GuideSection(
            id = "appearance",
            title = "Themes, Language & Quick Tile",
            summary = "Color palettes, dark mode, FA/EN toggle, and Android quick tile",
            icon = Icons.Filled.Palette,
            items = listOf(
                GuideItem(
                    title = "Top Bar Personalization",
                    body = "Use the top bar buttons to switch instantly between Persian and English, cycle Light/Dark/System mode, or choose from 5 color themes."
                ),
                GuideItem(
                    title = "Android Quick Settings Tile",
                    body = "Pull down Android's Quick Settings shade, tap Edit, and add the PalaNG tile to connect or disconnect with one tap without opening the app."
                )
            )
        ),
        GuideSection(
            id = "troubleshoot",
            title = "Quick Troubleshooting",
            summary = "Fast fixes for slow speeds, background disconnects, and errors",
            icon = Icons.Filled.Build,
            items = listOf(
                GuideItem(
                    title = "Connected, but pages won't load or feel slow",
                    body = "1) Toggle Use Clean IP on the Connect screen.\n2) Run the Clean IP Scanner and apply the fastest fresh IP.\n3) For AMIR2 configs, try picking a Proxy IP in another country."
                ),
                GuideItem(
                    title = "Connection drops when the screen turns off",
                    body = "Android restricts background apps to save battery. Tap Allow Unrestricted Background on the Connect screen so PalaNG stays active reliably."
                ),
                GuideItem(
                    title = "Local banking apps or domestic sites fail to load",
                    body = "Turn on Bypass Iranian Domains (.ir) in Settings and use Auto-Select Iranian & Banking Apps inside Per-App Proxy."
                ),
                GuideItem(
                    title = "How do I see the exact reason for an error?",
                    body = "Open Settings -> Live Engine Logs. Warning and error entries show the exact cause, and you can tap Copy to save or share them."
                )
            )
        )
    )
}
