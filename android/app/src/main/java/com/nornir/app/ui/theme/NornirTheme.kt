package com.nornir.app.ui.theme

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.nornir.app.data.local.ExpenseCategory
import com.nornir.app.data.local.MealType

object NornirColors {
    // WCAG AA accessible interactive accents for Light Mode while staying rich in Dark Mode
    val TrainAccent = Color(0xFF147357)
    val TrainFilledAccent = Color(0xFF147357)
    val MealsAccent = Color(0xFFB55309)
    val SpendAccent = Color(0xFF3854C2)

    val ProteinColor = Color(0xFF0E827F)
    val CarbsColor = Color(0xFF2563EB)
    val FatColor = Color(0xFFC25E0A)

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
    val base = if (darkTheme) DarkColors else LightColors
    MaterialTheme(
        colorScheme = base.copy(
            primary = accentColor,
            secondary = accentColor,
            secondaryContainer = accentColor.copy(alpha = if (darkTheme) 0.24f else 0.14f),
            onSecondaryContainer = if (darkTheme) Color.White else accentColor,
            primaryContainer = accentColor.copy(alpha = if (darkTheme) 0.24f else 0.14f),
            onPrimaryContainer = if (darkTheme) Color.White else accentColor
        ),
        content = content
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
            .size(36.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(color),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = Color.White,
            modifier = Modifier.size(20.dp)
        )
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
