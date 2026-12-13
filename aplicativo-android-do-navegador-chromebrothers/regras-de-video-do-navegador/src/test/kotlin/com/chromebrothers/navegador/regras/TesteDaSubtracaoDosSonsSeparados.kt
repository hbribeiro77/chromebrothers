package com.chromebrothers.navegador.regras

import com.chromebrothers.navegador.regras.SubtracaoDosSonsSeparados as S
import kotlin.math.PI
import kotlin.math.sqrt
import kotlin.math.sin
import kotlin.random.Random
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.Test

class TesteDaSubtracaoDosSonsSeparados {
    private val taxa = 8_000

    /** "Música": dois senos; "efeitos": ruído que sobe e desce (pancadas). */
    private fun musica(n: Int) = FloatArray(n) { (0.3 * sin(2 * PI * 220 * it / taxa) + 0.2 * sin(2 * PI * 331 * it / taxa)).toFloat() }
    private fun efeitos(n: Int): FloatArray {
        val r = Random(7)
        return FloatArray(n) { (r.nextFloat() - 0.5f) * (if (it % 2_000 < 300) 0.8f else 0.15f) }
    }

    private fun pcm(vararg canais: FloatArray): S.Pcm {
        val n = canais[0].size
        return S.Pcm(ShortArray(n * canais.size) { (canais[it % canais.size][it / canais.size] * 32767).toInt().toShort() }, canais.size, taxa)
    }

    @Test
    fun achaOAtrasoEOGanhoEDevolveAMusica() {
        val n = 200_000
        val m = musica(n)
        val e = efeitos(n)
        val fundo = FloatArray(n) { m[it] + e[it] }
        // "Sem música" chega 37 quadros adiantado (o fundo está atrasado 37) e com 70% do volume.
        val semMusica = FloatArray(n) { e.getOrElse(it + 37) { 0f } * 0.7f }
        val ajuste = S.ajustar(pcm(fundo, fundo), pcm(semMusica, semMusica))
        assertEquals(37, ajuste.atraso)
        // Mínimos quadrados: a música que por acaso parece com os efeitos puxa o ganho um pouco.
        assertEquals(1 / 0.7, ajuste.ganho, 0.03)
        val resto = S.subtrair(pcm(fundo, fundo), pcm(semMusica, semMusica), ajuste)
        assertEquals(2, resto.canais)
        // O que sobra é a música (fora as bordas, onde o "sem música" deslocado não cobre).
        var erro = 0.0
        var energia = 0.0
        for (q in 100 until n - 100) {
            val d = resto.amostras[q * 2] / 32767.0 - m[q]
            erro += d * d
            energia += m[q].toDouble() * m[q]
        }
        val relativo = sqrt(erro / energia)
        assertTrue(relativo < 0.05, "erro relativo $relativo")
    }

    @Test
    fun canaisDiferentesUsamAMedia() {
        val n = 20_000
        val e = efeitos(n)
        val estereo = pcm(e, e)
        val mono = pcm(e)
        val resto = S.subtrair(estereo, mono)
        assertTrue(S.pico(resto) < 0.01f)
    }

    @Test
    fun wavTemCabecalhoETamanhoCertos() {
        val p = S.Pcm(shortArrayOf(1, -1, 256, -256), 2, 44_100)
        val b = S.wav(p)
        assertEquals(44 + 8, b.size)
        assertEquals("RIFF", String(b, 0, 4))
        assertEquals("WAVE", String(b, 8, 4))
        assertEquals("data", String(b, 36, 4))
        assertEquals(2, b[22].toInt())
        assertEquals(-1, b[46].toInt()) // -1 = 0xFFFF
        assertEquals(1, b[49].toInt()) // 256 → 00 01
    }
}
