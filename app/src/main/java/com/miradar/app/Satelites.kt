package com.miradar.app

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Satélites en vivo. Los datos de las órbitas los da CelesTrak gratis y sin clave
 * (grupo "estaciones espaciales"). Se bajan como mucho cada 12 horas y quedan guardados,
 * así funciona aunque no haya señal.
 */
object Satelites {
    private const val URL_CELESTRAK = "https://celestrak.org/NORAD/elements/gp.php?GROUP=stations&FORMAT=json"
    private const val RENOVAR_MS = 12 * 3_600_000L
    const val ISS = 25544

    private fun prefs(c: Context) = c.getSharedPreferences("miradar", Context.MODE_PRIVATE)

    /** Los satélites que se dibujan (sin pedazos de basura espacial ni restos de cohetes). */
    fun filtrar(lista: List<Elementos>): List<Elementos> =
        lista.filter { e -> " DEB" !in e.nombre && "R/B" !in e.nombre }.distinctBy { it.norad }

    /** Lee lo guardado en el celu, sin internet. */
    fun guardados(c: Context): List<Sgp4> =
        prefs(c).getString("sat_json", null)?.let { j -> runCatching { filtrar(Omm.parsear(j)).map { Sgp4(it) } }.getOrNull() }.orEmpty()

    /** Devuelve los satélites; si los datos tienen más de 12 horas, los renueva. */
    suspend fun cargar(c: Context): List<Sgp4> = withContext(Dispatchers.IO) {
        val p = prefs(c)
        val viejo = System.currentTimeMillis() - p.getLong("sat_hora", 0L) > RENOVAR_MS
        if (viejo || p.getString("sat_json", null) == null) {
            runCatching { bajar() }.onSuccess { j ->
                if (Omm.parsear(j).isNotEmpty()) p.edit().putString("sat_json", j).putLong("sat_hora", System.currentTimeMillis()).apply()
            }
        }
        guardados(c)
    }

    private fun bajar(): String {
        val con = URL(URL_CELESTRAK).openConnection() as HttpURLConnection
        try {
            con.connectTimeout = 15_000; con.readTimeout = 20_000
            con.setRequestProperty("User-Agent", "MiRadar (app personal, Mendoza)")
            if (con.responseCode !in 200..299) throw ErrorRadar("CelesTrak respondió con error ${con.responseCode}")
            return con.inputStream.bufferedReader().use { it.readText() }
        } finally { con.disconnect() }
    }

    fun esPrincipal(e: Elementos) = e.norad == ISS || e.nombre.startsWith("CSS (TIANHE")

    fun nombreCorto(e: Elementos): String = when {
        e.norad == ISS -> "ISS"
        e.nombre.startsWith("CSS (TIANHE") -> "Tiangong"
        else -> e.nombre.substringBefore(" (").take(18)
    }

    /** Cómo describir qué tan alto pasa, en palabras. */
    fun altura(elev: Double): String = when {
        elev >= 60 -> "casi encima tuyo"
        elev >= 30 -> "a media altura"
        else -> "bajito, cerca del horizonte"
    }

    private val PUNTOS = mapOf("N" to "el norte", "NE" to "el noreste", "E" to "el este", "SE" to "el sureste",
        "S" to "el sur", "SO" to "el suroeste", "O" to "el oeste", "NO" to "el noroeste")
    fun desde(az: Double) = PUNTOS[rumboCorto(az)] ?: rumboCorto(az)

    // ---------------- Aviso de pasos visibles ----------------

    /** Guarda qué satélite avisar (0 = ninguno) y dónde estás. */
    fun guardarAviso(c: Context, norad: Int, lat: Double, lon: Double) {
        prefs(c).edit().putInt("sat_aviso", norad).putFloat("sat_lat", lat.toFloat()).putFloat("sat_lon", lon.toFloat()).apply()
        AvisoSatelite.programar(c)
    }

    fun avisoActivo(c: Context): Int = prefs(c).getInt("sat_aviso", 0)
}

/** Recibe la alarma 5 minutos antes del paso y muestra el aviso. */
class AvisoSatelite : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val nm = c.getSystemService(NotificationManager::class.java)
        crearCanal(c)
        val abrir = PendingIntent.getActivity(c, 7, Intent(c, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val titulo = i.getStringExtra("titulo") ?: return
        val cuerpo = i.getStringExtra("cuerpo") ?: ""
        val n = NotificationCompat.Builder(c, CANAL)
            .setSmallIcon(R.drawable.ic_notif)
            .setContentTitle(titulo)
            .setContentText(cuerpo.lineSequence().first())
            .setStyle(NotificationCompat.BigTextStyle().bigText(cuerpo))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(abrir)
            .setAutoCancel(true)
            .build()
        runCatching { nm.notify(ID, n) }
        // programa el próximo
        val r = goAsync()
        Thread { try { programar(c, desdeMs = System.currentTimeMillis() + 15 * 60_000L) } finally { r.finish() } }.start()
    }

    companion object {
        private const val CANAL = "satelites"
        private const val ID = 7744

        fun crearCanal(c: Context) {
            c.getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(CANAL, "Pasos de satélites", NotificationManager.IMPORTANCE_HIGH)
            )
        }

        private fun pendiente(c: Context, intent: Intent) =
            PendingIntent.getBroadcast(c, ID, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

        /** Busca el próximo paso visible (alto, de noche) y pone la alarma 5 min antes. */
        fun programar(c: Context, desdeMs: Long = System.currentTimeMillis()) {
            val p = c.getSharedPreferences("miradar", Context.MODE_PRIVATE)
            val am = c.getSystemService(AlarmManager::class.java)
            val base = Intent(c, AvisoSatelite::class.java)
            am.cancel(pendiente(c, base))
            val norad = p.getInt("sat_aviso", 0)
            if (norad == 0) return
            val sat = Satelites.guardados(c).firstOrNull { it.e.norad == norad } ?: return
            val lat = p.getFloat("sat_lat", VigiaService.MENDOZA_LAT.toFloat()).toDouble()
            val lon = p.getFloat("sat_lon", VigiaService.MENDOZA_LON.toFloat()).toDouble()
            val paso = Pasos.buscar(sat, lat, lon, desdeMs, horas = 96, elevMin = 10.0, max = 40)
                .firstOrNull { it.visible && it.elevMax >= 25 } ?: return
            val hora = SimpleDateFormat("HH:mm", Locale.getDefault())
            val nombre = if (norad == Satelites.ISS) "la Estación Espacial" else Satelites.nombreCorto(sat.e)
            val titulo = "🛰 En 5 minutos pasa $nombre"
            val cuerpo = "Aparece desde ${Satelites.desde(paso.azInicio)} a las ${hora.format(Date(paso.inicioMs))}, " +
                "sube ${Satelites.altura(paso.elevMax)} (${paso.elevMax.toInt()}°) y se va hacia ${Satelites.desde(paso.azFin)} " +
                "a las ${hora.format(Date(paso.finMs))}.\nSe ve a simple vista como una estrella brillante que se mueve rápido y no titila."
            val cuando = maxOf(paso.inicioMs - 5 * 60_000L, System.currentTimeMillis() + 5_000L)
            val intent = base.putExtra("titulo", titulo).putExtra("cuerpo", cuerpo)
            am.setWindow(AlarmManager.RTC_WAKEUP, cuando, 60_000L, pendiente(c, intent))
            p.edit().putLong("sat_aviso_ms", paso.inicioMs).apply()
        }
    }
}

// ---------------- Dibujos ----------------

const val CELESTE_SAT = 0xFF00E5FF.toInt()

/** Satélite: cuerpo y dos paneles solares. */
fun iconoSatelite(c: Context, principal: Boolean, elegido: Boolean): BitmapDrawable {
    val d = c.resources.displayMetrics.density
    val tam = ((if (principal) 30 else 20) * d * (if (elegido) 1.3f else 1f)).toInt()
    val bmp = Bitmap.createBitmap(tam, tam, Bitmap.Config.ARGB_8888)
    val l = Canvas(bmp)
    val s = tam / 24f
    val color = if (elegido) 0xFFFFFFFF.toInt() else CELESTE_SAT
    val borde = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = 0xFF0B1520.toInt(); style = Paint.Style.STROKE; strokeWidth = 1.2f * d }
    val relleno = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
    val panel = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = if (elegido) CELESTE_SAT else 0xFF2979FF.toInt() }
    val cuerpo = RectF(9f * s, 8f * s, 15f * s, 16f * s)
    val izq = RectF(1f * s, 9.5f * s, 8f * s, 14.5f * s)
    val der = RectF(16f * s, 9.5f * s, 23f * s, 14.5f * s)
    for (r in listOf(izq, der)) { l.drawRect(r, panel); l.drawRect(r, borde) }
    l.drawLine(8f * s, 12f * s, 9f * s, 12f * s, borde); l.drawLine(15f * s, 12f * s, 16f * s, 12f * s, borde)
    l.drawRoundRect(cuerpo, 1.5f * s, 1.5f * s, relleno); l.drawRoundRect(cuerpo, 1.5f * s, 1.5f * s, borde)
    return BitmapDrawable(c.resources, bmp)
}

/** Cartelito celeste con el nombre del satélite. */
fun etiquetaSatelite(c: Context, texto: String): BitmapDrawable {
    val d = c.resources.displayMetrics.density
    val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 11.5f * d; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD); color = 0xFF0B1520.toInt()
    }
    val ancho = p.measureText(texto) + 10 * d
    val alto = 17 * d
    val bmp = Bitmap.createBitmap(ancho.toInt() + 1, alto.toInt() + 1, Bitmap.Config.ARGB_8888)
    val l = Canvas(bmp)
    l.drawRoundRect(RectF(0f, 0f, ancho, alto), 4 * d, 4 * d, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = CELESTE_SAT })
    l.drawText(texto, 5 * d, alto - 4.6f * d, p)
    return BitmapDrawable(c.resources, bmp)
}
