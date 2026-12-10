package com.example.ui.components
import androidx.compose.ui.text.style.TextOverflow

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.example.ui.theme.ActiveVisualThemeState
import com.example.ui.theme.AppThemeBorderWidth
import com.example.ui.theme.AppThemeCardShape
import com.example.ui.theme.AppThemeSubCardCornerRadius
import com.example.ui.theme.AppThemeSubCardShape
import com.example.ui.theme.BorderSubtle
import com.example.ui.theme.ObsidianBackground
import com.example.ui.theme.OnAccentPrimary
import com.example.ui.theme.RobotoMonoFontFamily
import com.example.ui.theme.SurfaceDark
import com.example.ui.theme.SurfaceElevated
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.WhaleGold
import com.example.ui.theme.appTheme3dGlossPill
import com.example.ui.theme.appThemeTactileSurface
import com.example.ui.theme.effectiveIsLight
import kotlin.math.roundToInt

private val FloatingButtonDiameter = 52.dp
private val FloatingWorkspaceEdgeMargin = 8.dp

/**
 * Clean pass-through container replacing the legacy floating 3D orb overlay so screens render
 * cleanly without floating edge bubbles blocking text or actions.
 */
@Suppress("UNUSED_PARAMETER")
@Composable
fun DraggableHubMenuContainer(
    xFraction: Float,
    yFraction: Float,
    onPositionCommitted: (Float, Float) -> Unit,
    icon: ImageVector,
    accentColor: Color,
    buttonTestTag: String,
    buttonContentDescription: String,
    menuExpanded: Boolean,
    onToggleMenu: () -> Unit,
    onDismissMenu: () -> Unit,
    modifier: Modifier = Modifier,
    badgeText: String? = null,
    badgeColor: Color = accentColor,
    badgeTextColor: Color = OnAccentPrimary,
    badgeTestTag: String = "floating_hub_menu_badge",
    menuMaxHeight: Dp = 460.dp,
    menuContent: @Composable ColumnScope.() -> Unit,
    content: @Composable () -> Unit
) {
    Box(modifier = modifier.fillMaxSize()) {
        content()
    }
}

@Composable
fun HubFloatingMenuHeaderBanner(
    hubLabel: String,
    activeSummary: String,
    accentColor: Color,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 4.dp)
            .clip(AppThemeSubCardShape)
            .appTheme3dGlossPill(
                containerColor = SurfaceDark,
                accentColor = accentColor,
                cornerRadius = AppThemeSubCardCornerRadius,
                isSelected = true
            )
            .padding(horizontal = 10.dp, vertical = 8.dp)
            .testTag("floating_menu_current_view_banner"),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(
            text = "$hubLabel • CURRENT VIEW",
            color = accentColor,
            fontFamily = RobotoMonoFontFamily,
            fontWeight = FontWeight.ExtraBold,
            fontSize = 14.sp,
            softWrap = true
        )
        Text(
            text = activeSummary,
            color = TextPrimary,
            fontFamily = RobotoMonoFontFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 14.sp,
            softWrap = true
        )
    }
    HorizontalDivider(
        color = BorderSubtle.copy(alpha = 0.65f),
        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
    )
}

/**
 * Shared spherical 3D Floating Auto-Up Orb for resuming live stream auto-scroll and jumping to item 0
 * in Radar and Alerts feeds. Matches the floating hub menu orb's 360-degree circular bevel rim,
 * floating shadow elevation, radial core depth, bottom crescent shadow, and calibrated medium gloss.
 */
@Composable
fun ResumeAutoScroll3dFloatingOrb(
    onClick: () -> Unit,
    testTag: String,
    accentColor: Color = WhaleGold,
    contentDescription: String = "Resume Auto-Scroll & Jump to Top",
    modifier: Modifier = Modifier
) {
    val activeTheme = ActiveVisualThemeState.currentTheme
    val isLight = activeTheme.effectiveIsLight()
    val baseOrbSurface = SurfaceElevated
    val deepOrbCore = ObsidianBackground

    Box(
        modifier = modifier
            .size(48.dp)
            .minimumInteractiveComponentSize()
    ) {
        Surface(
            shape = CircleShape,
            color = Color.Transparent,
            shadowElevation = 11.dp,
            modifier = Modifier
                .fillMaxSize()
                .clip(CircleShape)
                .clickable { onClick() }
                .semantics {
                    role = Role.Button
                    this.contentDescription = contentDescription
                }
                .testTag(testTag)
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .fillMaxSize()
                    .drawWithCache {
                        val w = size.width
                        val h = size.height
                        val domePath = Path().apply {
                            moveTo(0f, 0f)
                            lineTo(w, 0f)
                            lineTo(w, h * 0.42f)
                            quadraticTo(w * 0.5f, h * 0.64f, 0f, h * 0.46f)
                            close()
                        }
                        val coreBrush = Brush.radialGradient(
                            colors = listOf(
                                accentColor.copy(alpha = 0.36f),
                                baseOrbSurface.copy(alpha = 0.98f),
                                deepOrbCore.copy(alpha = if (isLight) 0.90f else 0.98f)
                            ),
                            center = Offset(w * 0.34f, h * 0.28f),
                            radius = w * 0.80f
                        )
                        val glassStreakBrush = Brush.linearGradient(
                            colorStops = arrayOf(
                                0.0f to Color.White.copy(alpha = 0.18f),
                                0.36f to Color.Transparent,
                                0.56f to accentColor.copy(alpha = 0.16f),
                                1.0f to Color.Transparent
                            ),
                            start = Offset.Zero,
                            end = Offset(w, h)
                        )
                        val domeBrush = Brush.verticalGradient(
                            colors = listOf(
                                Color.White.copy(alpha = if (isLight) 0.48f else 0.32f),
                                Color.White.copy(alpha = 0.09f),
                                Color.Transparent
                            ),
                            startY = 0f,
                            endY = h * 0.62f
                        )
                        val bottomLipBrush = Brush.verticalGradient(
                            colors = listOf(
                                Color.Transparent,
                                Color.Black.copy(alpha = if (isLight) 0.28f else 0.72f)
                            ),
                            startY = h * 0.68f,
                            endY = h
                        )
                        val rimBrush = Brush.linearGradient(
                            colors = listOf(
                                Color.White.copy(alpha = 0.95f),
                                accentColor,
                                Color.Black.copy(alpha = if (isLight) 0.35f else 0.78f)
                            ),
                            start = Offset.Zero,
                            end = Offset(w, h)
                        )
                        val strokeWidth = 1.9.dp.toPx()

                        onDrawBehind {
                            drawRect(brush = coreBrush)
                            drawRect(brush = glassStreakBrush)
                            drawPath(path = domePath, brush = domeBrush)
                            drawCircle(
                                color = Color.White.copy(alpha = if (isLight) 0.52f else 0.38f),
                                radius = w * 0.09f,
                                center = Offset(w * 0.30f, h * 0.22f)
                            )
                            drawRect(
                                brush = bottomLipBrush,
                                topLeft = Offset(0f, h * 0.68f),
                                size = Size(w, h * 0.32f)
                            )
                            drawCircle(
                                brush = rimBrush,
                                radius = (minOf(w, h) - strokeWidth) * 0.5f,
                                center = Offset(w * 0.5f, h * 0.5f),
                                style = Stroke(width = strokeWidth)
                            )
                        }
                    }
            ) {
                Icon(
                    imageVector = Icons.Default.ArrowUpward,
                    contentDescription = null,
                    tint = accentColor,
                    modifier = Modifier.size(21.dp)
                )
            }
        }
    }
}

