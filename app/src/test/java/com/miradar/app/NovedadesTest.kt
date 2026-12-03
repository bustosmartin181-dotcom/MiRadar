package com.miradar.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NovedadesTest {
    private fun avion(hex: String, lat: Double, lon: Double, tierra: Boolean = false, seen: Double? = null, tipo: String? = "B738", vuelo: String? = "ARG1405") =
        Avion(hex, vuelo, "LV-KHU", tipo, null, null, lat, lon, if (tierra) 0 else 9000, tierra, 280.0, 180.0, -800, "1234", false, segundosDesdePos = seen)

    @Test fun adsb_fi_usa_aircraft_en_vez_de_ac() {
        val json = """{"now":1,"aircraft":[{"hex":"e49206","flight":"LAN760  ","t":"A321","alt_baro":30000,"lat":-31.8,"lon":-65.7}],"resultCount":1}"""
        val l = ParserAdsb.parsear(json)
        assertEquals(1, l.size)
        assertEquals("LAN760", l[0].vuelo)
    }

    @Test fun juntar_no_repite_y_se_queda_con_la_posicion_mas_nueva() {
        val viejo = avion("aaa", -32.0, -68.0, seen = 20.0)
        val nuevo = avion("aaa", -32.1, -68.1, seen = 1.0)
        val otro = avion("bbb", -33.0, -69.0)
        val r = juntarAviones(listOf(viejo, otro), listOf(nuevo))
        assertEquals(2, r.size)
        assertEquals(-32.1, r.first { it.hex == "aaa" }.lat, 0.0)
    }

    @Test fun radio_segun_lo_que_se_ve() {
        // zoom de provincia (~4 grados) da unas 140-170 millas
        val r = radioVisibleNm(-30.9, -34.9, -66.8, -70.8)
        assertTrue("dio $r", r in 140..180)
        // zoom muy cerca: mínimo 10
        assertEquals(10, radioVisibleNm(-32.88, -32.89, -68.84, -68.85))
        // mundo entero: tope 250
        assertEquals(250, radioVisibleNm(60.0, -60.0, 100.0, -100.0))
    }

    @Test fun avisa_solo_los_que_pasan_cerca_en_el_aire_y_una_vez() {
        val lat = VigiaService.MENDOZA_LAT; val lon = VigiaService.MENDOZA_LON
        val encima = avion("a1", lat + 0.1, lon)          // ~11 km
        val lejos = avion("a2", lat + 1.0, lon)           // ~110 km
        val enTierra = avion("a3", lat + 0.05, lon + 0.05, tierra = true)
        val ahora = 1_000_000_000L
        assertEquals(listOf("a1"), avionesParaAvisar(listOf(encima, lejos, enTierra), emptyMap(), ahora, lat, lon).map { it.hex })
        // ya avisado hace 10 minutos: no repite
        assertTrue(avionesParaAvisar(listOf(encima), mapOf("a1" to ahora - 600_000), ahora, lat, lon).isEmpty())
        // avisado hace 4 horas: vuelve a avisar
        assertEquals(1, avionesParaAvisar(listOf(encima), mapOf("a1" to ahora - 4 * 3_600_000L), ahora, lat, lon).size)
    }

    @Test fun aerolinea_por_numero_de_vuelo() {
        assertEquals("Aerolíneas Argentinas", Modelos.aerolinea("ARG1405"))
        assertEquals("Sky Airline", Modelos.aerolinea("SKX5621"))
        assertEquals("JetSMART Chile", Modelos.aerolinea("JAT030 "))
        assertNull(Modelos.aerolinea("LVKHU"))
        assertNull(Modelos.aerolinea(null))
    }

    @Test fun texto_del_aviso_tiene_los_datos_de_fanatico() {
        val (titulo, cuerpo) = textoAviso(avion("a1", -32.9, -68.8))
        assertTrue(titulo, titulo.contains("ARG1405") && titulo.contains("Aerolíneas Argentinas"))
        assertTrue(cuerpo, cuerpo.contains("Boeing 737-800"))
        assertTrue(cuerpo, cuerpo.contains("Capacidad: 162 a 189 pasajeros"))
        assertTrue(cuerpo, cuerpo.contains("LV-KHU (Argentina)"))
        assertTrue(cuerpo, cuerpo.contains("bajando"))
        assertTrue(cuerpo, cuerpo.contains("rumbo S"))
    }

    @Test fun aviso_de_modelo_desconocido_no_se_rompe() {
        val (_, cuerpo) = textoAviso(avion("a1", -32.9, -68.8, tipo = "ZZZZ", vuelo = null))
        assertTrue(cuerpo, cuerpo.startsWith("ZZZZ"))
    }
}
