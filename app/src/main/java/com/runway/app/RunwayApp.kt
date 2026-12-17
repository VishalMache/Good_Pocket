package com.runway.app

import android.app.Application
import androidx.glance.appwidget.updateAll
import androidx.room.Room
import com.runway.app.capture.CaptureProcessor
import com.runway.app.capture.Sources
import com.runway.app.data.MIGRATION_1_2
import com.runway.app.data.MIGRATION_2_3
import com.runway.app.data.MIGRATION_3_4
import com.runway.app.data.MIGRATION_4_6
import com.runway.app.data.MIGRATION_5_6
import com.runway.app.data.MIGRATION_6_7
import com.runway.app.data.MIGRATION_7_8
import com.runway.app.data.MIGRATION_8_9
import com.runway.app.data.Repository
import com.runway.app.data.RunwayDatabase
import com.runway.app.notify.Notifier
import com.runway.app.notify.RefreshWorker
import com.runway.app.widget.DailyWidget
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class RunwayApp : Application() {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val database by lazy {
        Room.databaseBuilder(this, RunwayDatabase::class.java, "runway.db").addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_6, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9).build()
    }
    val sources by lazy { Sources(this) }
    val repository by lazy { Repository(database) }
    val notifier by lazy { Notifier(this) }
    val capture by lazy {
        CaptureProcessor(database, repository) { txn ->
            settlePendingSplit(txn)
            notifier.paymentNoticed(txn, repository.current())
        }
    }

    override fun onCreate() {
        super.onCreate()
        repository.onChanged = ::refreshSurfaces
        com.runway.app.online.Online.load(this)
        com.runway.app.online.SplitWatch.attach(this)
        com.runway.app.notify.SplitWorker.schedule(this)
        RefreshWorker.schedule(this)
        scope.launch { refreshSurfaces() }
    }

    /**
     * A debit that matches a group payment the user just started settles it, so no tap is needed.
     * ponytail: matches on amount and time only; two identical debits in an hour would match the first.
     */
    private suspend fun settlePendingSplit(txn: com.runway.app.data.Txn) {
        if (txn.type != com.runway.core.TxnType.EXPENSE) return
        val pay = com.runway.app.pay.PendingPay.load(this)?.takeIf { it.splitGroup.isNotEmpty() } ?: return
        if (txn.amount != pay.amount || txn.at < pay.at - 60_000L) return
        // Only when this debit is clearly the one. If another payment of the same amount could be it, the user is asked instead.
        val candidates = repository.scanPayCandidates(pay.amount, pay.name, pay.payee, pay.at)
        if (candidates.singleOrNull()?.id != txn.id) return
        try {
            com.runway.app.online.Splits.recordPayment(pay.splitGroup, pay.fromMember, pay.toMember, pay.amount, viaUpi = true)
            repository.claimScanPay(txn, pay.amount, pay.name, pay.category)
            com.runway.app.pay.PendingPay.clear(this)
        } catch (_: Exception) {
            // Offline: the "Did the payment go through?" question still appears when the user returns.
        }
    }

    /** Updates everything that shows the daily number outside the app. */
    suspend fun refreshSurfaces() {
        notifier.updateDaily(repository.current())
        DailyWidget().updateAll(this)
    }
}
