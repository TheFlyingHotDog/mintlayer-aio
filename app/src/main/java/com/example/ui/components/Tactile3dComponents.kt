package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.AppVisualTheme
import com.example.ui.theme.ActiveVisualThemeState
import com.example.ui.theme.AppHeadingFontFamily
import com.example.ui.theme.AppThemeBorderWidth
import com.example.ui.theme.AppThemeCardShape
import com.example.ui.theme.AppThemeChipCornerRadius
import com.example.ui.theme.AppThemeNavPillCornerRadius
import com.example.ui.theme.AppThemeSubCardCornerRadius
import com.example.ui.theme.AppThemeSubCardShape
import com.example.ui.theme.BorderSubtle
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.OnAccentPrimary
import com.example.ui.theme.RobotoMonoFontFamily
import com.example.ui.theme.SurfaceDark
import com.example.ui.theme.SurfaceElevated
import com.example.ui.theme.SurfaceRecessed
import com.example.ui.theme.TABULAR_NUMERALS_FEATURE_SETTINGS
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.appTheme3dGlossPill
import com.example.ui.theme.appTheme3dSunkenWell
import com.example.ui.theme.appThemeTactileSurface
import com.example.ui.theme.isChromostereopsis

/**
 * Animates a physical tactile press-down fraction (`0f` resting -> `1f` pressed) backed by a
 * [MutableInteractionSource]. Pass `{ pressState.value }` to [appTheme3dGlossPill] so only the
 * draw phase updates during press without recomposing or reallocating brushes.
 */
@Composable
fun rememberTactilePressProgress(
    interactionSource: MutableInteractionSource
): State<Float> {
    val isPressed by interactionSource.collectIsPressedAsState()
    return animateFloatAsState(
        targetValue = if (isPressed) 1f else 0f,
        animationSpec = spring(
            dampingRatio = 0.72f,
            stiffness = Spring.StiffnessHigh
        ),
        label = "tactile3dPressProgress"
    )
}

/**
 * Plane +1: Floating sculpted 3D Elevated Card with bottom bevel/ledge, subtle top specular rim
 * highlight, soft ambient/spot shadows, clean inner sheen, and generous breathing room.
 */
@Composable
fun Elevated3dCard(
    modifier: Modifier = Modifier,
    accentColor: Color = Color.Unspecified,
    containerColor: Color = SurfaceDark,
    shape: Shape = AppThemeCardShape,
    contentPadding: PaddingValues? = null,
    verticalSpacing: Dp? = null,
    theme: AppVisualTheme = ActiveVisualThemeState.currentTheme,
    content: @Composable ColumnScope.() -> Unit
) {
    val spacing = currentCardSpacing()
    val effectivePadding = contentPadding ?: PaddingValues(
        start = spacing.cardInternalPadding,
        end = spacing.cardInternalPadding,
        top = spacing.cardInternalPadding,
        bottom = spacing.cardInternalPadding + 2.dp
    )
    val effectiveGap = verticalSpacing ?: spacing.sectionSpacing
    val borderTint = when {
        theme.isChromostereopsis() -> BorderSubtle
        accentColor != Color.Unspecified -> accentColor.copy(alpha = 0.42f)
        else -> BorderSubtle.copy(alpha = 0.85f)
    }

    Surface(
        color = containerColor,
        shape = shape,
        border = BorderStroke(AppThemeBorderWidth, borderTint),
        modifier = modifier
            .fillMaxWidth()
            .appThemeTactileSurface(
                shape = shape,
                theme = theme,
                accentColor = accentColor
            )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(effectivePadding),
            verticalArrangement = Arrangement.spacedBy(effectiveGap),
            content = content
        )
    }
}

/**
 * Plane -1: Carved 3D Recessed Container / Sunken Well for balance boxes, address wells,
 * search bars, and stat sub-cards.
 */
@Composable
fun Recessed3dWell(
    modifier: Modifier = Modifier,
    containerColor: Color = SurfaceRecessed,
    accentColor: Color = NeonCyan,
    cornerRadius: Dp = AppThemeSubCardCornerRadius,
    contentPadding: PaddingValues = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
    theme: AppVisualTheme = ActiveVisualThemeState.currentTheme,
    content: @Composable BoxScope.() -> Unit
) {
    val shape = RoundedCornerShape(cornerRadius)
    Box(
        modifier = modifier
            .clip(shape)
            .appTheme3dSunkenWell(
                containerColor = containerColor,
                accentColor = accentColor,
                cornerRadius = cornerRadius,
                theme = theme
            )
            .padding(contentPadding),
        content = content
    )
}

/**
 * Plane +2: Tactile Pill-Shaped 3D Primary Action Button with physical press-down animation
 * (reducing ledge height and shifting vertical offset on press).
 */
@Composable
fun Tactile3dButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    containerColor: Color = NeonCyan,
    contentColor: Color = OnAccentPrimary,
    accentColor: Color = containerColor,
    cornerRadius: Dp = AppThemeNavPillCornerRadius,
    minHeight: Dp = 48.dp,
    contentPadding: PaddingValues = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
    theme: AppVisualTheme = ActiveVisualThemeState.currentTheme,
    content: @Composable RowScope.() -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressProgress = rememberTactilePressProgress(interactionSource)
    val effectiveBg = if (enabled) containerColor else SurfaceElevated
    val effectiveContent = if (enabled) contentColor else TextSecondary
    val shape = RoundedCornerShape(cornerRadius)

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .defaultMinSize(minHeight = minHeight)
            .alpha(if (enabled) 1f else 0.56f)
            .clip(shape)
            .appTheme3dGlossPill(
                containerColor = effectiveBg,
                accentColor = if (enabled) accentColor else BorderSubtle,
                cornerRadius = cornerRadius,
                isSelected = enabled,
                theme = theme,
                pressProgressProvider = { if (enabled) pressProgress.value else 0f }
            )
            .clickable(
                enabled = enabled,
                interactionSource = interactionSource,
                indication = null,
                role = Role.Button,
                onClick = onClick
            )
            .padding(contentPadding)
    ) {
        CompositionLocalProvider(LocalContentColor provides effectiveContent) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                content = content
            )
        }
    }
}

/**
 * Plane +2: Tactile 3D Secondary / Outlined Action Button on elevated theme surface with press-down motion.
 */
@Composable
fun Tactile3dOutlinedButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    accentColor: Color = NeonCyan,
    containerColor: Color = SurfaceElevated,
    cornerRadius: Dp = AppThemeNavPillCornerRadius,
    minHeight: Dp = 48.dp,
    contentPadding: PaddingValues = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
    theme: AppVisualTheme = ActiveVisualThemeState.currentTheme,
    content: @Composable RowScope.() -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressProgress = rememberTactilePressProgress(interactionSource)
    val shape = RoundedCornerShape(cornerRadius)
    val effectiveContent = if (enabled) accentColor else TextSecondary

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .defaultMinSize(minHeight = minHeight)
            .alpha(if (enabled) 1f else 0.55f)
            .clip(shape)
            .appTheme3dGlossPill(
                containerColor = containerColor,
                accentColor = if (enabled) accentColor else BorderSubtle,
                cornerRadius = cornerRadius,
                isSelected = false,
                theme = theme,
                pressProgressProvider = { if (enabled) pressProgress.value else 0f }
            )
            .clickable(
                enabled = enabled,
                interactionSource = interactionSource,
                indication = null,
                role = Role.Button,
                onClick = onClick
            )
            .padding(contentPadding)
    ) {
        CompositionLocalProvider(LocalContentColor provides effectiveContent) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                content = content
            )
        }
    }
}

/**
 * Plane +2: Tactile 3D Selectable Pill / Mode Tab / Filter Chip with animated color transition
 * and physical press-down motion.
 */
@Composable
fun Tactile3dPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    accentColor: Color = NeonCyan,
    selectedContentColor: Color = OnAccentPrimary,
    unselectedContainerColor: Color = SurfaceDark,
    cornerRadius: Dp = AppThemeChipCornerRadius,
    minHeight: Dp = 42.dp,
    fontSize: TextUnit = 12.sp,
    leadingIcon: Mintlayer3dIconKind? = null,
    leadingContent: (@Composable () -> Unit)? = null,
    roleOverride: Role = Role.Tab,
    theme: AppVisualTheme = ActiveVisualThemeState.currentTheme
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressProgress = rememberTactilePressProgress(interactionSource)
    val bgColor by animateColorAsState(
        targetValue = if (selected) accentColor else unselectedContainerColor,
        animationSpec = tween(durationMillis = 180),
        label = "tactile3dPillBg"
    )
    val fgColor = if (selected) selectedContentColor else TextSecondary
    val shape = RoundedCornerShape(cornerRadius)

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .defaultMinSize(minHeight = minHeight)
            .clip(shape)
            .appTheme3dGlossPill(
                containerColor = bgColor,
                accentColor = accentColor,
                cornerRadius = cornerRadius,
                isSelected = selected,
                theme = theme,
                pressProgressProvider = { pressProgress.value }
            )
            .semantics {
                role = roleOverride
                this.selected = selected
            }
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            )
            .padding(horizontal = 10.dp, vertical = 7.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally)
        ) {
            if (leadingContent != null) {
                leadingContent()
            } else if (leadingIcon != null) {
                Mintlayer3dIcon(
                    kind = leadingIcon,
                    size = 15.dp,
                    accentColor = if (selected) selectedContentColor else accentColor,
                    theme = theme
                )
            }
            Text(
                text = label,
                color = fgColor,
                fontFamily = RobotoMonoFontFamily,
                fontWeight = if (selected) FontWeight.Black else FontWeight.Bold,
                fontSize = fontSize,
                lineHeight = (fontSize.value + 3f).sp,
                softWrap = true,
                textAlign = TextAlign.Center
            )
        }
    }
}

/**
 * Plane +2: Tactile 3D square/rounded icon action button (`44dp+`) with press-down motion.
 */
@Composable
fun Tactile3dIconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    isActive: Boolean = false,
    accentColor: Color = NeonCyan,
    containerColor: Color = SurfaceElevated,
    cornerRadius: Dp = AppThemeSubCardCornerRadius,
    minSize: Dp = 44.dp,
    onClickLabel: String? = null,
    theme: AppVisualTheme = ActiveVisualThemeState.currentTheme,
    content: @Composable BoxScope.() -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressProgress = rememberTactilePressProgress(interactionSource)
    val shape = RoundedCornerShape(cornerRadius)
    val resolvedBg = if (isActive) accentColor.copy(alpha = 0.20f) else containerColor

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .defaultMinSize(minWidth = minSize, minHeight = minSize)
            .alpha(if (enabled) 1f else 0.52f)
            .clip(shape)
            .appTheme3dGlossPill(
                containerColor = resolvedBg,
                accentColor = if (isActive) accentColor else accentColor.copy(alpha = 0.65f),
                cornerRadius = cornerRadius,
                isSelected = isActive,
                theme = theme,
                pressProgressProvider = { if (enabled) pressProgress.value else 0f }
            )
            .clickable(
                enabled = enabled,
                interactionSource = interactionSource,
                indication = null,
                role = Role.Button,
                onClickLabel = onClickLabel,
                onClick = onClick
            )
            .padding(horizontal = 8.dp, vertical = 6.dp),
        content = content
    )
}

/**
 * Unified polished section header combining a 3D sculpted icon badge, bold display heading,
 * softly muted subtitle, and optional trailing status pill or action button.
 */
@Composable
fun Tactile3dSectionHeader(
    title: String,
    iconKind: Mintlayer3dIconKind,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    accentColor: Color = NeonCyan,
    titleColor: Color = TextPrimary,
    statusDotColor: Color? = null,
    trailing: (@Composable () -> Unit)? = null
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier
                .weight(1f)
                .padding(end = if (trailing != null) 8.dp else 0.dp)
        ) {
            Mintlayer3dIconBadge(
                kind = iconKind,
                badgeSize = 36.dp,
                iconSize = 20.dp,
                accentColor = accentColor,
                statusDotColor = statusDotColor
            )
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = title,
                    color = titleColor,
                    fontFamily = AppHeadingFontFamily,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 15.sp,
                    lineHeight = 19.sp,
                    softWrap = true
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        color = TextSecondary,
                        fontFamily = RobotoMonoFontFamily,
                        fontSize = 12.sp,
                        lineHeight = 16.sp,
                        softWrap = true
                    )
                }
            }
        }
        trailing?.invoke()
    }
}

/**
 * High-scannability KPI value text with tabular numerals (`tnum`) so balances, APY, Block Height,
 * and Pool Stake figures align cleanly and never jitter horizontally on live refresh ticks.
 */
@Composable
fun TabularKpiText(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = TextPrimary,
    fontSize: TextUnit = 20.sp,
    fontWeight: FontWeight = FontWeight.Black,
    textAlign: TextAlign? = null
) {
    Text(
        text = text,
        color = color,
        fontFamily = RobotoMonoFontFamily,
        fontWeight = fontWeight,
        fontSize = fontSize,
        textAlign = textAlign,
        softWrap = true,
        style = TextStyle(
            fontFeatureSettings = TABULAR_NUMERALS_FEATURE_SETTINGS,
            letterSpacing = (-0.25).sp
        ),
        modifier = modifier
    )
}
