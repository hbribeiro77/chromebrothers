package com.chromebrothers.navegador

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import com.chromebrothers.navegador.regras.CorteNoComecoDoTake

/**
 * Acha o corte no começo de um vídeo (continua e corta): compara quadros pequenos em tons de cinza a cada
 * [CorteNoComecoDoTake.PASSO_MS] até [CorteNoComecoDoTake.PROCURAR_ATE_MS]. Lê o arquivo: fora da thread principal.
 */
object DeteccaoDoCorteNoComecoDoVideo {
    private const val LADO = 24

    /** Tempo (ms) do primeiro quadro depois do corte, ou null se não achou. */
    fun achar(context: Context, uri: String): Long? =
        acharNasJanelas(context, uri, listOf(CorteNoComecoDoTake.PASSO_MS to CorteNoComecoDoTake.PROCURAR_ATE_MS)).firstOrNull()

    /** Sequência: o corte perto de cada fronteira planejada (±[folgaMs]); null onde não achou. */
    fun acharPerto(context: Context, uri: String, fronteiras: List<Long>, folgaMs: Long = 1_500L): List<Long?> =
        acharNasJanelas(context, uri, fronteiras.map { (it - folgaMs).coerceAtLeast(CorteNoComecoDoTake.PASSO_MS) to it + folgaMs })

    private fun acharNasJanelas(context: Context, uri: String, janelas: List<Pair<Long, Long>>): List<Long?> = runCatching {
        val r = MediaMetadataRetriever()
        try {
            val u = Uri.parse(uri)
            if (u.scheme == "file") r.setDataSource(u.path) else r.setDataSource(context, u)
            val duracao = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            janelas.map { (de, ate0) -> acharNaJanela(r, de, minOf(ate0, duracao - 300L)) }
        } finally {
            runCatching { r.release() }
        }
    }.getOrElse { janelas.map { null } }

    private fun acharNaJanela(r: MediaMetadataRetriever, de: Long, ate: Long): Long? {
            if (ate - de <= CorteNoComecoDoTake.PASSO_MS * 2) return null
            val tempos = mutableListOf<Long>()
            val quadros = mutableListOf<IntArray>()
            var t = de
            while (t <= ate) {
                val b = r.getScaledFrameAtTime(t * 1000, MediaMetadataRetriever.OPTION_CLOSEST, LADO, LADO)
                if (b != null) {
                    tempos += t
                    quadros += cinzas(b)
                    b.recycle()
                }
                t += CorteNoComecoDoTake.PASSO_MS
            }
            val diferencas = (0 until quadros.size - 1).map { i -> diferenca(quadros[i], quadros[i + 1]) }
            return CorteNoComecoDoTake.escolher(tempos, diferencas)
    }

    private fun cinzas(b: Bitmap): IntArray {
        val px = IntArray(b.width * b.height)
        b.getPixels(px, 0, b.width, 0, 0, b.width, b.height)
        return IntArray(px.size) { i ->
            val c = px[i]
            (((c shr 16) and 0xFF) * 299 + ((c shr 8) and 0xFF) * 587 + (c and 0xFF) * 114) / 1000
        }
    }

    /** Média da diferença absoluta por pixel (tamanhos diferentes: compara o que dá). */
    private fun diferenca(a: IntArray, b: IntArray): Double {
        val n = minOf(a.size, b.size)
        if (n == 0) return 0.0
        var soma = 0L
        for (i in 0 until n) soma += kotlin.math.abs(a[i] - b[i])
        return soma.toDouble() / n
    }
}
