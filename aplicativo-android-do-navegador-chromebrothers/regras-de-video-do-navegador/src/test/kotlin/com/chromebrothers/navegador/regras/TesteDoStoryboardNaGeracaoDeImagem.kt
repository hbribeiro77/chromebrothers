package com.chromebrothers.navegador.regras

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TesteDoStoryboardNaGeracaoDeImagem {
    private val s = StoryboardNaGeracaoDeImagem

    @Test
    fun promptPedeAGradeSemTextoEDescreveSoOsQuadrosPreenchidos() {
        val p = s.prompt(StoryboardNaGeracaoDeImagem.Pedido("Batgirl no porto à noite", listOf("plano aberto do porto", "", "close na máscara")), "16:9")
        assertTrue(p.contains("3x3 grid of 9 equal panels"))
        assertTrue(p.contains("16:9 aspect ratio"))
        assertTrue(p.contains("Do not write any text"))
        assertTrue(p.contains("Story and style: Batgirl no porto à noite"))
        assertTrue(p.contains("Panel 1 (top-left): plano aberto do porto"))
        assertTrue(p.contains("Panel 3 (top-right): close na máscara"))
        assertFalse(p.contains("Panel 2"))
    }

    @Test
    fun validaAntesDeGastarCredito() {
        assertNotNull(s.validar(StoryboardNaGeracaoDeImagem.Pedido("", List(9) { " " })))
        assertNull(s.validar(StoryboardNaGeracaoDeImagem.Pedido("", listOf("", "", "", "", "um quadro"))))
        assertNotNull(s.validar(StoryboardNaGeracaoDeImagem.Pedido("x", listOf("a".repeat(601)))))
    }

    @Test
    fun aceita4kPelaListaDoModelo() {
        assertEquals(true, s.aceita4k(listOf("1k", "2k", "4k")))
        assertEquals(true, s.aceita4k(listOf("2K", "8K")))
        assertEquals(false, s.aceita4k(listOf("1k", "2k")))
        assertNull(s.aceita4k(null))
    }

    @Test
    fun achaAsBordasClarasPertoDosTercos() {
        // 300 colunas; bordas brancas em 98..101 e 199..202.
        val perfil = DoubleArray(300) { 0.2 }
        for (i in 98..101) perfil[i] = 0.95
        for (i in 199..202) perfil[i] = 0.95
        val b = s.bordas(perfil)
        assertEquals(98..101, b[0])
        assertEquals(199..202, b[1])
        val c = s.celulas(300, 300, b, b)
        assertEquals(9, c.size)
        assertEquals(0.0, c[0].x)
        assertEquals(98.0 / 300, c[0].w, 1e-9)
        assertEquals(102.0 / 300, c[1].x, 1e-9)
        assertEquals(203.0 / 300, c[8].x, 1e-9)
    }

    @Test
    fun semBordaNitidaCortaEmTercos() {
        val perfil = DoubleArray(300) { 0.4 }
        val b = s.bordas(perfil)
        assertTrue(b[0].isEmpty())
        assertEquals(100, b[0].first)
        assertEquals(200, b[1].first)
        val c = s.celulas(300, 300, b, b)
        assertEquals(100.0 / 300, c[1].x, 1e-9)
        assertEquals(100.0 / 300, c[1].w, 1e-9)
    }

    @Test
    fun perfilValorizaFaixaClaraELisa() {
        val p = s.perfil(doubleArrayOf(0.98, 0.5, 0.98), doubleArrayOf(0.01, 0.01, 0.3))
        assertTrue(p[0] > 0.9)
        assertTrue(p[1] < 0.6)
        assertTrue(p[2] < 0.1)
    }

    @Test
    fun legendaEditadaValeMaisQueOTextoDoQuadro() {
        val g = StoryboardNaGeracaoDeImagem.Guardado("g", listOf("a", "b"), listOf("", "B editado"), "16:9")
        assertEquals("a", g.legenda(0))
        assertEquals("B editado", g.legenda(1))
        assertEquals("", g.legenda(5))
        assertTrue(s.paraJson(g).contains("\"legendas\":[\"\",\"B editado\""))
    }

    @Test
    fun resolucoesDasListasEntramNoLimite() {
        val l = LimitesDeReferenciaDosModelos
        val obj = """{"id":"nano_banana_2_1","parameters":[{"name":"resolution","required":"optional","type":"string","options":["1k","2k","4k"],"default":"1k"},""" +
            """{"name":"thinking_level","options":["minimal","medium"]}],"medias":[{"roles":["image_references"],"description":"image_references — Refs. (array, max 14)"}]}"""
        assertEquals(listOf("1k", "2k", "4k"), l.doHiggsfield(obj).resolucoes)
        l.registrar("imagem:a", """{"ok":true,"itens":[{"id":"m","nome":"M","maxImagens":14,"resolucoes":["1k","2k","4k"]}]}""")
        l.registrar("imagem:b", """{"ok":true,"itens":[{"id":"m","nome":"M","resolucoes":["1K","4K","8K"]}]}""")
        l.registrar("imagem:c", """{"ok":true,"itens":[{"id":"m","nome":"M","maxImagens":3}]}""")
        assertEquals(listOf("1k", "4k"), l.efetivo(listOf("imagem:a", "imagem:b"), "m", { _, m -> m }, aceitaVideo = false).resolucoes)
        assertNull(l.efetivo(listOf("imagem:a", "imagem:c"), "m", { _, m -> m }, aceitaVideo = false).resolucoes)
    }

    @Test
    fun divisaoPelaIaLeOPrimeiroArrayDeTextosECompletaNove() {
        val resposta = "Claro! Aqui está:\n```json\n[\"Plano geral do porto à noite\", \"@batgirl chega \\\"correndo\\\"\", \"Close\"]\n```"
        val q = StoryboardNaGeracaoDeImagem.lerDivisao(resposta)!!
        assertEquals(9, q.size)
        assertEquals("Plano geral do porto à noite", q[0])
        assertEquals("@batgirl chega \"correndo\"", q[1])
        assertEquals("", q[8])
        // Ignora um colchete que não é array de textos.
        val q2 = StoryboardNaGeracaoDeImagem.lerDivisao("[nota] resposta: [\"a\",\"b\"]")!!
        assertEquals("a", q2[0])
        assertEquals(null, StoryboardNaGeracaoDeImagem.lerDivisao("sem array"))
        val longo = StoryboardNaGeracaoDeImagem.lerDivisao("[\"" + "x".repeat(900) + "\"]")!!
        assertEquals(StoryboardNaGeracaoDeImagem.LIMITE_DO_TEXTO_DO_QUADRO, longo[0].length)
        val (sistema, usuario) = StoryboardNaGeracaoDeImagem.mensagensParaDividir("  @batgirl no porto ", "16:9")
        assertTrue(sistema.contains("exactly 9") && sistema.contains("@token") && sistema.contains("JSON array"))
        assertTrue(usuario.endsWith("@batgirl no porto") && usuario.contains("16:9"))
    }
}
