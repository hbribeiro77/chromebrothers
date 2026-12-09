package com.chromebrothers.navegador.regras

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TesteDoLimiteDeItensExibidosNoVisualizadorDeMidiaNaColecao {
    @Test
    fun pastaVirtualCortaNoLimiteTotal() {
        val total = LimiteDeItensExibidosNoVisualizadorDeMidiaNaColecao.LIMITE_TOTAL + 100
        val itens = (1..total).map { n ->
            ItemDaPastaEscolhidaPeloComponente(
                nome = "f$n.jpg",
                uri = "content://doc/$n",
                mime = "image/jpeg",
                pasta = false,
                tamanho = 1L,
            )
        }
        val json = PastaVirtualDeMidiaDoChromeBrothersParaOComponenteDaColecao.montarListagem(itens)
        assertEquals(
            LimiteDeItensExibidosNoVisualizadorDeMidiaNaColecao.LIMITE_TOTAL,
            Regex("\"nome\":\"f\\d+\\.jpg\"").findAll(json).count(),
        )
        assertTrue(json.contains("\"cortados\":100"))
        assertTrue(json.contains("\"totalEncontrado\":$total"))
    }
}
