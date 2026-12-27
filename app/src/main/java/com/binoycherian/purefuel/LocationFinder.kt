package com.binoycherian.purefuel

import android.annotation.SuppressLint
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper

private const val TIMEOUT_MS = 15_000L

/** One position per request: the first fresh fix, or the last known one after a timeout. */
internal class LocationFinder(private val manager: LocationManager) {
    private val handler = Handler(Looper.getMainLooper())
    private var listener: LocationListener? = null

    val searching get() = listener != null

    @SuppressLint("MissingPermission")
    fun find(fine: Boolean, onResult: (Location?) -> Unit) {
        cancel()
        val providers = listOfNotNull(
            LocationManager.GPS_PROVIDER.takeIf { fine },
            LocationManager.NETWORK_PROVIDER
        ).filter { runCatching { manager.isProviderEnabled(it) }.getOrDefault(false) }

        fun lastKnown(): Location? = providers
            .mapNotNull { runCatching { manager.getLastKnownLocation(it) }.getOrNull() }
            .maxByOrNull { it.time }

        if (providers.isEmpty()) {
            onResult(null)
            return
        }
        val callback = object : LocationListener {
            override fun onLocationChanged(location: Location) {
                cancel()
                onResult(location)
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

    fun cancel() {
        handler.removeCallbacksAndMessages(null)
        listener?.let { manager.removeUpdates(it) }
        listener = null
    }
}
