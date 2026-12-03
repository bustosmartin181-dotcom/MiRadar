package com.miradar.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HorariosTest {
    private val json by lazy { javaClass.classLoader!!.getResource("muestra_horario.json")!!.readText() }
    private val ahora = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm'Z'").apply {
        timeZone = java.util.TimeZone.getTimeZone("UTC") }.parse("2026-12-03 08:45Z")!!.time

    @Test fun vuelo_real_aeroparque_cordoba() {
        val h = parsearHorario(json, ahora)!!
        assertEquals("AR 1548", h.numero)
        assertEquals("En vuelo", h.estado)
        assertEquals("AEP", h.salida.iata)
        assertEquals("COR", h.llegada.iata)
        assertEquals("05:15", h.salida.horaLocalProgramada)
        assertEquals("05:32", h.salida.horaLocalReal)      // hora de pista
        assertEquals("real", h.salida.tipoReal)
        assertEquals(17, h.salida.demoraMin)
        assertEquals("A", h.salida.terminal); assertEquals("05", h.salida.puerta); assertEquals("13", h.salida.pista)
        assertEquals("06:45", h.llegada.horaLocalProgramada)
        assertEquals("07:25", h.llegada.horaLocalReal)     // prevista
        assertEquals("estimada", h.llegada.tipoReal)
        assertEquals(40, h.llegada.demoraMin)
        assertEquals("3", h.llegada.cinta)
    }

    @Test fun respuestas_vacias() {
        assertNull(parsearHorario("[]", ahora))
        assertNull(parsearHorario("no es json", ahora))
    }

    @Test fun estados_en_castellano() {
        assertEquals("Aterrizó", traducirEstado("Arrived"))
        assertEquals("Cancelado", traducirEstado("Canceled"))
        assertEquals("Sin datos", traducirEstado(null))
    }
}
