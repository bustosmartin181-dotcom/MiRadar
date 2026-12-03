package com.miradar.app

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.drawable.BitmapDrawable
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.osmdroid.config.Configuration
import org.osmdroid.events.MapEventsReceiver
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.MapEventsOverlay
import org.osmdroid.views.overlay.Marker
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// Centro de Mendoza (Capital)
private val MENDOZA = GeoPoint(-32.8895, -68.8458)
private const val RADIO_NM = 120          // ~220 km a la redonda
private const val CADA_MS = 30_000L        // actualiza cada 30 segundos

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Configuration.getInstance().apply {
            load(applicationContext, getSharedPreferences("osmdroid", MODE_PRIVATE))
            userAgentValue = packageName
        }
        enableEdgeToEdge()
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(primary = Color(0xFF4FC3F7))) {
                PantallaRadar()
            }
        }
    }
}

@Composable
fun PantallaRadar() {
    val contexto = LocalContext.current
    val alcance = rememberCoroutineScope()
    val ciclo = LocalLifecycleOwner.current.lifecycle

    var aviones by remember { mutableStateOf<List<Avion>>(emptyList()) }
    var elegido by remember { mutableStateOf<String?>(null) }
    var ultima by remember { mutableStateOf<Long?>(null) }
    var restantes by remember { mutableStateOf<Int?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var cargando by remember { mutableStateOf(false) }

    val mapa = remember {
        MapView(contexto).apply {
            setTileSource(TileSourceFactory.MAPNIK)
            setMultiTouchControls(true)
            zoomController.setVisibility(org.osmdroid.views.CustomZoomButtonsController.Visibility.NEVER)
            controller.setZoom(8.0)
            controller.setCenter(MENDOZA)
            minZoomLevel = 4.0
            maxZoomLevel = 16.0
        }
    }
    val iconos = remember { HashMap<Int, BitmapDrawable>() }

    suspend fun actualizar() {
        cargando = true
        try {
            val c = mapa.mapCenter
            val r = AdsbApi.consultar(c.latitude, c.longitude, RADIO_NM)
            aviones = r.aviones
            restantes = r.consultasRestantes ?: restantes
            ultima = System.currentTimeMillis()
            error = null
        } catch (e: Exception) {
            error = e.message ?: "Sin conexión"
        } finally {
            cargando = false
        }
    }

    // Consulta cada 30 s solo mientras la app está a la vista (se pausa minimizada).
    LaunchedEffect(Unit) {
        ciclo.repeatOnLifecycle(Lifecycle.State.STARTED) {
            mapa.onResume()
            try {
                while (true) {
                    actualizar()
                    delay(CADA_MS)
                }
            } finally {
                mapa.onPause()
            }
        }
    }

    Box(Modifier.fillMaxSize()) {
        AndroidView(
            factory = { mapa },
            modifier = Modifier.fillMaxSize(),
            update = { mv ->
                mv.overlays.clear()
                mv.overlays.add(MapEventsOverlay(object : MapEventsReceiver {
                    override fun singleTapConfirmedHelper(p: GeoPoint?): Boolean { elegido = null; return true }
                    override fun longPressHelper(p: GeoPoint?): Boolean = false
                }))
                for (a in aviones) {
                    val sel = a.hex == elegido
                    val color = if (sel) 0xFFFF1744.toInt() else colorPorAltura(a)
                    val clave = color * 31 + if (sel) 1 else 0
                    val m = Marker(mv).apply {
                        position = GeoPoint(a.lat, a.lon)
                        icon = iconos.getOrPut(clave) { iconoAvion(mv, color, if (sel) 1.4f else 1f) }
                        setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                        isFlat = true
                        rotation = rotacionMarcador(a.rumbo)
                        setInfoWindow(null)
                        setOnMarkerClickListener { _, _ -> elegido = a.hex; true }
                    }
                    mv.overlays.add(m)
                }
                mv.invalidate()
            }
        )

        // Barra de estado arriba
        Surface(
            color = Color(0xE6101A26),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier
                .statusBarsPadding()
                .padding(12.dp)
                .fillMaxWidth()
        ) {
            Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Mi Radar", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                    Spacer(Modifier.weight(1f))
                    if (cargando) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = Color.White)
                    else Text("✈ ${aviones.size}", color = Color.White, fontSize = 16.sp)
                }
                val hora = ultima?.let { SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(it)) } ?: "--:--"
                Text(
                    buildString {
                        append("Actualizado $hora · cada 30 s")
                        restantes?.let { append(" · quedan $it consultas hoy") }
                    },
                    color = Color(0xFFB0BEC5), fontSize = 12.sp
                )
                error?.let { Text(it, color = Color(0xFFFF8A80), fontSize = 12.sp) }
            }
        }

        // Botones a la derecha
        Column(
            Modifier.align(Alignment.CenterEnd).padding(end = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            SmallFloatingActionButton(onClick = { mapa.controller.animateTo(MENDOZA, 8.0, 800L) }) {
                Icon(Icons.Filled.Home, contentDescription = "Volver a Mendoza")
            }
            SmallFloatingActionButton(onClick = { if (!cargando) alcance.launch { actualizar() } }) {
                Icon(Icons.Filled.Refresh, contentDescription = "Actualizar ahora")
            }
        }

        // Ficha del avión elegido
        val avionSel = aviones.firstOrNull { it.hex == elegido }
        AnimatedVisibility(
            visible = avionSel != null,
            enter = slideInVertically { it },
            exit = slideOutVertically { it },
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            avionSel?.let { FichaAvion(it) { elegido = null } }
        }

        Leyenda(Modifier.align(Alignment.BottomStart).navigationBarsPadding().padding(12.dp), visible = avionSel == null)
    }
}

@Composable
fun FichaAvion(a: Avion, cerrar: () -> Unit) {
    Surface(
        color = Color(0xF2101A26),
        shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            Modifier
                .heightIn(max = 520.dp)
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(18.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(a.titulo, color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                    val modelo = listOfNotNull(a.descripcion ?: a.tipo, a.matricula).joinToString(" · ")
                    if (modelo.isNotEmpty()) Text(modelo, color = Color(0xFFB0BEC5), fontSize = 14.sp)
                    a.operador?.let { Text(it, color = Color(0xFFB0BEC5), fontSize = 13.sp) }
                }
                if (a.militar) Etiqueta("MILITAR", Color(0xFF2E7D32))
                IconButton(onClick = cerrar) { Icon(Icons.Filled.Close, "Cerrar", tint = Color.White) }
            }
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth()) {
                Dato("Altura", when {
                    a.enTierra -> "En tierra"
                    a.altitudMetros != null -> "${"%,d".format(a.altitudMetros).replace(',', '.')} m"
                    else -> "—"
                }, Modifier.weight(1f))
                Dato("Velocidad", a.velocidadKmh?.let { "$it km/h" } ?: "—", Modifier.weight(1f))
                Dato("Rumbo", a.rumbo?.let { "${it.toInt()}° ${puntoCardinal(it)}" } ?: "—", Modifier.weight(1f))
            }
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth()) {
                Dato("Sube/baja", a.ascensoMs?.let {
                    when {
                        it > 0.5 -> "↑ %.1f m/s".format(it)
                        it < -0.5 -> "↓ %.1f m/s".format(-it)
                        else -> "Nivelado"
                    }
                } ?: "—", Modifier.weight(1f))
                Dato("Squawk", a.squawk ?: "—", Modifier.weight(1f))
                Dato("A Mendoza", "${distanciaKm(a.lat, a.lon, MENDOZA.latitude, MENDOZA.longitude).toInt()} km", Modifier.weight(1f))
            }
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth()) {
                Dato("Altitud GPS", a.altitudGpsMetros?.let { "${"%,d".format(it).replace(',', '.')} m" } ?: "—", Modifier.weight(1f))
                Dato("Vel. verdadera", a.velVerdaderaKmh?.let { "$it km/h" } ?: "—", Modifier.weight(1f))
                Dato("Vel. indicada", a.velIndicadaKmh?.let { "$it km/h" } ?: "—", Modifier.weight(1f))
            }
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth()) {
                Dato("Mach", a.mach?.let { "%.3f".format(it) } ?: "—", Modifier.weight(1f))
                Dato("Viento", if (a.vientoKmh != null && a.vientoDesde != null)
                    "${a.vientoKmh} km/h del ${puntoCardinal(a.vientoDesde.toDouble())}" else "—", Modifier.weight(1f))
                Dato("Temperatura", a.temperaturaC?.let { "$it °C" } ?: "—", Modifier.weight(1f))
            }
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth()) {
                Dato("País", a.pais ?: "—", Modifier.weight(1f))
                Dato("Código OACI", a.hex.uppercase(), Modifier.weight(2f))
            }
            Spacer(Modifier.height(12.dp))
            // Lugar reservado para horarios y demoras (próxima versión, vía Cloudflare)
            Surface(color = Color(0x22FFFFFF), shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                Text(
                    "Horario y demoras: próximamente",
                    color = Color(0xFF90A4AE), fontSize = 13.sp,
                    modifier = Modifier.padding(10.dp)
                )
            }
        }
    }
}

@Composable
private fun Dato(rotulo: String, valor: String, modifier: Modifier) {
    Column(modifier) {
        Text(rotulo, color = Color(0xFF90A4AE), fontSize = 12.sp)
        Text(valor, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun Etiqueta(texto: String, color: Color) {
    Text(
        texto, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold,
        modifier = Modifier.background(color, RoundedCornerShape(6.dp)).padding(horizontal = 6.dp, vertical = 2.dp)
    )
}

@Composable
private fun Leyenda(modifier: Modifier, visible: Boolean) {
    if (!visible) return
    Surface(color = Color(0xD9101A26), shape = RoundedCornerShape(12.dp), modifier = modifier) {
        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            listOf(
                0xFFFF6F00 to "menos de 1.500 m",
                0xFFFBC02D to "1.500 a 4.500 m",
                0xFF1E88E5 to "4.500 a 9.000 m",
                0xFF8E24AA to "más de 9.000 m",
                0xFF2E7D32 to "militar",
            ).forEach { (c, t) ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(10.dp).background(Color(c), CircleShape))
                    Spacer(Modifier.width(6.dp))
                    Text(t, color = Color.White, fontSize = 11.sp)
                }
            }
        }
    }
}

fun puntoCardinal(g: Double): String {
    val p = listOf("N", "NE", "E", "SE", "S", "SO", "O", "NO")
    return p[(((g % 360) + 360 + 22.5) / 45).toInt() % 8]
}

/** Dibuja un avioncito apuntando al norte, del color pedido. */
fun iconoAvion(mv: MapView, color: Int, escala: Float): BitmapDrawable {
    val dens = mv.resources.displayMetrics.density
    val tam = (30 * dens * escala).toInt()
    val bmp = Bitmap.createBitmap(tam, tam, Bitmap.Config.ARGB_8888)
    val c = Canvas(bmp)
    val s = tam / 24f
    val p = Path().apply {
        moveTo(12f * s, 1f * s)   // nariz
        lineTo(13.6f * s, 9f * s)
        lineTo(23f * s, 14f * s)  // ala derecha
        lineTo(23f * s, 16f * s)
        lineTo(13.6f * s, 13.5f * s)
        lineTo(13.2f * s, 19.5f * s)
        lineTo(16.5f * s, 22f * s) // cola
        lineTo(16.5f * s, 23.3f * s)
        lineTo(12f * s, 22.2f * s)
        lineTo(7.5f * s, 23.3f * s)
        lineTo(7.5f * s, 22f * s)
        lineTo(10.8f * s, 19.5f * s)
        lineTo(10.4f * s, 13.5f * s)
        lineTo(1f * s, 16f * s)    // ala izquierda
        lineTo(1f * s, 14f * s)
        lineTo(10.4f * s, 9f * s)
        close()
    }
    c.drawPath(p, Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color; style = Paint.Style.FILL })
    c.drawPath(p, Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = 0xFF000000.toInt(); style = Paint.Style.STROKE; strokeWidth = 0.9f * dens
    })
    return BitmapDrawable(mv.resources, bmp)
}
