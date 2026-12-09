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
    val estimado: Boolean = false,         // posición calculada (no recibida recién)
) {
    /** Avioneta o similar: se dibuja con otra silueta. */
    val esLiviano: Boolean get() = categoria == "A1" || categoria == "B1" ||
        (tipo?.uppercase() in setOf("C152", "C172", "C182", "C206", "C208", "C210", "PA28", "PA32", "PA34", "P28A", "BE58", "PC12", "SR22", "TB20", "AMX", "PUCA", "IA58", "IA63"))

    val altitudGpsMetros: Int? get() = altitudGpsPies?.let { (it * 0.3048).roundToInt() }
    val velVerdaderaKmh: Int? get() = velVerdaderaNudos?.let { (it * 1.852).roundToInt() }
    val velIndicadaKmh: Int? get() = velIndicadaNudos?.let { (it * 1.852).roundToInt() }
    val vientoKmh: Int? get() = vientoNudos?.let { (it * 1.852).roundToInt() }
    val pais: String? get() = paisPorMatricula(matricula) ?: paisPorHex(hex)
    val altitudMetros: Int? get() = altitudPies?.let { (it * 0.3048).roundToInt() }
    val velocidadKmh: Int? get() = velocidadNudos?.let { (it * 1.852).roundToInt() }
    val ascensoMs: Double? get() = ascensoPiesMin?.let { it * 0.3048 / 60.0 }
    val titulo: String get() = vuelo ?: matricula ?: hex.uppercase()
    /** Emergencia declarada con el transpondedor (7700, 7600, 7500), o null. */
    val emergencia: String? get() = emergenciaDe(squawk)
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

/**
 * Junta listas sin repetir aviones. Si un avión está en varias, usa la posición más nueva
 * y completa los datos que le falten (matrícula, modelo, etc.) con los de la otra fuente.
 */
fun juntarAviones(vararg listas: List<Avion>): List<Avion> {
    val porHex = LinkedHashMap<String, Avion>()
    for (av in listas.flatMap { it }) {
        val previo = porHex[av.hex]
        porHex[av.hex] = if (previo == null) av else {
            val (nuevo, viejo) = if ((av.segundosDesdePos ?: 99.0) < (previo.segundosDesdePos ?: 99.0)) av to previo else previo to av
            nuevo.completarCon(viejo)
        }
    }
    return porHex.values.toList()
}

private fun Avion.completarCon(o: Avion) = copy(
    vuelo = vuelo ?: o.vuelo, matricula = matricula ?: o.matricula, tipo = tipo ?: o.tipo,
    descripcion = descripcion ?: o.descripcion, operador = operador ?: o.operador,
    altitudPies = altitudPies ?: o.altitudPies, velocidadNudos = velocidadNudos ?: o.velocidadNudos,
    rumbo = rumbo ?: o.rumbo, ascensoPiesMin = ascensoPiesMin ?: o.ascensoPiesMin, squawk = squawk ?: o.squawk,
    militar = militar || o.militar, altitudGpsPies = altitudGpsPies ?: o.altitudGpsPies,
    velVerdaderaNudos = velVerdaderaNudos ?: o.velVerdaderaNudos, velIndicadaNudos = velIndicadaNudos ?: o.velIndicadaNudos,
    mach = mach ?: o.mach, vientoDesde = vientoDesde ?: o.vientoDesde, vientoNudos = vientoNudos ?: o.vientoNudos,
    temperaturaC = temperaturaC ?: o.temperaturaC, categoria = categoria ?: o.categoria,
)

/** Mueve el avión según su rumbo y velocidad (posición estimada), como hacen los radares. */
fun Avion.estimarDespuesDe(segundos: Double, marcar: Boolean = true): Avion {
    val v = velocidadNudos ?: return this
    val r = rumbo ?: return this
    if (enTierra || segundos <= 0) return this
    val km = v * 1.852 * segundos / 3600.0
    val dLat = km * cos(Math.toRadians(r)) / 111.32
    val dLon = km * sin(Math.toRadians(r)) / (111.32 * cos(Math.toRadians(lat)))
    return copy(lat = lat + dLat, lon = lon + dLon, segundosDesdePos = (segundosDesdePos ?: 0.0) + segundos, estimado = estimado || marcar)
}

/** Lee la respuesta de OpenSky (/states/all), que viene en listas en vez de objetos. */
object ParserOpenSky {
    fun parsear(json: String): List<Avion> {
        val raiz = JSONObject(json)
        val ahora = raiz.optDouble("time", 0.0)
        val estados = raiz.optJSONArray("states") ?: return emptyList()
        val salida = ArrayList<Avion>()
        for (i in 0 until estados.length()) {
            val e = estados.optJSONArray(i) ?: continue
            if (e.isNull(5) || e.isNull(6)) continue
            val tierra = e.optBoolean(8, false)
            fun num(k: Int): Double? = if (e.isNull(k)) null else e.optDouble(k).takeIf { !it.isNaN() }
            val altM = num(7) ?: num(13)
            val cat = if (e.length() > 17 && !e.isNull(17)) e.optInt(17, 0) else 0
            salida += Avion(
                hex = e.optString(0).lowercase(),
                vuelo = if (e.isNull(1)) null else e.optString(1).trim().ifEmpty { null },
                matricula = null, tipo = null, descripcion = null, operador = null,
                lat = e.getDouble(6), lon = e.getDouble(5),
                altitudPies = if (tierra) 0 else altM?.let { (it / 0.3048).roundToInt() },
                enTierra = tierra,
                velocidadNudos = num(9)?.let { it * 1.943844 },
                rumbo = num(10),
                ascensoPiesMin = num(11)?.let { (it * 196.85).roundToInt() },
                squawk = if (e.isNull(14)) null else e.optString(14).ifEmpty { null },
                militar = false,
                altitudGpsPies = num(13)?.let { (it / 0.3048).roundToInt() },
                segundosDesdePos = num(3)?.let { if (ahora > 0) ahora - it else null },
                categoria = when (cat) { 2 -> "A1"; 3 -> "A2"; 4 -> "A3"; 6 -> "A5"; 8 -> "A7"; else -> null },
            )
        }
        return salida
    }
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

/**
 * País según el código OACI de 24 bits (cada país tiene un rango asignado por la OACI).
 * Sirve cuando el avión no informa matrícula. Ej.: E80608 → Chile.
 */
private val RANGOS_OACI = listOf(
    // Sudamérica y América
    0xE00000 to 0xE3FFFF to "Argentina", 0xE40000 to 0xE7FFFF to "Brasil", 0xE80000 to 0xE80FFF to "Chile",
    0xE84000 to 0xE84FFF to "Ecuador", 0xE88000 to 0xE88FFF to "Paraguay", 0xE8C000 to 0xE8CFFF to "Perú",
    0xE90000 to 0xE90FFF to "Uruguay", 0xE94000 to 0xE94FFF to "Bolivia", 0x0D8000 to 0x0DFFFF to "Venezuela",
    0x0AC000 to 0x0ACFFF to "Colombia", 0x0D0000 to 0x0D7FFF to "México", 0x0C2000 to 0x0C2FFF to "Panamá",
    0x0B0000 to 0x0B0FFF to "Cuba", 0xA00000 to 0xAFFFFF to "Estados Unidos", 0xC00000 to 0xC3FFFF to "Canadá",
    // Europa
    0x380000 to 0x3BFFFF to "Francia", 0x3C0000 to 0x3FFFFF to "Alemania", 0x400000 to 0x43FFFF to "Reino Unido",
    0x300000 to 0x33FFFF to "Italia", 0x340000 to 0x37FFFF to "España", 0x480000 to 0x487FFF to "Países Bajos",
    0x448000 to 0x44FFFF to "Bélgica", 0x4B0000 to 0x4B7FFF to "Suiza", 0x440000 to 0x447FFF to "Austria",
    0x4A8000 to 0x4AFFFF to "Suecia", 0x478000 to 0x47FFFF to "Noruega", 0x458000 to 0x45FFFF to "Dinamarca",
    0x460000 to 0x467FFF to "Finlandia", 0x488000 to 0x48FFFF to "Polonia", 0x490000 to 0x497FFF to "Portugal",
    0x4CA000 to 0x4CAFFF to "Irlanda", 0x4B8000 to 0x4BFFFF to "Turquía", 0x468000 to 0x46FFFF to "Grecia",
    0x4D0000 to 0x4D03FF to "Luxemburgo", 0x4D2000 to 0x4D23FF to "Malta", 0x100000 to 0x1FFFFF to "Rusia",
    0x508000 to 0x50FFFF to "Ucrania",
    // Resto del mundo
    0x7C0000 to 0x7FFFFF to "Australia", 0xC80000 to 0xC87FFF to "Nueva Zelanda", 0x780000 to 0x7BFFFF to "China",
    0x840000 to 0x87FFFF to "Japón", 0x718000 to 0x71FFFF to "Corea del Sur", 0x896000 to 0x896FFF to "Emiratos Árabes",
    0x06A000 to 0x06A3FF to "Qatar", 0x738000 to 0x73FFFF to "Israel", 0x008000 to 0x00FFFF to "Sudáfrica",
    0x040000 to 0x040FFF to "Etiopía", 0x768000 to 0x76FFFF to "Singapur", 0x800000 to 0x83FFFF to "India",
    0x710000 to 0x717FFF to "Arabia Saudita",
)

fun paisPorHex(hex: String?): String? {
    val n = hex?.trim()?.removePrefix("~")?.toIntOrNull(16) ?: return null
    return RANGOS_OACI.firstOrNull { (rango, _) -> n in rango.first..rango.second }?.second
}

/**
 * Que no se pierda el avión que seguís: si no vino en la consulta, se usa lo que se encontró
 * buscándolo por código; y si ninguna antena lo ve, se lo sigue moviendo estimado hasta 10 minutos.
 */
fun conservarSeguidos(
    nuevos: List<Avion>,
    anteriores: List<Avion>,
    seguidos: Set<String>,
    encontrados: List<Avion>,
    segundosDesdeAnterior: Double,
): List<Avion> {
    val hay = nuevos.mapTo(HashSet()) { it.hex }
    val extra = ArrayList<Avion>()
    for (hex in seguidos) {
        if (hex in hay) continue
        val porCodigo = encontrados.firstOrNull { it.hex == hex }
        if (porCodigo != null) { extra += porCodigo; continue }
        val viejo = anteriores.firstOrNull { it.hex == hex } ?: continue
        val edad = (viejo.segundosDesdePos ?: 0.0) + segundosDesdeAnterior
        if (edad <= 600) extra += viejo.estimarDespuesDe(segundosDesdeAnterior)
    }
    return nuevos + extra
}
