package com.chromebrothers.navegador.regras

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class TesteDasAcoesEmLoteNaGestaoDeAbas {
    private val regra = AcoesEmLoteNaGestaoDeAbas
    private val abas = listOf(
        AbaDoNavegadorChromebrothers(1, "Insta 1", "https://www.instagram.com/a"),
        AbaDoNavegadorChromebrothers(2, "X", "https://x.com/b"),
        AbaDoNavegadorChromebrothers(3, "Insta 2", "https://instagram.com/c"),
        AbaDoNavegadorChromebrothers(4, "Inicial", "chromebrothers://inicio"),
        AbaDoNavegadorChromebrothers(5, "Insta 3", "https://www.instagram.com/d"),
    )

    @Test
    fun mesmoSiteIgnoraWww() {
        assertEquals(listOf(1L, 3L, 5L), regra.doMesmoSite(abas, 3))
        assertEquals(listOf(4L), regra.doMesmoSite(abas, 4))
        assertEquals(listOf(1L, 2L, 3L, 5L), regra.outras(abas, 4))
    }

    @Test
    fun ativaDepoisDeFechar() {
        assertEquals(2L, regra.ativaDepois(abas, 2, setOf(1, 3)))
        assertEquals(4L, regra.ativaDepois(abas, 3, setOf(1, 3, 5)))
        assertEquals(2L, regra.ativaDepois(abas, 5, setOf(3, 4, 5)))
        assertNull(regra.ativaDepois(abas, 1, setOf(1, 2, 3, 4, 5)))
    }

    @Test
    fun copiaEnderecosNaOrdemDasAbas() {
        assertEquals("https://x.com/b\nhttps://www.instagram.com/d", regra.enderecosParaCopiar(abas, setOf(5, 2)))
    }

    @Test
    fun textoDoDesfazer() {
        assertEquals("1 aba fechada", regra.textoDoDesfazer(1, 0))
        assertEquals("15 abas fechadas (1 anônima não volta)", regra.textoDoDesfazer(15, 1))
        assertEquals("3 abas fechadas (2 anônimas não voltam)", regra.textoDoDesfazer(3, 2))
        assertEquals("2 abas fechadas (anônimas não voltam)", regra.textoDoDesfazer(2, 2))
    }

    @Test
    fun inserirDevolveAAbaNaPosicao() {
        val gestao = GestaoDeAbasDoNavegadorChromebrothers()
        gestao.restaurar(listOf("A" to "https://a.com", "B" to "https://b.com"), 0)
        val volta = gestao.inserir("Z", "https://z.com", 1)
        assertEquals(listOf("A", "Z", "B"), gestao.listar().map { it.titulo })
        assertEquals(1L, gestao.idDaAbaAtiva)
        assertEquals(volta.id, gestao.listar()[1].id)
    }
}
