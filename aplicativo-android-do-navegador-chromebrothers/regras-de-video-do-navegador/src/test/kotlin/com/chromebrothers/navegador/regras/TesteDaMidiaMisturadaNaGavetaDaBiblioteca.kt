package com.chromebrothers.navegador.regras

import com.chromebrothers.navegador.regras.MidiaMisturadaNaGavetaDaBiblioteca.Item
import com.chromebrothers.navegador.regras.MidiaMisturadaNaGavetaDaBiblioteca.Tipo
import kotlin.test.Test
import kotlin.test.assertEquals

class TesteDaMidiaMisturadaNaGavetaDaBiblioteca {
    private fun video(chave: String, instante: Long, origem: String = OrigemDaMidiaNaBibliotecaDoNavegador.DESCONHECIDO) =
        ItemDaBibliotecaDeVideos(chave, chave, "file://$chave", true, false, instante, "$chave.jpg", origem = origem)

    private fun imagem(id: String, instante: Long, origem: String = OrigemDaMidiaNaBibliotecaDoNavegador.DESCONHECIDO) =
        ItemDaBibliotecaDeImagensCapturadas(id, instante, "$id.png", true, false, origem = origem)

    private fun ids(itens: List<Item>) = itens.map {
        when (it) {
            is Item.Video -> it.item.chave
            is Item.Imagem -> it.item.id
        }
    }

    private val videos = listOf(video("v3", 30), video("v1", 10))
    private val imagens = listOf(imagem("i4", 40), imagem("i2", 20), imagem("i0", 0))

    @Test
    fun tudoIntercalaDoMaisNovoProMaisAntigo() {
        assertEquals(listOf("i4", "v3", "i2", "v1", "i0"), ids(MidiaMisturadaNaGavetaDaBiblioteca.misturar(videos, imagens, Tipo.TUDO, "todos")))
    }

    @Test
    fun filtroPorTipo() {
        assertEquals(listOf("v3", "v1"), ids(MidiaMisturadaNaGavetaDaBiblioteca.misturar(videos, imagens, Tipo.VIDEOS, "todos")))
        assertEquals(listOf("i4", "i2", "i0"), ids(MidiaMisturadaNaGavetaDaBiblioteca.misturar(videos, imagens, Tipo.IMAGENS, "todos")))
    }

    @Test
    fun empateDeInstanteVideoVemAntes() {
        val r = MidiaMisturadaNaGavetaDaBiblioteca.misturar(listOf(video("v", 5)), listOf(imagem("i", 5)), Tipo.TUDO, "todos")
        assertEquals(listOf("v", "i"), ids(r))
    }

    @Test
    fun respeitaAOrdemDeCadaBibliotecaMesmoForaDoInstante() {
        val fora = listOf(video("a", 1), video("b", 50))
        val r = MidiaMisturadaNaGavetaDaBiblioteca.misturar(fora, emptyList(), Tipo.TUDO, "todos")
        assertEquals(listOf("a", "b"), ids(r))
    }

    @Test
    fun filtroDeOrigemValeProsDois() {
        val h = OrigemDaMidiaNaBibliotecaDoNavegador.HIGGSFIELD
        val v = listOf(video("vh", 3, h), video("vx", 2))
        val i = listOf(imagem("ih", 4, h), imagem("ix", 1))
        assertEquals(listOf("ih", "vh"), ids(MidiaMisturadaNaGavetaDaBiblioteca.misturar(v, i, Tipo.TUDO, h)))
        assertEquals(listOf(h, OrigemDaMidiaNaBibliotecaDoNavegador.DESCONHECIDO), MidiaMisturadaNaGavetaDaBiblioteca.origens(v, i, Tipo.VIDEOS))
    }
}
