package com.example.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.data.model.AppVisualTheme
import com.example.ui.theme.ActiveVisualThemeState
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.TactileFinishMode
import com.example.ui.theme.effectiveIsLight
import com.example.ui.theme.palette
import com.example.ui.theme.tactileSpec
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Unified set of custom layered 3D vector/Canvas section emblems for Mintlayer AIO.
 * Matches the geometric stroke weight and proportion language of [CoinOrTokenIcon] while
 * dynamically adapting shading, highlights, bevels, and depth shadows to the active theme.
 */
enum class Mintlayer3dIconKind {
    // Wallet & Vault
    WALLET_VAULT,
    WALLET_SEND,
    WALLET_RECEIVE,
    WALLET_UTXO,
    WALLET_HARDWARE_KEYSTORE,

    // Staking & PoolOps
    STAKING_POOLS,
    STAKING_DELEGATIONS,
    POOLOPS_FLEET_YIELD,
    POOLOPS_HARVEST_QUEUE,
    POOLOPS_PC_SAFETY,

    // DEX, Swap & Bridge
    DEX_SWAP_BRIDGE,
    DEX_NATIVE_ORDERBOOK,
    BTC_HTLC_SWAP,
    CROSS_CHAIN_BRIDGE,

    // Radar, Intel & Charts
    RADAR_EXPLORER,
    HOLOGRAPHIC_CHARTS,
    DEPTH_HEATMAP,

    // Alerts & Address Book
    ALERTS_BELL,
    ADDRESS_BOOK,

    // Settings, Guide & 3D Studio
    THEME_STUDIO_GEM,
    NETWORK_GEAR,
    GUIDE_CODEX
}

private fun blendLighter(color: Color, factor: Float): Color = Color(
    red = (color.red * (1f - factor) + factor).coerceIn(0f, 1f),
    green = (color.green * (1f - factor) + factor).coerceIn(0f, 1f),
    blue = (color.blue * (1f - factor) + factor).coerceIn(0f, 1f),
    alpha = color.alpha
)

private fun blendDarker(color: Color, factor: Float): Color = Color(
    red = (color.red * (1f - factor)).coerceIn(0f, 1f),
    green = (color.green * (1f - factor)).coerceIn(0f, 1f),
    blue = (color.blue * (1f - factor)).coerceIn(0f, 1f),
    alpha = color.alpha
)

/**
 * Cached layered 3D Compose Canvas icon.
 * All [Path] and [Brush] objects are computed once inside [drawWithCache] per size/theme/accent,
 * ensuring zero per-frame allocations during 60fps+ LazyColumn scrolling.
 */
@Composable
fun Mintlayer3dIcon(
    kind: Mintlayer3dIconKind,
    modifier: Modifier = Modifier,
    size: Dp = 22.dp,
    accentColor: Color = NeonCyan,
    secondaryColor: Color = Color.Unspecified,
    statusDotColor: Color? = null,
    contentDescriptionText: String? = null,
    theme: AppVisualTheme = ActiveVisualThemeState.currentTheme
) {
    val palette = theme.palette()
    val spec = theme.tactileSpec()
    val isLight = theme.effectiveIsLight()
    val isChromo = spec.finishMode == TactileFinishMode.CHROMOSTEREOPSIS
    val resolvedSecondary = if (secondaryColor == Color.Unspecified) {
        if (isChromo) palette.borderSubtle else palette.purpleAccent
    } else {
        secondaryColor
    }

    val semanticsMod = if (!contentDescriptionText.isNullOrBlank()) {
        Modifier.semantics {
            contentDescription = contentDescriptionText
            role = Role.Image
        }
    } else {
        Modifier
    }

    Box(
        modifier = modifier
            .size(size)
            .then(semanticsMod)
            .drawWithCache {
                val w = this.size.width.coerceAtLeast(1f)
                val h = this.size.height.coerceAtLeast(1f)
                val m = minOf(w, h)
                val cx = w * 0.5f
                val cy = h * 0.5f
                val sw = (m * 0.098f).coerceIn(1.35f, 3.2f)
                val thinSw = (sw * 0.72f).coerceAtLeast(1.1f)
                val shadowOffset = Offset(0f, (m * 0.055f).coerceIn(0.8f, 2.2f))

                val highlightColor = if (isChromo) {
                    accentColor
                } else {
                    blendLighter(accentColor, if (isLight) 0.22f else 0.42f)
                }
                val deepToneColor = if (isChromo) {
                    accentColor
                } else {
                    blendDarker(accentColor, if (isLight) 0.24f else 0.34f)
                }
                val shadowColor = if (isChromo) {
                    Color.Transparent
                } else if (isLight) {
                    palette.textPrimary.copy(alpha = 0.20f)
                } else {
                    Color.Black.copy(alpha = 0.56f)
                }
                val specularRim = if (isChromo) {
                    Color.Transparent
                } else {
                    Color.White.copy(alpha = (spec.topRimAlpha * (if (isLight) 0.85f else 0.65f)).coerceIn(0.28f, 0.88f))
                }

                val primaryBrush = Brush.linearGradient(
                    colors = listOf(highlightColor, accentColor, deepToneColor),
                    start = Offset(w * 0.12f, h * 0.08f),
                    end = Offset(w * 0.88f, h * 0.92f)
                )
                val accentSoftFill = Brush.verticalGradient(
                    colors = listOf(
                        highlightColor.copy(alpha = if (isChromo) 0.20f else 0.32f),
                        accentColor.copy(alpha = if (isChromo) 0.12f else 0.16f),
                        deepToneColor.copy(alpha = if (isChromo) 0.08f else 0.26f)
                    ),
                    startY = h * 0.10f,
                    endY = h * 0.90f
                )
                val secondaryBrush = Brush.linearGradient(
                    colors = listOf(
                        blendLighter(resolvedSecondary, 0.28f),
                        resolvedSecondary
                    ),
                    start = Offset(0f, 0f),
                    end = Offset(w, h)
                )

                val stroke = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round)
                val thinStroke = Stroke(width = thinSw, cap = StrokeCap.Round, join = StrokeJoin.Round)

                // Pre-build reusable paths for the selected icon kind
                val primaryPath = Path()
                val secondaryPath = Path()
                val highlightPath = Path()

                when (kind) {
                    Mintlayer3dIconKind.WALLET_VAULT -> {
                        // Sculpted 3D vault wallet body
                        primaryPath.addRoundRect(
                            RoundRect(
                                rect = Rect(w * 0.13f, h * 0.23f, w * 0.85f, h * 0.82f),
                                cornerRadius = CornerRadius(m * 0.16f, m * 0.16f)
                            )
                        )
                        // Upper bevel lid arc
                        secondaryPath.moveTo(w * 0.22f, h * 0.23f)
                        secondaryPath.lineTo(w * 0.68f, h * 0.14f)
                        secondaryPath.lineTo(w * 0.78f, h * 0.23f)
                        // Specular top crest line
                        highlightPath.moveTo(w * 0.22f, h * 0.30f)
                        highlightPath.lineTo(w * 0.74f, h * 0.30f)
                    }

                    Mintlayer3dIconKind.WALLET_SEND -> {
                        // Angled 3D launch arrow
                        primaryPath.moveTo(w * 0.20f, h * 0.78f)
                        primaryPath.lineTo(w * 0.78f, h * 0.22f)
                        primaryPath.moveTo(w * 0.42f, h * 0.22f)
                        primaryPath.lineTo(w * 0.78f, h * 0.22f)
                        primaryPath.lineTo(w * 0.78f, h * 0.58f)
                        // Base platform bar
                        secondaryPath.moveTo(w * 0.18f, h * 0.84f)
                        secondaryPath.lineTo(w * 0.52f, h * 0.84f)
                    }

                    Mintlayer3dIconKind.WALLET_RECEIVE -> {
                        // Downward intake arrow into beveled tray
                        primaryPath.moveTo(cx, h * 0.16f)
                        primaryPath.lineTo(cx, h * 0.62f)
                        primaryPath.moveTo(w * 0.31f, h * 0.44f)
                        primaryPath.lineTo(cx, h * 0.63f)
                        primaryPath.lineTo(w * 0.69f, h * 0.44f)
                        // Recessed vault tray
                        secondaryPath.moveTo(w * 0.18f, h * 0.64f)
                        secondaryPath.lineTo(w * 0.18f, h * 0.81f)
                        secondaryPath.lineTo(w * 0.82f, h * 0.81f)
                        secondaryPath.lineTo(w * 0.82f, h * 0.64f)
                    }

                    Mintlayer3dIconKind.WALLET_UTXO -> {
                        // 3D stacked isometric UTXO coin plates
                        primaryPath.addOval(Rect(w * 0.18f, h * 0.18f, w * 0.82f, h * 0.44f))
                        secondaryPath.moveTo(w * 0.18f, h * 0.50f)
                        secondaryPath.cubicTo(w * 0.26f, h * 0.66f, w * 0.74f, h * 0.66f, w * 0.82f, h * 0.50f)
                        highlightPath.moveTo(w * 0.18f, h * 0.70f)
                        highlightPath.cubicTo(w * 0.26f, h * 0.86f, w * 0.74f, h * 0.86f, w * 0.82f, h * 0.70f)
                    }

                    Mintlayer3dIconKind.WALLET_HARDWARE_KEYSTORE -> {
                        // Armored 3D shield + keyhole core
                        primaryPath.moveTo(cx, h * 0.11f)
                        primaryPath.lineTo(w * 0.83f, h * 0.24f)
                        primaryPath.lineTo(w * 0.80f, h * 0.56f)
                        primaryPath.quadraticTo(w * 0.74f, h * 0.78f, cx, h * 0.89f)
                        primaryPath.quadraticTo(w * 0.26f, h * 0.78f, w * 0.20f, h * 0.56f)
                        primaryPath.lineTo(w * 0.17f, h * 0.24f)
                        primaryPath.close()
                        // Inner key stem
                        secondaryPath.moveTo(cx, h * 0.48f)
                        secondaryPath.lineTo(cx, h * 0.67f)
                        secondaryPath.moveTo(cx, h * 0.59f)
                        secondaryPath.lineTo(w * 0.60f, h * 0.59f)
                    }

                    Mintlayer3dIconKind.STAKING_POOLS -> {
                        // 3D stacked validator pool rings (3 isometric layers)
                        primaryPath.addOval(Rect(w * 0.16f, h * 0.18f, w * 0.84f, h * 0.46f))
                        secondaryPath.addOval(Rect(w * 0.16f, h * 0.39f, w * 0.84f, h * 0.67f))
                        highlightPath.addOval(Rect(w * 0.16f, h * 0.58f, w * 0.84f, h * 0.86f))
                    }

                    Mintlayer3dIconKind.STAKING_DELEGATIONS -> {
                        // Base stake ring + rising reward chevron
                        secondaryPath.addOval(Rect(w * 0.18f, h * 0.56f, w * 0.82f, h * 0.84f))
                        primaryPath.moveTo(w * 0.28f, h * 0.48f)
                        primaryPath.lineTo(cx, h * 0.20f)
                        primaryPath.lineTo(w * 0.72f, h * 0.48f)
                        highlightPath.moveTo(w * 0.36f, h * 0.58f)
                        highlightPath.lineTo(cx, h * 0.36f)
                        highlightPath.lineTo(w * 0.64f, h * 0.58f)
                    }

                    Mintlayer3dIconKind.POOLOPS_FLEET_YIELD -> {
                        // 3D telemetry gauge arc + needle
                        primaryPath.addArc(
                            oval = Rect(w * 0.14f, h * 0.20f, w * 0.86f, h * 0.92f),
                            startAngleDegrees = 195f,
                            sweepAngleDegrees = 150f
                        )
                        secondaryPath.moveTo(cx, h * 0.66f)
                        secondaryPath.lineTo(w * 0.70f, h * 0.36f)
                        highlightPath.moveTo(w * 0.24f, h * 0.80f)
                        highlightPath.lineTo(w * 0.76f, h * 0.80f)
                    }

                    Mintlayer3dIconKind.POOLOPS_HARVEST_QUEUE -> {
                        // Queued harvest bars + sweep arrow arc
                        primaryPath.moveTo(w * 0.20f, h * 0.30f)
                        primaryPath.lineTo(w * 0.60f, h * 0.30f)
                        primaryPath.moveTo(w * 0.20f, h * 0.50f)
                        primaryPath.lineTo(w * 0.78f, h * 0.50f)
                        primaryPath.moveTo(w * 0.20f, h * 0.70f)
                        primaryPath.lineTo(w * 0.54f, h * 0.70f)
                        secondaryPath.addArc(
                            oval = Rect(w * 0.52f, h * 0.52f, w * 0.86f, h * 0.86f),
                            startAngleDegrees = -70f,
                            sweepAngleDegrees = 250f
                        )
                    }

                    Mintlayer3dIconKind.POOLOPS_PC_SAFETY -> {
                        // Armored hardware telemetry shield + pulse wave
                        primaryPath.addRoundRect(
                            RoundRect(
                                rect = Rect(w * 0.14f, h * 0.18f, w * 0.86f, h * 0.74f),
                                cornerRadius = CornerRadius(m * 0.14f, m * 0.14f)
                            )
                        )
                        secondaryPath.moveTo(w * 0.24f, h * 0.48f)
                        secondaryPath.lineTo(w * 0.38f, h * 0.48f)
                        secondaryPath.lineTo(w * 0.46f, h * 0.32f)
                        secondaryPath.lineTo(w * 0.56f, h * 0.60f)
                        secondaryPath.lineTo(w * 0.64f, h * 0.48f)
                        secondaryPath.lineTo(w * 0.76f, h * 0.48f)
                        highlightPath.moveTo(w * 0.34f, h * 0.84f)
                        highlightPath.lineTo(w * 0.66f, h * 0.84f)
                    }

                    Mintlayer3dIconKind.DEX_SWAP_BRIDGE -> {
                        // 3D interlocking atomic-swap arrows framing central liquidity diamond
                        primaryPath.moveTo(w * 0.18f, h * 0.34f)
                        primaryPath.lineTo(w * 0.78f, h * 0.34f)
                        primaryPath.moveTo(w * 0.62f, h * 0.19f)
                        primaryPath.lineTo(w * 0.78f, h * 0.34f)
                        primaryPath.lineTo(w * 0.62f, h * 0.49f)

                        secondaryPath.moveTo(w * 0.82f, h * 0.68f)
                        secondaryPath.lineTo(w * 0.22f, h * 0.68f)
                        secondaryPath.moveTo(w * 0.38f, h * 0.53f)
                        secondaryPath.lineTo(w * 0.22f, h * 0.68f)
                        secondaryPath.lineTo(w * 0.38f, h * 0.83f)

                        // Central faceted liquidity prism
                        highlightPath.moveTo(cx, h * 0.37f)
                        highlightPath.lineTo(w * 0.60f, h * 0.51f)
                        highlightPath.lineTo(cx, h * 0.65f)
                        highlightPath.lineTo(w * 0.40f, h * 0.51f)
                        highlightPath.close()
                    }

                    Mintlayer3dIconKind.DEX_NATIVE_ORDERBOOK -> {
                        // Faceted liquidity diamond prism + bid/ask strata
                        primaryPath.moveTo(cx, h * 0.14f)
                        primaryPath.lineTo(w * 0.84f, cy)
                        primaryPath.lineTo(cx, h * 0.86f)
                        primaryPath.lineTo(w * 0.16f, cy)
                        primaryPath.close()
                        secondaryPath.moveTo(w * 0.33f, h * 0.42f)
                        secondaryPath.lineTo(w * 0.67f, h * 0.42f)
                        secondaryPath.moveTo(w * 0.33f, h * 0.58f)
                        secondaryPath.lineTo(w * 0.67f, h * 0.58f)
                    }

                    Mintlayer3dIconKind.BTC_HTLC_SWAP -> {
                        // Interlocking dual-chain rings + hashlock clasp
                        primaryPath.addOval(Rect(w * 0.14f, h * 0.28f, w * 0.58f, h * 0.72f))
                        secondaryPath.addOval(Rect(w * 0.42f, h * 0.28f, w * 0.86f, h * 0.72f))
                    }

                    Mintlayer3dIconKind.CROSS_CHAIN_BRIDGE -> {
                        // Twin chain pillars + elevated parabolic transfer arch
                        primaryPath.moveTo(w * 0.16f, h * 0.78f)
                        primaryPath.lineTo(w * 0.84f, h * 0.78f)
                        primaryPath.moveTo(w * 0.24f, h * 0.78f)
                        primaryPath.lineTo(w * 0.24f, h * 0.36f)
                        primaryPath.moveTo(w * 0.76f, h * 0.78f)
                        primaryPath.lineTo(w * 0.76f, h * 0.36f)
                        secondaryPath.moveTo(w * 0.24f, h * 0.46f)
                        secondaryPath.quadraticTo(cx, h * 0.14f, w * 0.76f, h * 0.46f)
                    }

                    Mintlayer3dIconKind.RADAR_EXPLORER -> {
                        // Concentric radar pulse rings + sweeping telemetry vector
                        primaryPath.addOval(Rect(w * 0.14f, h * 0.14f, w * 0.86f, h * 0.86f))
                        secondaryPath.addArc(
                            oval = Rect(w * 0.29f, h * 0.29f, w * 0.71f, h * 0.71f),
                            startAngleDegrees = -125f,
                            sweepAngleDegrees = 265f
                        )
                        highlightPath.moveTo(cx, cy)
                        highlightPath.lineTo(w * 0.75f, h * 0.26f)
                    }

                    Mintlayer3dIconKind.HOLOGRAPHIC_CHARTS -> {
                        // 3D holographic candlestick trio + trend line
                        primaryPath.addRoundRect(
                            RoundRect(Rect(w * 0.18f, h * 0.48f, w * 0.34f, h * 0.76f), CornerRadius(m * 0.05f, m * 0.05f))
                        )
                        primaryPath.addRoundRect(
                            RoundRect(Rect(w * 0.42f, h * 0.32f, w * 0.58f, h * 0.68f), CornerRadius(m * 0.05f, m * 0.05f))
                        )
                        primaryPath.addRoundRect(
                            RoundRect(Rect(w * 0.66f, h * 0.22f, w * 0.82f, h * 0.60f), CornerRadius(m * 0.05f, m * 0.05f))
                        )
                        secondaryPath.moveTo(w * 0.26f, h * 0.36f)
                        secondaryPath.lineTo(w * 0.26f, h * 0.84f)
                        secondaryPath.moveTo(w * 0.50f, h * 0.20f)
                        secondaryPath.lineTo(w * 0.50f, h * 0.80f)
                        secondaryPath.moveTo(w * 0.74f, h * 0.13f)
                        secondaryPath.lineTo(w * 0.74f, h * 0.72f)
                    }

                    Mintlayer3dIconKind.DEPTH_HEATMAP -> {
                        // Bid & Ask stepped depth profile
                        primaryPath.moveTo(w * 0.14f, h * 0.78f)
                        primaryPath.lineTo(w * 0.14f, h * 0.36f)
                        primaryPath.lineTo(w * 0.32f, h * 0.46f)
                        primaryPath.lineTo(w * 0.46f, h * 0.68f)
                        primaryPath.lineTo(w * 0.46f, h * 0.78f)
                        primaryPath.close()

                        secondaryPath.moveTo(w * 0.54f, h * 0.78f)
                        secondaryPath.lineTo(w * 0.54f, h * 0.66f)
                        secondaryPath.lineTo(w * 0.68f, h * 0.42f)
                        secondaryPath.lineTo(w * 0.86f, h * 0.30f)
                        secondaryPath.lineTo(w * 0.86f, h * 0.78f)
                        secondaryPath.close()
                    }

                    Mintlayer3dIconKind.ALERTS_BELL -> {
                        // Sculpted 3D notification bell
                        primaryPath.moveTo(cx, h * 0.16f)
                        primaryPath.cubicTo(w * 0.26f, h * 0.16f, w * 0.22f, h * 0.36f, w * 0.22f, h * 0.56f)
                        primaryPath.lineTo(w * 0.15f, h * 0.70f)
                        primaryPath.lineTo(w * 0.85f, h * 0.70f)
                        primaryPath.lineTo(w * 0.78f, h * 0.56f)
                        primaryPath.cubicTo(w * 0.78f, h * 0.36f, w * 0.74f, h * 0.16f, cx, h * 0.16f)
                        primaryPath.close()
                        // Clapper arc
                        secondaryPath.addArc(
                            oval = Rect(w * 0.39f, h * 0.68f, w * 0.61f, h * 0.86f),
                            startAngleDegrees = 15f,
                            sweepAngleDegrees = 150f
                        )
                    }

                    Mintlayer3dIconKind.ADDRESS_BOOK -> {
                        // Sculpted 3D ledger book + tabs
                        primaryPath.addRoundRect(
                            RoundRect(
                                rect = Rect(w * 0.20f, h * 0.14f, w * 0.80f, h * 0.86f),
                                cornerRadius = CornerRadius(m * 0.12f, m * 0.12f)
                            )
                        )
                        secondaryPath.moveTo(w * 0.32f, h * 0.15f)
                        secondaryPath.lineTo(w * 0.32f, h * 0.85f)
                        highlightPath.moveTo(w * 0.82f, h * 0.30f)
                        highlightPath.lineTo(w * 0.89f, h * 0.30f)
                        highlightPath.moveTo(w * 0.82f, h * 0.50f)
                        highlightPath.lineTo(w * 0.89f, h * 0.50f)
                        highlightPath.moveTo(w * 0.82f, h * 0.70f)
                        highlightPath.lineTo(w * 0.89f, h * 0.70f)
                    }

                    Mintlayer3dIconKind.THEME_STUDIO_GEM -> {
                        // Multi-faceted 3D gemstone
                        primaryPath.moveTo(w * 0.28f, h * 0.18f)
                        primaryPath.lineTo(w * 0.72f, h * 0.18f)
                        primaryPath.lineTo(w * 0.88f, h * 0.42f)
                        primaryPath.lineTo(cx, h * 0.86f)
                        primaryPath.lineTo(w * 0.12f, h * 0.42f)
                        primaryPath.close()
                        // Internal crown facet ridges
                        secondaryPath.moveTo(w * 0.12f, h * 0.42f)
                        secondaryPath.lineTo(w * 0.88f, h * 0.42f)
                        secondaryPath.moveTo(w * 0.28f, h * 0.18f)
                        secondaryPath.lineTo(w * 0.38f, h * 0.42f)
                        secondaryPath.lineTo(cx, h * 0.86f)
                        secondaryPath.moveTo(w * 0.72f, h * 0.18f)
                        secondaryPath.lineTo(w * 0.62f, h * 0.42f)
                        secondaryPath.lineTo(cx, h * 0.86f)
                    }

                    Mintlayer3dIconKind.NETWORK_GEAR -> {
                        // 6-tooth 3D gear silhouette
                        val outerR = m * 0.38f
                        val innerR = m * 0.27f
                        val teeth = 6
                        for (i in 0 until teeth * 2) {
                            val angle = (i * PI / teeth) - PI / 2.0
                            val r = if (i % 2 == 0) outerR else innerR
                            val px = cx + (r * cos(angle)).toFloat()
                            val py = cy + (r * sin(angle)).toFloat()
                            if (i == 0) primaryPath.moveTo(px, py) else primaryPath.lineTo(px, py)
                        }
                        primaryPath.close()
                        secondaryPath.addOval(Rect(cx - m * 0.14f, cy - m * 0.14f, cx + m * 0.14f, cy + m * 0.14f))
                    }

                    Mintlayer3dIconKind.GUIDE_CODEX -> {
                        // Sculpted open 3D codex pages
                        primaryPath.moveTo(cx, h * 0.26f)
                        primaryPath.quadraticTo(w * 0.34f, h * 0.16f, w * 0.14f, h * 0.24f)
                        primaryPath.lineTo(w * 0.14f, h * 0.78f)
                        primaryPath.quadraticTo(w * 0.34f, h * 0.70f, cx, h * 0.80f)
                        primaryPath.quadraticTo(w * 0.66f, h * 0.70f, w * 0.86f, h * 0.78f)
                        primaryPath.lineTo(w * 0.86f, h * 0.24f)
                        primaryPath.quadraticTo(w * 0.66f, h * 0.16f, cx, h * 0.26f)
                        primaryPath.close()
                        secondaryPath.moveTo(cx, h * 0.26f)
                        secondaryPath.lineTo(cx, h * 0.80f)
                    }
                }

                onDrawBehind {
                    fun drawDropShadow(block: DrawScope.() -> Unit) {
                        if (shadowColor.alpha > 0.01f) {
                            translate(left = shadowOffset.x, top = shadowOffset.y) {
                                block()
                            }
                        }
                    }

                    when (kind) {
                        Mintlayer3dIconKind.WALLET_VAULT -> {
                            drawDropShadow { drawPath(primaryPath, color = shadowColor) }
                            drawPath(primaryPath, brush = accentSoftFill)
                            drawPath(secondaryPath, brush = secondaryBrush, style = thinStroke)
                            drawPath(primaryPath, brush = primaryBrush, style = stroke)
                            if (specularRim.alpha > 0.01f) {
                                drawPath(highlightPath, color = specularRim, style = thinStroke)
                            }
                            // Raised 3D vault clasp plate & glowing lock core
                            val claspRect = Rect(w * 0.58f, h * 0.44f, w * 0.89f, h * 0.64f)
                            drawRoundRect(
                                brush = primaryBrush,
                                topLeft = claspRect.topLeft,
                                size = claspRect.size,
                                cornerRadius = CornerRadius(m * 0.09f, m * 0.09f)
                            )
                            drawCircle(
                                color = if (isChromo) palette.onPrimaryAccent else palette.surfaceRecessed,
                                radius = m * 0.055f,
                                center = Offset(w * 0.70f, h * 0.54f)
                            )
                        }

                        Mintlayer3dIconKind.WALLET_SEND,
                        Mintlayer3dIconKind.WALLET_RECEIVE -> {
                            drawDropShadow {
                                drawPath(primaryPath, color = shadowColor, style = stroke)
                                drawPath(secondaryPath, color = shadowColor, style = stroke)
                            }
                            drawPath(secondaryPath, brush = secondaryBrush, style = stroke)
                            drawPath(primaryPath, brush = primaryBrush, style = stroke)
                            if (specularRim.alpha > 0.01f) {
                                val glintCenter = if (kind == Mintlayer3dIconKind.WALLET_SEND) {
                                    Offset(w * 0.74f, h * 0.26f)
                                } else {
                                    Offset(cx, h * 0.22f)
                                }
                                drawCircle(color = specularRim, radius = m * 0.05f, center = glintCenter)
                            }
                        }

                        Mintlayer3dIconKind.WALLET_UTXO -> {
                            drawDropShadow {
                                drawPath(highlightPath, color = shadowColor, style = stroke)
                                drawPath(secondaryPath, color = shadowColor, style = stroke)
                                drawPath(primaryPath, color = shadowColor)
                            }
                            drawPath(highlightPath, brush = secondaryBrush, style = stroke)
                            drawPath(secondaryPath, brush = primaryBrush, style = stroke)
                            drawPath(primaryPath, brush = accentSoftFill)
                            drawPath(primaryPath, brush = primaryBrush, style = stroke)
                            if (specularRim.alpha > 0.01f) {
                                drawCircle(color = specularRim, radius = m * 0.055f, center = Offset(w * 0.36f, h * 0.28f))
                            }
                        }

                        Mintlayer3dIconKind.WALLET_HARDWARE_KEYSTORE -> {
                            drawDropShadow { drawPath(primaryPath, color = shadowColor) }
                            drawPath(primaryPath, brush = accentSoftFill)
                            drawPath(primaryPath, brush = primaryBrush, style = stroke)
                            drawCircle(
                                brush = secondaryBrush,
                                radius = m * 0.095f,
                                center = Offset(cx, h * 0.42f),
                                style = thinStroke
                            )
                            drawPath(secondaryPath, brush = secondaryBrush, style = thinStroke)
                            if (specularRim.alpha > 0.01f) {
                                drawLine(
                                    color = specularRim,
                                    start = Offset(w * 0.30f, h * 0.24f),
                                    end = Offset(cx, h * 0.17f),
                                    strokeWidth = thinSw,
                                    cap = StrokeCap.Round
                                )
                            }
                        }

                        Mintlayer3dIconKind.STAKING_POOLS -> {
                            drawDropShadow {
                                drawPath(highlightPath, color = shadowColor, style = thinStroke)
                                drawPath(secondaryPath, color = shadowColor, style = thinStroke)
                                drawPath(primaryPath, color = shadowColor)
                            }
                            drawPath(highlightPath, brush = secondaryBrush, style = thinStroke)
                            drawPath(secondaryPath, brush = primaryBrush, style = thinStroke)
                            drawPath(primaryPath, brush = accentSoftFill)
                            drawPath(primaryPath, brush = primaryBrush, style = stroke)
                            drawCircle(
                                color = highlightColor,
                                radius = m * 0.07f,
                                center = Offset(cx, h * 0.32f)
                            )
                        }

                        Mintlayer3dIconKind.STAKING_DELEGATIONS -> {
                            drawDropShadow {
                                drawPath(secondaryPath, color = shadowColor, style = thinStroke)
                                drawPath(primaryPath, color = shadowColor, style = stroke)
                            }
                            drawPath(secondaryPath, brush = accentSoftFill)
                            drawPath(secondaryPath, brush = secondaryBrush, style = thinStroke)
                            drawPath(highlightPath, brush = secondaryBrush, style = thinStroke)
                            drawPath(primaryPath, brush = primaryBrush, style = stroke)
                        }

                        Mintlayer3dIconKind.POOLOPS_FLEET_YIELD -> {
                            drawDropShadow {
                                drawPath(primaryPath, color = shadowColor, style = stroke)
                                drawPath(secondaryPath, color = shadowColor, style = stroke)
                            }
                            drawPath(primaryPath, brush = primaryBrush, style = stroke)
                            drawPath(secondaryPath, brush = secondaryBrush, style = stroke)
                            drawPath(highlightPath, brush = primaryBrush, style = thinStroke)
                            drawCircle(brush = primaryBrush, radius = m * 0.085f, center = Offset(cx, h * 0.66f))
                            if (specularRim.alpha > 0.01f) {
                                drawCircle(color = specularRim, radius = m * 0.035f, center = Offset(cx - m * 0.02f, h * 0.64f))
                            }
                        }

                        Mintlayer3dIconKind.POOLOPS_HARVEST_QUEUE -> {
                            drawDropShadow {
                                drawPath(primaryPath, color = shadowColor, style = stroke)
                                drawPath(secondaryPath, color = shadowColor, style = thinStroke)
                            }
                            drawPath(primaryPath, brush = primaryBrush, style = stroke)
                            drawPath(secondaryPath, brush = secondaryBrush, style = thinStroke)
                            drawCircle(color = highlightColor, radius = m * 0.055f, center = Offset(w * 0.69f, h * 0.69f))
                        }

                        Mintlayer3dIconKind.POOLOPS_PC_SAFETY -> {
                            drawDropShadow { drawPath(primaryPath, color = shadowColor) }
                            drawPath(primaryPath, brush = accentSoftFill)
                            drawPath(primaryPath, brush = primaryBrush, style = stroke)
                            drawPath(secondaryPath, brush = secondaryBrush, style = thinStroke)
                            drawPath(highlightPath, brush = primaryBrush, style = stroke)
                        }

                        Mintlayer3dIconKind.DEX_SWAP_BRIDGE -> {
                            drawDropShadow {
                                drawPath(primaryPath, color = shadowColor, style = stroke)
                                drawPath(secondaryPath, color = shadowColor, style = stroke)
                            }
                            drawPath(highlightPath, brush = accentSoftFill)
                            drawPath(highlightPath, brush = primaryBrush, style = thinStroke)
                            drawPath(primaryPath, brush = primaryBrush, style = stroke)
                            drawPath(secondaryPath, brush = secondaryBrush, style = stroke)
                        }

                        Mintlayer3dIconKind.DEX_NATIVE_ORDERBOOK -> {
                            drawDropShadow { drawPath(primaryPath, color = shadowColor) }
                            drawPath(primaryPath, brush = accentSoftFill)
                            drawPath(primaryPath, brush = primaryBrush, style = stroke)
                            drawPath(secondaryPath, brush = secondaryBrush, style = thinStroke)
                            if (specularRim.alpha > 0.01f) {
                                drawCircle(color = specularRim, radius = m * 0.055f, center = Offset(cx, h * 0.25f))
                            }
                        }

                        Mintlayer3dIconKind.BTC_HTLC_SWAP -> {
                            drawDropShadow {
                                drawPath(primaryPath, color = shadowColor, style = stroke)
                                drawPath(secondaryPath, color = shadowColor, style = stroke)
                            }
                            drawPath(primaryPath, brush = primaryBrush, style = stroke)
                            drawPath(secondaryPath, brush = secondaryBrush, style = stroke)
                            drawCircle(color = highlightColor, radius = m * 0.075f, center = Offset(cx, cy))
                        }

                        Mintlayer3dIconKind.CROSS_CHAIN_BRIDGE -> {
                            drawDropShadow {
                                drawPath(primaryPath, color = shadowColor, style = stroke)
                                drawPath(secondaryPath, color = shadowColor, style = stroke)
                            }
                            drawPath(primaryPath, brush = primaryBrush, style = stroke)
                            drawPath(secondaryPath, brush = secondaryBrush, style = stroke)
                            drawCircle(color = highlightColor, radius = m * 0.07f, center = Offset(cx, h * 0.30f))
                        }

                        Mintlayer3dIconKind.RADAR_EXPLORER -> {
                            drawDropShadow {
                                drawPath(primaryPath, color = shadowColor, style = thinStroke)
                            }
                            drawCircle(brush = accentSoftFill, radius = m * 0.36f, center = Offset(cx, cy))
                            drawPath(primaryPath, brush = primaryBrush, style = thinStroke)
                            drawPath(secondaryPath, brush = secondaryBrush, style = thinStroke)
                            drawPath(highlightPath, brush = primaryBrush, style = stroke)
                            drawCircle(color = highlightColor, radius = m * 0.09f, center = Offset(cx, cy))
                            if (specularRim.alpha > 0.01f) {
                                drawCircle(color = specularRim, radius = m * 0.04f, center = Offset(cx - m * 0.025f, cy - m * 0.025f))
                            }
                        }

                        Mintlayer3dIconKind.HOLOGRAPHIC_CHARTS -> {
                            drawDropShadow { drawPath(primaryPath, color = shadowColor) }
                            drawPath(secondaryPath, brush = secondaryBrush, style = thinStroke)
                            drawPath(primaryPath, brush = accentSoftFill)
                            drawPath(primaryPath, brush = primaryBrush, style = thinStroke)
                        }

                        Mintlayer3dIconKind.DEPTH_HEATMAP -> {
                            drawDropShadow {
                                drawPath(primaryPath, color = shadowColor)
                                drawPath(secondaryPath, color = shadowColor)
                            }
                            drawPath(primaryPath, brush = accentSoftFill)
                            drawPath(primaryPath, brush = primaryBrush, style = thinStroke)
                            drawPath(secondaryPath, color = resolvedSecondary.copy(alpha = 0.22f))
                            drawPath(secondaryPath, brush = secondaryBrush, style = thinStroke)
                        }

                        Mintlayer3dIconKind.ALERTS_BELL -> {
                            drawDropShadow { drawPath(primaryPath, color = shadowColor) }
                            drawPath(primaryPath, brush = accentSoftFill)
                            drawPath(primaryPath, brush = primaryBrush, style = stroke)
                            drawPath(secondaryPath, brush = secondaryBrush, style = stroke)
                            if (specularRim.alpha > 0.01f) {
                                drawCircle(color = specularRim, radius = m * 0.05f, center = Offset(w * 0.42f, h * 0.32f))
                            }
                        }

                        Mintlayer3dIconKind.ADDRESS_BOOK -> {
                            drawDropShadow { drawPath(primaryPath, color = shadowColor) }
                            drawPath(primaryPath, brush = accentSoftFill)
                            drawPath(primaryPath, brush = primaryBrush, style = stroke)
                            drawPath(secondaryPath, brush = secondaryBrush, style = thinStroke)
                            drawPath(highlightPath, brush = secondaryBrush, style = thinStroke)
                            drawCircle(
                                brush = primaryBrush,
                                radius = m * 0.09f,
                                center = Offset(w * 0.56f, h * 0.44f),
                                style = thinStroke
                            )
                        }

                        Mintlayer3dIconKind.THEME_STUDIO_GEM -> {
                            drawDropShadow { drawPath(primaryPath, color = shadowColor) }
                            drawPath(primaryPath, brush = accentSoftFill)
                            drawPath(secondaryPath, brush = secondaryBrush, style = thinStroke)
                            drawPath(primaryPath, brush = primaryBrush, style = stroke)
                            if (specularRim.alpha > 0.01f) {
                                drawLine(
                                    color = specularRim,
                                    start = Offset(w * 0.34f, h * 0.25f),
                                    end = Offset(w * 0.64f, h * 0.25f),
                                    strokeWidth = thinSw,
                                    cap = StrokeCap.Round
                                )
                            }
                        }

                        Mintlayer3dIconKind.NETWORK_GEAR -> {
                            drawDropShadow { drawPath(primaryPath, color = shadowColor) }
                            drawPath(primaryPath, brush = accentSoftFill)
                            drawPath(primaryPath, brush = primaryBrush, style = stroke)
                            drawPath(secondaryPath, brush = secondaryBrush, style = thinStroke)
                            drawCircle(color = highlightColor, radius = m * 0.055f, center = Offset(cx, cy))
                        }

                        Mintlayer3dIconKind.GUIDE_CODEX -> {
                            drawDropShadow { drawPath(primaryPath, color = shadowColor) }
                            drawPath(primaryPath, brush = accentSoftFill)
                            drawPath(primaryPath, brush = primaryBrush, style = stroke)
                            drawPath(secondaryPath, brush = secondaryBrush, style = thinStroke)
                        }
                    }

                    // Optional glowing live status dot (e.g., active alerts bell or live radar node)
                    if (statusDotColor != null) {
                        val dotCenter = Offset(w * 0.80f, h * 0.20f)
                        val dotR = (m * 0.14f).coerceIn(2.2f, 5.5f)
                        if (!isChromo) {
                            drawCircle(
                                color = statusDotColor.copy(alpha = 0.34f),
                                radius = dotR * 1.65f,
                                center = dotCenter
                            )
                        }
                        drawCircle(
                            color = statusDotColor,
                            radius = dotR,
                            center = dotCenter
                        )
                        if (!isChromo) {
                            drawCircle(
                                color = Color.White.copy(alpha = 0.80f),
                                radius = dotR * 0.36f,
                                center = Offset(dotCenter.x - dotR * 0.28f, dotCenter.y - dotR * 0.28f)
                            )
                        }
                    }
                }
            }
    )
}

/**
 * Framed 3D Medallion Badge hosting a [Mintlayer3dIcon] for section headers, dashboard cards,
 * and hero panels. Renders a theme-reactive 3D sculpted housing (beveled top highlight, depth
 * ledge, soft inner glow) cached in [drawWithCache].
 */
@Composable
fun Mintlayer3dIconBadge(
    kind: Mintlayer3dIconKind,
    modifier: Modifier = Modifier,
    badgeSize: Dp = 36.dp,
    iconSize: Dp = 20.dp,
    accentColor: Color = NeonCyan,
    secondaryColor: Color = Color.Unspecified,
    statusDotColor: Color? = null,
    contentDescriptionText: String? = null,
    theme: AppVisualTheme = ActiveVisualThemeState.currentTheme
) {
    val palette = theme.palette()
    val spec = theme.tactileSpec()
    val isLight = theme.effectiveIsLight()
    val isChromo = spec.finishMode == TactileFinishMode.CHROMOSTEREOPSIS

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(badgeSize)
            .drawWithCache {
                val w = size.width.coerceAtLeast(1f)
                val h = size.height.coerceAtLeast(1f)
                val r = (minOf(w, h) * 0.28f).coerceAtMost(12.dp.toPx())
                val ledgePx = (spec.ledgeHeightDp * 0.58f).toPx().coerceAtMost(h * 0.16f)

                val badgePath = Path().apply {
                    addRoundRect(RoundRect(Rect(0f, 0f, w, h), CornerRadius(r, r)))
                }

                val fillBrush = Brush.verticalGradient(
                    colors = if (isLight) {
                        listOf(
                            palette.surface,
                            palette.surfaceElevated,
                            accentColor.copy(alpha = 0.14f)
                        )
                    } else {
                        listOf(
                            palette.surfaceHighlight,
                            palette.surfaceElevated,
                            palette.surfaceRecessed
                        )
                    },
                    startY = 0f,
                    endY = h
                )

                val topGlowBrush = Brush.radialGradient(
                    colors = listOf(
                        accentColor.copy(alpha = if (isLight) 0.18f else 0.28f),
                        Color.Transparent
                    ),
                    center = Offset(w * 0.5f, h * 0.22f),
                    radius = w * 0.72f
                )

                val rimBrush = Brush.linearGradient(
                    colorStops = arrayOf(
                        0.0f to if (isLight) {
                            Color.White.copy(alpha = spec.topRimAlpha)
                        } else {
                            blendLighter(accentColor, 0.45f).copy(alpha = spec.topRimAlpha.coerceIn(0.45f, 0.90f))
                        },
                        0.45f to accentColor.copy(alpha = 0.55f),
                        1.0f to if (isLight) {
                            palette.borderSubtle.copy(alpha = 0.85f)
                        } else {
                            palette.surfaceRecessed.copy(alpha = 0.95f)
                        }
                    ),
                    start = Offset(0f, 0f),
                    end = Offset(w, h)
                )

                val ledgeColor = if (isLight) {
                    palette.borderSubtle.copy(alpha = (spec.bottomBevelAlpha * 1.15f).coerceIn(0.28f, 0.65f))
                } else {
                    Color.Black.copy(alpha = (spec.bottomBevelAlpha * 0.95f).coerceIn(0.45f, 0.78f))
                }

                onDrawBehind {
                    if (isChromo) {
                        drawRoundRect(
                            color = palette.surface,
                            size = Size(w, h),
                            cornerRadius = CornerRadius(r, r)
                        )
                        drawRoundRect(
                            color = accentColor,
                            size = Size(w, h),
                            cornerRadius = CornerRadius(r, r),
                            style = Stroke(width = 1.dp.toPx())
                        )
                    } else {
                        clipPath(badgePath) {
                            drawRect(brush = fillBrush)
                            drawRect(brush = topGlowBrush)
                            drawRect(
                                color = ledgeColor,
                                topLeft = Offset(0f, (h - ledgePx).coerceAtLeast(0f)),
                                size = Size(w, ledgePx)
                            )
                        }
                        drawRoundRect(
                            brush = rimBrush,
                            topLeft = Offset(0.6.dp.toPx(), 0.6.dp.toPx()),
                            size = Size((w - 1.2.dp.toPx()).coerceAtLeast(1f), (h - 1.2.dp.toPx()).coerceAtLeast(1f)),
                            cornerRadius = CornerRadius(r, r),
                            style = Stroke(width = 1.25.dp.toPx())
                        )
                    }
                }
            }
    ) {
        Mintlayer3dIcon(
            kind = kind,
            size = iconSize,
            accentColor = accentColor,
            secondaryColor = secondaryColor,
            statusDotColor = statusDotColor,
            contentDescriptionText = contentDescriptionText,
            theme = theme
        )
    }
}
