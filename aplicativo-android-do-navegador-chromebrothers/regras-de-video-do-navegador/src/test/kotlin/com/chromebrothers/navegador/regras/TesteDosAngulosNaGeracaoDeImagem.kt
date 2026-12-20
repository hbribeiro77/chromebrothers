package com.chromebrothers.navegador.regras

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TesteDosAngulosNaGeracaoDeImagem {
    @Test
    fun promptDescreveSoACameraNovaEOZoom() {
        val perfil = AngulosNaGeracaoDeImagem.angulo("perfil_esquerdo")!!
        val p = AngulosNaGeracaoDeImagem.prompt(perfil, AngulosNaGeracaoDeImagem.ZOOM_PERTO, "  fundo desfocado ")
        assertTrue(p.contains("full profile from the subject's left side"))
        assertTrue(p.contains("zoom in"))
        assertTrue(p.contains("change only the camera angle"))
        assertTrue(p.endsWith("Extra details: fundo desfocado"))
        val semExtra = AngulosNaGeracaoDeImagem.prompt(perfil, AngulosNaGeracaoDeImagem.ZOOM_LONGE, " ")
        assertTrue(semExtra.contains("zoom out") && !semExtra.contains("Extra details"))
    }

    @Test
    fun escolhidosNaOrdemDaListaSemRepetirEValidacao() {
        val l = AngulosNaGeracaoDeImagem.escolhidos(listOf("costas", "frente", "frente", "xis"))
        assertEquals(listOf("frente", "costas"), l.map { it.id })
        val z = AngulosNaGeracaoDeImagem.ZOOM_IGUAL
        assertTrue(AngulosNaGeracaoDeImagem.validar(listOf("frente"), z, temReferencia = false)!!.contains("referência"))
        assertTrue(AngulosNaGeracaoDeImagem.validar(emptyList(), z, true)!!.contains("pelo menos um"))
        val todos = AngulosNaGeracaoDeImagem.ANGULOS.map { it.id }
        assertTrue(AngulosNaGeracaoDeImagem.validar(todos, z, true)!!.contains("no máximo"))
        assertTrue(AngulosNaGeracaoDeImagem.validar(listOf("frente"), "muito", true)!!.contains("Zoom"))
        assertNull(AngulosNaGeracaoDeImagem.validar(listOf("frente", "de_cima"), z, true))
    }
}
