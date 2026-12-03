package com.miradar.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class AeropuertosTest {
    private val base by lazy { Aeropuertos.parsear(File("src/main/assets/aeropuertos.csv").readText()) }
    private val mdz get() = base.first { it.ap.iata == "MDZ" }.ap
    private val aep get() = base.first { it.ap.iata == "AEP" }.ap
    private val scl get() = base.first { it.ap.iata == "SCL" }.ap

    private fun avion(hex: String, vuelo: String, lat: Double, lon: Double, altM: Int, kmh: Int?, tierra: Boolean = false) =
        Avion(hex, vuelo, null, "B738", null, null, lat, lon, (altM / 0.3048).toInt(), tierra, kmh?.let { it / 1.852 }, 90.0, 0, null, false)

    @Test fun base_de_aeropuertos_completa() {
        assertTrue("hay ${base.size}", base.size > 3000)
        assertEquals("SAME", mdz.icao)
        assertEquals("Mendoza", mdz.ciudad)
        assertTrue(base.first { it.ap.iata == "EZE" }.grande)
        assertEquals(-32.8317, mdz.lat, 0.001)
    }

    @Test fun mismo_aeropuerto_por_iata_o_icao() {
        assertTrue(mismoAeropuerto(mdz, Aeropuerto(null, "SAME", null, null, 0.0, 0.0, null)))
        assertTrue(mismoAeropuerto(mdz, Aeropuerto("MDZ", null, null, null, 0.0, 0.0, null)))
        assertTrue(!mismoAeropuerto(mdz, aep))
    }

    @Test fun tablero_de_mendoza() {
        val rutas = mapOf(
            "ARG1401" to Ruta("ARG1401", listOf(aep, mdz)),  // llega a MDZ
            "ARG1405" to Ruta("ARG1405", listOf(mdz, aep)),  // sale de MDZ
            "LXP100" to Ruta("LXP100", listOf(scl, mdz)),    // ya aterrizó
            "JAT500" to Ruta("JAT500", listOf(scl, aep)),    // no tiene que ver con MDZ
        )
        val ahora = 1_000_000_000_000L
        val aviones = listOf(
            avion("a", "ARG1401", -33.0, -67.0, 9000, 800),      // ~170 km al este, a 800 km/h
            avion("b", "ARG1405", -32.9, -68.3, 3000, 600),      // despegó hace poco
            avion("c", "LXP100", -32.832, -68.79, 0, 20, tierra = true),
            avion("d", "JAT500", -33.0, -66.0, 10000, 850),
            avion("e", "SIN0RUTA", -32.9, -68.8, 3000, 500),
        )
        val t = armarTablero(mdz, aviones, { rutas[it] }, ahora)
        assertEquals(listOf("LXP100", "ARG1401"), t.llegadas.map { it.avion.vuelo })
        assertEquals("Aterrizó", t.llegadas[0].estado)
        val llega = t.llegadas[1]
        assertEquals("AEP", llega.otro.iata)
        val min = (llega.horaMs!! - ahora) / 60_000
        assertTrue("llega en $min min", min in 11..15)
        assertTrue(llega.estado, llega.estado.startsWith("En vuelo · llega en"))
        assertEquals(listOf("ARG1405"), t.salidas.map { it.avion.vuelo })
        assertTrue(t.salidas[0].horaMs!! < ahora)
        assertEquals("AEP", t.salidas[0].otro.iata)
    }

    @Test fun aterrizando_cuando_esta_cerca_y_bajo() {
        val r = mapOf("ARG1401" to Ruta("ARG1401", listOf(aep, mdz)))
        val t = armarTablero(mdz, listOf(avion("a", "ARG1401", -32.9, -68.65, 1200, 300)), { r[it] }, 0L)
        assertEquals("Aterrizando", t.llegadas.single().estado)
    }

    @Test fun worker_solo_acepta_https() {
        Fuentes.usarWorker("http://inseguro.com")
        assertNull(Fuentes.urlWorker)
        Fuentes.usarWorker(" https://miradar.ejemplo.workers.dev/ ")
        assertEquals("https://miradar.ejemplo.workers.dev", Fuentes.urlWorker)
        Fuentes.usarWorker(null)
        assertNull(Fuentes.urlWorker)
    }
}
