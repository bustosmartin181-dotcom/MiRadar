package com.miradar.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SeguirTest {
    private fun av(hex: String, lat: Double, seen: Double = 0.0) =
        Avion(hex, "ARG1", null, "A320", null, null, lat, -69.0, 35000, false, 450.0, 270.0, 0, null, false, segundosDesdePos = seen)

    @Test fun si_viene_en_la_consulta_no_se_toca() {
        val r = conservarSeguidos(listOf(av("a", -33.0)), listOf(av("a", -32.0)), setOf("a"), emptyList(), 30.0)
        assertEquals(1, r.size); assertEquals(-33.0, r[0].lat, 0.0)
    }

    @Test fun si_salio_de_la_zona_usa_la_busqueda_por_codigo() {
        val r = conservarSeguidos(listOf(av("b", -33.0)), emptyList(), setOf("a"), listOf(av("a", -40.0)), 30.0)
        assertEquals(setOf("a", "b"), r.map { it.hex }.toSet())
        assertEquals(-40.0, r.first { it.hex == "a" }.lat, 0.0)
    }

    @Test fun si_ninguna_antena_lo_ve_lo_sigue_estimado() {
        val r = conservarSeguidos(emptyList(), listOf(av("a", -33.0)), setOf("a"), emptyList(), 60.0)
        val a = r.single()
        assertTrue(a.estimado)
        assertTrue("se movió al oeste", a.lon < -69.0)
    }

    @Test fun despues_de_10_minutos_sin_datos_se_suelta() {
        val r = conservarSeguidos(emptyList(), listOf(av("a", -33.0, seen = 590.0)), setOf("a"), emptyList(), 30.0)
        assertTrue(r.isEmpty())
    }

    @Test fun los_que_no_seguis_no_se_conservan() {
        val r = conservarSeguidos(emptyList(), listOf(av("x", -33.0)), setOf("a"), emptyList(), 30.0)
        assertTrue(r.isEmpty())
    }
}
