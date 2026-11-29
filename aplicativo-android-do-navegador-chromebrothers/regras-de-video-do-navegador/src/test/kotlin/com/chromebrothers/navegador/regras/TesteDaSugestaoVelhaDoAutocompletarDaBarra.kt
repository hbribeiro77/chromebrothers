package com.chromebrothers.navegador.regras

import kotlin.test.Test
import kotlin.test.assertEquals

class TesteDaSugestaoVelhaDoAutocompletarDaBarra {
    private val regra = SugestaoVelhaDoAutocompletarDaBarra

    @Test
    fun tecladoCompondoReescreveSoADigitadaEASugestaoSobra() {
        // "you" em composição vira "youx"; "tube.com" ficou no fim.
        assertEquals(
            8,
            regra.tamanhoQueSobrou("you", "youtube.com", "youtube.com", inicio = 0, removidos = 3, textoDepois = "youxtube.com"),
        )
    }

    @Test
    fun apagarNaComposicaoTambemDeixaASobra() {
        assertEquals(
            8,
            regra.tamanhoQueSobrou("you", "youtube.com", "youtube.com", inicio = 0, removidos = 3, textoDepois = "yotube.com"),
        )
    }

    @Test
    fun letraQueSubstituiASelecaoNaoDeixaSobra() {
        assertEquals(
            0,
            regra.tamanhoQueSobrou("you", "youtube.com", "youtube.com", inicio = 3, removidos = 8, textoDepois = "yout"),
        )
    }

    @Test
    fun semAutocompletarAtivoNaoMexe() {
        assertEquals(0, regra.tamanhoQueSobrou("you", "youtube.com", "youx", inicio = 0, removidos = 3, textoDepois = "youxy"))
        assertEquals(0, regra.tamanhoQueSobrou("youtube.com", "youtube.com", "youtube.com", 0, 3, "youtube.com"))
    }
}
