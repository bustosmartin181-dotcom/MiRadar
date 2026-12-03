package com.miradar.app

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

/** Pide a adsb.lol los aviones alrededor de un punto. Radio en millas náuticas (máx. 250). */
object AdsbApi {
    private const val BASE = "https://api.adsb.lol/v2/point"

    suspend fun consultar(lat: Double, lon: Double, radioNm: Int): Consulta = withContext(Dispatchers.IO) {
        val url = URL(String.format(Locale.US, "%s/%.4f/%.4f/%d", BASE, lat, lon, radioNm.coerceIn(1, 250)))
        val con = url.openConnection() as HttpURLConnection
        try {
            con.connectTimeout = 15_000
            con.readTimeout = 20_000
            con.setRequestProperty("User-Agent", "MiRadar/1.0 (app personal, Mendoza)")
            val codigo = con.responseCode
            val restantes = con.getHeaderField("x-ratelimit-remaining")
                ?.split(",")?.firstOrNull()?.trim()?.toIntOrNull()
            if (codigo == 429) throw ErrorRadar("Se terminaron las consultas de hoy. Probá más tarde.")
            if (codigo !in 200..299) throw ErrorRadar("El servidor respondió con error $codigo")
            val cuerpo = con.inputStream.bufferedReader().use { it.readText() }
            Consulta(ParserAdsb.parsear(cuerpo), restantes)
        } finally {
            con.disconnect()
        }
    }
}

class ErrorRadar(msg: String) : Exception(msg)
