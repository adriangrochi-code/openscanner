package com.tisma.kart.record

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.GnssMeasurementRequest
import android.location.GnssMeasurementsEvent
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import com.tisma.kart.session.FixRow
import com.tisma.kart.session.RawRow
import com.tisma.kart.session.SessionWriter
import com.tisma.scanner.ins.StrapdownIns
import java.util.concurrent.Executor

/**
 * GNSS del teléfono en un hilo propio: fixes del proveedor GPS lo más rápido posible
 * (gnss_fix.csv + INS) y medidas crudas (gnss_raw.csv). Sin permiso de ubicación no se registra
 * nada y [locationPermission] queda en false: el resto de la grabación sigue igual.
 *
 * Sin [writer] ni [ins] (marcar la línea de meta sin grabar) sólo entrega los fixes a [fixListener].
 */
class GnssSource(private val context: Context, private val writer: SessionWriter?, private val ins: StrapdownIns?) :
    LocationListener {

    private val lm = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
    private var thread: HandlerThread? = null

    @Volatile var locationPermission = false; private set
    @Volatile var gpsEnabled = false; private set
    @Volatile var lastAccM: Double? = null; private set
    /** Último fix recibido. */
    @Volatile var lastFix: FixRow? = null; private set
    /** Se llama con cada fix, en el hilo del GNSS. */
    @Volatile var fixListener: ((FixRow) -> Unit)? = null
    /** Origen ENU del INS en su marco: leer bajo el cerrojo del INS. */
    val insOrigin = InsOriginTracker()

    /** Instantes de los fixes de los últimos segundos (para medir frecuencia y pérdida). */
    private val fixTimes = ArrayDeque<Long>()

    private val rawCallback = object : GnssMeasurementsEvent.Callback() {
        override fun onGnssMeasurementsReceived(e: GnssMeasurementsEvent) = onRaw(e)
    }

    @SuppressLint("MissingPermission")
    fun start() {
        if (thread != null) return
        locationPermission = context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
        if (!locationPermission) return
        gpsEnabled = runCatching { lm.isProviderEnabled(LocationManager.GPS_PROVIDER) }.getOrDefault(false)
        val t = HandlerThread("kart-gnss").apply { start() }
        thread = t
        // Se registra aunque el GPS esté apagado: si el usuario lo enciende llegan los fixes
        // (onProviderEnabled lo marca).
        runCatching { lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 0L, 0f, this, t.looper) }
        val h = Handler(t.looper)
        val executor = Executor { h.post(it) }
        // Sin sesión (marcar la línea) no hace falta el crudo.
        if (writer != null) runCatching {
            if (Build.VERSION.SDK_INT >= 31) {
                // Seguimiento completo: medidas continuas (sin ciclos de ahorro) para el crudo.
                val request = GnssMeasurementRequest.Builder().setFullTracking(true).build()
                lm.registerGnssMeasurementsCallback(request, executor, rawCallback)
            } else {
                lm.registerGnssMeasurementsCallback(executor, rawCallback)
            }
        }
    }

    fun stop() {
        runCatching { lm.removeUpdates(this) }
        runCatching { lm.unregisterGnssMeasurementsCallback(rawCallback) }
        // Se espera a que el hilo termine lo encolado: el servicio cierra el escritor justo después.
        thread?.let { it.quitSafely(); it.join(JOIN_MS) }
        thread = null
    }

    /** Copia de los instantes de los fixes recientes, en orden. */
    fun recentFixTimes(): List<Long> = synchronized(fixTimes) { fixTimes.toList() }

    override fun onLocationChanged(loc: Location) {
        val t = loc.elapsedRealtimeNanos
        val hAcc = if (loc.hasAccuracy()) loc.accuracy.toDouble() else null
        val vAcc = if (loc.hasVerticalAccuracy()) loc.verticalAccuracyMeters.toDouble() else null
        val speed = if (loc.hasSpeed()) loc.speed.toDouble() else null
        val speedAcc = if (loc.hasSpeedAccuracy()) loc.speedAccuracyMetersPerSecond.toDouble() else null
        val bearing = if (loc.hasBearing()) loc.bearing.toDouble() else null
        val alt = if (loc.hasAltitude()) loc.altitude else null
        val row = FixRow(t, loc.provider ?: "gps", loc.latitude, loc.longitude, alt, hAcc, vAcc, speed, speedAcc, bearing)
        writer?.fix(row)
        ins?.let { nav ->
            synchronized(nav) {
                val hadGeo = nav.geo != null; val wasAligned = nav.headingAligned; val before = nav.latest()
                // Sin precisión: "desconocida" (1000 m), como en SessionReplay; 0 sería "perfecta".
                nav.onGnss(loc.latitude, loc.longitude, alt ?: 0.0, hAcc ?: 1000.0, vAcc, speed, bearing, speedAcc)
                insOrigin.afterGnss(hadGeo, nav.geo != null, wasAligned, nav.headingAligned, before, nav.latest())
            }
        }
        lastAccM = hAcc
        lastFix = row
        fixListener?.invoke(row)
        synchronized(fixTimes) {
            fixTimes.addLast(t)
            while (fixTimes.isNotEmpty() && t - fixTimes.first() > KEEP_NS) fixTimes.removeFirst()
        }
    }

    override fun onProviderEnabled(provider: String) { if (provider == LocationManager.GPS_PROVIDER) gpsEnabled = true }
    override fun onProviderDisabled(provider: String) { if (provider == LocationManager.GPS_PROVIDER) gpsEnabled = false }

    private fun onRaw(e: GnssMeasurementsEvent) {
        val c = e.clock
        // Reloj común: el del receptor convertido a elapsedRealtimeNanos si lo trae; si no, la llegada.
        val t = if (c.hasElapsedRealtimeNanos()) c.elapsedRealtimeNanos else SystemClock.elapsedRealtimeNanos()
        val fullBias = if (c.hasFullBiasNanos()) c.fullBiasNanos else null
        val bias = if (c.hasBiasNanos()) c.biasNanos else null
        val drift = if (c.hasDriftNanosPerSecond()) c.driftNanosPerSecond else null
        for (m in e.measurements) {
            writer?.raw(RawRow(
                tNs = t, svid = m.svid, constellation = m.constellationType, cn0DbHz = m.cn0DbHz,
                pseudorangeRateMps = m.pseudorangeRateMetersPerSecond,
                pseudorangeRateUncMps = m.pseudorangeRateUncertaintyMetersPerSecond,
                accumulatedDeltaRangeM = m.accumulatedDeltaRangeMeters, adrState = m.accumulatedDeltaRangeState,
                carrierHz = if (m.hasCarrierFrequencyHz()) m.carrierFrequencyHz.toDouble() else null,
                timeOffsetNs = m.timeOffsetNanos, state = m.state, receivedSvTimeNs = m.receivedSvTimeNanos,
                receivedSvTimeUncNs = m.receivedSvTimeUncertaintyNanos,
                fullBiasNs = fullBias, biasNs = bias, driftNsps = drift,
            ))
        }
    }

    private companion object {
        const val KEEP_NS = 5_000_000_000L
        const val JOIN_MS = 500L
    }
}
