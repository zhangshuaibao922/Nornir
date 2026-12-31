package com.nornir.app.ui.theme

import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material3.IconButton
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import com.nornir.app.domain.LocalAppLanguage
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import com.nornir.app.domain.DayKeyFormatter
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.YearMonth
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetState
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.sp
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.DirectionsBike
import androidx.compose.material.icons.automirrored.rounded.DirectionsRun
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.AccessibilityNew
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CreditCard
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.FitnessCenter
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LocalCafe
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.MedicalServices
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.NightsStay
import androidx.compose.material.icons.rounded.Restaurant
import androidx.compose.material.icons.rounded.Rowing
import androidx.compose.material.icons.rounded.SelfImprovement
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.ShoppingBag
import androidx.compose.material.icons.rounded.ShoppingBasket
import androidx.compose.material.icons.rounded.South
import androidx.compose.material.icons.rounded.SportsGymnastics
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material.icons.rounded.WbTwilight
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import com.nornir.app.data.local.ExpenseCategory
import com.nornir.app.data.local.MealType
import com.nornir.app.domain.tr

object NornirColors {
    // Snapshot-backed dark mode flag updated inside NornirTheme so all colors adapt live like iOS dynamic colors
    internal var isDark: Boolean by mutableStateOf(false)

    // Module signature accents (1:1 parity with iOS NornirTheme.swift: WCAG AA in Light, luminous in Dark)
    val TrainAccent: Color
        get() = if (isDark) Color(0xFF2EBD91) else Color(0xFF147357)
    val TrainFilledAccent: Color
        get() = if (isDark) Color(0xFF1A845F) else Color(0xFF147357)
    val MealsAccent: Color
        get() = if (isDark) Color(0xFFF2993D) else Color(0xFFAB4C05)
    val MealsFilledAccent: Color
        get() = if (isDark) Color(0xFFB8520A) else Color(0xFFAB4C05)
    val SpendAccent: Color
        get() = if (isDark) Color(0xFF6B8AF5) else Color(0xFF3854C2)
    val SpendFilledAccent: Color
        get() = if (isDark) Color(0xFF526BD9) else Color(0xFF3854C2)

    val ProteinColor: Color
        get() = if (isDark) Color(0xFF30D5C8) else Color(0xFF0E827F)
    val CarbsColor: Color
        get() = if (isDark) Color(0xFF60A5FA) else Color(0xFF2563EB)
    val FatColor: Color
        get() = if (isDark) Color(0xFFFB923C) else Color(0xFFC25E0A)

    val Coral = Color(0xFFE65C57)
    val Teal = Color(0xFF24A6A3)
    val Indigo = Color(0xFF5470E0)
    val Amber = Color(0xFFEB9129)
    val Purple = Color(0xFF9461DB)
    val Mint = Color(0xFF2EB380)
    val Sky = Color(0xFF2E94E6)

    val LightGroupedBg = Color(0xFFF2F2F7)
    val LightCardBg = Color(0xFFFFFFFF)
    val DarkGroupedBg = Color(0xFF000000)
    val DarkCardBg = Color(0xFF1C1C1E)

    fun categoryColor(token: String): Color = when (token.lowercase()) {
        "coral", "red" -> Coral
        "teal" -> Teal
        "indigo", "blue" -> Indigo
        "amber", "orange" -> Amber
        "purple" -> Purple
        "mint", "green" -> Mint
        "sky" -> Sky
        else -> TrainAccent
    }

    fun expenseCategoryColor(category: ExpenseCategory): Color = when (category) {
        ExpenseCategory.DINING -> Amber
        ExpenseCategory.TRANSPORT -> Sky
        ExpenseCategory.GROCERIES -> Teal
        ExpenseCategory.SHOPPING -> Color(0xFFEC4899)
        ExpenseCategory.FITNESS -> TrainAccent
        ExpenseCategory.ENTERTAINMENT -> Purple
        ExpenseCategory.HOUSING -> Indigo
        ExpenseCategory.HEALTH -> Coral
        ExpenseCategory.INCOME -> Mint
        ExpenseCategory.OTHER -> Color(0xFF8E8E93)
    }
}

object NornirIcons {
    fun expenseCategory(category: ExpenseCategory): ImageVector = when (category) {
        ExpenseCategory.DINING -> Icons.Rounded.Restaurant
        ExpenseCategory.TRANSPORT -> Icons.Rounded.DirectionsCar
        ExpenseCategory.GROCERIES -> Icons.Rounded.ShoppingBasket
        ExpenseCategory.SHOPPING -> Icons.Rounded.ShoppingBag
        ExpenseCategory.FITNESS -> Icons.Rounded.FitnessCenter
        ExpenseCategory.ENTERTAINMENT -> Icons.Rounded.Movie
        ExpenseCategory.HOUSING -> Icons.Rounded.Home
        ExpenseCategory.HEALTH -> Icons.Rounded.MedicalServices
        ExpenseCategory.INCOME -> Icons.Rounded.South
        ExpenseCategory.OTHER -> Icons.Rounded.GridView
    }

    fun mealType(mealType: MealType): ImageVector = when (mealType) {
        MealType.BREAKFAST -> Icons.Rounded.WbTwilight
        MealType.LUNCH -> Icons.Rounded.WbSunny
        MealType.DINNER -> Icons.Rounded.NightsStay
        MealType.SNACK -> Icons.Rounded.LocalCafe
    }

    fun equipment(symbolName: String): ImageVector = when {
        symbolName.contains("sparkle", ignoreCase = true) -> Icons.Rounded.AutoAwesome
        symbolName.contains("flame", ignoreCase = true) -> Icons.Rounded.LocalFireDepartment
        symbolName.contains("cooldown", ignoreCase = true) ||
            symbolName.contains("roll", ignoreCase = true) -> Icons.Rounded.SelfImprovement
        symbolName.contains("cycle", ignoreCase = true) -> Icons.AutoMirrored.Rounded.DirectionsBike
        symbolName.contains("rowing", ignoreCase = true) -> Icons.Rounded.Rowing
        symbolName.contains("run", ignoreCase = true) ||
            symbolName.contains("stair", ignoreCase = true) ||
            symbolName.contains("elliptical", ignoreCase = true) ||
            symbolName.contains("cardio", ignoreCase = true) ||
            symbolName.contains("jumprope", ignoreCase = true) -> Icons.AutoMirrored.Rounded.DirectionsRun
        symbolName.contains("core", ignoreCase = true) -> Icons.Rounded.SportsGymnastics
        symbolName.contains("arms", ignoreCase = true) ||
            symbolName.contains("step", ignoreCase = true) -> Icons.Rounded.AccessibilityNew
        else -> Icons.Rounded.FitnessCenter
    }
}

fun TextStyle.tabular(): TextStyle = copy(fontFeatureSettings = "tnum")

private val LightColors = lightColorScheme(
    primary = NornirColors.TrainAccent,
    onPrimary = Color.White,
    background = NornirColors.LightGroupedBg,
    onBackground = Color(0xFF111827),
    surface = NornirColors.LightCardBg,
    onSurface = Color(0xFF111827),
    surfaceVariant = Color(0xFFE9E9EF),
    onSurfaceVariant = Color(0xFF6B7280),
    outlineVariant = Color(0xFFE5E5EA)
)

private val DarkColors = darkColorScheme(
    primary = NornirColors.TrainAccent,
    onPrimary = Color.White,
    background = NornirColors.DarkGroupedBg,
    onBackground = Color(0xFFF5F5F7),
    surface = NornirColors.DarkCardBg,
    onSurface = Color(0xFFF5F5F7),
    surfaceVariant = Color(0xFF2C2C2E),
    onSurfaceVariant = Color(0xFF9CA3AF),
    outlineVariant = Color(0xFF2C2C2E)
)

@Composable
fun NornirTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    accentColor: Color = NornirColors.TrainAccent,
    content: @Composable () -> Unit
) {
    NornirColors.isDark = darkTheme
    val resolvedAccent = accentColor
    val base = if (darkTheme) DarkColors else LightColors
    MaterialTheme(
        colorScheme = base.copy(
            primary = resolvedAccent,
            secondary = resolvedAccent,
            secondaryContainer = resolvedAccent.copy(alpha = if (darkTheme) 0.24f else 0.14f),
            onSecondaryContainer = if (darkTheme) Color.White else resolvedAccent,
            primaryContainer = resolvedAccent.copy(alpha = if (darkTheme) 0.24f else 0.14f),
            onPrimaryContainer = if (darkTheme) Color.White else resolvedAccent
        ),
        content = content
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun NornirDashboard(
    title: String,
    shortcut: String,
    onShortcut: () -> Unit,
    onOpenAssistant: () -> Unit,
    onOpenSettings: () -> Unit,
    content: @Composable (PaddingValues) -> Unit
) {
    val dark = NornirColors.isDark
    val base = if (dark) Color(0xFF0C0D10) else Color.White
    val top = lerp(base, MaterialTheme.colorScheme.primary, if (dark) 0.11f else 0.045f)
    Scaffold(
        modifier = Modifier.background(Brush.verticalGradient(listOf(top, base, MaterialTheme.colorScheme.background))),
        containerColor = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onSurface,
        topBar = {
            TopAppBar(
                title = {
                    BasicText(
                        text = title,
                        style = MaterialTheme.typography.headlineLarge.copy(
                            color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.Bold
                        ),
                        autoSize = TextAutoSize.StepBased(minFontSize = 16.sp, maxFontSize = 32.sp),
                        maxLines = 1
                    )
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = top),
                actions = {
                    val fill = MaterialTheme.colorScheme.surface
                    Row(
                        modifier = Modifier.padding(end = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(onClick = onShortcut, shape = CircleShape, color = fill, shadowElevation = 1.dp) {
                            Box(Modifier.heightIn(min = 40.dp).padding(horizontal = 16.dp), contentAlignment = Alignment.Center) {
                                Text(shortcut, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                            }
                        }
                        Surface(shape = CircleShape, color = fill, shadowElevation = 1.dp) {
                            Row(Modifier.padding(horizontal = 4.dp)) {
                                IconButton(onClick = onOpenAssistant, modifier = Modifier.size(40.dp)) {
                                    Icon(Icons.Rounded.AutoAwesome, tr("打开 AI 助手"), modifier = Modifier.size(20.dp))
                                }
                                IconButton(onClick = onOpenSettings, modifier = Modifier.size(40.dp)) {
                                    Icon(Icons.Rounded.Settings, tr("设置"), modifier = Modifier.size(20.dp))
                                }
                            }
                        }
                    }
                }
            )
        },
        content = content
    )
}

@Composable
internal fun DashboardDateRow(
    month: YearMonth,
    onPickDate: () -> Unit,
    action: String,
    onAction: () -> Unit,
    todayLabel: String = tr("今天"),
    onToday: (() -> Unit)? = null
) {
    val accent = MaterialTheme.colorScheme.primary
    val secondary = MaterialTheme.colorScheme.onSurfaceVariant
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Row(
            modifier = Modifier.weight(1f, fill = false).clip(CircleShape).clickable(onClick = onPickDate).heightIn(min = 40.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Rounded.CalendarMonth, null, Modifier.size(17.dp), tint = secondary)
            BasicText(
                text = DayKeyFormatter.monthTitle(month),
                modifier = Modifier.weight(1f, fill = false),
                style = MaterialTheme.typography.titleMedium.tabular().copy(color = secondary, fontWeight = FontWeight.SemiBold),
                autoSize = TextAutoSize.StepBased(minFontSize = 11.sp, maxFontSize = 15.sp),
                maxLines = 1
            )
            Icon(Icons.Rounded.KeyboardArrowDown, null, Modifier.size(17.dp), tint = secondary)
        }
        if (onToday != null) {
            Text(
                todayLabel, color = accent, style = MaterialTheme.typography.labelMedium,
                modifier = Modifier.clip(CircleShape).clickable(onClick = onToday).padding(horizontal = 4.dp, vertical = 10.dp)
            )
        }
        Row(
            modifier = Modifier.clip(CircleShape).clickable(onClick = onAction).heightIn(min = 40.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(action, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = accent)
            Icon(Icons.Rounded.ChevronRight, null, Modifier.size(17.dp), tint = accent)
        }
    }
}

@Composable
internal fun DashboardDateCircle(label: String, isSelected: Boolean, fill: Color, isToday: Boolean = false) {
    val accent = MaterialTheme.colorScheme.primary
    Box(
        modifier = Modifier.size(36.dp).then(
            when {
                isSelected -> Modifier.background(fill, CircleShape)
                isToday -> Modifier.border(1.5.dp, accent, CircleShape)
                else -> Modifier
            }
        ),
        contentAlignment = Alignment.Center
    ) {
        BasicText(
            text = label,
            modifier = Modifier.padding(horizontal = 3.dp),
            style = MaterialTheme.typography.titleMedium.tabular().copy(
                fontWeight = FontWeight.SemiBold,
                color = if (isSelected) Color.White else if (isToday) accent else MaterialTheme.colorScheme.onSurface
            ),
            autoSize = TextAutoSize.StepBased(minFontSize = 10.sp, maxFontSize = 16.sp),
            maxLines = 1
        )
    }
}

@Composable
internal fun DashboardWeek(
    selectedDate: LocalDate,
    today: LocalDate,
    fill: Color,
    onSelectDate: (LocalDate) -> Unit,
    marker: @Composable (LocalDate) -> Unit
) {
    val haptic = LocalHapticFeedback.current
    val locale = LocalAppLanguage.current.toLocale()
    val fullDate = remember(locale) {
        DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL).withLocale(locale)
    }
    fun select(day: LocalDate) {
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        onSelectDate(day)
    }
    Row(
        modifier = Modifier.fillMaxWidth().pointerInput(selectedDate) {
            var drag = 0f
            detectHorizontalDragGestures(
                onDragStart = { drag = 0f },
                onHorizontalDrag = { _, amount -> drag += amount },
                onDragEnd = {
                    if (drag < -90f) select(selectedDate.plusWeeks(1))
                    if (drag > 90f) select(selectedDate.minusWeeks(1))
                }
            )
        }
    ) {
        DayKeyFormatter.weekDates(selectedDate).forEach { day ->
            val chosen = day == selectedDate
            Column(
                modifier = Modifier.weight(1f).clip(RoundedCornerShape(14.dp))
                    .semantics { selected = chosen; contentDescription = day.format(fullDate) }.clickable { select(day) },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    DayKeyFormatter.weekdayShortLabel(day.dayOfWeek.value),
                    style = MaterialTheme.typography.labelSmall,
                    color = if (chosen) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                )
                DashboardDateCircle(day.dayOfMonth.toString(), chosen, fill, day == today)
                Box(Modifier.height(12.dp), contentAlignment = Alignment.Center) { marker(day) }
            }
        }
    }
}

@Composable
internal fun NornirDashboardArt(drawable: Int, modifier: Modifier = Modifier) {
    val height = (LocalConfiguration.current.screenHeightDp * 0.245f).dp.coerceIn(154.dp, 254.dp)
    val shadow = Color.Black.copy(alpha = if (NornirColors.isDark) 0.48f else 0.15f)
    Image(
        painter = painterResource(drawable),
        contentDescription = null,
        modifier = modifier.fillMaxWidth().height(height).drawBehind {
            val pivot = Offset(center.x, size.height * 0.945f)
            val radius = size.height * 0.53f
            scale(1f, 0.11f, pivot) {
                drawCircle(Brush.radialGradient(listOf(shadow, Color.Transparent), pivot, radius), radius, pivot)
            }
        }
    )
}

@Composable
internal fun NornirDashboardMetric(value: String, unit: String = "", secondValue: String = "", secondUnit: String = "") {
    val small = SpanStyle(color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 0.39.em, letterSpacing = 0.sp, fontWeight = FontWeight.Medium)
    BasicText(
        text = buildAnnotatedString {
            append(value)
            if (unit.isNotEmpty()) withStyle(small) { append("  $unit") }
            if (secondValue.isNotEmpty()) {
                withStyle(small) { append("   ×   ") }
                append(secondValue)
                withStyle(small) { append("  $secondUnit") }
            }
        },
        style = MaterialTheme.typography.displayLarge.tabular().copy(
            fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center, letterSpacing = (-1.5).sp
        ),
        autoSize = TextAutoSize.StepBased(minFontSize = 20.sp, maxFontSize = 56.sp, stepSize = 2.sp),
        modifier = Modifier.fillMaxWidth(),
        maxLines = 1
    )
}

@Composable
fun NornirCard(
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(16.dp),
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val shape = RoundedCornerShape(20.dp)
    val baseMod = modifier
        .fillMaxWidth()
        .clip(shape)
        .background(MaterialTheme.colorScheme.surface)
        .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
        .padding(contentPadding)

    Column(modifier = baseMod, content = content)
}

@Composable
fun NornirEmptyState(
    icon: ImageVector,
    tint: Color,
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier,
    actionTitle: String? = null,
    onAction: (() -> Unit)? = null
) {
    NornirCard(
        modifier = modifier,
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 22.dp),
        onClick = if (actionTitle == null) onAction else null
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .background(tint.copy(alpha = 0.12f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = tint,
                    modifier = Modifier.size(28.dp)
                )
            }
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            if (actionTitle != null && onAction != null) {
                Spacer(Modifier.height(2.dp))
                Button(
                    onClick = onAction,
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(containerColor = tint)
                ) {
                    Text(actionTitle)
                }
            }
        }
    }
}

/**
 * Floating luminous pill echoing iOS 26 Liquid Glass floating chrome:
 * subtle tinted translucent gradient, crisp hairline specular border, soft shadow, and spring press scale.
 */
@Composable
fun NornirFloatingPill(
    label: String,
    icon: ImageVector,
    tint: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isDark = isSystemInDarkTheme()
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.94f else 1f,
        animationSpec = spring(dampingRatio = 0.85f, stiffness = 500f),
        label = "pillScale"
    )
    val bgTop = if (isDark) tint.copy(alpha = 0.34f) else tint.copy(alpha = 0.22f)
    val bgBottom = if (isDark) Color(0xDD242428) else Color(0xF0FFFFFF)
    val borderColor = if (isDark) Color.White.copy(alpha = 0.20f) else Color.White.copy(alpha = 0.85f)

    Surface(
        modifier = modifier
            .scale(scale)
            .shadow(10.dp, CircleShape, ambientColor = tint.copy(alpha = 0.25f), spotColor = tint.copy(alpha = 0.25f))
            .clip(CircleShape)
            .background(Brush.verticalGradient(listOf(bgTop, bgBottom)))
            .clickable(interactionSource = interaction, indication = null, onClick = onClick),
        color = Color.Transparent,
        shape = CircleShape,
        border = BorderStroke(1.dp, borderColor)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 18.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = tint,
                modifier = Modifier.size(20.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

@Composable
fun NornirFloatingCircleButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 46.dp
) {
    val isDark = isSystemInDarkTheme()
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.92f else 1f,
        animationSpec = spring(dampingRatio = 0.85f, stiffness = 500f),
        label = "circleScale"
    )
    val fill = if (isDark) Color(0xE026262A) else Color(0xF2FFFFFF)
    val border = if (isDark) Color.White.copy(alpha = 0.18f) else Color.White.copy(alpha = 0.9f)

    Surface(
        modifier = modifier
            .size(size)
            .scale(scale)
            .shadow(8.dp, CircleShape)
            .clip(CircleShape)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick),
        color = fill,
        shape = CircleShape,
        border = BorderStroke(1.dp, border)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
fun NornirSettingsIconBadge(
    icon: ImageVector,
    color: Color,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .size(32.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(
                Brush.verticalGradient(
                    colors = listOf(color.copy(alpha = 0.88f), color)
                )
            ),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = Color.White,
            modifier = Modifier.size(18.dp)
        )
    }
}

/**
 * Blocks vertical leftover scroll/fling inside a ModalBottomSheet body from bubbling up
 * to Material 3's sheet swipe-to-dismiss gesture. Dragging the top handle/header still dismisses smoothly.
 */
@Composable
fun rememberSheetBodyScrollBlocker(): NestedScrollConnection = remember {
    object : NestedScrollConnection {
        override fun onPostScroll(
            consumed: Offset,
            available: Offset,
            source: NestedScrollSource
        ): Offset = Offset(0f, available.y)

        override suspend fun onPostFling(
            consumed: Velocity,
            available: Velocity
        ): Velocity = Velocity(0f, available.y)
    }
}

/**
 * Unified Nornir ModalBottomSheet with zero vertical scroll conflict, safe IME & navigation bar insets,
 * and consistent rounded-top card chrome matching iOS sheets.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NornirModalSheet(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    sheetGesturesEnabled: Boolean = true,
    sheetState: SheetState = rememberModalBottomSheetState(
        skipPartiallyExpanded = true,
        confirmValueChange = { target ->
            if (!sheetGesturesEnabled && target == SheetValue.Hidden) false else true
        }
    ),
    containerColor: Color = MaterialTheme.colorScheme.background,
    content: @Composable ColumnScope.() -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        modifier = modifier,
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        containerColor = containerColor,
        dragHandle = { BottomSheetDefaults.DragHandle() }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding(),
            content = content
        )
    }
}

/**
 * iOS-style filled capsule segmented control (no heavy Material outline borders).
 */
@Composable
fun <T> NornirSegmentedPill(
    options: List<T>,
    selected: T,
    labelFor: (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier
) {
    val isDark = isSystemInDarkTheme()
    val trackColor = if (isDark) Color(0xFF1E1E22) else Color(0xFFE4E4EA)
    val thumbColor = if (isDark) Color(0xFF3A3A40) else Color.White

    Surface(
        modifier = modifier.height(38.dp),
        shape = CircleShape,
        color = trackColor
    ) {
        Row(
            modifier = Modifier.padding(3.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            options.forEach { option ->
                val active = option == selected
                Surface(
                    onClick = { onSelect(option) },
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                    shape = CircleShape,
                    color = if (active) thumbColor else Color.Transparent,
                    shadowElevation = if (active && !isDark) 1.5.dp else 0.dp
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            text = labelFor(option),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                            color = if (active) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

/**
 * Floating capsule bottom navigation bar matching iOS 26 Liquid Glass floating TabView dock.
 */
@Composable
fun <T> NornirFloatingBottomBar(
    tabs: List<T>,
    currentTab: T,
    titleFor: (T) -> String,
    iconFor: (T) -> ImageVector,
    accentFor: (T) -> Color,
    onSelectTab: (T) -> Unit,
    modifier: Modifier = Modifier
) {
    val isDark = isSystemInDarkTheme()
    val dockFill = if (isDark) Color(0xF01C1C20) else Color(0xF5FFFFFF)
    val dockBorder = if (isDark) Color.White.copy(alpha = 0.14f) else Color.Black.copy(alpha = 0.06f)
    val activePillBg = if (isDark) Color.White.copy(alpha = 0.12f) else Color(0xFFEBEBF0)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .background(Brush.verticalGradient(listOf(
                MaterialTheme.colorScheme.background.copy(alpha = 0f),
                MaterialTheme.colorScheme.background,
                MaterialTheme.colorScheme.background
            )))
            .navigationBarsPadding()
            .padding(horizontal = 24.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            modifier = Modifier
                .widthIn(max = 320.dp)
                .fillMaxWidth()
                .shadow(
                    elevation = if (isDark) 10.dp else 14.dp,
                    shape = CircleShape,
                    ambientColor = Color.Black.copy(alpha = if (isDark) 0.45f else 0.14f),
                    spotColor = Color.Black.copy(alpha = if (isDark) 0.45f else 0.14f)
                ),
            shape = CircleShape,
            color = dockFill,
            border = BorderStroke(0.8.dp, dockBorder)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                tabs.forEach { tab ->
                    val selected = tab == currentTab
                    val accent = accentFor(tab)
                    val contentColor = if (selected) accent else MaterialTheme.colorScheme.onSurface
                    val interaction = remember { MutableInteractionSource() }
                    val pressed by interaction.collectIsPressedAsState()
                    val scale by animateFloatAsState(
                        targetValue = if (pressed) 0.94f else 1f,
                        animationSpec = spring(dampingRatio = 0.85f, stiffness = 520f),
                        label = "tabScale"
                    )

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .scale(scale)
                            .clip(CircleShape)
                            .background(if (selected) activePillBg else Color.Transparent)
                            .clickable(
                                interactionSource = interaction,
                                indication = null,
                                onClick = { onSelectTab(tab) }
                            )
                            .padding(vertical = 7.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Icon(
                                imageVector = iconFor(tab),
                                contentDescription = titleFor(tab),
                                tint = contentColor,
                                modifier = Modifier.size(22.dp)
                            )
                            Text(
                                text = titleFor(tab),
                                fontSize = 11.sp,
                                lineHeight = 13.sp,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                color = contentColor
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun NornirFloatingSecondaryPill(
    label: String,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isDark = isSystemInDarkTheme()
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.94f else 1f,
        animationSpec = spring(dampingRatio = 0.85f, stiffness = 500f),
        label = "secondaryPillScale"
    )
    val fill = if (isDark) Color(0xE026262A) else Color(0xF2FFFFFF)
    val border = if (isDark) Color.White.copy(alpha = 0.18f) else Color.White.copy(alpha = 0.9f)

    Surface(
        modifier = modifier
            .scale(scale)
            .shadow(8.dp, CircleShape)
            .clip(CircleShape)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick),
        color = fill,
        shape = CircleShape,
        border = BorderStroke(1.dp, border)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.size(18.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}
