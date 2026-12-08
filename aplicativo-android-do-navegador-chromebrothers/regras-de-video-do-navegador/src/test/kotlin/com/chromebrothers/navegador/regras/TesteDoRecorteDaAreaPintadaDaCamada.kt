package com.chromebrothers.navegador.regras

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class TesteDoRecorteDaAreaPintadaDaCamada {
    private fun imagem(largura: Int, altura: Int, pintados: Set<Pair<Int, Int>>, alfa: Int = 255) =
        { y: Int, linha: IntArray ->
            for (x in 0 until largura) linha[x] = if ((x to y) in pintados) (alfa shl 24) or 0xFF0000 else 0
        }

    @Test
    fun caixaJustaEmVoltaDoQueTemPixel() {
        val l = RecorteDaAreaPintadaDaCamada.limites(10, 8, imagem(10, 8, setOf(2 to 3, 6 to 5)))
        assertEquals(RecorteDaAreaPintadaDaCamada.Limites(2, 3, 7, 6), l)
        assertEquals(5, l!!.largura)
        assertEquals(3, l.altura)
    }

    @Test
    fun camadaVaziaNaoTemCaixa() {
        assertNull(RecorteDaAreaPintadaDaCamada.limites(10, 8, imagem(10, 8, emptySet())))
        assertNull(RecorteDaAreaPintadaDaCamada.limites(0, 8, imagem(0, 8, emptySet())))
    }

    @Test
    fun alfaQuaseInvisivelNaoConta() {
        assertNull(RecorteDaAreaPintadaDaCamada.limites(4, 4, imagem(4, 4, setOf(1 to 1), alfa = 3)))
    }

    @Test
    fun imagemInteiraPintadaFicaInteira() {
        val todos = (0 until 3).flatMap { x -> (0 until 2).map { y -> x to y } }.toSet()
        assertEquals(RecorteDaAreaPintadaDaCamada.Limites(0, 0, 3, 2), RecorteDaAreaPintadaDaCamada.limites(3, 2, imagem(3, 2, todos)))
    }
}
