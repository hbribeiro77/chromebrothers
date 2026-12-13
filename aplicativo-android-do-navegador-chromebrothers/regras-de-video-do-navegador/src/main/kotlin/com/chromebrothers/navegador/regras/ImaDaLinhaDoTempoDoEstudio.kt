package com.chromebrothers.navegador.regras

import kotlin.math.abs

/**
 * Posicionamento magnético da linha do tempo do editor de vídeo: ao arrastar ou aparar, a borda que
 * passa perto de um ponto importante (começo, emendas dos clipes, bordas dos outros blocos de áudio,
 * agulha) gruda nele.
 */
object ImaDaLinhaDoTempoDoEstudio {
    /** Onde grudou: o valor corrigido e o ponto (ms da linha do tempo) para desenhar a guia. */
    data class Encaixe(val valor: Long, val guiaMs: Long?)

    /**
     * Pontos que atraem: o zero, as emendas dos clipes (até antes do clipe [ateOClipe], quando os de
     * depois andam junto com quem está sendo aparado), as bordas dos blocos de áudio (menos o [semOAudio])
     * e a agulha, se dada.
     */
    fun pontos(
        p: ProjetoDeVideoDoEstudio,
        semOAudio: Int? = null,
        ateOClipe: Int? = null,
        agulhaMs: Long? = null,
    ): List<Long> {
        val pontos = mutableSetOf(0L)
        var inicio = 0L
        p.clipes.forEachIndexed { i, c ->
            if (ateOClipe != null && i >= ateOClipe) return@forEachIndexed
            inicio += c.duracaoNaLinhaMs
            pontos += inicio
        }
        p.audios.forEachIndexed { i, a ->
            if (i == semOAudio) return@forEachIndexed
            pontos += a.posicaoMs
            pontos += a.fimNaLinhaMs
        }
        agulhaMs?.let { pontos += it }
        return pontos.sorted()
    }

    /** Uma borda em [msNaLinha]: o ponto mais perto, se estiver a até [limiarMs]. */
    fun encaixarBorda(msNaLinha: Long, pontos: List<Long>, limiarMs: Long): Encaixe {
        val perto = pontos.minByOrNull { abs(it - msNaLinha) }
        return if (perto != null && abs(perto - msNaLinha) <= limiarMs) Encaixe(perto, perto) else Encaixe(msNaLinha, null)
    }

    /**
     * Bloco inteiro de [duracaoMs] começando em [inicioMs]: gruda o começo ou o fim, o que estiver mais
     * perto de um ponto. Devolve o novo começo.
     */
    fun encaixarBloco(inicioMs: Long, duracaoMs: Long, pontos: List<Long>, limiarMs: Long): Encaixe {
        val pelaFrente = encaixarBorda(inicioMs, pontos, limiarMs)
        val pelaCauda = encaixarBorda(inicioMs + duracaoMs, pontos, limiarMs)
        val distFrente = pelaFrente.guiaMs?.let { abs(it - inicioMs) }
        val distCauda = pelaCauda.guiaMs?.let { abs(it - (inicioMs + duracaoMs)) }
        return when {
            distFrente == null && distCauda == null -> Encaixe(inicioMs, null)
            distCauda == null || (distFrente != null && distFrente <= distCauda) -> pelaFrente
            else -> Encaixe(pelaCauda.valor - duracaoMs, pelaCauda.guiaMs)
        }
    }
}
