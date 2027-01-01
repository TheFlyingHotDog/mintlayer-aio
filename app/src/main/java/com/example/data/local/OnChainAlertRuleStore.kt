package com.example.data.local

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

enum class OnChainAlertCategory(
    val displayName: String,
    val shortBadge: String,
    val description: String,
    val colorHex: Long
) {
    WALLET_TX(
        displayName = "Transactions & Balances",
        shortBadge = "WALLET",
        description = "Incoming/outgoing transfers and confirmation updates for mtc1, bc1q, or 3... addresses.",
        colorHex = 0xFF00E676
    ),
    STAKING_REWARDS(
        displayName = "Staking & Rewards",
        shortBadge = "STAKING",
        description = "Delegation rewards, pool status changes, and 7,200-block lock-period unlock alerts.",
        colorHex = 0xFFFFD54F
    ),
    ORDER_SWAP_BRIDGE(
        displayName = "Orders, Swaps & Bridge",
        shortBadge = "TRADE",
        description = "Limit order fills (mordr1), BTC ↔ ML swap updates, and EVM bridge settlement changes.",
        colorHex = 0xFF00E5FF
    ),
    NETWORK_EXPLORER(
        displayName = "Network & Explorer",
        shortBadge = "NETWORK",
        description = "New activity on saved addresses, staking pools, or tokens in your Address Book.",
        colorHex = 0xFFD500F9
    )
}

data class OnChainAlertRule(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val category: OnChainAlertCategory,
    val targetIdentifier: String = "",
    val minAmountMl: Double = 0.0,
    val enabled: Boolean = true,
    val createdAtMs: Long = System.currentTimeMillis()
)

data class BackgroundAlertConfig(
    val backgroundSyncEnabled: Boolean = true,
    val pollIntervalMinutes: Int = 15,
    val soundEnabledByCategory: Map<OnChainAlertCategory, Boolean> = OnChainAlertCategory.entries.associateWith { true },
    val vibrateEnabledByCategory: Map<OnChainAlertCategory, Boolean> = OnChainAlertCategory.entries.associateWith { true },
    val lastBackgroundCheckMs: Long = 0L,
    val lastBackgroundStatus: String = "Scheduled (waiting for first background check)",
    val lastTriggeredAlertCount: Int = 0
) {
    fun isSoundEnabled(category: OnChainAlertCategory): Boolean =
        soundEnabledByCategory[category] ?: true

    fun isVibrateEnabled(category: OnChainAlertCategory): Boolean =
        vibrateEnabledByCategory[category] ?: true
}

data class BackgroundAlertCheckpoints(
    val initializedBaseline: Boolean = false,
    val lastTipHeight: Long = 0L,
    val seenMintlayerTxIds: Set<String> = emptySet(),
    val seenBitcoinTxIds: Set<String> = emptySet(),
    val seenDexOrderIds: Set<String> = emptySet(),
    val delegationBalancesById: Map<String, Double> = emptyMap(),
    val decommissionedDelegationIds: Set<String> = emptySet(),
    val notifiedUnlockedDelegationIds: Set<String> = emptySet()
)

data class BackgroundAlertRecord(
    val id: String = UUID.randomUUID().toString(),
    val ruleId: String,
    val category: OnChainAlertCategory,
    val title: String,
    val summary: String,
    val targetIdentifier: String = "",
    val amountMl: Double = 0.0,
    val timestampMs: Long = System.currentTimeMillis()
)

object OnChainAlertRuleStore {
    private const val PREFS_NAME = "onchain_alert_rules_v1"
    private const val KEY_RULES_JSON = "rules_json"
    private const val KEY_INITIALIZED = "initialized_v1"
    private const val KEY_BG_ENABLED = "bg_sync_enabled_v1"
    private const val KEY_BG_INTERVAL_MIN = "bg_poll_interval_min_v1"
    private const val KEY_BG_SOUND_MAP = "bg_sound_by_cat_v1"
    private const val KEY_BG_VIBRATE_MAP = "bg_vibrate_by_cat_v1"
    private const val KEY_BG_LAST_CHECK_MS = "bg_last_check_ms_v1"
    private const val KEY_BG_LAST_STATUS = "bg_last_status_v1"
    private const val KEY_BG_LAST_TRIGGER_COUNT = "bg_last_trigger_count_v1"
    private const val KEY_BG_CHECKPOINTS_JSON = "bg_checkpoints_json_v1"
    private const val KEY_BG_HISTORY_JSON = "bg_triggered_history_json_v1"
    private const val MAX_SEEN_IDS = 1000
    private const val MAX_HISTORY_RECORDS = 50
    private val storeLock = Any()

    fun defaultRules(): List<OnChainAlertRule> = listOf(
        OnChainAlertRule(
            id = "default_wallet_tx",
            title = "Wallet Transfer & Confirmation",
            category = OnChainAlertCategory.WALLET_TX,
            targetIdentifier = "",
            minAmountMl = 0.0,
            enabled = true
        ),
        OnChainAlertRule(
            id = "default_staking_rewards",
            title = "Staking Rewards, Pool Health & Unlock",
            category = OnChainAlertCategory.STAKING_REWARDS,
            targetIdentifier = "",
            minAmountMl = 0.0,
            enabled = true
        ),
        OnChainAlertRule(
            id = "default_order_swap_bridge",
            title = "Limit Order Fills, Swaps & Bridge Status",
            category = OnChainAlertCategory.ORDER_SWAP_BRIDGE,
            targetIdentifier = "",
            minAmountMl = 0.0,
            enabled = true
        ),
        OnChainAlertRule(
            id = "default_network_explorer",
            title = "Watched Address & Mempool Activity",
            category = OnChainAlertCategory.NETWORK_EXPLORER,
            targetIdentifier = "",
            minAmountMl = 100.0,
            enabled = false
        )
    )

    fun loadRules(context: Context): List<OnChainAlertRule> {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        if (!prefs.getBoolean(KEY_INITIALIZED, false)) {
            val defaults = defaultRules()
            saveAll(context, defaults)
            prefs.edit().putBoolean(KEY_INITIALIZED, true).apply()
            return defaults
        }
        val raw = prefs.getString(KEY_RULES_JSON, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val cat = runCatching {
                        OnChainAlertCategory.valueOf(obj.optString("category", OnChainAlertCategory.WALLET_TX.name))
                    }.getOrDefault(OnChainAlertCategory.WALLET_TX)
                    add(
                        OnChainAlertRule(
                            id = obj.optString("id", UUID.randomUUID().toString()),
                            title = obj.optString("title", cat.displayName),
                            category = cat,
                            targetIdentifier = obj.optString("targetIdentifier", ""),
                            minAmountMl = obj.optDouble("minAmountMl", 0.0).coerceAtLeast(0.0),
                            enabled = obj.optBoolean("enabled", true),
                            createdAtMs = obj.optLong("createdAtMs", System.currentTimeMillis())
                        )
                    )
                }
            }
        }.getOrElse { defaultRules() }
    }

    fun saveAll(context: Context, rules: List<OnChainAlertRule>) = synchronized(storeLock) {
        val arr = JSONArray()
        rules.forEach { rule ->
            arr.put(
                JSONObject().apply {
                    put("id", rule.id)
                    put("title", rule.title)
                    put("category", rule.category.name)
                    put("targetIdentifier", rule.targetIdentifier)
                    put("minAmountMl", rule.minAmountMl)
                    put("enabled", rule.enabled)
                    put("createdAtMs", rule.createdAtMs)
                }
            )
        }
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_INITIALIZED, true)
            .putString(KEY_RULES_JSON, arr.toString())
            .apply()
    }

    fun loadBackgroundConfig(context: Context): BackgroundAlertConfig {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val enabled = prefs.getBoolean(KEY_BG_ENABLED, true)
        val interval = prefs.getInt(KEY_BG_INTERVAL_MIN, 15).coerceIn(15, 180)
        val soundMap = parseCategoryBoolMap(prefs.getString(KEY_BG_SOUND_MAP, null))
        val vibrateMap = parseCategoryBoolMap(prefs.getString(KEY_BG_VIBRATE_MAP, null))
        val lastCheckMs = prefs.getLong(KEY_BG_LAST_CHECK_MS, 0L)
        val lastStatus = prefs.getString(
            KEY_BG_LAST_STATUS,
            "Scheduled (waiting for first background check)"
        ).orEmpty()
        val lastCount = prefs.getInt(KEY_BG_LAST_TRIGGER_COUNT, 0)
        return BackgroundAlertConfig(
            backgroundSyncEnabled = enabled,
            pollIntervalMinutes = interval,
            soundEnabledByCategory = soundMap,
            vibrateEnabledByCategory = vibrateMap,
            lastBackgroundCheckMs = lastCheckMs,
            lastBackgroundStatus = lastStatus,
            lastTriggeredAlertCount = lastCount
        )
    }

    fun saveBackgroundConfig(context: Context, config: BackgroundAlertConfig) = synchronized(storeLock) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val existingLastCheckMs = prefs.getLong(KEY_BG_LAST_CHECK_MS, 0L)
        val editor = prefs.edit()
            .putBoolean(KEY_BG_ENABLED, config.backgroundSyncEnabled)
            .putInt(KEY_BG_INTERVAL_MIN, config.pollIntervalMinutes.coerceIn(15, 180))
            .putString(KEY_BG_SOUND_MAP, serializeCategoryBoolMap(config.soundEnabledByCategory))
            .putString(KEY_BG_VIBRATE_MAP, serializeCategoryBoolMap(config.vibrateEnabledByCategory))
        if (config.lastBackgroundCheckMs >= existingLastCheckMs && existingLastCheckMs == 0L) {
            editor.putLong(KEY_BG_LAST_CHECK_MS, config.lastBackgroundCheckMs)
                .putString(KEY_BG_LAST_STATUS, config.lastBackgroundStatus)
                .putInt(KEY_BG_LAST_TRIGGER_COUNT, config.lastTriggeredAlertCount)
        }
        editor.apply()
    }

    fun recordBackgroundRunResult(
        context: Context,
        status: String,
        triggeredCount: Int,
        timestampMs: Long = System.currentTimeMillis()
    ) = synchronized(storeLock) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit()
            .putLong(KEY_BG_LAST_CHECK_MS, timestampMs)
            .putString(KEY_BG_LAST_STATUS, status)
            .putInt(KEY_BG_LAST_TRIGGER_COUNT, triggeredCount)
            .apply()
    }

    fun loadCheckpoints(context: Context): BackgroundAlertCheckpoints {
        val raw = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_BG_CHECKPOINTS_JSON, null) ?: return BackgroundAlertCheckpoints()
        return runCatching {
            val obj = JSONObject(raw)
            val delegObj = obj.optJSONObject("delegationBalancesById")
            val delegMap = buildMap<String, Double> {
                if (delegObj != null) {
                    val keys = delegObj.keys()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        put(k, delegObj.optDouble(k, 0.0))
                    }
                }
            }
            BackgroundAlertCheckpoints(
                initializedBaseline = obj.optBoolean("initializedBaseline", false),
                lastTipHeight = obj.optLong("lastTipHeight", 0L),
                seenMintlayerTxIds = jsonArrayToSet(obj.optJSONArray("seenMintlayerTxIds")),
                seenBitcoinTxIds = jsonArrayToSet(obj.optJSONArray("seenBitcoinTxIds")),
                seenDexOrderIds = jsonArrayToSet(obj.optJSONArray("seenDexOrderIds")),
                delegationBalancesById = delegMap,
                decommissionedDelegationIds = jsonArrayToSet(obj.optJSONArray("decommissionedDelegationIds")),
                notifiedUnlockedDelegationIds = jsonArrayToSet(obj.optJSONArray("notifiedUnlockedDelegationIds"))
            )
        }.getOrElse { BackgroundAlertCheckpoints() }
    }

    fun saveCheckpoints(context: Context, checkpoints: BackgroundAlertCheckpoints) = synchronized(storeLock) {
        val obj = JSONObject().apply {
            put("initializedBaseline", checkpoints.initializedBaseline)
            put("lastTipHeight", checkpoints.lastTipHeight)
            put("seenMintlayerTxIds", setToJsonArray(checkpoints.seenMintlayerTxIds.toList().takeLast(MAX_SEEN_IDS)))
            put("seenBitcoinTxIds", setToJsonArray(checkpoints.seenBitcoinTxIds.toList().takeLast(MAX_SEEN_IDS)))
            put("seenDexOrderIds", setToJsonArray(checkpoints.seenDexOrderIds.toList().takeLast(MAX_SEEN_IDS)))
            put("delegationBalancesById", JSONObject().apply {
                checkpoints.delegationBalancesById.forEach { (id, bal) -> put(id, bal) }
            })
            put("decommissionedDelegationIds", setToJsonArray(checkpoints.decommissionedDelegationIds.toList().takeLast(MAX_SEEN_IDS)))
            put("notifiedUnlockedDelegationIds", setToJsonArray(checkpoints.notifiedUnlockedDelegationIds.toList().takeLast(MAX_SEEN_IDS)))
        }
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_BG_CHECKPOINTS_JSON, obj.toString())
            .apply()
    }

    fun loadTriggeredHistory(context: Context): List<BackgroundAlertRecord> {
        val raw = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_BG_HISTORY_JSON, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val cat = runCatching {
                        OnChainAlertCategory.valueOf(obj.optString("category", OnChainAlertCategory.WALLET_TX.name))
                    }.getOrDefault(OnChainAlertCategory.WALLET_TX)
                    add(
                        BackgroundAlertRecord(
                            id = obj.optString("id", UUID.randomUUID().toString()),
                            ruleId = obj.optString("ruleId", ""),
                            category = cat,
                            title = obj.optString("title", ""),
                            summary = obj.optString("summary", ""),
                            targetIdentifier = obj.optString("targetIdentifier", ""),
                            amountMl = obj.optDouble("amountMl", 0.0),
                            timestampMs = obj.optLong("timestampMs", 0L)
                        )
                    )
                }
            }.sortedByDescending { it.timestampMs }
        }.getOrElse { emptyList() }
    }

    fun appendTriggeredHistory(context: Context, newRecords: List<BackgroundAlertRecord>) = synchronized(storeLock) {
        if (newRecords.isEmpty()) return
        val merged = (newRecords + loadTriggeredHistory(context))
            .distinctBy { it.id }
            .sortedByDescending { it.timestampMs }
            .take(MAX_HISTORY_RECORDS)
        val arr = JSONArray()
        merged.forEach { rec ->
            arr.put(
                JSONObject().apply {
                    put("id", rec.id)
                    put("ruleId", rec.ruleId)
                    put("category", rec.category.name)
                    put("title", rec.title)
                    put("summary", rec.summary)
                    put("targetIdentifier", rec.targetIdentifier)
                    put("amountMl", rec.amountMl)
                    put("timestampMs", rec.timestampMs)
                }
            )
        }
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_BG_HISTORY_JSON, arr.toString())
            .apply()
    }

    private fun parseCategoryBoolMap(raw: String?): Map<OnChainAlertCategory, Boolean> {
        val defaults = OnChainAlertCategory.entries.associateWith { true }
        if (raw.isNullOrBlank()) return defaults
        return runCatching {
            val obj = JSONObject(raw)
            OnChainAlertCategory.entries.associateWith { cat ->
                obj.optBoolean(cat.name, true)
            }
        }.getOrElse { defaults }
    }

    private fun serializeCategoryBoolMap(map: Map<OnChainAlertCategory, Boolean>): String {
        val obj = JSONObject()
        OnChainAlertCategory.entries.forEach { cat ->
            obj.put(cat.name, map[cat] ?: true)
        }
        return obj.toString()
    }

    private fun jsonArrayToSet(arr: JSONArray?): Set<String> {
        if (arr == null) return emptySet()
        return buildSet {
            for (i in 0 until arr.length()) {
                val v = arr.optString(i).trim()
                if (v.isNotEmpty()) add(v)
            }
        }
    }

    private fun setToJsonArray(items: Collection<String>): JSONArray {
        return JSONArray().apply { items.forEach { put(it) } }
    }
}
