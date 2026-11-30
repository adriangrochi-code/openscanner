package com.tisma.kart.laps

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin
import java.util.Random

class LapTimerTest {
    /** Línea en el origen, sentido de marcha norte. */
    private fun northLine(heading: Double? = 0.0) = FinishLine(40.0, -3.0, heading)

    @Test fun countsLapsOnSimulatedOval() {
        val t = LapTimer(northLine())
        val laps = ArrayList<Lap>()
        Oval.drive(t, fromS = -50.0, toS = 910.0, hz = 50) { _, _ -> 15.0 }.forEach { laps += it }
        assertEquals(3, laps.size)
        for ((i, l) in laps.withIndex()) {
            assertEquals(i + 1, l.number)
            assertEquals(20_000.0, l.timeMs.toDouble(), 20.0)
        }
        val st = t.state(Oval.lastT)
        assertEquals(4, st.lapNumber)
        assertTrue("ideal ${st.idealLapMs} > mejor ${st.bestLapMs}", st.idealLapMs!! <= st.bestLapMs!!)
        assertEquals(0L, t.state(0).currentLapMs)   // reloj anterior al cruce: nunca negativo
    }

    /** Kart quieto (o casi) con ruido de GPS sobre la línea, desde [t0Ns] durante [secs] s a 10 Hz. */
    private fun jitterOnLine(t: LapTimer, rnd: Random, t0Ns: Long, secs: Int, speed: Double, crawl: Double = 0.0,
                             startN: Double = 0.0): Long {
        var tNs = t0Ns
        for (i in 0 until secs * 10) {
            tNs = t0Ns + i * 100_000_000L
            val n = startN + crawl * i / 10.0
            t.onPosition(tNs, P2(rnd.nextGaussian() * 3.0, n + rnd.nextGaussian() * 3.0), speed, null)
        }
        return tNs
    }

    @Test fun stoppedOrCrawlingOnLineNoPhantomLaps() {
        for (seed in 1L..10L) {
            val stopped = LapTimer(northLine())
            val end = jitterOnLine(stopped, Random(seed), 0, 60, speed = 0.0)
            assertEquals("parado, semilla $seed", 0, stopped.state(end).lapNumber)
            val crawling = LapTimer(northLine())
            val end2 = jitterOnLine(crawling, Random(seed), 0, 60, speed = 1.0, crawl = 1.0, startN = -30.0)
            assertEquals("a 1 m/s, semilla $seed", 0, crawling.state(end2).lapNumber)
            assertTrue(crawling.state(end2).laps.isEmpty())
        }
    }

    @Test fun parkedOnLineWithSpuriousSpeedNeedsDistance() {
        // Velocidad informada falsa de 4 m/s estando parado sobre la línea: pasa el filtro de velocidad y el de
        // 10 s; lo frena la distancia (50 m antes de conocer la vuelta; luego, 0,4 de la vuelta más corta = 120 m).
        val a = LapTimer(northLine())
        Oval.drive(a, -50.0, 1.0, 10) { _, _ -> 15.0 }
        assertEquals(1, a.state(Oval.lastT).lapNumber)
        jitterOnLine(a, Random(3), Oval.lastT + 100_000_000L, 12, speed = 4.0)   // 48 m < 50 m
        assertEquals(1, a.state(0).lapNumber)

        val b = LapTimer(northLine())
        Oval.drive(b, -50.0, 301.0, 10) { _, _ -> 15.0 }
        assertEquals(2, b.state(Oval.lastT).lapNumber)
        jitterOnLine(b, Random(3), Oval.lastT + 100_000_000L, 28, speed = 4.0)   // 112 m < 0,4 · 300 = 120 m
        assertEquals(2, b.state(0).lapNumber)
    }

    @Test fun noisyStandingLineLearnsHeadingFromLongBaseline() {
        for (seed in 1L..20L) {
            val t = LapTimer(northLine(heading = null))
            val rnd = Random(seed)
            val laps = Oval.drive(t, -50.0, 610.0, 10, passHeading = false, noise = { rnd.nextGaussian() * 3.0 }) { _, _ -> 15.0 }
            val h = t.line.headingDeg!!
            val err = minOf(h, 360.0 - h)
            assertTrue("semilla $seed: rumbo $h", err < 20.0)
            assertEquals("semilla $seed", 2, laps.size)
        }
    }

    @Test fun standingLinePrefersFixHeading() {
        val t = LapTimer(northLine(heading = null))
        val rnd = Random(5)
        Oval.drive(t, -50.0, 10.0, 10, passHeading = true, noise = { rnd.nextGaussian() * 3.0 }) { _, _ -> 15.0 }
        assertEquals(0.0, t.line.headingDeg!!, 1e-9)
    }

    @Test fun gpsJitterNearLineCountsOnce() {
        // Varias semillas: no depende de una tirada afortunada.
        for (seed in 1L..20L) {
            val t = LapTimer(northLine())
            val rnd = Random(seed)
            val laps = Oval.drive(t, fromS = -50.0, toS = 1210.0, hz = 10, noise = { rnd.nextGaussian() * 3.0 }) { _, _ -> 15.0 }
            assertEquals("semilla $seed", 4, laps.size)
            assertEquals("semilla $seed", 5, t.state(Oval.lastT).lapNumber)
            for (l in laps) assertEquals("semilla $seed", 20_000.0, l.timeMs.toDouble(), 1_000.0)
        }
    }

    @Test fun reverseCrossingIgnored() {
        val t = LapTimer(northLine())
        val laps = Oval.drive(t, fromS = -50.0, toS = 910.0, hz = 50, reverse = true) { _, _ -> 15.0 }
        assertTrue(laps.isEmpty())
        assertEquals(0, t.state(Oval.lastT).lapNumber)
    }

    @Test fun standingLineLearnsHeadingOnFirstPass() {
        val t = LapTimer(northLine(heading = null))
        // El punto marcado queda 8 m al este de la trazada.
        val laps = Oval.drive(t, fromS = -50.0, toS = 310.0, hz = 10, offsetE = -8.0, passHeading = false) { _, _ -> 15.0 }
        assertEquals(1, laps.size)
        assertEquals(1, laps[0].number)
        assertEquals(20_000.0, laps[0].timeMs.toDouble(), 20.0)
        assertEquals(2, t.state(Oval.lastT).lapNumber)
        assertEquals(0.0, t.line.headingDeg!!, 1.0)
    }

    @Test fun deltaAgainstBest() {
        // Vuelta 2: un 5 % más lenta en la mitad final. Vuelta 3: a ritmo de la 1 o de la 2.
        fun pace(slowLap3: Boolean) = { lap: Int, s: Double ->
            if ((lap == 2 || (lap == 3 && slowLap3)) && s >= 150.0) 15.0 / 1.05 else 15.0
        }
        val fast = LapTimer(northLine())
        Oval.drive(fast, -50.0, 600.0 + 150.0, 50, speed = pace(false))
        val mid = fast.state(Oval.lastT)
        assertEquals(3, mid.lapNumber)
        assertEquals(20_000.0, mid.bestLapMs!!.toDouble(), 20.0)
        assertEquals(0.0, mid.deltaMs!!.toDouble(), 50.0)
        Oval.drive(fast, -50.0, 600.0 + 225.0, 50, speed = pace(false))
        assertEquals(0.0, fast.state(Oval.lastT).deltaMs!!.toDouble(), 50.0)

        val slow = LapTimer(northLine())
        Oval.drive(slow, -50.0, 600.0 + 225.0, 50, speed = pace(true))
        val d = slow.state(Oval.lastT).deltaMs!!
        assertTrue("delta $d", d > 150)   // ≈ 75/14,29 − 5 = 0,25 s
    }

    @Test fun deltaNullWithoutBestAndClampedBeyondBestDistance() {
        val t = LapTimer(northLine())
        Oval.drive(t, -50.0, 150.0, 50) { _, _ -> 15.0 }
        assertNull(t.state(Oval.lastT).deltaMs)          // vuelta 1, sin mejor
        Oval.drive(t, -50.0, 300.0 + 150.0, 50) { _, _ -> 15.0 }
        assertNotNull(t.state(Oval.lastT).deltaMs)

        // Vuelta 2 con la velocidad informada un 10 % por encima de la real: al final de la vuelta la
        // distancia integrada (≈ 324 m) supera la de la mejor (300 m): el delta queda contra el final de la mejor.
        var tNs = 0L
        val t2 = LapTimer(northLine())
        val dt = 20_000_000L
        var s = -50.0
        while (s < 300.0 + 295.0) {
            val (p, h) = Oval.at(s)
            val reported = if (s >= 300.0) 16.5 else 15.0
            t2.onPosition(tNs, p, reported, h)
            if (s >= 300.0 + 150.0 && s < 300.0 + 150.3) assertNotNull(t2.state(tNs).deltaMs)
            s += 15.0 * dt / 1e9; tNs += dt
        }
        assertEquals(2, t2.state(tNs).lapNumber)
        // Más allá de la distancia de la mejor, el delta no se borra: se compara con su final (tiempo de la
        // mejor completa). Aquí la vuelta 2 ya lleva ~19,7 s contra 20 s de la mejor.
        val d = t2.state(tNs).deltaMs
        assertNotNull(d)
        assertEquals(19_670.0 - 20_000.0, d!!.toDouble(), 100.0)
    }

    @Test fun sectorCutsFixedByFirstLap() {
        // Vuelta 1: 300 m integrados → cortes en 100 y 200 m. Vuelta 2 con velocidad informada +10 % (330 m
        // integrados): los cortes siguen en 100/200, así que su S1 dura 100/16,5 s y no 110/16,5.
        val t = LapTimer(northLine())
        val dt = 20_000_000L
        var tNs = 0L
        var s = -50.0
        while (s < 600.0 + 10.0) {
            val (p, h) = Oval.at(s)
            t.onPosition(tNs, p, if (s >= 300.0 && s < 600.0) 16.5 else 15.0, h)
            s += 15.0 * dt / 1e9; tNs += dt
        }
        val lap2 = t.sectorTimesMs(2)!!
        assertEquals(100_000.0 / 16.5, lap2[0].toDouble(), 50.0)
        assertEquals(20_000.0 - 200_000.0 / 16.5, lap2[2].toDouble(), 50.0)
    }

    @Test fun missedFirstCrossingDoesNotCorruptSession() {
        // La vuelta 1 pasa abierta (12 m, fuera de la media anchura) justo en la meta: el cronómetro ve una vuelta
        // doble (600 m, 40 s). Las siguientes se cuentan una a una y los sectores salen a tercios de la vuelta real.
        val t = LapTimer(northLine())
        val laps = ArrayList<Lap>()
        val dt = 20_000_000L
        var tNs = 0L
        var s = -50.0
        while (s < 1500.0 + 10.0) {
            val (p, h) = Oval.at(s)
            val wide = if (s in 290.0..310.0) 12.0 else 0.0
            t.onPosition(tNs, P2(p.e + wide, p.n), 15.0, h)?.let { laps += it }
            s += 15.0 * dt / 1e9; tNs += dt
        }
        assertEquals(listOf(1, 2, 3, 4), laps.map { it.number })
        assertEquals(40_000.0, laps[0].timeMs.toDouble(), 30.0)
        for (l in laps.drop(1)) assertEquals(20_000.0, l.timeMs.toDouble(), 30.0)
        for (n in 2..4) {
            val sec = t.sectorTimesMs(n)!!
            for (x in sec) assertEquals("vuelta $n: $sec", 20_000.0 / 3, x.toDouble(), 50.0)
        }
        assertNull("la vuelta doble no tiene sectores", t.sectorTimesMs(1))
        val st = t.state(tNs)
        assertEquals(20_000.0, st.idealLapMs!!.toDouble(), 60.0)
        assertEquals(20_000.0, st.bestLapMs!!.toDouble(), 30.0)
    }

    @Test fun cutsStayStableAfterConfirmed() {
        // Vueltas 1–3 de 300 m: cortes confirmados en 100/200. Una vuelta 4 más corta que la tolerancia (con la
        // velocidad informada un 20 % menor: 240 m integrados) no los vuelve a mover.
        val t = LapTimer(northLine())
        val dt = 20_000_000L
        var tNs = 0L
        var s = -50.0
        while (s < 1200.0 + 10.0) {
            val (p, h) = Oval.at(s)
            t.onPosition(tNs, p, if (s >= 900.0 && s < 1200.0) 12.0 else 15.0, h)
            s += 15.0 * dt / 1e9; tNs += dt
        }
        val lap3 = t.sectorTimesMs(3)!!
        for (x in lap3) assertEquals(20_000.0 / 3, x.toDouble(), 50.0)
        assertNull("fuera de tolerancia: sin sectores", t.sectorTimesMs(4))
    }

    /**
     * Largada parada en la línea: [stillS] s quieto en s = [startS] (con ruido de GPS de ±[noise] m y velocidad 0),
     * luego acelera a 4 m/s² hasta 15 m/s por el óvalo. 10 Hz. Devuelve las vueltas cerradas hasta [toS].
     */
    private fun standingStart(t: LapTimer, startS: Double, toS: Double, stillS: Int = 5, noise: Double = 0.0,
                              passHeading: Boolean = true, nose: Double? = null, seed: Long = 11): List<Lap> {
        val rnd = Random(seed)
        val out = ArrayList<Lap>()
        val dt = 100_000_000L
        var tNs = 0L
        repeat(stillS * 10) {
            val (p, _) = Oval.at(startS)
            t.onPosition(tNs, P2(p.e + rnd.nextGaussian() * noise, p.n + rnd.nextGaussian() * noise), 0.0, null, nose)
            tNs += dt
        }
        var s = startS; var v = 0.0
        while (s < toS) {
            v = minOf(15.0, v + 4.0 * dt / 1e9)
            s += v * dt / 1e9
            val (p, h) = Oval.at(s)
            t.onPosition(tNs, P2(p.e + rnd.nextGaussian() * noise, p.n + rnd.nextGaussian() * noise), v,
                if (passHeading && v > 1.0) h else null, nose)?.let { out += it }
            tNs += dt
        }
        return out
    }

    @Test fun standingStartAheadOfMarkedLineOpensLap1() {
        // Línea marcada parado (sin rumbo) y el kart sale 1 m por delante: nunca la cruza al salir, pero la vuelta 1
        // abre en la largada (5 s).
        val t = LapTimer(northLine(heading = null))
        val laps = standingStart(t, startS = 1.0, toS = 310.0)
        assertEquals(1, laps.size)
        assertEquals(1, laps[0].number)
        assertEquals(5.0e9, laps[0].startNs.toDouble(), 0.15e9)
        assertEquals(0.0, t.line.headingDeg!!, 1.0)
    }

    @Test fun standingStartJustBehindLineWithHeadingOpensLap1() {
        // Línea con rumbo (guardada) y el kart 1 m detrás: cruza a 2,8 m/s (< 3 m/s, no contaría). Abre en la largada.
        val t = LapTimer(northLine())
        val laps = standingStart(t, startS = -1.0, toS = 310.0)
        assertEquals(1, laps.size)
        assertEquals(5.0e9, laps[0].startNs.toDouble(), 0.15e9)
    }

    @Test fun standingStartWithNoisyGpsOpensLap1Once() {
        for (seed in 0..4) {
            val t = LapTimer(northLine(heading = null))
            val laps = standingStart(t, startS = 0.0, toS = 910.0, noise = 2.0, passHeading = false, seed = seed.toLong())
            assertEquals("semilla $seed", listOf(1, 2, 3), laps.map { it.number })
        }
    }

    @Test fun startFarBehindLineCountsAtTheCrossing() {
        // A 30 m de la línea (fuera del radio de largada): la vuelta 1 abre al cruzarla, como siempre.
        val t = LapTimer(northLine())
        val laps = standingStart(t, startS = -30.0, toS = 310.0)
        assertEquals(1, laps.size)
        assertTrue("abrió a ${laps[0].startNs / 1e9} s", laps[0].startNs > 8_000_000_000L)
    }

    @Test fun parkedInPitsBesideLineDoesNotOpenLap1() {
        // Boxes a 12 m de costado de la línea (fuera de la media anchura), saliendo paralelo: la vuelta 1 no abre ahí.
        val t = LapTimer(northLine())
        val dt = 100_000_000L
        var tNs = 0L
        repeat(50) { t.onPosition(tNs, P2(-12.0, 2.0), 0.0, null); tNs += dt }
        var n = 2.0; var v = 0.0
        while (n < 40.0) {
            v = minOf(15.0, v + 0.4); n += v * 0.1
            t.onPosition(tNs, P2(-12.0, n), v, 0.0); tNs += dt
        }
        assertEquals(0, t.state(tNs).lapNumber)
    }

        @Test fun noseHeadingSetsLineHeadingWhileStill() {
        // Rumbo del morro (montaje del INS) parado sobre la línea: la línea lo toma sin moverse.
        val t = LapTimer(northLine(heading = null))
        for (i in 0 until 10) t.onPosition(i * 100_000_000L, P2(0.0, 0.5), 0.0, null, noseHeadingDeg = 2.0)
        assertEquals(2.0, t.line.headingDeg!!, 1e-9)
        // Lejos de la línea no.
        val far = LapTimer(northLine(heading = null))
        far.onPosition(0, P2(0.0, 40.0), 0.0, null, noseHeadingDeg = 2.0)
        assertNull(far.line.headingDeg)
    }

    @Test fun passingOutsideHalfWidthNotCounted() {
        val t = LapTimer(northLine())
        val laps = Oval.drive(t, -50.0, 910.0, 50, offsetE = 10.5) { _, _ -> 15.0 }
        assertTrue(laps.isEmpty())
        assertEquals(0, t.state(Oval.lastT).lapNumber)
    }

    @Test fun sectorsSplitByDistanceWithDeltas() {
        // Vuelta 2 un 10 % más lenta sólo en el tramo medio (100–200 m de 300).
        val speed = { lap: Int, s: Double -> if (lap == 2 && s >= 100.0 && s < 200.0) 15.0 / 1.1 else 15.0 }
        val t = LapTimer(northLine())
        Oval.drive(t, -50.0, 150.0, 50, speed = speed)
        assertTrue("antes de la primera vuelta no hay sectores", t.state(Oval.lastT).sectors.isEmpty())

        Oval.drive(t, -50.0, 300.0 + 299.0, 50, speed = speed)
        val st = t.state(Oval.lastT)
        assertEquals(2, st.lapNumber)
        assertEquals(3, st.sectors.size)
        val (s1, s2, s3) = st.sectors
        assertTrue(s1.done && s2.done && !s3.done)
        assertEquals(0.0, s1.deltaMs!!.toDouble(), 50.0)
        assertTrue("S2 delta ${s2.deltaMs}", s2.deltaMs!! > 500)   // ≈ +0,67 s
        assertNull(s3.deltaMs)

        Oval.drive(t, -50.0, 600.0 + 10.0, 50, speed = speed)
        val lap1 = t.sectorTimesMs(1)!!
        val lap2 = t.sectorTimesMs(2)!!
        assertEquals(0.0, (lap2[0] - lap1[0]).toDouble(), 50.0)
        assertEquals(667.0, (lap2[1] - lap1[1]).toDouble(), 60.0)
        assertEquals(0.0, (lap2[2] - lap1[2]).toDouble(), 50.0)   // S3 ≈ 0
        val ideal = (0..2).sumOf { minOf(lap1[it], lap2[it]) }
        val after = t.state(Oval.lastT)
        // Ideal = suma de los mejores sectores, pero nunca por encima de la mejor vuelta (el redondeo de cada
        // sector a ms puede sumar 1 ms de más).
        assertEquals(minOf(ideal, after.bestLapMs!!), after.idealLapMs)
        assertTrue(ideal - after.bestLapMs!! <= 2)
        assertEquals(20_000.0, after.idealLapMs!!.toDouble(), 50.0)
        assertEquals(ideal, after.sectors.sumOf { it.bestMs!! })

        // Sectores de la vuelta recién cerrada (la 2) para el HUD, con delta contra el mejor anterior.
        val last = after.lastLapSectors
        assertEquals(3, last.size)
        assertTrue(last.all { it.done })
        assertEquals(lap2, last.map { it.timeMs })
        assertEquals(0.0, last[0].deltaMs!!.toDouble(), 50.0)
        assertEquals(667.0, last[1].deltaMs!!.toDouble(), 60.0)
        assertEquals(0.0, last[2].deltaMs!!.toDouble(), 50.0)
        assertEquals(lap1[1], last[1].bestMs)
    }

    @Test fun lastLapSectorsOfFirstLapHaveNoDelta() {
        val t = LapTimer(northLine())
        assertTrue(t.state(0).lastLapSectors.isEmpty())
        Oval.drive(t, -50.0, 310.0, 50) { _, _ -> 15.0 }
        val last = t.state(Oval.lastT).lastLapSectors
        assertEquals(3, last.size)
        assertTrue(last.all { it.done && it.deltaMs == null && it.timeMs != null })
    }

    @Test fun initialStateShowsNothing() {
        val t = LapTimer(northLine())
        for (st in listOf(t.state(0), run { Oval.drive(t, -50.0, -20.0, 10) { _, _ -> 15.0 }; t.state(Oval.lastT) })) {
            assertEquals(0, st.lapNumber)
            assertNull(st.currentLapMs); assertNull(st.lastLapMs); assertNull(st.bestLapMs)
            assertNull(st.deltaMs); assertNull(st.idealLapMs)
            assertTrue(st.laps.isEmpty()); assertTrue(st.sectors.isEmpty())
        }
    }

    @Test fun crossingsWithin10sIgnored() {
        // Ida y vuelta por la línea: el segundo cruce hacia delante llega a los 4 s y no cuenta.
        val t = LapTimer(northLine())
        var tNs = 0L
        fun at(n: Double, s: Double) = t.onPosition((s * 1e9).toLong().also { tNs = it }, P2(0.0, n), 10.0, null)
        // Primer cruce interpolado: de −5 m (0 s) a +15 m (1 s) → 0,25 s.
        assertNull(at(-5.0, 0.0)); assertNull(at(15.0, 1.0)); assertNull(at(-5.0, 2.0))
        assertNull(at(5.0, 4.0))
        assertEquals(1, t.state(tNs).lapNumber)
        assertNull(at(-5.0, 11.0))            // hacia atrás: no cuenta
        val lap = at(5.0, 12.0)               // hacia delante a los 11,5 s del primero: cierra la vuelta 1
        assertNotNull(lap)
        assertEquals(11_250L, lap!!.timeMs)
        assertEquals(2, t.state(tNs).lapNumber)
    }
}

/** Óvalo de 300 m: dos rectas de 75 m y dos semicírculos de 75 m; s = 0 en la línea (origen, rumbo norte). */
internal object Oval {
    const val LEN = 300.0
    private const val HALF = 37.5
    private val R = 75.0 / PI
    var lastT = 0L

    /** Posición (este, norte) y rumbo en grados para la distancia [s]. */
    fun at(s: Double): Pair<P2, Double> {
        val x = ((s % LEN) + LEN) % LEN
        return when {
            x < HALF -> P2(0.0, x) to 0.0
            x < HALF + 75 -> { val f = (x - HALF) / R; P2(R - R * cos(f), HALF + R * sin(f)) to Math.toDegrees(f) }
            x < HALF + 150 -> P2(2 * R, HALF - (x - HALF - 75)) to 180.0
            x < HALF + 225 -> { val f = (x - HALF - 150) / R; P2(R + R * cos(f), -HALF - R * sin(f)) to 180 + Math.toDegrees(f) }
            else -> P2(0.0, -HALF + (x - HALF - 225)) to 0.0
        }
    }

    /**
     * Recorre de [fromS] a [toS] (siempre desde t = 0, con el mismo resultado si se repite) y devuelve las vueltas
     * cerradas. [speed] recibe el número de vuelta (1 = la que empieza en s = 0) y la distancia dentro de ella.
     * Con [reverse] se recorre al revés. Sólo se alimenta el tramo que aún no se había alimentado en este [timer].
     */
    fun drive(
        timer: LapTimer, fromS: Double, toS: Double, hz: Int,
        reverse: Boolean = false, offsetE: Double = 0.0, passHeading: Boolean = true,
        noise: () -> Double = { 0.0 }, speed: (Int, Double) -> Double,
    ): List<Lap> {
        val fed = fedT[timer] ?: Long.MIN_VALUE
        val out = ArrayList<Lap>()
        val dtNs = 1_000_000_000L / hz
        var s = fromS
        var tNs = 0L
        while (s <= toS) {
            val lap = floor(s / LEN).toInt() + 1
            val v = speed(lap, s - (lap - 1) * LEN)
            if (tNs > fed) {
                val pathS = if (reverse) -s else s
                val (p, h) = at(pathS)
                val hdg = if (reverse) (h + 180) % 360 else h
                timer.onPosition(tNs, P2(p.e + offsetE + noise(), p.n + noise()), v, if (passHeading) hdg else null)
                    ?.let { out += it }
                fedT[timer] = tNs
            }
            lastT = tNs
            s += v * dtNs / 1e9
            tNs += dtNs
        }
        return out
    }

    private val fedT = java.util.WeakHashMap<LapTimer, Long>()
}
