package com.miradar.app

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.roundToInt

/** Un lado del vuelo (salida o llegada) con sus horarios oficiales. */
data class Tramo(
    val iata: String?,
    val ciudad: String?,
    val programada: Long?,      // UTC en ms
    val real: Long?,            // la mejor hora disponible: pista > revisada > prevista
    val tipoReal: String?,      // "real", "estimada"
    val horaLocalProgramada: String?, // "05:15" en la hora del aeropuerto
    val horaLocalReal: String?,
    val terminal: String?,
    val puerta: String?,
    val pista: String?,
    val cinta: String?,
) {
    /** Minutos de demora (+) o de adelanto (−). */
    val demoraMin: Int? get() = if (programada != null && real != null) ((real - programada) / 60_000.0).roundToInt() else null
}

data class Horario(
    val numero: String,
    val estado: String,
    val aerolinea: String?,
    val salida: Tramo,
    val llegada: Tramo,
)

private val FORMATO_UTC = SimpleDateFormat("yyyy-MM-dd HH:mm'Z'", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }

private fun fechaUtc(o: JSONObject?): Long? = o?.optString("utc")?.takeIf { it.isNotEmpty() }?.let {
    runCatching { synchronized(FORMATO_UTC) { FORMATO_UTC.parse(it)!!.time } }.getOrNull()
}
private fun horaLocal(o: JSONObject?): String? = o?.optString("local")?.takeIf { it.length >= 16 }?.substring(11, 16)
private fun JSONObject.txt(k: String): String? = if (has(k) && !isNull(k)) optString(k).trim().ifEmpty { null } else null

private fun tramo(o: JSONObject?): Tramo {
    val ap = o?.optJSONObject("airport")
    val prog = o?.optJSONObject("scheduledTime")
    val (mejor, tipo) = when {
        o?.optJSONObject("runwayTime") != null -> o.optJSONObject("runwayTime") to "real"
        o?.optJSONObject("revisedTime") != null && o.optJSONObject("predictedTime") == null -> o.optJSONObject("revisedTime") to "estimada"
        o?.optJSONObject("predictedTime") != null -> o.optJSONObject("predictedTime") to "estimada"
        else -> null to null
    }
    return Tramo(
        ap?.txt("iata"), ap?.txt("municipalityName") ?: ap?.txt("shortName"),
        fechaUtc(prog), fechaUtc(mejor), tipo, horaLocal(prog), horaLocal(mejor),
        o?.txt("terminal"), o?.txt("gate"), o?.txt("runway"), o?.txt("baggageBelt"),
    )
}

fun traducirEstado(e: String?): String = when (e) {
    "Expected" -> "Programado"; "EnRoute" -> "En vuelo"; "CheckIn" -> "Check-in abierto"
    "Boarding" -> "Embarcando"; "GateClosed" -> "Puerta cerrada"; "Departed" -> "Despegó"
    "Delayed" -> "Demorado"; "Approaching" -> "Aproximando"; "Arrived" -> "Aterrizó"
    "Canceled" -> "Cancelado"; "Diverted" -> "Desviado"; "CanceledUncertain" -> "Posiblemente cancelado"
    else -> "Sin datos"
}

/** De la lista que devuelve AeroDataBox, elige el vuelo de hoy más cercano a ahora (el que está en el aire). */
fun parsearHorario(json: String, ahoraMs: Long): Horario? {
    val lista = runCatching { JSONArray(json) }.getOrNull() ?: return null
    val vuelos = (0 until lista.length()).mapNotNull { lista.optJSONObject(it) }
    if (vuelos.isEmpty()) return null
    val elegido = vuelos.firstOrNull { it.optString("status") == "EnRoute" || it.optString("status") == "Approaching" }
        ?: vuelos.minByOrNull { v ->
            val sal = fechaUtc(v.optJSONObject("departure")?.optJSONObject("scheduledTime")) ?: Long.MAX_VALUE / 2
            kotlin.math.abs(sal - ahoraMs)
        } ?: return null
    return Horario(
        elegido.optString("number").ifEmpty { elegido.optString("callSign") },
        traducirEstado(elegido.optString("status")),
        elegido.optJSONObject("airline")?.txt("name"),
        tramo(elegido.optJSONObject("departure")),
        tramo(elegido.optJSONObject("arrival")),
    )
}

/**
 * Horarios y demoras de AeroDataBox (plan gratis: 400 unidades por mes, cada consulta gasta 2).
 * Solo se consulta cuando tocás "Ver horario", y la respuesta se guarda 10 minutos.
 */
object Horarios {
    private val memoria = ConcurrentHashMap<String, Pair<Long, Horario?>>()
    @Volatile var unidadesRestantes: Int? = null
        private set
    @Volatile var clave: String = ""

    val disponible: Boolean get() = clave.isNotBlank()

    fun enMemoria(vuelo: String): Horario? =
        memoria[vuelo.uppercase()]?.takeIf { System.currentTimeMillis() - it.first < 10 * 60_000 }?.second

    suspend fun consultar(vuelo: String): Result<Horario?> = withContext(Dispatchers.IO) {
        val v = vuelo.trim().uppercase()
        memoria[v]?.takeIf { System.currentTimeMillis() - it.first < 10 * 60_000 }?.let { return@withContext Result.success(it.second) }
        runCatching {
            val con = URL("https://aerodatabox.p.rapidapi.com/flights/callsign/$v?withAircraftImage=false&withLocation=false")
                .openConnection() as HttpURLConnection
            try {
                con.connectTimeout = 15_000; con.readTimeout = 20_000
                con.setRequestProperty("X-RapidAPI-Key", clave)
                con.setRequestProperty("X-RapidAPI-Host", "aerodatabox.p.rapidapi.com")
                con.getHeaderField("x-ratelimit-api-units-remaining")?.toIntOrNull()?.let { unidadesRestantes = it }
                when (con.responseCode) {
                    200 -> {
                        val h = parsearHorario(con.inputStream.bufferedReader().use { it.readText() }, System.currentTimeMillis())
                        memoria[v] = System.currentTimeMillis() to h
                        h
                    }
                    204, 404 -> { memoria[v] = System.currentTimeMillis() to null; null }
                    429 -> throw ErrorRadar("Se terminaron las consultas de horarios de este mes")
                    401, 403 -> throw ErrorRadar("La clave de AeroDataBox no es válida o falta suscribirse al plan Basic")
                    else -> throw ErrorRadar("AeroDataBox respondió con error ${con.responseCode}")
                }
            } finally { con.disconnect() }
        }
    }
}
