package com.example.ui.components

import android.os.SystemClock
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.areAnyPressed
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import com.example.ui.theme.ActiveVisualThemeState
import com.example.ui.theme.BorderSubtle
import com.example.ui.theme.FieryRed
import com.example.ui.theme.MintlayerGreen
import com.example.ui.theme.ObsidianBackground
import com.example.ui.theme.OnAccentPrimary
import com.example.ui.theme.OnAccentSecondary
import com.example.ui.theme.OnAccentWarning
import com.example.ui.theme.RobotoMonoFontFamily
import com.example.ui.theme.SurfaceDark
import com.example.ui.theme.SurfaceElevated
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.WhaleGold
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * Shared accidental-tap protection primitives for Mintlayer AIO:
 *  - [rememberDebouncedAction] & [Modifier.debouncedClickable]: drops rapid double-taps synchronously.
 *  - [rememberTransitionArmGuard]: enforces a short post-transition review cooldown when Step 1
 *    (Review/Prepare) swaps in-place into Step 2 (Sign/Confirm) in the same tap zone.
 *  - [HoldToConfirmButton]: press-and-hold gesture with live progress fill, drag/lift cancellation,
 *    haptic confirmation, TalkBack long-click support, and full Compose testTag/enabled compatibility.
 *  - [DestructiveTypedConfirmDialog]: high-friction confirmation modal for irreversible wallet/vault
 *    or credential destruction (backup checkbox + typed keyword + press-and-hold).
 *  - [SimpleConfirmDialog]: lightweight 2-step confirmation modal for discard/regenerate/watchlist/alert edits.
 */
object AccidentalTapGuardDefaults {
    const val DEFAULT_TAP_DEBOUNCE_MS = 600L
    const val DEFAULT_TRANSITION_ARM_COOLDOWN_MS = 800L
    const val STANDARD_HOLD_DURATION_MS = 1_200L
    const val CRITICAL_HOLD_DURATION_MS = 1_500L

    @Volatile
    internal var elapsedClockMs: () -> Long = { SystemClock.elapsedRealtime() }

    internal fun resetClockForTests() {
        elapsedClockMs = { SystemClock.elapsedRealtime() }
    }
}

/**
 * Pure non-Compose debounce gate suitable for both UI click handlers and host-JVM unit tests.
 */
class TapDebounceGate(
    private val cooldownMs: Long = AccidentalTapGuardDefaults.DEFAULT_TAP_DEBOUNCE_MS,
    private val clockMs: () -> Long = { AccidentalTapGuardDefaults.elapsedClockMs() }
) {
    private val lastAcceptedMs = AtomicLong(Long.MIN_VALUE)

    fun tryConsume(): Boolean {
        val safeCooldown = cooldownMs.coerceAtLeast(0L)
        if (safeCooldown == 0L) return true
        while (true) {
            val now = clockMs()
            val prev = lastAcceptedMs.get()
            if (prev != Long.MIN_VALUE && (now - prev) in 0L until safeCooldown) {
                return false
            }
            if (lastAcceptedMs.compareAndSet(prev, now)) {
                return true
            }
        }
    }

    fun reset() {
        lastAcceptedMs.set(Long.MIN_VALUE)
    }
}

/**
 * Remembers a [TapDebounceGate] across recompositions so multi-branch click handlers can run
 * local input validation first and only consume the cooldown window when launching an actual
 * network/signing/state-transition action.
 */
@Composable
fun rememberTapDebounceGate(
    cooldownMs: Long = AccidentalTapGuardDefaults.DEFAULT_TAP_DEBOUNCE_MS
): TapDebounceGate = remember(cooldownMs) { TapDebounceGate(cooldownMs = cooldownMs) }

/**
 * Remembers a debounced callback wrapper that drops duplicate taps occurring within [cooldownMs].
 */
@Composable
fun rememberDebouncedAction(
    cooldownMs: Long = AccidentalTapGuardDefaults.DEFAULT_TAP_DEBOUNCE_MS,
    onAction: () -> Unit
): () -> Unit {
    val gate = remember(cooldownMs) { TapDebounceGate(cooldownMs = cooldownMs) }
    val currentAction by rememberUpdatedState(onAction)
    return remember(gate) {
        {
            if (gate.tryConsume()) {
                currentAction()
            }
        }
    }
}

/**
 * Drop-in [Modifier.clickable] replacement that suppresses rapid double-taps within [cooldownMs].
 */
fun Modifier.debouncedClickable(
    enabled: Boolean = true,
    cooldownMs: Long = AccidentalTapGuardDefaults.DEFAULT_TAP_DEBOUNCE_MS,
    onClickLabel: String? = null,
    role: Role? = null,
    onClick: () -> Unit
): Modifier = composed {
    val debounced = rememberDebouncedAction(cooldownMs = cooldownMs, onAction = onClick)
    this.clickable(
        enabled = enabled,
        onClickLabel = onClickLabel,
        role = role,
        onClick = debounced
    )
}

/**
 * Post-transition arming cooldown for 2-step review/sign flows where Step 2's confirm button appears
 * in the same tap zone as Step 1's review button. Returns `false` immediately when [stepKey]
 * changes and transitions to `true` only after [cooldownMs] elapses.
 */
@Composable
fun rememberTransitionArmGuard(
    stepKey: Any?,
    cooldownMs: Long = AccidentalTapGuardDefaults.DEFAULT_TRANSITION_ARM_COOLDOWN_MS
): Boolean {
    var isArmed by remember(stepKey) { mutableStateOf(cooldownMs <= 0L) }
    LaunchedEffect(stepKey, cooldownMs) {
        if (cooldownMs <= 0L) {
            isArmed = true
        } else {
            isArmed = false
            delay(cooldownMs)
            isArmed = true
        }
    }
    return isArmed
}

/**
 * Deliberate Press-and-Hold confirmation button matching Mintlayer AIO's cyber-tactile theme.
 *
 * Guarantees:
 *  - Short taps, pocket brushes, and finger-drag-away / scroll gestures NEVER trigger [onConfirmed].
 *  - Fires [onConfirmed] at most once per completed hold gesture.
 *  - Exposes standard Compose `Role.Button`, `disabled()` semantics, and `onLongClick` TalkBack
 *    accessibility fallback so existing `testTag` and `assertIsNotEnabled()` assertions work natively.
 */
@Composable
fun HoldToConfirmButton(
    text: String,
    onConfirmed: () -> Unit,
    modifier: Modifier = Modifier,
    holdingText: String = "KEEP HOLDING…",
    armingText: String = "REVIEW DETAILS…",
    busyText: String = "WORKING…",
    holdDurationMs: Long = AccidentalTapGuardDefaults.STANDARD_HOLD_DURATION_MS,
    enabled: Boolean = true,
    armed: Boolean = true,
    isBusy: Boolean = false,
    containerColor: Color,
    contentColor: Color = ObsidianBackground,
    leadingIcon: ImageVector? = Icons.Default.Fingerprint
) {
    val isInteractive = enabled && armed && !isBusy
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current
    val progress = remember { Animatable(0f) }
    var isHolding by remember { mutableStateOf(false) }

    val currentInteractive by rememberUpdatedState(isInteractive)
    val currentOnConfirmed by rememberUpdatedState(onConfirmed)
    val currentHoldMs by rememberUpdatedState(holdDurationMs)

    LaunchedEffect(isInteractive) {
        if (!isInteractive) {
            isHolding = false
            progress.snapTo(0f)
        }
    }

    val shape = RoundedCornerShape(8.dp)
    val activeBg = when {
        isBusy -> containerColor.copy(alpha = 0.78f)
        !enabled -> SurfaceElevated
        !armed -> containerColor.copy(alpha = 0.35f)
        isHolding -> containerColor.copy(alpha = 0.32f)
        else -> containerColor
    }
    val activeBorder = when {
        !enabled -> BorderSubtle
        !armed -> containerColor.copy(alpha = 0.55f)
        else -> containerColor
    }
    val activeFg = when {
        !enabled -> TextMuted
        !armed -> TextPrimary.copy(alpha = 0.8f)
        isHolding -> TextPrimary
        else -> contentColor
    }
    val driftSlopPx = with(density) { 24.dp.toPx() }
    val boundsSlopPx = with(density) { 16.dp.toPx() }
    val holdSecondsLabel = remember(holdDurationMs) {
        String.format(Locale.US, "%.1fs", holdDurationMs.coerceAtLeast(100L) / 1000.0)
    }

    Box(
        modifier = modifier
            .defaultMinSize(minHeight = 48.dp)
            .clip(shape)
            .background(activeBg)
            .border(1.dp, activeBorder, shape)
            .semantics(mergeDescendants = true) {
                role = Role.Button
                contentDescription = "$text. Press and hold for $holdSecondsLabel to confirm."
                if (!isInteractive) {
                    disabled()
                }
                onLongClick(label = text) {
                    if (currentInteractive) {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        currentOnConfirmed()
                        true
                    } else {
                        false
                    }
                }
            }
            .pointerInput(isInteractive, holdDurationMs, density) {
                if (!isInteractive) return@pointerInput
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    if (!currentInteractive) return@awaitEachGesture
                    // Over Windows Phone Link / desktop mouse input, reject all non-primary buttons
                    // (right-click, middle-click, back/forward thumb buttons) so only primary press
                    // (touch or left-click) can arm an irreversible action.
                    if (down.type == PointerType.Mouse &&
                        currentEvent.buttons.areAnyPressed &&
                        !currentEvent.buttons.isPrimaryPressed
                    ) {
                        return@awaitEachGesture
                    }
                    val startPos = down.position
                    val confirmedFlag = AtomicBoolean(false)
                    val cancelledFlag = AtomicBoolean(false)
                    isHolding = true
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)

                    val holdJob = scope.launch {
                        progress.snapTo(0f)
                        val durationInt = currentHoldMs.coerceAtLeast(100L).toInt()
                        progress.animateTo(
                            targetValue = 1f,
                            animationSpec = tween(durationMillis = durationInt, easing = LinearEasing)
                        )
                        if (!cancelledFlag.get() && currentInteractive && confirmedFlag.compareAndSet(false, true)) {
                            isHolding = false
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            currentOnConfirmed()
                            progress.snapTo(0f)
                        }
                    }

                    try {
                        while (!confirmedFlag.get()) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id }
                            if (change == null || !change.pressed || change.isConsumed) {
                                break
                            }
                            if (down.type == PointerType.Mouse &&
                                event.buttons.areAnyPressed &&
                                !event.buttons.isPrimaryPressed
                            ) {
                                break
                            }
                            val pos = change.position
                            val outOfBounds = pos.x < -boundsSlopPx || pos.y < -boundsSlopPx ||
                                pos.x > size.width + boundsSlopPx || pos.y > size.height + boundsSlopPx
                            val drifted = hypot(
                                (pos.x - startPos.x).toDouble(),
                                (pos.y - startPos.y).toDouble()
                            ) > driftSlopPx
                            if (outOfBounds || drifted) {
                                break
                            }
                        }
                    } finally {
                        if (!confirmedFlag.get()) {
                            cancelledFlag.set(true)
                            holdJob.cancel()
                            isHolding = false
                            scope.launch { progress.snapTo(0f) }
                        }
                    }
                }
            },
        contentAlignment = Alignment.Center
    ) {
        // Live horizontal hold-progress fill overlay
        if (isHolding && progress.value > 0f) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .align(Alignment.CenterStart)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(progress.value.coerceIn(0f, 1f))
                        .fillMaxHeight()
                        .background(containerColor.copy(alpha = 0.88f))
                )
            }
        }

        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            when {
                isBusy -> {
                    CircularProgressIndicator(
                        color = activeFg,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = busyText,
                        color = activeFg,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Black,
                        fontSize = 12.sp
                    )
                }
                isHolding -> {
                    val pct = (progress.value * 100f).roundToInt().coerceIn(0, 100)
                    Text(
                        text = "$holdingText $pct%",
                        color = if (progress.value >= 0.45f) contentColor else TextPrimary,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Black,
                        fontSize = 12.sp
                    )
                }
                !armed && enabled -> {
                    Text(
                        text = armingText,
                        color = activeFg,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Black,
                        fontSize = 12.sp
                    )
                }
                else -> {
                    if (leadingIcon != null) {
                        Icon(
                            imageVector = leadingIcon,
                            contentDescription = null,
                            tint = activeFg,
                            modifier = Modifier.size(17.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                    }
                    Text(
                        text = text,
                        color = activeFg,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Black,
                        fontSize = 12.sp
                    )
                }
            }
        }
    }
}

/**
 * High-friction confirmation dialog for irreversible key/vault/credential destruction.
 * Enforces non-dismissible outside touch, explicit backup/risk checkbox,
 * optional typed keyword (e.g. `"WIPE"` or `"REMOVE"`), and press-and-hold confirmation.
 */
@Composable
fun DestructiveTypedConfirmDialog(
    title: String,
    warningBody: String,
    acknowledgeCheckboxText: String,
    confirmButtonLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    extraRiskBanner: String? = null,
    requiredKeyword: String? = "WIPE",
    useHoldToConfirm: Boolean = true,
    holdDurationMs: Long = AccidentalTapGuardDefaults.CRITICAL_HOLD_DURATION_MS,
    isBusy: Boolean = false,
    errorMessage: String? = null,
    confirmButtonTestTag: String = "destructive_confirm_btn",
    keywordInputTestTag: String = "destructive_confirm_keyword_input",
    checkboxTestTag: String = "destructive_confirm_checkbox"
) {
    var acknowledged by remember { mutableStateOf(false) }
    var typedKeyword by remember { mutableStateOf("") }
    val normalizedExpected = requiredKeyword?.trim()?.uppercase(Locale.US).orEmpty()
    val keywordMatches = normalizedExpected.isEmpty() ||
        typedKeyword.trim().equals(normalizedExpected, ignoreCase = true)
    val canConfirm = !isBusy && acknowledged && keywordMatches

    AlertDialog(
        onDismissRequest = { if (!isBusy) onDismiss() },
        properties = DialogProperties(
            dismissOnBackPress = !isBusy,
            dismissOnClickOutside = false
        ),
        containerColor = SurfaceDark,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.WarningAmber,
                    contentDescription = null,
                    tint = FieryRed,
                    modifier = Modifier.size(20.dp)
                )
                Text(
                    text = title,
                    color = if (ActiveVisualThemeState.isChromostereopsis) TextPrimary else FieryRed,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.Black,
                    fontSize = 14.5.sp
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = warningBody,
                    color = if (ActiveVisualThemeState.isChromostereopsis) TextPrimary else TextSecondary,
                    fontSize = 12.5.sp,
                    lineHeight = 18.sp
                )

                if (!extraRiskBanner.isNullOrBlank()) {
                    Surface(
                        color = FieryRed.copy(alpha = 0.16f),
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.dp, FieryRed),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = extraRiskBanner,
                            color = FieryRed,
                            fontFamily = RobotoMonoFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 11.5.sp,
                            lineHeight = 16.sp,
                            modifier = Modifier.padding(9.dp)
                        )
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(ObsidianBackground)
                        .border(
                            1.dp,
                            if (acknowledged) FieryRed else BorderSubtle,
                            RoundedCornerShape(8.dp)
                        )
                        .clickable(enabled = !isBusy) { acknowledged = !acknowledged }
                        .padding(end = 8.dp)
                ) {
                    Checkbox(
                        checked = acknowledged,
                        onCheckedChange = { if (!isBusy) acknowledged = it },
                        enabled = !isBusy,
                        colors = CheckboxDefaults.colors(
                            checkedColor = FieryRed,
                            uncheckedColor = TextMuted
                        ),
                        modifier = Modifier.testTag(checkboxTestTag)
                    )
                    Text(
                        text = acknowledgeCheckboxText,
                        color = TextPrimary,
                        fontSize = 12.sp,
                        lineHeight = 16.sp
                    )
                }

                if (normalizedExpected.isNotEmpty()) {
                    OutlinedTextField(
                        value = typedKeyword,
                        onValueChange = { if (!isBusy) typedKeyword = it },
                        enabled = !isBusy,
                        label = {
                            Text(
                                text = "Type $normalizedExpected to unlock",
                                color = TextSecondary,
                                fontSize = 12.sp
                            )
                        },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(
                            autoCorrectEnabled = false,
                            capitalization = KeyboardCapitalization.Characters
                        ),
                        textStyle = TextStyle(
                            color = TextPrimary,
                            fontFamily = RobotoMonoFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp
                        ),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = FieryRed,
                            unfocusedBorderColor = BorderSubtle,
                            focusedContainerColor = ObsidianBackground,
                            unfocusedContainerColor = ObsidianBackground
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag(keywordInputTestTag)
                    )
                }

                errorMessage?.takeIf { it.isNotBlank() }?.let { err ->
                    Text(
                        text = err,
                        color = FieryRed,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                if (useHoldToConfirm) {
                    HoldToConfirmButton(
                        text = confirmButtonLabel,
                        holdingText = "KEEP HOLDING…",
                        busyText = "PROCESSING…",
                        holdDurationMs = holdDurationMs,
                        enabled = canConfirm,
                        armed = true,
                        isBusy = isBusy,
                        containerColor = FieryRed,
                        contentColor = Color.White,
                        leadingIcon = Icons.Default.Fingerprint,
                        onConfirmed = onConfirm,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag(confirmButtonTestTag)
                    )
                }
            }
        },
        confirmButton = {
            if (!useHoldToConfirm) {
                Button(
                    onClick = { if (canConfirm) onConfirm() },
                    enabled = canConfirm,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = FieryRed,
                        contentColor = Color.White
                    ),
                    modifier = Modifier.testTag(confirmButtonTestTag)
                ) {
                    Text(confirmButtonLabel, fontWeight = FontWeight.Bold)
                }
            }
        },
        dismissButton = {
            TextButton(
                onClick = { if (!isBusy) onDismiss() },
                enabled = !isBusy
            ) {
                Text("Cancel", color = TextMuted)
            }
        }
    )
}

/**
 * Lightweight 2-step confirmation dialog for medium-risk actions (discarding an active seed,
 * regenerating a phrase or HTLC secret, migrating a legacy vault, removing watchlist/alert rules).
 */
@Composable
fun SimpleConfirmDialog(
    title: String,
    body: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    dismissLabel: String = "Cancel",
    accentColor: Color = WhaleGold,
    confirmContentColor: Color = when (accentColor) {
        WhaleGold -> OnAccentWarning
        MintlayerGreen -> OnAccentSecondary
        else -> OnAccentPrimary
    },
    confirmTestTag: String = "simple_confirm_dialog_ok_btn",
    warningBanner: String? = null,
    requireAcknowledgeCheckboxText: String? = null,
    acknowledgeCheckboxTestTag: String = "simple_confirm_ack_checkbox"
) {
    val needsAck = !requireAcknowledgeCheckboxText.isNullOrBlank()
    var acknowledged by remember(requireAcknowledgeCheckboxText) { mutableStateOf(false) }
    val canConfirm = !needsAck || acknowledged

    AlertDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            dismissOnBackPress = true,
            dismissOnClickOutside = false
        ),
        containerColor = SurfaceDark,
        title = {
            Text(
                text = title,
                color = if (ActiveVisualThemeState.isChromostereopsis) TextPrimary else accentColor,
                fontFamily = RobotoMonoFontFamily,
                fontWeight = FontWeight.Black,
                fontSize = 14.5.sp
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = body,
                    color = if (ActiveVisualThemeState.isChromostereopsis) TextPrimary else TextSecondary,
                    fontSize = 13.sp,
                    lineHeight = 18.sp
                )
                if (!warningBanner.isNullOrBlank()) {
                    Surface(
                        color = FieryRed.copy(alpha = 0.14f),
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.dp, FieryRed),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = warningBanner,
                            color = FieryRed,
                            fontFamily = RobotoMonoFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 11.5.sp,
                            lineHeight = 16.sp,
                            modifier = Modifier.padding(9.dp)
                        )
                    }
                }
                if (needsAck) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(ObsidianBackground)
                            .border(
                                1.dp,
                                if (acknowledged) accentColor else BorderSubtle,
                                RoundedCornerShape(8.dp)
                            )
                            .clickable { acknowledged = !acknowledged }
                            .padding(end = 8.dp)
                    ) {
                        Checkbox(
                            checked = acknowledged,
                            onCheckedChange = { acknowledged = it },
                            colors = CheckboxDefaults.colors(
                                checkedColor = accentColor,
                                uncheckedColor = TextMuted
                            ),
                            modifier = Modifier.testTag(acknowledgeCheckboxTestTag)
                        )
                        Text(
                            text = requireAcknowledgeCheckboxText!!,
                            color = TextPrimary,
                            fontSize = 12.sp,
                            lineHeight = 16.sp
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                enabled = canConfirm,
                onClick = { if (canConfirm) onConfirm() },
                colors = ButtonDefaults.buttonColors(
                    containerColor = accentColor,
                    contentColor = confirmContentColor
                ),
                modifier = Modifier.testTag(confirmTestTag)
            ) {
                Text(
                    text = confirmLabel,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.Black,
                    fontSize = 12.sp
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(dismissLabel, color = TextMuted, fontWeight = FontWeight.Bold)
            }
        }
    )
}
