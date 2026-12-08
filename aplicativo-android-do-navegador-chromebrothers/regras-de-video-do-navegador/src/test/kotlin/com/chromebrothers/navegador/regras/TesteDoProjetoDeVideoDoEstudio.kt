package com.chromebrothers.navegador.regras

import com.chromebrothers.navegador.regras.EdicaoDoProjetoDeVideoDoEstudio as E
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class TesteDoProjetoDeVideoDoEstudio {
    private fun clipe(id: String, inicio: Long, fim: Long, fonte: Long = 10_000, velocidade: Float = 1f) =
        ClipeDoProjetoDeVideo(id, "file:///$id.mp4", id, fonte, inicio, fim, velocidade, largura = 1920, altura = 1080)

    private val projeto = ProjetoDeVideoDoEstudio(listOf(clipe("a", 0, 4_000), clipe("b", 1_000, 3_000, velocidade = 2f)))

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
        assertEquals(E.Posicao(1, 1_000, 3_000), E.localizar(projeto, 99_999))
        assertNull(E.localizar(ProjetoDeVideoDoEstudio(), 0))
    }

    @Test
    fun dividirParteNoPontoDoArquivo() {
        val r = E.dividir(projeto, 4_500, "b2")!!
        assertEquals(listOf("a", "b", "b2"), r.clipes.map { it.id })
        assertEquals(1_000L to 2_000L, r.clipes[1].inicioMs to r.clipes[1].fimMs)
        assertEquals(2_000L to 3_000L, r.clipes[2].inicioMs to r.clipes[2].fimMs)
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
    fun moverDuplicarRemover() {
        assertEquals(listOf("b", "a"), E.mover(projeto, 0, 1).clipes.map { it.id })
        assertEquals(listOf("a", "a2", "b"), E.duplicar(projeto, 0, "a2").clipes.map { it.id })
        assertEquals(listOf("b"), E.remover(projeto, 0).clipes.map { it.id })
        assertEquals(projeto, E.mover(projeto, 0, 5))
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
            clipes = projeto.clipes + clipe("c", 0, 500).copy(titulo = "tab\taqui e\nlinha", uri = "content://x/y%20z", semAudio = true),
            proporcao = ProporcaoDoVideoDoEstudio.QUADRADO,
        )
        assertEquals(estranho, E.desserializar(E.serializar(estranho)))
        assertNull(E.desserializar("outra coisa"))
    }

    @Test
    fun imagemTemDuracaoPadraoENaoMudaVelocidadeNemAudio() {
        val img = E.clipeDeImagem("i", "file:///i.png", "i", 800, 600)
        assertEquals(3_000, img.duracaoNaLinhaMs)
        val p = ProjetoDeVideoDoEstudio(listOf(img))
        assertEquals(p, E.definirVelocidade(p, 0, 2f))
        assertEquals(p, E.alternarAudio(p, 0))
        assertEquals(60_000L, E.aparar(p, 0, fimMs = 999_999).clipes[0].fimMs)
        assertEquals(p, E.desserializar(E.serializar(p)))
    }

    @Test
    fun projetoAntigoSemCampoDeImagemContinuaLendo() {
        val antigo = E.serializar(projeto).lines().joinToString("\n") { linha ->
            if (linha.startsWith("clipe")) linha.substringBeforeLast('\t') else linha
        }
        assertEquals(projeto, E.desserializar(antigo))
    }

    @Test
    fun insercaoPelaMetadeDoClipe() {
        // a: 0..4000, b: 4000..5000
        assertEquals(0, E.indiceDeInsercao(projeto, 1_000))
        assertEquals(1, E.indiceDeInsercao(projeto, 3_000))
        assertEquals(1, E.indiceDeInsercao(projeto, 4_200))
        assertEquals(2, E.indiceDeInsercao(projeto, 4_800))
        assertEquals(2, E.indiceDeInsercao(projeto, 50_000))
        assertEquals(0, E.indiceDeInsercao(ProjetoDeVideoDoEstudio(), 0))
        assertEquals(listOf("a", "x", "b"), E.inserir(projeto, clipe("x", 0, 500), 1).clipes.map { it.id })
    }
}
