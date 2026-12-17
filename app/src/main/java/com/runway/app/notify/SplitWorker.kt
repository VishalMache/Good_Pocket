package com.runway.app.notify

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.runway.app.online.Online
import com.runway.app.online.SplitWatch
import com.runway.app.online.Splits
import java.util.concurrent.TimeUnit

/** Every so often, looks for changes other people made in your split groups and tells you about them. */
class SplitWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        Online.load(applicationContext)
        if (!Online.signedIn || !SplitWatch.enabled(applicationContext)) return Result.success()
        // A failed read is simply tried again at the next turn.
        runCatching { Splits.refresh(announce = true) }
        return Result.success()
    }

    companion object {
        fun schedule(context: Context) {
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                "split-watch",
                ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<SplitWorker>(15, TimeUnit.MINUTES)
                    .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                    .build(),
            )
        }
    }
}
