package com.tisma.kart.accel

/**
 * Velocidad para [AccelTimer]: la del INS (integra el acelerómetro: sigue la arrancada sin retraso) con un desvío
 * que la lleva despacio (τ = [tauS]) a la velocidad Doppler del GNSS. Antes de alinear el rumbo (o si el montaje
 * nunca se aprende, p. ej. con mucha vibración) el INS no fusiona la velocidad del GNSS y su integración deriva
 * unos %: sin esto, el 0-100 salía hasta 0,2 s corto. Con el INS ya alineado los dos coinciden y el desvío queda
 * en ~0. El Doppler no tiene marco: sirve antes de alinear. Puro JVM.
 */
class DopplerSpeedCorrection(private val tauS: Double = 0.5) {
    private var offset = 0.0
    private var lastFixNs: Long? = null

    /** Un fix con velocidad: [insSpeedAtFix] es la del INS en el instante del fix (no la última). */
    fun onFix(tNs: Long, insSpeedAtFix: Double, gnssSpeed: Double) {
        // Despacio el INS (con su ZUPT) ya va bien y el Doppler en reposo es ruido sesgado (nunca negativo).
        if (gnssSpeed < MIN_SPEED_MPS) { lastFixNs = null; return }
        val last = lastFixNs
        lastFixNs = tNs
        // Cada fix pesa lo que dura (por tiempo, no por fix: igual a 1 o 10 Hz); tras un corte, como mucho τ (el
        // error entero). El primero sólo marca el tiempo.
        val k = if (last == null) 0.0 else ((tNs - last) / 1e9 / tauS).coerceIn(0.0, 1.0)
        offset += (gnssSpeed - (insSpeedAtFix + offset)) * k
    }

    /**
     * Parado (ZUPT del INS): la velocidad es 0 de verdad y el desvío vuelve a 0. Así el ruido del Doppler en reposo
     * (unas décimas de m/s) no aparece como movimiento y no desarma la medición.
     */
    fun onStationary() {
        offset = 0.0
        lastFixNs = null
    }

    fun speed(insSpeed: Double): Double = (insSpeed + offset).coerceAtLeast(0.0)

    companion object {
        /** Por debajo de esta velocidad GNSS no se corrige. */
        const val MIN_SPEED_MPS = 3.0
    }
}
