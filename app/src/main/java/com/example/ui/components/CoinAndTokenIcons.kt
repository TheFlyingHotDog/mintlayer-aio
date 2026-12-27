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
import androidx.compose.ui.draw.drawWithCache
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
import okhttp3.MediaType
import okhttp3.OkHttpClient
import okhttp3.ResponseBody
import okio.Buffer
import okio.BufferedSource
import okio.ForwardingSource
import okio.buffer

private const val MAX_TOKEN_ICON_BYTES = 2L * 1024L * 1024L // 2 MB cap per remote icon

/**
 * Enforces a hard cumulative byte ceiling on streamed HTTP bodies (including `Transfer-Encoding: chunked`
 * responses where `Content-Length == -1L`) so untrusted remote MLS-01 token icons cannot bypass the cap.
 */
private class BoundedTokenIconResponseBody(
    private val delegate: ResponseBody,
    private val maxBytes: Long
) : ResponseBody() {
    override fun contentType(): MediaType? = delegate.contentType()

    override fun contentLength(): Long = delegate.contentLength()

    override fun source(): BufferedSource {
        val countingSource = object : ForwardingSource(delegate.source()) {
            private var totalRead = 0L

            override fun read(sink: Buffer, byteCount: Long): Long {
                val read = super.read(sink, byteCount)
                if (read > 0L) {
                    totalRead += read
                    if (totalRead > maxBytes) {
                        throw IOException("Token icon stream exceeded maximum allowed size ($maxBytes bytes).")
                    }
                }
                return read
            }
        }
        return countingSource.buffer()
    }

    override fun close() = delegate.close()
}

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
            val body = resp.body
            if (body != null) {
                val contentLen = body.contentLength()
                if (contentLen > MAX_TOKEN_ICON_BYTES) {
                    resp.close()
                    throw IOException("Token icon exceeds maximum allowed size ($contentLen bytes).")
                }
                return@addInterceptor resp.newBuilder()
                    .body(BoundedTokenIconResponseBody(body, MAX_TOKEN_ICON_BYTES))
                    .build()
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
    Box(
        modifier = modifier.drawWithCache {
            val r = size.minDimension / 2f
            val center = Offset(size.width / 2f, size.height / 2f)
            val fillBrush = Brush.linearGradient(
                colors = listOf(Color(0xFF072B22), Color(0xFF031410)),
                start = Offset(0f, 0f),
                end = Offset(size.width, size.height)
            )
            val ringBrush = Brush.linearGradient(
                colors = listOf(Color(0xFF37DB8C), Color(0xFF1EB974)),
                start = Offset(0f, 0f),
                end = Offset(size.width, size.height)
            )
            val ringStroke = Stroke(width = 1.25.dp.toPx())
            val ringR = r - 0.75.dp.toPx()

            // Official Mintlayer emblem geometry from mintlayer.org (viewBox 30.1878 x 29.8286)
            val vw = 30.1878f
            val vh = 29.8286f
            val emblemSpan = size.minDimension * 0.57f
            val scale = minOf(emblemSpan / vw, emblemSpan / vh)
            val ox = (size.width - vw * scale) / 2f
            val oy = (size.height - vh * scale) / 2f
            fun px(x: Float): Float = ox + x * scale
            fun py(y: Float): Float = oy + y * scale

            val officialEmblemPath = Path().apply {
                // Far-left full vertical pillar
                moveTo(px(0f), py(0f))
                lineTo(px(5.76399f), py(2.42681f))
                lineTo(px(5.76399f), py(27.4018f))
                lineTo(px(0f), py(29.8286f))
                close()

                // Far-right full vertical pillar
                moveTo(px(30.1878f), py(29.8286f))
                lineTo(px(24.4238f), py(27.4018f))
                lineTo(px(24.4238f), py(2.42681f))
                lineTo(px(30.1878f), py(0f))
                close()

                // Inner-left lower staggered slab
                moveTo(px(8.18848f), py(26.4021f))
                lineTo(px(13.8824f), py(24.0041f))
                lineTo(px(13.8824f), py(14.4048f))
                lineTo(px(8.18848f), py(12.0068f))
                close()

                // Inner-right upper staggered slab
                moveTo(px(21.9991f), py(3.44165f))
                lineTo(px(16.3071f), py(5.83957f))
                lineTo(px(16.3071f), py(15.4043f))
                lineTo(px(21.9991f), py(17.8022f))
                close()
            }
            val officialMintBrush = Brush.verticalGradient(
                colors = listOf(Color(0xFF47E69A), Color(0xFF37DB8C), Color(0xFF28C67A)),
                startY = oy,
                endY = oy + vh * scale
            )

            onDrawBehind {
                drawCircle(brush = fillBrush, radius = r, center = center)
                drawCircle(brush = ringBrush, radius = ringR, center = center, style = ringStroke)
                drawPath(path = officialEmblemPath, brush = officialMintBrush)
            }
        }
    )
}

@Composable
private fun UsdtTetherEmblem(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier.drawWithCache {
            val r = size.minDimension / 2f
            val center = Offset(size.width / 2f, size.height / 2f)
            val fillBrush = Brush.linearGradient(
                colors = listOf(Color(0xFF33B88E), Color(0xFF1D8463)),
                start = Offset(0f, 0f),
                end = Offset(size.width, size.height)
            )
            val ringR = r - 0.7.dp.toPx()
            val ringStroke = Stroke(width = 1.1.dp.toPx())
            val strokeW = (size.minDimension * 0.115f).coerceAtLeast(1.6f)
            val cx = size.width * 0.5f
            val topBarY = size.height * 0.30f
            val ovalStroke = Stroke(width = (strokeW * 0.68f).coerceAtLeast(1.2f))

            onDrawBehind {
                drawCircle(brush = fillBrush, radius = r, center = center)
                drawCircle(color = Color(0xFF66ECC1).copy(alpha = 0.78f), radius = ringR, center = center, style = ringStroke)
                drawLine(color = Color.White, start = Offset(size.width * 0.27f, topBarY), end = Offset(size.width * 0.73f, topBarY), strokeWidth = strokeW, cap = StrokeCap.Round)
                drawLine(color = Color.White, start = Offset(cx, topBarY), end = Offset(cx, size.height * 0.75f), strokeWidth = strokeW, cap = StrokeCap.Round)
                drawOval(color = Color.White, topLeft = Offset(size.width * 0.24f, size.height * 0.42f), size = Size(size.width * 0.52f, size.height * 0.16f), style = ovalStroke)
            }
        }
    )
}

@Composable
private fun BitcoinEmblem(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier.drawWithCache {
            val r = size.minDimension / 2f
            val center = Offset(size.width / 2f, size.height / 2f)
            val fillBrush = Brush.linearGradient(
                colors = listOf(Color(0xFFFFA834), Color(0xFFE07606)),
                start = Offset(0f, 0f),
                end = Offset(size.width, size.height)
            )
            val ringR = r - 0.7.dp.toPx()
            val ringStroke = Stroke(width = 1.1.dp.toPx())
            val strokeW = (size.minDimension * 0.095f).coerceAtLeast(1.4f)
            val leftStemX = size.width * 0.39f
            val tick1X = size.width * 0.44f
            val tick2X = size.width * 0.54f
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
            val bStroke = Stroke(width = strokeW, cap = StrokeCap.Round, join = StrokeJoin.Round)

            onDrawBehind {
                drawCircle(brush = fillBrush, radius = r, center = center)
                drawCircle(color = Color(0xFFFFCE85).copy(alpha = 0.8f), radius = ringR, center = center, style = ringStroke)
                rotate(degrees = 10f, pivot = center) {
                    drawLine(color = Color.White, start = Offset(tick1X, size.height * 0.20f), end = Offset(tick1X, size.height * 0.80f), strokeWidth = strokeW * 0.78f, cap = StrokeCap.Round)
                    drawLine(color = Color.White, start = Offset(tick2X, size.height * 0.20f), end = Offset(tick2X, size.height * 0.80f), strokeWidth = strokeW * 0.78f, cap = StrokeCap.Round)
                    drawPath(path = bPath, color = Color.White, style = bStroke)
                }
            }
        }
    )
}

@Composable
private fun HashlockContractEmblem(modifier: Modifier = Modifier) {
    val accentColor = PurpleAccent
    Box(
        modifier = modifier.drawWithCache {
            val r = size.minDimension / 2f
            val center = Offset(size.width / 2f, size.height / 2f)
            val fillBrush = Brush.linearGradient(
                colors = listOf(Color(0xFF28183E), Color(0xFF12091E)),
                start = Offset(0f, 0f),
                end = Offset(size.width, size.height)
            )
            val ringR = r - 0.7.dp.toPx()
            val ringStroke = Stroke(width = 1.2.dp.toPx())
            val strokeW = (size.minDimension * 0.10f).coerceAtLeast(1.4f)
            val shackleStroke = Stroke(width = strokeW, cap = StrokeCap.Round)
            val cornerR = androidx.compose.ui.geometry.CornerRadius(2.dp.toPx(), 2.dp.toPx())

            onDrawBehind {
                drawCircle(brush = fillBrush, radius = r, center = center)
                drawCircle(color = accentColor, radius = ringR, center = center, style = ringStroke)
                drawArc(
                    color = accentColor,
                    startAngle = 180f,
                    sweepAngle = 180f,
                    useCenter = false,
                    topLeft = Offset(size.width * 0.34f, size.height * 0.25f),
                    size = Size(size.width * 0.32f, size.height * 0.30f),
                    style = shackleStroke
                )
                drawRoundRect(
                    color = accentColor,
                    topLeft = Offset(size.width * 0.29f, size.height * 0.44f),
                    size = Size(size.width * 0.42f, size.height * 0.31f),
                    cornerRadius = cornerR
                )
            }
        }
    )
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
