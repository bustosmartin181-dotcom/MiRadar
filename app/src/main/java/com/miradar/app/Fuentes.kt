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

    // ---- OpenSky: sin cuenta da 400 créditos por día (consulta cada 3 min);
    //      con cuenta gratis da 4.000 (consulta cada 60 s).
    private const val OPENSKY_CADA_MS = 180_000L
    private const val OPENSKY_CON_CUENTA_MS = 60_000L // cuenta compartida: cada 60 s para que alcance para todos
    private const val URL_TOKEN = "https://auth.opensky-network.org/auth/realms/opensky-network/protocol/openid-connect/token"
    @Volatile private var cuenta: Pair<String, String>? = null
    @Volatile private var token: String? = null
    @Volatile private var tokenVence = 0L
    /** Texto para mostrar en la pantalla de la cuenta. */
    @Volatile var estadoOpenSky: String? = null
        private set

    /** Dirección del Worker de Cloudflare (ej. https://miradar.tuusuario.workers.dev). */
    @Volatile var urlWorker: String? = null
        private set
    @Volatile private var workerOpenSkyRotoHasta = 0L

    fun usarWorker(url: String?) {
        urlWorker = url?.trim()?.trimEnd('/')?.takeIf { it.startsWith("https://") }
        proximoOpenSky = 0L
    }

    fun usarCuentaOpenSky(id: String?, secreto: String?) {
        cuenta = if (!id.isNullOrBlank() && !secreto.isNullOrBlank()) id to secreto else null
        token = null; tokenVence = 0L; proximoOpenSky = 0L
        estadoOpenSky = if (cuenta != null) "Cuenta guardada. Se prueba en la próxima actualización." else null
    }

    /** Pide (o reutiliza) el permiso de OpenSky, que dura 30 minutos. */
    private suspend fun tokenOpenSky(): String? {
        val (id, secreto) = cuenta ?: return null
        if (token != null && System.currentTimeMillis() < tokenVence) return token
        return withContext(Dispatchers.IO) {
            val con = URL(URL_TOKEN).openConnection() as HttpURLConnection
            try {
                con.requestMethod = "POST"; con.doOutput = true
                con.connectTimeout = 15_000; con.readTimeout = 20_000
                con.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
                val cuerpo = "grant_type=client_credentials&client_id=" + java.net.URLEncoder.encode(id, "UTF-8") +
                    "&client_secret=" + java.net.URLEncoder.encode(secreto, "UTF-8")
                con.outputStream.use { it.write(cuerpo.toByteArray()) }
                if (con.responseCode !in 200..299) {
                    estadoOpenSky = "OpenSky rechazó la cuenta (error ${con.responseCode}). Revisá el client_id y el client_secret."
                    return@withContext null
                }
                val j = org.json.JSONObject(con.inputStream.bufferedReader().use { it.readText() })
                token = j.optString("access_token").ifEmpty { null }
                tokenVence = System.currentTimeMillis() + (j.optLong("expires_in", 1800) - 60) * 1000
                token
            } finally { con.disconnect() }
        }
    }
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
            val consulta = String.format(Locale.US, "lamin=%.3f&lomin=%.3f&lamax=%.3f&lomax=%.3f", c[0], c[1], c[2], c[3])
            // 1) por el Worker (usa la cuenta guardada en Cloudflare)
            // OpenSky no le contesta a Cloudflare (error 522), así que si falla una vez
            // no se vuelve a probar por el Worker durante 6 horas.
            val w = urlWorker?.takeIf { ahora >= workerOpenSkyRotoHasta }
            val porWorker = if (w != null) runCatching { pedir("$w/opensky?$consulta") }
                .onFailure { workerOpenSkyRotoHasta = ahora + 6 * 3_600_000L }.getOrNull() else null
            if (porWorker != null) {
                ultimoOpenSky = ParserOpenSky.parsear(porWorker.cuerpo)
                horaOpenSky = ahora
                proximoOpenSky = ahora + OPENSKY_CON_CUENTA_MS
                estadoOpenSky = "Por el Worker ✓ " + (porWorker.restantes?.let { r -> "· quedan $r créditos hoy" } ?: "")
            } else {
                // 2) directo (con la cuenta de este celu, si tiene)
                val url = "https://opensky-network.org/api/states/all?$consulta"
                val tk = runCatching { tokenOpenSky() }.getOrNull()
                runCatching { pedir(url, tk?.let { "Bearer $it" }) }
                    .onSuccess {
                        ultimoOpenSky = ParserOpenSky.parsear(it.cuerpo)
                        horaOpenSky = ahora
                        proximoOpenSky = ahora + if (tk != null) OPENSKY_CON_CUENTA_MS else OPENSKY_CADA_MS
                        if (tk != null) estadoOpenSky = "Cuenta OK ✓ " + (it.restantes?.let { r -> "· quedan $r créditos hoy" } ?: "")
                    }
                    .onFailure { e ->
                        if (tk != null && e.message?.contains("401") == true) { token = null; tokenVence = 0L }
                        // si se terminaron los créditos, espera 1 hora
                        proximoOpenSky = ahora + if (e is ErrorRadar && e.message?.contains("consultas") == true) 3_600_000L else OPENSKY_CADA_MS
                    }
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

    /** Busca UN avión por su código OACI en todo el mundo (para no perder el que seguís). */
    suspend fun buscarPorHex(hex: String): Avion? = coroutineScope {
        val h = hex.trim().lowercase()
        val lol = async { runCatching { ParserAdsb.parsear(pedir("https://api.adsb.lol/v2/hex/$h").cuerpo) }.getOrNull().orEmpty() }
        val fi = async { runCatching { ParserAdsb.parsear(pedir("https://opendata.adsb.fi/api/v2/hex/$h").cuerpo) }.getOrNull().orEmpty() }
        juntarAviones(lol.await(), fi.await()).firstOrNull { it.hex == h }
    }

    /** Busca vuelos por código de radio (ej. ARG1405) en todo el mundo. */
    suspend fun buscarPorVuelo(codigos: List<String>): List<Avion> = coroutineScope {
        val listas = codigos.flatMap { cs ->
            listOf(
                async { runCatching { ParserAdsb.parsear(pedir("https://api.adsb.lol/v2/callsign/$cs").cuerpo) }.getOrNull().orEmpty() },
                async { runCatching { ParserAdsb.parsear(pedir("https://opendata.adsb.fi/api/v2/callsign/$cs").cuerpo) }.getOrNull().orEmpty() },
            )
        }.map { it.await() }
        juntarAviones(*listas.toTypedArray())
    }

    /** Para el vigía en segundo plano: primero adsb.fi (no gasta las 500 de adsb.lol). */
    suspend fun consultarAhorrando(lat: Double, lon: Double, radioNm: Int): List<Avion> {
        val nm = radioNm.coerceIn(1, 250)
        val r = runCatching { pedir(urlFi(lat, lon, nm)) }.recoverCatching { pedir(urlLol(lat, lon, nm)) }
        return ParserAdsb.parsear(r.getOrThrow().cuerpo)
    }

    /** Pide una lista primero a adsb.fi y, si falla, a adsb.lol (así no gasta las consultas de adsb.lol). */
    private suspend fun mundial(rutaFi: String, rutaLol: String): List<Avion> {
        val r = runCatching { pedir("https://opendata.adsb.fi/api/v2/$rutaFi") }
            .recoverCatching { pedir("https://api.adsb.lol/v2/$rutaLol") }
        return ParserAdsb.parsear(r.getOrThrow().cuerpo)
    }

    /** Aviones declarando emergencia (7700, 7600 o 7500) en todo el mundo, ahora. */
    suspend fun emergenciasMundo(): List<Avion> = coroutineScope {
        val pedidos = SQUAWKS_EMERGENCIA.map { c -> async { runCatching { mundial("sqk/$c", "sqk/$c") } } }
        val res = pedidos.map { it.await() }
        if (res.all { it.isFailure }) throw res.first().exceptionOrNull() ?: ErrorRadar("Sin conexión")
        res.flatMap { it.getOrNull().orEmpty() }
    }

    /** Aviones militares en todo el mundo, ahora. */
    suspend fun militaresMundo(): List<Avion> = mundial("mil", "mil").map { it.copy(militar = true) }

    private class Respuesta(val cuerpo: String, val restantes: Int?)

    private suspend fun pedir(direccion: String, autorizacion: String? = null): Respuesta = withContext(Dispatchers.IO) {
        val con = URL(direccion).openConnection() as HttpURLConnection
        try {
            con.connectTimeout = 15_000
            con.readTimeout = 20_000
            con.setRequestProperty("User-Agent", "MiRadar/1.5 (app personal, Mendoza)")
            autorizacion?.let { con.setRequestProperty("Authorization", it) }
            val codigo = con.responseCode
            val restantes = (con.getHeaderField("x-ratelimit-remaining") ?: con.getHeaderField("X-Rate-Limit-Remaining"))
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
