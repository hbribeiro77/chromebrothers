package com.chromebrothers.navegador.regras

import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Tira um som de outro: música = fundo − (fundo sem música). Os dois arquivos vêm de processamentos
 * diferentes do Topview, então chegam deslocados alguns milissegundos e com volumes diferentes;
 * antes de subtrair, acha o atraso (correlação numa janela com som) e o ganho (mínimos quadrados).
 */
object SubtracaoDosSonsSeparados {
    /** Áudio em PCM 16 bits intercalado. */
    class Pcm(val amostras: ShortArray, val canais: Int, val taxa: Int) {
        val quadros: Int get() = amostras.size / canais

        fun mono(): FloatArray = FloatArray(quadros) { q ->
            var soma = 0f
            for (c in 0 until canais) soma += amostras[q * canais + c]
            soma / canais / 32768f
        }
    }

    data class Ajuste(
        /** a[t] ≈ ganho · b[t − atraso] (em quadros). */
        val atraso: Int,
        val ganho: Double,
    )

    /**
     * Atraso de [a] em relação a [b], procurado em ±[maximo] quadros numa janela de [janela] quadros
     * onde [a] tem mais energia (janela silenciosa não diz nada).
     */
    fun atraso(a: FloatArray, b: FloatArray, maximo: Int, janela: Int = 32_768): Int {
        val w = minOf(janela, a.size)
        if (w <= 0 || b.isEmpty()) return 0
        val inicio = janelaMaisForte(a, w)
        var melhor = 0
        var melhorValor = Double.NEGATIVE_INFINITY
        for (l in -maximo..maximo) {
            var soma = 0.0
            for (t in inicio until inicio + w) {
                val j = t - l
                if (j in b.indices) soma += a[t] * b[j]
            }
            if (soma > melhorValor) {
                melhorValor = soma
                melhor = l
            }
        }
        return melhor
    }

    private fun janelaMaisForte(a: FloatArray, w: Int): Int {
        if (a.size <= w) return 0
        val passo = maxOf(1, w / 4)
        var melhor = 0
        var melhorEnergia = -1.0
        var s = 0
        while (s + w <= a.size) {
            var e = 0.0
            var t = s
            while (t < s + w) {
                e += a[t] * a[t]
                t += 4
            }
            if (e > melhorEnergia) {
                melhorEnergia = e
                melhor = s
            }
            s += passo
        }
        return melhor
    }

    /** Ganho que melhor encaixa [b] (deslocado de [atraso]) em [a]; 1 se [b] for silêncio. */
    fun ganho(a: FloatArray, b: FloatArray, atraso: Int): Double {
        var ab = 0.0
        var bb = 0.0
        for (t in a.indices) {
            val j = t - atraso
            if (j !in b.indices) continue
            ab += a[t] * b[j]
            bb += b[j] * b[j]
        }
        return if (bb <= 1e-12) 1.0 else ab / bb
    }

    fun ajustar(a: Pcm, b: Pcm, maximoMs: Int = 100): Ajuste {
        val ma = a.mono()
        val mb = b.mono()
        val l = atraso(ma, mb, a.taxa * maximoMs / 1000)
        return Ajuste(l, ganho(ma, mb, l))
    }

    /**
     * [a] − ajuste([b]), com o tamanho e os canais de [a]. Se [b] tiver outro número de canais,
     * usa a média dos canais dele (ou repete o único). As taxas precisam ser iguais.
     */
    fun subtrair(a: Pcm, b: Pcm, ajuste: Ajuste = ajustar(a, b)): Pcm {
        require(a.taxa == b.taxa) { "Taxas diferentes: ${a.taxa} e ${b.taxa}" }
        val saida = ShortArray(a.amostras.size)
        for (q in 0 until a.quadros) {
            val j = q - ajuste.atraso
            for (c in 0 until a.canais) {
                val outro = if (j in 0 until b.quadros) amostraDoCanal(b, j, c, a.canais) else 0f
                val v = a.amostras[q * a.canais + c] - ajuste.ganho * outro
                saida[q * a.canais + c] = v.roundToInt().coerceIn(-32768, 32767).toShort()
            }
        }
        return Pcm(saida, a.canais, a.taxa)
    }

    private fun amostraDoCanal(p: Pcm, quadro: Int, canal: Int, canaisDoOutro: Int): Float = when {
        p.canais == canaisDoOutro -> p.amostras[quadro * p.canais + canal].toFloat()
        p.canais == 1 -> p.amostras[quadro].toFloat()
        else -> {
            var soma = 0f
            for (c in 0 until p.canais) soma += p.amostras[quadro * p.canais + c]
            soma / p.canais
        }
    }

    /** Arquivo WAV (PCM 16 bits) com o áudio. */
    fun wav(p: Pcm): ByteArray {
        val dados = p.amostras.size * 2
        val bytes = ByteArray(44 + dados)
        fun texto(pos: Int, s: String) = s.forEachIndexed { i, ch -> bytes[pos + i] = ch.code.toByte() }
        fun int32(pos: Int, v: Int) = (0..3).forEach { bytes[pos + it] = (v ushr (8 * it)).toByte() }
        fun int16(pos: Int, v: Int) = (0..1).forEach { bytes[pos + it] = (v ushr (8 * it)).toByte() }
        texto(0, "RIFF"); int32(4, 36 + dados); texto(8, "WAVE")
        texto(12, "fmt "); int32(16, 16); int16(20, 1); int16(22, p.canais)
        int32(24, p.taxa); int32(28, p.taxa * p.canais * 2); int16(32, p.canais * 2); int16(34, 16)
        texto(36, "data"); int32(40, dados)
        p.amostras.forEachIndexed { i, s ->
            bytes[44 + 2 * i] = s.toInt().toByte()
            bytes[45 + 2 * i] = (s.toInt() shr 8).toByte()
        }
        return bytes
    }

    /** Pico relativo (0..1) — para os testes e para avisar se a subtração deu silêncio. */
    fun pico(p: Pcm): Float = (p.amostras.maxOfOrNull { abs(it.toInt()) } ?: 0) / 32768f
}
