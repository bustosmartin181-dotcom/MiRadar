package com.miradar.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OpenSkyTest {
    // Formato de la documentación de OpenSky: cada avión es una lista de 18 valores
    private val ejemplo = """
    {"time":1796260300,"states":[
      ["e06f11","ARG1405 ","Argentina",1796260295,1796260299,-68.79,-32.83,3000.0,false,140.0,92.5,-5.0,null,3100.0,"1234",false,0,4],
      ["e8021f","LXP378  ","Chile",1796260290,1796260299,-70.0,-33.0,null,true,5.0,180.0,null,null,null,null,false,0,0],
      ["abc123",null,"Chile",null,1796260299,null,null,null,false,null,null,null,null,null,null,false,0,0]
    ]}
    """.trimIndent()

    @Test fun lee_listas_y_convierte_unidades() {
        val l = ParserOpenSky.parsear(ejemplo)
        assertEquals(2, l.size) // el que no tiene posición se descarta
        val a = l[0]
        assertEquals("e06f11", a.hex)
        assertEquals("ARG1405", a.vuelo)
        assertEquals(-32.83, a.lat, 0.0)
        assertEquals(-68.79, a.lon, 0.0)
        assertEquals(3000, a.altitudMetros)          // venía en metros
        assertEquals(504, a.velocidadKmh)            // 140 m/s
        assertEquals(-5.0, a.ascensoMs!!, 0.05)
        assertEquals(5.0, a.segundosDesdePos!!, 0.0)
        assertEquals("A3", a.categoria)
        assertTrue(l[1].enTierra)
    }

    @Test fun respuesta_sin_aviones() {
        assertTrue(ParserOpenSky.parsear("""{"time":1,"states":null}""").isEmpty())
    }

    @Test fun juntar_completa_datos_de_la_otra_fuente() {
        val deAdsb = Avion("e06f11", "ARG1405", "LV-KHU", "B738", null, null, -32.9, -68.8, 9000, false, 270.0, 90.0, 0, null, false, segundosDesdePos = 20.0)
        val deOpenSky = ParserOpenSky.parsear(ejemplo)[0] // más nuevo (5 s) pero sin matrícula ni modelo
        val r = juntarAviones(listOf(deAdsb), listOf(deOpenSky)).single()
        assertEquals(-32.83, r.lat, 0.0)                 // posición más nueva
        assertEquals("LV-KHU", r.matricula)              // dato completado
        assertEquals("B738", r.tipo)
    }

    @Test fun posicion_estimada_avanza_hacia_el_rumbo() {
        // rumbo este (90°) a 486 nudos = 900 km/h; en 60 s avanza 15 km
        val a = Avion("x", null, null, null, null, null, -32.9, -68.8, 30000, false, 486.0, 90.0, 0, null, false, segundosDesdePos = 0.0)
        val b = a.estimarDespuesDe(60.0)
        assertTrue(b.estimado)
        assertEquals(-32.9, b.lat, 0.001)
        val km = distanciaKm(a.lat, a.lon, b.lat, b.lon)
        assertTrue("avanzó $km", km in 14.5..15.5)
        assertTrue(b.lon > a.lon)
        // en tierra o sin velocidad no se mueve
        assertFalse(a.copy(enTierra = true).estimarDespuesDe(60.0).estimado)
        assertFalse(a.copy(velocidadNudos = null).estimarDespuesDe(60.0).estimado)
    }

    @Test fun caja_de_opensky_gasta_poco() {
        val c = Fuentes.cajaOpenSky(-32.9, -68.8, 250)
        val area = (c[2] - c[0]) * (c[3] - c[1])
        assertTrue("área $area", area <= 100.0) // hasta 100 grados² = 2 créditos
        val chica = Fuentes.cajaOpenSky(-32.9, -68.8, 60)
        assertTrue((chica[2] - chica[0]) * (chica[3] - chica[1]) <= 25.0) // 1 crédito
    }

    @Test fun avion_sin_estimar_no_tiene_etiqueta() {
        assertNull(ParserOpenSky.parsear(ejemplo)[0].takeIf { it.estimado })
    }
}
