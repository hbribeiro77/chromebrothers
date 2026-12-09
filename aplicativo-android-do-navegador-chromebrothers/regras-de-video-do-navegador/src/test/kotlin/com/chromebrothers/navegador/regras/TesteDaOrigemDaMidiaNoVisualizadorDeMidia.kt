package com.chromebrothers.navegador.regras

import com.chromebrothers.navegador.regras.OrigemDaMidiaNoVisualizadorDeMidia as O
import com.chromebrothers.navegador.regras.RegrasDaGradeNativaDoVisualizadorDeMidiaNaColecao.Filtro as F
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TesteDaOrigemDaMidiaNoVisualizadorDeMidia {

    @Test
    fun caminhoDoMediaStoreViraOrigem() {
        assertEquals(O.BAIXADOS, O.doCaminhoNoAparelho("Download/ChromeBrothers/"))
        assertEquals(O.BAIXADOS, O.doCaminhoNoAparelho("Download/ChromeBrothers/album/assets/"))
        assertEquals(O.GALERIA, O.doCaminhoNoAparelho("Pictures/ChromeBrothers/"))
        assertEquals(O.GALERIA, O.doCaminhoNoAparelho("Movies/ChromeBrothers/"))
        assertNull(O.doCaminhoNoAparelho("Pictures/ChromeBrothers/area-de-transferencia/"))
        assertEquals(O.APARELHO, O.doCaminhoNoAparelho("DCIM/Camera/"))
        assertEquals(O.APARELHO, O.doCaminhoNoAparelho("DCIM/Screen recordings/"))
        assertEquals(O.APARELHO, O.doCaminhoNoAparelho("Download/"))
        assertEquals(O.APARELHO, O.doCaminhoNoAparelho(""))
    }

    @Test
    fun videoInternoDoEstudioOuGerado() {
        assertEquals(O.ESTUDIO, O.doVideoInterno("estudio-1234.mp4"))
        assertEquals(O.GERADOS, O.doVideoInterno("vivix-1234.mp4"))
        assertEquals(O.GERADOS, O.doVideoInterno("magnific-1234.mp4"))
    }

    @Test
    fun imagemInternaPelaBiblioteca() {
        assertEquals(O.GERADOS, O.daImagemInterna("higgsfield"))
        assertEquals(O.GERADOS, O.daImagemInterna("magnific"))
        assertEquals(O.ESTUDIO, O.daImagemInterna("estudio"))
        assertEquals(O.CAPTURAS, O.daImagemInterna("desconhecido"))
        assertEquals(O.GERADOS, O.daImagemInterna(null))
    }

    @Test
    fun todasNaoMostraOAparelho() {
        assertTrue(O.TUDO.aceita("gerados"))
        assertTrue(O.TUDO.aceita(""))
        assertTrue(!O.TUDO.aceita("aparelho"))
        assertTrue(O.APARELHO.aceita("aparelho"))
        assertTrue(!O.GERADOS.aceita("baixados"))
        assertTrue(!O.GERADOS.aceita(""))
    }

    @Test
    fun filtroCombinaTipoEOrigem() {
        fun item(nome: String, categoria: String) =
            ItemDaPastaEscolhidaPeloComponente(nome, "file:///$nome", "", false, 1L, categoria)
        val itens = listOf(item("a.jpg", "gerados"), item("b.mp4", "gerados"), item("c.mp4", "aparelho"), item("d.jpg", "baixados"))
        val regras = RegrasDaGradeNativaDoVisualizadorDeMidiaNaColecao
        assertEquals(listOf("a.jpg", "b.mp4", "d.jpg"), regras.filtrar(itens, F.TUDO).map { it.nome })
        assertEquals(listOf("b.mp4"), regras.filtrar(itens, F.VIDEOS, O.GERADOS).map { it.nome })
        assertEquals(listOf("c.mp4"), regras.filtrar(itens, F.TUDO, O.APARELHO).map { it.nome })
    }

    @Test
    fun listagemLevaACategoria() {
        val json = ListagemDePastaEscolhidaPeloComponenteDaColecao.mensagemOk(
            "x", "y", listOf(ItemDaPastaEscolhidaPeloComponente("a.jpg", "u", "image/jpeg", false, 1L, "gerados")),
        )
        assertTrue(json.contains("\"categoria\":\"gerados\""))
    }
}
