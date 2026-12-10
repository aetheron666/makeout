package com.makeout.app

import android.app.Application
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.memory.MemoryCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.crossfade
import com.makeout.app.core.security.SessionMaintenanceWorker
import com.makeout.app.feature.notifications.NotificationChannels
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okio.Path.Companion.toOkioPath
import javax.inject.Inject

@HiltAndroidApp
class MakeOutApplication : Application(), Configuration.Provider {

    @Inject
    lateinit var workerFactory: HiltWorkerFactory

    @Inject
    lateinit var okHttpClient: OkHttpClient

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setWorkerFactory(workerFactory)
            .setMinimumLoggingLevel(if (BuildConfig.DEBUG) android.util.Log.DEBUG else android.util.Log.ERROR)
            .build()

    /**
     * App-scoped, IO-dispatched work that must not delay the first frame.
     * Both calls below touch disk; neither is needed to draw the branded
     * splash, so they never run on the main thread during launch.
     */
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        installImageLoader(this)
        appScope.launch {
            NotificationChannels.createAll(this@MakeOutApplication)
            SessionMaintenanceWorker.schedule(this@MakeOutApplication)
        }
    }

    /**
     * Coil caches are sized from the device's memory class so a low-RAM phone
     * does not get the same 25% budget as a flagship.
     */
    private fun installImageLoader(context: PlatformContext) {
        SingletonImageLoader.setSafe {
            val activityManager = getSystemService(ACTIVITY_SERVICE) as android.app.ActivityManager
            val memoryFraction = if (activityManager.isLowRamDevice) 0.12 else 0.25
            ImageLoader.Builder(context)
                .components { add(OkHttpNetworkFetcherFactory(callFactory = { okHttpClient })) }
                .memoryCache {
                    MemoryCache.Builder()
                        .maxSizePercent(context, memoryFraction)
                        .build()
                }
                .diskCache {
                    DiskCache.Builder()
                        .directory(context.cacheDir.resolve("image_cache").toOkioPath())
                        .maxSizeBytes(if (activityManager.isLowRamDevice) 150L * 1024 * 1024 else 400L * 1024 * 1024)
                        .build()
                }
                .crossfade(220)
                .build()
        }
    }
}
