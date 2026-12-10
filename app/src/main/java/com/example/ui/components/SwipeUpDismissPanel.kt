package com.example.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.BorderSubtle
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.ObsidianBackground
import com.example.ui.theme.RobotoMonoFontFamily
import com.example.ui.theme.SurfaceDark
import com.example.ui.theme.TextSecondary
import kotlinx.coroutines.launch

/**
 * Full-height top dropdown container that dismisses ONLY when deliberately dragged upward
 * from the pinned bottom handle bar (`handleTestTag`).
 *
 * Content scrolling and flicking inside the panel body are 100% isolated from panel dismissal
 * so reading or scrolling through Sentiment and Heatmap telemetry can never accidentally flick
 * the window shut.
 */
class SwipeUpDismissController internal constructor(
    private val dismissDragThresholdPx: Float,
    private val dragVisualDamping: Float,
    private val onTriggerDismiss: () -> Unit,
    private val onSnapBack: (Float) -> Unit
) {
    var rawHandleDragPx by mutableFloatStateOf(0f)
        internal set

    val visualOffsetPx: Float
        get() = (rawHandleDragPx * dragVisualDamping).coerceAtMost(0f)

    private var dismissed by mutableStateOf(false)

    fun onHandleVerticalDrag(dragAmountPx: Float) {
        if (dismissed) return
        rawHandleDragPx = (rawHandleDragPx + dragAmountPx).coerceAtMost(0f)
    }

    fun finishHandleGesture(): Boolean {
        if (dismissed) return true
        val draggedEnough = -rawHandleDragPx >= dismissDragThresholdPx
        return if (draggedEnough) {
            dismissed = true
            onTriggerDismiss()
            true
        } else {
            if (rawHandleDragPx < 0f) {
                val startVisualOffset = visualOffsetPx
                rawHandleDragPx = 0f
                onSnapBack(startVisualOffset)
            }
            false
        }
    }
}

/**
 * Retained as a no-op modifier so header zones inside Sentiment/Heatmap never trigger accidental
 * swipe-up dismissal—dismissal is strictly isolated to the dedicated bottom handle bar.
 */
@Suppress("UNUSED_PARAMETER")
fun Modifier.swipeUpHeaderZone(controller: SwipeUpDismissController?): Modifier = this

@Composable
fun SwipeUpDismissDropdownPanel(
    onDismiss: () -> Unit,
    panelTestTag: String,
    handleTestTag: String,
    accentColor: Color = NeonCyan,
    modifier: Modifier = Modifier,
    content: @Composable (SwipeUpDismissController) -> Unit
) {
    val density = LocalDensity.current
    // Requires a deliberate >= 84dp post-slop (~100dp total thumb travel) upward pull directly
    // from the bottom handle bar, with zero scroll-momentum or velocity hair-trigger.
    val dismissDragThresholdPx = with(density) { 84.dp.toPx() }
    val currentOnDismiss by rememberUpdatedState(onDismiss)
    val coroutineScope = rememberCoroutineScope()
    val settleAnimatable = remember { Animatable(0f) }

    val controller = remember(dismissDragThresholdPx) {
        SwipeUpDismissController(
            dismissDragThresholdPx = dismissDragThresholdPx,
            dragVisualDamping = 0.75f,
            onTriggerDismiss = { currentOnDismiss() },
            onSnapBack = { fromVisualOffset ->
                coroutineScope.launch {
                    settleAnimatable.snapTo(fromVisualOffset)
                    settleAnimatable.animateTo(
                        targetValue = 0f,
                        animationSpec = spring(
                            dampingRatio = Spring.DampingRatioNoBouncy,
                            stiffness = Spring.StiffnessMediumLow
                        )
                    )
                }
            }
        )
    }

    val effectiveOffsetY = if (controller.rawHandleDragPx < 0f) {
        controller.visualOffsetPx
    } else {
        settleAnimatable.value
    }
    val panelAlpha = (1f - (-effectiveOffsetY / (dismissDragThresholdPx * 3.5f))).coerceIn(0.45f, 1f)

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(ObsidianBackground)
            .semantics {
                customActions = listOf(
                    CustomAccessibilityAction("Swipe up on bottom bar to hide") {
                        currentOnDismiss()
                        true
                    }
                )
            }
            .testTag(panelTestTag)
    ) {
        // 1. Visual sheet (content + visual bottom handle bar) translating smoothly with damped drag
        Column(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    translationY = effectiveOffsetY
                    alpha = panelAlpha
                }
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                content(controller)
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 50.dp)
                    .background(SurfaceDark)
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                HorizontalDivider(
                    color = BorderSubtle.copy(alpha = 0.75f),
                    thickness = 1.dp,
                    modifier = Modifier.padding(bottom = 4.dp)
                )
                Box(
                    modifier = Modifier
                        .width(46.dp)
                        .height(4.dp)
                        .clip(CircleShape)
                        .background(accentColor.copy(alpha = 0.85f))
                )
                Spacer(modifier = Modifier.height(2.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.KeyboardArrowUp,
                        contentDescription = null,
                        tint = accentColor,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(3.dp))
                    Text(
                        text = "Drag handle up to hide",
                        color = TextSecondary,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 14.sp,
                        softWrap = true
                    )
                }
            }
        }

        // 2. Stationary bottom handle touch sensor (>= 50dp accessible target) so pointer deltas
        // remain 1:1 in root coordinates without moving-node feedback while dragging upward
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(50.dp)
                .pointerInput(controller) {
                    detectVerticalDragGestures(
                        onDragEnd = { controller.finishHandleGesture() },
                        onDragCancel = { controller.finishHandleGesture() },
                        onVerticalDrag = { change, dragAmount ->
                            change.consume()
                            controller.onHandleVerticalDrag(dragAmount)
                        }
                    )
                }
                .testTag(handleTestTag)
        )
    }
}
