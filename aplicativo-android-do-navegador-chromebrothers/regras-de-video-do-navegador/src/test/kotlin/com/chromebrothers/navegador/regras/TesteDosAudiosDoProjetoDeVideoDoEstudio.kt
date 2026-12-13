package com.chromebrothers.navegador.regras

import com.chromebrothers.navegador.regras.EdicaoDosAudiosDoProjetoDeVideo as A
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TesteDosAudiosDoProjetoDeVideoDoEstudio {
    private fun clipe(id: String, inicio: Long, fim: Long, velocidade: Float = 1f) =
        ClipeDoProjetoDeVideo(id, "file:///$id.mp4", id, 10_000, inicio, fim, velocidade, largura = 1920, altura = 1080)

    private fun audio(id: String, posicao: Long, inicio: Long = 0, fim: Long = 2_000) =
        AudioDoProjetoDeVideo(id, "file:///$id.mp4", id, 10_000, inicio, fim, posicao)

    private val projeto = projetoEmSequencia(clipe("a", 0, 4_000), clipe("b", 1_000, 3_000, velocidade = 2f))

    @Test
    fun separarDeixaOClipeMudoEAlinhaOBloco() {
        val r = A.separar(projeto, 1, "x")!!
        assertTrue(r.clipes[1].semAudio)
        val a = r.audios.single()
        assertEquals(4_000, a.posicaoMs)
        assertEquals(1_000L to 3_000L, a.inicioMs to a.fimMs)
        assertEquals(2f, a.velocidade)
        assertEquals(1_000, a.duracaoNaLinhaMs)
        assertEquals("b", a.idDoClipe)
        // Já separado (mudo): não separa de novo.
        assertNull(A.separar(r, 1, "y"))
    }

    @Test
    fun juntarDevolveOSomAoClipe() {
        val separado = A.separar(projeto, 0, "x")!!
        assertTrue(A.podeJuntar(separado, 0))
        val r = A.juntar(separado, 0)!!
        assertFalse(r.clipes[0].semAudio)
        assertTrue(r.audios.isEmpty())
        // Sem o clipe de origem não há para onde voltar.
        val semClipe = EdicaoDoProjetoDeVideoDoEstudio.remover(separado, 0)
        assertNull(A.juntar(semClipe, 0))
    }

    @Test
    fun apararOInicioSegueOFimParadoNaLinha() {
        val p = projeto.copy(audios = listOf(audio("x", posicao = 1_000, inicio = 500, fim = 2_500)))
        val r = A.aparar(p, 0, inicioMs = 1_000)
        assertEquals(1_500, r.audios[0].posicaoMs)
        assertEquals(p.audios[0].fimNaLinhaMs, r.audios[0].fimNaLinhaMs)
        // Até o começo do arquivo: o bloco cresce para a esquerda.
        val r2 = A.aparar(p, 0, inicioMs = 0)
        assertEquals(500, r2.audios[0].posicaoMs)
        assertEquals(0, r2.audios[0].inicioMs)
        // Puxar para antes do começo da linha do tempo para no zero.
        val perto = projeto.copy(audios = listOf(audio("y", posicao = 200, inicio = 1_000, fim = 3_000)))
        val r3 = A.aparar(perto, 0, inicioMs = 0)
        assertEquals(0, r3.audios[0].posicaoMs)
        assertEquals(800, r3.audios[0].inicioMs)
    }

    @Test
    fun dividirPartePeloPontoNaLinha() {
        val p = projeto.copy(audios = listOf(audio("x", posicao = 1_000)))
        val r = A.dividir(p, 0, 2_000, "y")!!
        assertEquals(listOf(0L to 1_000L, 1_000L to 2_000L), r.audios.map { it.inicioMs to it.fimMs })
        assertEquals(2_000, r.audios[1].posicaoMs)
        assertNull(A.dividir(p, 0, 1_050, "z"))
    }

    @Test
    fun arrastarUmDosEmpilhadosNaoTrocaAsFaixas() {
        // Separação em trilhas: quatro blocos começando juntos, um por faixa, na ordem da lista.
        val p = TrilhasDoProjetoDeVideoDoEstudio.organizar(
            projeto.copy(audios = listOf(audio("o", 0), audio("v", 0), audio("e", 0), audio("m", 0))),
        )
        assertEquals(listOf(0, 1, 2, 3), A.faixas(p))
        // Empurrar a voz para a direita: ela continua na faixa 1, a música na 3.
        val movido = A.mover(p, 1, 300)
        assertEquals(listOf(0, 1, 2, 3), A.faixas(movido))
        assertEquals(listOf(0, 1, 2, 3), A.faixas(A.mover(movido, 1, 5_000)))
        assertEquals(listOf(0, 1, 2, 3), A.faixas(A.aparar(p, 2, inicioMs = 500)))
        // Tirar o de cima: a trilha dele fica, vazia (os outros não sobem).
        assertEquals(listOf(1, 2, 3), A.faixas(A.remover(movido, 0)))
        // A faixa fica gravada no projeto.
        assertEquals(movido, EdicaoDoProjetoDeVideoDoEstudio.desserializar(EdicaoDoProjetoDeVideoDoEstudio.serializar(movido)))
    }

    @Test
    fun sobrepostosVaoParaFaixasDiferentes() {
        val p = projeto.copy(audios = listOf(audio("x", 0), audio("y", 1_000), audio("z", 2_000)))
        assertEquals(listOf(0, 1, 0), A.faixas(p))
        assertEquals(2, A.numeroDeFaixas(p))
        assertEquals(1, A.indiceEm(p, 1_500, 1))
        assertEquals(2, A.indiceEm(p, 2_500, 0))
    }

    @Test
    fun pedacosTemSilencioECortamNoFimDoVideo() {
        val p = TrilhasDoProjetoDeVideoDoEstudio.organizar(
            projeto.copy(audios = listOf(audio("x", 1_000), audio("y", 4_000), audio("z", 7_000))),
        )
        val faixas = A.pedacosDasFaixas(p, limiteMs = 5_000)
        assertEquals(1, faixas.size)
        assertEquals(
            listOf(
                PedacoDaFaixaDeAudio.Silencio(1_000),
                PedacoDaFaixaDeAudio.Trecho(p.audios[0], 0, 2_000),
                PedacoDaFaixaDeAudio.Silencio(1_000),
                PedacoDaFaixaDeAudio.Trecho(p.audios[1], 0, 1_000),
            ),
            faixas[0],
        )
    }

    @Test
    fun gravacaoGuardaOsAudios() {
        val p = A.definirVolume(A.separar(projeto, 1, "x")!!, 0, 0.5f)
        val volta = EdicaoDoProjetoDeVideoDoEstudio.desserializar(EdicaoDoProjetoDeVideoDoEstudio.serializar(p))
        assertEquals(p, volta)
    }
}
