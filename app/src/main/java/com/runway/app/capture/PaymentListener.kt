package com.runway.app.capture

import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationManagerCompat
import com.runway.app.RunwayApp
import com.runway.core.Dedupe
import kotlinx.coroutines.launch

/** Reads notifications from payment and SMS apps only. Everything else is dropped untouched. */
class PaymentListener : NotificationListenerService() {
    override fun onNotificationPosted(sbn: StatusBarNotification) {
        val app = application as RunwayApp
        val kind = app.sources.kindOf(sbn.packageName) ?: return
        val notification = sbn.notification
        if (notification.flags and (Notification.FLAG_GROUP_SUMMARY or Notification.FLAG_ONGOING_EVENT) != 0) return
        val extras = notification.extras
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = (extras.getCharSequence(Notification.EXTRA_BIG_TEXT)
            ?: extras.getCharSequence(Notification.EXTRA_TEXT))?.toString().orEmpty()
        if (text.isBlank() && title.isBlank()) return

        val at = Dedupe.paymentTime(notification.`when`, sbn.postTime)
        app.scope.launch { app.capture.handle(sbn.packageName, kind, title, text, at) }
    }

    override fun onListenerDisconnected() {
        // Some phones drop the connection to save battery.
        requestRebind(ComponentName(this, PaymentListener::class.java))
    }

    companion object {
        fun isEnabled(context: Context) =
            context.packageName in NotificationManagerCompat.getEnabledListenerPackages(context)

        /** False in the build that is shipped without notification access. */
        fun isSupported(context: Context) = try {
            context.packageManager.getServiceInfo(ComponentName(context, PaymentListener::class.java), 0)
            true
        } catch (_: PackageManager.NameNotFoundException) {
            false
        }
    }
}
