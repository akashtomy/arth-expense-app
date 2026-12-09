package com.arth.android

import android.Manifest
import android.app.Application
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
import com.arth.android.data.Repository
import com.arth.android.data.SecureStore
import com.arth.app.R
import com.arth.core.Alert
import com.arth.core.Severity
import com.arth.core.engine.Pipeline

class ArthApp : Application() {
    lateinit var repo: Repository
        private set

    override fun onCreate() {
        super.onCreate()
        repo = Repository(SecureStore(this))
        repo.load()
        createChannel()
        if (repo.state.value.settings.dailySummary) {
            runCatching { com.arth.android.capture.DailyScheduler.schedule(this, repo.state.value.settings.summaryHour, replace = false) }
        }
    }

    private fun createChannel() {
        val nm = getSystemService(NotificationManager::class.java)
        val ch = NotificationChannel(CHANNEL_ALERTS, "Scam and payment alerts", NotificationManager.IMPORTANCE_HIGH)
        ch.description = "Warns you about suspicious payments and messages"
        nm.createNotificationChannel(ch)
    }

    /** Shows a phone notification for medium and high alerts raised by capture. */
    fun notifyIfNeeded(outcome: Pipeline.Outcome) {
        val alert: Alert? = when (outcome) {
            is Pipeline.Outcome.Added -> outcome.alert
            is Pipeline.Outcome.AlertOnly -> outcome.alert
            else -> null
        }
        if (alert == null || alert.severity == Severity.LOW) return
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        val open = Intent(this, MainActivity::class.java)
            .putExtra(MainActivity.EXTRA_ALERT_ID, alert.id)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val pi = PendingIntent.getActivity(this, alert.id.hashCode(), open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n = NotificationCompat.Builder(this, CHANNEL_ALERTS)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle((if (alert.severity == Severity.HIGH) "High risk: " else "Check this: ") + alert.title)
            .setContentText(alert.reasons.firstOrNull() ?: alert.detail)
            .setStyle(NotificationCompat.BigTextStyle().bigText(alert.reasons.joinToString("\n")))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setContentIntent(pi)
            .setAutoCancel(true)
            .build()
        try {
            NotificationManagerCompat.from(this).notify(alert.id.hashCode(), n)
        } catch (_: SecurityException) {
        }
    }

    companion object {
        const val CHANNEL_ALERTS = "alerts"
        fun get(context: Context): ArthApp = context.applicationContext as ArthApp
    }
}
