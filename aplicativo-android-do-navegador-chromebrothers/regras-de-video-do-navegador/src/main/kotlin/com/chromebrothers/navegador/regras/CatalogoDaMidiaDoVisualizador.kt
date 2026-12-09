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
    /** Receita da geração MCP (pedido inteiro + referências guardadas), quando se sabe qual foi. */
    val receita: String = "",
    /** Referências de itens de antes das receitas (arquivos em `refs-de-geracao-da-biblioteca`). */
    val refs: List<String> = emptyList(),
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
    val id: String = "",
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
                .filter { podeSerDa(r, it) }
                .sortedBy { it.instante }
                .take(r.quantidade.coerceIn(1, 8))
                .forEach { resultado[it.uri] = r }
        }
        return resultado
    }

    /**
     * Como [recuperarPrompts], mas só os arquivos que cabem na janela de UMA receita: a receita
     * traz as referências, e ligar a errada mostraria (e reusaria) o material de outra geração.
     */
    fun casarReceitasSemAmbiguidade(
        receitas: List<ReceitaParaRecuperarPrompt>,
        arquivos: List<ArquivoSemPrompt>,
    ): Map<String, ReceitaParaRecuperarPrompt> {
        val validas = receitas.filter { it.prompt.isNotBlank() }
        val unicos = arquivos.filter { a -> validas.count { podeSerDa(it, a) } == 1 }
        return recuperarPrompts(validas, unicos)
    }

    private fun podeSerDa(r: ReceitaParaRecuperarPrompt, a: ArquivoSemPrompt): Boolean =
        a.ehVideo == r.ehVideo &&
            a.instante >= r.criadoEm && a.instante - r.criadoEm <= JANELA_DA_GERACAO_MS &&
            (!r.ehVideo || r.servico.isBlank() || a.nome.lowercase().startsWith(r.servico.lowercase() + "-"))

    /**
     * O MediaStore devolve `content://media/external_primary/…` ao inserir; o Visualizador lista por
     * `content://media/external/…`. O catálogo guarda sempre a forma do Visualizador.
     */
    fun uriComoNoVisualizador(uri: String): String {
        val prefixo = "content://media/external_primary/"
        return if (uri.startsWith(prefixo)) "content://media/external/" + uri.removePrefix(prefixo) else uri
    }

    /** Parâmetros do pedido para a ficha: "16:9 · 720p · 5 s · 4 gerações". */
    fun resumoDosParametros(proporcao: String, resolucao: String, duracaoS: Int, quantidade: Int): String =
        listOfNotNull(
            proporcao.trim().takeIf { it.isNotEmpty() },
            resolucao.trim().takeIf { it.isNotEmpty() },
            duracaoS.takeIf { it > 0 }?.let { "$it s" },
            quantidade.takeIf { it > 1 }?.let { "$it gerações" },
        ).joinToString(" · ")

    private val MESES = listOf(
        "Janeiro", "Fevereiro", "Março", "Abril", "Maio", "Junho",
        "Julho", "Agosto", "Setembro", "Outubro", "Novembro", "Dezembro",
    )
}
