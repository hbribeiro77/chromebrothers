package com.chromebrothers.navegador.regras

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TesteDosModelosUsadosRecentementeNosGeradores {
    private val r = ModelosUsadosRecentementeNosGeradores

    @Test
    fun chaveNaoDependeDaOrdemDosMcps() {
        assertEquals("imagem:higgsfield,sjinn", r.chave("Imagem", listOf("sjinn", " Higgsfield", "sjinn")))
    }

    @Test
    fun ultimoUsadoVaiParaOTopoSemRepetirEGuardaTres() {
        var lista = emptyList<String>()
        listOf("a", "b", "c", "b", "d").forEach { lista = r.registrar(lista, it) }
        assertEquals(listOf("d", "b", "c"), lista)
        assertEquals(lista, r.decodificar(r.codificar(lista)))
        assertEquals(lista, r.registrar(lista, " "))
    }

    @Test
    fun geradoresUsamOGrupoDeRecentes() {
        for (h in listOf(HtmlDoComponenteDeGeracaoDeImagemViaMcpNaColecao.html(), HtmlDoComponenteDeGeracaoDeVideoViaMcpNaColecao.html())) {
            assertTrue(h.contains("preencherComRecentes(selModelo, r.itens, \""))
            assertTrue(h.contains("chromebrothers.modelosRecentesGeracao"))
            assertFalse(h.contains("$"))
        }
    }
}
