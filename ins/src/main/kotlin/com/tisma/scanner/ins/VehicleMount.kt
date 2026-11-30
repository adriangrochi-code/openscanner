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

    /** Arriba, unitario, marco del teléfono. Válido tras ≥ 0,5 s en reposo. */
    val upBody: Vec3 get() = up

    /** Adelante, unitario, marco del teléfono. Válido cuando [isReady]. */
    val forwardBody: Vec3 get() = forward

    /** Izquierda = arriba × adelante. */
    val leftBody: Vec3 get() = up cross forward

    fun onSample(accelBody: Vec3, gyroBody: Vec3, stationary: Boolean, dt: Double) {
        if (isReady) return
        if (stationary) {
            restSum = restSum + accelBody
            restTime += dt
            if (restTime >= MIN_REST_S) up = restSum.normalized()
            resetPush()
            return
        }
        if (restTime < MIN_REST_S) { resetPush(); return }
        val horizontal = accelBody - up * (accelBody dot up)
        val turning = abs(gyroBody dot up) >= MAX_YAW_RATE
        if (horizontal.norm() > MIN_PUSH_ACCEL && !turning) {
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

    /** Si el INS dice que va hacia atrás mientras el GNSS dice que corre, invierte adelante/izquierda. */
    fun onGnssForwardCheck(forwardSpeedIns: Double, gnssSpeed: Double) {
        if (isReady && gnssSpeed > 3.0 && forwardSpeedIns < -1.0) forward = -forward
    }

    private fun resetPush() { pushSum = Vec3.ZERO; pushTime = 0.0 }

    private companion object {
        const val MIN_REST_S = 0.5
        const val MIN_PUSH_S = 0.5
        const val MIN_PUSH_ACCEL = 1.5
        const val MAX_YAW_RATE = 0.1
    }
}
