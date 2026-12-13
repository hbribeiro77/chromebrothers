package com.chromebrothers.navegador.regras

import com.chromebrothers.navegador.regras.LeituraDaCriacaoDoTopview as L
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TesteDaLeituraDaCriacaoDoTopview {
    @Test
    fun orcamentoTemQuoteECreditos() {
        val texto = """{"quote":{"quoteId":"q-123","estimatedCredits":2.5,"boardId":"b1"}}"""
        assertEquals("q-123", L.quoteId(texto))
        assertEquals(2.5, L.creditos(texto))
        assertNull(L.creditos("""{"quoteId":"q"}"""))
        // Resposta real do Topview: o preço é requiredCredits, não o saldo que vem antes.
        val real = """{"result":{"availableCredits":7.8,"requiredCredits":0.2,"chargedCredits":0,"quoteId":"63332dbe"}}"""
        assertEquals(0.2, L.creditos(real))
        assertEquals(7.8, L.creditosDisponiveis(real))
    }

    @Test
    fun resultadoPrefereOAudio() {
        val texto = """{"creationId":"c1","status":"success","outputs":[{"url":"https:\/\/cdn.topview.ai\/a\/out.mp4?x=1"},{"url":"https:\/\/cdn.topview.ai\/a\/vocals.mp3?sig=2"}]}"""
        assertEquals("c1", L.creationId(texto))
        assertEquals("https://cdn.topview.ai/a/vocals.mp3?sig=2", L.urlDoResultado(texto))
        assertEquals("mp3", L.extensao(L.urlDoResultado(texto)!!))
        assertFalse(L.falhou(texto))
    }

    @Test
    fun falhaPeloEstado() {
        assertTrue(L.falhou("""{"status":"FAILED","errorMessage":"no audio"}"""))
        assertEquals("no audio", L.motivo("""{"status":"FAILED","errorMessage":"no audio"}"""))
        assertNull(L.urlDoResultado("""{"status":"running"}"""))
    }
}
