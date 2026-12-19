package com.chromebrothers.navegador.regras

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TesteDoRoteiroDoEstudio {
    @Test
    fun leCenasMesmoComEnfeites() {
        val texto = """
            Aqui estão as cenas:

            **CENA 1: O telhado | 30**
            RESUMO: Batgirl observa Gotham da gárgula.
            Ela vê um sinal no céu.

            2. Cena: Perseguição nos becos | 45 segundos
            **Resumo:** Ela persegue o capanga.
            CENA: Sem duração
            RESUMO: Final.
        """.trimIndent()
        val cenas = RoteiroDoEstudio.lerCenas(texto)
        assertEquals(3, cenas.size)
        assertEquals(CenaDoRoteiro("O telhado", "Batgirl observa Gotham da gárgula. Ela vê um sinal no céu.", 30), cenas[0])
        assertEquals("Perseguição nos becos", cenas[1].titulo)
        assertEquals(45, cenas[1].duracaoS)
        assertEquals("Ela persegue o capanga.", cenas[1].resumo)
        assertEquals(30, cenas[2].duracaoS)
    }

    @Test
    fun lePlanosComFalaVaziaELinhasQueContinuam() {
        val texto = """
            PLANO | 6
            PROMPT: Plano geral de @batgirl_sofia na gárgula, chuva forte,
            câmera baixa subindo devagar.
            FALA: (vazio)

            **PLANO 2 | 20s**
            **PROMPT:** Close no rosto dela.
            **FALA:** "Hoje não, Coringa."
            PLANO | 1
            PROMPT: Corte rápido.
            FALA:
            PLANO | 4
            FALA: plano sem prompt é descartado
        """.trimIndent()
        val planos = RoteiroDoEstudio.lerPlanos(texto, cena = "O telhado")
        assertEquals(3, planos.size)
        assertEquals("Plano geral de @batgirl_sofia na gárgula, chuva forte, câmera baixa subindo devagar.", planos[0].descricao)
        assertEquals(6, planos[0].duracaoS)
        assertEquals("", planos[0].fala)
        assertEquals("O telhado", planos[0].cena)
        // Duração fora dos limites do gerador é ajustada.
        assertEquals(15, planos[1].duracaoS)
        assertEquals("Hoje não, Coringa.", planos[1].fala)
        assertEquals("Close no rosto dela.\nFala: \"Hoje não, Coringa.\"", planos[1].textoDoPlano)
        assertEquals(2, planos[2].duracaoS)
    }

    @Test
    fun pedidosLevamOsElementosEscolhidosEALingua() {
        val r = RoteiroDoProjetoDeVideo(ideia = "Batgirl contra o Coringa", duracaoAlvoS = 300, idioma = "en", elementos = listOf("batgirl_sofia"), historia = "Era uma vez.")
        val elementos = listOf(
            ElementoParaORoteiro("batgirl_sofia", "personagem", "ruiva, uniforme preto"),
            ElementoParaORoteiro("outro", "cenario", "não escolhido"),
        )
        val historia = RoteiroDoEstudio.mensagensDaHistoria(r, elementos).last().conteudo
        assertTrue("@batgirl_sofia (personagem): ruiva, uniforme preto" in historia)
        assertTrue("@outro" !in historia)
        assertTrue("5 minutos" in historia)
        val cenas = listOf(CenaDoRoteiro("A", "a", 20), CenaDoRoteiro("B", "b", 30))
        val planos = RoteiroDoEstudio.mensagensDosPlanos(r, elementos, cenas, 1, ultimoPlanoAnterior = "Close final").last().conteudo
        assertTrue("cena 2, \"B\"" in planos)
        assertTrue("em inglês" in planos)
        assertTrue("Close final" in planos)
    }

    @Test
    fun planosTrazemLigacaoEEnquadramento() {
        val resposta = """
            **PLANO 1 | 6s**
            LIGAÇÃO: nova
            ENQUADRAMENTO: plano geral
            PROMPT: @batgirl_sofia no telhado, chuva.
            FALA:
            PLANO 2 | 4
            **Ligação:** Corte na ação
            **Enquadramento:** Over the shoulder
            PROMPT: Ela salta.
            PLANO | 3
            LIGACAO: sei lá
            PROMPT: Mão no cinto.
        """.trimIndent()
        val planos = RoteiroDoEstudio.lerPlanos(resposta)
        assertEquals(3, planos.size)
        assertEquals(LigacaoComOAnterior.NOVA_CENA, planos[0].ligacao)
        assertEquals(EnquadramentoDoPlano.GERAL, planos[0].enquadramento)
        assertEquals("@batgirl_sofia no telhado, chuva.", planos[0].descricao)
        assertEquals(LigacaoComOAnterior.CORTE_NA_ACAO, planos[1].ligacao)
        assertEquals(EnquadramentoDoPlano.OMBRO, planos[1].enquadramento)
        assertEquals(null, planos[2].ligacao)
        assertEquals(null, planos[2].enquadramento)
        val pedido = RoteiroDoEstudio.mensagensDosPlanos(
            RoteiroDoProjetoDeVideo(ideia = "x", historia = "y"), emptyList(), listOf(CenaDoRoteiro("A", "a", 20)), 0,
        ).last().conteudo
        assertTrue("LIGACAO: <angulo, acao, cortar, detalhe, nova ou continua>" in pedido)
    }

    @Test
    fun roteiroSobreviveAGravacao() {
        val r = RoteiroDoProjetoDeVideo("Ideia\tcom tab", 600, "noir", "en", listOf("a", "b_c"), "Linha 1\nLinha 2")
        val p = ProjetoDeVideoDoEstudio(roteiro = r)
        assertEquals(r, EdicaoDoProjetoDeVideoDoEstudio.desserializar(EdicaoDoProjetoDeVideoDoEstudio.serializar(p))!!.roteiro)
        assertEquals(null, EdicaoDoProjetoDeVideoDoEstudio.desserializar(EdicaoDoProjetoDeVideoDoEstudio.serializar(ProjetoDeVideoDoEstudio()))!!.roteiro)
    }

    @Test
    fun elencoDaHistoria() {
        val resposta = """
            **ITEM:** Batgirl | personagem | @batgirl_sofia
            VISUAL: Jovem ruiva de uniforme roxo.
            ITEM: Coringa | Personagem | NOVO
            VISUAL: Palhaço magro de terno roxo,
            cabelo verde.
            ITEM: Beco de Gotham | cenário | @nao_existe
            VISUAL: Beco molhado à noite.
        """.trimIndent()
        val elenco = RoteiroDoEstudio.lerElenco(resposta, setOf("batgirl_sofia"))
        assertEquals(listOf("Batgirl", "Coringa", "Beco de Gotham"), elenco.map { it.nome })
        assertEquals(listOf("batgirl_sofia", "", ""), elenco.map { it.token })
        assertEquals(listOf("personagem", "personagem", "cenario"), elenco.map { it.tipo })
        assertEquals("Palhaço magro de terno roxo, cabelo verde.", elenco[1].descricao)
        // No pedido dos planos: o ligado vai pelo @, o solto vai com a aparência.
        val r = RoteiroDoProjetoDeVideo(ideia = "x", historia = "y", elenco = elenco)
        val elementos = listOf(ElementoParaORoteiro("batgirl_sofia", "personagem", "ruiva"))
        val pedido = RoteiroDoEstudio.mensagensDosPlanos(r, elementos, listOf(CenaDoRoteiro("A", "a", 20)), 0).last().conteudo
        assertTrue("@batgirl_sofia (personagem) — é Batgirl na história" in pedido)
        assertTrue("- Coringa (personagem): Palhaço magro de terno roxo, cabelo verde." in pedido)
        assertTrue(RoteiroDoEstudio.promptDaReferencia(elenco[1], ingles = true).startsWith("Character sheet of Coringa"))
        assertTrue(RoteiroDoEstudio.promptDaReferencia(elenco[2], ingles = false).startsWith("Cenário de filme vazio"))
        // O elenco fica gravado no projeto.
        val p = ProjetoDeVideoDoEstudio(roteiro = r)
        assertEquals(elenco, EdicaoDoProjetoDeVideoDoEstudio.desserializar(EdicaoDoProjetoDeVideoDoEstudio.serializar(p))!!.roteiro!!.elenco)
    }
}
