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
        val p = T.organizar(ProjetoDeVideoDoEstudio(listOf(clipe), audios = listOf(audio("x", 0, "Trilha"), audio("solto", 3_000, "Locução"))))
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
        val p = T.alternarVideoMudo(T.renomearTrilha(separado(), "t1", "Minha"))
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
}
