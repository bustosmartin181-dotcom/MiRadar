package com.miradar.app

import android.content.Context
import androidx.compose.foundation.background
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
fun PanelBuscador(c: Context, lat: Double, lon: Double, cerrar: () -> Unit, elegir: (Aeropuerto) -> Unit) {
    var texto by remember { mutableStateOf("") }
    val lista = remember(texto) { Aeropuertos.buscar(c, texto, lat, lon) }
    Surface(color = FONDO, modifier = Modifier.fillMaxSize()) {
        Column(Modifier.statusBarsPadding().navigationBarsPadding()) {
            Encabezado("Aeropuertos", "Tocá uno para ver sus llegadas y salidas", cerrar)
            OutlinedTextField(
                value = texto, onValueChange = { texto = it },
                placeholder = { Text("Código (MDZ, SCL) o ciudad") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            )
            if (texto.isBlank()) Text("Los más cercanos al mapa", color = GRIS, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 18.dp))
            LazyColumn(Modifier.fillMaxSize()) {
                items(lista, key = { it.ap.icao ?: it.ap.codigo }) { b ->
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
fun PanelCuenta(c: Context, cerrar: () -> Unit) {
    val prefs = remember { c.getSharedPreferences("miradar", Context.MODE_PRIVATE) }
    var id by remember { mutableStateOf(prefs.getString("os_id", "") ?: "") }
    var secreto by remember { mutableStateOf(prefs.getString("os_secreto", "") ?: "") }
    var worker by remember { mutableStateOf(prefs.getString("worker", WORKER_DE_FABRICA) ?: "") }
    // el renglón de estado se actualiza solo cada 2 segundos
    var estado by remember { mutableStateOf(Fuentes.estadoOpenSky) }
    LaunchedEffect(Unit) { while (true) { kotlinx.coroutines.delay(2_000); estado = Fuentes.estadoOpenSky } }
    Surface(color = FONDO, modifier = Modifier.fillMaxSize()) {
        Column(Modifier.statusBarsPadding().navigationBarsPadding().padding(bottom = 16.dp)) {
            Encabezado("Ajustes", "Servidor propio (Worker) y cuenta OpenSky", cerrar)
            Column(
                Modifier.padding(horizontal = 16.dp).verticalScroll(androidx.compose.foundation.rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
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
