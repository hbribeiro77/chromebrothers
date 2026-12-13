package com.chromebrothers.navegador.regras

import kotlin.test.Test
import kotlin.test.assertEquals

class TesteDaEscolhaDoPedidoDeImagemDoTopview {
    private val texto = EscolhaDoPedidoDeImagemDoTopview.Tarefa(
        "text_to_image", listOf("aspectRatio", "resolution"), listOf("1:1", "16:9", "9:16"), listOf("1K", "2K"), "1:1", "1K",
    )
    private val editar = texto.copy(taskType = "image_edit", proporcoes = listOf("auto", "1:1"), proporcaoPadrao = "auto")

    private fun ok(r: EscolhaDoPedidoDeImagemDoTopview.Resultado) = (r as EscolhaDoPedidoDeImagemDoTopview.Resultado.Ok).escolha

    @Test
    fun semReferenciaUsaTextoParaImagemComOsValoresDoModelo() {
        val e = ok(EscolhaDoPedidoDeImagemDoTopview.escolher(listOf(texto, editar), false, "16:9", "2k"))
        assertEquals(EscolhaDoPedidoDeImagemDoTopview.Escolha("text_to_image", "16:9", "2K", false), e)
    }

    @Test
    fun comReferenciaEditaEValorForaDaListaCaiNoPadrao() {
        val e = ok(EscolhaDoPedidoDeImagemDoTopview.escolher(listOf(texto, editar), true, "4:3", "4k"))
        assertEquals(EscolhaDoPedidoDeImagemDoTopview.Escolha("image_edit", "auto", "1K", true), e)
    }

    @Test
    fun soTextoComReferenciaMandaComoReferenciaESoEditarSemReferenciaRecusa() {
        val e = ok(EscolhaDoPedidoDeImagemDoTopview.escolher(listOf(texto), true, "1:1", "1k"))
        assertEquals(false, e.referenciasComoEntrada)
        assertEquals("text_to_image", e.taskType)
        val r = EscolhaDoPedidoDeImagemDoTopview.escolher(listOf(editar), false, "1:1", "1k")
        assertEquals(
            "Este modelo do Topview só edita imagem: escolha uma imagem de referência.",
            (r as EscolhaDoPedidoDeImagemDoTopview.Resultado.Recusado).mensagem,
        )
    }

    @Test
    fun modeloDesconhecidoVaiPeloTipoObvio() {
        val e = ok(EscolhaDoPedidoDeImagemDoTopview.escolher(emptyList(), true, "1:1", "2k"))
        assertEquals(EscolhaDoPedidoDeImagemDoTopview.Escolha("image_edit", "1:1", "2K", true), e)
    }
}
