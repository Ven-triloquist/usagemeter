package dev.usagemeter.work

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import dev.usagemeter.AppLog
import dev.usagemeter.Updater
import dev.usagemeter.data.AppPrefs
import java.util.concurrent.TimeUnit

/** Background refresh: every 15/30/60 minutes, and once right away after an unlock. */
class UsageWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        Refresher.refresh(applicationContext, inputData.getString(KEY_TRIGGER) ?: "background")
        // Piggyback the update check (at most every 12 hours) on the regular refresh.
        runCatching { Updater.backgroundCheck(applicationContext) }
        // A failure is stored and shown; retrying sooner than the next run would only hammer claude.ai.
        return Result.success()
    }

    companion object {
        const val PERIODIC = "usage-periodic"
        private const val NOW = "usage-now"
        private const val KEY_TRIGGER = "trigger"

        private val online = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

        /** Plans (or re-plans with a new interval) the repeating refresh. */
        fun schedule(ctx: Context) {
            val minutes = AppPrefs.interval.value.toLong()
            val req = PeriodicWorkRequestBuilder<UsageWorker>(minutes, TimeUnit.MINUTES)
                .setConstraints(online)
                .setInputData(workDataOf(KEY_TRIGGER to "background"))
                .build()
            WorkManager.getInstance(ctx).enqueueUniquePeriodicWork(PERIODIC, ExistingPeriodicWorkPolicy.UPDATE, req)
        }

        fun cancel(ctx: Context) {
            WorkManager.getInstance(ctx).cancelUniqueWork(PERIODIC)
            WorkManager.getInstance(ctx).cancelUniqueWork(NOW)
            AppLog.add("Background refresh stopped")
        }

        /** One refresh as soon as Android allows, for example right after an unlock. */
        fun refreshExpedited(ctx: Context, trigger: String) {
            val req = OneTimeWorkRequestBuilder<UsageWorker>()
                .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                .setConstraints(online)
                .setInputData(workDataOf(KEY_TRIGGER to trigger))
                .build()
            WorkManager.getInstance(ctx).enqueueUniqueWork(NOW, ExistingWorkPolicy.KEEP, req)
        }
    }
}
