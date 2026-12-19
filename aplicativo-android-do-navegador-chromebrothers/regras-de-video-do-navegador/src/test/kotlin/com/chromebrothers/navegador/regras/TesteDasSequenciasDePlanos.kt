package com.chromebrothers.navegador.regras

import com.chromebrothers.navegador.regras.EdicaoDoProjetoDeVideoDoEstudio as E
import com.chromebrothers.navegador.regras.EdicaoDosPlanosDoProjetoDeVideo as P
import com.chromebrothers.navegador.regras.SequenciasDePlanosDoEstudio as SQ
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TesteDasSequenciasDePlanos {
    private fun projeto(): ProjetoDeVideoDoEstudio {
        var p = P.adicionar(ProjetoDeVideoDoEstudio(duracaoMaximaS = 45), P.novo("p1", "Batgirl entra no beco", 6_000, 0))
        p = P.adicionar(p, P.novo("p2", "Close no rosto dela\nFala: \"Quem está aí?\"", 3_000, 0))
        p = P.adicionar(p, P.novo("p3", "O Coringa sai das sombras", 8_000, 0))
        return P.adicionar(p, P.novo("p4", "Luta", 40_000, 0))
    }

    @Test
    fun juntarESeparar() {
        var p = projeto()
        p = SQ.juntarComOProximo(p, "p1", 45_000, "s1")!!
        p = SQ.juntarComOProximo(p, "p2", 45_000, "x")!!
        assertEquals(listOf("p1", "p2", "p3"), SQ.daSequencia(p, P.plano(p, "p2")!!).map { it.id })
        assertEquals("p4", SQ.proximo(p, P.plano(p, "p1")!!)!!.id)
        // p4 não cabe: 17 s + 40 s > 45 s.
        assertNull(SQ.juntarComOProximo(p, "p3", 45_000, "y"))
        // Separar o do meio: p1 fica sozinho, p3 também (sequência de um não existe).
        val sep = SQ.separar(p, "p2", "s2")
        assertEquals(listOf("", "", ""), listOf("p1", "p2", "p3").map { P.plano(sep, it)!!.sequencia })
        // Separar o último: os dois primeiros continuam juntos.
        val sep3 = SQ.separar(p, "p3", "s2")
        assertEquals(listOf("s1", "s1", ""), listOf("p1", "p2", "p3").map { P.plano(sep3, it)!!.sequencia })
        // A sequência e a duração máxima ficam gravadas.
        val lido = E.desserializar(E.serializar(p))!!
        assertEquals(45, lido.duracaoMaximaS)
        assertEquals(p.planos.map { it.sequencia }, lido.planos.map { it.sequencia })
    }

    @Test
    fun promptDaSequencia() {
        val p = SQ.juntarComOProximo(SQ.juntarComOProximo(projeto(), "p1", 45_000, "s1")!!, "p2", 45_000, "x")!!
            .let { P.definirLigacao(it, "p3", LigacaoComOAnterior.CORTE_NA_ACAO, EnquadramentoDoPlano.GERAL) }
            .copy(idioma = "en")
        val texto = SQ.prompt(p, SQ.daSequencia(p, P.plano(p, "p1")!!))
        assertTrue(texto.startsWith("A single 17-second video with 3 shots"))
        assertTrue("Shot 1 (0–6 s): Batgirl entra no beco" in texto)
        assertTrue("Shot 2 (6–9 s, hard cut to another angle): Close no rosto dela. Dialogue: \"Quem está aí?\"" in texto)
        assertTrue("Shot 3 (9–17 s, a wide shot showing the whole environment; match cut on action): O Coringa" in texto)
        assertTrue(texto.endsWith(LigacaoEntreOsPlanos.somDoVideo(p)))
        // O gerador pede 20 s (durações fixas): a sobra fica com o último plano, no prompt e na divisão.
        val seq20 = SQ.daSequencia(p, P.plano(p, "p1")!!)
        val em20 = SQ.prompt(p, seq20, duracaoPedidaMs = 20_000)
        assertTrue(em20.startsWith("A single 20-second video with 3 shots"))
        assertTrue("Shot 3 (9–20 s," in em20)
        assertEquals(listOf(6_000L, 3_000L, 11_000L), SQ.duracoesNoVideo(p, seq20, 20_000))
        assertEquals(listOf(6_000L, 3_000L, 8_000L), SQ.duracoesNoVideo(p, seq20, null))
        // Primeiro plano em continua e corta: 1 s de continuação antes do plano 1.
        val q = P.definirLigacao(P.adicionar(ProjetoDeVideoDoEstudio(), P.novo("p0", "Antes", 5_000, 0)), "p0", null, null)
            .let { var r = it; projeto().planos.forEach { pl -> r = P.adicionar(r, pl.copy(posicaoMs = 0)) }; r }
            .let { P.definirLigacao(it, "p1", LigacaoComOAnterior.CONTINUA_E_CORTA, null) }
            .let { SQ.juntarComOProximo(it, "p1", 45_000, "s")!! }
        val seq = SQ.daSequencia(q, P.plano(q, "p1")!!)
        // O limite conta o segundo de continuação: 6 + 3 + 1 = 10 s não cabe em 9,5 s.
        assertNull(SQ.juntarComOProximo(P.definirLigacao(q, "p1", LigacaoComOAnterior.CONTINUA_E_CORTA, null).let { SQ.separar(it, "p2", "z") }, "p1", 9_500, "w"))
        assertEquals(listOf(1_000L, 7_000L), SQ.inicios(seq, SQ.comContinuacao(q, seq)))
        assertEquals(10_000L, SQ.duracaoDoVideoMs(q, seq))
        assertTrue("Plano 1 (1–7 s)" in SQ.prompt(q, seq))
    }

    @Test
    fun divisaoDoVideo() {
        // Vídeo de 20 s para 6 + 3 + 8 = 17 s planejados: as fronteiras esticam.
        val f = SQ.fronteirasPlanejadas(listOf(6_000, 3_000, 8_000), 0, 17_000)
        assertEquals(listOf(6_000L, 9_000L), f)
        val g = SQ.fronteirasPlanejadas(listOf(6_000, 3_000, 8_000), 1_000, 18_000)
        assertEquals(listOf(7_000L, 10_000L), g)
        assertEquals(listOf(0L to 6_200L, 6_200L to 9_000L, 9_000L to 17_000L), SQ.pedacos(0, listOf(6_200, 9_000), 17_000))
        // Cada plano recebe o seu pedaço; o seguinte entra colado no anterior.
        var p = SQ.juntarComOProximo(projeto(), "p1", 45_000, "s1")!!
        val base = TakeDoPlano("t", "file:///longo.mp4", "Longo", 17_000)
        var n = 0
        p = P.adicionarTakesDaSequencia(p, listOf("p1" to base.copy(id = "t1", fimMs = 6_200), "p2" to base.copy(id = "t2", inicioMs = 6_200, fimMs = 9_000))) { "c${++n}" }
        val c1 = p.clipes.first { it.id == P.plano(p, "p1")!!.idDoVideo }
        val c2 = p.clipes.first { it.id == P.plano(p, "p2")!!.idDoVideo }
        assertEquals(0L to 6_200L, c1.inicioMs to c1.fimMs)
        assertEquals(6_200L to 9_000L, c2.inicioMs to c2.fimMs)
        assertEquals(c1.posicaoMs + c1.duracaoNaLinhaMs, c2.posicaoMs)
        assertEquals(9_000L, E.desserializar(E.serializar(p))!!.planos.first { it.id == "p2" }.takes.single().fimMs)
    }

    @Test
    fun modeloERoteiro() {
        listOf("happy_wan", "happywan", "Happ Wan", "happy__wan-2", "HAPPYWAN").forEach { assertEquals(45, SQ.duracaoMaximaDoModelo(it), it) }
        assertNull(SQ.duracaoMaximaDoModelo("kling4_0"))
        val resposta = """
            PLANO | 6
            SEQUENCIA: 1
            PROMPT: A
            PLANO | 4
            SEQUENCIA: 1
            PROMPT: B
            PLANO | 5
            SEQUENCIA: 2
            PROMPT: C
            PLANO | 8
            SEQUENCIA: 2
            PROMPT: D
            PLANO | 10
            SEQUENCIA: 2
            PROMPT: E
        """.trimIndent()
        val planos = RoteiroDoEstudio.lerPlanos(resposta, "Cena")
        assertEquals(listOf(1, 1, 2, 2, 2), planos.map { it.sequencia })
        assertEquals(listOf(listOf(0, 1), listOf(2, 3, 4)), RoteiroDoEstudio.gruposDeSequencia(planos, 45))
        // Limite menor: o grupo 2 quebra (5 + 8 = 13; + 10 passaria de 15) e o 10 fica sozinho.
        assertEquals(listOf(listOf(0, 1), listOf(2, 3)), RoteiroDoEstudio.gruposDeSequencia(planos, 15))
        val pedido = RoteiroDoEstudio.mensagensDosPlanos(RoteiroDoProjetoDeVideo(ideia = "x", historia = "y"), emptyList(), listOf(CenaDoRoteiro("A", "a", 20)), 0, duracaoMaximaS = 45).last().conteudo
        assertTrue("SEQUENCIA: <número da sequência>" in pedido)
        val curto = RoteiroDoEstudio.mensagensDosPlanos(RoteiroDoProjetoDeVideo(ideia = "x", historia = "y"), emptyList(), listOf(CenaDoRoteiro("A", "a", 20)), 0).last().conteudo
        assertTrue("SEQUENCIA" !in curto)
    }
}
