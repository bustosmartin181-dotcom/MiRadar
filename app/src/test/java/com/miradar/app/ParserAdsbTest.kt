package com.miradar.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ParserAdsbTest {

    private val ejemplo = """
    {"ac":[
      {"hex":"e8021f","flight":"LXP378  ","r":"CC-CQP","t":"A320","desc":"AIRBUS A-320",
       "alt_baro":10925,"alt_geom":11525,"gs":293.5,"ias":258,"tas":310,"mach":0.476,"wd":324,"ws":25,"oat":6,"track":10.01,"baro_rate":1344,"squawk":"0521",
       "lat":-32.5,"lon":-68.7},
      {"hex":"e06f11","flight":"ARG1405 ","r":"LV-KHU","t":"B738","alt_baro":"ground",
       "gs":12.0,"true_heading":180.0,"lat":-32.8317,"lon":-68.7929},
      {"hex":"ae1234","t":"C130","alt_geom":15000,"dbFlags":1,"lat":-33.0,"lon":-68.0},
      {"hex":"abcdef","flight":"SINPOS"}
    ],"total":4}
    """.trimIndent()

    @Test fun lee_todos_los_que_tienen_posicion() {
        val l = ParserAdsb.parsear(ejemplo)
        assertEquals(3, l.size) // el que no tiene lat/lon se descarta
    }

    @Test fun limpia_espacios_y_convierte_unidades() {
        val a = ParserAdsb.parsear(ejemplo)[0]
        assertEquals("LXP378", a.vuelo)
        assertEquals("CC-CQP", a.matricula)
        assertEquals("AIRBUS A-320", a.descripcion)
        assertEquals(3330, a.altitudMetros)        // 10925 ft
        assertEquals(544, a.velocidadKmh)           // 293.5 kt
        assertEquals(6.83, a.ascensoMs!!, 0.01)     // 1344 ft/min
        assertFalse(a.enTierra)
        assertFalse(a.militar)
    }

    @Test fun datos_extra_sin_candado() {
        val a = ParserAdsb.parsear(ejemplo)[0]
        assertEquals(3513, a.altitudGpsMetros)      // 11525 ft
        assertEquals(574, a.velVerdaderaKmh)        // 310 kt
        assertEquals(478, a.velIndicadaKmh)         // 258 kt
        assertEquals(0.476, a.mach!!, 0.0001)
        assertEquals(324, a.vientoDesde)
        assertEquals(46, a.vientoKmh)               // 25 kt
        assertEquals(6, a.temperaturaC)
        assertEquals("Chile", a.pais)
    }

    @Test fun pais_por_matricula() {
        assertEquals("Argentina", paisPorMatricula("LV-KHU"))
        assertEquals("Chile", paisPorMatricula("CC-AZV"))
        assertEquals("Brasil", paisPorMatricula("PR-XBE"))
        assertEquals("Estados Unidos", paisPorMatricula("N12345"))
        assertNull(paisPorMatricula("T-96"))
        assertNull(paisPorMatricula(null))
    }

    @Test fun avion_en_tierra_y_rumbo_alternativo() {
        val a = ParserAdsb.parsear(ejemplo)[1]
        assertTrue(a.enTierra)
        assertEquals(0, a.altitudMetros)
        assertEquals(180.0, a.rumbo!!, 0.0)          // sin track usa true_heading
    }

    @Test fun militar_y_altura_geometrica() {
        val a = ParserAdsb.parsear(ejemplo)[2]
        assertTrue(a.militar)
        assertEquals(4572, a.altitudMetros)
        assertNull(a.vuelo)
        assertEquals("AE1234", a.titulo)            // sin vuelo ni matrícula muestra el código
        assertNull(a.rumbo)
    }

    @Test fun respuesta_vacia_o_sin_lista() {
        assertEquals(0, ParserAdsb.parsear("""{"ac":[]}""").size)
        assertEquals(0, ParserAdsb.parsear("""{"msg":"No error"}""").size)
    }

    @Test fun respuesta_real_de_mendoza() {
        val txt = javaClass.classLoader!!.getResource("muestra_mendoza.json")!!.readText()
        val l = ParserAdsb.parsear(txt)
        assertTrue(l.isNotEmpty())
        l.forEach { assertTrue(it.lat in -40.0..-25.0 && it.lon in -75.0..-60.0) }
    }

    @Test fun distancia_mendoza_san_rafael() {
        // Mendoza capital a San Rafael: ~200 km en línea recta
        val d = distanciaKm(-32.8895, -68.8458, -34.6177, -68.3301)
        assertTrue("dio $d", d in 190.0..205.0)
    }

    @Test fun puntos_cardinales() {
        assertEquals("N", puntoCardinal(0.0))
        assertEquals("N", puntoCardinal(359.0))
        assertEquals("E", puntoCardinal(90.0))
        assertEquals("SO", puntoCardinal(225.0))
        assertEquals("NO", puntoCardinal(300.0))
    }

    @Test fun rotacion_del_icono_sigue_el_rumbo() {
        assertEquals(0f, rotacionMarcador(null), 0f)
        assertEquals(rotacionMarcador(0.0) - rotacionMarcador(90.0), 90f, 0.01f)
    }
}
