package com.tisma.nav.follow

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Looper
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

/** Lo que emite [LocationSource]: un fijo, o el GPS del teléfono encendido/apagado. */
sealed interface GpsEvent {
    data class Position(val fix: Fix) : GpsEvent
    data class Enabled(val on: Boolean) : GpsEvent
}

/**
 * GPS a 1 Hz con LocationManager. No usa FusedLocation: algunos teléfonos (Honor) no tienen
 * Play Services. Requiere el permiso de ubicación ya concedido.
 */
class LocationSource(context: Context) {
    private val manager = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager

    @SuppressLint("MissingPermission")
    fun events(): Flow<GpsEvent> = callbackFlow {
        val listener = object : LocationListener {
            override fun onLocationChanged(l: Location) {
                trySend(GpsEvent.Position(l.toFix()))
            }

            // Métodos que las versiones viejas de la interfaz aún declaran.
            @Deprecated("Sin uso")
            override fun onStatusChanged(provider: String?, status: Int, extras: android.os.Bundle?) = Unit
            override fun onProviderEnabled(provider: String) {
                if (provider == LocationManager.GPS_PROVIDER) trySend(GpsEvent.Enabled(true))
            }
            override fun onProviderDisabled(provider: String) {
                if (provider == LocationManager.GPS_PROVIDER) trySend(GpsEvent.Enabled(false))
            }
        }
        trySend(GpsEvent.Enabled(manager.isProviderEnabled(LocationManager.GPS_PROVIDER)))
        try {
            manager.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, listener, Looper.getMainLooper())
        } catch (_: SecurityException) {
            close()
        } catch (_: IllegalArgumentException) {
            close() // Sin proveedor GPS.
        }
        awaitClose { manager.removeUpdates(listener) }
    }

    private fun Location.toFix() = Fix(
        tNs = elapsedRealtimeNanos,
        lat = latitude,
        lon = longitude,
        speedMps = if (hasSpeed()) speed.toDouble() else null,
        bearingDeg = if (hasBearing()) bearing.toDouble() else null,
        accM = if (hasAccuracy()) accuracy.toDouble() else null,
    )
}
