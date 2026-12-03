package com.miradar.app

import android.content.Context
import kotlin.math.roundToInt

/** Aeropuerto de la base (OurAirports, dominio público), con un dato extra: si es grande. */
data class Base(val ap: Aeropuerto, val grande: Boolean)

object Aeropuertos {
    @Volatile private var lista: List<Base>? = null

    fun parsear(texto: String): List<Base> = texto.lineSequence().mapNotNull { l ->
        val p = l.split(';')
        if (p.size < 8) return@mapNotNull null
        val lat = p[3].toDoubleOrNull() ?: return@mapNotNull null
        val lon = p[4].toDoubleOrNull() ?: return@mapNotNull null
        Base(Aeropuerto(p[0].ifEmpty { null }, p[1].ifEmpty { null }, p[6].ifEmpty { null }, p[5], lat, lon, p[7]), p[2] == "G")
    }.toList()

    fun todos(c: Context): List<Base> = lista ?: synchronized(this) {
        lista ?: parsear(c.assets.open("aeropuertos.csv").bufferedReader().use { it.readText() }).also { lista = it }
    }

    /** Los que entran en lo que se ve del mapa. Alejado: solo los grandes. */
    fun visibles(c: Context, norte: Double, sur: Double, este: Double, oeste: Double, zoom: Double): List<Base> =
        todos(c).filter { b ->
            (zoom >= 6.0 || b.grande) && b.ap.lat in sur..norte &&
                (if (oeste <= este) b.ap.lon in oeste..este else b.ap.lon >= oeste || b.ap.lon <= este)
        }.take(150)

    /** Busca por código (MDZ, SAME), ciudad o nombre. Sin texto: los más cercanos al punto. */
    fun buscar(c: Context, texto: String, lat: Double, lon: Double): List<Base> {
        val t = texto.trim().lowercase()
        val base = todos(c)
        val filtrados = if (t.isEmpty()) base else base.filter { b ->
            b.ap.iata?.lowercase() == t || b.ap.icao?.lowercase() == t ||
                (b.ap.ciudad?.lowercase()?.contains(t) == true) || (b.ap.nombre?.lowercase()?.contains(t) == true)
        }
        return filtrados.sortedWith(
            compareBy<Base>({ if (it.ap.iata?.lowercase() == t) 0 else 1 }, { distanciaKm(lat, lon, it.ap.lat, it.ap.lon) })
        ).take(30)
    }
}

fun mismoAeropuerto(a: Aeropuerto, b: Aeropuerto): Boolean =
    (a.iata != null && a.iata == b.iata) || (a.icao != null && a.icao == b.icao)

/** Una fila del tablero de llegadas o salidas. */
data class Fila(
    val avion: Avion,
    val otro: Aeropuerto,      // de dónde viene (llegadas) o adónde va (salidas)
    val horaMs: Long?,         // llegada estimada o despegue estimado
    val estado: String,
    val enTierra: Boolean,
)

data class Tablero(val llegadas: List<Fila>, val salidas: List<Fila>)

/**
 * Arma el tablero en vivo: con la posición, la velocidad y la ruta de cada avión
 * calcula quién está por llegar y quién acaba de salir.
 */
fun armarTablero(ap: Aeropuerto, aviones: List<Avion>, rutaDe: (String?) -> Ruta?, ahoraMs: Long): Tablero {
    val llegadas = ArrayList<Fila>()
    val salidas = ArrayList<Fila>()
    for (a in aviones) {
        val r = rutaDe(a.vuelo) ?: continue
        val dist = distanciaKm(a.lat, a.lon, ap.lat, ap.lon)
        val kmh = a.velocidadKmh?.takeIf { it > 100 }
        if (mismoAeropuerto(r.destino, ap)) {
            when {
                a.enTierra && dist < 8 -> llegadas += Fila(a, r.origen, null, "Aterrizó", true)
                a.enTierra -> {}
                else -> {
                    val min = kmh?.let { (dist / it * 60).roundToInt() }
                    val estado = when {
                        dist < 25 && (a.altitudMetros ?: 9999) < 2500 -> "Aterrizando"
                        min != null -> "En vuelo · llega en ${horasMin(min)}"
                        else -> "En vuelo"
                    }
                    llegadas += Fila(a, r.origen, min?.let { ahoraMs + it * 60_000L }, estado, false)
                }
            }
        } else if (mismoAeropuerto(r.origen, ap)) {
            when {
                a.enTierra && dist < 8 -> salidas += Fila(a, r.destino, null, "En plataforma", true)
                a.enTierra -> {}
                else -> {
                    val hace = kmh?.let { (dist / it * 60).roundToInt() }
                    val estado = when {
                        dist < 25 && (a.altitudMetros ?: 9999) < 2500 -> "Despegando"
                        hace != null -> "Despegó hace ${horasMin(hace)}"
                        else -> "En vuelo"
                    }
                    salidas += Fila(a, r.destino, hace?.let { ahoraMs - it * 60_000L }, estado, false)
                }
            }
        }
    }
    return Tablero(
        llegadas.sortedWith(compareBy({ !it.enTierra }, { it.horaMs ?: Long.MAX_VALUE })),
        salidas.sortedWith(compareBy({ !it.enTierra }, { -(it.horaMs ?: 0L) })),
    )
}
