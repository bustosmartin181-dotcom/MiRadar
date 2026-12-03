package com.miradar.app

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.roundToInt

data class Aeropuerto(
    val iata: String?,
    val icao: String?,
    val ciudad: String?,
    val nombre: String?,
    val lat: Double,
    val lon: Double,
    val pais: String?,
) {
    val codigo: String get() = iata ?: icao ?: "?"
    val corto: String get() = ciudad ?: nombre ?: codigo
}

/** Ruta de un vuelo: el primer aeropuerto es el origen y el último el destino. */
data class Ruta(val vuelo: String, val aeropuertos: List<Aeropuerto>) {
    val origen: Aeropuerto get() = aeropuertos.first()
    val destino: Aeropuerto get() = aeropuertos.last()
    /** "SCL-PMC", como el cartelito de los radares. */
    val codigos: String get() = aeropuertos.joinToString("-") { it.codigo }
    val texto: String get() = aeropuertos.joinToString(" → ") { "${it.corto} (${it.codigo})" }
}

/** Cuánto lleva recorrido, cuánto le falta y en cuánto llega (aprox., en línea recta). */
data class Progreso(val recorridoKm: Int, val faltaKm: Int, val minutosParaLlegar: Int?) {
    val fraccion: Float get() = if (recorridoKm + faltaKm == 0) 0f else recorridoKm.toFloat() / (recorridoKm + faltaKm)
}

fun progreso(ruta: Ruta, a: Avion): Progreso {
    val rec = distanciaKm(ruta.origen.lat, ruta.origen.lon, a.lat, a.lon)
    val falta = distanciaKm(a.lat, a.lon, ruta.destino.lat, ruta.destino.lon)
    val min = a.velocidadKmh?.takeIf { it > 100 }?.let { (falta / it * 60).roundToInt() }
    return Progreso(rec.roundToInt(), falta.roundToInt(), min)
}

fun parsearRutas(json: String): List<Ruta> {
    val lista = JSONArray(json)
    val salida = ArrayList<Ruta>()
    for (i in 0 until lista.length()) {
        val r = lista.optJSONObject(i) ?: continue
        if (!r.optBoolean("plausible", false)) continue // ruta dudosa: mejor no mostrarla
        val aps = r.optJSONArray("_airports") ?: continue
        val lista2 = (0 until aps.length()).mapNotNull { j ->
            val a = aps.optJSONObject(j) ?: return@mapNotNull null
            if (!a.has("lat") || !a.has("lon")) return@mapNotNull null
            Aeropuerto(
                a.txt("iata"), a.txt("icao"), a.txt("location"), a.txt("name"),
                a.getDouble("lat"), a.getDouble("lon"), a.txt("countryiso2"),
            )
        }
        if (lista2.size >= 2) salida += Ruta(r.optString("callsign").trim(), lista2)
    }
    return salida
}

private fun JSONObject.txt(k: String): String? =
    if (has(k) && !isNull(k)) optString(k).trim().ifEmpty { null } else null

/**
 * Busca origen y destino en adsb.im. Sus reglas: identificar la app con un contacto,
 * usar http y juntar los vuelos en un solo pedido cada 30 segundos como mínimo.
 */
object Rutas {
    private const val URL_RUTAS = "http://adsb.im/api/0/routeset"
    private const val AGENTE = "MiRadar/1.5 (app personal; +https://github.com/bustosmartin181-dotcom/MiRadar)"
    private const val ESPERA_MS = 31_000L
    private const val OLVIDAR_MS = 30 * 60 * 1000L

    private val conocidas = ConcurrentHashMap<String, Ruta>()
    private val sinRuta = ConcurrentHashMap<String, Long>() // vuelos sin ruta: no volver a preguntar por un rato
    private val candado = Mutex()
    @Volatile private var ultimoPedido = 0L

    fun de(vuelo: String?): Ruta? = vuelo?.trim()?.uppercase()?.let { conocidas[it] }

    /** Pide las rutas que falten. Devuelve true si aprendió alguna nueva. */
    suspend fun completar(aviones: List<Avion>): Boolean = candado.withLock {
        val ahora = System.currentTimeMillis()
        if (ahora - ultimoPedido < ESPERA_MS) return false
        val faltan = aviones.filter { a ->
            val v = a.vuelo?.uppercase() ?: return@filter false
            !a.enTierra && !conocidas.containsKey(v) && (sinRuta[v]?.let { ahora - it > OLVIDAR_MS } ?: true)
        }.distinctBy { it.vuelo }.take(100)
        if (faltan.isEmpty()) return false
        ultimoPedido = ahora
        val cuerpo = JSONObject().put("planes", JSONArray().apply {
            faltan.forEach { put(JSONObject().put("callsign", it.vuelo).put("lat", it.lat).put("lng", it.lon)) }
        }).toString()
        // primero por el Worker (tiene memoria compartida); si falla, directo a adsb.im
        val respuesta = Fuentes.urlWorker?.let { w -> runCatching { postear("$w/rutas", cuerpo) }.getOrNull() }
            ?: runCatching { postear(URL_RUTAS, cuerpo) }.getOrNull() ?: return false
        val rutas = runCatching { parsearRutas(respuesta) }.getOrDefault(emptyList())
        rutas.forEach { conocidas[it.vuelo.uppercase()] = it }
        faltan.forEach { a -> val v = a.vuelo!!.uppercase(); if (!conocidas.containsKey(v)) sinRuta[v] = ahora }
        rutas.isNotEmpty()
    }

    private suspend fun postear(direccion: String, cuerpo: String): String = withContext(Dispatchers.IO) {
        val con = URL(direccion).openConnection() as HttpURLConnection
        try {
            con.requestMethod = "POST"
            con.doOutput = true
            con.connectTimeout = 15_000
            con.readTimeout = 20_000
            con.setRequestProperty("User-Agent", AGENTE)
            con.setRequestProperty("Content-Type", "application/json")
            con.outputStream.use { it.write(cuerpo.toByteArray()) }
            if (con.responseCode !in 200..299) throw ErrorRadar("Rutas: error ${con.responseCode}")
            con.inputStream.bufferedReader().use { it.readText() }
        } finally {
            con.disconnect()
        }
    }
}
