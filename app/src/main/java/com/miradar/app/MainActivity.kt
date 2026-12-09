package com.miradar.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.drawable.BitmapDrawable
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Warning
import androidx.activity.compose.BackHandler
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
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.osmdroid.config.Configuration
import org.osmdroid.events.DelayedMapListener
import org.osmdroid.events.MapEventsReceiver
import org.osmdroid.events.MapListener
import org.osmdroid.events.ScrollEvent
import org.osmdroid.events.ZoomEvent
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.MapEventsOverlay
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polyline
import org.osmdroid.views.overlay.Polygon
import org.osmdroid.views.overlay.TilesOverlay
import org.osmdroid.tileprovider.MapTileProviderBasic
import org.osmdroid.views.overlay.mylocation.GpsMyLocationProvider
import org.osmdroid.views.overlay.mylocation.MyLocationNewOverlay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// Centro de Mendoza (Capital)
private val MENDOZA = GeoPoint(VigiaService.MENDOZA_LAT, VigiaService.MENDOZA_LON)
private const val CADA_MS = 30_000L        // actualiza cada 30 segundos
/** Worker de Martín en Cloudflare: viene cargado de fábrica (rutas compartidas). */
const val WORKER_DE_FABRICA = "https://miradar.bustosmartin181.workers.dev"
private const val MINIMO_ENTRE_MS = 5_000L // al mover el mapa, no más de una consulta cada 5 s

/** Radio de consulta (millas náuticas) para cubrir lo que se ve en pantalla. */
fun radioVisibleNm(norte: Double, sur: Double, este: Double, oeste: Double): Int {
    val km = distanciaKm(norte, oeste, sur, este) / 2
    return (km / 1.852).toInt().coerceIn(10, 250)
}

class MainActivity : ComponentActivity() {
    private val hexPedido = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Configuration.getInstance().apply {
            load(applicationContext, getSharedPreferences("osmdroid", MODE_PRIVATE))
            userAgentValue = packageName
        }
        hexPedido.value = intent?.getStringExtra(VigiaService.EXTRA_HEX)
        getSharedPreferences("miradar", MODE_PRIVATE).let {
            // Si este celu tiene su propia cuenta, usa esa; si no, la que viene en la app
            val propia = !it.getString("os_id", null).isNullOrBlank()
            if (propia) Fuentes.usarCuentaOpenSky(it.getString("os_id", null), it.getString("os_secreto", null))
            else Fuentes.usarCuentaOpenSky(BuildConfig.OPENSKY_ID, BuildConfig.OPENSKY_SECRETO)
            Fuentes.usarWorker(it.getString("worker", WORKER_DE_FABRICA))
            Horarios.clave = it.getString("aerodatabox", null)?.takeIf { k -> k.isNotBlank() } ?: BuildConfig.AERODATABOX_KEY
        }
        enableEdgeToEdge()
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(primary = Color(0xFF4FC3F7))) {
                PantallaRadar(hexPedido)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        intent.getStringExtra(VigiaService.EXTRA_HEX)?.let { hexPedido.value = it }
    }
}

@Composable
fun PantallaRadar(hexPedido: MutableState<String?>) {
    val contexto = LocalContext.current
    val ciclo = LocalLifecycleOwner.current.lifecycle

    var aviones by remember { mutableStateOf<List<Avion>>(emptyList()) }
    var elegido by remember { mutableStateOf<String?>(null) }
    var siguiendo by remember { mutableStateOf<String?>(null) }
    var ultima by remember { mutableStateOf<Long?>(null) }
    var tick by remember { mutableStateOf(System.currentTimeMillis()) }
    var restantes by remember { mutableStateOf<Int?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var cargando by remember { mutableStateOf(false) }
    var vigia by remember { mutableStateOf(VigiaService.activo(contexto)) }
    var rutasVersion by remember { mutableStateOf(0) }
    var tablero by remember { mutableStateOf<Aeropuerto?>(null) }
    var datosTablero by remember { mutableStateOf<Tablero?>(null) }
    var buscando by remember { mutableStateOf(false) }
    var cuentaAbierta by remember { mutableStateOf(false) }
    var mundoAbierto by remember { mutableStateOf(false) }
    var vista3d by remember { mutableStateOf(false) }
    var sats by remember { mutableStateOf<List<Sgp4>>(emptyList()) }
    var satElegido by remember { mutableStateOf<Int?>(null) }
    var avisoSat by remember { mutableStateOf(Satelites.avisoActivo(contexto)) }
    val pedidos = remember { Channel<Unit>(Channel.CONFLATED) }
    val prefs = remember { contexto.getSharedPreferences("miradar", android.content.Context.MODE_PRIVATE) }
    var ajustes by remember { mutableStateOf(Ajustes.cargar(prefs)) }
    val encima = remember(ajustes.tipo) { capasEncima(contexto, ajustes.tipo) }
    val claveOpenAip = remember(cuentaAbierta) {
        (prefs.getString("openaip", null)?.takeIf { it.isNotBlank() } ?: BuildConfig.OPENAIP_KEY).trim()
    }
    val capaCartas = remember(claveOpenAip) {
        claveOpenAip.takeIf { it.isNotBlank() }?.let { k ->
            TilesOverlay(MapTileProviderBasic(contexto, FuenteOpenAip(k)), contexto).apply {
                loadingBackgroundColor = android.graphics.Color.TRANSPARENT
                loadingLineColor = android.graphics.Color.TRANSPARENT
            }
        }
    }
    val noche = remember { Polygon().apply {
        fillPaint.color = 0x55000A1A
        outlinePaint.color = 0x00000000
        outlinePaint.strokeWidth = 0f
        setOnClickListener { _, _, _ -> false }
    } }
    var horaNoche by remember { mutableStateOf(0L) }
    val movPropio = remember { longArrayOf(0L) } // hora del último movimiento hecho por la app
    val estelas = remember { HashMap<String, ArrayList<GeoPoint>>() }

    val mapa = remember {
        MapView(contexto).apply {
            setTileSource(Ajustes.cargar(prefs).tipo.base)
            setMultiTouchControls(true)
            zoomController.setVisibility(org.osmdroid.views.CustomZoomButtonsController.Visibility.NEVER)
            controller.setZoom(8.0)
            controller.setCenter(MENDOZA)
            minZoomLevel = 3.0
            maxZoomLevel = 16.0
            // Cuando VOS dejás de mover el mapa, pide los aviones de la zona nueva
            addMapListener(DelayedMapListener(object : MapListener {
                fun pedir() { if (System.currentTimeMillis() - movPropio[0] > 2500) pedidos.trySend(Unit) }
                override fun onScroll(event: ScrollEvent?): Boolean { pedir(); return true }
                override fun onZoom(event: ZoomEvent?): Boolean { pedir(); return true }
            }, 1200))
            // Si arrastrás el mapa, deja de seguir al avión
            val umbral = android.view.ViewConfiguration.get(contexto).scaledTouchSlop * 3f
            var inicioX = 0f; var inicioY = 0f
            setOnTouchListener { _, ev ->
                when (ev.actionMasked) {
                    android.view.MotionEvent.ACTION_DOWN -> { inicioX = ev.x; inicioY = ev.y }
                    android.view.MotionEvent.ACTION_MOVE -> if (ev.pointerCount == 1 &&
                        kotlin.math.hypot(ev.x - inicioX, ev.y - inicioY) > umbral) siguiendo = null
                }
                false
            }
        }
    }
    fun moverMapa(p: GeoPoint, zoom: Double? = null) {
        movPropio[0] = System.currentTimeMillis()
        if (zoom != null) mapa.controller.animateTo(p, zoom, 800L) else mapa.controller.animateTo(p)
    }
    val iconos = remember { HashMap<String, BitmapDrawable>() }

    // Localizador: punto azul con tu ubicación
    val yo = remember {
        MyLocationNewOverlay(GpsMyLocationProvider(contexto), mapa).apply {
            val punto = puntoAzul(contexto)
            setPersonIcon(punto)
            setDirectionIcon(punto)
            setPersonAnchor(0.5f, 0.5f)
            setDirectionAnchor(0.5f, 0.5f)
            isDrawAccuracyEnabled = true
        }
    }
    fun tengoPermisoUbicacion() =
        ContextCompat.checkSelfPermission(contexto, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(contexto, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
    var ubicacionOn by remember { mutableStateOf(tengoPermisoUbicacion()) }
    fun irAMiUbicacion() {
        yo.enableMyLocation()
        siguiendo = null
        val aca = yo.myLocation
        if (aca != null) mapa.controller.animateTo(aca, 11.0, 800L)
        else {
            Toast.makeText(contexto, "Buscando tu ubicación…", Toast.LENGTH_SHORT).show()
            yo.runOnFirstFix { mapa.post { yo.myLocation?.let { mapa.controller.animateTo(it, 11.0, 800L) } } }
        }
    }
    val permisoUbicacion = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r ->
        if (r.values.any { it }) { ubicacionOn = true; irAMiUbicacion() }
        else Toast.makeText(contexto, "Sin permiso de ubicación no te puedo mostrar en el mapa", Toast.LENGTH_LONG).show()
    }
    // Ubicación prendida de entrada: si no hay permiso lo pide al abrir; si hay, te muestra en el mapa
    LaunchedEffect(Unit) {
        if (hexPedido.value != null) return@LaunchedEffect // si se abrió desde un aviso, manda el avión
        if (tengoPermisoUbicacion()) {
            ubicacionOn = true
            yo.enableMyLocation()
            yo.runOnFirstFix { mapa.post { yo.myLocation?.let { moverMapa(it, 9.0) } } }
        } else {
            permisoUbicacion.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
        }
    }

    val permisoNotif = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) { VigiaService.iniciar(contexto); vigia = true }
        else Toast.makeText(contexto, "Sin permiso de notificaciones no te puedo avisar", Toast.LENGTH_LONG).show()
    }

    val permisoNotifSat = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (!ok) Toast.makeText(contexto, "Sin permiso de notificaciones no te puedo avisar", Toast.LENGTH_LONG).show()
    }

    fun alternarVigia() {
        if (vigia) {
            VigiaService.detener(contexto); vigia = false
            Toast.makeText(contexto, "Vigía apagado", Toast.LENGTH_SHORT).show()
        } else if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(contexto, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            permisoNotif.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            VigiaService.iniciar(contexto); vigia = true
            Toast.makeText(contexto, "Te aviso cuando pase un avión por Mendoza", Toast.LENGTH_LONG).show()
        }
    }

    fun guardarEstelas(lista: List<Avion>) {
        val vivos = lista.mapTo(HashSet()) { it.hex }
        estelas.keys.retainAll(vivos)
        for (a in lista) {
            val e = estelas.getOrPut(a.hex) { ArrayList() }
            val p = GeoPoint(a.lat, a.lon)
            if (e.isEmpty() || e.last().distanceToAsDouble(p) > 200) e.add(p)
            if (e.size > 240) e.removeAt(0)
        }
    }

    suspend fun actualizar() {
        cargando = true
        try {
            val c = mapa.mapCenter
            val bb = mapa.boundingBox
            val r = Fuentes.consultar(
                c.latitude, c.longitude,
                radioVisibleNm(bb.latNorth, bb.latSouth, bb.lonEast, bb.lonWest)
            )
            // El avión que seguís (o el que tocaste) no se pierde aunque salga de la zona o de las antenas
            val seguidos = setOfNotNull(siguiendo, elegido)
            val faltan = seguidos.filter { h -> r.aviones.none { it.hex == h } }
            val encontrados = faltan.mapNotNull { runCatching { Fuentes.buscarPorHex(it) }.getOrNull() }
            val antes = ultima
            val lista = conservarSeguidos(r.aviones, aviones, seguidos, encontrados,
                ((System.currentTimeMillis() - (antes ?: System.currentTimeMillis())) / 1000.0))
            aviones = lista
            guardarEstelas(lista)
            restantes = r.consultasRestantes ?: restantes
            ultima = System.currentTimeMillis()
            error = null
            if (Rutas.completar(lista)) rutasVersion++
            // Si se abrió desde un aviso, muestra ese avión
            hexPedido.value?.let { hex ->
                aviones.firstOrNull { it.hex == hex }?.let {
                    elegido = hex
                    moverMapa(GeoPoint(it.lat, it.lon), 10.0)
                }
                hexPedido.value = null
            }
        } catch (e: Exception) {
            error = e.message ?: "Sin conexión"
        } finally {
            cargando = false
        }
    }

    // Aviones movidos según el tiempo que pasó desde la última consulta (se deslizan suave)
    val mostrados = remember(aviones, tick) {
        val seg = ((tick - (ultima ?: tick)) / 1000.0).coerceIn(0.0, 60.0)
        aviones.map { it.estimarDespuesDe(seg, marcar = false) }
    }
    val visibles = remember(mostrados, ajustes) { mostrados.filter { ajustes.muestra(it) || it.hex == elegido || it.hex == siguiendo || it.emergencia != null } }

    // Satélites: datos de CelesTrak (se renuevan cada 12 h) y posición calculada en el celu
    LaunchedEffect(ajustes.satelites) {
        if (ajustes.satelites) {
            if (sats.isEmpty()) sats = Satelites.guardados(contexto)
            sats = runCatching { Satelites.cargar(contexto) }.getOrDefault(sats)
            if (avisoSat != 0) AvisoSatelite.programar(contexto)
        } else satElegido = null
    }
    val puntosSat = remember(sats, tick, ajustes.satelites) {
        if (!ajustes.satelites) emptyList()
        else sats.mapNotNull { p -> p.en(tick)?.let { p to Geo.puntoDebajo(it, tick) } }
    }
    LaunchedEffect(elegido) { if (elegido != null) satElegido = null }

    // Si llega un aviso con la app abierta, centra en Mendoza y busca el avión
    LaunchedEffect(hexPedido.value) {
        if (hexPedido.value != null) {
            tablero = null
            mapa.controller.setCenter(MENDOZA)
            pedidos.trySend(Unit)
        }
    }

    // Tipo de mapa y brillo
    LaunchedEffect(ajustes.tipo, ajustes.brillo) {
        if (mapa.tileProvider.tileSource != ajustes.tipo.base) mapa.setTileSource(ajustes.tipo.base)
        val m = Filtros.combinar(ajustes.tipo.tinte, ajustes.brillo)
        mapa.overlayManager.tilesOverlay.setColorFilter(m?.let { android.graphics.ColorMatrixColorFilter(android.graphics.ColorMatrix(it)) })
        mapa.invalidate()
    }
    // Ubicación prendida o apagada desde Ajustes
    LaunchedEffect(ajustes.ubicacion) {
        if (!ajustes.ubicacion) yo.disableMyLocation() else if (ubicacionOn) yo.enableMyLocation()
    }

    // Reloj de 2 segundos para mover los aviones y seguir al elegido
    LaunchedEffect(Unit) {
        ciclo.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) { delay(2_000); tick = System.currentTimeMillis() }
        }
    }
    LaunchedEffect(tick) {
        if (ajustes.diaNoche && tick - horaNoche > 60_000) {
            noche.points = zonaNoche(tick)
            horaNoche = tick
        }
    }
    LaunchedEffect(tick, siguiendo) {
        val hex = siguiendo ?: return@LaunchedEffect
        mostrados.firstOrNull { it.hex == hex }?.let { moverMapa(GeoPoint(it.lat, it.lon)) }
    }

    // Consulta cada 30 s, o antes si movés el mapa. Solo con la app a la vista y el tablero cerrado.
    LaunchedEffect(Unit) {
        ciclo.repeatOnLifecycle(Lifecycle.State.STARTED) {
            mapa.onResume()
            if (ubicacionOn) yo.enableMyLocation()
            try {
                var ultimaConsulta = 0L
                while (true) {
                    val espera = MINIMO_ENTRE_MS - (System.currentTimeMillis() - ultimaConsulta)
                    if (espera > 0) delay(espera)
                    if (tablero == null) {
                        ultimaConsulta = System.currentTimeMillis()
                        actualizar()
                    }
                    withTimeoutOrNull(CADA_MS) { pedidos.receive() }
                }
            } finally {
                yo.disableMyLocation()
                mapa.onPause()
            }
        }
    }

    // Tablero de un aeropuerto: busca aviones a 460 km y sus rutas, cada 30 s
    LaunchedEffect(tablero) {
        val ap = tablero ?: return@LaunchedEffect
        datosTablero = null
        ciclo.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                runCatching {
                    val r = Fuentes.consultar(ap.lat, ap.lon, 250)
                    restantes = r.consultasRestantes ?: restantes
                    Rutas.completar(r.aviones)
                    datosTablero = armarTablero(ap, r.aviones, { Rutas.de(it) }, System.currentTimeMillis())
                }.onFailure { error = it.message }
                delay(31_000)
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
                    override fun singleTapConfirmedHelper(p: GeoPoint?): Boolean { elegido = null; satElegido = null; return true }
                    override fun longPressHelper(p: GeoPoint?): Boolean = false
                }))
                @Suppress("UNUSED_EXPRESSION") rutasVersion // redibuja cuando llegan rutas nuevas
                @Suppress("UNUSED_EXPRESSION") horaNoche
                if (ajustes.diaNoche && noche.actualPoints.isNotEmpty()) mv.overlays.add(noche)
                mv.overlays.addAll(encima)
                if (ajustes.cartas) capaCartas?.let { mv.overlays.add(it) }

                val bb = mv.boundingBox
                val zoom = mv.zoomLevelDouble

                // Límites FIR (regiones de control)
                if (ajustes.fir) {
                    for (r in LimitesFir.visibles(contexto, bb.latNorth, bb.latSouth, bb.lonEast, bb.lonWest)) {
                        mv.overlays.add(Polyline(mv).apply {
                            setPoints(r.borde)
                            outlinePaint.color = 0xCCFF1744.toInt()
                            outlinePaint.strokeWidth = 1.6f * contexto.resources.displayMetrics.density
                            setOnClickListener { _, _, _ -> false }
                        })
                        if (zoom >= 4.5) r.etiqueta?.let { p ->
                            mv.overlays.add(Marker(mv).apply {
                                position = p
                                icon = iconos.getOrPut("fir-${r.id}") { etiquetaFir(contexto, r.id) }
                                setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                                setInfoWindow(null)
                                setOnMarkerClickListener { _, _ -> true }
                            })
                        }
                    }
                }

                // Aeropuertos
                if (ajustes.aeropuertos) for (b in Aeropuertos.visibles(contexto, bb.latNorth, bb.latSouth, bb.lonEast, bb.lonWest, zoom)) {
                    val conCodigo = zoom >= 7 || (b.grande && zoom >= 5)
                    mv.overlays.add(Marker(mv).apply {
                        position = GeoPoint(b.ap.lat, b.ap.lon)
                        icon = iconos.getOrPut("ap-${b.ap.codigo}-$conCodigo") { iconoAeropuerto(contexto, if (conCodigo) b.ap.codigo else null) }
                        setAnchor(0.1f, 0.5f)
                        setInfoWindow(null)
                        setOnMarkerClickListener { _, _ -> tablero = b.ap; true }
                    })
                }

                // Estela del avión elegido o seguido
                (siguiendo ?: elegido)?.let { hex ->
                    val e = estelas[hex]
                    val actual = mostrados.firstOrNull { it.hex == hex }
                    if (e != null && actual != null && e.isNotEmpty()) {
                        mv.overlays.add(Polyline(mv).apply {
                            setPoints(e + GeoPoint(actual.lat, actual.lon))
                            outlinePaint.color = AMARILLO_RADAR
                            outlinePaint.strokeWidth = 3.5f * contexto.resources.displayMetrics.density
                            setOnClickListener { _, _, _ -> false }
                        })
                    }
                }

                // Satélites (y la traza en el piso del elegido)
                if (ajustes.satelites) {
                    val dens = contexto.resources.displayMetrics.density
                    satElegido?.let { n ->
                        sats.firstOrNull { it.e.norad == n }?.let { p ->
                            for (tramo in trazaSatelite(p, tick - 45 * 60_000L, tick + 95 * 60_000L)) {
                                mv.overlays.add(Polyline(mv).apply {
                                    setPoints(tramo.map { GeoPoint(it.first, it.second) })
                                    outlinePaint.color = 0xCC00E5FF.toInt()
                                    outlinePaint.strokeWidth = 2.5f * dens
                                    outlinePaint.pathEffect = android.graphics.DashPathEffect(floatArrayOf(10 * dens, 7 * dens), 0f)
                                    setOnClickListener { _, _, _ -> false }
                                })
                            }
                        }
                    }
                    for ((p, pt) in puntosSat) {
                        val sel = p.e.norad == satElegido
                        val principal = Satelites.esPrincipal(p.e)
                        mv.overlays.add(Marker(mv).apply {
                            position = GeoPoint(pt.lat, pt.lon)
                            icon = iconos.getOrPut("sat-$principal-$sel") { iconoSatelite(contexto, principal, sel) }
                            setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                            setInfoWindow(null)
                            setOnMarkerClickListener { _, _ -> satElegido = p.e.norad; elegido = null; true }
                        })
                        if (principal || sel) mv.overlays.add(Marker(mv).apply {
                            position = GeoPoint(pt.lat, pt.lon)
                            icon = iconos.getOrPut("satnom-${p.e.norad}") { etiquetaSatelite(contexto, Satelites.nombreCorto(p.e)) }
                            setAnchor(-0.25f, 0.5f)
                            setInfoWindow(null)
                            setOnMarkerClickListener { _, _ -> satElegido = p.e.norad; elegido = null; true }
                        })
                    }
                }

                if (ubicacionOn && ajustes.ubicacion) mv.overlays.add(yo)
                val conEtiqueta = ajustes.etiquetas != Etiquetas.NINGUNA && visibles.size <= 80 && zoom >= 6.5
                for (a in visibles) {
                    val sel = a.hex == elegido || a.hex == siguiendo
                    val color = colorEnMapa(a.squawk, a.militar, sel, AMARILLO_RADAR, ROJO_ELEGIDO)
                    val clave = "$color-$sel-${a.esLiviano}"
                    val m = Marker(mv).apply {
                        position = GeoPoint(a.lat, a.lon)
                        icon = iconos.getOrPut(clave) { iconoAvion(contexto, color, if (sel) 1.35f else 1f, a.esLiviano) }
                        setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                        isFlat = true
                        rotation = rotacionMarcador(a.rumbo)
                        setInfoWindow(null)
                        setOnMarkerClickListener { _, _ -> elegido = a.hex; true }
                    }
                    mv.overlays.add(m)
                    if (conEtiqueta || sel || a.emergencia != null) {
                        val texto = if (a.emergencia != null) "🚨 ${a.squawk} ${a.titulo}"
                            else (if (ajustes.etiquetas == Etiquetas.AEROLINEA) Modelos.aerolinea(a.vuelo) else null)
                            ?: Rutas.de(a.vuelo)?.codigos ?: a.vuelo ?: a.matricula ?: continue
                        mv.overlays.add(Marker(mv).apply {
                            position = GeoPoint(a.lat, a.lon)
                            icon = etiquetaVuelo(contexto, texto, sel || a.emergencia != null)
                            setAnchor(-0.32f, 0.5f) // a la derecha del avión
                            setInfoWindow(null)
                            setOnMarkerClickListener { _, _ -> elegido = a.hex; true }
                        })
                    }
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
                    if (vigia) {
                        Spacer(Modifier.width(8.dp))
                        Etiqueta("VIGÍA ON", Color(0xFF00897B))
                    }
                    Spacer(Modifier.weight(1f))
                    if (cargando) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = Color.White)
                    else Text("✈ ${aviones.size}", color = Color.White, fontSize = 16.sp)
                }
                val hora = ultima?.let { SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(it)) } ?: "--:--"
                Text(
                    buildString {
                        append("Actualizado $hora")
                        restantes?.let { append(" · quedan $it consultas hoy") }
                    },
                    color = Color(0xFFB0BEC5), fontSize = 12.sp
                )
                error?.let { Text(it, color = Color(0xFFFF8A80), fontSize = 12.sp) }
                siguiendo?.let { hex ->
                    val a = aviones.firstOrNull { it.hex == hex }
                    Row(
                        Modifier.padding(top = 6.dp).background(Color(0xFFFF3D00), RoundedCornerShape(8.dp))
                            .clickable {
                                elegido = hex
                                mostrados.firstOrNull { it.hex == hex }?.let { moverMapa(GeoPoint(it.lat, it.lon)) }
                            }
                            .padding(start = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "Siguiendo a ${a?.titulo ?: "…"}" + (if (a?.estimado == true) " (estimado)" else "") + " · tocá para verlo",
                            color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp
                        )
                        IconButton(onClick = { siguiendo = null }, modifier = Modifier.size(32.dp)) {
                            Icon(Icons.Filled.Close, "Dejar de seguir", tint = Color.White, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }

        // Botones a la derecha
        Column(
            Modifier.align(Alignment.CenterEnd).padding(end = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            SmallFloatingActionButton(onClick = { cuentaAbierta = true }) {
                Icon(Icons.Filled.Settings, contentDescription = "Ajustes: Worker y cuenta OpenSky")
            }
            SmallFloatingActionButton(onClick = { buscando = true }) {
                Icon(Icons.Filled.Search, contentDescription = "Aeropuertos")
            }
            SmallFloatingActionButton(onClick = {
                if (tengoPermisoUbicacion()) { ubicacionOn = true; irAMiUbicacion() }
                else permisoUbicacion.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
            }) {
                Icon(Icons.Filled.LocationOn, contentDescription = "Dónde estoy")
            }
            SmallFloatingActionButton(onClick = { siguiendo = null; mapa.controller.animateTo(MENDOZA, 8.0, 800L) }) {
                Icon(Icons.Filled.Home, contentDescription = "Volver a Mendoza")
            }
            SmallFloatingActionButton(onClick = { pedidos.trySend(Unit) }) {
                Icon(Icons.Filled.Refresh, contentDescription = "Actualizar ahora")
            }
            SmallFloatingActionButton(onClick = { mundoAbierto = true }) {
                Icon(Icons.Filled.Warning, contentDescription = "Emergencias y militares en el mundo")
            }
            SmallFloatingActionButton(onClick = { vista3d = true }) {
                Text("3D", fontWeight = FontWeight.Bold, fontSize = 13.sp)
            }
            SmallFloatingActionButton(
                onClick = { alternarVigia() },
                containerColor = if (vigia) Color(0xFF00897B) else MaterialTheme.colorScheme.primaryContainer
            ) {
                Icon(Icons.Filled.Notifications, contentDescription = "Avisarme cuando pase un avión por Mendoza")
            }
        }

        // Ficha del avión elegido
        val avionSel = mostrados.firstOrNull { it.hex == elegido }
        AnimatedVisibility(
            visible = avionSel != null,
            enter = slideInVertically { it },
            exit = slideOutVertically { it },
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            avionSel?.let { a ->
                rutasVersion
                FichaAvion(
                    a, Rutas.de(a.vuelo), if (ubicacionOn) yo.myLocation else null,
                    siguiendo = siguiendo == a.hex,
                    alSeguir = {
                        if (siguiendo == a.hex) siguiendo = null
                        else { siguiendo = a.hex; moverMapa(GeoPoint(a.lat, a.lon), maxOf(mapa.zoomLevelDouble, 9.0)) }
                    },
                ) { elegido = null }
            }
        }

        // Ficha del satélite elegido
        val satSel = if (avionSel == null) sats.firstOrNull { it.e.norad == satElegido } else null
        if (satSel != null) {
            val aca = if (ubicacionOn && ajustes.ubicacion) yo.myLocation else null
            val latObs = aca?.latitude ?: VigiaService.MENDOZA_LAT
            val lonObs = aca?.longitude ?: VigiaService.MENDOZA_LON
            Box(Modifier.align(Alignment.BottomCenter)) {
                FichaSatelite(satSel, tick, latObs, lonObs, enMendoza = aca == null || distanciaKm(latObs, lonObs, VigiaService.MENDOZA_LAT, VigiaService.MENDOZA_LON) < 60,
                    avisoOn = avisoSat == satSel.e.norad,
                    alternarAviso = {
                        if (avisoSat == satSel.e.norad) {
                            avisoSat = 0; Satelites.guardarAviso(contexto, 0, latObs, lonObs)
                            Toast.makeText(contexto, "Aviso apagado", Toast.LENGTH_SHORT).show()
                        } else {
                            if (Build.VERSION.SDK_INT >= 33 &&
                                ContextCompat.checkSelfPermission(contexto, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                            ) permisoNotifSat.launch(Manifest.permission.POST_NOTIFICATIONS)
                            avisoSat = satSel.e.norad; Satelites.guardarAviso(contexto, satSel.e.norad, latObs, lonObs)
                            Toast.makeText(contexto, "Te aviso 5 minutos antes de cada paso que se vea", Toast.LENGTH_LONG).show()
                        }
                    }) { satElegido = null }
            }
        }

        if (avionSel == null && satSel == null) {
            Text(
                buildString {
                    append(if (ajustes.tipo == TipoMapa.NORMAL || ajustes.tipo == TipoMapa.BLANCO_NEGRO) "© OpenStreetMap" else "Mapa © Esri")
                    if (ajustes.cartas && capaCartas != null) append(" · © openAIP")
                    if (ajustes.fir) append(" · FIR: VATSIM CC BY-SA")
                    append(" · datos adsb.lol / adsb.fi / OpenSky")
                    if (ajustes.satelites) append(" · satélites CelesTrak")
                },
                color = Color.White, fontSize = 10.sp,
                modifier = Modifier.align(Alignment.BottomStart).navigationBarsPadding()
                    .padding(8.dp).background(Color(0x88000000), RoundedCornerShape(4.dp)).padding(horizontal = 4.dp)
            )
        }

        if (cuentaAbierta) PanelAjustes(contexto, ajustes, cambiar = { nuevo -> ajustes = nuevo; nuevo.guardar(prefs) }) {
            cuentaAbierta = false; pedidos.trySend(Unit)
        }

        // Buscador de aeropuertos
        if (buscando) {
            val c = mapa.mapCenter
            PanelBuscador(contexto, c.latitude, c.longitude, aviones, cerrar = { buscando = false },
                elegirAvion = { a ->
                    buscando = false
                    aviones = juntarAviones(aviones, listOf(a))
                    elegido = a.hex
                    siguiendo = null
                    moverMapa(GeoPoint(a.lat, a.lon), maxOf(mapa.zoomLevelDouble, 8.0))
                    pedidos.trySend(Unit)
                }) { ap ->
                buscando = false
                siguiendo = null
                mapa.controller.animateTo(GeoPoint(ap.lat, ap.lon), 9.0, 800L)
                tablero = ap
            }
        }

        // Emergencias y militares en el mundo
        if (mundoAbierto) {
            val aca = yo.myLocation
            PanelMundo(aca?.latitude ?: VigiaService.MENDOZA_LAT, aca?.longitude ?: VigiaService.MENDOZA_LON,
                cerrar = { mundoAbierto = false }) { a ->
                mundoAbierto = false
                aviones = juntarAviones(aviones, listOf(a))
                elegido = a.hex
                siguiendo = null
                moverMapa(GeoPoint(a.lat, a.lon), maxOf(mapa.zoomLevelDouble, 8.0))
                pedidos.trySend(Unit)
            }
        }

        // Vista 3D
        if (vista3d) {
            BackHandler { vista3d = false }
            val c = mapa.mapCenter
            Vista3D(visibles, c.latitude, c.longitude, mapa.zoomLevelDouble, siguiendo ?: elegido,
                alMover = { la, lo, z ->
                    // si te movés en 3D, el radar busca aviones en esa zona
                    siguiendo = null
                    mapa.controller.setZoom((z + 1).coerceIn(5.0, 14.0))
                    mapa.controller.setCenter(GeoPoint(la, lo))
                    pedidos.trySend(Unit)
                }) { vista3d = false }
        }

        // Tablero de llegadas y salidas
        tablero?.let { ap ->
            PanelTablero(ap, datosTablero, cerrar = { tablero = null; pedidos.trySend(Unit) }) { fila ->
                tablero = null
                aviones = juntarAviones(aviones, listOf(fila.avion))
                elegido = fila.avion.hex
                siguiendo = fila.avion.hex
                moverMapa(GeoPoint(fila.avion.lat, fila.avion.lon), 9.0)
                pedidos.trySend(Unit)
            }
        }
    }
}

@Composable
fun FichaAvion(
    a: Avion, ruta: Ruta?, aca: GeoPoint?,
    siguiendo: Boolean = false, alSeguir: () -> Unit = {},
    cerrar: () -> Unit,
) {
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
            FotoDelAvion(a)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(a.titulo, color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                    val modelo = listOfNotNull(a.descripcion ?: a.tipo, a.matricula).joinToString(" · ")
                    if (modelo.isNotEmpty()) Text(modelo, color = Color(0xFFB0BEC5), fontSize = 14.sp)
                    (Modelos.aerolinea(a.vuelo) ?: a.operador)?.let { Text(it, color = Color(0xFFB0BEC5), fontSize = 13.sp) }
                }
                if (a.militar) Etiqueta("MILITAR", Color(0xFF558B2F))
                if (a.estimado) { Spacer(Modifier.width(4.dp)); Etiqueta("ESTIMADO", Color(0xFF546E7A)) }
                IconButton(onClick = cerrar) { Icon(Icons.Filled.Close, "Cerrar", tint = Color.White) }
            }
            a.emergencia?.let {
                Text("🚨 ${a.squawk} · $it", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp,
                    modifier = Modifier.padding(top = 8.dp).fillMaxWidth().background(Color(0xFFD50000), RoundedCornerShape(8.dp)).padding(10.dp))
            }
            ruta?.let { BloqueRuta(it, a) }
            Spacer(Modifier.height(10.dp))
            Button(
                onClick = alSeguir,
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (siguiendo) Color(0xFFFF3D00) else Color(0xFFFFD21F),
                    contentColor = if (siguiendo) Color.White else Color(0xFF111111),
                ),
            ) {
                Text(if (siguiendo) "Dejar de seguir" else "Seguir este avión", fontWeight = FontWeight.Bold)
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
                if (aca != null) Dato("De vos", "${distanciaKm(a.lat, a.lon, aca.latitude, aca.longitude).toInt()} km", Modifier.weight(1f))
                else Dato("A Mendoza", "${distanciaKm(a.lat, a.lon, MENDOZA.latitude, MENDOZA.longitude).toInt()} km", Modifier.weight(1f))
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
            Modelos.buscar(a.tipo)?.let { m ->
                Spacer(Modifier.height(12.dp))
                Surface(color = Color(0x2233B5E5), shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp)) {
                        Text("Para el fanático: ${m.nombre}", color = Color(0xFF81D4FA), fontWeight = FontWeight.Bold, fontSize = 14.sp)
                        Spacer(Modifier.height(6.dp))
                        Row(Modifier.fillMaxWidth()) {
                            Dato("Capacidad", m.pasajeros, Modifier.weight(1f))
                            Dato("Motores", m.motores, Modifier.weight(1f))
                        }
                        Spacer(Modifier.height(6.dp))
                        Row(Modifier.fillMaxWidth()) {
                            Dato("Alcance", "${"%,d".format(m.alcanceKm).replace(',', '.')} km", Modifier.weight(1f))
                            Dato("Crucero", "${m.cruceroKmh} km/h", Modifier.weight(1f))
                        }
                        m.dato?.let { Text(it, color = Color(0xFFB0BEC5), fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp)) }
                        ResumenWikipedia(a.tipo)
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            // Horario y demoras oficiales (AeroDataBox)
            BloqueHorario(a)
        }
    }
}

@Composable
private fun BloqueRuta(r: Ruta, a: Avion) {
    val p = progreso(r, a)
    Spacer(Modifier.height(10.dp))
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
        Column(Modifier.weight(1f)) {
            Text(r.origen.codigo, color = Color(0xFFFFD21F), fontSize = 26.sp, fontWeight = FontWeight.Bold)
            Text(r.origen.corto, color = Color(0xFFB0BEC5), fontSize = 13.sp)
        }
        Text("✈", color = Color.White, fontSize = 20.sp, modifier = Modifier.padding(bottom = 10.dp))
        Column(Modifier.weight(1f), horizontalAlignment = Alignment.End) {
            Text(r.destino.codigo, color = Color(0xFFFFD21F), fontSize = 26.sp, fontWeight = FontWeight.Bold)
            Text(r.destino.corto, color = Color(0xFFB0BEC5), fontSize = 13.sp)
        }
    }
    if (r.aeropuertos.size > 2) {
        Text("Escalas: " + r.aeropuertos.drop(1).dropLast(1).joinToString { "${it.corto} (${it.codigo})" },
            color = Color(0xFFB0BEC5), fontSize = 12.sp)
    }
    Spacer(Modifier.height(6.dp))
    LinearProgressIndicator(
        progress = { p.fraccion },
        modifier = Modifier.fillMaxWidth().height(5.dp),
        color = Color(0xFFFFD21F),
        trackColor = Color(0x33FFFFFF),
    )
    Spacer(Modifier.height(4.dp))
    Row(Modifier.fillMaxWidth()) {
        Text("${"%,d".format(p.recorridoKm).replace(',', '.')} km recorridos", color = Color(0xFFB0BEC5), fontSize = 12.sp)
        Spacer(Modifier.weight(1f))
        Text(
            "${"%,d".format(p.faltaKm).replace(',', '.')} km" + (p.minutosParaLlegar?.let { ", llega en ${horasMin(it)}" } ?: ""),
            color = Color(0xFFB0BEC5), fontSize = 12.sp
        )
    }
}

/** Foto real de ese avión (Planespotters), con el crédito del fotógrafo. */
@Composable
private fun FotoDelAvion(a: Avion) {
    var foto by remember(a.hex) { mutableStateOf<FotoAvion?>(null) }
    var buscando by remember(a.hex) { mutableStateOf(true) }
    LaunchedEffect(a.hex) {
        foto = Fotos.deAvion(a.hex, a.matricula)
        buscando = false
    }
    val abrir = LocalUriHandler.current
    when {
        foto != null -> Column(Modifier.padding(bottom = 10.dp)) {
            Image(
                bitmap = foto!!.imagen.asImageBitmap(),
                contentDescription = "Foto del avión",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxWidth().height(190.dp).clip(RoundedCornerShape(14.dp))
                    .clickable { runCatching { abrir.openUri(foto!!.link) } }
            )
            Text(
                "Foto: ${foto!!.fotografo} · planespotters.net",
                color = Color(0xFF90A4AE), fontSize = 11.sp,
                modifier = Modifier.padding(top = 3.dp).clickable { runCatching { abrir.openUri(foto!!.link) } }
            )
        }
        buscando -> Box(
            Modifier.fillMaxWidth().height(60.dp).padding(bottom = 10.dp)
                .background(Color(0x14FFFFFF), RoundedCornerShape(14.dp)),
            contentAlignment = Alignment.Center
        ) { Text("Buscando foto del avión…", color = Color(0xFF90A4AE), fontSize = 12.sp) }
        else -> {}
    }
}

/** Resumen del modelo en Wikipedia en español. */
@Composable
private fun ResumenWikipedia(tipo: String?) {
    var r by remember(tipo) { mutableStateOf<ResumenModelo?>(null) }
    var abierto by remember(tipo) { mutableStateOf(false) }
    LaunchedEffect(tipo) { r = Fotos.deModelo(tipo) }
    val abrir = LocalUriHandler.current
    val res = r ?: return
    Spacer(Modifier.height(10.dp))
    Text("De Wikipedia: ${res.titulo}", color = Color(0xFF81D4FA), fontWeight = FontWeight.Bold, fontSize = 13.sp)
    res.imagen?.let {
        Image(
            bitmap = it.asImageBitmap(), contentDescription = res.titulo, contentScale = ContentScale.Crop,
            modifier = Modifier.padding(top = 6.dp).fillMaxWidth().height(120.dp).clip(RoundedCornerShape(10.dp))
        )
    }
    Text(
        res.texto, color = Color(0xFFE0E0E0), fontSize = 13.sp,
        maxLines = if (abierto) Int.MAX_VALUE else 5, overflow = TextOverflow.Ellipsis,
        modifier = Modifier.padding(top = 6.dp).clickable { abierto = !abierto }
    )
    Row(Modifier.padding(top = 4.dp)) {
        Text(if (abierto) "Ver menos" else "Ver más", color = Color(0xFFFFD21F), fontSize = 13.sp,
            modifier = Modifier.clickable { abierto = !abierto }.padding(end = 16.dp))
        Text("Leer en Wikipedia ↗", color = Color(0xFFFFD21F), fontSize = 13.sp,
            modifier = Modifier.clickable { runCatching { abrir.openUri(res.link) } })
    }
}

/** Horarios programados, reales y demoras. Solo consulta cuando tocás el botón. */
@Composable
private fun BloqueHorario(a: Avion) {
    val vuelo = a.vuelo?.takeIf { it.length >= 4 && it.take(3).all { c -> c.isLetter() } } ?: return
    if (!Horarios.disponible) return
    var h by remember(vuelo) { mutableStateOf(Horarios.enMemoria(vuelo)) }
    var cargando by remember(vuelo) { mutableStateOf(false) }
    var mensaje by remember(vuelo) { mutableStateOf<String?>(null) }
    var consultado by remember(vuelo) { mutableStateOf(h != null) }
    val alcance = rememberCoroutineScope()
    Surface(color = Color(0x22FFFFFF), shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp)) {
            Text("Horario y demoras", color = Color(0xFF81D4FA), fontWeight = FontWeight.Bold, fontSize = 14.sp)
            val hh = h
            when {
                hh != null -> {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 6.dp)) {
                        Text(hh.numero, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                        Spacer(Modifier.width(8.dp))
                        Etiqueta(hh.estado.uppercase(), when (hh.estado) {
                            "Cancelado", "Posiblemente cancelado", "Desviado" -> Color(0xFFD32F2F)
                            "Demorado" -> Color(0xFFEF6C00)
                            "Aterrizó" -> Color(0xFF2E7D32)
                            else -> Color(0xFF1565C0)
                        })
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(Modifier.fillMaxWidth()) {
                        ColumnaTramo("SALIDA", hh.salida, Modifier.weight(1f))
                        Spacer(Modifier.width(10.dp))
                        ColumnaTramo("LLEGADA", hh.llegada, Modifier.weight(1f))
                    }
                    Text("Horas locales de cada aeropuerto · datos AeroDataBox", color = Color(0xFF78909C), fontSize = 11.sp, modifier = Modifier.padding(top = 6.dp))
                }
                consultado && mensaje == null -> Text("No hay horario publicado para $vuelo (puede ser privado, militar o un vuelo no comercial).", color = Color(0xFFB0BEC5), fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
                else -> {
                    Button(
                        onClick = {
                            cargando = true; mensaje = null
                            alcance.launch {
                                Horarios.consultar(vuelo).onSuccess { h = it; consultado = true }.onFailure { mensaje = it.message }
                                cargando = false
                            }
                        },
                        enabled = !cargando,
                        modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1565C0), contentColor = Color.White),
                    ) { Text(if (cargando) "Consultando…" else "Ver horario y demoras", fontWeight = FontWeight.Bold) }
                    Horarios.unidadesRestantes?.let {
                        Text("Te quedan ${it / 2} consultas de horarios este mes", color = Color(0xFF78909C), fontSize = 11.sp, modifier = Modifier.padding(top = 4.dp))
                    }
                }
            }
            mensaje?.let { Text(it, color = Color(0xFFFF8A80), fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp)) }
        }
    }
}

@Composable
private fun ColumnaTramo(rotulo: String, t: Tramo, modifier: Modifier) {
    Column(modifier) {
        Text("$rotulo ${t.iata ?: ""}", color = Color(0xFF90A4AE), fontSize = 12.sp, fontWeight = FontWeight.Bold)
        t.ciudad?.let { Text(it, color = Color(0xFFB0BEC5), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        Text("Programada ${t.horaLocalProgramada ?: "—"}", color = Color.White, fontSize = 14.sp)
        t.horaLocalReal?.let { Text("${t.tipoReal?.replaceFirstChar { c -> c.uppercase() } ?: "Real"} $it", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold) }
        t.demoraMin?.let { d ->
            val (txt, col) = when {
                d >= 15 -> "Demora de ${horasMin(d)}" to Color(0xFFFF8A65)
                d > 0 -> "$d min tarde" to Color(0xFFFFD54F)
                d < -2 -> "${-d} min antes" to Color(0xFF81C784)
                else -> "En horario" to Color(0xFF81C784)
            }
            Text(txt, color = col, fontSize = 13.sp, fontWeight = FontWeight.Bold)
        }
        val extra = listOfNotNull(t.terminal?.let { "Terminal $it" }, t.puerta?.let { "Puerta $it" }, t.pista?.let { "Pista $it" }, t.cinta?.let { "Cinta $it" })
        if (extra.isNotEmpty()) Text(extra.joinToString(" · "), color = Color(0xFFB0BEC5), fontSize = 12.sp)
    }
}

fun horasMin(min: Int): String = if (min >= 60) "${min / 60} h ${min % 60} min" else "$min min"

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
                0xFF9CCC65 to "militar",
                0xFFFF1744 to "emergencia",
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
