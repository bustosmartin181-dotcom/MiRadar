package com.miradar.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PaisTest {
    @Test fun pais_por_codigo_oaci() {
        assertEquals("Chile", paisPorHex("E80608"))     // el de la captura de Martín
        assertEquals("Chile", paisPorHex("e8021f"))     // CC-CQP
        assertEquals("Argentina", paisPorHex("e06f11")) // LV-KHU
        assertEquals("Brasil", paisPorHex("e49206"))
        assertEquals("Estados Unidos", paisPorHex("ae1234"))
        assertNull(paisPorHex("~zzz"))
        assertNull(paisPorHex(null))
    }

    @Test fun primero_matricula_despues_codigo() {
        val sinMatricula = Avion("e80608", "AEP1", null, null, null, null, 0.0, 0.0, null, false, null, null, null, null, false)
        assertEquals("Chile", sinMatricula.pais)
        val conMatricula = sinMatricula.copy(matricula = "LV-ABC")
        assertEquals("Argentina", conMatricula.pais)
    }
}
