package com.example.poolops

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.core.content.FileProvider
import com.example.util.optCleanString
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.GlobalHistogramBinarizer
import com.google.zxing.common.HybridBinarizer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.SocketTimeoutException

data class DiscoveredPoolOpsNode(
    val nodeId: String,
    val label: String,
    val baseUrl: String,
    val tailscaleUrl: String = "",
    val port: Int = 3001,
    val pairCodeActive: Boolean = false
)

/**
 * Zero-config Home Wi-Fi LAN discovery (`UDP 41235`) for ML-PoolOps desktop instances
 * plus zero-permission, zero-dependency ZXing QR decoder for camera captures.
 */
object PoolOpsLanDiscovery {
    const val UDP_DISCOVERY_PORT = 41235
    const val PROBE_MAGIC = "ML_POOLOPS_DISCOVER_V1"

    suspend fun discoverOnLan(timeoutMs: Long = 1_600L): List<DiscoveredPoolOpsNode> =
        withContext(Dispatchers.IO) {
            val found = LinkedHashMap<String, DiscoveredPoolOpsNode>()
            runCatching {
                DatagramSocket().use { socket ->
                    socket.broadcast = true
                    socket.soTimeout = 350

                    val probeBytes = PROBE_MAGIC.toByteArray(Charsets.UTF_8)
                    val targets = LinkedHashSet<InetAddress>().apply {
                        runCatching { add(InetAddress.getByName("255.255.255.255")) }
                        runCatching {
                            val ifaces = NetworkInterface.getNetworkInterfaces()
                            while (ifaces != null && ifaces.hasMoreElements()) {
                                val ni = ifaces.nextElement()
                                if (!ni.isUp || ni.isLoopback) continue
                                ni.interfaceAddresses.forEach { ia ->
                                    ia.broadcast?.let { add(it) }
                                }
                            }
                        }
                    }

                    targets.forEach { dest ->
                        runCatching {
                            socket.send(DatagramPacket(probeBytes, probeBytes.size, dest, UDP_DISCOVERY_PORT))
                        }
                    }

                    val deadline = System.currentTimeMillis() + timeoutMs
                    val recvBuf = ByteArray(2048)
                    while (kotlinx.coroutines.currentCoroutineContext()[kotlinx.coroutines.Job]?.isActive != false &&
                        System.currentTimeMillis() < deadline
                    ) {
                        val packet = DatagramPacket(recvBuf, recvBuf.size)
                        try {
                            socket.receive(packet)
                            val text = String(packet.data, 0, packet.length, Charsets.UTF_8).trim()
                            val parsed = parseDiscoveryReply(text, packet.address?.hostAddress.orEmpty())
                            if (parsed != null && found.size < MAX_DISCOVERED_NODES) {
                                // Key by sender-derived baseUrl (never overwrite an earlier node via spoofed node_id)
                                found.putIfAbsent(parsed.baseUrl, parsed)
                            }
                        } catch (_: SocketTimeoutException) {
                            // Keep waiting until overall deadline expires
                        }
                    }
                }
            }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }
            found.values.toList()
        }

    private const val MAX_DISCOVERED_NODES = 16

    fun parseDiscoveryReply(rawJson: String, senderIp: String): DiscoveredPoolOpsNode? {
        return runCatching {
            val obj = JSONObject(rawJson)
            if (obj.optCleanString("proto") != "ML_POOLOPS_V1") return null
            val nodeId = obj.optCleanString("node_id")
            if (nodeId.isEmpty()) return null
            val port = obj.optInt("port", 3001).coerceIn(1, 65535)
            // Strictly bind discovered endpoint to https://<UDP-sender-IP>:<port> from a verified private/Tailscale IP.
            // Untrusted advertised base_url, tailscale_url, and pair_code_active fields in unauthenticated UDP replies are ignored.
            val cleanSender = senderIp.substringBefore('%').trim()
            if (cleanSender.isBlank() || !PoolOpsTransportGuard.isPrivateOrTailscaleHost(cleanSender)) {
                return null
            }
            val hostFmt = if (cleanSender.contains(':') && !cleanSender.startsWith("[")) "[$cleanSender]" else cleanSender
            val resolvedBase = "https://$hostFmt:$port"
            DiscoveredPoolOpsNode(
                nodeId = nodeId,
                label = obj.optCleanString("label", nodeId).ifBlank { nodeId },
                baseUrl = resolvedBase,
                tailscaleUrl = "",
                port = port,
                pairCodeActive = false
            )
        }.getOrNull()
    }

    fun createTempQrCaptureTarget(context: Context): Pair<File, Uri> {
        val dir = File(context.cacheDir, "exports").apply { mkdirs() }
        val cutoff = System.currentTimeMillis() - 15 * 60_000L
        runCatching {
            dir.listFiles()?.forEach { f ->
                if (f.isFile && f.name.startsWith("qr_capture_") && f.lastModified() < cutoff) {
                    f.delete()
                }
            }
        }
        val file = File(dir, "qr_capture_${System.currentTimeMillis()}.jpg")
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        return file to uri
    }

    suspend fun decodeQrFromFileAndCleanup(file: File): String? = withContext(Dispatchers.Default) {
        try {
            if (!file.exists() || file.length() <= 0L) return@withContext null
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            val maxDim = maxOf(bounds.outWidth, bounds.outHeight).coerceAtLeast(1)
            var sampleSize = 1
            while (maxDim / sampleSize > 1400) {
                sampleSize *= 2
            }
            val opts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
            val bmp = BitmapFactory.decodeFile(file.absolutePath, opts) ?: return@withContext null
            try {
                decodeQrFromBitmap(bmp)
            } finally {
                bmp.recycle()
            }
        } finally {
            runCatching { file.delete() }
        }
    }

    fun decodeQrFromBitmap(bitmap: Bitmap): String? {
        val w = bitmap.width
        val h = bitmap.height
        if (w <= 0 || h <= 0) return null
        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
        val source = RGBLuminanceSource(w, h, pixels)
        val hints = mapOf(
            DecodeHintType.TRY_HARDER to true,
            DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE)
        )
        val reader = MultiFormatReader().apply { setHints(hints) }
        return runCatching {
            reader.decode(BinaryBitmap(HybridBinarizer(source))).text?.trim()
        }.getOrNull()
            ?: runCatching {
                reader.reset()
                reader.decode(BinaryBitmap(GlobalHistogramBinarizer(source))).text?.trim()
            }.getOrNull()
    }
}
