package com.chromebrothers.navegador.regras

import com.chromebrothers.navegador.regras.EdicaoDoProjetoDeVideoDoEstudio as E
import com.chromebrothers.navegador.regras.EdicaoDosPlanosDoProjetoDeVideo as P
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TesteDaLigacaoEntreOsPlanos {
    private fun projeto(): ProjetoDeVideoDoEstudio {
        var p = P.adicionar(ProjetoDeVideoDoEstudio(), P.novo("p1", "Batgirl no telhado", 5_000, 0))
        p = P.adicionar(p, P.novo("p2", "Ela salta", 3_000, 0))
        return P.adicionar(p, P.novo("p3", "Cai no beco", 4_000, 0))
    }

    @Test
    fun anteriorEPadrao() {
        val p = projeto()
        assertNull(LigacaoEntreOsPlanos.anterior(p, "p1"))
        assertEquals("p2", LigacaoEntreOsPlanos.anterior(p, "p3")!!.id)
        // O primeiro não tem ligação; os outros usam o padrão (outro ângulo) até escolher.
        assertNull(LigacaoEntreOsPlanos.efetiva(p, P.plano(p, "p1")!!))
        assertEquals(LigacaoComOAnterior.OUTRO_ANGULO, LigacaoEntreOsPlanos.efetiva(p, P.plano(p, "p2")!!))
        // Mover p3 para antes de todos muda quem é o anterior.
        val q = P.mover(p, "p3", 0)
        // Empate em 0 s: vale a ordem da lista (p1 antes de p3).
        assertNull(LigacaoEntreOsPlanos.anterior(q, "p1"))
        assertEquals("p1", LigacaoEntreOsPlanos.anterior(q, "p3")!!.id)
    }

    @Test
    fun promptEGravacao() {
        var p = P.definirLigacao(projeto(), "p2", LigacaoComOAnterior.CORTE_NA_ACAO, EnquadramentoDoPlano.CONTRAPLANO)
        val texto = LigacaoEntreOsPlanos.promptParaGerar(p, P.plano(p, "p2")!!)
        assertTrue(texto.startsWith("Ela salta\n\nCorte na ação"))
        assertTrue(texto.contains("(Batgirl no telhado)"))
        assertTrue(texto.contains("contraplano"))
        val som = "\n\n" + LigacaoEntreOsPlanos.somDoVideo(p)
        assertEquals("Batgirl no telhado$som", LigacaoEntreOsPlanos.promptParaGerar(p, P.plano(p, "p1")!!))
        p = P.definirLigacao(p, "p3", LigacaoComOAnterior.NOVA_CENA, null)
        assertEquals("Cai no beco$som", LigacaoEntreOsPlanos.promptParaGerar(p, P.plano(p, "p3")!!))
        assertEquals(null, LigacaoComOAnterior.NOVA_CENA.papelDoUltimoQuadro)
        assertEquals(PapelDaReferencia.QUADRO_INICIAL, LigacaoComOAnterior.CONTINUACAO.papelDoUltimoQuadro)
        assertEquals(p.planos, E.desserializar(E.serializar(p))!!.planos)
    }

    @Test
    fun quadroChave() {
        var p = P.definirLigacao(projeto(), "p3", LigacaoComOAnterior.CONTINUACAO, EnquadramentoDoPlano.DE_CIMA)
        val primeiro = LigacaoEntreOsPlanos.promptDoQuadroChave(p, P.plano(p, "p1")!!)
        assertEquals(LigacaoEntreOsPlanos.QUADRO_CHAVE_INICIO + "\n\nBatgirl no telhado", primeiro)
        val terceiro = LigacaoEntreOsPlanos.promptDoQuadroChave(p, P.plano(p, "p3")!!)
        assertTrue(terceiro.contains("Cai no beco\n\nO mesmo instante do fim do plano anterior"))
        assertTrue(terceiro.contains("olhando de cima"))
        // Na imagem, o último quadro do anterior é sempre só clima (até na continuação direta).
        assertEquals(PapelDaReferencia.CLIMA, LigacaoEntreOsPlanos.papelDoUltimoQuadroNoQuadroChave(p, P.plano(p, "p3")!!))
        assertNull(LigacaoEntreOsPlanos.papelDoUltimoQuadroNoQuadroChave(p, P.plano(p, "p1")!!))

        // O quadro-chave entra como quadro inicial; o que havia vira clima.
        p = P.adicionarQuadroChave(p, "p2", ReferenciaDoPlano("r1", PapelDaReferencia.QUADRO_INICIAL, arquivo = "ref-a.jpg"))
        p = P.adicionarQuadroChave(p, "p2", ReferenciaDoPlano("r2", PapelDaReferencia.QUADRO_INICIAL, arquivo = "ref-b.jpg"))
        val refs = P.plano(p, "p2")!!.referencias
        assertEquals(listOf("r1" to PapelDaReferencia.CLIMA, "r2" to PapelDaReferencia.QUADRO_INICIAL), refs.map { it.id to it.papel })
        // O mesmo arquivo não entra duas vezes.
        assertEquals(p, P.adicionarQuadroChave(p, "p2", ReferenciaDoPlano("r3", PapelDaReferencia.QUADRO_INICIAL, arquivo = "ref-b.jpg")))
    }

    @Test
    fun idiomaESom() {
        var p = projeto()
        // Padrão: português, sem música.
        assertEquals("Falas e narração em português do Brasil. Sem música de fundo: apenas som ambiente, efeitos sonoros e falas.", LigacaoEntreOsPlanos.somDoVideo(p))
        p = P.definirLigacao(p.copy(idioma = "en", semMusica = false), "p2", LigacaoComOAnterior.OUTRO_ANGULO, EnquadramentoDoPlano.CLOSE)
        p = P.descrever(p, "p2", "She jumps\nFala: \"Not today.\"")
        val texto = LigacaoEntreOsPlanos.promptParaGerar(p, P.plano(p, "p2")!!)
        assertEquals(
            "She jumps\nDialogue: \"Not today.\"\n\nCut: same scene as the previous shot, now in a close-up on the face. " +
                "Do not continue the previous frame.\n\nAll dialogue and narration are spoken in English.",
            texto,
        )
        assertTrue(LigacaoEntreOsPlanos.promptDoQuadroChave(p, P.plano(p, "p1")!!).startsWith(LigacaoEntreOsPlanos.QUADRO_CHAVE_INICIO_EN))
        // Idioma e música ficam gravados; projeto antigo com roteiro em inglês herda o idioma.
        val lido = E.desserializar(E.serializar(p))!!
        assertEquals("en", lido.idioma)
        assertEquals(false, lido.semMusica)
        val antigo = E.serializar(projeto().copy(roteiro = RoteiroDoProjetoDeVideo(ideia = "x", idioma = "en")))
            .lines().filterNot { it.startsWith("filme") }.joinToString("\n")
        assertEquals("en", E.desserializar(antigo)!!.idioma)
        assertEquals(true, E.desserializar(antigo)!!.semMusica)
        // Instruções dos papéis em inglês, e trocar de língua não acumula blocos.
        val com = PapeisDasReferencias.comInstrucoes("Prompt", listOf(PapelDaReferencia.CLIMA), ingles = true)
        assertEquals("Prompt\n\nRole of the reference images:\nReference image 1: ${PapelDaReferencia.CLIMA.instrucaoEn}.", com)
        assertEquals(1, Regex("Imagem de referência").findAll(PapeisDasReferencias.comInstrucoes(com, listOf(PapelDaReferencia.CLIMA))).count())
        assertEquals("Prompt", PapeisDasReferencias.semInstrucoes(com))
    }

    @Test
    fun continuaECorta() {
        val p = P.definirLigacao(projeto(), "p2", LigacaoComOAnterior.CONTINUA_E_CORTA, null)
        assertEquals(PapelDaReferencia.QUADRO_INICIAL, LigacaoComOAnterior.CONTINUA_E_CORTA.papelDoUltimoQuadro)
        assertTrue(LigacaoComOAnterior.CONTINUA_E_CORTA.mandaOFimDoAnterior)
        val comVideo = LigacaoEntreOsPlanos.promptParaGerar(p, P.plano(p, "p2")!!, comVideoDoAnterior = true)
        assertTrue(comVideo.contains("do vídeo de referência"))
        assertTrue(comVideo.contains("corte seco para um close"))
        assertTrue(!LigacaoEntreOsPlanos.promptParaGerar(p, P.plano(p, "p2")!!).contains("vídeo de referência"))
        assertEquals(LigacaoComOAnterior.CONTINUA_E_CORTA, RoteiroDoEstudio.lerLigacao("cortar"))
        assertEquals(LigacaoComOAnterior.CONTINUA_E_CORTA, RoteiroDoEstudio.lerLigacao("Continua e corta"))
        assertEquals(LigacaoComOAnterior.CONTINUACAO, RoteiroDoEstudio.lerLigacao("continua"))
        assertEquals(LigacaoComOAnterior.CORTE_NA_ACAO, RoteiroDoEstudio.lerLigacao("Corte na ação"))
    }

    @Test
    fun corteNoComecoDoTake() {
        val tempos = (1..10).map { it * 100L }
        // Movimento normal (~5) e um salto grande entre 500 e 600 ms.
        val dif = listOf(5.0, 6.0, 4.0, 5.0, 60.0, 5.0, 7.0, 4.0, 6.0)
        assertEquals(600L, CorteNoComecoDoTake.escolher(tempos, dif))
        // Sem salto que se destaque: nada.
        assertNull(CorteNoComecoDoTake.escolher(tempos, listOf(20.0, 25.0, 22.0, 30.0, 24.0, 21.0, 23.0, 26.0, 22.0)))
        assertEquals(600L, CorteNoComecoDoTake.inicio(600L, 5_000L))
        assertEquals(LigacaoEntreOsPlanos.CONTINUACAO_ANTES_DO_CORTE_MS, CorteNoComecoDoTake.inicio(null, 5_000L))
        assertEquals(500L, CorteNoComecoDoTake.inicio(2_000L, 1_500L))
        // O clipe do take começa no corte; o início fica gravado.
        val take = TakeDoPlano("t1", "file:///a.mp4", "A", 5_000, inicioMs = 900)
        assertEquals(900L, P.clipeDoTake(take, "c1").inicioMs)
        val q = P.adicionarTake(projeto(), "p1", take, "c1")!!
        assertEquals(900L, E.desserializar(E.serializar(q))!!.planos.first { it.id == "p1" }.takes.single().inicioMs)
    }
}
