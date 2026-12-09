package com.miradar.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** Distancia a Mendoza para considerar que el avión "pasa por arriba". */
const val RADIO_AVISO_KM = 30.0

/** Elige qué aviones avisar: cerca de Mendoza, en el aire y no avisados hace poco. */
fun avionesParaAvisar(
    aviones: List<Avion>,
    avisados: Map<String, Long>,
    ahora: Long,
    latRef: Double,
    lonRef: Double,
    repetirMs: Long = 3 * 60 * 60 * 1000L,
): List<Avion> = aviones.filter { a ->
    !a.enTierra &&
        distanciaKm(a.lat, a.lon, latRef, lonRef) <= RADIO_AVISO_KM &&
        (avisados[claveAviso(a)]?.let { ahora - it > repetirMs } ?: true)
}

/** Si un avión declara emergencia se avisa aparte, aunque ya se haya avisado que pasaba. */
fun claveAviso(a: Avion): String = if (a.emergencia != null) "!" + a.hex else a.hex

/**
 * Vigía: mira el cielo de Mendoza cada 60 segundos aunque la app esté cerrada,
 * y avisa con una notificación cuando pasa un avión.
 */
class VigiaService : Service() {
    private val alcance = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var tarea: Job? = null
    private val avisados = HashMap<String, Long>()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACCION_DETENER) {
            guardarEstado(this, false)
            stopSelf()
            return START_NOT_STICKY
        }
        crearCanales(this)
        val tipo = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
        ServiceCompat.startForeground(this, ID_FIJA, notificacionFija(), tipo)
        guardarEstado(this, true)
        if (tarea?.isActive != true) {
            tarea = alcance.launch {
                while (isActive) {
                    revisar()
                    delay(60_000)
                }
            }
        }
        return START_STICKY
    }

    private suspend fun revisar() {
        val aviones = runCatching {
            Fuentes.consultarAhorrando(MENDOZA_LAT, MENDOZA_LON, 25) // ~46 km a la redonda
        }.getOrNull() ?: return
        val ahora = System.currentTimeMillis()
        val nm = getSystemService(NotificationManager::class.java)
        val nuevos = avionesParaAvisar(aviones, avisados, ahora, MENDOZA_LAT, MENDOZA_LON)
        if (nuevos.isNotEmpty()) runCatching { Rutas.completar(nuevos) }
        for (a in nuevos) {
            avisados[claveAviso(a)] = ahora
            val (titulo, cuerpo) = textoAviso(a, Rutas.de(a.vuelo))
            val abrir = PendingIntent.getActivity(
                this, a.hex.hashCode(),
                Intent(this, MainActivity::class.java)
                    .putExtra(EXTRA_HEX, a.hex)
                    .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            val n = NotificationCompat.Builder(this, CANAL_PASOS)
                .setSmallIcon(R.drawable.ic_notif)
                .setContentTitle(titulo)
                .setContentText(cuerpo.lineSequence().first())
                .setStyle(NotificationCompat.BigTextStyle().bigText(cuerpo))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setContentIntent(abrir)
                .setAutoCancel(true)
                .build()
            runCatching { nm.notify(a.hex.hashCode(), n) }
        }
        // limpia la memoria de avisos viejos
        avisados.entries.removeIf { ahora - it.value > 6 * 60 * 60 * 1000L }
    }

    private fun notificacionFija(): Notification {
        val abrir = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        val detener = PendingIntent.getService(
            this, 1, Intent(this, VigiaService::class.java).setAction(ACCION_DETENER), PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CANAL_VIGIA)
            .setSmallIcon(R.drawable.ic_notif)
            .setContentTitle("Mi Radar vigila el cielo de Mendoza")
            .setContentText("Te aviso cuando pase un avión")
            .setOngoing(true)
            .setContentIntent(abrir)
            .addAction(0, "Detener", detener)
            .build()
    }

    override fun onDestroy() {
        alcance.cancel()
        guardarEstado(this, false)
        super.onDestroy()
    }

    companion object {
        const val EXTRA_HEX = "hex"
        const val MENDOZA_LAT = -32.8895
        const val MENDOZA_LON = -68.8458
        private const val ACCION_DETENER = "detener"
        private const val CANAL_VIGIA = "vigia"
        private const val CANAL_PASOS = "pasos"
        private const val ID_FIJA = 1

        fun crearCanales(c: Context) {
            val nm = c.getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(
                NotificationChannel(CANAL_VIGIA, "Vigía activo", NotificationManager.IMPORTANCE_MIN)
            )
            nm.createNotificationChannel(
                NotificationChannel(CANAL_PASOS, "Aviones sobre Mendoza", NotificationManager.IMPORTANCE_HIGH)
            )
        }

        fun iniciar(c: Context) =
            ContextCompat.startForegroundService(c, Intent(c, VigiaService::class.java))

        fun detener(c: Context) {
            guardarEstado(c, false)
            c.stopService(Intent(c, VigiaService::class.java))
        }

        fun activo(c: Context): Boolean =
            c.getSharedPreferences("miradar", Context.MODE_PRIVATE).getBoolean("vigia", false)

        private fun guardarEstado(c: Context, on: Boolean) =
            c.getSharedPreferences("miradar", Context.MODE_PRIVATE).edit().putBoolean("vigia", on).apply()
    }
}
