package com.arth.android.capture

import android.app.Notification
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.provider.Telephony
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationManagerCompat
import com.arth.android.ArthApp
import com.arth.core.RawEvent
import com.arth.core.Source
import com.arth.core.parse.NotificationParser

/**
 * Reads notifications only from allow-listed bank, UPI and SMS apps. Everything else is ignored before
 * its text is read. Parsing happens here, on the phone; nothing is sent anywhere (the app has no
 * internet permission).
 */
class PaymentNotificationListener : NotificationListenerService() {
    override fun onNotificationPosted(sbn: StatusBarNotification) {
        val pkg = sbn.packageName ?: return
        if (!NotificationParser.isAllowed(pkg)) return
        val n = sbn.notification ?: return
        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return
        val app = ArthApp.get(this)
        if (!app.repo.state.value.settings.notificationsEnabled) return
        val extras = n.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = (extras.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: extras.getCharSequence(Notification.EXTRA_TEXT))
            ?.toString().orEmpty()
        val event = RawEvent(Source.NOTIFICATION, title, text, sbn.postTime, pkg)
        app.notifyIfNeeded(app.repo.ingest(event))
    }

    companion object {
        fun isEnabled(context: Context): Boolean =
            NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName)

        fun settingsIntent(context: Context): Intent {
            val detail = Intent("android.settings.NOTIFICATION_LISTENER_DETAIL_SETTINGS")
                .putExtra("android.provider.extra.NOTIFICATION_LISTENER_COMPONENT_NAME",
                    ComponentName(context, PaymentNotificationListener::class.java).flattenToString())
            return if (detail.resolveActivity(context.packageManager) != null) detail
            else Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
        }
    }
}

/** Real-time bank SMS, when the person has allowed SMS access. */
class SmsReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return
        val app = ArthApp.get(context)
        if (!app.repo.state.value.settings.smsEnabled) return
        val messages = Telephony.Sms.Intents.getMessagesFromIntent(intent) ?: return
        messages.groupBy { it.originatingAddress.orEmpty() }.forEach { (sender, parts) ->
            val body = parts.joinToString("") { it.messageBody.orEmpty() }
            val at = parts.first().timestampMillis.takeIf { it > 0 } ?: System.currentTimeMillis()
            app.notifyIfNeeded(app.repo.ingest(RawEvent(Source.SMS, sender, body, at)))
        }
    }
}

/** One-time history import from the SMS inbox. Only reads; never writes or deletes messages. */
object SmsInbox {
    fun read(context: Context, sinceMs: Long, limit: Int = 5000): List<RawEvent> = readRange(context, sinceMs, Long.MAX_VALUE, limit)

    /** Inbox messages received in [fromMs, toMs): used to scan one month. */
    fun readRange(context: Context, fromMs: Long, toMs: Long, limit: Int = 5000): List<RawEvent> {
        val out = ArrayList<RawEvent>()
        val projection = arrayOf(Telephony.Sms.ADDRESS, Telephony.Sms.BODY, Telephony.Sms.DATE)
        val cursor = context.contentResolver.query(
            Telephony.Sms.Inbox.CONTENT_URI, projection,
            "${Telephony.Sms.DATE} >= ? AND ${Telephony.Sms.DATE} < ?", arrayOf(fromMs.toString(), toMs.toString()),
            "${Telephony.Sms.DATE} DESC",
        ) ?: return out
        cursor.use { c ->
            val iAddr = c.getColumnIndexOrThrow(Telephony.Sms.ADDRESS)
            val iBody = c.getColumnIndexOrThrow(Telephony.Sms.BODY)
            val iDate = c.getColumnIndexOrThrow(Telephony.Sms.DATE)
            while (c.moveToNext() && out.size < limit) {
                val sender = c.getString(iAddr).orEmpty()
                // Skip personal chats from saved numbers early: bank alerts come from letter headers.
                if (sender.isEmpty()) continue
                out += RawEvent(Source.SMS, sender, c.getString(iBody).orEmpty(), c.getLong(iDate))
            }
        }
        return out
    }
}
