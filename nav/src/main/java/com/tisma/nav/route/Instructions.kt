package com.tisma.nav.route

import java.util.Locale
import kotlin.math.roundToInt

/** Indicaciones en español rioplatense (voseo) a partir de las maniobras de OSRM. */
object Instructions {
    /** «Llegaste» sólo a esta distancia o menos del destino; antes, «Llegás». */
    const val ARRIVED_M = 20.0

    fun text(step: Step, distToStepM: Double = 0.0): String {
        val name = step.name.trim()
        val dir = direction(step.modifier)
        return when (step.maneuverType) {
            "arrive" -> if (distToStepM <= ARRIVED_M) "Llegaste a destino" else "Llegás a destino"
            "depart" -> if (name.isEmpty()) "Salí" else "Salí por $name"
            "roundabout", "rotary" -> {
                val exit = step.exit
                val base = if (exit != null && exit > 0) "En la rotonda, tomá la $exit.ª salida" else "Entrá a la rotonda"
                if (name.isEmpty()) base else "$base hacia $name"
            }
            "exit roundabout", "exit rotary" -> on("Salí de la rotonda", name)
            "merge" -> on(if (dir != null) "Incorporate $dir" else "Incorporate", name)
            "on ramp" -> on(if (dir != null) "Tomá la rampa $dir" else "Tomá la rampa", name)
            "off ramp" -> on(if (dir != null) "Tomá la salida $dir" else "Tomá la salida", name)
            "fork" -> on(if (dir != null) "En la bifurcación, mantenete $dir" else "En la bifurcación, seguí", name)
            "end of road" -> on(if (dir != null) "Al final de la calle, girá $dir" else "Al final de la calle, girá", name)
            "new name" -> if (name.isEmpty()) "Seguí derecho" else "Seguí por $name"
            "continue", "notification" ->
                if (step.modifier != "uturn" && (dir == null || step.modifier == "straight")) follow(name) else on(turn(step.modifier), name)
            else -> if (step.modifier != "uturn" && (step.modifier == null || step.modifier == "straight")) follow(name) else on(turn(step.modifier), name)
        }
    }

    /** «300 m», «40 m», «1,2 km», «12 km». */
    fun distance(m: Double): String = when {
        m < 100 -> "${((m / 10).roundToInt() * 10).coerceAtLeast(0)} m"
        m < 1000 -> "${(m / 50).roundToInt() * 50} m"
        m < 10_000 -> String.format(Locale.ROOT, "%.1f km", m / 1000).replace('.', ',')
        else -> "${(m / 1000).roundToInt()} km"
    }

    private fun follow(name: String) = if (name.isEmpty()) "Seguí derecho" else "Seguí derecho por $name"

    private fun on(base: String, name: String) = if (name.isEmpty()) base else "$base en $name"

    private fun turn(modifier: String?): String = when (modifier) {
        "uturn" -> "Pegá la vuelta en U"
        "sharp right" -> "Girá cerrado a la derecha"
        "sharp left" -> "Girá cerrado a la izquierda"
        "slight right" -> "Girá levemente a la derecha"
        "slight left" -> "Girá levemente a la izquierda"
        "left" -> "Girá a la izquierda"
        else -> "Girá a la derecha"
    }

    private fun direction(modifier: String?): String? = when (modifier) {
        "right", "slight right", "sharp right" -> "a la derecha"
        "left", "slight left", "sharp left" -> "a la izquierda"
        "straight" -> null
        else -> null
    }
}
