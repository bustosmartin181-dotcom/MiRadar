package com.miradar.app

/*
 * Emergencias y militares (idea tomada de God's Eye View).
 * Los aviones avisan una emergencia con el código "squawk" del transpondedor.
 * Este archivo no usa nada de Android, así se puede probar con tests comunes.
 */

/** Qué significa un squawk de emergencia (o null si es normal). */
fun emergenciaDe(squawk: String?): String? = when (squawk?.trim()) {
    "7700" -> "Emergencia general"
    "7600" -> "Falla de radio"
    "7500" -> "Secuestro / interferencia ilícita"
    else -> null
}

/** Códigos que se buscan en la lista mundial. */
val SQUAWKS_EMERGENCIA = listOf("7700", "7600", "7500")

const val ROJO_EMERGENCIA = 0xFFFF1744.toInt()
const val VERDE_MILITAR = 0xFF9CCC65.toInt()

/** Color del avión en el mapa: emergencia en rojo, militar en verde, el resto amarillo. */
fun colorEnMapa(squawk: String?, militar: Boolean, elegido: Boolean, normal: Int, rojoElegido: Int): Int = when {
    emergenciaDe(squawk) != null -> ROJO_EMERGENCIA
    elegido -> rojoElegido
    militar -> VERDE_MILITAR
    else -> normal
}

/** Ordena primero las emergencias más graves y después por cercanía. */
fun ordenarEmergencias(lista: List<Avion>, lat: Double, lon: Double): List<Avion> =
    lista.filter { emergenciaDe(it.squawk) != null }
        .distinctBy { it.hex }
        .sortedWith(compareBy({ SQUAWKS_EMERGENCIA.indexOf(it.squawk) }, { distanciaKm(lat, lon, it.lat, it.lon) }))

/** Militares en vuelo, los más cercanos primero. */
fun ordenarMilitares(lista: List<Avion>, lat: Double, lon: Double, max: Int = 150): List<Avion> =
    lista.filter { it.militar && !it.enTierra }
        .distinctBy { it.hex }
        .sortedBy { distanciaKm(lat, lon, it.lat, it.lon) }
        .take(max)
