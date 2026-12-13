package com.arth.android.capture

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
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.arth.android.ArthApp
import com.arth.android.MainActivity
import com.arth.android.mail.MailSync
import com.arth.app.BuildConfig
import com.arth.app.R
import com.arth.core.AlertStatus
import com.arth.core.engine.DailyDigest
import com.arth.core.engine.Time
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit

/**
 * Runs once a day (default 9 pm): reads bank SMS that arrived since the last run, and new bank alert emails
 * from connected Gmail accounts, then posts a summary of everything captured that day.
 */
class DailyScanWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val app = ArthApp.get(applicationContext)
        val repo = app.repo
        val settings = repo.state.value.settings
        if (!settings.onboarded) return Result.success()
        val now = System.currentTimeMillis()

        val alertsBefore = repo.state.value.alerts.map { it.id }.toSet()
        // 1. Catch anything the live capture missed (phone off, app killed by a battery saver).
        val canReadSms = BuildConfig.CAPTURE_ENABLED && settings.smsEnabled &&
            ContextCompat.checkSelfPermission(applicationContext, Manifest.permission.READ_SMS) == PackageManager.PERMISSION_GRANTED
        if (canReadSms) {
            val since = maxOf(settings.lastScanAt, now - 3 * Time.DAY) - 10 * Time.MINUTE
            try {
                repo.ingestAll(SmsInbox.readRange(applicationContext, since, now + Time.MINUTE))
            } catch (_: SecurityException) {
            }
        }

        // 2. Bank alert emails from connected Gmail accounts (Full build only).
        val mail = if (settings.emailAccounts.isNotEmpty()) {
            try {
                MailSync.syncAll(applicationContext, repo)
            } catch (e: Exception) {
                emptyList()
            }
        } else emptyList()

        // 2b. A new consolidated account statement (CAS), if the PAN is saved. Monthly, so usually nothing to do.
        var casLine: String? = null
        if (settings.emailAccounts.isNotEmpty() && com.arth.android.invest.CasSecrets.load(applicationContext).hasAny) {
            val before = repo.state.value.portfolio?.asOf
            try {
                com.arth.android.invest.CasImport.fromGmail(applicationContext, repo, max = 2)
            } catch (_: Exception) {
            }
            val after = repo.state.value.portfolio
            if (after != null && after.asOf != before) casLine = "New investment statement: ${com.arth.core.Money.format(after.totalPaise)} as on ${Time.day(after.asOf)}"
        }

        // 3. Summary of what was captured since the last summary.
        val s = repo.state.value
        val summarySince = if (s.settings.lastSummaryAt > 0) s.settings.lastSummaryAt else now - Time.DAY
        var digest = DailyDigest.build(s, summarySince, now)
        val reconnect = mail.filter { it.needsReconnect }.map { it.email }
        if (reconnect.isNotEmpty()) digest = digest.copy(lines = digest.lines + "Gmail needs reconnecting: ${reconnect.joinToString()}")
        casLine?.let { digest = digest.copy(lines = digest.lines + it) }
        if (settings.dailySummary) post(applicationContext, digest, openReview = s.txns.any { it.status == com.arth.core.TxnStatus.NEEDS_REVIEW && it.occurredAt > summarySince })

        repo.update { it.copy(settings = it.settings.copy(lastScanAt = now, lastSummaryAt = now)) }
        repo.saveNow()
        // Alerts raised by this scan (not already announced live) get their own notification.
        repo.state.value.alerts.filter { it.id !in alertsBefore && it.status == AlertStatus.OPEN && it.createdAt > now - 2 * Time.DAY }.forEach { a ->
            app.notifyIfNeeded(com.arth.core.engine.Pipeline.Outcome.AlertOnly(a))
        }
        return Result.success()
    }

    private fun post(context: Context, d: DailyDigest.Digest, openReview: Boolean) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Daily summary", NotificationManager.IMPORTANCE_DEFAULT).apply {
            description = "What Arth captured each day"
        })
        val open = Intent(context, MainActivity::class.java)
            .putExtra(MainActivity.EXTRA_OPEN, if (openReview) "review" else "home")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val pi = PendingIntent.getActivity(context, 7001, open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(d.title)
            .setContentText(d.lines.firstOrNull() ?: "Tap to open Arth")
            .setStyle(NotificationCompat.BigTextStyle().bigText(d.lines.joinToString("\n")))
            .setContentIntent(pi)
            .setAutoCancel(true)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(7001, n)
        } catch (_: SecurityException) {
        }
    }

    companion object {
        const val CHANNEL = "daily"
    }
}

object DailyScheduler {
    private const val NAME = "arth-daily-scan"

    /** Schedules the daily run at [hour]:00 India time. [replace] = apply a new time now. */
    fun schedule(context: Context, hour: Int, replace: Boolean) {
        val now = ZonedDateTime.now(Time.IST)
        var next = now.withHour(hour).withMinute(0).withSecond(0).withNano(0)
        if (!next.isAfter(now)) next = next.plusDays(1)
        val delay = next.toInstant().toEpochMilli() - now.toInstant().toEpochMilli()
        val request = PeriodicWorkRequestBuilder<DailyScanWorker>(24, TimeUnit.HOURS)
            .setInitialDelay(delay, TimeUnit.MILLISECONDS)
            .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            NAME, if (replace) ExistingPeriodicWorkPolicy.UPDATE else ExistingPeriodicWorkPolicy.KEEP, request,
        )
    }

    fun cancel(context: Context) {
        WorkManager.getInstance(context).cancelUniqueWork(NAME)
    }

    /** "Scan now": the same work, once, straight away. */
    fun runNow(context: Context) {
        WorkManager.getInstance(context).enqueueUniqueWork(
            "$NAME-now", ExistingWorkPolicy.REPLACE, OneTimeWorkRequestBuilder<DailyScanWorker>().build(),
        )
    }
}
