package com.example.worker

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequest
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequest
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.example.data.local.OnChainAlertRuleStore
import java.util.concurrent.TimeUnit

object BackgroundAlertScheduler {
    const val PERIODIC_WORK_NAME = "mintlayer_onchain_bg_alerts_periodic"
    const val IMMEDIATE_WORK_NAME = "mintlayer_onchain_bg_alerts_now"
    const val WORK_TAG = "mintlayer_onchain_bg_alerts"

    internal fun buildPeriodicWorkRequest(intervalMinutes: Long): PeriodicWorkRequest {
        val safeInterval = intervalMinutes.coerceAtLeast(15L)
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .setRequiresBatteryNotLow(true)
            .build()
        return PeriodicWorkRequestBuilder<OnChainBackgroundAlertWorker>(
            safeInterval,
            TimeUnit.MINUTES
        )
            .setConstraints(constraints)
            .addTag(WORK_TAG)
            .build()
    }

    internal fun buildImmediateWorkRequest(): OneTimeWorkRequest {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()
        return OneTimeWorkRequestBuilder<OnChainBackgroundAlertWorker>()
            .setConstraints(constraints)
            .addTag(WORK_TAG)
            .build()
    }

    fun syncSchedule(context: Context) {
        val appContext = context.applicationContext
        val config = OnChainAlertRuleStore.loadBackgroundConfig(appContext)
        val hasEnabledRules = OnChainAlertRuleStore.loadRules(appContext).any { it.enabled }
        val hasPairedPoolOps = runCatching {
            com.example.poolops.PoolOpsVaultStore(appContext).loadConfig() != null
        }.getOrDefault(false)
        val hasWalletVault = runCatching {
            com.example.wallet.WalletVaultManager(appContext).hasVault()
        }.getOrDefault(false)
        val workManager = runCatching { WorkManager.getInstance(appContext) }.getOrNull() ?: return

        if (!config.backgroundSyncEnabled || (!hasEnabledRules && !hasPairedPoolOps && !hasWalletVault)) {
            workManager.cancelUniqueWork(PERIODIC_WORK_NAME)
            return
        }

        val request = buildPeriodicWorkRequest(config.pollIntervalMinutes.toLong())
        workManager.enqueueUniquePeriodicWork(
            PERIODIC_WORK_NAME,
            ExistingPeriodicWorkPolicy.UPDATE,
            request
        )
    }

    fun triggerImmediateCheck(context: Context) {
        val appContext = context.applicationContext
        val workManager = runCatching { WorkManager.getInstance(appContext) }.getOrNull() ?: return
        val request = buildImmediateWorkRequest()
        // Use KEEP (paired with OnChainBackgroundAlertWorker.checkpointExecutionMutex) so rapid
        // manual refreshes never cancel mid-write or race periodic checkpoint updates.
        workManager.enqueueUniqueWork(
            IMMEDIATE_WORK_NAME,
            ExistingWorkPolicy.KEEP,
            request
        )
    }
}
