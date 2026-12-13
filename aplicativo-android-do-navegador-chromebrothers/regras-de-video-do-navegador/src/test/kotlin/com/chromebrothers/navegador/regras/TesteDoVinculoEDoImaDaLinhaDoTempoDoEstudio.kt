package com.chromebrothers.navegador.regras

import com.chromebrothers.navegador.regras.EdicaoDosAudiosDoProjetoDeVideo as A
import com.chromebrothers.navegador.regras.EdicaoDoProjetoDeVideoDoEstudio as E
import com.chromebrothers.navegador.regras.ImaDaLinhaDoTempoDoEstudio as Ima
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TesteDoVinculoEDoImaDaLinhaDoTempoDoEstudio {
    private fun clipe(id: String, inicio: Long = 0, fim: Long = 4_000) =
        ClipeDoProjetoDeVideo(id, "file:///$id.mp4", id, 10_000, inicio, fim, largura = 1920, altura = 1080)

    /** Dois clipes de 4 s; o áudio do segundo separado (vinculado, em 4 s). */
    private fun projeto(): ProjetoDeVideoDoEstudio {
        val p = ProjetoDeVideoDoEstudio(listOf(clipe("a"), clipe("b")))
        return A.separar(p, 1, "som")!!
    }

    @Test
    fun audioSeparadoNasceVinculado() {
        val p = projeto()
        assertTrue(p.audios[0].vinculado)
        assertEquals("b", p.audios[0].clipeVinculado)
        assertEquals(4_000, p.audios[0].posicaoMs)
    }

    @Test
    fun vinculadoAcompanhaQuandoOClipeDeAntesEncolhe() {
        val antes = projeto()
        // O primeiro clipe perde 1 s: o segundo (e o som dele) começa em 3 s.
        val depois = A.acompanharClipes(antes, E.aparar(antes, 0, fimMs = 3_000))
        assertEquals(3_000, depois.audios[0].posicaoMs)
        assertEquals(0, depois.audios[0].inicioMs)
    }

    @Test
    fun vinculadoAcompanhaOAparoDoInicioDoProprioClipe() {
        val antes = projeto()
        // O segundo clipe começa 1 s mais adiante no arquivo: a imagem do ms 1000 passa a estar em 4 s,
        // então o som (que continua começando no ms 0) vai para 3 s.
        val depois = A.acompanharClipes(antes, E.aparar(antes, 1, inicioMs = 1_000))
        assertEquals(3_000, depois.audios[0].posicaoMs)
    }

    @Test
    fun vinculadoAcompanhaAoTrocarAOrdemEApareAntesDoZero() {
        val antes = projeto()
        // O segundo clipe vai para o começo: o som vai para 0.
        val trocado = antes.copy(clipes = antes.clipes.reversed())
        assertEquals(0, A.acompanharClipes(antes, trocado).audios[0].posicaoMs)
        // Se andaria para antes do zero, o começo do som é aparado.
        val adiantado = antes.copy(audios = listOf(antes.audios[0].copy(posicaoMs = 3_000)))
        val r = A.acompanharClipes(adiantado, adiantado.copy(clipes = adiantado.clipes.reversed()))
        assertEquals(0, r.audios[0].posicaoMs)
        assertEquals(1_000, r.audios[0].inicioMs)
    }

    @Test
    fun aoVivoNaoAndaDuasVezes() {
        val antes = projeto()
        val passo1 = A.acompanharClipes(antes, E.aparar(antes, 0, fimMs = 3_500))
        val passo2 = A.acompanharClipes(passo1, E.aparar(passo1, 0, fimMs = 3_000))
        assertEquals(3_000, passo2.audios[0].posicaoMs)
        // No fim, o "aplicar" compara com o começo do gesto: dá o mesmo.
        assertEquals(3_000, A.acompanharClipes(antes, passo2).audios[0].posicaoMs)
    }

    @Test
    fun soltoNaoAndaEClipeExcluidoSolta() {
        val antes = A.desvincular(projeto(), 0)
        assertFalse(antes.audios[0].vinculado)
        assertEquals(4_000, A.acompanharClipes(antes, E.aparar(antes, 0, fimMs = 3_000)).audios[0].posicaoMs)
        val vinculado = projeto()
        val semOClipe = A.acompanharClipes(vinculado, vinculado.copy(clipes = vinculado.clipes.take(1)))
        assertFalse(semOClipe.audios[0].vinculado)
        assertEquals(4_000, semOClipe.audios[0].posicaoMs)
    }

    @Test
    fun vincularUsaOClipeDeOrigemOuOQueEstaEmbaixo() {
        val p = A.desvincular(projeto(), 0)
        assertEquals("b", A.vincular(p, 0)!!.audios[0].clipeVinculado)
        val externo = p.copy(audios = listOf(p.audios[0].copy(idDoClipe = "", posicaoMs = 1_000)))
        assertEquals("a", A.vincular(externo, 0)!!.audios[0].clipeVinculado)
        assertNull(A.vincular(ProjetoDeVideoDoEstudio(audios = externo.audios), 0))
    }

    @Test
    fun vinculoFicaGravadoEProjetoAntigoVinculaOSeparado() {
        val p = projeto()
        assertEquals(p, E.desserializar(E.serializar(p)))
        val antigo = E.serializar(p).lines().joinToString("\n") { linha ->
            if (linha.startsWith("audio")) linha.split('\t').take(11).joinToString("\t") else linha
        }
        assertEquals("b", E.desserializar(antigo)!!.audios[0].clipeVinculado)
    }

    @Test
    fun imaGrudaABordaMaisPerto() {
        val p = projeto()
        val pontos = Ima.pontos(p, semOAudio = 0, agulhaMs = 6_100)
        assertEquals(listOf(0L, 4_000L, 6_100L, 8_000L), pontos)
        assertEquals(Ima.Encaixe(4_000, 4_000), Ima.encaixarBorda(4_090, pontos, 100))
        assertEquals(Ima.Encaixe(4_200, null), Ima.encaixarBorda(4_200, pontos, 100))
        // Bloco de 2 s em 2,05 s: o fim (4,05 s) está a 50 ms da emenda; o começo, longe de tudo.
        assertEquals(Ima.Encaixe(2_000, 4_000), Ima.encaixarBloco(2_050, 2_000, pontos, 100))
        // O começo mais perto ganha.
        assertEquals(Ima.Encaixe(6_100, 6_100), Ima.encaixarBloco(6_080, 1_800, pontos, 100))
        // Aparando o clipe 1, só contam as emendas antes dele.
        assertEquals(listOf(0L, 4_000L), Ima.pontos(p, semOAudio = 0, ateOClipe = 1))
    }
}
