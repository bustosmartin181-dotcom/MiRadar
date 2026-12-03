package com.miradar.app

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap

private const val AGENTE_FOTOS = "MiRadar/1.8 (app personal; +https://github.com/bustosmartin181-dotcom/MiRadar)"

/** Datos de una foto de Planespotters (sin la imagen descargada). */
data class DatosFoto(val url: String, val link: String, val fotografo: String)

/** Foto lista para mostrar. */
class FotoAvion(val imagen: Bitmap, val link: String, val fotografo: String)

/** Resumen de Wikipedia de un modelo. */
class ResumenModelo(val titulo: String, val texto: String, val imagen: Bitmap?, val link: String)

fun parsearPlanespotters(json: String): DatosFoto? {
    val fotos = JSONObject(json).optJSONArray("photos") ?: return null
    val f = fotos.optJSONObject(0) ?: return null
    val src = f.optJSONObject("thumbnail_large")?.optString("src")?.ifEmpty { null }
        ?: f.optJSONObject("thumbnail")?.optString("src")?.ifEmpty { null } ?: return null
    return DatosFoto(src, f.optString("link"), f.optString("photographer").ifEmpty { "desconocido" })
}

data class DatosWiki(val titulo: String, val texto: String, val imagen: String?, val link: String)

fun parsearWikipedia(json: String): DatosWiki? {
    val j = JSONObject(json)
    if (j.optString("type") != "standard") return null
    val texto = j.optString("extract").trim()
    if (texto.isEmpty()) return null
    val link = j.optJSONObject("content_urls")?.optJSONObject("mobile")?.optString("page")?.ifEmpty { null }
        ?: ("https://es.wikipedia.org/wiki/" + j.optString("title").replace(' ', '_'))
    return DatosWiki(j.optString("title"), texto, j.optJSONObject("thumbnail")?.optString("source")?.ifEmpty { null }, link)
}

/** Página de Wikipedia (en español) de cada modelo. Verificadas una por una. */
object PaginasWiki {
    private val tabla = mapOf(
        "A319" to "Familia_Airbus_A320", "A320" to "Familia_Airbus_A320", "A321" to "Familia_Airbus_A320",
        "A20N" to "Familia_Airbus_A320neo", "A21N" to "Familia_Airbus_A320neo",
        "A332" to "Airbus_A330", "A333" to "Airbus_A330", "A339" to "Airbus_A330neo",
        "A359" to "Airbus_A350", "A35K" to "Airbus_A350", "A388" to "Airbus_A380",
        "B737" to "Boeing_737_Next_Generation", "B738" to "Boeing_737_Next_Generation", "B739" to "Boeing_737_Next_Generation",
        "B38M" to "Boeing_737_MAX", "B39M" to "Boeing_737_MAX", "B752" to "Boeing_757", "B763" to "Boeing_767",
        "B772" to "Boeing_777", "B77W" to "Boeing_777",
        "B788" to "Boeing_787_Dreamliner", "B789" to "Boeing_787_Dreamliner", "B78X" to "Boeing_787_Dreamliner",
        "B744" to "Boeing_747-400", "B748" to "Boeing_747-8",
        "E190" to "Embraer_190", "E195" to "Embraer_190", "E290" to "Embraer_E-Jets_E2", "E295" to "Embraer_E-Jets_E2",
        "AT72" to "ATR_72", "AT76" to "ATR_72", "DH8D" to "Bombardier_Dash_8",
        "CRJ2" to "Bombardier_CRJ200", "CRJ9" to "Bombardier_CRJ700", "SF34" to "Saab_340",
        "C130" to "Lockheed_C-130_Hercules", "C30J" to "Lockheed_Martin_C-130J_Super_Hercules",
        "B350" to "Beechcraft_Super_King_Air", "BE20" to "Beechcraft_Super_King_Air",
        "PC12" to "Pilatus_PC-12", "C208" to "Cessna_208_Caravan", "C172" to "Cessna_172",
        "LJ45" to "Learjet_45", "E35L" to "Embraer_Legacy_600",
    )

    fun de(tipo: String?): String? = tipo?.uppercase()?.let { tabla[it] }
}

object Fotos {
    // Se guarda también cuando NO hay foto (null) para no volver a preguntar.
    private val fotos = ConcurrentHashMap<String, Any>()
    private val resumenes = ConcurrentHashMap<String, Any>()
    private object Nada

    /** Foto real de ese avión en Planespotters: primero por su código, después por matrícula. */
    suspend fun deAvion(hex: String, matricula: String?): FotoAvion? {
        fotos[hex]?.let { return it as? FotoAvion }
        val datos = runCatching { parsearPlanespotters(leer("https://api.planespotters.net/pub/photos/hex/$hex")) }.getOrNull()
            ?: matricula?.let { m ->
                runCatching { parsearPlanespotters(leer("https://api.planespotters.net/pub/photos/reg/" + URLEncoder.encode(m, "UTF-8"))) }.getOrNull()
            }
        val foto = datos?.let { d -> bajarImagen(d.url)?.let { FotoAvion(it, d.link, d.fotografo) } }
        fotos[hex] = foto ?: Nada
        return foto
    }

    /** Resumen del modelo en Wikipedia en español. */
    suspend fun deModelo(tipo: String?): ResumenModelo? {
        val pagina = PaginasWiki.de(tipo) ?: return null
        resumenes[pagina]?.let { return it as? ResumenModelo }
        val datos = runCatching { parsearWikipedia(leer("https://es.wikipedia.org/api/rest_v1/page/summary/$pagina")) }.getOrNull()
        val r = datos?.let { d -> ResumenModelo(d.titulo, d.texto, d.imagen?.let { bajarImagen(it) }, d.link) }
        if (r != null) resumenes[pagina] = r // si falló (red, límite), se vuelve a probar la próxima
        return r
    }

    private val miniaturas = ConcurrentHashMap<String, Bitmap>()

    /** Imagen suelta (por ejemplo, las miniaturas de los tipos de mapa), con memoria. */
    suspend fun imagen(url: String): Bitmap? = miniaturas[url] ?: bajarImagen(url)?.also { miniaturas[url] = it }

    private suspend fun leer(direccion: String): String = withContext(Dispatchers.IO) {
        val con = URL(direccion).openConnection() as HttpURLConnection
        try {
            con.connectTimeout = 12_000; con.readTimeout = 15_000
            con.instanceFollowRedirects = true
            con.setRequestProperty("User-Agent", AGENTE_FOTOS)
            if (con.responseCode !in 200..299) throw ErrorRadar("error ${con.responseCode}")
            con.inputStream.bufferedReader().use { it.readText() }
        } finally { con.disconnect() }
    }

    private suspend fun bajarImagen(direccion: String): Bitmap? = withContext(Dispatchers.IO) {
        runCatching {
            val con = URL(direccion).openConnection() as HttpURLConnection
            try {
                con.connectTimeout = 12_000; con.readTimeout = 15_000
                con.setRequestProperty("User-Agent", AGENTE_FOTOS)
                val bytes = con.inputStream.use { it.readBytes() }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            } finally { con.disconnect() }
        }.getOrNull()
    }
}
