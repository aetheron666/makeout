package com.makeout.app.core.security

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.makeout.app.core.network.SessionProvider
import com.makeout.app.feature.notifications.PushRegistrar
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import java.util.concurrent.TimeUnit

/**
 * Periodic session + push maintenance.
 *
 * Refreshes the access token before it expires and re-registers the FCM token,
 * so a user who leaves the app open for days still receives messages. Runs at
 * most twice a day on unmetered-or-any connectivity, with a backoff policy.
 */
@HiltWorker
class SessionMaintenanceWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val sessionProvider: SessionProvider,
    private val pushRegistrar: PushRegistrar,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        return try {
            val session = sessionProvider.current() ?: return Result.success()
            if (session.needsRefresh()) {
                runCatching { sessionProvider.accessToken() }
            }
            pushRegistrar.sync()
            Result.success()
        } catch (e: Exception) {
            if (runAttemptCount < 3) Result.retry() else Result.failure()
        }
    }

    companion object {
        private const val WORK_NAME = "makeout-session-maintenance"

        fun schedule(context: Context) {
            val request = PeriodicWorkRequestBuilder<SessionMaintenanceWorker>(12, TimeUnit.HOURS)
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.CONNECTED)
                        .build(),
                )
                .setBackoffCriteria(androidx.work.BackoffPolicy.EXPONENTIAL, 30, TimeUnit.MINUTES)
                .build()

            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                request,
            )
        }
    }
}
