package com.miradar.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FotosTest {
    private fun recurso(n: String) = javaClass.classLoader!!.getResource(n)!!.readText()

    @Test fun foto_real_de_planespotters() {
        val f = parsearPlanespotters(recurso("muestra_foto.json"))!!
        assertTrue(f.url, f.url.startsWith("https://") && f.url.endsWith(".jpg"))
        assertTrue(f.link, f.link.contains("planespotters.net/photo"))
        assertTrue(f.fotografo.isNotBlank())
    }

    @Test fun sin_fotos_devuelve_nada() {
        assertNull(parsearPlanespotters("""{"photos":[]}"""))
        assertNull(parsearPlanespotters("""{"error":"x"}"""))
    }

    @Test fun resumen_real_de_wikipedia() {
        val w = parsearWikipedia(recurso("muestra_wiki.json"))!!
        assertEquals("Familia Airbus A320", w.titulo)
        assertTrue(w.texto.length > 50)
        assertTrue(w.link, w.link.startsWith("https://es.") && w.link.contains("wikipedia.org/wiki/"))
        assertNotNull(w.imagen)
    }

    @Test fun pagina_de_error_o_desambiguacion_no_se_muestra() {
        assertNull(parsearWikipedia("""{"type":"https://mediawiki.org/wiki/HyperSwitch/errors/not_found","title":"Not found."}"""))
        assertNull(parsearWikipedia("""{"type":"disambiguation","title":"X","extract":"varias cosas"}"""))
    }

    @Test fun cada_modelo_de_la_tabla_tiene_su_pagina() {
        listOf("A320", "A20N", "B738", "B38M", "E190", "AT72", "C130", "a320").forEach {
            assertNotNull("falta $it", PaginasWiki.de(it))
        }
        assertEquals("Boeing_787_Dreamliner", PaginasWiki.de("B789"))
        assertNull(PaginasWiki.de("ZZZZ"))
        assertNull(PaginasWiki.de(null))
    }
}
