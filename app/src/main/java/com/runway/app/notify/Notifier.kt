package com.runway.app.notify

import android.Manifest
import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.runway.app.MainActivity
import com.runway.app.R
import com.runway.app.data.AppState
import com.runway.app.data.Txn
import com.runway.core.Money
import com.runway.core.RunwayEstimate
import java.time.format.DateTimeFormatter
import com.runway.core.TxnType

class Notifier(private val context: Context) {
    private val manager = NotificationManagerCompat.from(context)

    init {
        manager.createNotificationChannelsCompat(
            listOf(
                channel(DAILY, "Today's number", NotificationManagerCompat.IMPORTANCE_LOW),
                channel(PAYMENTS, "Payments noticed", NotificationManagerCompat.IMPORTANCE_DEFAULT),
                channel(REMINDERS, "Reminders", NotificationManagerCompat.IMPORTANCE_DEFAULT),
                channel(SPLIT, "Split groups", NotificationManagerCompat.IMPORTANCE_DEFAULT),
            ),
        )
    }

    private fun channel(id: String, name: String, importance: Int) =
        NotificationChannelCompat.Builder(id, importance).setName(name).setShowBadge(false).build()

    fun canNotify() = Build.VERSION.SDK_INT < 33 ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
        PackageManager.PERMISSION_GRANTED

    private fun open(route: String): PendingIntent = PendingIntent.getActivity(
        context,
        route.hashCode(),
        Intent(context, MainActivity::class.java)
            .putExtra(MainActivity.EXTRA_ROUTE, route)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun builder(channel: String) = NotificationCompat.Builder(context, channel)
        .setSmallIcon(R.drawable.ic_stat)
        .setColor(ContextCompat.getColor(context, R.color.brand))

    @SuppressLint("MissingPermission")
    private fun post(id: Int, builder: NotificationCompat.Builder) {
        if (canNotify()) manager.notify(id, builder.build())
    }

    fun updateDaily(state: AppState) {
        val snapshot = state.snapshot
        if (snapshot == null || state.config?.pinnedNotification != true) {
            manager.cancel(DAILY_ID)
            return
        }
        post(
            DAILY_ID,
            builder(DAILY)
                .setContentTitle(state.runway?.let(::runwayHeadline) ?: headline(snapshot.leftToday))
                .setContentText(
                    state.runway?.let { "About ${Money.format(it.perDay)} a day lately" }
                        ?: "${Money.format(snapshot.todayAllowance)} a day · ${state.daysLabel} to go",
                )
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setShowWhen(false)
                .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                .setContentIntent(open("home"))
                .addAction(0, "Add spend", open("add?type=EXPENSE")),
        )
    }

    /** Feedback right after a captured payment, with one-tap answers. */
    fun paymentNoticed(txn: Txn, state: AppState) {
        val snapshot = state.snapshot ?: return
        val amount = Money.format(txn.amount)
        val who = txn.merchantName
        val title = when (txn.type) {
            TxnType.EXPENSE -> "$amount spent" + (who?.let { " at $it" } ?: "")
            TxnType.INCOME -> "$amount received" + (who?.let { " from $it" } ?: "")
            TxnType.TRANSFER -> "$amount moved to cash"
            else -> amount
        }
        val builder = builder(PAYMENTS)
            .setContentTitle(title)
            .setContentText(state.runway?.let(::runwayHeadline) ?: headline(snapshot.leftToday))
            .setAutoCancel(true)
            .setContentIntent(open("add?txnId=${txn.id}"))

        if (txn.needsReview && txn.type == TxnType.EXPENSE) {
            builder.addAction(0, "Food", answer(txn.id, "Food"))
            builder.addAction(0, "Travel", answer(txn.id, "Travel"))
            builder.addAction(0, "Other…", open("add?txnId=${txn.id}"))
        }
        val config = state.config
        if (config != null && state.isMonthlyMoney(txn, config)) {
            builder.setContentText("Is this your monthly money?")
            builder.addAction(0, "Start new cycle", open("setup?mode=PAYDAY"))
        } else if (txn.needsReview && txn.type == TxnType.INCOME) {
            val person = state.repaymentCandidates(txn).firstOrNull()
            if (person != null) {
                builder.setContentText("Is this ${person.name} paying you back?")
                builder.addAction(0, "Yes, repayment", answer(txn.id, repaidBy = person.id))
                builder.addAction(0, "No", open("add?txnId=${txn.id}"))
            }
        }
        post(paymentId(txn.id), builder)
    }

    private fun answer(txnId: Long, category: String? = null, repaidBy: Long = 0): PendingIntent {
        val intent = Intent(context, ActionReceiver::class.java)
            .setAction("answer/$txnId/$category/$repaidBy")
            .putExtra(ActionReceiver.TXN, txnId)
            .putExtra(ActionReceiver.CATEGORY, category)
            .putExtra(ActionReceiver.PERSON, repaidBy)
        return PendingIntent.getBroadcast(context, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    fun dismissPayment(txnId: Long) = manager.cancel(paymentId(txnId))

    fun reminder(id: Int, title: String, text: String, route: String) = post(
        id,
        builder(REMINDERS).setContentTitle(title).setContentText(text).setAutoCancel(true).setContentIntent(open(route)),
    )

    /** Something changed in a split group. With [lines], they are listed inside one notice. */
    fun splitAlert(id: Int, group: String, text: String, route: String, groupKey: String, lines: List<String>? = null) {
        val b = builder(SPLIT)
            .setContentTitle(group)
            .setContentText(text)
            .setAutoCancel(true)
            .setGroup("split-$groupKey")
            .setContentIntent(open(route))
        if (lines != null) {
            b.setStyle(NotificationCompat.InboxStyle().also { style -> lines.take(6).forEach(style::addLine) })
        } else {
            b.setStyle(NotificationCompat.BigTextStyle().bigText(text))
        }
        post(id, b)
    }

    private fun headline(left: Long) =
        if (left >= 0) "${Money.format(left)} left today" else "${Money.format(-left)} over today's limit"

    private fun runwayHeadline(runway: RunwayEstimate) =
        runway.until?.let { "Money lasts until ${it.format(DateTimeFormatter.ofPattern("d MMM"))}" }
            ?: "${Money.format(runway.available.coerceAtLeast(0))} free to use"

    private fun paymentId(txnId: Long) = 1000 + (txnId % 100_000).toInt()

    private companion object {
        const val DAILY = "daily"
        const val PAYMENTS = "payments"
        const val REMINDERS = "reminders"
        const val SPLIT = "split"
        const val DAILY_ID = 1
    }
}
