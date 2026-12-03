package com.miradar.app

import org.json.JSONObject
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** Un avión tal como lo devuelve adsb.lol (formato ADSBExchange v2). */
data class Avion(
    val hex: String,
    val vuelo: String?,        // número de vuelo / callsign, ej. "ARG1405"
    val matricula: String?,    // ej. "LV-KHU"
    val tipo: String?,         // código ICAO del modelo, ej. "A320"
    val descripcion: String?,  // ej. "AIRBUS A-320"
    val operador: String?,
    val lat: Double,
    val lon: Double,
    val altitudPies: Int?,     // null si no informa
    val enTierra: Boolean,
    val velocidadNudos: Double?,
    val rumbo: Double?,        // grados, 0 = norte, sentido horario
    val ascensoPiesMin: Int?,
    val squawk: String?,
    val militar: Boolean,
    val altitudGpsPies: Int? = null,
    val velVerdaderaNudos: Double? = null, // TAS
    val velIndicadaNudos: Double? = null,  // IAS
    val mach: Double? = null,
    val vientoDesde: Int? = null,          // grados de donde viene el viento
    val vientoNudos: Double? = null,
    val temperaturaC: Int? = null,         // temperatura exterior (OAT)
    val segundosDesdePos: Double? = null,  // qué tan fresca es la posición
    val categoria: String? = null,         // A1 = liviano, A3 = mediano, A5 = pesado, A7 = helicóptero
) {
    /** Avioneta o similar: se dibuja con otra silueta. */
    val esLiviano: Boolean get() = categoria == "A1" || categoria == "B1" ||
        (tipo?.uppercase() in setOf("C152", "C172", "C182", "C206", "C208", "C210", "PA28", "PA32", "PA34", "P28A", "BE58", "PC12", "SR22", "TB20", "AMX", "PUCA", "IA58", "IA63"))

    val altitudGpsMetros: Int? get() = altitudGpsPies?.let { (it * 0.3048).roundToInt() }
    val velVerdaderaKmh: Int? get() = velVerdaderaNudos?.let { (it * 1.852).roundToInt() }
    val velIndicadaKmh: Int? get() = velIndicadaNudos?.let { (it * 1.852).roundToInt() }
    val vientoKmh: Int? get() = vientoNudos?.let { (it * 1.852).roundToInt() }
    val pais: String? get() = paisPorMatricula(matricula)
    val altitudMetros: Int? get() = altitudPies?.let { (it * 0.3048).roundToInt() }
    val velocidadKmh: Int? get() = velocidadNudos?.let { (it * 1.852).roundToInt() }
    val ascensoMs: Double? get() = ascensoPiesMin?.let { it * 0.3048 / 60.0 }
    val titulo: String get() = vuelo ?: matricula ?: hex.uppercase()
}

data class Consulta(val aviones: List<Avion>, val consultasRestantes: Int?)

object ParserAdsb {
    fun parsear(json: String): List<Avion> {
        val raiz = JSONObject(json)
        // adsb.lol usa "ac" y adsb.fi usa "aircraft"
        val lista = raiz.optJSONArray("ac") ?: raiz.optJSONArray("aircraft") ?: return emptyList()
        val salida = ArrayList<Avion>(lista.length())
        for (i in 0 until lista.length()) {
            val a = lista.optJSONObject(i) ?: continue
            if (!a.has("lat") || !a.has("lon")) continue // sin posición no se dibuja
            val altRaw = a.opt("alt_baro")
            val enTierra = altRaw is String && altRaw.equals("ground", ignoreCase = true)
            val alt = when {
                enTierra -> 0
                altRaw is Number -> altRaw.toInt()
                a.opt("alt_geom") is Number -> a.getInt("alt_geom")
                else -> null
            }
            salida += Avion(
                hex = a.optString("hex"),
                vuelo = a.texto("flight"),
                matricula = a.texto("r"),
                tipo = a.texto("t"),
                descripcion = a.texto("desc"),
                operador = a.texto("ownOp"),
                lat = a.getDouble("lat"),
                lon = a.getDouble("lon"),
                altitudPies = alt,
                enTierra = enTierra,
                velocidadNudos = a.numero("gs"),
                rumbo = a.numero("track") ?: a.numero("true_heading"),
                ascensoPiesMin = (a.numero("baro_rate") ?: a.numero("geom_rate"))?.roundToInt(),
                squawk = a.texto("squawk"),
                militar = (a.optInt("dbFlags", 0) and 1) == 1,
                altitudGpsPies = a.numero("alt_geom")?.roundToInt(),
                velVerdaderaNudos = a.numero("tas"),
                velIndicadaNudos = a.numero("ias"),
                mach = a.numero("mach"),
                vientoDesde = a.numero("wd")?.roundToInt(),
                vientoNudos = a.numero("ws"),
                temperaturaC = a.numero("oat")?.roundToInt(),
                segundosDesdePos = a.numero("seen_pos"),
                categoria = a.texto("category"),
            )
        }
        return salida
    }

    private fun JSONObject.texto(k: String): String? =
        if (has(k) && !isNull(k)) optString(k).trim().ifEmpty { null } else null

    private fun JSONObject.numero(k: String): Double? =
        (opt(k) as? Number)?.toDouble()
}

/** Junta dos listas sin repetir aviones: si está en las dos, se queda con la posición más nueva. */
fun juntarAviones(a: List<Avion>, b: List<Avion>): List<Avion> {
    val porHex = LinkedHashMap<String, Avion>()
    for (av in a + b) {
        val previo = porHex[av.hex]
        if (previo == null || (av.segundosDesdePos ?: 99.0) < (previo.segundosDesdePos ?: 99.0)) porHex[av.hex] = av
    }
    return porHex.values.toList()
}

/** Distancia en km entre dos puntos (fórmula de haversine). */
fun distanciaKm(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
    val r = 6371.0
    val dLat = Math.toRadians(lat2 - lat1)
    val dLon = Math.toRadians(lon2 - lon1)
    val h = sin(dLat / 2) * sin(dLat / 2) +
        cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2) * sin(dLon / 2)
    return 2 * r * atan2(sqrt(h), sqrt(1 - h))
}

/** Color según la altura, como en los radares: bajo = naranja, alto = violeta. */
fun colorPorAltura(a: Avion): Int = when {
    a.militar -> 0xFF2E7D32.toInt()
    a.enTierra -> 0xFF9E9E9E.toInt()
    a.altitudPies == null -> 0xFF607D8B.toInt()
    a.altitudPies < 5_000 -> 0xFFFF6F00.toInt()
    a.altitudPies < 15_000 -> 0xFFFBC02D.toInt()
    a.altitudPies < 30_000 -> 0xFF1E88E5.toInt()
    else -> 0xFF8E24AA.toInt()
}

/**
 * osmdroid (Marker plano) dibuja el ícono girado -rotation grados en pantalla,
 * así que para que la nariz apunte al rumbo (horario desde el norte) va con signo invertido.
 */
fun rotacionMarcador(rumbo: Double?): Float = rumbo?.let { -it.toFloat() } ?: 0f

/** País según el prefijo de la matrícula (ej. "CC-AZV" → Chile). */
private val PREFIJOS = mapOf(
    "LV" to "Argentina", "LQ" to "Argentina", "CC" to "Chile", "CX" to "Uruguay",
    "ZP" to "Paraguay", "CP" to "Bolivia", "OB" to "Perú", "HC" to "Ecuador",
    "HK" to "Colombia", "YV" to "Venezuela", "PR" to "Brasil", "PP" to "Brasil",
    "PT" to "Brasil", "PS" to "Brasil", "PU" to "Brasil", "XA" to "México",
    "XB" to "México", "XC" to "México", "HP" to "Panamá", "TI" to "Costa Rica",
    "TG" to "Guatemala", "HI" to "Rep. Dominicana", "CU" to "Cuba", "C" to "Canadá",
    "CF" to "Canadá", "EC" to "España", "CS" to "Portugal", "F" to "Francia",
    "D" to "Alemania", "G" to "Reino Unido", "I" to "Italia", "PH" to "Países Bajos",
    "EI" to "Irlanda", "OO" to "Bélgica", "HB" to "Suiza", "OE" to "Austria",
    "LX" to "Luxemburgo", "9H" to "Malta", "SE" to "Suecia", "LN" to "Noruega",
    "OY" to "Dinamarca", "OH" to "Finlandia", "SP" to "Polonia", "TC" to "Turquía",
    "A6" to "Emiratos Árabes", "A7" to "Qatar", "4X" to "Israel", "ZS" to "Sudáfrica",
    "ET" to "Etiopía", "VH" to "Australia", "ZK" to "Nueva Zelanda", "JA" to "Japón",
    "B" to "China", "HL" to "Corea del Sur", "9V" to "Singapur", "RA" to "Rusia",
)

fun paisPorMatricula(mat: String?): String? {
    val m = mat?.trim()?.uppercase() ?: return null
    if (m.startsWith("N") && m.length > 1 && m[1].isDigit()) return "Estados Unidos"
    val pref = m.substringBefore('-', missingDelimiterValue = "")
    if (pref.isEmpty()) return null
    return PREFIJOS[pref]
}
