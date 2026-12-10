package com.example.ui.components

import android.content.Context
import android.graphics.Paint as AndroidPaint
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.ImageLoader
import coil.compose.AsyncImage
import coil.decode.SvgDecoder
import coil.request.ImageRequest
import com.example.poolops.PoolOpsTransportGuard
import com.example.ui.theme.MintlayerGreen
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.ObsidianBackground
import com.example.ui.theme.PurpleAccent
import com.example.ui.theme.WhaleGold
import com.example.util.SharedNetworkPool
import java.io.IOException
import java.net.URI
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import okhttp3.OkHttpClient

private const val MAX_TOKEN_ICON_BYTES = 2L * 1024L * 1024L // 2 MB cap per remote icon

internal fun isSafePublicHttpsImageUrl(rawUrl: String): Boolean {
    val clean = rawUrl.trim()
    if (clean.isEmpty() || clean.length > 2_048 || clean.any { it.isISOControl() || it.isWhitespace() }) {
        return false
    }
    val parsed = runCatching { URI(clean) }.getOrNull() ?: return false
    if (!parsed.scheme.equals("https", ignoreCase = true)) return false
    if (!parsed.rawUserInfo.isNullOrEmpty()) return false
    val host = parsed.host?.trim().orEmpty()
    if (host.isEmpty()) return false
    return !PoolOpsTransportGuard.isPrivateOrTailscaleHost(host)
}

internal fun buildHardenedTokenIconOkHttpClient(): OkHttpClient {
    return SharedNetworkPool.baseHttpClient.newBuilder()
        .connectionSpecs(SharedNetworkPool.tlsOnlyConnectionSpecs)
        .dns(SharedNetworkPool.publicOnlyDns)
        .followRedirects(false)
        .followSslRedirects(false)
        .connectTimeout(4L, TimeUnit.SECONDS)
        .readTimeout(6L, TimeUnit.SECONDS)
        .callTimeout(8L, TimeUnit.SECONDS)
        .retryOnConnectionFailure(false)
        .addInterceptor { chain ->
            val req = chain.request()
            val url = req.url
            if (!url.scheme.equals("https", ignoreCase = true) ||
                PoolOpsTransportGuard.isPrivateOrTailscaleHost(url.host)
            ) {
                throw IOException("Blocked unsafe token icon request to '${url.host}'.")
            }
            val resp = chain.proceed(req)
            val contentLen = resp.body?.contentLength() ?: -1L
            if (contentLen > MAX_TOKEN_ICON_BYTES) {
                resp.close()
                throw IOException("Token icon exceeds maximum allowed size ($contentLen bytes).")
            }
            resp
        }
        .build()
}

/**
 * Process-wide singleton Coil [ImageLoader] configured with [SvgDecoder] and a dedicated
 * SSRF-hardened TLS-only [OkHttpClient] (public-only DNS, zero redirects, no cleartext)
 * so untrusted MLS-01 `metadata_uri` logos can never pivot to LAN/localhost/Tailscale/HTTP.
 */
internal object CoinTokenImageLoaderHolder {
    @Volatile
    private var instance: ImageLoader? = null

    val tokenIconHttpClient: OkHttpClient by lazy { buildHardenedTokenIconOkHttpClient() }

    fun get(context: Context): ImageLoader {
        instance?.let { return it }
        return synchronized(this) {
            instance ?: ImageLoader.Builder(context.applicationContext)
                .okHttpClient(tokenIconHttpClient)
                .components {
                    add(SvgDecoder.Factory())
                }
                .crossfade(180)
                .build()
                .also { instance = it }
        }
    }
}

private data class TokenMedallionPalette(
    val coreTop: Color,
    val coreBottom: Color,
    val borderRing: Color,
    val glyphColor: Color
)

private val CURATED_TOKEN_PALETTES = listOf(
    TokenMedallionPalette(
        coreTop = Color(0xFF0A2733),
        coreBottom = Color(0xFF05141C),
        borderRing = NeonCyan,
        glyphColor = NeonCyan
    ),
    TokenMedallionPalette(
        coreTop = Color(0xFF0A2B22),
        coreBottom = Color(0xFF051712),
        borderRing = MintlayerGreen,
        glyphColor = MintlayerGreen
    ),
    TokenMedallionPalette(
        coreTop = Color(0xFF231636),
        coreBottom = Color(0xFF110A1C),
        borderRing = PurpleAccent,
        glyphColor = PurpleAccent
    ),
    TokenMedallionPalette(
        coreTop = Color(0xFF2B2007),
        coreBottom = Color(0xFF171003),
        borderRing = WhaleGold,
        glyphColor = WhaleGold
    ),
    TokenMedallionPalette(
        coreTop = Color(0xFF10253A),
        coreBottom = Color(0xFF071320),
        borderRing = Color(0xFF40C4FF),
        glyphColor = Color(0xFF80D8FF)
    ),
    TokenMedallionPalette(
        coreTop = Color(0xFF2D1420),
        coreBottom = Color(0xFF170910),
        borderRing = Color(0xFFFF6E7F),
        glyphColor = Color(0xFFFF9AA7)
    )
)

private fun resolveTokenMedallionPalette(symbolUpper: String, tokenId: String): TokenMedallionPalette {
    if (symbolUpper == "GOLD" || symbolUpper == "XAU" || symbolUpper.contains("GOLD")) {
        return TokenMedallionPalette(
            coreTop = Color(0xFF332506),
            coreBottom = Color(0xFF191102),
            borderRing = Color(0xFFFFC107),
            glyphColor = Color(0xFFFFD54F)
        )
    }
    val seedKey = tokenId.ifBlank { symbolUpper }.lowercase(Locale.US)
    val index = abs(seedKey.hashCode()) % CURATED_TOKEN_PALETTES.size
    return CURATED_TOKEN_PALETTES[index]
}

private fun extractMonogramTicker(rawSymbol: String): String {
    val alnum = rawSymbol.trim().uppercase(Locale.US).filter { it.isLetterOrDigit() }
    if (alnum.isEmpty()) return "TOK"
    return alnum.take(3)
}

/**
 * Unified Coin & MLS-01 Token Icon Composable.
 *
 * - Renders crisp, zero-latency vector/canvas emblems for core assets (`ML`, `USDT`, `BTC`, `HASHLOCK`).
 * - For custom MLS-01 tokens (`GOLD`, `OHFORF`, `FKU`, `MLRWA`, etc.), renders a deterministic
 *   jewel-toned ticker medallion immediately and overlays the live resolved `metadata_uri` logo
 *   via Coil (`PNG`/`WebP`/`SVG`) whenever [iconUrl] is available.
 * - Never used inside the bottom hub navigation bar (`main_bottom_nav` stays strictly words-only).
 */
@Composable
fun CoinOrTokenIcon(
    symbol: String,
    modifier: Modifier = Modifier,
    tokenId: String = "",
    iconUrl: String = "",
    size: Dp = 20.dp,
    testTag: String = ""
) {
    val cleanSymbol = remember(symbol) {
        symbol.trim().uppercase(Locale.US).ifBlank { "MLS-01" }
    }
    val accessibleLabel = remember(cleanSymbol) {
        when (cleanSymbol) {
            "ML", "MINTLAYER" -> "ML coin"
            "USDT", "TETHER" -> "USDT token"
            "BTC", "BITCOIN" -> "BTC coin"
            "HASHLOCK", "HTLC" -> "HTLC hashlock"
            else -> "$cleanSymbol token"
        }
    }
    val baseModifier = modifier
        .size(size)
        .let { mod -> if (testTag.isNotBlank()) mod.testTag(testTag) else mod }
        .semantics(mergeDescendants = true) {
            contentDescription = "$accessibleLabel icon"
            role = Role.Image
        }

    when (cleanSymbol) {
        "ML", "MINTLAYER" -> MintlayerCoinEmblem(modifier = baseModifier)
        "USDT", "TETHER" -> UsdtTetherEmblem(modifier = baseModifier)
        "BTC", "BITCOIN" -> BitcoinEmblem(modifier = baseModifier)
        "HASHLOCK", "HTLC" -> HashlockContractEmblem(modifier = baseModifier)
        else -> CustomMls01TokenEmblem(
            symbolUpper = cleanSymbol,
            tokenId = tokenId,
            iconUrl = iconUrl,
            size = size,
            modifier = baseModifier
        )
    }
}

/**
 * Overlapping dual-coin/token pair emblem (e.g. `ML / USDT`, `GOLD -> ML`, `ML -> FKU`).
 */
@Composable
fun AssetPairIconBadge(
    primarySymbol: String,
    secondarySymbol: String,
    modifier: Modifier = Modifier,
    primaryTokenId: String = "",
    secondaryTokenId: String = "",
    primaryIconUrl: String = "",
    secondaryIconUrl: String = "",
    iconSize: Dp = 20.dp
) {
    val overlapOffset = iconSize * 0.66f
    val totalWidth = overlapOffset + iconSize
    val pClean = primarySymbol.trim().ifBlank { "ML" }
    val sClean = secondarySymbol.trim().ifBlank { "USDT" }

    Box(
        modifier = modifier
            .width(totalWidth)
            .size(width = totalWidth, height = iconSize)
            .semantics(mergeDescendants = true) {
                contentDescription = "$pClean and $sClean pair icons"
                role = Role.Image
            },
        contentAlignment = Alignment.CenterStart
    ) {
        CoinOrTokenIcon(
            symbol = pClean,
            tokenId = primaryTokenId,
            iconUrl = primaryIconUrl,
            size = iconSize
        )
        Box(
            modifier = Modifier
                .offset(x = overlapOffset)
                .size(iconSize)
                .clip(CircleShape)
                .background(ObsidianBackground)
                .padding(1.dp),
            contentAlignment = Alignment.Center
        ) {
            CoinOrTokenIcon(
                symbol = sClean,
                tokenId = secondaryTokenId,
                iconUrl = secondaryIconUrl,
                size = iconSize - 2.dp
            )
        }
    }
}

/**
 * Compact horizontal overlapping stack of custom MLS-01 token medallions/logos
 * for KPI headers and wallet dossier summaries.
 */
@Composable
fun TokenTickerIconStack(
    tokens: List<Triple<String, String, String>>,
    modifier: Modifier = Modifier,
    iconSize: Dp = 18.dp,
    maxVisible: Int = 4
) {
    val visible = remember(tokens, maxVisible) { tokens.take(maxVisible.coerceAtLeast(1)) }
    if (visible.isEmpty()) return

    val stepOffset = iconSize * 0.68f
    val totalWidth = iconSize + stepOffset * (visible.size - 1)

    Box(
        modifier = modifier
            .size(width = totalWidth, height = iconSize)
            .semantics(mergeDescendants = true) {
                contentDescription = "${visible.joinToString(", ") { it.first }} token icons"
                role = Role.Image
            },
        contentAlignment = Alignment.CenterStart
    ) {
        visible.forEachIndexed { index, (sym, tid, url) ->
            Box(
                modifier = Modifier
                    .offset(x = stepOffset * index)
                    .size(iconSize)
                    .clip(CircleShape)
                    .background(ObsidianBackground)
                    .padding(if (index == 0) 0.dp else 1.dp),
                contentAlignment = Alignment.Center
            ) {
                CoinOrTokenIcon(
                    symbol = sym,
                    tokenId = tid,
                    iconUrl = url,
                    size = if (index == 0) iconSize else iconSize - 2.dp
                )
            }
        }
    }
}

@Composable
private fun MintlayerCoinEmblem(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val r = size.minDimension / 2f
        val center = Offset(size.width / 2f, size.height / 2f)

        // Deep emerald-obsidian medallion fill
        drawCircle(
            brush = Brush.linearGradient(
                colors = listOf(Color(0xFF073E34), Color(0xFF031C18)),
                start = Offset(0f, 0f),
                end = Offset(size.width, size.height)
            ),
            radius = r,
            center = center
        )
        // Luminous Mintlayer emerald-teal perimeter ring
        drawCircle(
            brush = Brush.linearGradient(
                colors = listOf(Color(0xFF00F5A0), Color(0xFF00BFA5)),
                start = Offset(0f, 0f),
                end = Offset(size.width, size.height)
            ),
            radius = r - 0.8.dp.toPx(),
            center = center,
            style = Stroke(width = 1.3.dp.toPx())
        )

        // Signature Mintlayer geometric 'M' mark
        val leftX = size.width * 0.26f
        val rightX = size.width * 0.74f
        val topY = size.height * 0.29f
        val bottomY = size.height * 0.72f
        val midX = size.width * 0.50f
        val valleyY = size.height * 0.56f

        val mPath = Path().apply {
            moveTo(leftX, bottomY)
            lineTo(leftX, topY)
            lineTo(midX, valleyY)
            lineTo(rightX, topY)
            lineTo(rightX, bottomY)
        }
        drawPath(
            path = mPath,
            brush = Brush.verticalGradient(
                colors = listOf(Color(0xFF5FFFD2), Color(0xFF00E676))
            ),
            style = Stroke(
                width = (size.minDimension * 0.125f).coerceAtLeast(1.8f),
                cap = StrokeCap.Round,
                join = StrokeJoin.Round
            )
        )
        // Subtle Mintlayer crown node above center valley
        drawCircle(
            color = Color(0xFF00E5FF),
            radius = (size.minDimension * 0.055f).coerceAtLeast(1.1f),
            center = Offset(midX, size.height * 0.27f)
        )
    }
}

@Composable
private fun UsdtTetherEmblem(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val r = size.minDimension / 2f
        val center = Offset(size.width / 2f, size.height / 2f)

        drawCircle(
            brush = Brush.linearGradient(
                colors = listOf(Color(0xFF33B88E), Color(0xFF1D8463)),
                start = Offset(0f, 0f),
                end = Offset(size.width, size.height)
            ),
            radius = r,
            center = center
        )
        drawCircle(
            color = Color(0xFF66ECC1).copy(alpha = 0.78f),
            radius = r - 0.7.dp.toPx(),
            center = center,
            style = Stroke(width = 1.1.dp.toPx())
        )

        val strokeW = (size.minDimension * 0.115f).coerceAtLeast(1.6f)
        val cx = size.width * 0.5f
        val topBarY = size.height * 0.30f

        // Top horizontal bar of ₮
        drawLine(
            color = Color.White,
            start = Offset(size.width * 0.27f, topBarY),
            end = Offset(size.width * 0.73f, topBarY),
            strokeWidth = strokeW,
            cap = StrokeCap.Round
        )
        // Vertical stem of ₮
        drawLine(
            color = Color.White,
            start = Offset(cx, topBarY),
            end = Offset(cx, size.height * 0.75f),
            strokeWidth = strokeW,
            cap = StrokeCap.Round
        )
        // Signature Tether orbital ellipse
        drawOval(
            color = Color.White,
            topLeft = Offset(size.width * 0.24f, size.height * 0.42f),
            size = Size(size.width * 0.52f, size.height * 0.16f),
            style = Stroke(width = (strokeW * 0.68f).coerceAtLeast(1.2f))
        )
    }
}

@Composable
private fun BitcoinEmblem(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val r = size.minDimension / 2f
        val center = Offset(size.width / 2f, size.height / 2f)

        drawCircle(
            brush = Brush.linearGradient(
                colors = listOf(Color(0xFFFFA834), Color(0xFFE07606)),
                start = Offset(0f, 0f),
                end = Offset(size.width, size.height)
            ),
            radius = r,
            center = center
        )
        drawCircle(
            color = Color(0xFFFFCE85).copy(alpha = 0.8f),
            radius = r - 0.7.dp.toPx(),
            center = center,
            style = Stroke(width = 1.1.dp.toPx())
        )

        rotate(degrees = 10f, pivot = center) {
            val strokeW = (size.minDimension * 0.095f).coerceAtLeast(1.4f)
            val leftStemX = size.width * 0.39f
            val tick1X = size.width * 0.44f
            val tick2X = size.width * 0.54f

            // Twin vertical BTC currency bars
            drawLine(
                color = Color.White,
                start = Offset(tick1X, size.height * 0.20f),
                end = Offset(tick1X, size.height * 0.80f),
                strokeWidth = strokeW * 0.78f,
                cap = StrokeCap.Round
            )
            drawLine(
                color = Color.White,
                start = Offset(tick2X, size.height * 0.20f),
                end = Offset(tick2X, size.height * 0.80f),
                strokeWidth = strokeW * 0.78f,
                cap = StrokeCap.Round
            )

            // 'B' spine + dual lobes
            val bPath = Path().apply {
                moveTo(leftStemX, size.height * 0.28f)
                lineTo(leftStemX, size.height * 0.72f)
                moveTo(size.width * 0.35f, size.height * 0.28f)
                lineTo(size.width * 0.55f, size.height * 0.28f)
                cubicTo(
                    size.width * 0.67f, size.height * 0.28f,
                    size.width * 0.67f, size.height * 0.49f,
                    size.width * 0.54f, size.height * 0.49f
                )
                lineTo(leftStemX, size.height * 0.49f)
                moveTo(leftStemX, size.height * 0.49f)
                lineTo(size.width * 0.57f, size.height * 0.49f)
                cubicTo(
                    size.width * 0.70f, size.height * 0.49f,
                    size.width * 0.70f, size.height * 0.72f,
                    size.width * 0.56f, size.height * 0.72f
                )
                lineTo(size.width * 0.35f, size.height * 0.72f)
            }
            drawPath(
                path = bPath,
                color = Color.White,
                style = Stroke(width = strokeW, cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
        }
    }
}

@Composable
private fun HashlockContractEmblem(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val r = size.minDimension / 2f
        val center = Offset(size.width / 2f, size.height / 2f)

        drawCircle(
            brush = Brush.linearGradient(
                colors = listOf(Color(0xFF28183E), Color(0xFF12091E)),
                start = Offset(0f, 0f),
                end = Offset(size.width, size.height)
            ),
            radius = r,
            center = center
        )
        drawCircle(
            color = PurpleAccent,
            radius = r - 0.7.dp.toPx(),
            center = center,
            style = Stroke(width = 1.2.dp.toPx())
        )

        val strokeW = (size.minDimension * 0.10f).coerceAtLeast(1.4f)
        // Shackle arc
        drawArc(
            color = PurpleAccent,
            startAngle = 180f,
            sweepAngle = 180f,
            useCenter = false,
            topLeft = Offset(size.width * 0.34f, size.height * 0.25f),
            size = Size(size.width * 0.32f, size.height * 0.30f),
            style = Stroke(width = strokeW, cap = StrokeCap.Round)
        )
        // Lock body
        drawRoundRect(
            color = PurpleAccent,
            topLeft = Offset(size.width * 0.29f, size.height * 0.44f),
            size = Size(size.width * 0.42f, size.height * 0.31f),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(2.dp.toPx(), 2.dp.toPx())
        )
    }
}

@Composable
private fun CustomMls01TokenEmblem(
    symbolUpper: String,
    tokenId: String,
    iconUrl: String,
    size: Dp,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val palette = remember(symbolUpper, tokenId) {
        resolveTokenMedallionPalette(symbolUpper = symbolUpper, tokenId = tokenId)
    }
    val monogram = remember(symbolUpper) {
        extractMonogramTicker(symbolUpper)
    }
    val cleanIconUrl = iconUrl.trim()

    Box(
        modifier = modifier
            .clip(CircleShape)
            .border(1.dp, palette.borderRing.copy(alpha = 0.85f), CircleShape),
        contentAlignment = Alignment.Center
    ) {
        // Instant zero-latency Canvas ticker medallion fallback (always crisp underneath)
        Canvas(modifier = Modifier.size(size)) {
            val r = this.size.minDimension / 2f
            val center = Offset(this.size.width / 2f, this.size.height / 2f)
            drawCircle(
                brush = Brush.linearGradient(
                    colors = listOf(palette.coreTop, palette.coreBottom),
                    start = Offset(0f, 0f),
                    end = Offset(this.size.width, this.size.height)
                ),
                radius = r,
                center = center
            )

            val glyphScale = when (monogram.length) {
                1 -> 0.50f
                2 -> 0.39f
                else -> 0.31f
            }
            val paint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
                color = palette.glyphColor.toArgb()
                textAlign = AndroidPaint.Align.CENTER
                textSize = this@Canvas.size.minDimension * glyphScale
                typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            }
            val fm = paint.fontMetrics
            val baselineY = center.y - (fm.ascent + fm.descent) / 2f
            drawContext.canvas.nativeCanvas.drawText(monogram, center.x, baselineY, paint)
        }

        // Live resolved MLS-01 metadata_uri logo (PNG / WebP / SVG) overlaid smoothly when present
        if (isSafePublicHttpsImageUrl(cleanIconUrl)) {
            val imageLoader = remember(context) { CoinTokenImageLoaderHolder.get(context) }
            val imageRequest = remember(context, cleanIconUrl) {
                ImageRequest.Builder(context)
                    .data(cleanIconUrl)
                    .crossfade(180)
                    .build()
            }
            AsyncImage(
                model = imageRequest,
                imageLoader = imageLoader,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(size - 2.dp)
                    .clip(CircleShape)
            )
        }
    }
}
