package com.chromebrothers.navegador.regras

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TesteDoEnderecoParaOutroAppOuDeOutroApp {
    private val regra = EnderecoParaOutroAppOuDeOutroApp

    @Test
    fun esquemasDeAppVaoParaFora() {
        listOf("mailto:a@b.com", "tel:+5551999", "whatsapp://send?text=oi", "intent://x#Intent;scheme=y;end", "market://details?id=a")
            .forEach { assertTrue(regra.ehDeOutroApp(it), it) }
    }

    @Test
    fun oQueOMotorAbreFicaAqui() {
        listOf("https://a.com", "http://a.com", "about:blank", "data:text/html,oi", "blob:https://a.com/1", "moz-extension://x/p.html")
            .forEach { assertFalse(regra.ehDeOutroApp(it), it) }
        assertFalse(regra.ehDeOutroApp("sem esquema"))
        assertFalse(regra.ehDeOutroApp(""))
    }

    @Test
    fun deForaSoEntraAWeb() {
        assertEquals("https://a.com/x", regra.enderecoRecebido(" https://a.com/x "))
        assertNull(regra.enderecoRecebido("file:///sdcard/a.html"))
        assertNull(regra.enderecoRecebido("javascript:alert(1)"))
        assertNull(regra.enderecoRecebido(null))
    }

    @Test
    fun achaOLinkNoTextoCompartilhado() {
        assertEquals("https://x.com/a/status/1", regra.linkDoTextoCompartilhado("Olha isso: https://x.com/a/status/1."))
        assertEquals("http://a.com", regra.linkDoTextoCompartilhado("(http://a.com)"))
        assertNull(regra.linkDoTextoCompartilhado("só um texto"))
    }
}
