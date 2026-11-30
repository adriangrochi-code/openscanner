package com.tisma.scanner.ins

/**
 * Ajustes del INS para ir montado en un vehículo (kart) en vez de en la mano.
 * Con `StrapdownIns(vehicle = null)` el comportamiento es el del escáner de mano.
 *
 * Arranque: el vehículo debe estar quieto ~1,1 s tras crear el INS o llamar a
 * [StrapdownIns.reset]: 0,5 s para nivelar (hasta entonces [StrapdownIns.latest] es null) y
 * luego 0,5 s de reposo detectado para "arriba" del montaje; "adelante" sale del primer empuje
 * recto. El rumbo no existe hasta el primer fix GNSS rápido en recta ([gnssHeadingMinSpeed]):
 * antes, la posición y la velocidad horizontal del GNSS no se usan.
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
    /** Restricción no holonómica: velocidad lateral ≈ 0 con esta sigma (m/s); infinita = no se aplica. */
    val lateralSigma: Double = 0.5,
    /** Restricción no holonómica: velocidad vertical ≈ 0 con esta sigma (m/s); infinita = no se aplica. */
    val verticalSigma: Double = 0.3,
    /** Rumbo desde el GNSS (sin brújula es lo único que lo fija). */
    val gnssHeading: Boolean = true,
    /** Velocidad mínima (m/s) para fiarse del rumbo GNSS. */
    val gnssHeadingMinSpeed: Double = 5.0,
    /**
     * Constante de tiempo (s) de la corrección continua del rumbo con el GNSS, ya alineado. Lenta
     * frente a una curva (unos segundos) para promediar ruido y derrape; rápida frente a la deriva
     * del giróscopo (~0,3 °/min). Por tiempo, no por fix: igual a 1, 5 o 10 Hz.
     */
    val gnssHeadingTauS: Double = 7.0,
)
