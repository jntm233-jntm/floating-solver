package com.jntm233.solver.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Immutable
data class AppPalette(
    val background: Color,
    val surface: Color,
    val surfaceAlt: Color,
    val field: Color,
    val primary: Color,
    val onPrimary: Color,
    val primarySoft: Color,
    val text: Color,
    val textSecondary: Color,
    val outline: Color,
    val success: Color,
    val successSoft: Color,
    val warning: Color,
    val warningSoft: Color,
    val danger: Color,
    val dangerSoft: Color,
    val gradientStart: Color,
    val gradientEnd: Color,
    val isDark: Boolean
)

private val LightPalette = AppPalette(
    background = Color(0xFFF4F6FB),
    surface = Color.White,
    surfaceAlt = Color(0xFFF7F9FE),
    field = Color(0xFFF3F5FA),
    primary = Color(0xFF3F6BF5),
    onPrimary = Color.White,
    primarySoft = Color(0xFFEAF0FF),
    text = Color(0xFF101828),
    textSecondary = Color(0xFF6B7890),
    outline = Color(0xFFE5EAF3),
    success = Color(0xFF16A36A),
    successSoft = Color(0xFFE7F7EF),
    warning = Color(0xFFD98A0B),
    warningSoft = Color(0xFFFFF4DC),
    danger = Color(0xFFE05252),
    dangerSoft = Color(0xFFFDECEC),
    gradientStart = Color(0xFF3F6BF5),
    gradientEnd = Color(0xFF7B8CFF),
    isDark = false
)

private val DarkPalette = AppPalette(
    background = Color(0xFF0B1020),
    surface = Color(0xFF141B2E),
    surfaceAlt = Color(0xFF1A2338),
    field = Color(0xFF1C2840),
    primary = Color(0xFF86A2FF),
    onPrimary = Color(0xFF0A1535),
    primarySoft = Color(0xFF1E2D55),
    text = Color(0xFFF1F5FF),
    textSecondary = Color(0xFF98A7C7),
    outline = Color(0xFF26324D),
    success = Color(0xFF4ADE9A),
    successSoft = Color(0xFF15352B),
    warning = Color(0xFFF5BB55),
    warningSoft = Color(0xFF3A2E17),
    danger = Color(0xFFFF8585),
    dangerSoft = Color(0xFF3D1F25),
    gradientStart = Color(0xFF2F55D4),
    gradientEnd = Color(0xFF5B6FE8),
    isDark = true
)

val LocalAppPalette = staticCompositionLocalOf { LightPalette }

val AppColors: AppPalette
    @Composable get() = LocalAppPalette.current

private val SolverTypography = Typography(
    titleLarge = TextStyle(fontSize = 24.sp, lineHeight = 30.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.3).sp),
    titleMedium = TextStyle(fontSize = 17.sp, lineHeight = 23.sp, fontWeight = FontWeight.SemiBold),
    titleSmall = TextStyle(fontSize = 15.sp, lineHeight = 21.sp, fontWeight = FontWeight.SemiBold),
    bodyLarge = TextStyle(fontSize = 15.sp, lineHeight = 23.sp),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 21.sp),
    bodySmall = TextStyle(fontSize = 12.sp, lineHeight = 17.sp),
    labelLarge = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold),
    labelMedium = TextStyle(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium),
    labelSmall = TextStyle(fontSize = 11.sp, lineHeight = 15.sp, fontWeight = FontWeight.Medium)
)

@Composable
fun SolverTheme(dark: Boolean, content: @Composable () -> Unit) {
    val palette = if (dark) DarkPalette else LightPalette
    val scheme = if (dark) {
        darkColorScheme(
            primary = palette.primary, onPrimary = palette.onPrimary, primaryContainer = palette.primarySoft,
            onPrimaryContainer = palette.text, background = palette.background, surface = palette.surface,
            surfaceVariant = palette.surfaceAlt, onSurface = palette.text, onSurfaceVariant = palette.textSecondary,
            outline = palette.outline, error = palette.danger
        )
    } else {
        lightColorScheme(
            primary = palette.primary, onPrimary = palette.onPrimary, primaryContainer = palette.primarySoft,
            onPrimaryContainer = palette.text, background = palette.background, surface = palette.surface,
            surfaceVariant = palette.surfaceAlt, onSurface = palette.text, onSurfaceVariant = palette.textSecondary,
            outline = palette.outline, error = palette.danger
        )
    }
    CompositionLocalProvider(LocalAppPalette provides palette) {
        MaterialTheme(colorScheme = scheme, typography = SolverTypography, content = content)
    }
}

@Composable
fun SolCard(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(22.dp),
    color: Color = AppColors.surface,
    padding: PaddingValues = PaddingValues(18.dp),
    onClick: (() -> Unit)? = null,
    content: @Composable () -> Unit
) {
    val c = AppColors
    val base = modifier.clip(shape)
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (onClick != null && pressed) 0.975f else 1f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMediumLow),
        label = "cardPress"
    )
    val indication = LocalIndication.current
    val clickable = if (onClick != null) {
        Modifier
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .clickable(interactionSource = interaction, indication = indication, onClick = onClick)
    } else Modifier
    Surface(
        modifier = base.then(clickable),
        shape = shape,
        color = color,
        border = BorderStroke(1.dp, c.outline),
        shadowElevation = 0.dp,
        tonalElevation = 0.dp
    ) {
        Box(Modifier.padding(padding)) { content() }
    }
}

@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        modifier = modifier.padding(start = 4.dp, bottom = 8.dp),
        color = AppColors.textSecondary,
        fontSize = 12.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.4.sp
    )
}

@Composable
fun Segmented(
    options: List<String>,
    selected: String,
    modifier: Modifier = Modifier,
    onSelect: (String) -> Unit
) {
    val c = AppColors
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(13.dp))
            .background(c.field)
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        options.forEach { option ->
            val active = option == selected
            val bg by animateColorAsState(
                targetValue = if (active) c.surface else Color.Transparent,
                animationSpec = tween(220), label = "segBg"
            )
            val fg by animateColorAsState(
                targetValue = if (active) c.primary else c.textSecondary,
                animationSpec = tween(220), label = "segFg"
            )
            val scale by animateFloatAsState(
                targetValue = if (active) 1f else 0.95f,
                animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
                label = "segScale"
            )
            val interaction = remember(option) { MutableInteractionSource() }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .graphicsLayer { scaleX = scale; scaleY = scale }
                    .clip(RoundedCornerShape(10.dp))
                    .background(bg)
                    .clickable(
                        interactionSource = interaction,
                        indication = null
                    ) { onSelect(option) }
                    .padding(vertical = 8.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = option,
                    color = fg,
                    fontSize = 13.sp,
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                    textAlign = TextAlign.Center
                )
            }
        }
    }
}

@Composable
fun AppSwitch(checked: Boolean, onCheckedChange: (Boolean) -> Unit, enabled: Boolean = true) {
    val c = AppColors
    Switch(
        checked = checked,
        onCheckedChange = onCheckedChange,
        enabled = enabled,
        colors = SwitchDefaults.colors(
            checkedThumbColor = Color.White,
            checkedTrackColor = c.primary,
            uncheckedThumbColor = c.textSecondary,
            uncheckedTrackColor = c.field,
            uncheckedBorderColor = c.outline
        )
    )
}

@Composable
fun PrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    container: Color = AppColors.primary,
    content: Color = AppColors.onPrimary,
    height: Dp = 52.dp,
    leading: (@Composable RowScope.() -> Unit)? = null
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (enabled && pressed) 0.965f else 1f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
        label = "btnPress"
    )
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.graphicsLayer { scaleX = scale; scaleY = scale }.height(height),
        interactionSource = interaction,
        shape = RoundedCornerShape(16.dp),
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 0.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = container,
            contentColor = content,
            disabledContainerColor = container.copy(alpha = 0.35f),
            disabledContentColor = content.copy(alpha = 0.6f)
        )
    ) {
        if (leading != null) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                leading()
                Text(text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            }
        } else {
            Text(text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
fun Dot(color: Color, size: Dp = 8.dp) {
    Box(
        Modifier
            .size(size)
            .clip(CircleShape)
            .background(color)
    )
}

@Composable
fun StatusChip(text: String, dot: Color, modifier: Modifier = Modifier) {
    val c = AppColors
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(c.surfaceAlt)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Dot(dot, 6.dp)
        Text(text, color = c.text, fontSize = 12.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
fun CircleIconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 42.dp,
    content: @Composable () -> Unit
) {
    val c = AppColors
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.88f else 1f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
        label = "iconPress"
    )
    val bg by animateColorAsState(if (pressed) c.primarySoft else c.surface, tween(160), label = "iconBg")
    Box(
        modifier = modifier
            .size(size)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .clip(CircleShape)
            .background(bg)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center
    ) { content() }
}

@Composable
fun ThinDivider(modifier: Modifier = Modifier) {
    Box(
        modifier
            .fillMaxWidth()
            .height(1.dp)
            .background(AppColors.outline)
    )
}

@Composable
fun ToggleRow(
    title: String,
    subtitle: String?,
    checked: Boolean,
    modifier: Modifier = Modifier,
    onCheckedChange: (Boolean) -> Unit
) {
    val c = AppColors
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = c.text, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            if (!subtitle.isNullOrBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(subtitle, color = c.textSecondary, fontSize = 12.sp, lineHeight = 17.sp)
            }
        }
        AppSwitch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
