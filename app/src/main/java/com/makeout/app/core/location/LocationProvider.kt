package com.makeout.app.core.location

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.CancellationSignal
import androidx.core.content.ContextCompat
import com.makeout.app.domain.model.GeoFix
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume

/**
 * Foreground, one-shot location.
 *
 * There is no background tracking and no continuous updates: a fix is read only
 * when the member asks for Nearby. The fix is sent to `update_location`, which
 * coarsens it to ~1 km before it is stored — the app never keeps a precise
 * position anywhere.
 */
@Singleton
class LocationProvider @Inject constructor(
    @ApplicationContext private val context: Context,
) {

    fun hasPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED

    /** Best available fix, or null when permission is missing or nothing is known. */
    suspend fun currentFix(): GeoFix? {
        if (!hasPermission()) return null
        val manager = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return null

        lastKnown(manager)?.let { return it.toFix() }

        // No cached fix (fresh install, location just enabled). Ask once, with a
        // short timeout, so Nearby is not blocked on a slow GPS lock.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            return withTimeoutOrNull(FIX_TIMEOUT_MS) {
                singleUpdate(manager)?.toFix()
            }
        }
        return null
    }

    private suspend fun lastKnown(manager: LocationManager): Location? = withContext(Dispatchers.IO) {
        val providers = listOf(
            LocationManager.GPS_PROVIDER,
            LocationManager.NETWORK_PROVIDER,
            LocationManager.PASSIVE_PROVIDER,
        )
        providers.mapNotNull { provider ->
            runCatching {
                if (manager.isProviderEnabled(provider)) manager.getLastKnownLocation(provider) else null
            }.getOrNull()
        }.maxByOrNull { it.time }
    }

    @android.annotation.SuppressLint("MissingPermission")
    private suspend fun singleUpdate(manager: LocationManager): Location? =
        suspendCancellableCoroutine { continuation ->
            val signal = CancellationSignal()
            val provider = when {
                manager.isProviderEnabled(LocationManager.NETWORK_PROVIDER) -> LocationManager.NETWORK_PROVIDER
                manager.isProviderEnabled(LocationManager.GPS_PROVIDER) -> LocationManager.GPS_PROVIDER
                else -> null
            }
            if (provider == null) {
                continuation.resume(null)
                return@suspendCancellableCoroutine
            }
            runCatching {
                manager.getCurrentLocation(
                    provider,
                    signal,
                    context.mainExecutor,
                ) { location -> continuation.resume(location) }
            }.onFailure { continuation.resume(null) }

            continuation.invokeOnCancellation { runCatching { signal.cancel() } }
        }

    private fun Location.toFix() = GeoFix(lat = latitude, lng = longitude)

    private companion object {
        const val FIX_TIMEOUT_MS = 6_000L
    }
}
