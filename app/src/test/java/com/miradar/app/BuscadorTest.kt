package com.miradar.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BuscadorTest {
    @Test fun codigo_de_pasaje_y_de_radio() {
        assertEquals(Busqueda.Vuelo(listOf("ARG1405")), interpretarBusqueda("AR1405"))
        assertEquals(Busqueda.Vuelo(listOf("ARG1405")), interpretarBusqueda("ar 1405"))
        assertEquals(Busqueda.Vuelo(listOf("ARG1405")), interpretarBusqueda("ARG1405"))
        assertEquals(Busqueda.Vuelo(listOf("LAN800", "LXP800", "TAM800")), interpretarBusqueda("LA800"))
        assertEquals(Busqueda.Vuelo(listOf("JES3880")), interpretarBusqueda("WJ3880"))
        assertEquals(Busqueda.Vuelo(listOf("ARG42")), interpretarBusqueda("AR0042"))
    }

    @Test fun rutas() {
        assertEquals(Busqueda.RutaAB("MDZ", "AEP"), interpretarBusqueda("MDZ-AEP"))
        assertEquals(Busqueda.RutaAB("MDZ", "AEP"), interpretarBusqueda("mdz aep"))
        assertEquals(Busqueda.RutaAB("SCL", "MDZ"), interpretarBusqueda("SCL > MDZ"))
    }

    @Test fun aeropuertos_y_ciudades_quedan_como_texto() {
        assertEquals(Busqueda.Texto("MDZ"), interpretarBusqueda("MDZ"))
        assertEquals(Busqueda.Texto("Mendoza"), interpretarBusqueda("Mendoza"))
        assertTrue(interpretarBusqueda("ZZ123") is Busqueda.Texto) // aerolínea desconocida
    }

    @Test fun buscar_en_el_mapa() {
        val mdz = Aeropuerto("MDZ", "SAME", "Mendoza", null, -32.8, -68.8, "AR")
        val aep = Aeropuerto("AEP", "SABE", "Buenos Aires", null, -34.5, -58.4, "AR")
        val a = Avion("a", "ARG1405", "LV-KHU", "B738", null, null, -33.0, -66.0, 30000, false, 450.0, 90.0, 0, null, false)
        val b = Avion("b", "LXP800", null, null, null, null, -33.0, -70.0, 30000, false, 450.0, 90.0, 0, null, false)
        val rutas = mapOf("ARG1405" to Ruta("ARG1405", listOf(mdz, aep)))
        assertEquals(listOf("a"), buscarEnMapa(interpretarBusqueda("AR1405"), listOf(a, b)) { rutas[it] }.map { it.hex })
        assertEquals(listOf("b"), buscarEnMapa(interpretarBusqueda("LA800"), listOf(a, b)) { rutas[it] }.map { it.hex })
        assertEquals(listOf("a"), buscarEnMapa(interpretarBusqueda("MDZ-AEP"), listOf(a, b)) { rutas[it] }.map { it.hex })
        assertEquals(listOf("a"), buscarEnMapa(interpretarBusqueda("LVKHU"), listOf(a, b)) { rutas[it] }.map { it.hex })
    }
}
