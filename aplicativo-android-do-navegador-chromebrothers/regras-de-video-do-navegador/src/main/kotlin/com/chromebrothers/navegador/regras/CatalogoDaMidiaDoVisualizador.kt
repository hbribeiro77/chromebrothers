package com.chromebrothers.navegador.regras

import java.text.Normalizer
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

/**
 * O que o catálogo sabe de um arquivo além do próprio arquivo. A biblioteca da gaveta guarda só os
 * 40 recentes; o catálogo nunca apara, então prompt, modelo e favorito sobrevivem.
 */
data class RegistroDaMidiaNoCatalogo(
    val uri: String,
    val prompt: String = "",
    val modelo: String = "",
    val servico: String = "",
    val favorito: Boolean = false,
)

/** Período em que um projeto esteve ativo: o que nasceu nele entra no projeto sozinho. [ate] null = ainda ativo. */
data class PeriodoAtivoDoProjeto(val desde: Long, val ate: Long? = null) {
    fun contem(instante: Long): Boolean = instante >= desde && (ate == null || instante <= ate)
}

data class ProjetoDeMidia(
    val id: String,
    val nome: String,
    val criadoEm: Long,
    /** Itens postos à mão. */
    val itens: Set<String> = emptySet(),
    /** Itens tirados à mão (vence o período ativo). */
    val removidos: Set<String> = emptySet(),
    val periodos: List<PeriodoAtivoDoProjeto> = emptyList(),
) {
    val ativo: Boolean get() = periodos.any { it.ate == null }

    /** [categoria] "aparelho" não entra pelo período (foto da câmera não é do projeto só por ter nascido nele). */
    fun contem(uri: String, instante: Long, categoria: String): Boolean {
        if (uri in removidos) return false
        if (uri in itens) return true
        if (categoria == OrigemDaMidiaNoVisualizadorDeMidia.APARELHO.chave) return false
        return periodos.any { it.contem(instante) }
    }

    fun comItens(uris: Collection<String>) = copy(itens = itens + uris, removidos = removidos - uris.toSet())
    fun semItens(uris: Collection<String>) = copy(itens = itens - uris.toSet(), removidos = removidos + uris)
    fun ativar(agora: Long) = if (ativo) this else copy(periodos = periodos + PeriodoAtivoDoProjeto(agora))
    fun desativar(agora: Long) = copy(periodos = periodos.map { if (it.ate == null) it.copy(ate = agora) else it })
}

/** Receita de geração resumida (o que importa para achar o arquivo que ela gerou). */
data class ReceitaParaRecuperarPrompt(
    val criadoEm: Long,
    val servico: String,
    val ehVideo: Boolean,
    val quantidade: Int,
    val prompt: String,
    val modelo: String,
)

data class ArquivoSemPrompt(val uri: String, val nome: String, val instante: Long, val ehVideo: Boolean)

object RegrasDoCatalogoDaMidia {
    /** Uma geração leva no máximo isto entre o pedido (receita) e o arquivo gravado. */
    const val JANELA_DA_GERACAO_MS: Long = 40L * 60 * 1000

    /** Minúsculas e sem acento, para "estúdio" achar "estudio" e vice-versa. */
    fun normalizar(texto: String): String =
        Normalizer.normalize(texto.lowercase(Locale.ROOT), Normalizer.Form.NFD)
            .replace(Regex("\\p{M}+"), "")

    /** Todas as palavras da busca precisam aparecer em algum dos [campos] (ordem livre). */
    fun combina(busca: String, vararg campos: String): Boolean {
        val palavras = normalizar(busca).split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (palavras.isEmpty()) return true
        val alvo = normalizar(campos.joinToString(" "))
        return palavras.all { alvo.contains(it) }
    }

    /**
     * Cabeçalho da seção da grade: "Hoje", "Ontem", "Últimos 7 dias", depois "Dezembro de 2026".
     * Itens chegam do mais recente ao mais antigo; seção nova sempre que o rótulo muda.
     */
    fun secaoDaData(instante: Long, agora: Long, zona: TimeZone = TimeZone.getDefault()): String {
        if (instante <= 0L) return "Sem data"
        val hoje = inicioDoDia(agora, zona)
        val dia = 24L * 60 * 60 * 1000
        return when {
            instante >= hoje -> "Hoje"
            instante >= hoje - dia -> "Ontem"
            instante >= hoje - 6 * dia -> "Últimos 7 dias"
            else -> {
                val c = Calendar.getInstance(zona, Locale("pt", "BR")).apply { timeInMillis = instante }
                "${MESES[c.get(Calendar.MONTH)]} de ${c.get(Calendar.YEAR)}"
            }
        }
    }

    private fun inicioDoDia(instante: Long, zona: TimeZone): Long =
        Calendar.getInstance(zona).apply {
            timeInMillis = instante
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

    /**
     * Casa receitas antigas com arquivos que perderam o prompt: o arquivo nasce logo depois do pedido,
     * do mesmo tipo e (vídeo) com o nome começando pelo serviço (`vivix-…`). Cada receita leva até
     * [ReceitaParaRecuperarPrompt.quantidade] arquivos, os mais próximos do pedido; cada arquivo, uma receita.
     */
    fun recuperarPrompts(
        receitas: List<ReceitaParaRecuperarPrompt>,
        arquivos: List<ArquivoSemPrompt>,
    ): Map<String, ReceitaParaRecuperarPrompt> {
        val resultado = linkedMapOf<String, ReceitaParaRecuperarPrompt>()
        receitas.filter { it.prompt.isNotBlank() }.sortedBy { it.criadoEm }.forEach { r ->
            arquivos.asSequence()
                .filter { it.uri !in resultado }
                .filter { it.ehVideo == r.ehVideo }
                .filter { it.instante >= r.criadoEm && it.instante - r.criadoEm <= JANELA_DA_GERACAO_MS }
                .filter { !r.ehVideo || r.servico.isBlank() || it.nome.lowercase().startsWith(r.servico.lowercase() + "-") }
                .sortedBy { it.instante }
                .take(r.quantidade.coerceIn(1, 8))
                .forEach { resultado[it.uri] = r }
        }
        return resultado
    }

    private val MESES = listOf(
        "Janeiro", "Fevereiro", "Março", "Abril", "Maio", "Junho",
        "Julho", "Agosto", "Setembro", "Outubro", "Novembro", "Dezembro",
    )
}
