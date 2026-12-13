package com.chromebrothers.navegador.regras

import com.chromebrothers.navegador.regras.EdicaoDoProjetoDeVideoDoEstudio as E
import com.chromebrothers.navegador.regras.TrilhasDoProjetoDeVideoDoEstudio as T
import com.chromebrothers.navegador.regras.TrilhasDoProjetoDeVideoDoEstudio.Linha
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TesteDasTrilhasDoProjetoDeVideoDoEstudio {
    private fun audio(id: String, posicao: Long, titulo: String = id, fim: Long = 2_000) =
        AudioDoProjetoDeVideo(id, "file:///$id.mp3", titulo, 10_000, 0, fim, posicao)

    private val clipe = ClipeDoProjetoDeVideo("c", "file:///c.mp4", "c", 10_000, 0, 6_000)

    /** Um áudio solto e a separação dele em quatro, num grupo. */
    private fun separado(): ProjetoDeVideoDoEstudio {
        val p = T.organizar(projetoEmSequencia(clipe).copy(audios = listOf(audio("x", 0, "Trilha"), audio("solto", 3_000, "Locução"))))
        val x = p.audios[0]
        return T.agruparSeparacao(
            p, 0, "Áudio separado",
            listOf(
                "Original" to x.copy(volume = 0f),
                "Voz" to audio("v", 0, "Voz · Trilha"),
                "Efeitos" to audio("e", 0, "Efeitos · Trilha"),
                "Música" to audio("m", 0, "Música · Trilha"),
            ),
        )
    }

    @Test
    fun organizarCriaTrilhasComNomes() {
        val p = T.organizar(ProjetoDeVideoDoEstudio(audios = listOf(audio("a", 0), audio("b", 1_000, "Voz · fala"))))
        assertEquals(listOf("Áudio 1", "Voz"), p.trilhasDeAudio.map { it.nome })
        assertEquals(p, T.organizar(p))
    }

    @Test
    fun separacaoViraGrupoNoLugarDaTrilhaDoBloco() {
        val p = separado()
        // O grupo entra no lugar da trilha do bloco; o outro bloco dela (solto) continua nela, embaixo.
        assertEquals(listOf("Original", "Voz", "Efeitos", "Música", "Áudio 1"), p.trilhasDeAudio.map { it.nome })
        assertEquals("solto", p.audios.last().id)
        val g = p.grupos.single()
        assertTrue(p.trilhasDeAudio.take(4).all { it.grupo == g.id })
        val linhas = T.linhas(p)
        assertEquals(Linha.Grupo(g.id), linhas[0])
        assertEquals(6, linhas.size)
        assertEquals(listOf(1, 2, 3, 4, 5), T.linhaDosBlocos(p))
    }

    @Test
    fun grupoRecolhidoViraUmaLinhaSo() {
        val p = separado()
        val recolhido = T.alternarGrupoExpandido(p, p.grupos[0].id)
        assertEquals(2, T.linhas(recolhido).size)
        assertEquals(listOf(0, 0, 0, 0, 1), T.linhaDosBlocos(recolhido))
    }

    @Test
    fun volumeEMudoDaTrilhaEDoGrupoMultiplicam() {
        val p = separado()
        val voz = p.audios[1]
        val t = voz.trilha
        val g = p.grupos[0].id
        assertEquals(1f, T.volumeEfetivo(p, voz))
        val meio = T.definirVolumeDoGrupo(T.definirVolumeDaTrilha(p, t, 0.5f), g, 0.5f)
        assertEquals(0.25f, T.volumeEfetivo(meio, meio.audios[1]))
        assertEquals(0f, T.volumeEfetivo(T.alternarMudoDoGrupo(p, g), voz))
        // Mudo não entra na montagem.
        val mudo = T.alternarMudoDaTrilha(p, t)
        val trechos = EdicaoDosAudiosDoProjetoDeVideo.pedacosDasFaixas(mudo, 6_000)
            .flatten().filterIsInstance<PedacoDaFaixaDeAudio.Trecho>().map { it.audio.id }
        assertTrue("v" !in trechos)
        assertTrue("x" !in trechos) // o original está a 0%
    }

    @Test
    fun trilhasEGruposFicamGravados() {
        val s = T.renomearTrilha(separado(), "t1", "Minha")
        val p = TrilhasDeVideoDoEstudio.alternarMudo(s, s.trilhasDeVideo.single().id)
        assertEquals(p, E.desserializar(E.serializar(p)))
    }

    @Test
    fun projetoComFaixasAntigasViraTrilhasComGrupo() {
        val antigo = ProjetoDeVideoDoEstudio(
            audios = listOf(
                audio("o", 0, "Original · t"), audio("v", 0, "Voz · t"), audio("e", 0, "Efeitos · t"), audio("m", 0, "Música · t"),
            ),
        )
        val m = T.migrarDasFaixasAntigas(antigo, listOf(0, 1, 2, 3))
        assertEquals(listOf("Original", "Voz", "Efeitos", "Música"), m.trilhasDeAudio.map { it.nome })
        assertEquals(1, m.grupos.size)
        // O texto gravado no formato antigo (campo 11 = número da faixa) também migra.
        val texto = E.serializar(antigo).lines().joinToString("\n") { linha ->
            if (!linha.startsWith("audio")) return@joinToString linha
            val campos = linha.split('\t').toMutableList()
            campos[11] = listOf("o", "v", "e", "m").indexOf(campos[1]).toString()
            campos.joinToString("\t")
        }
        assertEquals(listOf("Original", "Voz", "Efeitos", "Música"), E.desserializar(texto)!!.trilhasDeAudio.map { it.nome })
    }

    @Test
    fun moverParaOutraTrilhaSoSeCouber() {
        val p = T.organizar(ProjetoDeVideoDoEstudio(audios = listOf(audio("a", 0), audio("b", 1_000), audio("c", 5_000))))
        // a e b se sobrepõem: b foi para a trilha 2; c cabe na 1.
        assertEquals(listOf("t1", "t2", "t1"), p.audios.map { it.trilha })
        val c2 = T.moverParaTrilha(p, 2, "t2")!!
        assertEquals("t2", c2.audios[2].trilha)
        // b não cabe na trilha 1 (bate em a).
        assertEquals(null, T.moverParaTrilha(p, 1, "t1"))
        // Para uma trilha nova: ela nasce no fim, e a de onde saiu fica (vazia ou não).
        val novo = T.moverParaTrilha(p, 0, null)!!
        assertEquals(3, novo.trilhasDeAudio.size)
        assertEquals(novo.trilhasDeAudio.last().id, novo.audios[0].trilha)
        assertEquals(novo, T.organizar(novo))
    }

    @Test
    fun trilhaVaziaFicaEPodeSerExcluida() {
        val (p, id) = T.criarTrilha(T.organizar(ProjetoDeVideoDoEstudio(audios = listOf(audio("a", 0)))))
        assertEquals(listOf("Áudio 1", "Áudio 2"), p.trilhasDeAudio.map { it.nome })
        assertEquals(2, T.linhas(p).size)
        // Gravada e lida de volta, a vazia continua lá.
        val lido = E.desserializar(E.serializar(p))!!
        assertEquals(p.trilhasDeAudio, lido.trilhasDeAudio)
        val sem = T.excluirTrilha(p, "t1")
        assertEquals(listOf(id), sem.trilhasDeAudio.map { it.id })
        assertTrue(sem.audios.isEmpty())
    }

    @Test
    fun trilhaNovaDepoisDeUmGrupoEntraDepoisDele() {
        val p = separado()
        val (q, id) = T.criarTrilha(p, depoisDe = p.trilhasDeAudio[1].id)
        assertEquals(4, q.trilhasDeAudio.indexOfFirst { it.id == id })
    }

    @Test
    fun desfazerEExcluirGrupo() {
        val p = T.definirVolumeDoGrupo(separado(), "g1", 0.5f)
        val solto = T.desfazerGrupo(p, "g1")
        assertTrue(solto.grupos.isEmpty())
        assertEquals(5, solto.trilhasDeAudio.size)
        assertEquals(0.5f, solto.trilhasDeAudio[1].volume)
        val sem = T.excluirGrupo(p, "g1")
        assertEquals(listOf("solto"), sem.audios.map { it.id })
        assertEquals(listOf("Áudio 1"), sem.trilhasDeAudio.map { it.nome })
    }
}
