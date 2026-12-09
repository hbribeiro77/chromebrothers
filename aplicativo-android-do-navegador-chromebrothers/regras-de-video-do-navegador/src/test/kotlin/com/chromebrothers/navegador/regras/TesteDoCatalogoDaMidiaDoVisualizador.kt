package com.chromebrothers.navegador.regras

import java.util.TimeZone
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TesteDoCatalogoDaMidiaDoVisualizador {
    private val r = RegrasDoCatalogoDaMidia
    private val utc = TimeZone.getTimeZone("UTC")
    private val dia = 24L * 60 * 60 * 1000

    @Test
    fun buscaIgnoraAcentoCaixaEOrdem() {
        assertTrue(r.combina("batgirl COZINHA", "quadro-1.jpg", "Batgirl fight in the cozinha"))
        assertTrue(r.combina("estudio", "Estúdio"))
        assertTrue(r.combina("  ", "qualquer"))
        assertFalse(r.combina("batgirl robin", "batgirl fight"))
    }

    @Test
    fun secoesPorData() {
        val agora = 1_796_800_000_000L // 2026-12-09 (UTC)
        assertEquals("Hoje", r.secaoDaData(agora - 1000, agora, utc))
        assertEquals("Ontem", r.secaoDaData(agora - dia, agora, utc))
        assertEquals("Últimos 7 dias", r.secaoDaData(agora - 4 * dia, agora, utc))
        assertEquals("Novembro de 2026", r.secaoDaData(agora - 20 * dia, agora, utc))
        assertEquals("Sem data", r.secaoDaData(0L, agora, utc))
    }

    @Test
    fun projetoPorPeriodoItensERemovidos() {
        var p = ProjetoDeMidia("p", "Batgirl", 0L).ativar(100L)
        assertTrue(p.ativo)
        assertTrue(p.contem("a", 150L, "gerados"))
        assertFalse(p.contem("cam", 150L, "aparelho"))
        assertFalse(p.contem("velho", 50L, "gerados"))
        p = p.desativar(200L)
        assertFalse(p.ativo)
        assertFalse(p.contem("depois", 250L, "gerados"))
        p = p.comItens(listOf("velho", "cam")).semItens(listOf("a"))
        assertTrue(p.contem("velho", 50L, "gerados"))
        assertTrue(p.contem("cam", 150L, "aparelho"))
        assertFalse(p.contem("a", 150L, "gerados"))
        // Pôr de volta à mão desfaz a remoção.
        assertTrue(p.comItens(listOf("a")).contem("a", 150L, "gerados"))
    }

    @Test
    fun recuperaPromptPelaReceitaMaisProxima() {
        val receitas = listOf(
            ReceitaParaRecuperarPrompt(1_000L, "vivix", ehVideo = true, quantidade = 2, prompt = "luta", modelo = "w1"),
            ReceitaParaRecuperarPrompt(5_000L, "higgsfield", ehVideo = false, quantidade = 1, prompt = "retrato", modelo = "soul"),
        )
        val arquivos = listOf(
            ArquivoSemPrompt("v1", "vivix-1.mp4", 2_000L, true),
            ArquivoSemPrompt("v2", "vivix-2.mp4", 3_000L, true),
            ArquivoSemPrompt("v3", "vivix-3.mp4", 4_000L, true), // passou da quantidade
            ArquivoSemPrompt("h1", "higgsfield-1.mp4", 2_500L, true), // serviço errado
            ArquivoSemPrompt("antes", "vivix-0.mp4", 500L, true), // antes do pedido
            ArquivoSemPrompt("i1", "quadro-1.jpg", 6_000L, false),
            ArquivoSemPrompt("longe", "quadro-2.jpg", 5_000L + RegrasDoCatalogoDaMidia.JANELA_DA_GERACAO_MS + 1, false),
        )
        val achados = r.recuperarPrompts(receitas, arquivos).mapValues { it.value.prompt }
        assertEquals(mapOf("v1" to "luta", "v2" to "luta", "i1" to "retrato"), achados)
    }

    @Test
    fun receitaSoLigaQuandoUmaUnicaCabeNaJanela() {
        val receitas = listOf(
            ReceitaParaRecuperarPrompt(1_000L, "", ehVideo = false, quantidade = 4, prompt = "a", modelo = "", id = "ra"),
            ReceitaParaRecuperarPrompt(9_000L, "", ehVideo = false, quantidade = 4, prompt = "b", modelo = "", id = "rb"),
        )
        val arquivos = listOf(
            ArquivoSemPrompt("so-a", "x.jpg", 2_000L, false), // só a janela de "a"
            ArquivoSemPrompt("as-duas", "y.jpg", 10_000L, false), // cabe em "a" e em "b"
        )
        val casados = r.casarReceitasSemAmbiguidade(receitas, arquivos).mapValues { it.value.id }
        assertEquals(mapOf("so-a" to "ra"), casados)
    }

    @Test
    fun uriDoMediaStoreFicaNaFormaDoVisualizador() {
        assertEquals(
            "content://media/external/video/media/42",
            r.uriComoNoVisualizador("content://media/external_primary/video/media/42"),
        )
        assertEquals("file:///x/y.mp4", r.uriComoNoVisualizador("file:///x/y.mp4"))
    }

    @Test
    fun resumoDosParametrosPulaOQueNaoVeio() {
        assertEquals("16:9 · 720p · 5 s · 4 gerações", r.resumoDosParametros("16:9", "720p", 5, 4))
        assertEquals("1:1", r.resumoDosParametros("1:1", "", 0, 1))
    }
}
