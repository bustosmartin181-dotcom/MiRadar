package com.miradar.app

import android.content.Context
import android.content.SharedPreferences
import org.osmdroid.tileprovider.MapTileProviderBasic
import org.osmdroid.tileprovider.tilesource.ITileSource
import org.osmdroid.tileprovider.tilesource.OnlineTileSourceBase
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.util.MapTileIndex
import org.osmdroid.views.overlay.TilesOverlay
import kotlin.math.asin
import kotlin.math.atan
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tan

// ---------------- Fuentes de mapa ----------------

/** Mapas de Esri (ArcGIS Online). Ojo: Esri usa el orden z/y/x. */
class FuenteEsri(nombre: String, private val ruta: String, ext: String, max: Int = 18) : OnlineTileSourceBase(
    nombre, 0, max, 256, ext,
    arrayOf("https://server.arcgisonline.com/ArcGIS/rest/services/$ruta/MapServer/tile/"), "© Esri"
) {
    override fun getTileURLString(i: Long): String =
        baseUrl + MapTileIndex.getZoom(i) + "/" + MapTileIndex.getY(i) + "/" + MapTileIndex.getX(i)
}

/** Capa de OpenAIP (radiofaros, espacios aéreos, aeropuertos), necesita clave. */
class FuenteOpenAip(private val clave: String) : OnlineTileSourceBase(
    "OpenAIP", 4, 14, 256, ".png", arrayOf("https://api.tiles.openaip.net/api/data/openaip/"), "© openAIP"
) {
    override fun getTileURLString(i: Long): String =
        baseUrl + MapTileIndex.getZoom(i) + "/" + MapTileIndex.getX(i) + "/" + MapTileIndex.getY(i) + ".png?apiKey=" + clave
}

private val TOPO = FuenteEsri("EsriTopo", "World_Topo_Map", ".jpg")
private val GRIS_CLARO = FuenteEsri("EsriGrisClaro", "Canvas/World_Light_Gray_Base", ".jpg", 16)
private val GRIS_CLARO_REF = FuenteEsri("EsriGrisClaroRef", "Canvas/World_Light_Gray_Reference", ".png", 16)
private val GRIS_OSCURO = FuenteEsri("EsriGrisOscuro", "Canvas/World_Dark_Gray_Base", ".jpg", 16)
private val GRIS_OSCURO_REF = FuenteEsri("EsriGrisOscuroRef", "Canvas/World_Dark_Gray_Reference", ".png", 16)
private val TRANSPORTE = FuenteEsri("EsriTransporte", "Reference/World_Transportation", ".png")

/** Matrices de color (4×5) para teñir el mapa. */
object Filtros {
    val NINGUNO: FloatArray? = null
    val MORADO = floatArrayOf(
        0.55f, 0f, 0f, 0f, 30f,
        0f, 0.45f, 0f, 0f, 20f,
        0f, 0f, 0.9f, 0f, 70f,
        0f, 0f, 0f, 1f, 0f,
    )
    val AZUL = floatArrayOf(
        0.3f, 0f, 0f, 0f, 10f,
        0f, 0.55f, 0f, 0f, 45f,
        0f, 0f, 0.75f, 0f, 80f,
        0f, 0f, 0f, 1f, 0f,
    )
    val GRISES = floatArrayOf(
        0.299f, 0.587f, 0.114f, 0f, 0f,
        0.299f, 0.587f, 0.114f, 0f, 0f,
        0.299f, 0.587f, 0.114f, 0f, 0f,
        0f, 0f, 0f, 1f, 0f,
    )

    /** Combina el tinte del estilo con el brillo elegido (0,3 = oscuro … 1 = normal). Devuelve una matriz 4×5. */
    fun combinar(tinte: FloatArray?, brillo: Float): FloatArray? {
        if (tinte == null && brillo >= 0.99f) return null
        val m = (tinte ?: floatArrayOf(1f, 0f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 0f, 1f, 0f)).copyOf()
        if (brillo < 0.99f) for (fila in 0..2) for (k in 0..4) m[fila * 5 + k] *= brillo // oscurece rojo, verde y azul
        return m
    }
}

/** Los tipos de mapa, igual que en Flightradar24. */
enum class TipoMapa(
    val nombre: String,
    val base: ITileSource,
    val encima: List<ITileSource>,
    val tinte: FloatArray?,
    val oscuro: Boolean,
) {
    NORMAL("Normal", TileSourceFactory.MAPNIK, emptyList(), null, false),
    TERRENO("Terreno", TOPO, emptyList(), null, false),
    SATELITE("Satélite", MapaSatelite, emptyList(), null, true),
    HIBRIDO("Híbrido", MapaSatelite, listOf(TRANSPORTE, NombresCiudades), null, true),
    PLATEADO("Plateado", GRIS_CLARO, listOf(GRIS_CLARO_REF), null, false),
    OSCURO("Oscuro", GRIS_OSCURO, listOf(GRIS_OSCURO_REF), null, true),
    MORADO("Morado", GRIS_OSCURO, listOf(GRIS_OSCURO_REF), Filtros.MORADO, true),
    SENCILLO("Sencillo", GRIS_OSCURO, emptyList(), Filtros.AZUL, true),
    BLANCO_NEGRO("Blanco/Negro", TileSourceFactory.MAPNIK, emptyList(), Filtros.GRISES, false);

    /** Un pedacito de mapa de Mendoza para la miniatura de los ajustes. */
    fun urlMiniatura(): String = when (base) {
        TileSourceFactory.MAPNIK -> "https://tile.openstreetmap.org/7/40/76.png"
        is FuenteEsri, MapaSatelite -> (base as OnlineTileSourceBase).getTileURLString(MapTileIndex.getTileIndex(7, 40, 76))
        else -> "https://tile.openstreetmap.org/7/40/76.png"
    }
}

/** Capas que van arriba del mapa base (nombres, rutas), sin teñir. */
fun capasEncima(c: Context, t: TipoMapa): List<TilesOverlay> = t.encima.map { fuente ->
    TilesOverlay(MapTileProviderBasic(c, fuente), c).apply {
        loadingBackgroundColor = android.graphics.Color.TRANSPARENT
        loadingLineColor = android.graphics.Color.TRANSPARENT
    }
}

// ---------------- Ajustes guardados ----------------

enum class Etiquetas(val nombre: String) { NINGUNA("Desactivado"), AEROLINEA("Aerolínea"), TEXTO("Vuelo / ruta") }

data class Ajustes(
    val tipo: TipoMapa = TipoMapa.SATELITE,
    val brillo: Float = 1f,
    val etiquetas: Etiquetas = Etiquetas.TEXTO,
    val diaNoche: Boolean = true,
    val fir: Boolean = false,
    val cartas: Boolean = false,
    val aeropuertos: Boolean = true,
    val ubicacion: Boolean = true,
    val satelites: Boolean = true,
    // Visibilidad
    val enTierra: Boolean = true,
    val livianos: Boolean = true,
    val militares: Boolean = true,
    val estimados: Boolean = true,
    val altMinM: Int = 0,
) {
    fun guardar(p: SharedPreferences) = p.edit()
        .putString("aj_tipo", tipo.name).putFloat("aj_brillo", brillo).putString("aj_etiq", etiquetas.name)
        .putBoolean("aj_dianoche", diaNoche).putBoolean("aj_fir", fir).putBoolean("aj_cartas", cartas)
        .putBoolean("aj_aeropuertos", aeropuertos).putBoolean("aj_ubicacion", ubicacion).putBoolean("aj_satelites", satelites)
        .putBoolean("aj_tierra", enTierra).putBoolean("aj_livianos", livianos).putBoolean("aj_militares", militares)
        .putBoolean("aj_estimados", estimados).putInt("aj_altmin", altMinM)
        .apply()

    /** ¿Se muestra este avión con los filtros de Visibilidad? */
    fun muestra(a: Avion): Boolean =
        (enTierra || !a.enTierra) && (livianos || !a.esLiviano) && (militares || !a.militar) &&
            (estimados || !a.estimado) && (altMinM == 0 || a.enTierra || (a.altitudMetros ?: 0) >= altMinM)

    companion object {
        fun cargar(p: SharedPreferences): Ajustes {
            val viejoSat = p.getBoolean("satelite", true) // de versiones anteriores
            return Ajustes(
                tipo = runCatching { TipoMapa.valueOf(p.getString("aj_tipo", null)!!) }
                    .getOrDefault(if (viejoSat) TipoMapa.SATELITE else TipoMapa.NORMAL),
                brillo = p.getFloat("aj_brillo", 1f),
                etiquetas = runCatching { Etiquetas.valueOf(p.getString("aj_etiq", null)!!) }.getOrDefault(Etiquetas.TEXTO),
                diaNoche = p.getBoolean("aj_dianoche", true),
                fir = p.getBoolean("aj_fir", false),
                cartas = p.getBoolean("aj_cartas", false),
                aeropuertos = p.getBoolean("aj_aeropuertos", true),
                ubicacion = p.getBoolean("aj_ubicacion", true),
                satelites = p.getBoolean("aj_satelites", true),
                enTierra = p.getBoolean("aj_tierra", true),
                livianos = p.getBoolean("aj_livianos", true),
                militares = p.getBoolean("aj_militares", true),
                estimados = p.getBoolean("aj_estimados", true),
                altMinM = p.getInt("aj_altmin", 0),
            )
        }
    }
}

// ---------------- Línea de día y noche ----------------

/** Posición del sol: devuelve (declinación, longitud donde el sol está justo arriba), en grados. */
fun posicionSol(ms: Long): Pair<Double, Double> {
    val n = ms / 86_400_000.0 + 2440587.5 - 2451545.0 // días desde J2000
    val l = Math.toRadians((280.460 + 0.9856474 * n) % 360)
    val g = Math.toRadians((357.528 + 0.9856003 * n) % 360)
    val lambda = l + Math.toRadians(1.915) * sin(g) + Math.toRadians(0.020) * sin(2 * g)
    val eps = Math.toRadians(23.439 - 0.0000004 * n)
    val decl = asin(sin(eps) * sin(lambda))
    val ra = atan2(cos(eps) * sin(lambda), cos(lambda)) // radianes
    val gmstHoras = (18.697374558 + 24.06570982441908 * n) % 24
    var lon = Math.toDegrees(ra) - gmstHoras * 15
    lon = ((lon + 540) % 360) - 180
    return Math.toDegrees(decl) to lon
}

/** ¿Es de noche en ese lugar? (el sol está debajo del horizonte) */
fun esDeNoche(lat: Double, lon: Double, ms: Long): Boolean {
    val (decl, solLon) = posicionSol(ms)
    val la = Math.toRadians(lat); val d = Math.toRadians(decl); val h = Math.toRadians(lon - solLon)
    return sin(la) * sin(d) + cos(la) * cos(d) * cos(h) < 0
}

/** Polígono de la zona de noche, para pintarla oscura en el mapa. */
fun zonaNoche(ms: Long): List<GeoPoint> {
    val (declRaw, solLon) = posicionSol(ms)
    val decl = if (kotlin.math.abs(declRaw) < 0.1) 0.1 else declRaw
    val puntos = ArrayList<GeoPoint>()
    var lon = -180.0
    while (lon <= 180.0) {
        val lat = Math.toDegrees(atan(-cos(Math.toRadians(lon - solLon)) / tan(Math.toRadians(decl))))
        puntos += GeoPoint(lat.coerceIn(-85.0, 85.0), lon)
        lon += 2.0
    }
    // si el sol está al norte, la noche "tapa" el polo sur, y al revés
    val polo = if (decl > 0) -85.0 else 85.0
    puntos += GeoPoint(polo, 180.0)
    puntos += GeoPoint(polo, -180.0)
    return puntos
}

// ---------------- Límites FIR ----------------

data class RegionFir(val id: String, val etiqueta: GeoPoint?, val borde: List<GeoPoint>, val norte: Double, val sur: Double, val este: Double, val oeste: Double)

object LimitesFir {
    @Volatile private var lista: List<RegionFir>? = null

    fun parsear(texto: String): List<RegionFir> = texto.lineSequence().filter { it.isNotBlank() && !it.startsWith("#") }.mapNotNull { l ->
        val p = l.split(';')
        if (p.size < 4) return@mapNotNull null
        val borde = p[3].split(' ').mapNotNull { par ->
            val (la, lo) = par.split(',').takeIf { it.size == 2 } ?: return@mapNotNull null
            GeoPoint(la.toDoubleOrNull() ?: return@mapNotNull null, lo.toDoubleOrNull() ?: return@mapNotNull null)
        }
        if (borde.size < 3) return@mapNotNull null
        val et = p[1].toDoubleOrNull()?.let { la -> p[2].toDoubleOrNull()?.let { lo -> GeoPoint(la, lo) } }
        RegionFir(p[0], et, borde + borde.first(), borde.maxOf { it.latitude }, borde.minOf { it.latitude },
            borde.maxOf { it.longitude }, borde.minOf { it.longitude })
    }.toList()

    fun todas(c: Context): List<RegionFir> = lista ?: synchronized(this) {
        lista ?: parsear(c.assets.open("fir.txt").bufferedReader().use { it.readText() }).also { lista = it }
    }

    /** Las que se cruzan con lo que se ve del mapa. */
    fun visibles(c: Context, norte: Double, sur: Double, este: Double, oeste: Double): List<RegionFir> =
        todas(c).filter { r -> r.sur <= norte && r.norte >= sur && r.oeste <= este && r.este >= oeste }.take(80)
}
