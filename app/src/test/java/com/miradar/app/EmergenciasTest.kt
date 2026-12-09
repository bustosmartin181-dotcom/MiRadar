package com.miradar.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EmergenciasTest {
    private fun avion(hex: String, sq: String?, mil: Boolean = false, lat: Double = -32.9, lon: Double = -68.8, tierra: Boolean = false) =
        Avion(hex, "TST1", null, null, null, null, lat, lon, 30000, tierra, 400.0, 90.0, 0, sq, mil)

    @Test fun significados() {
        assertEquals("Emergencia general", emergenciaDe("7700"))
        assertEquals("Falla de radio", emergenciaDe("7600"))
        assertEquals("Secuestro / interferencia ilícita", emergenciaDe(" 7500 "))
        assertNull(emergenciaDe("2000")); assertNull(emergenciaDe(null))
        assertEquals("Emergencia general", avion("a", "7700").emergencia)
    }

    @Test fun colores() {
        assertEquals(ROJO_EMERGENCIA, colorEnMapa("7700", true, true, 1, 2)) // la emergencia gana a todo
        assertEquals(2, colorEnMapa("1000", true, true, 1, 2))               // elegido
        assertEquals(VERDE_MILITAR, colorEnMapa(null, true, false, 1, 2))
        assertEquals(1, colorEnMapa("1000", false, false, 1, 2))
    }

    @Test fun ordenEmergencias() {
        val lista = listOf(
            avion("lejos7700", "7700", lat = 40.0, lon = -3.0),
            avion("radio", "7600"),
            avion("cerca7700", "7700"),
            avion("normal", "1200"),
            avion("cerca7700", "7700"), // repetido (viene de las dos fuentes)
        )
        assertEquals(listOf("cerca7700", "lejos7700", "radio"), ordenarEmergencias(lista, -32.9, -68.8).map { it.hex })
    }

    @Test fun militaresSoloEnVueloYCercanosPrimero() {
        val lista = listOf(
            avion("m1", null, mil = true, lat = 10.0, lon = 10.0),
            avion("m2", null, mil = true),
            avion("m3", null, mil = true, tierra = true),
            avion("civil", null),
        )
        assertEquals(listOf("m2", "m1"), ordenarMilitares(lista, -32.9, -68.8).map { it.hex })
    }

    @Test fun leeLaListaMundialDeEmergencias() {
        val json = """{"ac":[{"hex":"e8044e","flight":"ARG1234 ","squawk":"7700","lat":-34.5,"lon":-58.4,"alt_baro":12000}],"total":1}"""
        val a = ParserAdsb.parsear(json).single()
        assertEquals("Emergencia general", a.emergencia)
    }
}
