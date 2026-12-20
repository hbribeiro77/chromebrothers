package com.chromebrothers.navegador.regras

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.test.assertNull

class TesteDosElementosDeGeracaoNoPrompt {
    private val e = ElementosDeGeracaoNoPrompt
    private val batgirl = ElementosDeGeracaoNoPrompt.Resumo("batgirl", "Batgirl", "mulher ruiva, máscara preta, capa amarela", 2)
    private val beco = ElementosDeGeracaoNoPrompt.Resumo("beco_escuro", "Beco escuro", "beco estreito com neon roxo", 1)

    @Test
    fun tokenSemAcentoNemEspaco() {
        assertEquals("beco_escuro", e.token("  Beco Escuro "))
        assertEquals("cenario_noturno", e.token("Cenário noturno!"))
        assertEquals("", e.token("!!!"))
    }

    @Test
    fun nomeVazioOuRepetidoERecusado() {
        assertEquals("Dê um nome ao elemento (letras ou números).", e.erroDoNome("  ", emptyList()))
        assertEquals("Já existe um elemento chamado @batgirl.", e.erroDoNome("BatGirl", listOf("batgirl")))
        assertNull(e.erroDoNome("Batgirl 2", listOf("batgirl")))
    }

    @Test
    fun expandeComDescricaoEImagensNaOrdemDaMencao() {
        val r = e.expandir("@beco_escuro à noite, @batgirl correndo; @batgirl olha para trás @fulano", listOf(batgirl, beco), true)
        assertEquals(listOf("beco_escuro", "batgirl"), r.usados)
        assertEquals(listOf("fulano"), r.desconhecidos)
        assertEquals(
            "Beco escuro (beco estreito com neon roxo; como na imagem de referência 1) à noite, " +
                "Batgirl (mulher ruiva, máscara preta, capa amarela; como nas imagens de referência 2 e 3) correndo; " +
                "Batgirl olha para trás @fulano",
            r.prompt,
        )
    }

    @Test
    fun semImagemNoModeloFicaSoADescricao() {
        val r = e.expandir("@Batgirl no telhado", listOf(batgirl), aceitaImagem = false)
        assertEquals("Batgirl (mulher ruiva, máscara preta, capa amarela) no telhado", r.prompt)
    }

    @Test
    fun vagasSaoRepartidasUmaDeCadaElemento() {
        assertEquals(listOf(1, 1), e.repartir(listOf(2, 1), 2))
        assertEquals(listOf(2, 1), e.repartir(listOf(2, 1), 9))
        assertEquals(listOf(0, 0), e.repartir(listOf(2, 1), 0))
        val r = e.expandir("@batgirl e @beco_escuro", listOf(batgirl, beco), true, vagas = 2)
        assertEquals(mapOf("batgirl" to 1, "beco_escuro" to 1), r.imagensPorElemento)
        assertEquals(
            "Batgirl (mulher ruiva, máscara preta, capa amarela; como na imagem de referência 1) e " +
                "Beco escuro (beco estreito com neon roxo; como na imagem de referência 2)",
            r.prompt,
        )
    }

    @Test
    fun htmlsDosElementosSemCifraoEComAsPontes() {
        val tela = HtmlDoComponenteDeElementosDeGeracaoNaColecao.html()
        assertFalse(tela.contains("$"), "HTML vive numa raw string Kotlin")
        listOf("listarElementosGeracao", "novoElementoGeracao", "editarElementoGeracao", "salvarElementoGeracao",
            "pedirParaExcluirElementoGeracao", "__chromebrothersElementosMudaram").forEach {
            assertTrue(tela.contains(it), it)
        }
        for (h in listOf(HtmlDoComponenteDeGeracaoDeImagemViaMcpNaColecao.html(), HtmlDoComponenteDeGeracaoDeVideoViaMcpNaColecao.html())) {
            assertFalse(h.contains("$"))
            assertTrue(h.contains("id=\"usadosElementos\""))
            assertTrue(h.contains("id=\"seletorElementos\""))
            assertTrue(h.contains("id=\"listaArroba\""))
            assertTrue(h.contains("abrirElementosGeracao"))
            assertTrue(h.contains("id=\"btnLimparFalhas\""))
            assertTrue(h.contains("atualizarLimpezaDasFalhas();"))
            assertTrue(h.contains("id=\"previaElementos\""))
            assertTrue(h.contains("window.__chromebrothersElementosMudaram = carregarElementos"))
        }
    }
}
