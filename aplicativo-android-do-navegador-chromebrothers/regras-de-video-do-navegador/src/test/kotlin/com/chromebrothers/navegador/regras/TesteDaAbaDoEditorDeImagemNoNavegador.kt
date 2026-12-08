package com.chromebrothers.navegador.regras

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TesteDaAbaDoEditorDeImagemNoNavegador {
    private val regra = AbaDoEditorDeImagemNoNavegador

    @Test
    fun abreNaAbaSoComAreaDaPaginaEMaximizadoDesmarcado() {
        assertTrue(regra.abreNaAba(temAreaDaPagina = true, abrirMaximizado = false))
        assertFalse(regra.abreNaAba(temAreaDaPagina = true, abrirMaximizado = true), "padrão: tela cheia")
        assertFalse(regra.abreNaAba(temAreaDaPagina = false, abrirMaximizado = false), "player nativo: sem área da página")
    }

    @Test
    fun naoGravaAsAbasEspeciaisEAAtivaViraADeOndeVeio() {
        val (ids, ativa) = regra.paraGravar(listOf(1L, 2L, 7L, 9L), idAtiva = 9L, deOndeVeioCadaEspecial = mapOf(9L to 2L, 7L to 1L))
        assertEquals(listOf(1L, 2L), ids)
        assertEquals(1, ativa)
    }

    @Test
    fun editorAbertoAPartirDoVisorVoltaParaAAbaDeOndeOVisorVeio() {
        // Editor (9) veio do Visor (7), que veio da aba 2.
        val (ids, ativa) = regra.paraGravar(listOf(1L, 2L, 7L, 9L), idAtiva = 9L, deOndeVeioCadaEspecial = mapOf(9L to 7L, 7L to 2L))
        assertEquals(listOf(1L, 2L), ids)
        assertEquals(1, ativa)
    }

    @Test
    fun semEspeciaisNadaMuda() {
        val (ids, ativa) = regra.paraGravar(listOf(1L, 2L), idAtiva = 2L, deOndeVeioCadaEspecial = emptyMap())
        assertEquals(listOf(1L, 2L), ids)
        assertEquals(1, ativa)
    }

    @Test
    fun deOndeVeioDesconhecidoCaiNaPrimeira() {
        val (_, ativa) = regra.paraGravar(listOf(1L, 2L, 9L), idAtiva = 9L, deOndeVeioCadaEspecial = mapOf(9L to null))
        assertEquals(0, ativa)
    }

    @Test
    fun soEnderecoDeVerdadeTiraDoEditor() {
        assertTrue(regra.navegacaoTiraDoEditor("https://exemplo.com"))
        assertFalse(regra.navegacaoTiraDoEditor("about:blank"))
        assertFalse(regra.navegacaoTiraDoEditor(null))
    }
}
