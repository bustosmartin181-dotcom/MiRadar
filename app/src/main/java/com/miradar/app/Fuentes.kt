package com.miradar.app

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

/**
 * Las dos fuentes gratis de aviones. Cada una tiene sus propias antenas,
 * así que juntándolas se ven más aviones.
 */
object Fuentes {
    private fun urlLol(lat: Double, lon: Double, nm: Int) =
        String.format(Locale.US, "https://api.adsb.lol/v2/point/%.4f/%.4f/%d", lat, lon, nm)

    private fun urlFi(lat: Double, lon: Double, nm: Int) =
        String.format(Locale.US, "https://opendata.adsb.fi/api/v2/lat/%.4f/lon/%.4f/dist/%d", lat, lon, nm)

    // ---- OpenSky: sin cuenta da 400 créditos por día, así que se consulta cada 3 minutos
    private const val OPENSKY_CADA_MS = 180_000L
    @Volatile private var proximoOpenSky = 0L
    @Volatile private var ultimoOpenSky: List<Avion> = emptyList()
    @Volatile private var horaOpenSky = 0L

    /** Rectángulo (sur, oeste, norte, este) alrededor de un punto, achicado para gastar pocos créditos. */
    fun cajaOpenSky(lat: Double, lon: Double, radioNm: Int): DoubleArray {
        val km = radioNm * 1.852
        val dLat = (km / 111.32).coerceAtMost(5.0)
        val dLon = (km / (111.32 * kotlin.math.cos(Math.toRadians(lat)))).coerceAtMost(5.0)
        return doubleArrayOf(lat - dLat, lon - dLon, lat + dLat, lon + dLon) // máx. 10×10 = 2 créditos
    }

    private suspend fun openSky(lat: Double, lon: Double, nm: Int): List<Avion> {
        val ahora = System.currentTimeMillis()
        if (ahora >= proximoOpenSky) {
            val c = cajaOpenSky(lat, lon, nm)
            val url = String.format(
                Locale.US, "https://opensky-network.org/api/states/all?lamin=%.3f&lomin=%.3f&lamax=%.3f&lomax=%.3f",
                c[0], c[1], c[2], c[3]
            )
            runCatching { pedir(url) }
                .onSuccess {
                    ultimoOpenSky = ParserOpenSky.parsear(it.cuerpo)
                    horaOpenSky = ahora
                    proximoOpenSky = ahora + OPENSKY_CADA_MS
                }
                .onFailure { e ->
                    // si se terminaron los créditos, espera lo que pide OpenSky (o 1 hora)
                    proximoOpenSky = ahora + if (e is ErrorRadar && e.message?.contains("consultas") == true) 3_600_000L else OPENSKY_CADA_MS
                }
        }
        val edad = (System.currentTimeMillis() - horaOpenSky) / 1000.0
        if (edad > 240) return emptyList()
        return ultimoOpenSky.map { it.estimarDespuesDe(edad) }
    }

    /** Consulta las tres fuentes a la vez. Si alguna falla, sigue con las otras. */
    suspend fun consultar(lat: Double, lon: Double, radioNm: Int): Consulta = coroutineScope {
        val nm = radioNm.coerceIn(1, 250)
        val lol = async { runCatching { pedir(urlLol(lat, lon, nm)) } }
        val fi = async { runCatching { pedir(urlFi(lat, lon, nm)) } }
        val os = async { runCatching { openSky(lat, lon, nm) }.getOrDefault(emptyList()) }
        val rLol = lol.await()
        val rFi = fi.await()
        val rOs = os.await()
        if (rLol.isFailure && rFi.isFailure && rOs.isEmpty()) {
            throw rLol.exceptionOrNull() ?: ErrorRadar("Sin conexión")
        }
        // OpenSky solo se usa para aviones que las otras dos no vieron
        val adsb = juntarAviones(
            rLol.getOrNull()?.let { ParserAdsb.parsear(it.cuerpo) } ?: emptyList(),
            rFi.getOrNull()?.let { ParserAdsb.parsear(it.cuerpo) } ?: emptyList(),
        )
        val vistos = adsb.mapTo(HashSet()) { it.hex }
        val extra = rOs.filter { it.hex !in vistos && distanciaKm(lat, lon, it.lat, it.lon) <= nm * 1.852 }
        Consulta(adsb + extra, rLol.getOrNull()?.restantes)
    }

    /** Para el vigía en segundo plano: primero adsb.fi (no gasta las 500 de adsb.lol). */
    suspend fun consultarAhorrando(lat: Double, lon: Double, radioNm: Int): List<Avion> {
        val nm = radioNm.coerceIn(1, 250)
        val r = runCatching { pedir(urlFi(lat, lon, nm)) }.recoverCatching { pedir(urlLol(lat, lon, nm)) }
        return ParserAdsb.parsear(r.getOrThrow().cuerpo)
    }

    private class Respuesta(val cuerpo: String, val restantes: Int?)

    private suspend fun pedir(direccion: String): Respuesta = withContext(Dispatchers.IO) {
        val con = URL(direccion).openConnection() as HttpURLConnection
        try {
            con.connectTimeout = 15_000
            con.readTimeout = 20_000
            con.setRequestProperty("User-Agent", "MiRadar/1.1 (app personal, Mendoza)")
            val codigo = con.responseCode
            val restantes = con.getHeaderField("x-ratelimit-remaining")
                ?.split(",")?.firstOrNull()?.trim()?.toIntOrNull()
            if (codigo == 429) throw ErrorRadar("Se terminaron las consultas por ahora. Probá más tarde.")
            if (codigo !in 200..299) throw ErrorRadar("El servidor respondió con error $codigo")
            Respuesta(con.inputStream.bufferedReader().use { it.readText() }, restantes)
        } finally {
            con.disconnect()
        }
    }
}

class ErrorRadar(msg: String) : Exception(msg)
