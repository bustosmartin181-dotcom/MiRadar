package com.miradar.app

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

private val FONDO_X = Color(0xF70B1520)
private val GRIS_X = Color(0xFF90A4AE)
private val CELESTE = Color(0xFF00E5FF)
private val ROJO = Color(0xFFFF1744)
private val VERDE = Color(0xFF9CCC65)

/** "Hoy 21:14", "Mañana 06:02" o "Jue 21:14". */
fun diaYHora(ms: Long, ahora: Long = System.currentTimeMillis()): String {
    val c1 = Calendar.getInstance().apply { timeInMillis = ahora }
    val c2 = Calendar.getInstance().apply { timeInMillis = ms }
    val dias = ((c2.apply { set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0) }.timeInMillis -
        c1.apply { set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0) }.timeInMillis) / 86_400_000L).toInt()
    val hora = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(ms))
    val dia = when (dias) {
        0 -> "Hoy"
        1 -> "Mañana"
        else -> SimpleDateFormat("EEE d", Locale("es", "AR")).format(Date(ms)).replaceFirstChar { it.uppercase() }
    }
    return "$dia $hora"
}

/** Ficha de un satélite: dónde está y cuándo pasa por arriba tuyo. */
@Composable
fun FichaSatelite(
    sat: Sgp4, ahora: Long, lat: Double, lon: Double, enMendoza: Boolean,
    avisoOn: Boolean, alternarAviso: () -> Unit, cerrar: () -> Unit,
) {
    val e = sat.e
    val pt = remember(sat, ahora) { sat.en(ahora)?.let { Geo.puntoDebajo(it, ahora) } }
    // los pasos se recalculan cada 10 minutos o si te moviste
    val clave = Triple(e.norad, (lat * 10).toInt() * 1000 + (lon * 10).toInt(), ahora / 600_000L)
    val pasos by produceState<List<Paso>?>(null, clave) {
        value = withContext(Dispatchers.Default) { runCatching { Pasos.buscar(sat, lat, lon, ahora, horas = 72, max = 8) }.getOrDefault(emptyList()) }
    }
    Surface(
        color = FONDO_X, shape = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp),
        modifier = Modifier.fillMaxWidth().heightIn(max = 460.dp)
    ) {
        Column(Modifier.navigationBarsPadding().padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("🛰 " + nombreSatelite(e), color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 2)
                    Text("Satélite N.º ${e.norad} · da una vuelta a la Tierra cada ${e.minutosPorVuelta.toInt()} min", color = GRIS_X, fontSize = 12.sp)
                }
                IconButton(onClick = cerrar) { Icon(Icons.Filled.Close, "Cerrar", tint = Color.White) }
            }
            pt?.let {
                Row(Modifier.padding(vertical = 8.dp)) {
                    DatoX("Altura", "${it.altKm.toInt()} km", Modifier.weight(1f))
                    DatoX("Velocidad", "%,d km/h".format(it.velKmh.toInt()).replace(',', '.'), Modifier.weight(1f))
                    DatoX("Ahora sobre", "%.1f°, %.1f°".format(it.lat, it.lon), Modifier.weight(1f))
                }
            } ?: Text("Los datos de este satélite están viejos o ya cayó.", color = GRIS_X, fontSize = 13.sp)

            Text(
                (if (enMendoza) "PRÓXIMOS PASOS SOBRE MENDOZA" else "PRÓXIMOS PASOS SOBRE VOS").plus(" (3 DÍAS)"),
                color = GRIS_X, fontSize = 12.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 4.dp, bottom = 4.dp)
            )
            when {
                pasos == null -> Text("Calculando…", color = GRIS_X, fontSize = 13.sp)
                pasos!!.isEmpty() -> Text("No pasa por arriba tuyo en los próximos 3 días.", color = GRIS_X, fontSize = 13.sp)
                else -> LazyColumn(Modifier.weight(1f, fill = false)) {
                    items(pasos!!) { p ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(diaYHora(p.inicioMs, ahora) + " · hasta ${p.elevMax.toInt()}°", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                                Text("De ${rumboCorto(p.azInicio)} a ${rumboCorto(p.azFin)} · dura ${((p.finMs - p.inicioMs) / 60_000L).coerceAtLeast(1)} min · ${Satelites.altura(p.elevMax)}",
                                    color = GRIS_X, fontSize = 12.sp)
                            }
                            if (p.visible) Text("👀 se ve", color = CELESTE, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                            else Text("no se ve", color = GRIS_X, fontSize = 12.sp)
                        }
                        HorizontalDivider(color = Color(0x22FFFFFF))
                    }
                }
            }
            Text("\"Se ve\" = vos de noche y el satélite iluminado por el sol: parece una estrella que se mueve rápido.",
                color = GRIS_X, fontSize = 11.sp, modifier = Modifier.padding(top = 6.dp))
            Row(
                Modifier.fillMaxWidth().padding(top = 8.dp).clickable(onClick = alternarAviso).padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Avisarme 5 min antes", color = Color.White, fontSize = 15.sp)
                    Text("Solo cuando se vea bien (de noche y alto en el cielo)", color = GRIS_X, fontSize = 12.sp)
                }
                Switch(avisoOn, { alternarAviso() }, colors = SwitchDefaults.colors(checkedTrackColor = CELESTE, checkedThumbColor = Color(0xFF111111)))
            }
        }
    }
}

@Composable
private fun DatoX(rotulo: String, valor: String, modifier: Modifier) {
    Column(modifier) {
        Text(rotulo, color = GRIS_X, fontSize = 11.sp)
        Text(valor, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
    }
}

/** Panel "En el mundo ahora": emergencias y militares volando en todo el planeta. */
@Composable
fun PanelMundo(lat: Double, lon: Double, cerrar: () -> Unit, elegir: (Avion) -> Unit) {
    var pestaña by remember { mutableStateOf(0) }
    var recargar by remember { mutableStateOf(0) }
    var emergencias by remember { mutableStateOf<List<Avion>?>(null) }
    var militares by remember { mutableStateOf<List<Avion>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(pestaña, recargar) {
        error = null
        runCatching {
            if (pestaña == 0) { emergencias = null; emergencias = ordenarEmergencias(Fuentes.emergenciasMundo(), lat, lon) }
            else { militares = null; militares = ordenarMilitares(Fuentes.militaresMundo(), lat, lon) }
        }.onFailure { error = it.message ?: "Sin conexión" }
    }
    Surface(color = FONDO_X, modifier = Modifier.fillMaxSize()) {
        Column(Modifier.statusBarsPadding().navigationBarsPadding()) {
            Row(Modifier.fillMaxWidth().padding(start = 18.dp, end = 6.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("En el mundo ahora", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                    Text("Tocá un avión para ir a verlo en el mapa", color = GRIS_X, fontSize = 13.sp)
                }
                TextButton(onClick = { recargar++ }) { Text("Actualizar", color = CELESTE) }
                IconButton(onClick = cerrar) { Icon(Icons.Filled.Close, "Cerrar", tint = Color.White) }
            }
            TabRow(selectedTabIndex = pestaña, containerColor = Color.Transparent, contentColor = Color.White) {
                Tab(pestaña == 0, { pestaña = 0 }, text = { Text("🚨 Emergencias") })
                Tab(pestaña == 1, { pestaña = 1 }, text = { Text("🎖 Militares") })
            }
            val lista = if (pestaña == 0) emergencias else militares
            when {
                error != null -> Text(error!!, color = Color(0xFFFF8A80), modifier = Modifier.padding(18.dp))
                lista == null -> Text("Buscando en todo el mundo…", color = GRIS_X, modifier = Modifier.padding(18.dp))
                lista.isEmpty() && pestaña == 0 -> Text("Ahora no hay ningún avión declarando emergencia. ¡Mejor así!", color = GRIS_X, modifier = Modifier.padding(18.dp))
                lista.isEmpty() -> Text("No se encontraron militares en vuelo.", color = GRIS_X, modifier = Modifier.padding(18.dp))
                else -> LazyColumn(Modifier.fillMaxSize()) {
                    item {
                        Text(
                            if (pestaña == 0) "${lista.size} con emergencia · los más graves primero"
                            else "${lista.size} militares en vuelo · los más cercanos primero",
                            color = GRIS_X, fontSize = 12.sp, modifier = Modifier.padding(start = 18.dp, top = 10.dp, bottom = 4.dp)
                        )
                    }
                    items(lista, key = { it.hex }) { a -> FilaMundo(a, lat, lon) { elegir(a) } }
                }
            }
        }
    }
}

@Composable
private fun FilaMundo(a: Avion, lat: Double, lon: Double, tocar: () -> Unit) {
    val emer = a.emergencia
    Row(Modifier.fillMaxWidth().clickable(onClick = tocar).padding(horizontal = 18.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(if (emer != null) "🚨" else "🎖", fontSize = 22.sp, modifier = Modifier.width(40.dp))
        Column(Modifier.weight(1f)) {
            Text(listOfNotNull(a.titulo, Modelos.aerolinea(a.vuelo) ?: a.operador).joinToString(" · "),
                color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            emer?.let {
                Text("${a.squawk} · $it", color = ROJO, fontSize = 13.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(vertical = 2.dp).background(Color(0x22FF1744), RoundedCornerShape(4.dp)).padding(horizontal = 4.dp))
            }
            Text(
                listOfNotNull(Modelos.buscar(a.tipo)?.nombre ?: a.descripcion ?: a.tipo, a.matricula, a.pais,
                    a.altitudMetros?.let { "%,d m".format(it).replace(',', '.') }).joinToString(" · ").ifEmpty { "En vuelo" },
                color = GRIS_X, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis
            )
        }
        val km = distanciaKm(lat, lon, a.lat, a.lon).toInt()
        Text(if (km < 1000) "$km km" else "%,d km".format(km).replace(',', '.'), color = if (emer != null) ROJO else VERDE, fontSize = 12.sp)
    }
    HorizontalDivider(color = Color(0x22FFFFFF))
}
