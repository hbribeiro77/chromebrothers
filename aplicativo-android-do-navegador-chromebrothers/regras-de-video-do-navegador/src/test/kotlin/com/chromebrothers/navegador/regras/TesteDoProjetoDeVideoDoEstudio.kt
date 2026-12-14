package com.chromebrothers.navegador.regras

import com.chromebrothers.navegador.regras.EdicaoDoProjetoDeVideoDoEstudio as E
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class TesteDoProjetoDeVideoDoEstudio {
    private fun clipe(id: String, inicio: Long, fim: Long, fonte: Long = 10_000, velocidade: Float = 1f) =
        ClipeDoProjetoDeVideo(id, "file:///$id.mp4", id, fonte, inicio, fim, velocidade, largura = 1920, altura = 1080)

    /** a: 0–4 s; b: 4–5 s (2x). */
    private val projeto = projetoEmSequencia(clipe("a", 0, 4_000), clipe("b", 1_000, 3_000, velocidade = 2f))

    @Test
    fun duracaoConsideraAVelocidade() {
        assertEquals(1_000, projeto.clipes[1].duracaoNaLinhaMs)
        assertEquals(5_000, E.duracaoTotalMs(projeto))
        assertEquals(4_000, E.inicioNaLinhaMs(projeto, 1))
    }

    @Test
    fun localizarAchaOClipeEOPontoNoArquivo() {
        assertEquals(E.Posicao(0, 2_500, 2_500), E.localizar(projeto, 2_500))
        // 500 ms na linha do clipe em 2x = 1000 ms do arquivo, a partir do início 1000.
        assertEquals(E.Posicao(1, 500, 2_000), E.localizar(projeto, 4_500))
        assertEquals(E.Posicao(1, 1_000, 3_000), E.localizar(projeto, 5_000))
        assertNull(E.localizar(projeto, 99_999))
        assertNull(E.localizar(ProjetoDeVideoDoEstudio(), 0))
    }

    @Test
    fun dividirParteNoPontoDoArquivo() {
        val r = E.dividir(projeto, 4_500, "b2")!!
        assertEquals(listOf("a", "b", "b2"), r.clipes.map { it.id })
        assertEquals(1_000L to 2_000L, r.clipes[1].inicioMs to r.clipes[1].fimMs)
        assertEquals(2_000L to 3_000L, r.clipes[2].inicioMs to r.clipes[2].fimMs)
        assertEquals(4_500, r.clipes[2].posicaoMs)
        assertEquals(E.duracaoTotalMs(projeto), E.duracaoTotalMs(r))
    }

    @Test
    fun dividirPertoDaBordaNaoFaz() {
        assertNull(E.dividir(projeto, 100, "x"))
        assertNull(E.dividir(projeto, 3_950, "x"))
    }

    @Test
    fun apararRespeitaArquivoEDuracaoMinima() {
        assertEquals(0L, E.aparar(projeto, 0, inicioMs = -500).clipes[0].inicioMs)
        assertEquals(3_800L, E.aparar(projeto, 0, inicioMs = 3_990).clipes[0].inicioMs)
        assertEquals(10_000L, E.aparar(projeto, 0, fimMs = 50_000).clipes[0].fimMs)
        assertEquals(200L, E.aparar(projeto, 0, fimMs = 10).clipes[0].fimMs)
    }

    @Test
    fun comImaOsSeguintesAndamJunto() {
        // a perde 1 s no fim: b vem para 3 s.
        assertEquals(3_000, E.aparar(projeto, 0, fimMs = 3_000, ima = true).clipes[1].posicaoMs)
        // a perde 1 s no começo: a fica no 0 e b vem para 3 s.
        val r = E.aparar(projeto, 0, inicioMs = 1_000, ima = true)
        assertEquals(0L to 3_000L, r.clipes[0].posicaoMs to r.clipes[1].posicaoMs)
        // Excluir puxa; mais devagar empurra.
        assertEquals(0, E.remover(projeto, 0, ima = true).clipes.single().posicaoMs)
        assertEquals(8_000, E.definirVelocidade(projeto, 0, 0.5f, ima = true).clipes[1].posicaoMs)
    }

    @Test
    fun comImaABordaDaEsquerdaAcompanhaODedoEOVaoFechaAoSoltar() {
        // No meio do gesto: a borda anda para 1 s (o fim e b ficam parados).
        val g = E.aparar(projeto, 0, inicioMs = 1_000, ima = true, arrastando = true)
        assertEquals(1_000L to 4_000L, g.clipes[0].posicaoMs to g.clipes[1].posicaoMs)
        // Esticar pela esquerda num vão: a borda entra no vão, ninguém anda.
        val comVao = E.aparar(projeto, 0, inicioMs = 1_000, ima = false)
        val r = E.aparar(comVao, 0, inicioMs = 500, ima = true)
        assertEquals(500L to 4_000L, r.clipes[0].posicaoMs to r.clipes[1].posicaoMs)
        // Sem vão antes: cresce para a direita e empurra b.
        val cheio = E.aparar(r, 0, inicioMs = 0, ima = true)
        val maisAinda = E.aparar(E.aparar(projeto, 0, inicioMs = 1_000, ima = true), 0, inicioMs = 0, ima = true)
        assertEquals(0L to 4_000L, cheio.clipes[0].posicaoMs to cheio.clipes[1].posicaoMs)
        assertEquals(0L to 4_000L, maisAinda.clipes[0].posicaoMs to maisAinda.clipes[1].posicaoMs)
    }

    @Test
    fun quadroAQuadroAndaUmQuadroDoArquivo() {
        val qps = { _: ClipeDoProjetoDeVideo -> 24f }
        // 24 qps: quadros em 0, 41,67, 83,33 ms… (o seek vai para o começo arredondado para cima).
        assertEquals(42L, E.quadroVizinho(projeto, 0, +1, qps))
        assertEquals(84L, E.quadroVizinho(projeto, 42, +1, qps))
        assertEquals(42L, E.quadroVizinho(projeto, 84, -1, qps))
        assertEquals(0L, E.quadroVizinho(projeto, 42, -1, qps))
        assertEquals(0L, E.quadroVizinho(projeto, 0, -1, qps))
        // Sem saber o qps: 30.
        assertEquals(34L, E.quadroVizinho(projeto, 0, +1) { null })
        assertEquals(12, E.quadroNoSegundo(projeto, 1_510, qps))
    }

    @Test
    fun semImaFicaOVaoMasNinguemPassaPorCima() {
        // Encurtar o fim deixa o vão; o começo anda (o fim fica parado).
        assertEquals(4_000, E.aparar(projeto, 0, fimMs = 3_000, ima = false).clipes[1].posicaoMs)
        val r = E.aparar(projeto, 0, inicioMs = 1_000, ima = false)
        assertEquals(1_000L to 4_000L, r.clipes[0].posicaoMs to r.clipes[1].posicaoMs)
        // Esticar de volta o começo não passa do 0.
        assertEquals(0L, E.aparar(r, 0, inicioMs = 0, ima = false).clipes[0].posicaoMs)
        assertEquals(4_000, E.remover(projeto, 0, ima = false).clipes.single().posicaoMs)
        // Crescer empurra o de depois mesmo sem ímã.
        assertEquals(8_000, E.definirVelocidade(projeto, 0, 0.5f, ima = false).clipes[1].posicaoMs)
    }

    @Test
    fun duplicarInserirETrocar() {
        val d = E.duplicar(projeto, 0, "a2")
        assertEquals(listOf("a" to 0L, "a2" to 4_000L, "b" to 8_000L), d.clipes.map { it.id to it.posicaoMs })
        // Inserir no meio empurra só quem está no caminho.
        val i = E.inserir(projeto, clipe("x", 0, 500), "v1", 4_000)
        assertEquals(4_500, i.clipes.first { it.id == "b" }.posicaoMs)
        val longe = E.inserir(projeto, clipe("x", 0, 500), "v1", 9_000)
        assertEquals(4_000, longe.clipes.first { it.id == "b" }.posicaoMs)
        // Trocar com o vizinho mantém o vão.
        val comVao = projeto.copy(clipes = projeto.clipes.mapIndexed { k, c -> if (k == 1) c.copy(posicaoMs = 6_000) else c })
        val t = E.trocarComVizinho(comVao, 0, +1)!!
        assertEquals(0L to 3_000L, t.clipes[1].posicaoMs to t.clipes[0].posicaoMs)
        assertNull(E.trocarComVizinho(projeto, 0, -1))
    }

    @Test
    fun soltarPelaMetadeDoClipe() {
        assertEquals(0, E.posicaoParaSoltar(projeto, "v1", 1_000))
        assertEquals(4_000, E.posicaoParaSoltar(projeto, "v1", 3_000))
        assertEquals(9_000, E.posicaoParaSoltar(projeto, "v1", 9_000))
    }

    @Test
    fun velocidadeEAudio() {
        assertEquals(3f, E.definirVelocidade(projeto, 0, 9f).clipes[0].velocidade)
        assertEquals(true, E.alternarAudio(projeto, 0).clipes[0].semAudio)
    }

    @Test
    fun razaoDeSaida() {
        assertEquals(1920f / 1080f, E.razaoDeSaida(projeto))
        assertEquals(9f / 16f, E.razaoDeSaida(projeto.copy(proporcao = ProporcaoDoVideoDoEstudio.RETRATO)))
        assertNull(E.razaoDeSaida(ProjetoDeVideoDoEstudio()))
    }

    @Test
    fun gravaELeDeVolta() {
        val estranho = projeto.copy(
            clipes = projeto.clipes + clipe("c", 0, 500).copy(
                titulo = "tab\taqui e\nlinha", uri = "content://x/y%20z", semAudio = true, posicaoMs = 7_000, trilha = "v1",
            ),
            proporcao = ProporcaoDoVideoDoEstudio.QUADRADO,
        )
        assertEquals(estranho, E.desserializar(E.serializar(estranho)))
        assertNull(E.desserializar("outra coisa"))
    }

    @Test
    fun imagemTemDuracaoPadraoENaoMudaVelocidadeNemAudio() {
        val img = E.clipeDeImagem("i", "file:///i.png", "i", 800, 600)
        assertEquals(3_000, img.duracaoNaLinhaMs)
        val p = projetoEmSequencia(img)
        assertEquals(p, E.definirVelocidade(p, 0, 2f))
        assertEquals(p, E.alternarAudio(p, 0))
        assertEquals(60_000L, E.aparar(p, 0, fimMs = 999_999).clipes[0].fimMs)
        assertEquals(p, E.desserializar(E.serializar(p)))
    }

    @Test
    fun projetoAntigoViraATrilhaDeBaixoEmSequencia() {
        // Formato de antes: sem imagem/posição/trilha nos clipes, com a linha "video" da principal.
        val antigo = listOf(
            "projeto-de-video-do-estudio 1",
            "proporcao\tORIGINAL",
            "clipe\ta\tfile%3A%2F%2F%2Fa.mp4\ta\t10000\t0\t4000\t1.0\tfalse\t1920\t1080",
            "clipe\tb\tfile%3A%2F%2F%2Fb.mp4\tb\t10000\t1000\t3000\t2.0\tfalse\t1920\t1080",
            "video\tfalse\ttrue\t0.5",
        ).joinToString("\n")
        val p = E.desserializar(antigo)!!
        assertEquals(listOf(0L, 4_000L), p.clipes.map { it.posicaoMs })
        val t = p.trilhasDeVideo.single()
        assertEquals(listOf("Vídeo 1", false, true, 0.5f), listOf(t.nome, t.visivel, t.mudo, t.volume))
        assertEquals(listOf(t.id, t.id), p.clipes.map { it.trilha })
    }

    @Test
    fun projetoComClipesPorCimaDaVersaoDeTesteTambemLe() {
        val antigo = listOf(
            "projeto-de-video-do-estudio 1",
            "clipe\ta\tfile%3A%2F%2F%2Fa.mp4\ta\t10000\t0\t4000\t1.0\tfalse\t1920\t1080\tfalse",
            "cobertura\tc\tfile%3A%2F%2F%2Fc.mp4\tc\t5000\t0\t5000\t1.0\t854\t480\tfalse\t1500\tv1\tfalse",
            "trilhadevideo\tv1\tV%C3%ADdeo+2\ttrue",
        ).joinToString("\n")
        val p = E.desserializar(antigo)!!
        assertEquals(listOf("Vídeo 2", "Vídeo 1"), p.trilhasDeVideo.map { it.nome })
        val c = p.clipes.first { it.id == "c" }
        assertEquals(listOf(1_500L, "v1", false), listOf(c.posicaoMs, c.trilha, c.semAudio))
        assertEquals(6_500, E.duracaoTotalMs(p))
    }
}
