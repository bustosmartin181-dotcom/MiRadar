package com.miradar.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.osmdroid.util.MapTileIndex
import java.io.File
import java.util.TimeZone

class CapasTest {
    private fun hora(utc: String): Long = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm").apply {
        timeZone = TimeZone.getTimeZone("UTC")
    }.parse(utc)!!.time

    @Test fun sol_en_solsticio_de_diciembre() {
        val (decl, _) = posicionSol(hora("2026-12-21 12:00"))
        assertEquals(-23.4, decl, 0.3) // el sol sobre el trópico de Capricornio
    }

    @Test fun sol_al_mediodia_utc_esta_cerca_de_greenwich() {
        val (_, lon) = posicionSol(hora("2026-03-20 12:00"))
        assertTrue("lon $lon", kotlin.math.abs(lon) < 5)
    }

    @Test fun dia_y_noche_en_mendoza() {
        // Mendoza es UTC-3: 15 UTC = mediodía; 6 UTC = 3 de la mañana
        assertFalse(esDeNoche(-32.89, -68.85, hora("2026-12-03 15:00")))
        assertTrue(esDeNoche(-32.89, -68.85, hora("2026-12-03 06:00")))
    }

    @Test fun zona_de_noche_cierra_por_el_polo_correcto() {
        val diciembre = zonaNoche(hora("2026-12-21 12:00")) // sol al sur → noche tapa el polo norte
        assertEquals(85.0, diciembre.last().latitude, 0.0)
        val junio = zonaNoche(hora("2026-06-21 12:00"))
        assertEquals(-85.0, junio.last().latitude, 0.0)
        assertEquals(183, diciembre.size) // 181 puntos del borde + 2 del polo
    }

    @Test fun direcciones_de_los_mapas_en_el_orden_correcto() {
        val i = MapTileIndex.getTileIndex(7, 40, 76)
        val esri = TipoMapa.TERRENO.base as FuenteEsri
        assertTrue(esri.getTileURLString(i).endsWith("World_Topo_Map/MapServer/tile/7/76/40")) // Esri: z/y/x
        assertTrue(FuenteOpenAip("CLAVE").getTileURLString(i).endsWith("/7/40/76.png?apiKey=CLAVE")) // OpenAIP: z/x/y
        assertTrue(TipoMapa.NORMAL.urlMiniatura().contains("openstreetmap"))
        assertTrue(TipoMapa.OSCURO.urlMiniatura().contains("Dark_Gray_Base"))
    }

    @Test fun filtros_de_color_y_brillo() {
        assertNull(Filtros.combinar(null, 1f))
        val medio = Filtros.combinar(null, 0.5f)!!
        assertEquals(0.5f, medio[0], 0.001f)   // rojo a la mitad
        assertEquals(1f, medio[18], 0.001f)    // la transparencia no se toca
        assertNotNull(Filtros.combinar(Filtros.MORADO, 1f))
        assertEquals(9, TipoMapa.entries.size)
    }

    @Test fun limites_fir_incluye_mendoza() {
        val todas = LimitesFir.parsear(File("src/main/assets/fir.txt").readText())
        assertTrue("hay ${todas.size}", todas.size > 300)
        val samf = todas.first { it.id == "SAMF" }
        assertTrue(samf.sur <= -32.89 && samf.norte >= -32.89 && samf.oeste <= -68.85 && samf.este >= -68.85)
        assertEquals(samf.borde.first(), samf.borde.last()) // el borde cierra
    }

    @Test fun filtros_de_visibilidad() {
        val a = Avion("x", "ARG1", null, "B738", null, null, -32.9, -68.8, 10000, false, 400.0, 90.0, 0, null, false)
        val tierra = a.copy(enTierra = true, altitudPies = 0)
        val cessna = a.copy(tipo = "C172", altitudPies = 3000)
        val mil = a.copy(militar = true)
        val todo = Ajustes()
        listOf(a, tierra, cessna, mil).forEach { assertTrue(todo.muestra(it)) }
        assertFalse(Ajustes(enTierra = false).muestra(tierra))
        assertFalse(Ajustes(livianos = false).muestra(cessna))
        assertFalse(Ajustes(militares = false).muestra(mil))
        assertFalse(Ajustes(altMinM = 2000).muestra(cessna))  // 914 m
        assertTrue(Ajustes(altMinM = 2000).muestra(a))        // 3048 m
    }
}
