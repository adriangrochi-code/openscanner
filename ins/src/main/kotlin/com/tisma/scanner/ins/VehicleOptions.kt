package com.tisma.scanner.ins

/**
 * Ajustes del INS para ir montado en un vehículo (kart) en vez de en la mano.
 * Con `StrapdownIns(vehicle = null)` el comportamiento es el del escáner de mano.
 */
data class VehicleOptions(
    /** Tope de velocidad del filtro (m/s): 60 m/s = 216 km/h. */
    val maxSpeed: Double = 60.0,
    /** Usar la brújula (en un kart hay motor, imanes y chasis: por defecto no). */
    val useMagnetometer: Boolean = false,
    /** Por encima de esta velocidad (m/s) no hay ZUPT, aunque el sensor parezca quieto. */
    val zuptMaxSpeed: Double = 1.0,
    /** m/s que se suman a la incertidumbre de la velocidad tras un hueco de sensores. */
    val gapSpeedStd: Double = 2.0,
    /** Restricción lateral (m/s), se usa en la Task 4. */
    val lateralSigma: Double = 0.5,
    /** Restricción vertical (m/s), se usa en la Task 4. */
    val verticalSigma: Double = 0.3,
    /** Rumbo desde el GNSS (Task 5). */
    val gnssHeading: Boolean = true,
    /** Velocidad mínima (m/s) para fiarse del rumbo GNSS (Task 5). */
    val gnssHeadingMinSpeed: Double = 5.0,
    /**
     * Constante de tiempo (s) de la corrección continua del rumbo con el GNSS, ya alineado. Lenta
     * frente a una curva (unos segundos) para promediar ruido y derrape; rápida frente a la deriva
     * del giróscopo (~0,3 °/min). Por tiempo, no por fix: igual a 1, 5 o 10 Hz.
     */
    val gnssHeadingTauS: Double = 7.0,
)
