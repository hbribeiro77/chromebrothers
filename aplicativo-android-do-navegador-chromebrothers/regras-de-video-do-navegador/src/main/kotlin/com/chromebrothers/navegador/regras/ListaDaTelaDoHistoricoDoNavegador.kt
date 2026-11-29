package com.chromebrothers.navegador.regras

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Linha da tela do histórico: o título de um dia ou uma página. */
sealed class LinhaDaTelaDoHistorico {
    data class Dia(val rotulo: String) : LinhaDaTelaDoHistorico()
    data class Pagina(val entrada: EntradaDoHistoricoDoNavegador, val hora: String) : LinhaDaTelaDoHistorico()
}

/** Quanto apagar no "Apagar…" (pela última visita de cada página, como o Chrome). */
enum class PeriodoParaApagarDoHistorico { ULTIMA_HORA, HOJE, SETE_DIAS, TUDO }

object ListaDaTelaDoHistoricoDoNavegador {
    private val local = Locale.forLanguageTag("pt-BR")

    /** Mais recentes primeiro, agrupadas por dia; a busca olha título e endereço, sem diferenciar maiúsculas. */
    fun montar(
        entradas: List<EntradaDoHistoricoDoNavegador>,
        busca: String,
        agoraMs: Long,
        zona: ZoneId = ZoneId.systemDefault(),
    ): List<LinhaDaTelaDoHistorico> {
        val termos = busca.trim().lowercase(local).split(Regex("\\s+")).filter { it.isNotEmpty() }
        val hoje = Instant.ofEpochMilli(agoraMs).atZone(zona).toLocalDate()
        val saida = mutableListOf<LinhaDaTelaDoHistorico>()
        var diaAtual: LocalDate? = null
        entradas
            .filter { entrada ->
                val texto = (entrada.titulo + " " + entrada.endereco).lowercase(local)
                termos.all { texto.contains(it) }
            }
            .sortedByDescending { it.ultimaVisitaMs }
            .forEach { entrada ->
                val momento = Instant.ofEpochMilli(entrada.ultimaVisitaMs).atZone(zona)
                val dia = momento.toLocalDate()
                if (dia != diaAtual) {
                    diaAtual = dia
                    saida += LinhaDaTelaDoHistorico.Dia(rotuloDoDia(dia, hoje))
                }
                saida += LinhaDaTelaDoHistorico.Pagina(entrada, momento.format(DateTimeFormatter.ofPattern("HH:mm")))
            }
        return saida
    }

    fun rotuloDoDia(dia: LocalDate, hoje: LocalDate): String = when (dia) {
        hoje -> "Hoje"
        hoje.minusDays(1) -> "Ontem"
        else -> {
            val padrao = if (dia.year == hoje.year) "EEEE, d 'de' MMMM" else "d 'de' MMMM 'de' yyyy"
            dia.format(DateTimeFormatter.ofPattern(padrao, local)).replaceFirstChar { it.titlecase(local) }
        }
    }

    /** Apaga as páginas com última visita a partir deste instante (0 = tudo). */
    fun inicioDoPeriodo(periodo: PeriodoParaApagarDoHistorico, agoraMs: Long, zona: ZoneId = ZoneId.systemDefault()): Long =
        when (periodo) {
            PeriodoParaApagarDoHistorico.ULTIMA_HORA -> agoraMs - 60L * 60L * 1000L
            PeriodoParaApagarDoHistorico.HOJE ->
                Instant.ofEpochMilli(agoraMs).atZone(zona).toLocalDate().atStartOfDay(zona).toInstant().toEpochMilli()
            PeriodoParaApagarDoHistorico.SETE_DIAS -> agoraMs - 7L * 24L * 60L * 60L * 1000L
            PeriodoParaApagarDoHistorico.TUDO -> 0L
        }
}
