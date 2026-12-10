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
        Room.databaseBuilder(this, RunwayDatabase::class.java, "runway.db").addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_6, MIGRATION_5_6).build()
    }
    val sources by lazy { Sources(this) }
    val repository by lazy { Repository(database) }
    val notifier by lazy { Notifier(this) }
    val capture by lazy {
        CaptureProcessor(database, repository) { txn -> notifier.paymentNoticed(txn, repository.current()) }
    }

    override fun onCreate() {
        super.onCreate()
        repository.onChanged = ::refreshSurfaces
        RefreshWorker.schedule(this)
        scope.launch { refreshSurfaces() }
    }

    /** Updates everything that shows the daily number outside the app. */
    suspend fun refreshSurfaces() {
        notifier.updateDaily(repository.current())
        DailyWidget().updateAll(this)
    }
}
