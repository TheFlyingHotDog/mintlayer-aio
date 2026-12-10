package com.example.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalance
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.example.data.model.Bech32mDisplayMode
import com.example.data.model.CardDisplayMode
import com.example.data.model.DexAndBridgeVenue
import com.example.data.model.ExchangeType
import com.example.data.model.WalletLabelType
import com.example.data.model.formatBech32mIdentifier
import com.example.ui.theme.AppThemeBorderWidth
import com.example.ui.theme.AppThemeCardShape
import com.example.ui.theme.AppThemeChipCornerRadius
import com.example.ui.theme.AppThemeChipShape
import com.example.ui.theme.AppThemeNavPillCornerRadius
import com.example.ui.theme.AppThemeNavPillShape
import com.example.ui.theme.BorderSubtle
import com.example.ui.theme.MintlayerGreen
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.RobotoMonoFontFamily
import com.example.ui.theme.SurfaceElevated
import com.example.ui.theme.TextMuted
import com.example.ui.theme.WhaleGold
import com.example.ui.theme.appTheme3dGlossPill
import com.example.ui.theme.appTheme3dSunkenWell
import com.example.ui.theme.appThemeTactileSurface
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

val LocalCardDisplayMode = compositionLocalOf { CardDisplayMode.RELAXED }
val LocalBech32mDisplayMode = compositionLocalOf { Bech32mDisplayMode.FULL }

data class CardSpacingSpec(
    val mode: CardDisplayMode,
    val listContentPadding: Dp,
    val cardVerticalGap: Dp,
    val cardInternalPadding: Dp,
    val sectionSpacing: Dp,
    val subCardPadding: Dp,
    val itemRowVerticalPadding: Dp
)

@Composable
fun currentCardSpacing(): CardSpacingSpec {
    val screenWidthDp = LocalConfiguration.current.screenWidthDp
    val isCompactWidth = screenWidthDp <= 380
    return remember(isCompactWidth) {
        if (isCompactWidth) {
            CardSpacingSpec(
                mode = CardDisplayMode.RELAXED,
                listContentPadding = 0.dp,
                cardVerticalGap = 0.dp,
                cardInternalPadding = 10.dp,
                sectionSpacing = 6.dp,
                subCardPadding = 8.dp,
                itemRowVerticalPadding = 5.dp
            )
        } else {
            CardSpacingSpec(
                mode = CardDisplayMode.RELAXED,
                listContentPadding = 0.dp,
                cardVerticalGap = 0.dp,
                cardInternalPadding = 12.dp,
                sectionSpacing = 7.dp,
                subCardPadding = 9.dp,
                itemRowVerticalPadding = 6.dp
            )
        }
    }
}

/**
 * Keeps single-line labels and values completely visible without horizontal scrolling or mid-word
 * clipping: if content exceeds its allocated width on narrow portrait screens, it scales smoothly
 * to fit within the available width while preserving alignment when it already fits.
 */
fun Modifier.fitToSingleLine(
    alignment: Alignment.Horizontal = Alignment.Start,
    minScale: Float = 0.50f
): Modifier = this.clipToBounds().layout { measurable, constraints ->
    val placeable = measurable.measure(
        constraints.copy(
            minWidth = 0,
            maxWidth = Constraints.Infinity,
            minHeight = 0
        )
    )
    val boundedMax = if (constraints.hasBoundedWidth) constraints.maxWidth else placeable.width
    val width = placeable.width.coerceIn(constraints.minWidth, boundedMax.coerceAtLeast(constraints.minWidth))
    val height = placeable.height.coerceIn(constraints.minHeight, constraints.maxHeight)
    val scale = if (placeable.width > width && placeable.width > 0 && width > 0) {
        (width.toFloat() / placeable.width.toFloat()).coerceIn(minScale.coerceIn(0.45f, 1.0f), 1.0f)
    } else {
        1.0f
    }
    layout(width, height) {
        if (scale < 0.999f) {
            val pivotX = when (alignment) {
                Alignment.End -> 1f
                Alignment.CenterHorizontally -> 0.5f
                else -> 0f
            }
            val x = when (alignment) {
                Alignment.End -> width - placeable.width
                Alignment.CenterHorizontally -> (width - placeable.width) / 2
                else -> 0
            }
            placeable.placeRelativeWithLayer(x, 0) {
                scaleX = scale
                scaleY = scale
                transformOrigin = TransformOrigin(pivotX, 0.5f)
            }
        } else {
            val x = if (placeable.width < width) {
                alignment.align(placeable.width, width, layoutDirection)
            } else {
                0
            }
            placeable.placeRelative(x, 0)
        }
    }
}

/**
 * Formats long blockchain hashes or Bech32m addresses into a head-and-tail identifier separated by a bullet.
 */
fun formatCompactChainId(rawId: String, headCount: Int = 10, tailCount: Int = 8): String {
    if (rawId.length <= headCount + tailCount + 3) return rawId
    return "${rawId.take(headCount)} • ${rawId.takeLast(tailCount)}"
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LivePulseIndicator(
    isStreaming: Boolean,
    modifier: Modifier = Modifier
) {
    val isRobolectricPulse = android.os.Build.FINGERPRINT.equals("robolectric", ignoreCase = true)
    val alpha = if (isRobolectricPulse) {
        1.0f
    } else {
        val transition = rememberInfiniteTransition(label = "pulse")
        val animatedAlpha by transition.animateFloat(
            initialValue = 0.35f,
            targetValue = 1.0f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 850, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "pulseAlpha"
        )
        animatedAlpha
    }

    val pulseAccent = if (isStreaming) MintlayerGreen else WhaleGold
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.Center,
        modifier = modifier
            .clip(AppThemeNavPillShape)
            .appTheme3dGlossPill(
                containerColor = SurfaceElevated,
                accentColor = pulseAccent,
                cornerRadius = AppThemeNavPillCornerRadius,
                isSelected = isStreaming
            )
            .padding(horizontal = 10.dp, vertical = 5.dp)
            .testTag("live_pulse_indicator")
    ) {
        Box(
            modifier = Modifier
                .align(Alignment.CenterVertically)
                .size(9.dp)
                .clip(CircleShape)
                .background(
                    if (isStreaming) MintlayerGreen.copy(alpha = alpha) else WhaleGold
                )
        )
        Text(
            text = if (isStreaming) "LIVE RADAR" else "PAUSED",
            style = MaterialTheme.typography.labelSmall,
            color = if (isStreaming) MintlayerGreen else WhaleGold,
            fontWeight = FontWeight.Bold,
            fontFamily = RobotoMonoFontFamily,
            fontSize = 14.sp,
            softWrap = true,
            modifier = Modifier.align(Alignment.CenterVertically)
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ExchangeBadge(
    exchange: ExchangeType?,
    modifier: Modifier = Modifier,
    overrideLabel: String? = null,
    overrideColorHex: Long? = null
) {
    val badgeColor = when {
        overrideColorHex != null -> Color(overrideColorHex)
        exchange != null -> Color(exchange.colorHex)
        else -> NeonCyan
    }
    val badgeLabel = overrideLabel?.takeIf { it.isNotBlank() } ?: exchange?.shortName ?: "MAINNET"
    FlowRow(
        horizontalArrangement = Arrangement.Center,
        verticalArrangement = Arrangement.Center,
        modifier = modifier
            .clip(AppThemeChipShape)
            .appTheme3dGlossPill(
                containerColor = badgeColor.copy(alpha = 0.20f),
                accentColor = badgeColor,
                cornerRadius = AppThemeChipCornerRadius,
                isSelected = false
            )
            .padding(horizontal = 7.dp, vertical = 2.dp)
    ) {
        Text(
            text = badgeLabel,
            color = badgeColor,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            fontFamily = RobotoMonoFontFamily,
            fontSize = 14.sp,
            softWrap = true
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DexBridgeVenueBadge(
    venue: DexAndBridgeVenue,
    modifier: Modifier = Modifier
) {
    val badgeColor = Color(venue.colorHex)
    FlowRow(
        horizontalArrangement = Arrangement.Center,
        verticalArrangement = Arrangement.Center,
        modifier = modifier
            .clip(AppThemeChipShape)
            .appTheme3dGlossPill(
                containerColor = badgeColor.copy(alpha = 0.20f),
                accentColor = badgeColor,
                cornerRadius = AppThemeChipCornerRadius,
                isSelected = false
            )
            .padding(horizontal = 7.dp, vertical = 2.dp)
    ) {
        Text(
            text = venue.badgeLabel,
            color = badgeColor,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            fontFamily = RobotoMonoFontFamily,
            fontSize = 14.sp,
            softWrap = true
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WalletLabelBadge(
    labelType: WalletLabelType,
    compact: Boolean = false,
    modifier: Modifier = Modifier
) {
    val badgeColor = Color(labelType.colorHex)
    val icon = when (labelType) {
        WalletLabelType.RETAIL -> Icons.Default.Person
        WalletLabelType.EXCHANGE_WALLET -> Icons.Default.AccountBalance
    }
    val text = if (compact) labelType.shortLabel else labelType.displayName.uppercase()

    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalArrangement = Arrangement.Center,
        modifier = modifier
            .clip(AppThemeChipShape)
            .appTheme3dGlossPill(
                containerColor = badgeColor.copy(alpha = 0.20f),
                accentColor = badgeColor,
                cornerRadius = AppThemeChipCornerRadius,
                isSelected = false
            )
            .padding(horizontal = 7.dp, vertical = 2.dp)
            .testTag("wallet_label_badge_${labelType.name}")
    ) {
        Icon(
            imageVector = icon,
            contentDescription = labelType.displayName,
            tint = badgeColor,
            modifier = Modifier
                .size(14.dp)
                .align(Alignment.CenterVertically)
        )
        Text(
            text = text,
            color = badgeColor,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            fontSize = 14.sp,
            fontFamily = RobotoMonoFontFamily,
            softWrap = true,
            modifier = Modifier.align(Alignment.CenterVertically)
        )
    }
}

fun copyRawIdentifierToClipboard(
    context: Context,
    rawValue: String,
    label: String = "Address"
) {
    val clean = rawValue.trim()
    if (clean.isEmpty()) return
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    clipboard.setPrimaryClip(ClipData.newPlainText(label, clean))
    Toast.makeText(context, "Copied $label", Toast.LENGTH_SHORT).show()
}

@Composable
fun rememberCopyHighlightState(durationMs: Long = 1400L): Pair<Boolean, () -> Unit> {
    var copyCount by remember { mutableStateOf(0) }
    var isHighlighted by remember { mutableStateOf(false) }
    LaunchedEffect(copyCount) {
        if (copyCount > 0) {
            isHighlighted = true
            delay(durationMs)
            isHighlighted = false
        }
    }
    return isHighlighted to { copyCount++ }
}

/**
 * Universal zero-icon tap-to-copy surface for Mintlayer Bech32m identifiers
 * (mtc1, mpool1, mdelg1, mvrfpk1, mordr1, mmltk1, bc1q) and hashes (txHash, blockId, commit SHA).
 * Always copies 100% of [rawValue] regardless of FULL vs COMPACT display mode,
 * showing a system Toast plus a brief emerald highlight flash.
 */
@Composable
fun TapToCopyIdentifier(
    rawValue: String,
    modifier: Modifier = Modifier,
    displayValue: String? = null,
    prefixLabel: String? = null,
    prefixColor: Color = TextMuted,
    copyLabel: String = "Address",
    color: Color = NeonCyan,
    fontSize: TextUnit = 14.sp,
    fontWeight: FontWeight = FontWeight.Medium,
    isBech32m: Boolean = true,
    fillWidth: Boolean = true,
    showPillBackground: Boolean = false,
    pillBackgroundColor: Color = SurfaceElevated,
    pillBorderColor: Color? = null,
    horizontalPadding: Dp = if (showPillBackground) 8.dp else 4.dp,
    verticalPadding: Dp = if (showPillBackground) 5.dp else 3.dp,
    onAfterCopy: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val bech32mMode = LocalBech32mDisplayMode.current
    val (justCopied, triggerHighlight) = rememberCopyHighlightState()
    val effectiveDisplay = displayValue ?: if (isBech32m) {
        formatBech32mIdentifier(rawValue, bech32mMode)
    } else {
        rawValue
    }
    val activeTextColor = if (justCopied) MintlayerGreen else color
    val shape = RoundedCornerShape(6.dp)
    val baseModifier = if (fillWidth) modifier.fillMaxWidth() else modifier
    val bgModifier = when {
        justCopied -> baseModifier
            .clip(shape)
            .background(MintlayerGreen.copy(alpha = 0.18f))
            .border(1.dp, MintlayerGreen.copy(alpha = 0.75f), shape)
        showPillBackground -> baseModifier
            .clip(shape)
            .appTheme3dSunkenWell(
                containerColor = pillBackgroundColor,
                accentColor = pillBorderColor ?: color,
                cornerRadius = 6.dp
            )
        else -> baseModifier.clip(shape)
    }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = bgModifier
            .clickable(enabled = rawValue.isNotBlank()) {
                copyRawIdentifierToClipboard(context, rawValue, copyLabel)
                triggerHighlight()
                onAfterCopy?.invoke()
            }
            .padding(horizontal = horizontalPadding, vertical = verticalPadding)
            .horizontalScroll(rememberScrollState())
    ) {
        if (!prefixLabel.isNullOrBlank()) {
            Text(
                text = prefixLabel,
                color = if (justCopied) MintlayerGreen else prefixColor,
                fontFamily = RobotoMonoFontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp,
                softWrap = true
            )
        }
        Text(
            text = effectiveDisplay.let { it },
            color = activeTextColor,
            fontFamily = RobotoMonoFontFamily,
            fontWeight = if (justCopied) FontWeight.Bold else fontWeight,
            fontSize = if (fontSize.value < 14f) 14.sp else fontSize,
            softWrap = true
        )
        if (justCopied) {
            Text(
                text = "✓ COPIED",
                color = MintlayerGreen,
                fontFamily = RobotoMonoFontFamily,
                fontWeight = FontWeight.ExtraBold,
                fontSize = 14.sp,
                softWrap = true
            )
        }
    }
}

@Composable
fun AddressChip(
    address: String,
    modifier: Modifier = Modifier,
    label: String? = null,
    isSaved: Boolean = false,
    onClick: () -> Unit = {}
) {
    val context = LocalContext.current
    val bech32mMode = LocalBech32mDisplayMode.current
    val (justCopied, triggerHighlight) = rememberCopyHighlightState()
    val displayAddress = label ?: formatBech32mIdentifier(address, bech32mMode)
    val chipShape = RoundedCornerShape(6.dp)

    val chipBgModifier = if (justCopied) {
        modifier
            .clip(chipShape)
            .background(MintlayerGreen.copy(alpha = 0.18f))
            .border(1.dp, MintlayerGreen.copy(alpha = 0.75f), chipShape)
    } else {
        modifier
            .clip(chipShape)
            .appTheme3dSunkenWell(
                containerColor = SurfaceElevated,
                accentColor = if (isSaved) WhaleGold else NeonCyan,
                cornerRadius = 6.dp
            )
    }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = chipBgModifier
            .clickable(enabled = address.isNotBlank()) {
                copyRawIdentifierToClipboard(context, address, "Address")
                triggerHighlight()
                onClick()
            }
            .padding(horizontal = 10.dp, vertical = 7.dp)
            .testTag("address_chip_$address")
    ) {
        if (isSaved) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(if (justCopied) MintlayerGreen else WhaleGold)
            )
        }
        Text(
            text = displayAddress,
            color = when {
                justCopied -> MintlayerGreen
                isSaved -> WhaleGold
                else -> NeonCyan
            },
            style = MaterialTheme.typography.labelSmall,
            fontFamily = RobotoMonoFontFamily,
            fontWeight = if (isSaved || justCopied) FontWeight.Bold else FontWeight.Medium,
            fontSize = 14.sp,
            softWrap = true,
            modifier = Modifier
                .weight(1f, fill = false)
                .horizontalScroll(rememberScrollState())
        )
        if (justCopied) {
            Text(
                text = "✓ COPIED",
                color = MintlayerGreen,
                fontFamily = RobotoMonoFontFamily,
                fontWeight = FontWeight.ExtraBold,
                fontSize = 14.sp,
                softWrap = true
            )
        }
    }
}

fun formatTimeAgo(timestamp: Long, nowMs: Long = System.currentTimeMillis()): String {
    if (timestamp <= 0L) return "Live"
    val diff = ((nowMs - timestamp) / 1000L).coerceAtLeast(0L)
    return when {
        diff < 5L -> "Just now"
        diff < 60L -> "${diff}s ago"
        diff < 3_600L -> "${diff / 60L}m ago"
        diff < 86_400L -> "${diff / 3_600L}h ago"
        else -> "${diff / 86_400L}d ago"
    }
}

@Composable
fun rememberLiveTickerNowMs(intervalMs: Long = 5_000L): Long {
    val baseWallMs = remember { System.currentTimeMillis() }
    var accumulatedDelayMs by remember { mutableLongStateOf(0L) }
    var latestWallMs by remember { mutableLongStateOf(baseWallMs) }
    LaunchedEffect(intervalMs) {
        val safeDelay = intervalMs.coerceAtLeast(1_000L)
        while (true) {
            kotlinx.coroutines.delay(safeDelay)
            accumulatedDelayMs += safeDelay
            latestWallMs = maxOf(System.currentTimeMillis(), baseWallMs + accumulatedDelayMs)
        }
    }
    return maxOf(latestWallMs, System.currentTimeMillis())
}

class DropdownOverlayEntry(
    val id: Any,
    private val anchorBoundsState: State<Rect>,
    private val onDismissState: State<() -> Unit>,
    private val modifierState: State<Modifier>,
    private val contentState: State<@Composable ColumnScope.() -> Unit>
) {
    val anchorBoundsInRoot: Rect get() = anchorBoundsState.value
    val onDismissRequest: () -> Unit get() = onDismissState.value
    val modifier: Modifier get() = modifierState.value
    val content: @Composable ColumnScope.() -> Unit get() = contentState.value
}

class DropdownOverlayHostState {
    val entries = mutableStateMapOf<Any, DropdownOverlayEntry>()
}

val LocalDropdownOverlayHostState = compositionLocalOf<DropdownOverlayHostState?> { null }

/**
 * In-window overlay host that renders DropdownMenu instances inside the Activity's
 * main ViewRootImpl instead of spawning separate Android PopupWindow BLASTBufferQueues.
 */
@Composable
fun DropdownOverlayHost(content: @Composable () -> Unit) {
    val hostState = remember { DropdownOverlayHostState() }
    var hostRootOffset by remember { mutableStateOf(Offset.Zero) }
    var hostSize by remember { mutableStateOf(IntSize.Zero) }
    val density = LocalDensity.current

    CompositionLocalProvider(LocalDropdownOverlayHostState provides hostState) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .onGloballyPositioned { coords ->
                    if (coords.isAttached) {
                        val nextOffset = coords.positionInRoot()
                        val nextSize = coords.size
                        if (nextOffset != hostRootOffset) {
                            hostRootOffset = nextOffset
                        }
                        if (nextSize != hostSize) {
                            hostSize = nextSize
                        }
                    }
                }
        ) {
            content()

            val activeEntries = hostState.entries.values.toList()
            if (activeEntries.isNotEmpty()) {
                val topEntry = activeEntries.last()
                BackHandler(enabled = true) {
                    topEntry.onDismissRequest()
                }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .zIndex(999f)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) {
                            topEntry.onDismissRequest()
                        }
                ) {
                    var menuSize by remember(topEntry.id) { mutableStateOf(IntSize.Zero) }
                    val anchor = topEntry.anchorBoundsInRoot
                    val relLeft = (anchor.left - hostRootOffset.x).coerceAtLeast(0f)
                    val relBottom = (anchor.bottom - hostRootOffset.y).coerceAtLeast(0f)
                    val relTop = (anchor.top - hostRootOffset.y).coerceAtLeast(0f)

                    val marginPx = with(density) { 8.dp.roundToPx() }
                    val gapPx = with(density) { 4.dp.roundToPx() }
                    val maxHostW = hostSize.width.coerceAtLeast(1)
                    val maxHostH = hostSize.height.coerceAtLeast(1)

                    val xPx = if (menuSize.width > 0) {
                        relLeft.roundToInt().coerceIn(
                            marginPx,
                            (maxHostW - menuSize.width - marginPx).coerceAtLeast(marginPx)
                        )
                    } else {
                        relLeft.roundToInt().coerceIn(marginPx, (maxHostW - marginPx).coerceAtLeast(marginPx))
                    }

                    val rawBelowY = relBottom.roundToInt() + gapPx
                    val yPx = if (menuSize.height > 0 && rawBelowY + menuSize.height + marginPx > maxHostH) {
                        val aboveY = relTop.roundToInt() - menuSize.height - gapPx
                        if (aboveY >= marginPx) aboveY else (maxHostH - menuSize.height - marginPx).coerceAtLeast(marginPx)
                    } else {
                        rawBelowY.coerceIn(marginPx, (maxHostH - marginPx).coerceAtLeast(marginPx))
                    }

                    val maxMenuHeightDp = with(density) {
                        (maxHostH - marginPx * 2).coerceAtLeast(160).toDp()
                    }.coerceAtMost(420.dp)
                    val safeMaxMenuWidthDp = with(density) {
                        (maxHostW - marginPx * 2).coerceAtLeast(220).toDp()
                    }.coerceAtMost(372.dp)
                    val safeMinMenuWidthDp = safeMaxMenuWidthDp.coerceAtMost(308.dp)

                    Box(
                        modifier = Modifier
                            .offset { IntOffset(xPx, yPx) }
                            .widthIn(min = safeMinMenuWidthDp, max = safeMaxMenuWidthDp)
                            .onSizeChanged { menuSize = it }
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null
                            ) {
                                // Consume clicks inside menu surface
                            }
                    ) {
                        Column(
                            modifier = Modifier
                                .widthIn(min = safeMinMenuWidthDp, max = safeMaxMenuWidthDp)
                                .then(topEntry.modifier)
                                .appThemeTactileSurface(shape = AppThemeCardShape)
                                .clip(AppThemeCardShape)
                                .background(SurfaceElevated)
                                .border(AppThemeBorderWidth, BorderSubtle, AppThemeCardShape)
                                .heightIn(max = maxMenuHeightDp)
                                .verticalScroll(rememberScrollState())
                                .padding(vertical = 4.dp),
                            content = topEntry.content
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun DropdownMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    val hostState = LocalDropdownOverlayHostState.current
    val menuId = remember { Any() }
    val anchorBoundsState = remember { mutableStateOf(Rect.Zero) }
    val currentOnDismissState = rememberUpdatedState(onDismissRequest)
    val currentModifierState = rememberUpdatedState(modifier)
    val currentContentState = rememberUpdatedState(content)

    Spacer(
        modifier = Modifier
            .size(0.dp)
            .onGloballyPositioned { coords ->
                val parentCoords = coords.parentLayoutCoordinates ?: coords
                if (parentCoords.isAttached) {
                    val nextBounds = parentCoords.boundsInRoot()
                    if (anchorBoundsState.value != nextBounds) {
                        anchorBoundsState.value = nextBounds
                    }
                }
            }
    )

    if (hostState != null) {
        val overlayEntry = remember(menuId) {
            DropdownOverlayEntry(
                id = menuId,
                anchorBoundsState = anchorBoundsState,
                onDismissState = currentOnDismissState,
                modifierState = currentModifierState,
                contentState = currentContentState
            )
        }
        DisposableEffect(hostState, menuId, expanded) {
            if (expanded) {
                hostState.entries[menuId] = overlayEntry
            } else {
                hostState.entries.remove(menuId)
            }
            onDispose {
                hostState.entries.remove(menuId)
            }
        }
        if (!expanded && hostState.entries.containsKey(menuId)) {
            SideEffect {
                hostState.entries.remove(menuId)
            }
        }
    } else if (expanded) {
        Column(
            modifier = modifier
                .appThemeTactileSurface(shape = AppThemeCardShape)
                .clip(AppThemeCardShape)
                .background(SurfaceElevated)
                .heightIn(max = 400.dp)
                .verticalScroll(rememberScrollState())
                .padding(vertical = 4.dp),
            content = content
        )
    }
}

@Composable
fun DropdownMenuItem(
    text: @Composable () -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    leadingIcon: @Composable (() -> Unit)? = null,
    trailingIcon: @Composable (() -> Unit)? = null,
    enabled: Boolean = true
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable(enabled = enabled) { onClick() }
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.weight(1f)
        ) {
            if (leadingIcon != null) {
                leadingIcon()
                Spacer(modifier = Modifier.width(8.dp))
            }
            Box(modifier = Modifier.weight(1f)) {
                text()
            }
        }
        if (trailingIcon != null) {
            Spacer(modifier = Modifier.width(8.dp))
            trailingIcon()
        }
    }
}



