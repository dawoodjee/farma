package app.farma.android.notify

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.farma.android.MainActivity
import app.farma.android.R
import app.farma.android.data.FarmaRepository
import app.farma.android.data.Prefs
import app.farma.android.domain.AlertKind
import app.farma.android.domain.Dates
import app.farma.android.domain.ReportBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Duration
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit

object Reminders {
    const val CHANNEL_ID = "farma_reminders"
    const val WORK_NAME = "farma_daily_reminders"
    const val NOTIFICATION_ID = 7001

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (nm.getNotificationChannel(CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            CHANNEL_ID, "Daily farm reminders", NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = "Low stock, due or overdue activities, treatment follow-ups and withdrawal reminders."
            enableVibration(true)
        }
        nm.createNotificationChannel(channel)
    }

    /** One quiet check each morning around 08:00, plus whatever WorkManager deems efficient. */
    fun schedule(context: Context) {
        ensureChannel(context)
        val now = ZonedDateTime.now()
        var next = now.withHour(8).withMinute(0).withSecond(0).withNano(0)
        if (!next.isAfter(now)) next = next.plusDays(1)
        val delay = Duration.between(now, next).toMillis().coerceAtLeast(0L)
        val request = PeriodicWorkRequestBuilder<ReminderWorker>(24, TimeUnit.HOURS)
            .setInitialDelay(delay, TimeUnit.MILLISECONDS)
            .build()
        try {
            WorkManager.getInstance(context.applicationContext)
                .enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.UPDATE, request)
        } catch (_: Exception) {
            // WorkManager can be unavailable in restricted test environments; in-app cards still work.
        }
    }
}

class ReminderWorker(private val ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        try {
            if (Build.VERSION.SDK_INT >= 33 &&
                ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) return@withContext Result.success()
            val accountId = Prefs.activeAccountId(ctx) ?: return@withContext Result.success()
            val repo = FarmaRepository(ctx)
            try {
                val account = repo.getAccount(accountId) ?: return@withContext Result.success()
                val farm = repo.getFarm(account.farmId) ?: return@withContext Result.success()
                val today = Dates.today()
                val alerts = ReportBuilder.alerts(
                    repo.listItems(account.farmId, includeArchived = false), repo.stockMoves(account.farmId),
                    repo.listOperations(account.farmId), repo.listTreatments(account.farmId), today
                )
                if (alerts.isEmpty()) return@withContext Result.success()
                val tasks = alerts.count { it.kind == AlertKind.TASK }
                val low = alerts.count { it.kind == AlertKind.LOW_STOCK }
                val follow = alerts.count { it.kind == AlertKind.FOLLOW_UP }
                val withdraw = alerts.count { it.kind == AlertKind.WITHDRAWAL }
                val parts = listOfNotNull(
                    tasks.takeIf { it > 0 }?.let { "$it task${if (it == 1) "" else "s"} due" },
                    low.takeIf { it > 0 }?.let { "$it low stock" },
                    follow.takeIf { it > 0 }?.let { "$it follow-up${if (it == 1) "" else "s"}" },
                    withdraw.takeIf { it > 0 }?.let { "$it withdrawal${if (it == 1) "" else "s"}" }
                )
                val lines = alerts.take(8).map { "• ${it.title} — ${it.detail}" }.joinToString("\n")
                Reminders.ensureChannel(ctx)
                val intent = Intent(ctx, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                }
                val pending = PendingIntent.getActivity(
                    ctx, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                val notification = NotificationCompat.Builder(ctx, Reminders.CHANNEL_ID)
                    .setSmallIcon(R.drawable.ic_stat_farma)
                    .setContentTitle("Farma · ${farm.name}")
                    .setContentText(parts.joinToString(" · "))
                    .setStyle(NotificationCompat.BigTextStyle().bigText(lines))
                    .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                    .setAutoCancel(true)
                    .setContentIntent(pending)
                    .build()
                NotificationManagerCompat.from(ctx).notify(Reminders.NOTIFICATION_ID, notification)
            } finally {
                repo.close()
            }
            Result.success()
        } catch (_: SecurityException) {
            Result.success()
        } catch (_: Exception) {
            Result.success()
        }
    }
}
