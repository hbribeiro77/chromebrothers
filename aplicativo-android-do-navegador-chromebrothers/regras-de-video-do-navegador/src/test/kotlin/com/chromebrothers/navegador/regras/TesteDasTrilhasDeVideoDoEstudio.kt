package com.chromebrothers.navegador.regras

import com.chromebrothers.navegador.regras.EdicaoDoProjetoDeVideoDoEstudio as E
import com.chromebrothers.navegador.regras.TrilhasDeVideoDoEstudio as V
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TesteDasTrilhasDeVideoDoEstudio {
    private fun clipe(id: String, fim: Long = 3_000, inicio: Long = 0) =
        ClipeDoProjetoDeVideo(id, "file:///$id.mp4", id, 10_000, inicio, fim)

    /** Vídeo 1 com a (0–4 s) e b (4–10 s). */
    private val base = projetoEmSequencia(clipe("a", 4_000), clipe("b", 6_000))

    @Test
    fun organizarCriaATrilhaDeBaixoEDesfazSobreposicao() {
        val p = V.organizar(ProjetoDeVideoDoEstudio(listOf(clipe("x"), clipe("y").copy(posicaoMs = 1_000))))
        assertEquals(listOf("Vídeo 1"), p.trilhasDeVideo.map { it.nome })
        assertEquals(listOf(0L, 3_000L), p.clipes.map { it.posicaoMs })
        assertEquals(p, V.organizar(p))
    }

    @Test
    fun moverParaUmaTrilhaVaziaEDepoisOutroQueNaoCabeVaiParaUmaNovaAcima() {
        val (comTrilha, cima) = V.criarTrilha(base)
        assertEquals(listOf("Vídeo 2", "Vídeo 1"), comTrilha.trilhasDeVideo.map { it.nome })
        // b sobe para a Vídeo 2, a partir de 1,5 s; a Vídeo 1 fica só com a (sem puxar nada).
        val p1 = E.moverClipe(comTrilha, 1, 1_500, cima)
        assertEquals(cima to 1_500L, p1.clipes[1].trilha to p1.clipes[1].posicaoMs)
        assertEquals(7_500, E.duracaoTotalMs(p1))
        // Divide a em 2 s e tenta subir o pedaço de 2–4 s para a Vídeo 2: bate em b, vai para uma nova acima.
        val dividido = E.dividir(p1, 2_000, "a2", indice = 0)!!
        val i = dividido.clipes.indexOfFirst { it.id == "a2" }
        val p2 = E.moverClipe(dividido, i, 2_000, cima)
        assertEquals(listOf("Vídeo 3", "Vídeo 2", "Vídeo 1"), p2.trilhasDeVideo.map { it.nome })
        assertEquals(p2.trilhasDeVideo[0].id, p2.clipes[i].trilha)
        // A Vídeo 1 pode ficar vazia.
        val soA = p2.clipes.indexOfFirst { it.id == "a" }
        val p3 = E.moverClipe(p2, soA, 8_000, cima)
        assertEquals(0, V.blocosNaTrilha(p3, p3.trilhasDeVideo.last().id))
    }

    @Test
    fun excluirTrilhaLevaOsClipesENuncaFicaSemTrilha() {
        val (p, cima) = V.criarTrilha(base)
        val q = E.moverClipe(p, 1, 0, cima)
        val sem = V.excluirTrilha(q, cima)
        assertEquals(listOf("a"), sem.clipes.map { it.id })
        val nada = V.excluirTrilha(sem, sem.trilhasDeVideo.single().id)
        assertEquals(1, nada.trilhasDeVideo.size)
        assertTrue(nada.clipes.isEmpty())
    }

    @Test
    fun achatarMostraODeCimaEPretoOndeNaoHaNada() {
        val (p, cima) = V.criarTrilha(base)
        // c por cima de 2 a 5 s (arquivo 6–9 s) e d sozinho de 12 a 13 s (depois do fim de b: vão preto).
        val c = clipe("c", inicio = 6_000, fim = 9_000)
        val d = clipe("d", 1_000)
        val q = E.inserir(E.inserir(p, c, cima, 2_000), d, cima, 12_000)
        val s = V.achatar(q)
        assertEquals(listOf("a", "c", "b", null, "d"), s.map { it.clipe?.id })
        assertEquals(listOf(0L, 2_000L, 5_000L, 10_000L, 12_000L), s.map { it.inicioNaLinhaMs })
        assertEquals(6_000L to 9_000L, s[1].clipe!!.inicioMs to s[1].clipe!!.fimMs)
        assertEquals(1_000L to 6_000L, s[2].clipe!!.inicioMs to s[2].clipe!!.fimMs)
        // Escondida, a de cima some (e o vão de d fica preto também).
        val escondido = V.alternarVisivel(q, cima)
        assertEquals(listOf("a", "b", null), V.achatar(escondido).map { it.clipe?.id })
    }

    @Test
    fun somPorTrilhaRespeitaMudoESemAudio() {
        val (p, cima) = V.criarTrilha(base)
        val q = E.inserir(p, clipe("c"), cima, 2_000)
        val sons = V.sons(q)
        assertEquals(2, sons.size)
        val deCima = sons.first { it.first.id == cima }.second
        assertEquals(V.PedacoDeSom.Silencio(2_000), deCima[0])
        assertEquals("c", (deCima[1] as V.PedacoDeSom.Trecho).clipe.id)
        assertEquals(1, V.sons(V.alternarMudo(q, cima)).size)
        val semSom = q.copy(clipes = q.clipes.map { if (it.id == "c") it.copy(semAudio = true) else it })
        assertNull(V.sons(semSom).firstOrNull { it.first.id == cima })
    }

    @Test
    fun ficaGravado() {
        val (p, cima) = V.criarTrilha(base)
        var q = E.moverClipe(p, 1, 1_500, cima)
        q = V.renomear(V.definirVolume(V.alternarMudo(V.alternarVisivel(q, cima), cima), cima, 0.5f), cima, "Cortes")
        assertEquals(q, E.desserializar(E.serializar(q)))
    }
}
