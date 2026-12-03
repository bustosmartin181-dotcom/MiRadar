package com.miradar.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RutasTest {
    private val rutas by lazy {
        parsearRutas(javaClass.classLoader!!.getResource("muestra_rutas.json")!!.readText())
    }

    @Test fun lee_rutas_reales_y_descarta_las_dudosas() {
        assertEquals(listOf("LXP257", "ARG1405"), rutas.map { it.vuelo })
    }

    @Test fun origen_destino_y_codigos() {
        val r = rutas.first { it.vuelo == "ARG1405" }
        assertEquals("MDZ", r.origen.codigo)
        assertEquals("AEP", r.destino.codigo)
        assertEquals("MDZ-AEP", r.codigos)
        assertEquals("Mendoza (MDZ) → Buenos Aires (AEP)", r.texto)
    }

    @Test fun progreso_del_vuelo() {
        val r = rutas.first { it.vuelo == "ARG1405" }
        // avión a mitad de camino aprox. (San Luis / Villa Mercedes), a 800 km/h
        val a = Avion("x", "ARG1405", null, "B738", null, null, -33.7, -63.6, 35000, false, 432.0, 90.0, 0, null, false)
        val p = progreso(r, a)
        assertTrue("rec ${p.recorridoKm}", p.recorridoKm in 450..550)
        assertTrue("falta ${p.faltaKm}", p.faltaKm in 450..550)
        assertTrue("min ${p.minutosParaLlegar}", p.minutosParaLlegar!! in 30..45)
        assertTrue(p.fraccion in 0.4f..0.6f)
    }

    @Test fun sin_velocidad_no_calcula_llegada() {
        val r = rutas.first()
        val a = Avion("x", "LXP257", null, null, null, null, -36.0, -72.0, 35000, false, null, null, null, null, false)
        assertNull(progreso(r, a).minutosParaLlegar)
    }

    @Test fun aviso_incluye_la_ruta() {
        val r = rutas.first { it.vuelo == "ARG1405" }
        val a = Avion("x", "ARG1405", "LV-KHU", "B738", null, null, -32.85, -68.8, 3000, false, 250.0, 90.0, 1500, null, false)
        val (_, cuerpo) = textoAviso(a, r)
        assertTrue(cuerpo, cuerpo.startsWith("Mendoza (MDZ) → Buenos Aires (AEP)"))
    }

    @Test fun horas_y_minutos() {
        assertEquals("45 min", horasMin(45))
        assertEquals("2 h 5 min", horasMin(125))
    }
}
