package com.chromebrothers.navegador.regras

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame

class TesteDosFavoritosDoNavegador {
    private fun base(): FavoritosDoNavegador = FavoritosDoNavegador()
        .criarPasta("p1", "Trabalho", null, 1)
        .criarPasta("p2", "Clientes", "p1", 2)
        .adicionarPagina("a", "Alfa", "https://a.com", null, 3)
        .adicionarPagina("b", "Bravo", "https://b.com/x", "p1", 4)
        .adicionarPagina("c", "Charlie", "https://c.com", "p2", 5)
        .adicionarPagina("d", "Delta", "https://d.com", null, 6)

    @Test
    fun pastasPrimeiroDepoisPaginasMaisNovas() {
        assertEquals(listOf("p1", "d", "a"), base().filhos(null).map { it.id })
        assertEquals(listOf("p2", "b"), base().filhos("p1").map { it.id })
    }

    @Test
    fun mesmoEnderecoNaoDuplica() {
        val f = base()
        assertSame(f, f.adicionarPagina("x", "Outro", "http://www.A.com/", null, 9))
        assertEquals("a", f.doEndereco("a.com#topo")?.id)
    }

    @Test
    fun contaPaginasDentroDaPastaEDasSubpastas() {
        assertEquals(2, base().quantidadeDentro("p1"))
        assertEquals(1, base().quantidadeDentro("p2"))
    }

    @Test
    fun caminhoDaRaizAtePasta() {
        assertEquals(listOf("Trabalho", "Clientes"), base().caminho("p2").map { it.titulo })
        assertEquals(emptyList(), base().caminho(null))
    }

    @Test
    fun pastaNaoEntraEmSiMesmaNemNaSubpasta() {
        val f = base()
        assertSame(f, f.mover("p1", "p2"))
        assertSame(f, f.mover("p1", "p1"))
        assertEquals("p2", f.mover("a", "p2").item("a")?.pai)
        assertNull(f.mover("b", "a").item("b")?.pai, "página não vira pasta: cai na raiz")
    }

    @Test
    fun apagarPastaLevaOConteudo() {
        val f = base().apagar("p1")
        assertEquals(listOf("a", "d"), f.itens.map { it.id })
    }

    @Test
    fun editarEBuscar() {
        val f = base().editar("a", "Alfa Nova", "https://a.com/novo").editar("p1", "Job", "https://ignorado")
        assertEquals("Alfa Nova", f.item("a")?.titulo)
        assertEquals("https://a.com/novo", f.item("a")?.endereco)
        assertNull(f.item("p1")?.endereco)
        assertEquals(listOf("b"), f.buscar("bravo B.COM").map { it.id })
        assertEquals(emptyList(), f.buscar("  "))
    }
}
