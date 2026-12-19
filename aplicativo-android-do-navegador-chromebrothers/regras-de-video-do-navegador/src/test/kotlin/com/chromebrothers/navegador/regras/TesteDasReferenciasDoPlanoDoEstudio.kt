package com.chromebrothers.navegador.regras

import com.chromebrothers.navegador.regras.EdicaoDoProjetoDeVideoDoEstudio as E
import com.chromebrothers.navegador.regras.EdicaoDosPlanosDoProjetoDeVideo as P
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TesteDasReferenciasDoPlanoDoEstudio {
    private fun projeto() = P.adicionar(ProjetoDeVideoDoEstudio(), P.novo("p1", "Batgirl no beco", 5_000, 0))

    private val heroina = ReferenciaDoPlano("r1", PapelDaReferencia.PERSONAGEM, token = "batgirl_sofia", nome = "Batgirl")
    private val quadro = ReferenciaDoPlano("r2", PapelDaReferencia.QUADRO_INICIAL, arquivo = "a.jpg", nome = "Quadro")
    private val clima = ReferenciaDoPlano("r3", PapelDaReferencia.CLIMA, arquivo = "b.jpg", nome = "Clima")

    @Test
    fun adicionaSemRepetirEMudaPapel() {
        var p = P.adicionarReferencia(projeto(), "p1", heroina)
        p = P.adicionarReferencia(p, "p1", heroina.copy(id = "rx"))
        p = P.adicionarReferencia(p, "p1", quadro)
        p = P.adicionarReferencia(p, "p1", clima)
        assertEquals(listOf("r1", "r2", "r3"), P.plano(p, "p1")!!.referencias.map { it.id })
        // Só um quadro inicial: o antigo vira clima.
        p = P.mudarPapel(p, "p1", "r3", PapelDaReferencia.QUADRO_INICIAL)
        val refs = P.plano(p, "p1")!!.referencias
        assertEquals(PapelDaReferencia.CLIMA, refs.first { it.id == "r2" }.papel)
        assertEquals(PapelDaReferencia.QUADRO_INICIAL, refs.first { it.id == "r3" }.papel)
        p = P.removerReferencia(p, "p1", "r2")
        assertEquals(setOf("b.jpg"), P.arquivosDeReferenciaEmUso(p))
        assertEquals("👤▶", PapeisDasReferencias.icones(P.plano(p, "p1")!!.referencias))
    }

    @Test
    fun referenciasSobrevivemAGravacao() {
        var p = P.adicionarReferencia(projeto(), "p1", heroina)
        p = P.adicionarReferencia(p, "p1", clima.copy(nome = "Céu\tcom tab"))
        assertEquals(p.planos, E.desserializar(E.serializar(p))!!.planos)
    }

    @Test
    fun promptGanhaElementosQueFaltamEInstrucoesPorImagem() {
        val texto = PapeisDasReferencias.promptDoPlano("Ela olha para @batgirl_sofia", listOf(heroina, heroina.copy(token = "beco")))
        assertEquals("Ela olha para @batgirl_sofia\n\nNo plano: @beco.", texto)
        val com = PapeisDasReferencias.comInstrucoes("Prompt", listOf(null, PapelDaReferencia.CLIMA))
        assertTrue(com.contains("Imagem de referência 2: use somente a paleta"))
        assertFalse(com.contains("Imagem de referência 1"))
        // Gerar de novo: o bloco antigo sai antes de entrar o novo (não duplica).
        val outra = PapeisDasReferencias.comInstrucoes(com, listOf(PapelDaReferencia.QUADRO_INICIAL))
        assertEquals(1, Regex(PapeisDasReferencias.MARCA).findAll(outra).count())
        assertTrue(outra.contains("Imagem de referência 1: o vídeo começa"))
        assertEquals("Prompt", PapeisDasReferencias.comInstrucoes(com, listOf(null)))
    }
}
