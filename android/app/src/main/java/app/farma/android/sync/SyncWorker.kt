package app.farma.android.sync

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.farma.android.data.FarmaRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

/**
 * One-time retry scheduled when a sync fails offline or hits a transient error. WorkManager
 * waits for a connected network, then re-runs the same [ReportSync] engine. Network and
 * transient failures ask WorkManager to retry with exponential backoff; validation problems
 * and server rejections finish (the report stays dirty on the phone until the user fixes it).
 */
object SyncRetry {
    const val WORK_NAME = "farma_sync_retry"

    fun enqueue(context: Context) {
        try {
            val request = OneTimeWorkRequestBuilder<SyncWorker>()
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.CONNECTED)
                        .build()
                )
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                .build()
            WorkManager.getInstance(context.applicationContext)
                .enqueueUniqueWork(WORK_NAME, ExistingWorkPolicy.REPLACE, request)
        } catch (_: Exception) {
            // WorkManager can be unavailable in restricted environments; foreground retries still work.
        }
    }

    fun cancel(context: Context) {
        try {
            WorkManager.getInstance(context.applicationContext).cancelUniqueWork(WORK_NAME)
        } catch (_: Exception) {
            // Nothing to cancel.
        }
    }
}

class SyncWorker(private val ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val repo = FarmaRepository(ctx)
        try {
            if (repo.getProfile() == null) return@withContext Result.success()
            val outcome = ReportSync(repo).sync()
            when {
                outcome.kind == SyncKind.OFFLINE -> Result.retry()
                outcome.transientFailures > 0 -> Result.retry()
                else -> Result.success()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            Result.retry()
        } finally {
            repo.close()
        }
    }
}
