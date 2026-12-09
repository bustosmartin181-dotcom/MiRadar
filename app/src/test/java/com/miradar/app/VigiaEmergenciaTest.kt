package com.miradar.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VigiaEmergenciaTest {
    private fun avion(sq: String?) =
        Avion("a1", "ARG1", null, null, null, null, -32.9, -68.8, 9000, false, 300.0, 90.0, 0, sq, false)

    @Test fun avisaLaEmergenciaAunqueYaHayaAvisadoQuePasaba() {
        val ahora = 1_000_000_000L
        val avisados = mapOf("a1" to ahora - 60_000L) // se avisó hace 1 minuto que pasaba
        assertTrue(avionesParaAvisar(listOf(avion("2000")), avisados, ahora, -32.89, -68.85).isEmpty())
        assertEquals(1, avionesParaAvisar(listOf(avion("7700")), avisados, ahora, -32.89, -68.85).size)
        // y no repite la emergencia enseguida
        assertTrue(avionesParaAvisar(listOf(avion("7700")), avisados + ("!a1" to ahora), ahora, -32.89, -68.85).isEmpty())
    }

    @Test fun textoDeEmergencia() {
        val (titulo, cuerpo) = textoAviso(avion("7700"))
        assertTrue(titulo.startsWith("🚨 7700 EMERGENCIA"))
        assertTrue(cuerpo.startsWith("Está declarando: Emergencia general"))
    }
}
