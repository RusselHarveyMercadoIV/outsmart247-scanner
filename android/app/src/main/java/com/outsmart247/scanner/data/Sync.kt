package com.outsmart247.scanner.data

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.outsmart247.scanner.ScannerApp
import com.outsmart247.scanner.data.remote.ApiException
import java.util.concurrent.TimeUnit

/**
 * Automatic sync, so nobody has to press "Sync now":
 * - every 15 minutes while the phone has internet (Android's minimum for background work)
 * - when the app is opened, if the last sync is older than [STALE_MS]
 * - right after a sale / GCash entry is saved (and again as soon as internet comes back if it was offline)
 */
class SyncScheduler(private val context: Context) {
    private val wm get() = WorkManager.getInstance(context)
    private val online = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

    fun schedulePeriodic() {
        val req = PeriodicWorkRequestBuilder<SyncWorker>(15, TimeUnit.MINUTES)
            .setConstraints(online)
            .build()
        wm.enqueueUniquePeriodicWork("periodic-sync", ExistingPeriodicWorkPolicy.KEEP, req)
    }

    /** Upload pending sales/GCash now; waits for internet if offline. */
    fun uploadSoon() = enqueueOnce("upload", productsToo = false)

    /** Full sync (upload + refresh products) now, e.g. when the app is opened. */
    fun syncSoon() = enqueueOnce("sync", productsToo = true)

    private fun enqueueOnce(name: String, productsToo: Boolean) {
        val req = OneTimeWorkRequestBuilder<SyncWorker>()
            .setConstraints(online)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .setInputData(workDataOf(KEY_PRODUCTS to productsToo))
            .build()
        // APPEND_OR_REPLACE: a new sale queued while an upload is running still gets its own run afterwards.
        wm.enqueueUniqueWork(name, ExistingWorkPolicy.APPEND_OR_REPLACE, req)
    }

    companion object {
        const val KEY_PRODUCTS = "products"
        const val STALE_MS = 2 * 60 * 1000L
    }
}

class SyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val c = (applicationContext as ScannerApp).container
        if (!c.settings.current().endpoint.isConfigured) return Result.success()
        return try {
            val flush = c.outbox.flush()
            if (inputData.getBoolean(SyncScheduler.KEY_PRODUCTS, true)) c.products.sync()
            if (flush.remaining > 0) Result.retry() else Result.success()
        } catch (e: ApiException) {
            if (e.isPermanent) Result.failure() else Result.retry()
        } catch (e: Exception) {
            Result.retry()
        }
    }
}
