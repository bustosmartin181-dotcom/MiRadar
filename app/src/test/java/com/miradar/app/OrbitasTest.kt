package com.miradar.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Los valores de referencia salen de la librería oficial sgp4 (Python, de Vallado/Rhodes)
 * y de Skyfield, con los mismos datos.
 */
class OrbitasTest {
    private val issJson = """[{"OBJECT_NAME":"ISS (ZARYA)","NORAD_CAT_ID":25544,"EPOCH":"2008-09-20T12:25:40.104191",
        "MEAN_MOTION":15.72125391,"ECCENTRICITY":0.0006703,"INCLINATION":51.6416,"RA_OF_ASC_NODE":247.4627,
        "ARG_OF_PERICENTER":130.536,"MEAN_ANOMALY":325.0288,"BSTAR":-1.1606e-05},
        {"OBJECT_NAME":"VANGUARD 1","NORAD_CAT_ID":5,"EPOCH":"2000-06-27T18:50:19.733568",
        "MEAN_MOTION":10.82419157,"ECCENTRICITY":0.1859667,"INCLINATION":34.2682,"RA_OF_ASC_NODE":348.7242,
        "ARG_OF_PERICENTER":331.7664,"MEAN_ANOMALY":19.3264,"BSTAR":2.8098e-05},
        {"OBJECT_NAME":"SATELITE GEO","NORAD_CAT_ID":99999,"EPOCH":"2026-01-01T00:00:00",
        "MEAN_MOTION":1.0027,"ECCENTRICITY":0.0001,"INCLINATION":0.05,"RA_OF_ASC_NODE":0,
        "ARG_OF_PERICENTER":0,"MEAN_ANOMALY":0,"BSTAR":0}]"""

    private val lista = Omm.parsear(issJson)
    private val iss = Sgp4(lista.first { it.norad == 25544 })

    private fun cerca(esperado: DoubleArray, s: Estado, tolKm: Double) {
        assertEquals(esperado[0], s.x, tolKm)
        assertEquals(esperado[1], s.y, tolKm)
        assertEquals(esperado[2], s.z, tolKm)
    }

    @Test fun leeCelesTrakYDescartaLosLejanos() {
        assertEquals(2, lista.size) // el geoestacionario queda afuera
        assertEquals(Omm.epocaAMs("2008-09-20T12:25:40.104191"), lista[0].epocaMs)
        assertEquals(1221913540104L, lista[0].epocaMs)
    }

    @Test fun issIgualQueLaLibreriaOficial() {
        cerca(doubleArrayOf(4083.902463520656, -993.6319996058096, 5243.603665370765), iss.propagar(0.0)!!, 0.001)
        cerca(doubleArrayOf(-4133.794277857076, -4683.1646974651, -2526.66187094238), iss.propagar(60.0)!!, 0.001)
        cerca(doubleArrayOf(2748.401544598741, -3564.8924045783733, 4992.448308873714), iss.propagar(360.0)!!, 0.001)
        cerca(doubleArrayOf(-3199.1193019953403, -5925.83889519452, -104.28388301035332), iss.propagar(1440.0)!!, 0.001)
        assertEquals(7.66, iss.propagar(0.0)!!.velocidadKms, 0.05)
    }

    @Test fun orbitaExcentricaIgualQueLaLibreriaOficial() {
        val v = Sgp4(lista.first { it.norad == 5 })
        cerca(doubleArrayOf(7022.465292664064, -1400.0829675535551, 0.03995155416521326), v.propagar(0.0)!!, 0.001)
        cerca(doubleArrayOf(-7154.031202015707, -3783.176825036568, -3536.1941229422155), v.propagar(360.0)!!, 0.001)
        cerca(doubleArrayOf(-938.559239429339, -6268.187488313942, -4294.029247511629), v.propagar(1440.0)!!, 0.001)
        cerca(doubleArrayOf(-9060.473735694444, 4658.709525022637, 813.6867315341166), v.propagar(4320.0)!!, 0.001)
    }

    @Test fun puntoDebajoComoSkyfield() {
        val ep = lista[0].epocaMs
        val p0 = Geo.puntoDebajo(iss.en(ep)!!, ep)
        assertEquals(51.4636, p0.lat, 0.05); assertEquals(160.1452, p0.lon, 0.05); assertEquals(355.10, p0.altKm, 0.5)
        val t1 = ep + 60 * 60_000L
        val p1 = Geo.puntoDebajo(iss.en(t1)!!, t1)
        assertEquals(-22.1494, p1.lat, 0.05); assertEquals(27.3442, p1.lon, 0.05)
    }

    @Test fun pasosSobreMendozaComoSkyfield() {
        val ep = lista[0].epocaMs
        val pasos = Pasos.buscar(iss, -32.8895, -68.8458, ep, horas = 36, elevMin = 10.0)
        // Skyfield: 17:51:39 → máx 17,04° a las 17:53:46 → 17:55:52 (UTC, 20/09/2008)
        val p = pasos[0]
        assertEquals(Omm.epocaAMs("2008-09-20T17:51:39").toDouble(), p.inicioMs.toDouble(), 6_000.0)
        assertEquals(Omm.epocaAMs("2008-09-20T17:55:52").toDouble(), p.finMs.toDouble(), 6_000.0)
        assertEquals(17.04, p.elevMax, 0.3)
        assertEquals(189.6, p.azInicio, 1.5)
        assertEquals(101.4, p.azFin, 1.5)
        // segundo paso: máx 31,18° hacia el noroeste
        assertEquals(31.18, pasos[1].elevMax, 0.3)
        assertEquals(Omm.epocaAMs("2008-09-20T19:29:10").toDouble(), pasos[1].maxMs.toDouble(), 6_000.0)
        assertEquals(5, pasos.size)
        assertEquals(59.85, pasos[4].elevMax, 0.3)
    }

    @Test fun solYSombra() {
        // 20/09/2008 17:53 UTC = 14:53 en Mendoza: es de día, no se ve a simple vista
        val t = Omm.epocaAMs("2008-09-20T17:53:46")
        assertTrue(Geo.elevacionSol(-32.8895, -68.8458, t) > 20)
        val pasos = Pasos.buscar(iss, -32.8895, -68.8458, lista[0].epocaMs, horas = 36)
        assertFalse(pasos[0].visible)
    }

    @Test fun trazaCortadaEnElMeridiano180() {
        val ep = lista[0].epocaMs
        val tramos = trazaSatelite(iss, ep, ep + 92 * 60_000L)
        assertTrue(tramos.size >= 2)
        for (t in tramos) for (i in 1 until t.size) assertTrue(kotlin.math.abs(t[i].second - t[i - 1].second) < 180)
    }

    @Test fun rumbos() {
        assertEquals("N", rumboCorto(359.0)); assertEquals("SO", rumboCorto(225.0)); assertEquals("E", rumboCorto(100.0))
    }
}
