package com.miradar.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import org.osmdroid.tileprovider.MapTileProviderBasic
import org.osmdroid.tileprovider.tilesource.OnlineTileSourceBase
import org.osmdroid.util.MapTileIndex
import org.osmdroid.views.overlay.TilesOverlay

/** Fotos satelitales de Esri (World Imagery), gratis para uso personal. */
object MapaSatelite : OnlineTileSourceBase(
    "EsriSatelite", 0, 18, 256, ".jpg",
    arrayOf("https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile/"),
    "Imágenes © Esri, Maxar, Earthstar Geographics"
) {
    override fun getTileURLString(i: Long): String =
        baseUrl + MapTileIndex.getZoom(i) + "/" + MapTileIndex.getY(i) + "/" + MapTileIndex.getX(i)
}

/** Nombres de ciudades y límites, transparente para poner arriba del satélite. */
object NombresCiudades : OnlineTileSourceBase(
    "EsriNombres", 0, 18, 256, ".png",
    arrayOf("https://server.arcgisonline.com/ArcGIS/rest/services/Reference/World_Boundaries_and_Places/MapServer/tile/"),
    "© Esri"
) {
    override fun getTileURLString(i: Long): String =
        baseUrl + MapTileIndex.getZoom(i) + "/" + MapTileIndex.getY(i) + "/" + MapTileIndex.getX(i)
}

fun capaNombres(c: Context): TilesOverlay =
    TilesOverlay(MapTileProviderBasic(c, NombresCiudades), c).apply {
        loadingBackgroundColor = android.graphics.Color.TRANSPARENT
        loadingLineColor = android.graphics.Color.TRANSPARENT
    }

const val AMARILLO_RADAR = 0xFFFFD21F.toInt()
const val ROJO_ELEGIDO = 0xFFFF3D00.toInt()

/** Silueta de avión de línea (nariz arriba) en una grilla de 24×24. */
private fun siluetaJet(s: Float) = Path().apply {
    // fuselaje
    addRoundRect(RectF(10.9f * s, 0.6f * s, 13.1f * s, 22.6f * s), 1.1f * s, 1.1f * s, Path.Direction.CW)
    // alas en flecha
    moveTo(11f * s, 8.6f * s); lineTo(0.8f * s, 14.2f * s); lineTo(0.8f * s, 15.6f * s); lineTo(11f * s, 12.6f * s); close()
    moveTo(13f * s, 8.6f * s); lineTo(23.2f * s, 14.2f * s); lineTo(23.2f * s, 15.6f * s); lineTo(13f * s, 12.6f * s); close()
    // estabilizadores de cola
    moveTo(11f * s, 18.4f * s); lineTo(6.6f * s, 21.6f * s); lineTo(6.6f * s, 22.8f * s); lineTo(11f * s, 21.4f * s); close()
    moveTo(13f * s, 18.4f * s); lineTo(17.4f * s, 21.6f * s); lineTo(17.4f * s, 22.8f * s); lineTo(13f * s, 21.4f * s); close()
    // motores debajo de las alas
    addRoundRect(RectF(6.3f * s, 10.6f * s, 7.9f * s, 14.2f * s), 0.8f * s, 0.8f * s, Path.Direction.CW)
    addRoundRect(RectF(16.1f * s, 10.6f * s, 17.7f * s, 14.2f * s), 0.8f * s, 0.8f * s, Path.Direction.CW)
}

/** Silueta de avioneta: alas rectas y cola chica. */
private fun siluetaLiviano(s: Float) = Path().apply {
    addRoundRect(RectF(11f * s, 2f * s, 13f * s, 21.5f * s), 1f * s, 1f * s, Path.Direction.CW)
    addRoundRect(RectF(1.5f * s, 7.2f * s, 22.5f * s, 9.8f * s), 1f * s, 1f * s, Path.Direction.CW)
    addRoundRect(RectF(7.5f * s, 18.6f * s, 16.5f * s, 20.6f * s), 0.8f * s, 0.8f * s, Path.Direction.CW)
}

fun iconoAvion(c: Context, color: Int, escala: Float, liviano: Boolean): BitmapDrawable {
    val dens = c.resources.displayMetrics.density
    val tam = ((if (liviano) 24 else 32) * dens * escala).toInt()
    val bmp = Bitmap.createBitmap(tam, tam, Bitmap.Config.ARGB_8888)
    val lienzo = Canvas(bmp)
    val s = tam / 24f
    val p = if (liviano) siluetaLiviano(s) else siluetaJet(s)
    p.fillType = Path.FillType.WINDING
    // sombra suave para que se despegue del satélite
    lienzo.save(); lienzo.translate(0.8f * dens, 1.2f * dens)
    lienzo.drawPath(p, Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = 0x66000000 })
    lienzo.restore()
    lienzo.drawPath(p, Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color })
    lienzo.drawPath(p, Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = 0xFF1A1A1A.toInt(); style = Paint.Style.STROKE; strokeWidth = 0.8f * dens
    })
    return BitmapDrawable(c.resources, bmp)
}

/** Cartelito amarillo con el número de vuelo, como en los radares. */
fun etiquetaVuelo(c: Context, texto: String, elegido: Boolean): BitmapDrawable {
    val dens = c.resources.displayMetrics.density
    val pintura = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 11.5f * dens
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        color = 0xFF111111.toInt()
    }
    val ancho = pintura.measureText(texto) + 10 * dens
    val alto = 17 * dens
    val bmp = Bitmap.createBitmap(ancho.toInt() + 1, alto.toInt() + 1, Bitmap.Config.ARGB_8888)
    val lienzo = Canvas(bmp)
    lienzo.drawRoundRect(RectF(0f, 0f, ancho, alto), 4 * dens, 4 * dens,
        Paint(Paint.ANTI_ALIAS_FLAG).apply { color = if (elegido) ROJO_ELEGIDO else AMARILLO_RADAR })
    lienzo.drawText(texto, 5 * dens, alto - 4.6f * dens, pintura.apply { if (elegido) color = 0xFFFFFFFF.toInt() })
    return BitmapDrawable(c.resources, bmp)
}

/** Punto azul con borde blanco, como el de Google Maps. */
fun puntoAzul(c: Context): Bitmap {
    val dens = c.resources.displayMetrics.density
    val tam = (22 * dens).toInt()
    val bmp = Bitmap.createBitmap(tam, tam, Bitmap.Config.ARGB_8888)
    val l = Canvas(bmp)
    val m = tam / 2f
    l.drawCircle(m, m, m, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x552196F3 })
    l.drawCircle(m, m, 7.5f * dens, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt() })
    l.drawCircle(m, m, 5.5f * dens, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF1E88E5.toInt() })
    return bmp
}

/** Marcador de aeropuerto: circulito blanco con borde azul y, si hay lugar, el código. */
fun iconoAeropuerto(c: Context, codigo: String?): BitmapDrawable {
    val dens = c.resources.displayMetrics.density
    val r = 6f * dens
    val texto = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 11f * dens
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        color = 0xFFFFFFFF.toInt()
        setShadowLayer(3f * dens, 0f, 0f, 0xFF000000.toInt())
    }
    val anchoTexto = codigo?.let { texto.measureText(it) + 6 * dens } ?: 0f
    val ancho = (2 * r + 2 * dens + anchoTexto).toInt() + 1
    val alto = (2 * r + 2 * dens).toInt() + 1
    val bmp = Bitmap.createBitmap(ancho, alto, Bitmap.Config.ARGB_8888)
    val l = Canvas(bmp)
    val cx = r + dens
    val cy = alto / 2f
    l.drawCircle(cx, cy, r, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF0D47A1.toInt() })
    l.drawCircle(cx, cy, r - 2f * dens, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt() })
    l.drawCircle(cx, cy, 1.8f * dens, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF0D47A1.toInt() })
    codigo?.let { l.drawText(it, cx + r + 4 * dens, cy + 4f * dens, texto) }
    return BitmapDrawable(c.resources, bmp)
}

/** Nombre de la región FIR, en rojo y transparente como en los radares. */
fun etiquetaFir(c: Context, id: String): BitmapDrawable {
    val dens = c.resources.displayMetrics.density
    val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 11f * dens
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        color = 0xDDFF5252.toInt()
        setShadowLayer(2f * dens, 0f, 0f, 0xFF000000.toInt())
    }
    val ancho = p.measureText(id) + 4 * dens
    val bmp = Bitmap.createBitmap(ancho.toInt() + 1, (15 * dens).toInt(), Bitmap.Config.ARGB_8888)
    Canvas(bmp).drawText(id, 2 * dens, 11.5f * dens, p)
    return BitmapDrawable(c.resources, bmp)
}
