package com.chromebrothers.navegador.regras

import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.test.Test
import kotlin.test.assertEquals

class TesteDaListaDaTelaDoHistoricoDoNavegador {
    private val zona = ZoneId.of("America/Sao_Paulo")
    private val agora = ZonedDateTime.of(2026, 11, 29, 15, 0, 0, 0, zona).toInstant().toEpochMilli()
    private fun ms(dia: Int, hora: Int) = ZonedDateTime.of(2026, 11, dia, hora, 30, 0, 0, zona).toInstant().toEpochMilli()
    private fun entrada(url: String, titulo: String, quando: Long) = EntradaDoHistoricoDoNavegador(url, titulo, 1, 0, quando)
    private val lista = ListaDaTelaDoHistoricoDoNavegador

    private val entradas = listOf(
        entrada("https://a.com", "Alfa", ms(29, 10)),
        entrada("https://b.com/video", "Vídeo do Bruno", ms(28, 22)),
        entrada("https://c.com", "Casa", ms(29, 14)),
        entrada("https://d.com", "Dado", ms(20, 9)),
    )

    @Test
    fun agrupaPorDiaComOsMaisRecentesPrimeiro() {
        val linhas = lista.montar(entradas, "", agora, zona)
        assertEquals(
            listOf("Hoje", "https://c.com", "https://a.com", "Ontem", "https://b.com/video", "Sexta-feira, 20 de novembro", "https://d.com"),
            linhas.map { (it as? LinhaDaTelaDoHistorico.Dia)?.rotulo ?: (it as LinhaDaTelaDoHistorico.Pagina).entrada.endereco },
        )
        assertEquals("14:30", (linhas[1] as LinhaDaTelaDoHistorico.Pagina).hora)
    }

    @Test
    fun buscaPorTituloOuEnderecoSemDiferenciarMaiusculas() {
        val linhas = lista.montar(entradas, "VÍDEO bruno", agora, zona)
        assertEquals(2, linhas.size)
        assertEquals(1, lista.montar(entradas, "d.com", agora, zona).count { it is LinhaDaTelaDoHistorico.Pagina })
        assertEquals(0, lista.montar(entradas, "zzz", agora, zona).size)
    }

    @Test
    fun anoDiferenteMostraOAno() {
        assertEquals("3 de março de 2025", lista.rotuloDoDia(LocalDate.of(2025, 3, 3), LocalDate.of(2026, 11, 29)))
    }

    @Test
    fun periodosParaApagar() {
        assertEquals(agora - 3_600_000L, lista.inicioDoPeriodo(PeriodoParaApagarDoHistorico.ULTIMA_HORA, agora, zona))
        assertEquals(ms(29, 0) - 30 * 60_000L, lista.inicioDoPeriodo(PeriodoParaApagarDoHistorico.HOJE, agora, zona))
        assertEquals(0L, lista.inicioDoPeriodo(PeriodoParaApagarDoHistorico.TUDO, agora, zona))
    }
}
