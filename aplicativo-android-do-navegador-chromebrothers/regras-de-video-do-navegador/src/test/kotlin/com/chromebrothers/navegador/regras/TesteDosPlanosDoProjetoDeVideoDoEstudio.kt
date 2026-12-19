package com.chromebrothers.navegador.regras

import com.chromebrothers.navegador.regras.EdicaoDoProjetoDeVideoDoEstudio as E
import com.chromebrothers.navegador.regras.EdicaoDosPlanosDoProjetoDeVideo as P
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TesteDosPlanosDoProjetoDeVideoDoEstudio {
    private fun video(id: String, duracao: Long) =
        ClipeDoProjetoDeVideo(id, "file:///$id.mp4", id, duracao, 0, duracao, largura = 1280, altura = 720)

    /** Vídeo a: 0–4 s na trilha de baixo; planos p1 (5 s) e p2 (3 s) seguidos, de 0 a 8 s. */
    private fun projeto(): ProjetoDeVideoDoEstudio {
        var p = TrilhasDeVideoDoEstudio.organizar(E.inserir(ProjetoDeVideoDoEstudio(), video("a", 4_000), "", 0))
        p = P.adicionar(p, P.novo("p1", "Batgirl pula do telhado\nnoite, chuva", 5_000, 0))
        return P.adicionar(p, P.novo("p2", "Close no rosto", 3_000, 0))
    }

    @Test
    fun planosEntramEmSequenciaNoFimDaTrilha() {
        val p = projeto()
        assertEquals(0, P.plano(p, "p1")!!.posicaoMs)
        assertEquals(5_000, P.plano(p, "p2")!!.posicaoMs)
        assertEquals("Batgirl pula do telhado", P.plano(p, "p1")!!.titulo)
        // Depois de p1: entra entre os dois (os planos são livres, p2 não anda).
        val q = P.adicionar(p, P.novo("p3", "x", 2_000, 0), depoisDe = "p1")
        assertEquals(5_000, P.plano(q, "p3")!!.posicaoMs)
        // A duração total conta os planos que passam do último clipe.
        assertEquals(8_000, E.duracaoTotalMs(p))
    }

    @Test
    fun videoGeradoVaiParaUmaTrilhaLivreSemEmpurrarNada() {
        // Em 0 s a trilha de baixo está ocupada por "a": o vídeo vai para uma trilha nova no topo.
        val p = P.preencher(projeto(), "p1", video("g1", 6_000))!!
        val g = p.clipes.first { it.id == "g1" }
        assertEquals(0, g.posicaoMs)
        assertEquals(2, p.trilhasDeVideo.size)
        assertEquals(p.trilhasDeVideo.first().id, g.trilha)
        assertEquals(0, p.clipes.first { it.id == "a" }.posicaoMs)
        // O plano fica, vinculado, com o tamanho do vídeo.
        val pl = P.plano(p, "p1")!!
        assertEquals("g1", pl.idDoVideo)
        assertEquals(6_000, pl.duracaoMs)
        // Em 5 s a trilha de baixo está livre: p2 vai para ela.
        val q = P.preencher(p, "p2", video("g2", 2_000))!!
        assertEquals(TrilhasDeVideoDoEstudio.daBase(q), q.clipes.first { it.id == "g2" }.trilha)
        assertEquals(2, q.trilhasDeVideo.size)
    }

    @Test
    fun planoJaPreenchidoOuQueSumiuNaoRecebeOutroVideo() {
        val uma = P.preencher(projeto(), "p1", video("g1", 5_000))!!
        assertNull(P.preencher(uma, "p1", video("g2", 5_000)))
        assertNull(P.preencher(projeto(), "nao-existe", video("g", 5_000)))
    }

    @Test
    fun planoEVideoAndamJuntos() {
        val p = P.preencher(projeto(), "p2", video("g2", 2_000))!!
        // Mover o plano move o vídeo.
        val movido = P.mover(p, "p2", 9_000)
        assertEquals(9_000, movido.clipes.first { it.id == "g2" }.posicaoMs)
        assertEquals(9_000, P.plano(movido, "p2")!!.posicaoMs)
        // Mexer no vídeo (aqui: dobrar a velocidade) leva o plano junto.
        val i = movido.clipes.indexOfFirst { it.id == "g2" }
        val rapido = P.acompanharVideos(E.definirVelocidade(movido, i, 2f, ima = false))
        assertEquals(1_000, P.plano(rapido, "p2")!!.duracaoMs)
        // Excluir o vídeo: o plano fica, de novo sem vídeo.
        val semVideo = P.acompanharVideos(E.remover(rapido, rapido.clipes.indexOfFirst { it.id == "g2" }, ima = false))
        assertFalse(P.plano(semVideo, "p2")!!.temVideo)
        assertEquals(9_000, P.plano(semVideo, "p2")!!.posicaoMs)
    }

    @Test
    fun alcasSoValemParaPlanoSemVideo() {
        val p = projeto()
        val maior = P.aparar(p, "p2", null, 12_000)
        assertEquals(7_000, P.plano(maior, "p2")!!.duracaoMs)
        val inicio = P.aparar(p, "p2", 6_000, null)
        assertEquals(6_000, P.plano(inicio, "p2")!!.posicaoMs)
        assertEquals(8_000, P.plano(inicio, "p2")!!.fimMs)
        val comVideo = P.preencher(p, "p2", video("g2", 2_000))!!
        assertEquals(comVideo, P.aparar(comVideo, "p2", null, 20_000))
    }

    @Test
    fun planosSobrevivemAGravacao() {
        val p = P.alternarVisivel(P.preencher(P.descrever(projeto(), "p2", "Close\tno rosto"), "p2", video("g2", 2_000))!!)
        val lido = E.desserializar(E.serializar(p))!!
        assertEquals(p.planos, lido.planos)
        assertFalse(lido.planosVisiveis)
        assertTrue(E.desserializar(E.serializar(projeto()))!!.planosVisiveis)
    }

    private fun take(id: String, duracao: Long, criado: Long = 0) =
        TakeDoPlano(id, "file:///$id.mp4", id, duracao, 1280, 720, criado, origem = "sjinn", modelo = "wan", idDaReceita = "r-$id")

    @Test
    fun primeiroTakeEntraNaLinhaEOsSeguintesSoNaLista() {
        val um = P.adicionarTake(projeto(), "p2", take("t1", 2_000, 1), "c1")!!
        val pl = P.plano(um, "p2")!!
        assertEquals("c1", pl.idDoVideo)
        assertEquals(listOf("t1"), pl.takes.map { it.id })
        assertTrue(pl.takes.single().visto)
        // Segundo take: o vídeo da linha do tempo não muda.
        val dois = P.adicionarTake(um, "p2", take("t2", 4_000, 2), "c2")!!
        val pl2 = P.plano(dois, "p2")!!
        assertEquals("file:///t1.mp4", dois.clipes.first { it.id == "c1" }.uri)
        assertEquals(1, pl2.takesNovos)
        assertEquals("t1", P.takeEmUso(dois, pl2)!!.id)
        // O mesmo arquivo não entra de novo.
        assertEquals(dois, P.adicionarTake(dois, "p2", take("t2", 4_000, 3), "c3"))
        assertNull(P.adicionarTake(dois, "nao-existe", take("t9", 1_000), "c9"))
        // Usar o t2: mesmo clipe e lugar, arquivo novo; o plano cresce junto; o take fica visto.
        val usado = P.usarTake(dois, "p2", "t2", "x")
        val c = usado.clipes.first { it.id == "c1" }
        assertEquals("file:///t2.mp4", c.uri)
        assertEquals(5_000, c.posicaoMs)
        assertEquals(4_000, P.plano(usado, "p2")!!.duracaoMs)
        assertEquals(0, P.plano(usado, "p2")!!.takesNovos)
        // O que está em uso não sai da lista; o outro sai.
        assertEquals(usado, P.removerTake(usado, "p2", "t2"))
        assertEquals(listOf("t2"), P.plano(P.removerTake(usado, "p2", "t1"), "p2")!!.takes.map { it.id })
    }

    @Test
    fun usarTakeDePlanoQuePerdeuOVideoPoeDeNovoNaLinha() {
        val dois = P.adicionarTake(P.adicionarTake(projeto(), "p2", take("t1", 2_000, 1), "c1")!!, "p2", take("t2", 3_000, 2), "c2")!!
        val semVideo = P.acompanharVideos(E.remover(dois, dois.clipes.indexOfFirst { it.id == "c1" }, ima = false))
        val r = P.usarTake(semVideo, "p2", "t2", "novo")
        assertEquals("novo", P.plano(r, "p2")!!.idDoVideo)
        assertEquals("file:///t2.mp4", r.clipes.first { it.id == "novo" }.uri)
    }

    @Test
    fun desfazerNaoPerdeTakesQueChegaram() {
        val antes = P.adicionarTake(projeto(), "p2", take("t1", 2_000, 1), "c1")!!
        val depois = P.adicionarTake(P.mover(antes, "p2", 9_000), "p2", take("t2", 3_000, 2), "c2")!!
        // Voltar para "antes" (sem o t2) mantém o t2 na lista.
        val r = P.manterTakes(depois, antes)
        assertEquals(5_000, P.plano(r, "p2")!!.posicaoMs)
        assertEquals(listOf("t1", "t2"), P.plano(r, "p2")!!.takes.map { it.id })
    }

    @Test
    fun videoDePlanoAntigoViraTake() {
        val p = P.preencher(projeto(), "p1", video("g1", 6_000))!!
        val t = P.plano(p, "p1")!!.takes.single()
        assertEquals("file:///g1.mp4", t.uri)
        assertEquals(6_000, t.duracaoMs)
    }

    @Test
    fun takesSobrevivemAGravacao() {
        val p = P.adicionarTake(P.adicionarTake(projeto(), "p2", take("t1", 2_000, 1), "c1")!!, "p2", take("t2", 3_000, 2).copy(prompt = "a\tb"), "c2")!!
        assertEquals(p.planos, E.desserializar(E.serializar(p))!!.planos)
    }

    @Test
    fun planoQueEraClipeVirouPlanoDaTrilha() {
        // Versão de testes: o plano era um clipe sem arquivo, com a descrição no campo 14.
        val texto = listOf(
            "projeto-de-video-do-estudio 1",
            "proporcao\tORIGINAL",
            "clipe\tx1\t\tCena\t60000\t0\t5000\t1.0\tfalse\t0\t0\ttrue\t2000\tv0\tCena+do+telhado",
            "clipe\tx2\tfile%3A%2F%2F%2Fg.mp4\tg\t4000\t0\t4000\t1.0\tfalse\t0\t0\tfalse\t9000\tv0\tClose",
            "trilhav\tv0\tV%C3%ADdeo+1\ttrue\tfalse\t1.0",
        ).joinToString("\n")
        val p = E.desserializar(texto)!!
        assertEquals(listOf("x2"), p.clipes.map { it.id })
        assertEquals(PlanoDoProjetoDeVideo("p-x1", "Cena do telhado", 2_000, 5_000), p.planos[0])
        assertEquals(PlanoDoProjetoDeVideo("p-x2", "Close", 9_000, 4_000, "x2"), p.planos[1])
    }
}
