package com.tisma.scanner.ins

import kotlin.math.abs

/**
 * Estima cómo está montado el teléfono en el vehículo, en el marco del teléfono:
 * arriba (media de la aceleración en reposo) y adelante (primer empuje recto desde parado).
 * El signo de adelante se corrige luego con la velocidad GNSS ([onGnssForwardCheck]).
 */
class VehicleMount {
    var isReady = false
        private set

    private var restSum = Vec3.ZERO
    private var restTime = 0.0
    private var up = Vec3.ZERO
    private var forward = Vec3.ZERO
    private var pushSum = Vec3.ZERO
    private var pushTime = 0.0
    /** Aceleración horizontal y giro sobre arriba filtrados (τ = [SMOOTH_S]): la vibración del motor no corta el empuje. */
    private var smoothHorizontal = Vec3.ZERO
    private var smoothYawRate = 0.0

    /** Arriba, unitario, marco del teléfono. Válido tras ≥ 0,5 s en reposo. */
    val upBody: Vec3 get() = up

    /** Adelante, unitario, marco del teléfono. Válido cuando [isReady]. */
    val forwardBody: Vec3 get() = forward

    /** Izquierda = arriba × adelante. */
    val leftBody: Vec3 get() = up cross forward

    /**
     * @param upEstimate arriba según el filtro de actitud (marco del teléfono) mientras está
     *   parado; si se da, se promedia en vez del acelerómetro (cuyo sesgo inclinaría arriba).
     */
    fun onSample(accelBody: Vec3, gyroBody: Vec3, stationary: Boolean, dt: Double, upEstimate: Vec3? = null) {
        if (isReady) return
        if (stationary) {
            restSum = restSum + (upEstimate ?: accelBody)
            restTime += dt
            if (restTime >= MIN_REST_S) up = restSum.normalized()
            resetPush(); smoothHorizontal = Vec3.ZERO; smoothYawRate = 0.0
            return
        }
        if (restTime < MIN_REST_S) { resetPush(); return }
        val horizontal = accelBody - up * (accelBody dot up)
        val k = (dt / SMOOTH_S).coerceAtMost(1.0)
        smoothHorizontal = smoothHorizontal + (horizontal - smoothHorizontal) * k
        smoothYawRate += ((gyroBody dot up) - smoothYawRate) * k
        val turning = abs(smoothYawRate) >= MAX_YAW_RATE
        if (smoothHorizontal.norm() > MIN_PUSH_ACCEL && !turning) {
            pushSum = pushSum + horizontal
            pushTime += dt
            if (pushTime >= MIN_PUSH_S) {
                forward = pushSum.normalized()
                isReady = true
            }
        } else {
            resetPush()
        }
    }

    /**
     * Ya listo: arriba sigue despacio (τ = `tauS`) a la gravedad del filtro de actitud (marco del
     * teléfono). Al nivelar en reposo el filtro aún no conoce el sesgo del acelerómetro y arriba
     * queda inclinado ~sesgo/g; cuando el Kalman lo estima, la actitud se corrige y arriba la sigue.
     * Adelante se re-ortogonaliza.
     */
    fun refineUp(upEstimate: Vec3, dt: Double, tauS: Double = UP_REFINE_S) {
        if (!isReady) return
        up = (up + (upEstimate - up) * (dt / tauS).coerceAtMost(1.0)).normalized()
        forward = (forward - up * (forward dot up)).normalized()
    }

    /** Si el INS dice que va hacia atrás mientras el GNSS dice que corre, invierte adelante/izquierda. */
    fun onGnssForwardCheck(forwardSpeedIns: Double, gnssSpeed: Double) {
        if (isReady && gnssSpeed > 3.0 && forwardSpeedIns < -1.0) forward = -forward
    }

    /** Olvida el montaje (nueva sesión): se vuelve a aprender desde el próximo reposo. */
    fun reset() {
        isReady = false
        restSum = Vec3.ZERO; restTime = 0.0
        up = Vec3.ZERO; forward = Vec3.ZERO
        resetPush(); smoothHorizontal = Vec3.ZERO; smoothYawRate = 0.0
    }

    private fun resetPush() { pushSum = Vec3.ZERO; pushTime = 0.0 }

    private companion object {
        const val MIN_REST_S = 0.5
        const val MIN_PUSH_S = 0.5
        const val MIN_PUSH_ACCEL = 1.5
        const val MAX_YAW_RATE = 0.1
        const val SMOOTH_S = 0.1
        /** Más lento que una cuesta corta, más rápido que la convergencia del sesgo (~1 min). */
        const val UP_REFINE_S = 10.0
    }
}
