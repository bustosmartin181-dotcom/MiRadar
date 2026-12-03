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

    /** Consulta las dos a la vez. Si una falla, sigue con la otra. */
    suspend fun consultar(lat: Double, lon: Double, radioNm: Int): Consulta = coroutineScope {
        val nm = radioNm.coerceIn(1, 250)
        val lol = async { runCatching { pedir(urlLol(lat, lon, nm)) } }
        val fi = async { runCatching { pedir(urlFi(lat, lon, nm)) } }
        val rLol = lol.await()
        val rFi = fi.await()
        if (rLol.isFailure && rFi.isFailure) {
            throw rLol.exceptionOrNull() ?: ErrorRadar("Sin conexión")
        }
        val aviones = juntarAviones(
            rLol.getOrNull()?.let { ParserAdsb.parsear(it.cuerpo) } ?: emptyList(),
            rFi.getOrNull()?.let { ParserAdsb.parsear(it.cuerpo) } ?: emptyList(),
        )
        Consulta(aviones, rLol.getOrNull()?.restantes)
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
