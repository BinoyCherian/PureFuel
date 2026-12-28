package com.binoycherian.purefuel

import android.annotation.SuppressLint
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock

private const val TIMEOUT_MS = 15_000L

private fun Location.toFix() =
    Fix(latitude, longitude, (SystemClock.elapsedRealtimeNanos() - elapsedRealtimeNanos) / 1_000_000)

/** One position per request: the first fresh fix, or the last known one after a timeout. */
internal class LocationFinder(private val manager: LocationManager) : Locator {
    private val handler = Handler(Looper.getMainLooper())
    private var listener: LocationListener? = null

    private fun enabled(provider: String) = runCatching { manager.isProviderEnabled(provider) }.getOrDefault(false)

    override fun isEnabled() = enabled(LocationManager.GPS_PROVIDER) || enabled(LocationManager.NETWORK_PROVIDER)

    @SuppressLint("MissingPermission")
    override fun find(fine: Boolean, onResult: (Fix?) -> Unit) {
        cancel()
        val providers = listOfNotNull(
            // Before Android 12, approximate permission may not ask GPS.
            LocationManager.GPS_PROVIDER.takeIf { fine || Build.VERSION.SDK_INT >= Build.VERSION_CODES.S },
            LocationManager.NETWORK_PROVIDER
        ).filter(::enabled)

        fun lastKnown(): Fix? = providers
            .mapNotNull { runCatching { manager.getLastKnownLocation(it) }.getOrNull() }
            .map { it.toFix() }
            .minByOrNull { it.ageMillis }

        if (providers.isEmpty()) {
            onResult(null)
            return
        }
        val callback = object : LocationListener {
            override fun onLocationChanged(location: Location) {
                cancel()
                onResult(location.toFix())
            }
            // Required before Android 11.
            @Deprecated("Deprecated by Android")
            override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
            override fun onProviderEnabled(provider: String) {}
            override fun onProviderDisabled(provider: String) {}
        }
        listener = callback
        handler.postDelayed({
            cancel()
            onResult(lastKnown())
        }, TIMEOUT_MS)
        try {
            providers.forEach { manager.requestLocationUpdates(it, 0L, 0f, callback, Looper.getMainLooper()) }
        } catch (_: Exception) {
            cancel()
            onResult(lastKnown())
        }
    }

    override fun cancel() {
        handler.removeCallbacksAndMessages(null)
        listener?.let { manager.removeUpdates(it) }
        listener = null
    }
}
