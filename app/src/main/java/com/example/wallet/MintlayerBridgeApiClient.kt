package com.example.wallet

import com.example.data.model.MintlayerBech32mCodec
import com.example.data.model.MintlayerNetwork
import com.example.data.remote.MintlayerApiV2Client
import java.io.IOException
import java.math.BigDecimal
import java.math.BigInteger
import java.math.RoundingMode
import java.util.Locale
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import com.example.util.SharedNetworkPool
import com.example.util.optCleanString
import com.example.util.readBoundedUtf8
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject

enum class BridgeDirection(
    val sourceChain: String,
    val destinationChain: String,
    val displayLabel: String,
    val shortBadge: String
) {
    MINTLAYER_TO_EVM("Mintlayer", "Ethereum", "Mintlayer → Ethereum (EVM)", "ML → EVM"),
    EVM_TO_MINTLAYER("Ethereum", "Mintlayer", "Ethereum (EVM) → Mintlayer", "EVM → ML")
}

class BridgeHttpRejectedException(
    val httpCode: Int,
    message: String
) : IllegalStateException(message)

enum class BridgeSettlementStage(val label: String, val stepIndex: Int) {
    PENDING_DEPOSIT("Pending Deposit", 0),
    CONFIRMING("Confirming", 1),
    COMPLETED("Completed", 2),
    FAILED("Failed / Attention", -1);

    companion object {
        fun fromRawApiState(raw: String): BridgeSettlementStage {
            val upper = raw.trim().uppercase(Locale.US)
            return when {
                upper.contains("COMPLET") || upper.contains("RELEASED") || upper.contains("SETTLED") || upper.contains("DONE") || upper.contains("SUCCESS") -> COMPLETED
                upper == "MANUAL" || upper.contains("MANUAL") || upper.contains("AMBIGUOUS") || upper.contains("FAIL") || upper.contains("REJECT") || upper.contains("ERROR") || upper.contains("EXPIRED") || upper.contains("CANCEL") || upper.contains("REVERT") -> FAILED
                upper.contains("CONFIRM") || upper.contains("DETECT") || upper.contains("BROADCAST") || upper.contains("SUBMIT") || upper.contains("PROCESS") || upper.contains("SIGN") -> CONFIRMING
                else -> PENDING_DEPOSIT
            }
        }
    }
}

enum class EvmAddressChecksumStatus {
    VALID_CHECKSUM,
    ALL_LOWERCASE_UNCHECKSUMMED,
    ALL_UPPERCASE_UNCHECKSUMMED,
    INVALID_CHECKSUM,
    INVALID_FORMAT
}

data class BridgeAssetFeeSchedule(
    val assetSymbol: String,
    val mintlayerTokenId: String?, // null = native ML Coin
    val decimals: Int = 11,
    val toEthFixedFee: Double,
    val toEthPercentFee: Double,
    val toMlFixedFee: Double,
    val toMlPercentFee: Double,
    val minBridgeAmount: Double,
    val mintlayerDepositAddress: String,
    val evmDepositAddress: String,
    val evmTokenContract: String = "",
    val isLiveFromBridgeApi: Boolean = false,
    val toEthFixedFeeDecimal: BigDecimal = BigDecimal.valueOf(toEthFixedFee),
    val toEthPercentFeeDecimal: BigDecimal = BigDecimal.valueOf(toEthPercentFee),
    val toMlFixedFeeDecimal: BigDecimal = BigDecimal.valueOf(toMlFixedFee),
    val toMlPercentFeeDecimal: BigDecimal = BigDecimal.valueOf(toMlPercentFee),
    val minBridgeAmountDecimal: BigDecimal = BigDecimal.valueOf(minBridgeAmount),
    val isLiveToEthFromBridgeApi: Boolean? = null,
    val isLiveToMlFromBridgeApi: Boolean? = null
) {
    fun isLiveForDirection(direction: BridgeDirection): Boolean = when (direction) {
        BridgeDirection.MINTLAYER_TO_EVM -> isLiveToEthFromBridgeApi ?: isLiveFromBridgeApi
        BridgeDirection.EVM_TO_MINTLAYER -> isLiveToMlFromBridgeApi ?: isLiveFromBridgeApi
    }
    /**
     * Exact Mintlayer Bridge API v1 sequential net-received calculation in [BigDecimal]:
     * `net = max(0, (amount - fixed_fee) * (1 - percentage_fee / 100))`, floored to [decimals].
     */
    fun computeNetReceivedDecimal(direction: BridgeDirection, amount: BigDecimal): BigDecimal {
        if (amount <= BigDecimal.ZERO) return BigDecimal.ZERO
        val fixed = if (direction == BridgeDirection.MINTLAYER_TO_EVM) toEthFixedFeeDecimal else toMlFixedFeeDecimal
        val pct = if (direction == BridgeDirection.MINTLAYER_TO_EVM) toEthPercentFeeDecimal else toMlPercentFeeDecimal
        val afterFixed = amount.subtract(fixed)
        if (afterFixed <= BigDecimal.ZERO) return BigDecimal.ZERO
        val multiplier = BigDecimal.ONE
            .subtract(pct.divide(ONE_HUNDRED, 18, RoundingMode.HALF_UP))
            .max(BigDecimal.ZERO)
        return afterFixed.multiply(multiplier)
            .setScale(decimals.coerceIn(0, 18), RoundingMode.DOWN)
            .max(BigDecimal.ZERO)
    }

    /**
     * Exact total bridge fee in [BigDecimal]: `amount - netReceived` under the sequential formula
     * `fixed_fee + max(0, amount - fixed_fee) * (percentage_fee / 100)`.
     */
    fun computeBridgeFeeDecimal(direction: BridgeDirection, amount: BigDecimal): BigDecimal {
        if (amount <= BigDecimal.ZERO) return BigDecimal.ZERO
        val net = computeNetReceivedDecimal(direction, amount)
        return amount.subtract(net).max(BigDecimal.ZERO)
    }

    fun computeBridgeFee(direction: BridgeDirection, amount: Double): Double =
        if (!amount.isFinite() || amount <= 0.0) 0.0
        else computeBridgeFeeDecimal(direction, BigDecimal.valueOf(amount)).toDouble()

    fun computeNetReceived(direction: BridgeDirection, amount: Double): Double =
        if (!amount.isFinite() || amount <= 0.0) 0.0
        else computeNetReceivedDecimal(direction, BigDecimal.valueOf(amount)).toDouble()

    companion object {
        private val ONE_HUNDRED = BigDecimal(100)
    }
}

data class PreparedBridgeTransferPlan(
    val direction: BridgeDirection,
    val asset: BridgeAssetFeeSchedule,
    val amountDecimal: Double,
    val amountAtoms: BigInteger,
    val bridgeFeeDecimal: Double,
    val netReceivedDecimal: Double,
    val receiverAddress: String,
    val depositAddress: String,
    val networkFeeAtoms: BigInteger,
    val changeAddress: String,
    val mlChangeAtoms: BigInteger,
    val tokenChangeAtoms: BigInteger,
    val estimatedSizeBytes: Long,
    val inclusionBlockHeight: Long,
    val evmTxHash: String = "",
    val selectedInputs: List<SpendableUtxoInputSpec> = emptyList(),
    val outputs: List<TransferOutputSpec> = emptyList(),
    val accountId: String = "",
    val amountBigDecimal: BigDecimal = BigDecimal.valueOf(amountDecimal),
    val bridgeFeeBigDecimal: BigDecimal = BigDecimal.valueOf(bridgeFeeDecimal),
    val netReceivedBigDecimal: BigDecimal = BigDecimal.valueOf(netReceivedDecimal)
) {
    val networkFeeMl: Double get() = MintlayerNetwork.atomsBigIntegerToDecimalMl(networkFeeAtoms)
}

data class TrackedBridgeTransfer(
    val requestUuid: String,
    val direction: BridgeDirection,
    val assetSymbol: String,
    val amountDecimal: Double,
    val amountAfterFeesDecimal: Double,
    val receiverAddress: String,
    val depositAddress: String,
    val sourceTxId: String = "",
    val destinationTxId: String = "",
    val signedIntentHex: String = "",
    val stage: BridgeSettlementStage = BridgeSettlementStage.PENDING_DEPOSIT,
    val rawApiState: String = "PendingDeposit",
    val updatedAtMs: Long = System.currentTimeMillis(),
    val amountBigDecimal: BigDecimal = BigDecimal.valueOf(amountDecimal),
    val amountAfterFeesBigDecimal: BigDecimal = BigDecimal.valueOf(amountAfterFeesDecimal)
)

data class BridgeLiveEvent(
    val eventType: String, // BridgeRequestNewState / DepositTransactionNewState / WithdrawalTransactionNewState
    val uuid: String,
    val rawState: String,
    val stage: BridgeSettlementStage,
    val txHash: String = ""
)

data class BridgeSubmissionOutcome(
    val transfer: TrackedBridgeTransfer,
    val optimisticWalletRecord: TransactionDetailRecord? = null
)

/**
 * Official Mintlayer-ERC20 Permanent Bridge API client (`docs.mintlayer.org/docs/build/bridge/`):
 *  - `GET /api/v1/fees`
 *  - `POST /api/v1/bridge-request`
 *  - `GET /api/v1/bridge-request/{uuid}`
 *  - `GET /api/v1/deposit-transaction/{uuid}`
 *  - `GET /api/v1/withdrawal-transaction/{uuid}`
 *  - `WS /api/v1/subscribe`
 */
class MintlayerBridgeApiClient(
    @Volatile var baseUrl: String = DEFAULT_BRIDGE_BASE_URL,
    private val httpClient: OkHttpClient = SharedNetworkPool.baseHttpClient.newBuilder()
        .connectionSpecs(SharedNetworkPool.tlsOnlyConnectionSpecs)
        .dns(SharedNetworkPool.publicOnlyDns)
        .followRedirects(false)
        .followSslRedirects(false)
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(14, TimeUnit.SECONDS)
        .writeTimeout(12, TimeUnit.SECONDS)
        .build()
) {
    private val broadcastHttpClient: OkHttpClient = httpClient.newBuilder()
        .retryOnConnectionFailure(false)
        .readTimeout(20, TimeUnit.SECONDS)
        .callTimeout(25, TimeUnit.SECONDS)
        .build()
    internal fun buildBridgeUrl(vararg pathSegments: String): HttpUrl {
        val clean = baseUrl.trim().trimEnd('/')
        val parsed = clean.toHttpUrlOrNull()
            ?: throw IllegalArgumentException("Mintlayer Bridge API endpoint URL is malformed.")
        require(parsed.isHttps) {
            "Mintlayer Bridge API endpoint must use HTTPS."
        }
        require(parsed.username.isEmpty() && parsed.password.isEmpty()) {
            "Mintlayer Bridge API endpoint must not contain embedded credentials."
        }
        val builder = parsed.newBuilder()
        for (rawSeg in pathSegments) {
            val seg = rawSeg.trim()
            require(
                seg.isNotEmpty() &&
                    seg != "." &&
                    seg != ".." &&
                    !seg.contains('/') &&
                    !seg.contains('\\') &&
                    !seg.contains('?') &&
                    !seg.contains('#')
            ) {
                "Invalid bridge URL path segment."
            }
            builder.addPathSegment(seg)
        }
        val built = builder.build()
        require(built.isHttps) { "Mintlayer Bridge API endpoint must use HTTPS." }
        return built
    }

    suspend fun fetchFeeSchedules(): Result<List<BridgeAssetFeeSchedule>> = withContext(Dispatchers.IO) {
        runCatching {
            val req = Request.Builder()
                .url(buildBridgeUrl("api", "v1", "fees"))
                .get()
                .header("Accept", "application/json")
                .header("User-Agent", "MintlayerSurveillance-BridgeClient/1.0")
                .build()
            httpClient.newCall(req).execute().use { resp ->
                val body = resp.body.readBoundedUtf8(maxBytes = 512 * 1024)?.trim().orEmpty()
                if (!resp.isSuccessful || body.isBlank()) {
                    throw IOException("Bridge /api/v1/fees returned HTTP ${resp.code}")
                }
                parseFeesJson(body)
            }
        }
    }

    suspend fun submitBridgeRequest(
        direction: BridgeDirection,
        assetSymbol: String,
        amountDecimalStr: String,
        receiverAddress: String,
        rawMintlayerTxHex: String? = null,
        signedIntentHex: String? = null,
        existingDepositTxHash: String? = null
    ): Result<TrackedBridgeTransfer> = withContext(Dispatchers.IO) {
        runCatching {
            val depositArr = JSONArray()
            if (!rawMintlayerTxHex.isNullOrBlank()) {
                depositArr.put(
                    JSONObject().apply {
                        put("raw_transaction", rawMintlayerTxHex.trim().removePrefix("0x"))
                        if (!signedIntentHex.isNullOrBlank()) {
                            put("intent", signedIntentHex.trim().removePrefix("0x"))
                        }
                    }
                )
            } else if (!existingDepositTxHash.isNullOrBlank()) {
                depositArr.put(
                    JSONObject().apply {
                        put("transaction_hash", existingDepositTxHash.trim())
                    }
                )
            }

            val payload = JSONObject().apply {
                put("source_chain", direction.sourceChain)
                put("destination_chain", direction.destinationChain)
                put("asset", assetSymbol.trim().uppercase(Locale.US))
                put("amount", amountDecimalStr.trim())
                put("receiver_address", receiverAddress.trim())
                put("deposit_transactions", depositArr)
            }

            val req = Request.Builder()
                .url(buildBridgeUrl("api", "v1", "bridge-request"))
                .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
                .header("Accept", "application/json")
                .header("User-Agent", "MintlayerSurveillance-BridgeClient/1.0")
                .build()

            broadcastHttpClient.newCall(req).execute().use { resp ->
                val respBody = resp.body.readBoundedUtf8(maxBytes = 512 * 1024)?.trim().orEmpty()
                if (!resp.isSuccessful) {
                    val err = runCatching { JSONObject(respBody).optCleanString("error", respBody) }.getOrDefault(respBody)
                    val msg = "Bridge request rejected (HTTP ${resp.code}): ${err.ifBlank { "unknown error" }}"
                    if (resp.code in 400..499) {
                        throw BridgeHttpRejectedException(resp.code, msg)
                    }
                    throw IOException(msg)
                }
                val obj = JSONObject(respBody)
                val fallbackAmtBd = runCatching { BigDecimal(amountDecimalStr.trim()) }.getOrDefault(BigDecimal.ZERO)
                parseBridgeRequestJson(
                    obj = obj,
                    fallbackDirection = direction,
                    fallbackAsset = assetSymbol,
                    fallbackAmount = fallbackAmtBd,
                    fallbackReceiver = receiverAddress,
                    fallbackSourceTxId = existingDepositTxHash.orEmpty(),
                    fallbackSignedIntent = signedIntentHex.orEmpty()
                )
            }
        }
    }

    suspend fun fetchBridgeRequestStatus(requestUuid: String): Result<TrackedBridgeTransfer> = withContext(Dispatchers.IO) {
        runCatching {
            val clean = requestUuid.trim()
            val req = Request.Builder()
                .url(buildBridgeUrl("api", "v1", "bridge-request", clean))
                .get()
                .header("Accept", "application/json")
                .build()
            httpClient.newCall(req).execute().use { resp ->
                val body = resp.body.readBoundedUtf8(maxBytes = 512 * 1024)?.trim().orEmpty()
                if (!resp.isSuccessful || body.isBlank()) {
                    throw IOException("Bridge status lookup returned HTTP ${resp.code}")
                }
                parseBridgeRequestJson(JSONObject(body))
            }
        }
    }

    suspend fun fetchDepositTransactionStatus(depositUuid: String): Result<BridgeLiveEvent> = withContext(Dispatchers.IO) {
        runCatching {
            val clean = depositUuid.trim()
            val req = Request.Builder()
                .url(buildBridgeUrl("api", "v1", "deposit-transaction", clean))
                .get()
                .header("Accept", "application/json")
                .build()
            httpClient.newCall(req).execute().use { resp ->
                val body = resp.body.readBoundedUtf8(maxBytes = 512 * 1024)?.trim().orEmpty()
                if (!resp.isSuccessful || body.isBlank()) {
                    throw IOException("Deposit status lookup returned HTTP ${resp.code}")
                }
                val obj = JSONObject(body)
                val rawState = obj.optCleanString("status").ifBlank { obj.optCleanString("state", "PendingDeposit") }
                BridgeLiveEvent(
                    eventType = "DepositTransactionNewState",
                    uuid = obj.optCleanString("uuid", clean),
                    rawState = rawState,
                    stage = BridgeSettlementStage.fromRawApiState(rawState),
                    txHash = obj.optCleanString("transaction_hash").ifBlank { obj.optCleanString("tx_hash") }
                )
            }
        }
    }

    /**
     * Connects to the official Mintlayer Bridge WebSocket endpoint (`WS /api/v1/subscribe`)
     * for real-time `BridgeRequestNewState`, `DepositTransactionNewState`, and
     * `WithdrawalTransactionNewState` events.
     */
    fun subscribeLiveEvents(): Flow<BridgeLiveEvent> = callbackFlow {
        val wsUrl = buildBridgeUrl("api", "v1", "subscribe")
            .toString()
            .replaceFirst("https://", "wss://", ignoreCase = true)

        val req = Request.Builder().url(wsUrl).build()
        val ws = httpClient.newWebSocket(
            req,
            object : WebSocketListener() {
                override fun onMessage(webSocket: WebSocket, text: String) {
                    parseWsEventJson(text)?.let { trySend(it) }
                }

                override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                    runCatching { webSocket.close(code, reason) }
                    close()
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    close()
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    close()
                }
            }
        )
        awaitClose { ws.close(1000, "closed") }
    }

    private fun parseOptionalNonNegativeDecimal(
        obj: JSONObject?,
        stripPercent: Boolean,
        vararg keys: String
    ): BigDecimal? {
        if (obj == null) return null
        for (key in keys) {
            if (!obj.has(key) || obj.isNull(key)) continue
            val raw = obj.opt(key) ?: continue
            val text = when (raw) {
                is Number -> {
                    val d = raw.toDouble()
                    if (!d.isFinite()) continue
                    raw.toString()
                }
                is String -> raw.trim()
                else -> continue
            }
            val cleaned = if (stripPercent) text.removeSuffix("%").trim() else text
            if (cleaned.isEmpty() || cleaned.equals("null", ignoreCase = true)) continue
            val bd = runCatching { BigDecimal(cleaned) }.getOrNull() ?: continue
            if (bd >= BigDecimal.ZERO) return bd
        }
        return null
    }

    internal fun parseFeesJson(rawBody: String): List<BridgeAssetFeeSchedule> {
        val parsed = ArrayList<BridgeAssetFeeSchedule>()
        val defaultsBySym = DEFAULT_BRIDGE_FEE_SCHEDULES.associateBy { it.assetSymbol.uppercase(Locale.US) }

        val rootObj = runCatching { JSONObject(rawBody) }.getOrNull()
        val feesObj = rootObj?.optJSONObject("fees") ?: rootObj
        if (feesObj != null) {
            val keys = feesObj.keys()
            while (keys.hasNext()) {
                val rawKey = keys.next()
                val entry = feesObj.optJSONObject(rawKey) ?: continue
                val assetSym = rawKey.trim().uppercase(Locale.US)
                if (assetSym.isBlank()) continue
                val toEth = entry.optJSONObject("to_eth")
                    ?: entry.optJSONObject("mintlayer_to_ethereum")
                    ?: entry.optJSONObject("ml_to_eth")
                    ?: entry.optJSONObject("mintlayer_to_evm")
                val toMl = entry.optJSONObject("to_ml")
                    ?: entry.optJSONObject("ethereum_to_mintlayer")
                    ?: entry.optJSONObject("eth_to_ml")
                    ?: entry.optJSONObject("evm_to_mintlayer")
                val def = defaultsBySym[assetSym]

                val liveToEthFixed = parseOptionalNonNegativeDecimal(toEth, stripPercent = false, "fixed_fee", "fixed")
                val liveToEthPct = parseOptionalNonNegativeDecimal(toEth, stripPercent = true, "percentage_fee", "percentage")
                val liveToMlFixed = parseOptionalNonNegativeDecimal(toMl, stripPercent = false, "fixed_fee", "fixed")
                val liveToMlPct = parseOptionalNonNegativeDecimal(toMl, stripPercent = true, "percentage_fee", "percentage")
                val liveMinAmt = parseOptionalNonNegativeDecimal(
                    entry,
                    stripPercent = false,
                    "min_amount",
                    "min_bridge_amount",
                    "minimum_amount"
                ) ?: parseOptionalNonNegativeDecimal(toEth, stripPercent = false, "min_amount", "minimum_amount")

                // P0-4: Mark isLiveFromBridgeApi = true ONLY when live fee fields actually parsed from JSON.
                val hasLiveToEth = liveToEthFixed != null && liveToEthPct != null
                val hasLiveToMl = liveToMlFixed != null && liveToMlPct != null
                val isLiveParsed = hasLiveToEth || hasLiveToMl

                val effToEthFixed = liveToEthFixed ?: def?.toEthFixedFeeDecimal ?: BigDecimal("25")
                val effToEthPct = liveToEthPct ?: def?.toEthPercentFeeDecimal ?: BigDecimal("0.1")
                val effToMlFixed = liveToMlFixed ?: def?.toMlFixedFeeDecimal ?: BigDecimal("5")
                val effToMlPct = liveToMlPct ?: def?.toMlPercentFeeDecimal ?: BigDecimal("0.1")
                val effMinAmt = liveMinAmt ?: def?.minBridgeAmountDecimal ?: BigDecimal("50")

                parsed.add(
                    BridgeAssetFeeSchedule(
                        assetSymbol = assetSym,
                        mintlayerTokenId = entry.optCleanString("token_id")
                            .ifBlank { entry.optCleanString("mintlayer_token_id", def?.mintlayerTokenId.orEmpty()) }
                            .takeIf { it.isNotBlank() },
                        decimals = entry.optInt("decimals", def?.decimals ?: 11),
                        toEthFixedFee = effToEthFixed.toDouble(),
                        toEthPercentFee = effToEthPct.toDouble(),
                        toMlFixedFee = effToMlFixed.toDouble(),
                        toMlPercentFee = effToMlPct.toDouble(),
                        minBridgeAmount = effMinAmt.toDouble(),
                        mintlayerDepositAddress = entry.optCleanString("mintlayer_deposit_address", def?.mintlayerDepositAddress.orEmpty()),
                        evmDepositAddress = entry.optCleanString("evm_deposit_address", def?.evmDepositAddress.orEmpty()),
                        evmTokenContract = entry.optCleanString("evm_token_contract", def?.evmTokenContract.orEmpty()),
                        isLiveFromBridgeApi = isLiveParsed,
                        toEthFixedFeeDecimal = effToEthFixed,
                        toEthPercentFeeDecimal = effToEthPct,
                        toMlFixedFeeDecimal = effToMlFixed,
                        toMlPercentFeeDecimal = effToMlPct,
                        minBridgeAmountDecimal = effMinAmt,
                        isLiveToEthFromBridgeApi = hasLiveToEth,
                        isLiveToMlFromBridgeApi = hasLiveToMl
                    )
                )
            }
        }
        return parsed.ifEmpty { DEFAULT_BRIDGE_FEE_SCHEDULES }
    }

    internal fun parseBridgeRequestJson(
        obj: JSONObject,
        fallbackDirection: BridgeDirection = BridgeDirection.MINTLAYER_TO_EVM,
        fallbackAsset: String = "ML",
        fallbackAmount: BigDecimal = BigDecimal.ZERO,
        fallbackReceiver: String = "",
        fallbackSourceTxId: String = "",
        fallbackSignedIntent: String = ""
    ): TrackedBridgeTransfer {
        val srcChain = obj.optCleanString("source_chain", fallbackDirection.sourceChain)
        val direction = if (srcChain.equals("Ethereum", ignoreCase = true) || srcChain.contains("EVM", ignoreCase = true)) {
            BridgeDirection.EVM_TO_MINTLAYER
        } else {
            BridgeDirection.MINTLAYER_TO_EVM
        }
        val rawState = obj.optCleanString("status").ifBlank { obj.optCleanString("state", "PendingDeposit") }
        // P0-4: Match official Bridge API v1 `bridge_request_uuid` field and FAIL CLOSED if absent.
        // Never fabricate a fake local UUID that cannot be queried or recovered on the bridge server.
        val uuid = obj.optCleanString("bridge_request_uuid")
            .ifBlank { obj.optCleanString("uuid") }
            .ifBlank { obj.optCleanString("id") }
        if (uuid.isBlank()) {
            throw IOException("Mintlayer Bridge API response is missing required bridge_request_uuid.")
        }
        val amountBd = parseOptionalNonNegativeDecimal(obj, stripPercent = false, "amount") ?: fallbackAmount
        val afterFeesBd = parseOptionalNonNegativeDecimal(obj, stripPercent = false, "amount_after_fees", "net_amount") ?: amountBd
        val deposits = obj.optJSONArray("deposit_transactions")
        val firstDepositTx = deposits?.optJSONObject(0)?.optCleanString("transaction_hash").orEmpty().ifBlank { fallbackSourceTxId }
        val withdrawals = obj.optJSONArray("withdrawal_transactions")
        val firstWithdrawTx = withdrawals?.optJSONObject(0)?.optCleanString("transaction_hash").orEmpty()

        return TrackedBridgeTransfer(
            requestUuid = uuid,
            direction = direction,
            assetSymbol = obj.optCleanString("asset", fallbackAsset).uppercase(Locale.US),
            amountDecimal = amountBd.toDouble(),
            amountAfterFeesDecimal = afterFeesBd.toDouble(),
            receiverAddress = obj.optCleanString("receiver_address", fallbackReceiver),
            depositAddress = obj.optCleanString("deposit_address")
                .ifBlank { obj.optCleanString("mintlayer_deposit_address") }
                .ifBlank { obj.optCleanString("evm_deposit_address") },
            sourceTxId = firstDepositTx,
            destinationTxId = firstWithdrawTx,
            signedIntentHex = fallbackSignedIntent,
            stage = BridgeSettlementStage.fromRawApiState(rawState),
            rawApiState = rawState,
            updatedAtMs = System.currentTimeMillis(),
            amountBigDecimal = amountBd,
            amountAfterFeesBigDecimal = afterFeesBd
        )
    }

    internal fun parseWsEventJson(rawText: String): BridgeLiveEvent? = runCatching {
        val obj = JSONObject(rawText)
        val type = obj.optCleanString("event").ifBlank { obj.optCleanString("type") }
        val data = obj.optJSONObject("data") ?: obj
        val uuid = data.optCleanString("bridge_request_uuid")
            .ifBlank { data.optCleanString("uuid") }
            .ifBlank { data.optCleanString("request_uuid") }
        val rawState = data.optCleanString("new_state")
            .ifBlank { data.optCleanString("status") }
            .ifBlank { data.optCleanString("state") }
        if (uuid.isBlank() && rawState.isBlank()) return@runCatching null
        BridgeLiveEvent(
            eventType = type.ifBlank { "BridgeRequestNewState" },
            uuid = uuid,
            rawState = rawState,
            stage = BridgeSettlementStage.fromRawApiState(rawState),
            txHash = data.optCleanString("transaction_hash").ifBlank { data.optCleanString("tx_hash") }
        )
    }.getOrNull()

    companion object {
        const val DEFAULT_BRIDGE_BASE_URL = "https://bridge-api.mintlayer.org"

        val DEFAULT_BRIDGE_FEE_SCHEDULES = listOf(
            BridgeAssetFeeSchedule(
                assetSymbol = "ML",
                mintlayerTokenId = null,
                decimals = 11,
                toEthFixedFee = 25.0,
                toEthPercentFee = 0.10,
                toMlFixedFee = 5.0,
                toMlPercentFee = 0.10,
                minBridgeAmount = 100.0,
                mintlayerDepositAddress = "",
                evmDepositAddress = "",
                evmTokenContract = "",
                isLiveFromBridgeApi = false
            ),
            BridgeAssetFeeSchedule(
                assetSymbol = "GOLD",
                mintlayerTokenId = null,
                decimals = 8,
                toEthFixedFee = 0.01,
                toEthPercentFee = 0.15,
                toMlFixedFee = 0.005,
                toMlPercentFee = 0.15,
                minBridgeAmount = 0.1,
                mintlayerDepositAddress = "",
                evmDepositAddress = "",
                isLiveFromBridgeApi = false
            ),
            BridgeAssetFeeSchedule(
                assetSymbol = "USDT",
                mintlayerTokenId = null,
                decimals = 6,
                toEthFixedFee = 3.0,
                toEthPercentFee = 0.10,
                toMlFixedFee = 1.0,
                toMlPercentFee = 0.10,
                minBridgeAmount = 20.0,
                mintlayerDepositAddress = "",
                evmDepositAddress = "",
                evmTokenContract = "0xdAC17F958D2ee523a2206206994597C13D831ec7",
                isLiveFromBridgeApi = false
            )
        )
    }
}

/**
 * Orchestrates bidirectional Permanent EVM Bridge transfers (`Mintlayer <-> Ethereum/EVM`):
 *  - Validates destination address format (`0x...` EVM or `mtc1...` Mintlayer), minimum bridge
 *    amount, and fixed + percentage bridge fees.
 *  - For `Mintlayer -> EVM`, builds the Mintlayer deposit transaction + cryptographic intent
 *    (`signTransactionIntent`) bound to the receiver `0x...` address, submits to `/api/v1/bridge-request`,
 *    and emits an optimistic `MEMPOOL` `WalletTxActionType.EVM_BRIDGE` entry in Wallet Activity.
 *  - For `EVM -> Mintlayer`, generates deposit instructions and submits the user's EVM deposit tx
 *    hash to `/api/v1/bridge-request` for live `Pending Deposit -> Confirming -> Completed` tracking.
 */
class MintlayerBridgeOrchestrator(
    private val bridgeApiClient: MintlayerBridgeApiClient = MintlayerBridgeApiClient(),
    private val cryptoEngine: MintlayerCryptoEngine = NativeMintlayerCryptoEngine,
    private val apiV2Client: MintlayerApiV2Client? = null,
    val pendingSpentTracker: PendingSpentUtxoTracker? = null
) {

    suspend fun prepareBridgeTransfer(
        direction: BridgeDirection,
        asset: BridgeAssetFeeSchedule,
        amountDecimal: Double,
        receiverAddress: String,
        depositAddressOverride: String = "",
        evmTxHash: String = "",
        snapshot: NonCustodialWalletSnapshot? = null,
        feeRateOverrideAtomsPerKb: BigInteger? = null,
        accountId: String = "",
        requireLiveSchedule: Boolean = false
    ): Result<PreparedBridgeTransferPlan> {
        if (!amountDecimal.isFinite() || amountDecimal <= 0.0) {
            return Result.failure(IllegalArgumentException("Enter a bridge amount greater than 0."))
        }
        return prepareBridgeTransfer(
            direction = direction,
            asset = asset,
            amountDecimal = BigDecimal.valueOf(amountDecimal),
            receiverAddress = receiverAddress,
            depositAddressOverride = depositAddressOverride,
            evmTxHash = evmTxHash,
            snapshot = snapshot,
            feeRateOverrideAtomsPerKb = feeRateOverrideAtomsPerKb,
            accountId = accountId,
            requireLiveSchedule = requireLiveSchedule
        )
    }

    suspend fun prepareBridgeTransfer(
        direction: BridgeDirection,
        asset: BridgeAssetFeeSchedule,
        amountDecimal: BigDecimal,
        receiverAddress: String,
        depositAddressOverride: String = "",
        evmTxHash: String = "",
        snapshot: NonCustodialWalletSnapshot? = null,
        feeRateOverrideAtomsPerKb: BigInteger? = null,
        accountId: String = "",
        requireLiveSchedule: Boolean = false
    ): Result<PreparedBridgeTransferPlan> = withContext(Dispatchers.IO) {
        if (requireLiveSchedule && !asset.isLiveForDirection(direction)) {
            return@withContext Result.failure(
                IllegalStateException(
                    "Live Bridge API fee schedules for ${direction.shortBadge} are not synced yet. Refresh bridge fees to obtain official fees and vault addresses before bridging."
                )
            )
        }
        if (amountDecimal <= BigDecimal.ZERO) {
            return@withContext Result.failure(IllegalArgumentException("Enter a bridge amount greater than 0."))
        }
        val scaleDigits = asset.decimals.coerceIn(0, 18)
        val scale = BigDecimal.TEN.pow(scaleDigits)
        val amountAtoms = amountDecimal.multiply(scale).setScale(0, RoundingMode.DOWN).toBigInteger()
        if (amountAtoms <= BigInteger.ZERO) {
            return@withContext Result.failure(IllegalArgumentException("Bridge amount is smaller than 1 base unit of ${asset.assetSymbol}."))
        }
        val canonicalAmountBd = BigDecimal(amountAtoms).movePointLeft(scaleDigits)
        if (canonicalAmountBd < asset.minBridgeAmountDecimal) {
            return@withContext Result.failure(
                IllegalArgumentException(
                    "Amount is below the minimum bridge transfer (${asset.minBridgeAmountDecimal.stripTrailingZeros().toPlainString()} ${asset.assetSymbol})."
                )
            )
        }
        val bridgeFeeBd = asset.computeBridgeFeeDecimal(direction, canonicalAmountBd)
        val netReceivedBd = asset.computeNetReceivedDecimal(direction, canonicalAmountBd)
        if (netReceivedBd <= BigDecimal.ZERO) {
            return@withContext Result.failure(
                IllegalArgumentException(
                    "Bridge amount must exceed the bridge fee (${bridgeFeeBd.stripTrailingZeros().toPlainString()} ${asset.assetSymbol})."
                )
            )
        }

        val cleanReceiver = receiverAddress.trim()
        when (direction) {
            BridgeDirection.MINTLAYER_TO_EVM -> {
                val evmStatus = evaluateEvmAddress(cleanReceiver)
                if (evmStatus == EvmAddressChecksumStatus.INVALID_FORMAT) {
                    return@withContext Result.failure(IllegalArgumentException("Enter a valid Ethereum/EVM receiver address (0x followed by 40 hex chars)."))
                }
                if (evmStatus == EvmAddressChecksumStatus.INVALID_CHECKSUM) {
                    return@withContext Result.failure(
                        IllegalArgumentException(
                            "Ethereum receiver address failed EIP-55 mixed-case checksum validation. Check for typos before bridging."
                        )
                    )
                }
                if (cleanReceiver.equals(ZERO_EVM_ADDRESS, ignoreCase = true)) {
                    return@withContext Result.failure(IllegalArgumentException("Cannot bridge funds to the zero burn address ($ZERO_EVM_ADDRESS)."))
                }
                val snap = snapshot
                    ?: return@withContext Result.failure(IllegalStateException("Sync your non-custodial Mintlayer wallet before bridging Mintlayer → EVM."))
                // P0-4 / P1-8: Reject unverified arbitrary manual deposit address overrides.
                val officialDeposit = asset.mintlayerDepositAddress.trim()
                val rawOverride = depositAddressOverride.trim()
                if (rawOverride.isNotEmpty() && (officialDeposit.isEmpty() || !rawOverride.equals(officialDeposit, ignoreCase = true))) {
                    return@withContext Result.failure(
                        IllegalArgumentException(
                            "Unverified manual Mintlayer Bridge deposit address overrides are blocked for fund safety. Sync live bridge fees to use the official vault address."
                        )
                    )
                }
                val depositAddr = officialDeposit
                val depositValidation = MintlayerBech32mCodec.validate(depositAddr)
                val depositHrp = depositValidation.hrp.lowercase(Locale.US)
                if (depositHrp in MintlayerBech32mCodec.SCRIPT_HASH_HRPS) {
                    return@withContext Result.failure(
                        IllegalArgumentException(
                            "Payments to script-hash destinations (${depositHrp}1...) are not supported in Mintlayer Core v1.5.2+ because script-hash outputs cannot currently be spent."
                        )
                    )
                }
                if (!depositValidation.isValidMainnet || depositHrp !in MintlayerBech32mCodec.SENDABLE_MAINNET_ADDRESS_HRPS) {
                    return@withContext Result.failure(
                        IllegalArgumentException("Official Mintlayer Bridge deposit address (mtc1...) is missing or invalid. Refresh live bridge fee schedules first.")
                    )
                }

                val feeRate = feeRateOverrideAtomsPerKb
                    ?: apiV2Client?.fetchFeeRateAtomsPerKb(1)
                    ?: BigInteger("100000000000")
                val inclusionHeight = (snap.chainTipHeight.takeIf { it > 0L }
                    ?: apiV2Client?.fetchChainTipHeight()
                    ?: 810_000L) + 1L
                val changeAddr = snap.nextUnusedChangeAddress.ifBlank { snap.primaryReceiveAddress }
                val isNativeMl = asset.assetSymbol.trim().equals("ML", ignoreCase = true)
                val cleanTokenId = asset.mintlayerTokenId?.trim().orEmpty()
                if (!isNativeMl) {
                    val tokenValidation = MintlayerBech32mCodec.validate(cleanTokenId)
                    if (cleanTokenId.isBlank() ||
                        !tokenValidation.isValidMainnet ||
                        !tokenValidation.hrp.equals("mmltk", ignoreCase = true)
                    ) {
                        return@withContext Result.failure(
                            IllegalStateException(
                                "Bridge token ID for ${asset.assetSymbol} is missing or unverified. Sync live bridge fee schedules before bridging non-ML assets so native ML is never sent by mistake."
                            )
                        )
                    }
                } else if (cleanTokenId.isNotBlank()) {
                    return@withContext Result.failure(
                        IllegalArgumentException("Native ML bridge schedule unexpectedly contains a token ID ($cleanTokenId).")
                    )
                }

                val availableBridgeUtxos = pendingSpentTracker?.filterUnspentMl(accountId, snap.spendableUtxos)
                    ?: snap.spendableUtxos
                val selectedTokens = ArrayList<SpendableUtxoInputSpec>()
                var tokenSum = BigInteger.ZERO
                if (!isNativeMl) {
                    val tokenUtxos = availableBridgeUtxos
                        .filter {
                            !it.isUntransferredIssueNft &&
                                it.tokenId.equals(cleanTokenId, ignoreCase = true) &&
                                it.tokenAtoms > BigInteger.ZERO
                        }
                        .sortedByDescending { it.tokenAtoms }
                    for (u in tokenUtxos) {
                        selectedTokens.add(u)
                        tokenSum += u.tokenAtoms
                        if (tokenSum >= amountAtoms) break
                    }
                    if (tokenSum < amountAtoms) {
                        return@withContext Result.failure(IllegalStateException("Insufficient spendable ${asset.assetSymbol} for bridge deposit."))
                    }
                }
                val tokenChange = if (!isNativeMl) (tokenSum - amountAtoms).max(BigInteger.ZERO) else BigInteger.ZERO

                val coinUtxos = availableBridgeUtxos
                    .filter { it.tokenId.isNullOrBlank() && it.coinAtoms > BigInteger.ZERO }
                    .sortedByDescending { it.coinAtoms }
                val mlForDeposit = if (isNativeMl) amountAtoms else BigInteger.ZERO

                val selectedCoins = ArrayList<SpendableUtxoInputSpec>()
                var coinSum = BigInteger.ZERO
                var estBytes = 320L
                var netFeeAtoms = MintlayerTransactionBuilder.computeFeeAtoms(estBytes, feeRate)

                for (u in coinUtxos) {
                    selectedCoins.add(u)
                    coinSum += u.coinAtoms
                    val inputs = selectedTokens + selectedCoins
                    val outs = buildList {
                        if (isNativeMl) add(TransferOutputSpec.CoinTransfer(depositAddr, amountAtoms))
                        else add(TransferOutputSpec.TokenTransfer(depositAddr, cleanTokenId, amountAtoms))
                        if (tokenChange > BigInteger.ZERO && !isNativeMl) add(TransferOutputSpec.TokenTransfer(changeAddr, cleanTokenId, tokenChange))
                        val remMl = (coinSum - mlForDeposit).max(BigInteger.ZERO)
                        if (remMl > BigInteger.ZERO) add(TransferOutputSpec.CoinTransfer(changeAddr, remMl))
                    }
                    estBytes = runCatching { cryptoEngine.estimateTransferSizeBytes(inputs, outs) }
                        .getOrDefault(260L + inputs.size * 110L + outs.size * 48L)
                    netFeeAtoms = MintlayerTransactionBuilder.computeFeeAtoms(estBytes, feeRate)
                    if (coinSum >= mlForDeposit + netFeeAtoms) break
                }

                var omitMlChange = false
                if (coinSum < mlForDeposit + netFeeAtoms && coinSum > mlForDeposit) {
                    val inputs = selectedTokens + selectedCoins
                    val noMlChangeOuts = buildList {
                        if (isNativeMl) add(TransferOutputSpec.CoinTransfer(depositAddr, amountAtoms))
                        else add(TransferOutputSpec.TokenTransfer(depositAddr, cleanTokenId, amountAtoms))
                        if (tokenChange > BigInteger.ZERO && !isNativeMl) add(TransferOutputSpec.TokenTransfer(changeAddr, cleanTokenId, tokenChange))
                    }
                    val noChangeBytes = runCatching { cryptoEngine.estimateTransferSizeBytes(inputs, noMlChangeOuts) }
                        .getOrDefault(260L + inputs.size * 110L + noMlChangeOuts.size * 48L)
                    val noChangeFee = MintlayerTransactionBuilder.computeFeeAtoms(noChangeBytes, feeRate)
                    if (coinSum >= mlForDeposit + noChangeFee) {
                        estBytes = noChangeBytes
                        netFeeAtoms = coinSum - mlForDeposit
                        omitMlChange = true
                    }
                }

                if (coinSum < mlForDeposit + netFeeAtoms) {
                    return@withContext Result.failure(
                        IllegalStateException(
                            "Insufficient spendable ML for bridge deposit + network fee. Need ${
                                String.format(Locale.US, "%,.4f", MintlayerNetwork.atomsBigIntegerToDecimalMl(mlForDeposit + netFeeAtoms))
                            } ML."
                        )
                    )
                }

                val finalInputs = selectedTokens + selectedCoins
                val mlChange = if (omitMlChange) BigInteger.ZERO else (coinSum - mlForDeposit - netFeeAtoms).max(BigInteger.ZERO)
                val finalOutputs = buildList {
                    if (isNativeMl) add(TransferOutputSpec.CoinTransfer(depositAddr, amountAtoms))
                    else add(TransferOutputSpec.TokenTransfer(depositAddr, cleanTokenId, amountAtoms))
                    if (tokenChange > BigInteger.ZERO && !isNativeMl) add(TransferOutputSpec.TokenTransfer(changeAddr, cleanTokenId, tokenChange))
                    if (mlChange > BigInteger.ZERO) add(TransferOutputSpec.CoinTransfer(changeAddr, mlChange))
                }

                Result.success(
                    PreparedBridgeTransferPlan(
                        direction = direction,
                        asset = asset,
                        amountDecimal = canonicalAmountBd.toDouble(),
                        amountAtoms = amountAtoms,
                        bridgeFeeDecimal = bridgeFeeBd.toDouble(),
                        netReceivedDecimal = netReceivedBd.toDouble(),
                        receiverAddress = cleanReceiver,
                        depositAddress = depositAddr,
                        networkFeeAtoms = netFeeAtoms,
                        changeAddress = changeAddr,
                        mlChangeAtoms = mlChange,
                        tokenChangeAtoms = tokenChange,
                        estimatedSizeBytes = estBytes,
                        inclusionBlockHeight = inclusionHeight,
                        selectedInputs = finalInputs,
                        outputs = finalOutputs,
                        accountId = accountId,
                        amountBigDecimal = canonicalAmountBd,
                        bridgeFeeBigDecimal = bridgeFeeBd,
                        netReceivedBigDecimal = netReceivedBd
                    )
                )
            }

            BridgeDirection.EVM_TO_MINTLAYER -> {
                val recvValidation = MintlayerBech32mCodec.validate(cleanReceiver)
                val recvHrp = recvValidation.hrp.lowercase(Locale.US)
                if (recvHrp in MintlayerBech32mCodec.SCRIPT_HASH_HRPS) {
                    return@withContext Result.failure(
                        IllegalArgumentException(
                            "Payments to script-hash destinations (${recvHrp}1...) are not supported in Mintlayer Core v1.5.2+ because script-hash outputs cannot currently be spent."
                        )
                    )
                }
                if (!recvValidation.isValidMainnet || recvHrp !in MintlayerBech32mCodec.SENDABLE_MAINNET_ADDRESS_HRPS) {
                    return@withContext Result.failure(IllegalArgumentException("Enter a valid spendable Mintlayer Mainnet receiver address (mtc1..., mptc1..., or mmtc1...)."))
                }
                val officialEvmDeposit = asset.evmDepositAddress.trim()
                val rawOverride = depositAddressOverride.trim()
                if (rawOverride.isNotEmpty() && (officialEvmDeposit.isEmpty() || !rawOverride.equals(officialEvmDeposit, ignoreCase = true))) {
                    return@withContext Result.failure(
                        IllegalArgumentException(
                            "Unverified manual EVM bridge deposit address overrides are blocked for fund safety."
                        )
                    )
                }
                val depositAddr = officialEvmDeposit
                if (requireLiveSchedule && depositAddr.isBlank()) {
                    return@withContext Result.failure(
                        IllegalArgumentException("Official EVM Bridge deposit address is missing. Refresh live bridge fee schedules first.")
                    )
                }
                if (depositAddr.isNotBlank()) {
                    val depositEvmStatus = evaluateEvmAddress(depositAddr)
                    if (depositEvmStatus == EvmAddressChecksumStatus.INVALID_FORMAT ||
                        depositEvmStatus == EvmAddressChecksumStatus.INVALID_CHECKSUM ||
                        depositAddr.equals(ZERO_EVM_ADDRESS, ignoreCase = true)
                    ) {
                        return@withContext Result.failure(
                            IllegalArgumentException("Official EVM Bridge deposit address is invalid or burned. Refresh live bridge fee schedules before sending.")
                        )
                    }
                }
                val cleanHash = evmTxHash.trim()
                if (cleanHash.isNotEmpty() && !isValidEvmTxHash(cleanHash)) {
                    return@withContext Result.failure(IllegalArgumentException("Ethereum deposit tx hash must be 0x followed by 64 hex characters."))
                }
                Result.success(
                    PreparedBridgeTransferPlan(
                        direction = direction,
                        asset = asset,
                        amountDecimal = canonicalAmountBd.toDouble(),
                        amountAtoms = amountAtoms,
                        bridgeFeeDecimal = bridgeFeeBd.toDouble(),
                        netReceivedDecimal = netReceivedBd.toDouble(),
                        receiverAddress = cleanReceiver,
                        depositAddress = depositAddr,
                        networkFeeAtoms = BigInteger.ZERO,
                        changeAddress = cleanReceiver,
                        mlChangeAtoms = BigInteger.ZERO,
                        tokenChangeAtoms = BigInteger.ZERO,
                        estimatedSizeBytes = 0L,
                        inclusionBlockHeight = 0L,
                        evmTxHash = cleanHash,
                        accountId = accountId,
                        amountBigDecimal = canonicalAmountBd,
                        bridgeFeeBigDecimal = bridgeFeeBd,
                        netReceivedBigDecimal = netReceivedBd
                    )
                )
            }
        }
    }

    suspend fun executeBridgeTransfer(
        vaultManager: WalletVaultManager?,
        plan: PreparedBridgeTransferPlan,
        persistenceStore: BridgeTransferPersistenceStore? = null,
        unlockedCipher: Cipher? = null
    ): Result<BridgeSubmissionOutcome> = withContext(Dispatchers.IO) {
        val amountStr = plan.amountBigDecimal.stripTrailingZeros().toPlainString()
        when (plan.direction) {
            BridgeDirection.MINTLAYER_TO_EVM -> {
                val vm = vaultManager
                    ?: return@withContext Result.failure(IllegalStateException("Wallet vault required to sign Mintlayer → EVM deposit + intent."))
                runCatching { NativeMintlayerCryptoEngine.validateOutputsForConsensusV150(plan.outputs) }
                    .onFailure { return@withContext Result.failure(it) }
                // Fail closed before signing/submitting if durable encrypted bridge storage cannot be unlocked
                if (persistenceStore != null) {
                    persistenceStore.listAllResult().getOrElse { persistErr ->
                        return@withContext Result.failure(
                            IllegalStateException(
                                "Refused to submit Mintlayer → EVM bridge deposit because encrypted bridge storage is locked or unreadable: ${persistErr.message}",
                                persistErr
                            )
                        )
                    }
                }
                val signedDeposit = vm.withDecryptedSecret(
                    expectedAccountId = plan.accountId.takeIf { it.isNotBlank() },
                    unlockedCipher = unlockedCipher
                ) { mnemonic, passphrase ->
                    cryptoEngine.buildAndSignBridgeDepositWithIntent(
                        mnemonic = mnemonic,
                        passphrase = passphrase,
                        inputs = plan.selectedInputs,
                        outputs = plan.outputs,
                        intentMessage = plan.receiverAddress,
                        inclusionBlockHeight = plan.inclusionBlockHeight
                    )
                }.getOrElse { err ->
                    return@withContext Result.failure(err)
                }

                // Persist a durable pre-submit recovery record BEFORE network submission so a crash
                // or connection drop after the Bridge API accepts the deposit never loses txId/intent.
                val preSubmitKey = "pre_submit_${signedDeposit.txId.take(24)}"
                if (persistenceStore != null) {
                    val preRecord = TrackedBridgeTransfer(
                        requestUuid = preSubmitKey,
                        direction = plan.direction,
                        assetSymbol = plan.asset.assetSymbol,
                        amountDecimal = plan.amountBigDecimal.toDouble(),
                        amountAfterFeesDecimal = plan.netReceivedBigDecimal.toDouble(),
                        receiverAddress = plan.receiverAddress,
                        depositAddress = plan.depositAddress,
                        sourceTxId = signedDeposit.txId,
                        signedIntentHex = signedDeposit.signedIntentHex,
                        stage = BridgeSettlementStage.PENDING_DEPOSIT,
                        rawApiState = "PreSubmitLocal",
                        amountBigDecimal = plan.amountBigDecimal,
                        amountAfterFeesBigDecimal = plan.netReceivedBigDecimal
                    )
                    persistenceStore.upsert(preRecord).getOrElse { persistErr ->
                        return@withContext Result.failure(
                            IllegalStateException(
                                "Refused to submit Mintlayer → EVM bridge deposit because recovery metadata could not be durably persisted: ${persistErr.message}",
                                persistErr
                            )
                        )
                    }
                }

                // Submit signed raw tx + cryptographic intent to Mintlayer Bridge API /api/v1/bridge-request
                val bridgeRes = bridgeApiClient.submitBridgeRequest(
                    direction = plan.direction,
                    assetSymbol = plan.asset.assetSymbol,
                    amountDecimalStr = amountStr,
                    receiverAddress = plan.receiverAddress,
                    rawMintlayerTxHex = signedDeposit.signedTxHex,
                    signedIntentHex = signedDeposit.signedIntentHex
                )
                val parsedTracked = bridgeRes.getOrElse { err ->
                    // Preserve pre-submit record on ambiguous I/O failure for recovery AND lock spent UTXOs
                    // so immediate retries cannot accidentally double-spend a server-accepted deposit.
                    if (err is IOException) {
                        pendingSpentTracker?.markMlSpent(
                            accountId = plan.accountId,
                            inputs = plan.selectedInputs,
                            spendingTxId = signedDeposit.txId
                        )
                    }
                    if (persistenceStore != null) {
                        val failedState = if (err is IOException) "SubmitStatusAmbiguous" else "SubmitRejected"
                        persistenceStore.upsert(
                            TrackedBridgeTransfer(
                                requestUuid = preSubmitKey,
                                direction = plan.direction,
                                assetSymbol = plan.asset.assetSymbol,
                                amountDecimal = plan.amountBigDecimal.toDouble(),
                                amountAfterFeesDecimal = plan.netReceivedBigDecimal.toDouble(),
                                receiverAddress = plan.receiverAddress,
                                depositAddress = plan.depositAddress,
                                sourceTxId = signedDeposit.txId,
                                signedIntentHex = signedDeposit.signedIntentHex,
                                stage = BridgeSettlementStage.FAILED,
                                rawApiState = failedState,
                                amountBigDecimal = plan.amountBigDecimal,
                                amountAfterFeesBigDecimal = plan.netReceivedBigDecimal
                            )
                        )
                    }
                    return@withContext Result.failure(err)
                }
                pendingSpentTracker?.markMlSpent(
                    accountId = plan.accountId,
                    inputs = plan.selectedInputs,
                    spendingTxId = signedDeposit.txId
                )
                val resolvedStage = when (parsedTracked.stage) {
                    BridgeSettlementStage.COMPLETED -> BridgeSettlementStage.COMPLETED
                    BridgeSettlementStage.FAILED -> BridgeSettlementStage.FAILED
                    else -> BridgeSettlementStage.CONFIRMING
                }
                val tracked = parsedTracked.copy(
                    sourceTxId = signedDeposit.txId,
                    signedIntentHex = signedDeposit.signedIntentHex,
                    depositAddress = plan.depositAddress,
                    stage = resolvedStage
                )
                if (persistenceStore != null) {
                    val savedReal = persistenceStore.upsert(tracked)
                    if (savedReal.isSuccess) {
                        persistenceStore.removeResult(preSubmitKey)
                    } else {
                        // Retry once before keeping preSubmitKey intact as recovery fallback
                        if (persistenceStore.upsert(tracked).isSuccess) {
                            persistenceStore.removeResult(preSubmitKey)
                        }
                    }
                }

                val isNativeMl = plan.asset.mintlayerTokenId.isNullOrBlank()
                val bridgeTokenDeltas = if (!isNativeMl && !plan.asset.mintlayerTokenId.isNullOrBlank()) {
                    listOf(
                        WalletTxTokenDelta(
                            tokenId = plan.asset.mintlayerTokenId,
                            symbol = plan.asset.assetSymbol,
                            decimals = plan.asset.decimals,
                            netAtoms = -plan.amountAtoms
                        )
                    )
                } else emptyList()
                val netStr = plan.netReceivedBigDecimal.stripTrailingZeros().toPlainString()
                val walletRecord = TransactionDetailRecord(
                    txId = signedDeposit.txId,
                    status = WalletTxConfirmationStatus.MEMPOOL,
                    confirmations = 0L,
                    timestampMs = System.currentTimeMillis(),
                    actionType = WalletTxActionType.EVM_BRIDGE,
                    netMlDeltaAtoms = -(if (isNativeMl) plan.amountAtoms else BigInteger.ZERO) - plan.networkFeeAtoms,
                    feeAtoms = plan.networkFeeAtoms,
                    counterpartyPrimary = plan.receiverAddress,
                    tokenDeltas = bridgeTokenDeltas,
                    dexMeta = DecodedDexTxMeta(
                        orderId = "BRIDGE ${tracked.requestUuid.take(10)}",
                        actionSummary = "Mintlayer → Ethereum Bridge (${tracked.stage.label})",
                        giveAssetLabel = "$amountStr ${plan.asset.assetSymbol}",
                        askAssetLabel = "$netStr ${plan.asset.assetSymbol} (ERC-20)"
                    ),
                    memoOrNote = "Submitted to Mintlayer Bridge API with signed deposit intent (${tracked.requestUuid})"
                )

                Result.success(BridgeSubmissionOutcome(transfer = tracked, optimisticWalletRecord = walletRecord))
            }

            BridgeDirection.EVM_TO_MINTLAYER -> {
                // Fail closed before submission if durable encrypted bridge storage cannot be unlocked
                if (persistenceStore != null) {
                    persistenceStore.listAllResult().getOrElse { persistErr ->
                        return@withContext Result.failure(
                            IllegalStateException(
                                "Refused to submit EVM → Mintlayer bridge request because encrypted bridge storage is locked or unreadable: ${persistErr.message}",
                                persistErr
                            )
                        )
                    }
                }
                val tracked = bridgeApiClient.submitBridgeRequest(
                    direction = plan.direction,
                    assetSymbol = plan.asset.assetSymbol,
                    amountDecimalStr = amountStr,
                    receiverAddress = plan.receiverAddress,
                    existingDepositTxHash = plan.evmTxHash.takeIf { it.isNotBlank() }
                ).getOrElse { err ->
                    return@withContext Result.failure(err)
                }
                if (persistenceStore != null) {
                    val saved = persistenceStore.upsert(tracked).recoverCatching {
                        persistenceStore.upsert(tracked).getOrThrow()
                    }
                    saved.onFailure { persistErr ->
                        return@withContext Result.failure(
                            IllegalStateException(
                                "Bridge request ${tracked.requestUuid} was created on the server, but local recovery storage failed: ${persistErr.message}. Save UUID ${tracked.requestUuid} before continuing.",
                                persistErr
                            )
                        )
                    }
                }
                Result.success(BridgeSubmissionOutcome(transfer = tracked, optimisticWalletRecord = null))
            }
        }
    }

    companion object {
        private const val ZERO_EVM_ADDRESS = "0x0000000000000000000000000000000000000000"

        // Keccak-f[1600] round constants & rotation offsets for standard Ethereum Keccak-256 (0x01 pad)
        private val KECCAK_RC = longArrayOf(
            0x0000000000000001L, 0x0000000000008082L, -0x7fffffffffff7f76L, -0x7fffffff7fff8000L,
            0x000000000000808bL, 0x0000000080000001L, -0x7fffffff7fff7f7fL, -0x7fffffffffff7ff7L,
            0x000000000000008aL, 0x0000000000000088L, 0x0000000080008009L, 0x000000008000000aL,
            0x000000008000808bL, -0x7fffffffffffff75L, -0x7fffffffffff7f77L, -0x7fffffffffff7ffdL,
            -0x7fffffffffff7ffeL, -0x7fffffffffffff80L, 0x000000000000800aL, -0x7fffffff7ffffff6L,
            -0x7fffffff7fff7f7fL, -0x7fffffffffff7f80L, 0x0000000080000001L, -0x7fffffff7fff7ff8L
        )
        private val KECCAK_ROT = arrayOf(
            intArrayOf(0, 36, 3, 41, 18),
            intArrayOf(1, 44, 10, 45, 2),
            intArrayOf(62, 6, 43, 15, 61),
            intArrayOf(28, 55, 25, 21, 56),
            intArrayOf(27, 20, 39, 8, 14)
        )

        /**
         * Pure-Kotlin original Keccak-256 (rate 1088 bits = 136 bytes, domain pad `0x01 ... 0x80`),
         * matching Ethereum EIP-55 (NOT NIST SHA3-256 `0x06` padding).
         */
        fun keccak256(input: ByteArray): ByteArray {
            val rateBytes = 136
            val state = Array(5) { LongArray(5) }

            val paddedLen = ((input.size / rateBytes) + 1) * rateBytes
            val padded = ByteArray(paddedLen)
            System.arraycopy(input, 0, padded, 0, input.size)
            padded[input.size] = 0x01
            padded[paddedLen - 1] = (padded[paddedLen - 1].toInt() or 0x80).toByte()

            val c = LongArray(5)
            val d = LongArray(5)
            val b = Array(5) { LongArray(5) }

            var offset = 0
            while (offset < paddedLen) {
                for (i in 0 until 17) {
                    val base = offset + i * 8
                    var lane = 0L
                    for (k in 0 until 8) {
                        lane = lane or ((padded[base + k].toLong() and 0xFFL) shl (8 * k))
                    }
                    state[i % 5][i / 5] = state[i % 5][i / 5] xor lane
                }
                for (round in 0 until 24) {
                    for (x in 0 until 5) {
                        c[x] = state[x][0] xor state[x][1] xor state[x][2] xor state[x][3] xor state[x][4]
                    }
                    for (x in 0 until 5) {
                        d[x] = c[(x + 4) % 5] xor java.lang.Long.rotateLeft(c[(x + 1) % 5], 1)
                    }
                    for (x in 0 until 5) {
                        for (y in 0 until 5) {
                            state[x][y] = state[x][y] xor d[x]
                        }
                    }
                    for (x in 0 until 5) {
                        for (y in 0 until 5) {
                            b[y][(2 * x + 3 * y) % 5] = java.lang.Long.rotateLeft(state[x][y], KECCAK_ROT[x][y])
                        }
                    }
                    for (x in 0 until 5) {
                        for (y in 0 until 5) {
                            state[x][y] = b[x][y] xor (b[(x + 1) % 5][y].inv() and b[(x + 2) % 5][y])
                        }
                    }
                    state[0][0] = state[0][0] xor KECCAK_RC[round]
                }
                offset += rateBytes
            }

            val out = ByteArray(32)
            for (i in 0 until 4) {
                val lane = state[i % 5][i / 5]
                for (k in 0 until 8) {
                    out[i * 8 + k] = ((lane ushr (8 * k)) and 0xFFL).toByte()
                }
            }
            return out
        }

        fun keccak256Hex(input: ByteArray): String {
            val digest = keccak256(input)
            val hexChars = "0123456789abcdef"
            val sb = StringBuilder(64)
            for (byte in digest) {
                val v = byte.toInt() and 0xFF
                sb.append(hexChars[v ushr 4])
                sb.append(hexChars[v and 0x0F])
            }
            return sb.toString()
        }

        /**
         * Computes the canonical EIP-55 mixed-case checksummed Ethereum address (`0x...`), or
         * returns null if [address] is not a syntactically valid 20-byte hex EVM address.
         */
        fun toEip55ChecksumAddress(address: String): String? {
            val clean = address.trim()
            if (clean.length != 42 || (!clean.startsWith("0x") && !clean.startsWith("0X"))) return null
            val hex = clean.substring(2)
            if (!hex.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) return null
            val lower = hex.lowercase(Locale.US)
            val hashHex = keccak256Hex(lower.toByteArray(Charsets.US_ASCII))
            val sb = StringBuilder(42)
            sb.append("0x")
            for (i in 0 until 40) {
                val ch = lower[i]
                if (ch in 'a'..'f' && Character.digit(hashHex[i], 16) >= 8) {
                    sb.append(ch.uppercaseChar())
                } else {
                    sb.append(ch)
                }
            }
            return sb.toString()
        }

        fun evaluateEvmAddress(address: String): EvmAddressChecksumStatus {
            val clean = address.trim()
            if (clean.length != 42 || (!clean.startsWith("0x") && !clean.startsWith("0X"))) {
                return EvmAddressChecksumStatus.INVALID_FORMAT
            }
            val hex = clean.substring(2)
            if (!hex.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) {
                return EvmAddressChecksumStatus.INVALID_FORMAT
            }
            val hasLower = hex.any { it in 'a'..'f' }
            val hasUpper = hex.any { it in 'A'..'F' }
            if (!hasUpper) return EvmAddressChecksumStatus.ALL_LOWERCASE_UNCHECKSUMMED
            if (!hasLower) return EvmAddressChecksumStatus.ALL_UPPERCASE_UNCHECKSUMMED
            val expected = toEip55ChecksumAddress(clean) ?: return EvmAddressChecksumStatus.INVALID_FORMAT
            return if ("0x$hex" == expected) {
                EvmAddressChecksumStatus.VALID_CHECKSUM
            } else {
                EvmAddressChecksumStatus.INVALID_CHECKSUM
            }
        }

        fun isValidEvmAddress(address: String, requireEip55ForMixedCase: Boolean = true): Boolean {
            return when (evaluateEvmAddress(address)) {
                EvmAddressChecksumStatus.VALID_CHECKSUM -> true
                EvmAddressChecksumStatus.ALL_LOWERCASE_UNCHECKSUMMED,
                EvmAddressChecksumStatus.ALL_UPPERCASE_UNCHECKSUMMED -> true
                EvmAddressChecksumStatus.INVALID_CHECKSUM -> !requireEip55ForMixedCase
                EvmAddressChecksumStatus.INVALID_FORMAT -> false
            }
        }

        fun isValidEvmTxHash(hash: String): Boolean {
            val clean = hash.trim()
            return clean.length == 66 &&
                (clean.startsWith("0x") || clean.startsWith("0X")) &&
                clean.drop(2).all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }
        }
    }
}
