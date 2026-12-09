package com.miradar.app

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val FONDO = Color(0xF70B1520)
private val GRIS = Color(0xFF90A4AE)
private val AMARILLO = Color(0xFFFFD21F)

@Composable
private fun Encabezado(titulo: String, sub: String?, cerrar: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 18.dp, end = 6.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(titulo, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            sub?.let { Text(it, color = GRIS, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis) }
        }
        IconButton(onClick = cerrar) { Icon(Icons.Filled.Close, "Cerrar", tint = Color.White) }
    }
}

@Composable
fun PanelBuscador(
    c: Context, lat: Double, lon: Double, aviones: List<Avion>,
    cerrar: () -> Unit, elegirAvion: (Avion) -> Unit, elegir: (Aeropuerto) -> Unit,
) {
    var texto by remember { mutableStateOf("") }
    val busqueda = remember(texto) { interpretarBusqueda(texto) }
    val enMapa = remember(busqueda, aviones) { if (texto.isBlank()) emptyList() else buscarEnMapa(busqueda, aviones) { Rutas.de(it) } }
    var enMundo by remember { mutableStateOf<List<Avion>>(emptyList()) }
    var buscandoMundo by remember { mutableStateOf(false) }
    // Si es un código de vuelo y no está en el mapa, lo busca en todo el mundo
    LaunchedEffect(busqueda) {
        enMundo = emptyList()
        val b = busqueda as? Busqueda.Vuelo ?: return@LaunchedEffect
        kotlinx.coroutines.delay(600) // espera a que termines de escribir
        buscandoMundo = true
        enMundo = runCatching { Fuentes.buscarPorVuelo(b.codigos) }.getOrDefault(emptyList()).filter { m -> enMapa.none { it.hex == m.hex } }
        buscandoMundo = false
    }
    val aeropuertos = remember(texto, busqueda) {
        when (val b = busqueda) {
            is Busqueda.Vuelo -> emptyList()
            is Busqueda.RutaAB -> listOf(b.desde, b.hasta).flatMap { Aeropuertos.buscar(c, it, lat, lon).take(1) }
            is Busqueda.Texto -> Aeropuertos.buscar(c, texto, lat, lon)
        }
    }
    Surface(color = FONDO, modifier = Modifier.fillMaxSize()) {
        Column(Modifier.statusBarsPadding().navigationBarsPadding()) {
            Encabezado("Buscar", "Vuelo (AR1405), ruta (MDZ-AEP) o aeropuerto (MDZ, Mendoza)", cerrar)
            OutlinedTextField(
                value = texto, onValueChange = { texto = it },
                placeholder = { Text("AR1405 · MDZ-AEP · Mendoza") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            )
            LazyColumn(Modifier.fillMaxSize()) {
                val vuelos = enMapa + enMundo
                if (vuelos.isNotEmpty() || buscandoMundo) {
                    item { Text("VUELOS", color = GRIS, fontSize = 12.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 18.dp, top = 8.dp)) }
                }
                items(vuelos, key = { "v-" + it.hex }) { a -> FilaVuelo(a, enMapa.any { it.hex == a.hex }) { elegirAvion(a) } }
                if (buscandoMundo) item { Text("Buscando en todo el mundo…", color = GRIS, fontSize = 13.sp, modifier = Modifier.padding(18.dp)) }
                if (busqueda is Busqueda.Vuelo && !buscandoMundo && vuelos.isEmpty() && texto.length >= 4) item {
                    Text("Ese vuelo no está en el aire ahora (o ninguna antena lo ve).", color = GRIS, fontSize = 13.sp, modifier = Modifier.padding(18.dp))
                }
                if (busqueda is Busqueda.RutaAB && enMapa.isEmpty()) item {
                    Text("No hay aviones de esa ruta en la zona del mapa. Abrí el tablero de un aeropuerto para ver llegadas y salidas:", color = GRIS, fontSize = 13.sp, modifier = Modifier.padding(18.dp))
                }
                if (aeropuertos.isNotEmpty()) item {
                    Text(if (texto.isBlank()) "AEROPUERTOS MÁS CERCANOS AL MAPA" else "AEROPUERTOS", color = GRIS, fontSize = 12.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(start = 18.dp, top = 12.dp))
                }
                items(aeropuertos, key = { "a-" + (it.ap.icao ?: it.ap.codigo) }) { b ->
                    Row(
                        Modifier.fillMaxWidth().clickable { elegir(b.ap) }.padding(horizontal = 18.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(b.ap.codigo, color = AMARILLO, fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.width(64.dp))
                        Column(Modifier.weight(1f)) {
                            Text(b.ap.ciudad ?: "", color = Color.White, fontSize = 16.sp)
                            Text(b.ap.nombre ?: "", color = GRIS, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Text("${distanciaKm(lat, lon, b.ap.lat, b.ap.lon).toInt()} km", color = GRIS, fontSize = 12.sp)
                    }
                    HorizontalDivider(color = Color(0x22FFFFFF))
                }
            }
        }
    }
}

@Composable
private fun FilaVuelo(a: Avion, enMapa: Boolean, tocar: () -> Unit) {
    val r = Rutas.de(a.vuelo)
    Row(Modifier.fillMaxWidth().clickable(onClick = tocar).padding(horizontal = 18.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("✈", color = AMARILLO, fontSize = 22.sp, modifier = Modifier.width(40.dp))
        Column(Modifier.weight(1f)) {
            Text(listOfNotNull(a.vuelo, Modelos.aerolinea(a.vuelo)).joinToString(" · "), color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            Text(
                listOfNotNull(r?.texto, Modelos.buscar(a.tipo)?.nombre ?: a.tipo, a.matricula).joinToString(" · ").ifEmpty { "En vuelo" },
                color = GRIS, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis
            )
        }
        Text(if (enMapa) "en el mapa" else "lejos", color = if (enMapa) Color(0xFF81C784) else Color(0xFF4FC3F7), fontSize = 12.sp)
    }
    HorizontalDivider(color = Color(0x22FFFFFF))
}

@Composable
fun PanelTablero(ap: Aeropuerto, t: Tablero?, cerrar: () -> Unit, elegir: (Fila) -> Unit) {
    var pestaña by remember { mutableStateOf(0) }
    val hora = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }
    Surface(color = FONDO, modifier = Modifier.fillMaxSize()) {
        Column(Modifier.statusBarsPadding().navigationBarsPadding()) {
            Encabezado("${ap.codigo} · ${ap.ciudad ?: ""}", ap.nombre, cerrar)
            TabRow(selectedTabIndex = pestaña, containerColor = Color.Transparent, contentColor = AMARILLO) {
                Tab(pestaña == 0, { pestaña = 0 }, text = { Text("Llegadas (${t?.llegadas?.size ?: "…"})") })
                Tab(pestaña == 1, { pestaña = 1 }, text = { Text("Salidas (${t?.salidas?.size ?: "…"})") })
            }
            val filas = if (pestaña == 0) t?.llegadas else t?.salidas
            Box(Modifier.weight(1f)) {
                when {
                    t == null -> Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator(color = AMARILLO)
                        Text("Buscando aviones y rutas…", color = GRIS, modifier = Modifier.padding(top = 10.dp))
                    }
                    filas.isNullOrEmpty() -> Text(
                        if (pestaña == 0) "Ahora no hay aviones llegando que se vean desde acá." else "Ahora no hay aviones saliendo que se vean desde acá.",
                        color = GRIS, modifier = Modifier.align(Alignment.Center).padding(24.dp)
                    )
                    else -> LazyColumn(Modifier.fillMaxSize()) {
                        items(filas, key = { it.avion.hex }) { f -> FilaTablero(f, pestaña == 0, hora) { elegir(f) } }
                    }
                }
            }
            Text(
                "En vivo: muestra los aviones que se ven a unos 460 km del aeropuerto. Las horas son estimadas por posición y velocidad (hora de tu celu). Se actualiza cada 30 s. Tocá un vuelo para seguirlo.",
                color = GRIS, fontSize = 11.sp, modifier = Modifier.padding(14.dp)
            )
        }
    }
}

@Composable
private fun FilaTablero(f: Fila, llegada: Boolean, hora: SimpleDateFormat, tocar: () -> Unit) {
    val a = f.avion
    Row(
        Modifier.fillMaxWidth().clickable(onClick = tocar).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            f.horaMs?.let { hora.format(Date(it)) } ?: "--:--",
            color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.width(70.dp)
        )
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(a.vuelo ?: a.titulo, color = AMARILLO, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                (Modelos.aerolinea(a.vuelo) ?: a.operador)?.let {
                    Text("  $it", color = GRIS, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Text(
                (if (llegada) "Desde " else "Hacia ") + "${f.otro.corto} (${f.otro.codigo})",
                color = Color.White, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis
            )
            val modelo = Modelos.buscar(a.tipo)?.nombre ?: a.descripcion ?: a.tipo
            modelo?.let { Text(it + (a.matricula?.let { m -> " · $m" } ?: ""), color = GRIS, fontSize = 12.sp) }
        }
        val colorEstado = when {
            f.enTierra -> Color(0xFF66BB6A)
            f.estado.startsWith("Aterrizando") || f.estado.startsWith("Despegando") -> Color(0xFFFFA726)
            else -> Color(0xFF4FC3F7)
        }
        Text(
            f.estado, color = colorEstado, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.widthIn(max = 120.dp).background(colorEstado.copy(alpha = 0.15f), RoundedCornerShape(6.dp)).padding(6.dp)
        )
    }
    HorizontalDivider(color = Color(0x22FFFFFF))
}

@Composable
private fun ContenidoOpciones(c: Context, cerrar: () -> Unit) {
    val prefs = remember { c.getSharedPreferences("miradar", Context.MODE_PRIVATE) }
    var id by remember { mutableStateOf(prefs.getString("os_id", "") ?: "") }
    var secreto by remember { mutableStateOf(prefs.getString("os_secreto", "") ?: "") }
    var worker by remember { mutableStateOf(prefs.getString("worker", WORKER_DE_FABRICA) ?: "") }
    // el renglón de estado se actualiza solo cada 2 segundos
    var estado by remember { mutableStateOf(Fuentes.estadoOpenSky) }
    LaunchedEffect(Unit) { while (true) { kotlinx.coroutines.delay(2_000); estado = Fuentes.estadoOpenSky } }
    var openAip by remember { mutableStateOf(prefs.getString("openaip", "") ?: "") }
    run {
        run {
            Column(
                Modifier.padding(horizontal = 16.dp).verticalScroll(androidx.compose.foundation.rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("Cartas aeronáuticas (OpenAIP)", color = AMARILLO, fontWeight = FontWeight.Bold)
                Text(
                    if (BuildConfig.OPENAIP_KEY.isNotBlank()) "La app ya trae una clave incluida. Podés poner otra si querés."
                    else "Pegá tu clave de openaip.net para ver radiofaros y espacios aéreos.",
                    color = Color.White, fontSize = 13.sp
                )
                OutlinedTextField(openAip, { openAip = it.trim() }, label = { Text("Clave OpenAIP") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Button(onClick = {
                    prefs.edit().putString("openaip", openAip).apply()
                    cerrar()
                }, colors = ButtonDefaults.buttonColors(containerColor = AMARILLO, contentColor = Color(0xFF111111))) {
                    Text("Guardar clave", fontWeight = FontWeight.Bold)
                }
                HorizontalDivider(color = Color(0x22FFFFFF))
                Text("Servidor de Mi Radar (Worker de Cloudflare)", color = AMARILLO, fontWeight = FontWeight.Bold)
                Text("Se usa para buscar el origen y destino de los vuelos (rutas) con memoria compartida. Si falla, la app sigue andando directo.", color = Color.White, fontSize = 13.sp)
                OutlinedTextField(worker, { worker = it.trim() }, label = { Text("https://….workers.dev") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Button(onClick = {
                    prefs.edit().putString("worker", worker).apply()
                    Fuentes.usarWorker(worker)
                    cerrar()
                }, colors = ButtonDefaults.buttonColors(containerColor = AMARILLO, contentColor = Color(0xFF111111))) {
                    Text("Guardar servidor", fontWeight = FontWeight.Bold)
                }
                HorizontalDivider(color = Color(0x22FFFFFF))
                Text("Cuenta OpenSky propia (opcional)", color = AMARILLO, fontWeight = FontWeight.Bold)
                Text(
                    if (BuildConfig.OPENSKY_ID.isNotBlank()) "La app ya trae una cuenta incluida. Cargá una propia solo si querés tus propios créditos."
                    else "Esta versión no trae cuenta incluida: sin cuenta, OpenSky se consulta cada 3 minutos.",
                    color = Color.White, fontSize = 13.sp
                )
                Text(
                    "1. Registrate gratis en opensky-network.org\n2. Entrá a My OpenSky → Account\n3. Creá un \"API client\" y copiá acá el client_id y el client_secret.\n\nQuedan guardados solo en este celular.",
                    color = Color.White, fontSize = 14.sp
                )
                OutlinedTextField(id, { id = it.trim() }, label = { Text("client_id") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(secreto, { secreto = it.trim() }, label = { Text("client_secret") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(onClick = {
                        prefs.edit().putString("os_id", id).putString("os_secreto", secreto).apply()
                        Fuentes.usarCuentaOpenSky(id, secreto)
                        cerrar()
                    }, colors = ButtonDefaults.buttonColors(containerColor = AMARILLO, contentColor = Color(0xFF111111))) {
                        Text("Guardar", fontWeight = FontWeight.Bold)
                    }
                    OutlinedButton(onClick = {
                        prefs.edit().remove("os_id").remove("os_secreto").apply()
                        Fuentes.usarCuentaOpenSky(BuildConfig.OPENSKY_ID, BuildConfig.OPENSKY_SECRETO) // vuelve a la de la app
                        id = ""; secreto = ""
                    }) { Text("Borrar cuenta") }
                }
                Text(
                    estado ?: "Sin cuenta: OpenSky se consulta cada 3 minutos.",
                    color = GRIS, fontSize = 13.sp
                )
            }
        }
    }
}

@Composable
fun PanelAjustes(c: Context, aj: Ajustes, cambiar: (Ajustes) -> Unit, cerrar: () -> Unit) {
    var pestaña by remember { mutableStateOf(0) }
    Surface(color = FONDO, modifier = Modifier.fillMaxSize()) {
        Column(Modifier.statusBarsPadding().navigationBarsPadding()) {
            Encabezado("Ajustes", null, cerrar)
            TabRow(selectedTabIndex = pestaña, containerColor = Color.Transparent, contentColor = AMARILLO) {
                Tab(pestaña == 0, { pestaña = 0 }, text = { Text("Mapa") })
                Tab(pestaña == 1, { pestaña = 1 }, text = { Text("Visibilidad") })
                Tab(pestaña == 2, { pestaña = 2 }, text = { Text("Opciones") })
            }
            Box(Modifier.weight(1f)) {
                when (pestaña) {
                    0 -> PestañaMapa(aj, cambiar)
                    1 -> PestañaVisibilidad(aj, cambiar)
                    else -> Column(Modifier.padding(top = 12.dp)) { ContenidoOpciones(c, cerrar) }
                }
            }
        }
    }
}

@Composable
private fun Titulo(t: String, sub: String? = null) {
    Text(t.uppercase(), color = GRIS, fontWeight = FontWeight.Bold, fontSize = 13.sp, modifier = Modifier.padding(top = 18.dp, bottom = 4.dp))
    sub?.let { Text(it, color = Color.White, fontSize = 13.sp, modifier = Modifier.padding(bottom = 8.dp)) }
}

@Composable
private fun Interruptor(texto: String, sub: String?, valor: Boolean, cambiar: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clickable { cambiar(!valor) }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(texto, color = Color.White, fontSize = 16.sp)
            sub?.let { Text(it, color = GRIS, fontSize = 12.sp) }
        }
        Switch(valor, cambiar, colors = SwitchDefaults.colors(checkedTrackColor = AMARILLO, checkedThumbColor = Color(0xFF111111)))
    }
}

@Composable
private fun PestañaMapa(aj: Ajustes, cambiar: (Ajustes) -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(androidx.compose.foundation.rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp)) {
        Titulo("Tipo de mapa")
        TipoMapa.entries.chunked(3).forEach { fila ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 8.dp)) {
                fila.forEach { t -> Miniatura(t, t == aj.tipo, Modifier.weight(1f)) { cambiar(aj.copy(tipo = t)) } }
            }
        }

        Titulo("Etiquetas de avión", "Se muestran cuando hay menos de 80 aviones en pantalla.")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Etiquetas.entries.forEach { e ->
                val sel = e == aj.etiquetas
                Box(
                    Modifier.weight(1f).height(64.dp)
                        .background(if (sel) AMARILLO else Color(0x22FFFFFF), RoundedCornerShape(10.dp))
                        .clickable { cambiar(aj.copy(etiquetas = e)) },
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(when (e) { Etiquetas.NINGUNA -> "✈"; Etiquetas.AEROLINEA -> "✈ LATAM"; Etiquetas.TEXTO -> "✈ MDZ-AEP" },
                            color = if (sel) Color(0xFF111111) else Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        Text(e.nombre, color = if (sel) Color(0xFF111111) else GRIS, fontSize = 11.sp)
                    }
                }
            }
        }

        Titulo("Brillo del mapa")
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("🌑", fontSize = 18.sp)
            Slider(
                value = aj.brillo, onValueChange = { cambiar(aj.copy(brillo = it)) }, valueRange = 0.3f..1f,
                modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = AMARILLO)
            )
            Text("☀", fontSize = 20.sp, color = Color.White)
        }

        Titulo("Capas")
        Interruptor("Línea de día y noche", "Oscurece donde ya es de noche (calculado con la posición del sol)", aj.diaNoche) { cambiar(aj.copy(diaNoche = it)) }
        Interruptor("Límites ATC (FIR)", "Regiones de control aéreo, como SAMF Mendoza", aj.fir) { cambiar(aj.copy(fir = it)) }
        Interruptor("Cartas aeronáuticas (OpenAIP)", "Radiofaros, espacios aéreos y puntos de notificación", aj.cartas) { cambiar(aj.copy(cartas = it)) }
        Interruptor("Indicadores de aeropuertos", null, aj.aeropuertos) { cambiar(aj.copy(aeropuertos = it)) }
        Interruptor("Mostrar mi ubicación", "Punto azul donde estás", aj.ubicacion) { cambiar(aj.copy(ubicacion = it)) }
        Interruptor("Satélites en vivo", "Estación Espacial, Tiangong y otras naves tripuladas (datos de CelesTrak)", aj.satelites) { cambiar(aj.copy(satelites = it)) }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun Miniatura(t: TipoMapa, sel: Boolean, modifier: Modifier, tocar: () -> Unit) {
    var img by remember(t) { mutableStateOf<android.graphics.Bitmap?>(null) }
    LaunchedEffect(t) { img = Fotos.imagen(t.urlMiniatura()) }
    Box(
        modifier.aspectRatio(1f).clip(RoundedCornerShape(10.dp))
            .background(Color(0x22FFFFFF))
            .then(if (sel) Modifier.border(3.dp, AMARILLO, RoundedCornerShape(10.dp)) else Modifier)
            .clickable(onClick = tocar)
    ) {
        img?.let {
            androidx.compose.foundation.Image(
                bitmap = it.asImageBitmap(), contentDescription = t.nombre,
                contentScale = androidx.compose.ui.layout.ContentScale.Crop, modifier = Modifier.fillMaxSize(),
                colorFilter = t.tinte?.let { m -> ColorFilter.colorMatrix(androidx.compose.ui.graphics.ColorMatrix(m.copyOf().also { a -> for (k in listOf(4, 9, 14, 19)) a[k] = a[k] }) ) }
            )
        }
        Text(
            t.nombre, color = if (sel) Color(0xFF111111) else Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp,
            modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                .background(if (sel) AMARILLO else Color(0x99000000)).padding(vertical = 4.dp),
            textAlign = androidx.compose.ui.text.style.TextAlign.Center
        )
    }
}

@Composable
private fun PestañaVisibilidad(aj: Ajustes, cambiar: (Ajustes) -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(androidx.compose.foundation.rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp)) {
        Titulo("Qué aviones mostrar")
        Interruptor("Aviones en tierra", "Estacionados o carreteando en los aeropuertos", aj.enTierra) { cambiar(aj.copy(enTierra = it)) }
        Interruptor("Avionetas y livianos", "Cessna, Piper, Pilatus y similares", aj.livianos) { cambiar(aj.copy(livianos = it)) }
        Interruptor("Militares", null, aj.militares) { cambiar(aj.copy(militares = it)) }
        Interruptor("Posiciones estimadas (OpenSky)", "Aviones que se mueven por cálculo entre consulta y consulta", aj.estimados) { cambiar(aj.copy(estimados = it)) }

        Titulo("Altura mínima", if (aj.altMinM == 0) "Mostrar todos" else "Solo aviones por encima de ${"%,d".format(aj.altMinM).replace(',', '.')} m")
        Slider(
            value = aj.altMinM.toFloat(), onValueChange = { cambiar(aj.copy(altMinM = (it / 500).toInt() * 500)) },
            valueRange = 0f..10_000f, colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = AMARILLO)
        )
        Text("El avión que estás siguiendo o tocaste se muestra siempre.", color = GRIS, fontSize = 12.sp, modifier = Modifier.padding(top = 12.dp))
        Spacer(Modifier.height(24.dp))
    }
}
