package com.runway.app.notify

import com.runway.core.Bills
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.runway.app.RunwayApp
import com.runway.core.Money
import com.runway.core.TxnType
import kotlinx.coroutines.launch
import java.time.LocalTime
import java.util.concurrent.TimeUnit

/** Handles the one-tap buttons on payment notifications. */
class ActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as RunwayApp
        val id = intent.getLongExtra(TXN, 0)
        val category = intent.getStringExtra(CATEGORY)
        val person = intent.getLongExtra(PERSON, 0)
        val pending = goAsync()
        app.scope.launch {
            try {
                val txn = app.repository.txn(id)
                if (txn != null && txn.needsReview) {
                    app.repository.save(
                        if (person > 0) txn.copy(type = TxnType.REPAYMENT, personId = person)
                        else txn.copy(category = category),
                    )
                }
                app.notifier.dismissPayment(id)
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val TXN = "txn"
        const val CATEGORY = "category"
        const val PERSON = "person"
    }
}

/** Keeps the widget right across midnight and sends at most one round of reminders a day. */
class RefreshWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as RunwayApp
        app.refreshSurfaces()
        val state = app.repository.current()
        if (state.config == null || LocalTime.now().hour !in 10..20) return Result.success()

        // A wish is mentioned once, when its 48 hours are up.
        app.repository.wishesToRemind(System.currentTimeMillis()).forEach { wish ->
            app.notifier.reminder(
                500 + (wish.id % 400).toInt(),
                "Still want ${wish.name}?",
                "You've waited 48 hours. Decide now, or let it go.",
                "goals",
            )
            app.repository.markReminded(wish)
        }

        val prefs = applicationContext.getSharedPreferences("reminders", Context.MODE_PRIVATE)
        val today = state.today.toEpochDay()
        if (prefs.getLong("lastDay", 0) == today) return Result.success()
        prefs.edit().putLong("lastDay", today).apply()

        if (state.snapshot?.cycleEnded == true && !state.runwayMode) {
            app.notifier.reminder(2, "Has your money arrived?", "Start a new cycle to get a fresh daily number.", "setup?mode=PAYDAY")
        } else if (state.checkInDue) {
            app.notifier.reminder(3, "Weekly money check", "Two numbers keep your daily limit honest.", "checkin")
        }
        Bills.within(state.bills, state.today, 2).firstOrNull()?.let { bill ->
            val short = Bills.shortfall(Bills.within(state.bills, state.today, 2), (state.snapshot?.bank ?: 0) + (state.snapshot?.cash ?: 0))
            app.notifier.reminder(
                300 + (bill.id % 100).toInt().coerceAtLeast(0),
                "${bill.name} ${Money.format(bill.amount)} is due " + if (bill.date == state.today) "today" else "soon",
                if (short > 0) "You're ${Money.format(short)} short. Check your balances." else "It's already set aside.",
                "home",
            )
        }
        state.owed.forEach { (person, amount) ->
            if (state.dueDate(person) == state.today) {
                app.notifier.reminder(
                    100 + person.toInt(),
                    "${state.personName(person)} was due to pay today",
                    "${Money.format(amount)} still owed. Tap to send a reminder.",
                    "friends",
                )
            }
        }
        state.debts.forEach { (person, amount) ->
            if (state.debtDueDate(person) == state.today) {
                app.notifier.reminder(
                    200 + person.toInt(),
                    "You owe ${state.personName(person)} today",
                    "${Money.format(amount)} is due. It's already kept aside.",
                    "friends",
                )
            }
        }
        return Result.success()
    }

    companion object {
        fun schedule(context: Context) {
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                "refresh",
                ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<RefreshWorker>(1, TimeUnit.HOURS).build(),
            )
        }
    }
}
