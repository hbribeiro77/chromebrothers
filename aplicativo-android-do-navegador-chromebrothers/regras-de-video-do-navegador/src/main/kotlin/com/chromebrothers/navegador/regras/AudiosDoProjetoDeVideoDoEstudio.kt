package com.chromebrothers.navegador.regras

import kotlin.math.roundToLong

/**
 * Um bloco de áudio na faixa de áudio do editor de vídeo do Estúdio: um trecho de um arquivo
 * (o áudio separado de um clipe, ou um vídeo/áudio solto ali) que começa em [posicaoMs] da linha do tempo,
 * independente dos clipes de vídeo.
 */
data class AudioDoProjetoDeVideo(
    val id: String,
    val uri: String,
    val titulo: String,
    /** Duração do arquivo de origem inteiro. */
    val duracaoDaFonteMs: Long,
    /** Trecho usado do arquivo (início incluso, fim exclusivo), em ms do arquivo. */
    val inicioMs: Long,
    val fimMs: Long,
    /** Onde o bloco começa na linha do tempo (ms do vídeo final). */
    val posicaoMs: Long,
    val velocidade: Float = 1f,
    /** 0 = mudo, 1 = como no arquivo, até 2. */
    val volume: Float = 1f,
    /** Clipe de onde o áudio foi separado ("" = veio de fora): "Juntar de volta" devolve a ele. */
    val idDoClipe: String = "",
) {
    val duracaoDoTrechoMs get() = (fimMs - inicioMs).coerceAtLeast(0L)
    val duracaoNaLinhaMs get() = (duracaoDoTrechoMs / velocidade.toDouble()).roundToLong()
    val fimNaLinhaMs get() = posicaoMs + duracaoNaLinhaMs
}

/** O que cada faixa de áudio toca, em ordem: silêncio ou um trecho de um bloco. */
sealed class PedacoDaFaixaDeAudio {
    data class Silencio(val duracaoMs: Long) : PedacoDaFaixaDeAudio()
    data class Trecho(val audio: AudioDoProjetoDeVideo, val inicioMs: Long, val fimMs: Long) : PedacoDaFaixaDeAudio()
}

object EdicaoDosAudiosDoProjetoDeVideo {
    private const val MINIMO = EdicaoDoProjetoDeVideoDoEstudio.DURACAO_MINIMA_MS

    val VOLUMES = listOf(0f, 0.25f, 0.5f, 0.75f, 1f, 1.5f, 2f)

    /**
     * Tira o áudio do clipe [indice] para a faixa de áudio, alinhado com ele. O clipe fica mudo.
     * null: imagem, ou o clipe já está sem áudio.
     */
    fun separar(p: ProjetoDeVideoDoEstudio, indice: Int, novoId: String): ProjetoDeVideoDoEstudio? {
        val c = p.clipes.getOrNull(indice) ?: return null
        if (c.ehImagem || c.semAudio) return null
        val audio = AudioDoProjetoDeVideo(
            id = novoId,
            uri = c.uri,
            titulo = c.titulo,
            duracaoDaFonteMs = c.duracaoDaFonteMs,
            inicioMs = c.inicioMs,
            fimMs = c.fimMs,
            posicaoMs = EdicaoDoProjetoDeVideoDoEstudio.inicioNaLinhaMs(p, indice),
            velocidade = c.velocidade,
            idDoClipe = c.id,
        )
        val clipes = p.clipes.toMutableList().apply { this[indice] = c.copy(semAudio = true) }
        return p.copy(clipes = clipes, audios = p.audios + audio)
    }

    /** O clipe de onde o bloco saiu ainda está no projeto (e mudo)? */
    fun podeJuntar(p: ProjetoDeVideoDoEstudio, indiceDoAudio: Int): Boolean {
        val a = p.audios.getOrNull(indiceDoAudio) ?: return false
        return a.idDoClipe.isNotEmpty() && p.clipes.any { it.id == a.idDoClipe && it.semAudio }
    }

    /** Devolve o áudio ao clipe de origem (com o som original dele) e tira o bloco da faixa. */
    fun juntar(p: ProjetoDeVideoDoEstudio, indiceDoAudio: Int): ProjetoDeVideoDoEstudio? {
        if (!podeJuntar(p, indiceDoAudio)) return null
        val a = p.audios[indiceDoAudio]
        val clipes = p.clipes.map { if (it.id == a.idDoClipe) it.copy(semAudio = false) else it }
        return p.copy(clipes = clipes, audios = p.audios.toMutableList().apply { removeAt(indiceDoAudio) })
    }

    fun adicionar(p: ProjetoDeVideoDoEstudio, audio: AudioDoProjetoDeVideo): ProjetoDeVideoDoEstudio =
        p.copy(audios = p.audios + audio.copy(posicaoMs = audio.posicaoMs.coerceAtLeast(0L)))

    fun mover(p: ProjetoDeVideoDoEstudio, indice: Int, posicaoMs: Long): ProjetoDeVideoDoEstudio {
        val a = p.audios.getOrNull(indice) ?: return p
        return trocar(p, indice, a.copy(posicaoMs = posicaoMs.coerceAtLeast(0L)))
    }

    /**
     * Novo início/fim (ms do arquivo). Aparar o início mexe a posição junto, para o fim do bloco
     * ficar parado na linha do tempo (como aparar pela alça esquerda).
     */
    fun aparar(p: ProjetoDeVideoDoEstudio, indice: Int, inicioMs: Long? = null, fimMs: Long? = null): ProjetoDeVideoDoEstudio {
        val a = p.audios.getOrNull(indice) ?: return p
        var inicio = a.inicioMs
        var fim = a.fimMs
        var posicao = a.posicaoMs
        if (inicioMs != null) {
            // Não passa do começo da linha do tempo nem do começo do arquivo.
            val menor = maxOf(0L, a.inicioMs - (a.posicaoMs * a.velocidade).roundToLong())
            inicio = inicioMs.coerceIn(menor, (fim - MINIMO).coerceAtLeast(menor))
            posicao = (a.posicaoMs + ((inicio - a.inicioMs) / a.velocidade.toDouble()).roundToLong()).coerceAtLeast(0L)
        }
        if (fimMs != null) {
            fim = fimMs.coerceIn((inicio + MINIMO).coerceAtMost(a.duracaoDaFonteMs), a.duracaoDaFonteMs)
        }
        return trocar(p, indice, a.copy(inicioMs = inicio, fimMs = fim, posicaoMs = posicao))
    }

    /** Divide o bloco [indice] em [msGlobal]; null se cair fora dele ou deixar um pedaço curto demais. */
    fun dividir(p: ProjetoDeVideoDoEstudio, indice: Int, msGlobal: Long, novoId: String): ProjetoDeVideoDoEstudio? {
        val a = p.audios.getOrNull(indice) ?: return null
        val naFonte = a.inicioMs + ((msGlobal - a.posicaoMs) * a.velocidade.toDouble()).roundToLong()
        if (naFonte - a.inicioMs < MINIMO || a.fimMs - naFonte < MINIMO) return null
        val primeiro = a.copy(fimMs = naFonte)
        val segundo = a.copy(id = novoId, inicioMs = naFonte, posicaoMs = primeiro.fimNaLinhaMs)
        val audios = p.audios.toMutableList().apply { this[indice] = primeiro; add(indice + 1, segundo) }
        return p.copy(audios = audios)
    }

    fun remover(p: ProjetoDeVideoDoEstudio, indice: Int): ProjetoDeVideoDoEstudio =
        if (indice !in p.audios.indices) p else p.copy(audios = p.audios.toMutableList().apply { removeAt(indice) })

    /** A cópia entra logo depois do original na linha do tempo (sem ligação com o clipe). */
    fun duplicar(p: ProjetoDeVideoDoEstudio, indice: Int, novoId: String): ProjetoDeVideoDoEstudio {
        val a = p.audios.getOrNull(indice) ?: return p
        val copia = a.copy(id = novoId, posicaoMs = a.fimNaLinhaMs, idDoClipe = "")
        return p.copy(audios = p.audios.toMutableList().apply { add(indice + 1, copia) })
    }

    fun definirVolume(p: ProjetoDeVideoDoEstudio, indice: Int, volume: Float): ProjetoDeVideoDoEstudio {
        val a = p.audios.getOrNull(indice) ?: return p
        return trocar(p, indice, a.copy(volume = volume.coerceIn(VOLUMES.first(), VOLUMES.last())))
    }

    /**
     * Em que faixa cada bloco fica (mesma ordem de [ProjetoDeVideoDoEstudio.audios]): blocos que se
     * sobrepõem vão para faixas diferentes; cada bloco na primeira faixa livre na posição dele.
     */
    fun faixas(p: ProjetoDeVideoDoEstudio): List<Int> {
        val faixaDe = IntArray(p.audios.size)
        val fimDaFaixa = mutableListOf<Long>()
        p.audios.indices.sortedWith(compareBy({ p.audios[it].posicaoMs }, { it })).forEach { i ->
            val a = p.audios[i]
            val livre = fimDaFaixa.indexOfFirst { it <= a.posicaoMs }
            if (livre >= 0) {
                faixaDe[i] = livre
                fimDaFaixa[livre] = a.fimNaLinhaMs
            } else {
                faixaDe[i] = fimDaFaixa.size
                fimDaFaixa += a.fimNaLinhaMs
            }
        }
        return faixaDe.toList()
    }

    fun numeroDeFaixas(p: ProjetoDeVideoDoEstudio): Int = faixas(p).maxOrNull()?.plus(1) ?: 0

    /** Bloco da [faixa] sob [msGlobal] (o mais de cima, se houver vários). */
    fun indiceEm(p: ProjetoDeVideoDoEstudio, msGlobal: Long, faixa: Int): Int? {
        val f = faixas(p)
        return p.audios.indices.lastOrNull { i ->
            f[i] == faixa && msGlobal >= p.audios[i].posicaoMs && msGlobal < p.audios[i].fimNaLinhaMs
        }
    }

    /**
     * O que cada faixa toca, para montar a composição: silêncio até cada bloco e o trecho dele.
     * Nada passa de [limiteMs] (o fim do vídeo): o bloco que passa é cortado; o que começa depois some.
     * Faixas que ficam sem trecho nenhum não entram.
     */
    fun pedacosDasFaixas(p: ProjetoDeVideoDoEstudio, limiteMs: Long): List<List<PedacoDaFaixaDeAudio>> {
        val f = faixas(p)
        val quantas = f.maxOrNull()?.plus(1) ?: 0
        return (0 until quantas).mapNotNull { faixa ->
            val pedacos = mutableListOf<PedacoDaFaixaDeAudio>()
            var cursor = 0L
            p.audios.indices.filter { f[it] == faixa }.sortedBy { p.audios[it].posicaoMs }.forEach { i ->
                val a = p.audios[i]
                if (a.posicaoMs >= limiteMs) return@forEach
                val naLinha = minOf(a.duracaoNaLinhaMs, limiteMs - a.posicaoMs)
                val fim = minOf(a.fimMs, a.inicioMs + (naLinha * a.velocidade.toDouble()).roundToLong())
                if (fim - a.inicioMs < 50L) return@forEach
                if (a.posicaoMs > cursor) pedacos += PedacoDaFaixaDeAudio.Silencio(a.posicaoMs - cursor)
                pedacos += PedacoDaFaixaDeAudio.Trecho(a, a.inicioMs, fim)
                cursor = a.posicaoMs + ((fim - a.inicioMs) / a.velocidade.toDouble()).roundToLong()
            }
            pedacos.takeIf { lista -> lista.any { it is PedacoDaFaixaDeAudio.Trecho } }
        }
    }

    private fun trocar(p: ProjetoDeVideoDoEstudio, indice: Int, a: AudioDoProjetoDeVideo) =
        p.copy(audios = p.audios.toMutableList().apply { this[indice] = a })
}
