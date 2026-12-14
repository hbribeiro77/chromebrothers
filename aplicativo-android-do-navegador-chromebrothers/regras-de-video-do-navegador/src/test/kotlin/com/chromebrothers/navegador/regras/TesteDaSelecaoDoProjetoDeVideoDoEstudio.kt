package com.chromebrothers.navegador.regras

import com.chromebrothers.navegador.regras.SelecaoDoProjetoDeVideoDoEstudio as S
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TesteDaSelecaoDoProjetoDeVideoDoEstudio {
    private fun clipe(id: String, inicio: Long = 0, fim: Long = 2_000) =
        ClipeDoProjetoDeVideo(id, "file:///$id.mp4", id, 10_000, inicio, fim, largura = 1920, altura = 1080)

    private fun audio(id: String, posicao: Long, vinculadoA: String = "") =
        AudioDoProjetoDeVideo(id, "file:///$id.mp4", id, 10_000, 0, 1_000, posicao, trilha = "t1", clipeVinculado = vinculadoA)

    // a 0–2 s, b 2–4 s, c 4–6 s (trilha v1).
    private val base = projetoEmSequencia(clipe("a"), clipe("b"), clipe("c"))

    private fun pos(p: ProjetoDeVideoDoEstudio, id: String) = p.clipes.first { it.id == id }.posicaoMs

    @Test
    fun moverOLoteMantemAsDistanciasEParaNoVizinho() {
        val semB = base.copy(clipes = base.clipes.filter { it.id != "b" })
        val s = SelecaoDoEstudio(clipes = setOf("c"))
        // c pode voltar até encostar em a (2 s), não mais.
        assertEquals(2_000L, pos(S.mover(semB, s, -5_000), "c"))
        // Para a frente, livre.
        assertEquals(7_000L, pos(S.mover(semB, s, 3_000), "c"))
        // a e c juntos andam 1 s e mantêm o vão.
        val r = S.mover(semB, SelecaoDoEstudio(clipes = setOf("a", "c")), 1_000)
        assertEquals(1_000L to 5_000L, pos(r, "a") to pos(r, "c"))
        // Ninguém passa do 0.
        assertEquals(0L, pos(S.mover(semB, SelecaoDoEstudio(clipes = setOf("a", "c")), -9_000), "a"))
    }

    @Test
    fun blocoSoltoMarcadoAndaJuntoMasOVinculadoNao() {
        val p = base.copy(audios = listOf(audio("s", 500), audio("v", 3_000, vinculadoA = "b")))
        val r = S.mover(p, SelecaoDoEstudio(clipes = setOf("c"), audios = setOf("s", "v")), 1_000)
        assertEquals(1_500L, r.audios.first { it.id == "s" }.posicaoMs)
        assertEquals(3_000L, r.audios.first { it.id == "v" }.posicaoMs)
    }

    @Test
    fun excluirComImaPuxaSemImaDeixaOVao() {
        val s = SelecaoDoEstudio(clipes = setOf("a", "b"))
        assertEquals(0L, pos(S.excluir(base, s, ima = true), "c"))
        assertEquals(4_000L, pos(S.excluir(base, s, ima = false), "c"))
    }

    @Test
    fun dividirCortaTudoQueAAgulhaAtravessa() {
        // Outra trilha com d em 1–3 s.
        val d = clipe("d").copy(posicaoMs = 1_000, trilha = "v0")
        val p = TrilhasDeVideoDoEstudio.organizar(base.copy(clipes = base.clipes + d, trilhasDeVideo = base.trilhasDeVideo + TrilhaDeVideo("v0", "Vídeo 2")))
        var n = 0
        val r = S.dividir(p, SelecaoDoEstudio(clipes = setOf("a", "d", "c")), 1_500) { "n${n++}" }!!
        // a e d passam por 1,5 s; c não.
        assertEquals(6, r.clipes.size)
        assertNull(S.dividir(p, SelecaoDoEstudio(clipes = setOf("c")), 1_500) { "x" })
    }

    @Test
    fun duplicarPoeACopiaDepoisDoUltimoEEmpurra() {
        var n = 0
        val (r, copias) = S.duplicar(base, SelecaoDoEstudio(clipes = setOf("a", "b")), { "n${n++}" })
        assertEquals(setOf("n0", "n1"), copias.clipes)
        assertEquals(4_000L to 6_000L, pos(r, "n0") to pos(r, "n1"))
        // c saiu da frente.
        assertEquals(8_000L, pos(r, "c"))
    }

    @Test
    fun duplicarLevaOBlocoVinculadoJunto() {
        val p = base.copy(audios = listOf(audio("v", 2_000, vinculadoA = "b")))
        val (r, _) = S.duplicar(p, SelecaoDoEstudio(clipes = setOf("b")), { "n" })
        val copia = r.audios.first { it.id != "v" }
        assertEquals(4_000L, copia.posicaoMs)
        assertTrue(copia.clipeVinculado == "n")
    }

    @Test
    fun marcarClipeMarcaOsVinculadosJunto() {
        val p = base.copy(audios = listOf(audio("v", 2_000, vinculadoA = "b"), audio("s", 0)))
        val marcado = S.alternarClipe(p, SelecaoDoEstudio(), "b")
        assertEquals(setOf("b") to setOf("v"), marcado.clipes to marcado.audios)
        assertTrue(S.alternarClipe(p, marcado, "b").vazia)
    }

    @Test
    fun depoisDaAgulhaEAlternarSom() {
        assertEquals(setOf("b", "c"), S.depoisDe(base, 2_000).clipes)
        val s = SelecaoDoEstudio(clipes = setOf("a", "b"))
        assertTrue(S.alternarSom(base, s).clipes.filter { it.id in s.clipes }.all { it.semAudio })
        assertTrue(S.alternarSom(S.alternarSom(base, s), s).clipes.none { it.semAudio })
    }
}
