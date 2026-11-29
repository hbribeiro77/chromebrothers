package com.chromebrothers.navegador.regras

/** Seleção e fechamento em lote na gestão de abas. */
object AcoesEmLoteNaGestaoDeAbas {
    private fun site(endereco: String): String =
        runCatching { java.net.URI(endereco.trim()).host }.getOrNull().orEmpty().lowercase().removePrefix("www.")

    /** Abas do mesmo site da aba [id] (inclusive ela). Página sem site (inicial, about:) fica só ela. */
    fun doMesmoSite(abas: List<AbaDoNavegadorChromebrothers>, id: Long): List<Long> {
        val alvo = abas.firstOrNull { it.id == id } ?: return emptyList()
        val host = site(alvo.endereco)
        if (host.isEmpty()) return listOf(id)
        return abas.filter { site(it.endereco) == host }.map { it.id }
    }

    fun outras(abas: List<AbaDoNavegadorChromebrothers>, id: Long): List<Long> =
        abas.filter { it.id != id }.map { it.id }

    /**
     * A que fica ativa depois de fechar [fechando]: a ativa se ficar; senão a vizinha mais próxima
     * que sobra (primeiro à direita); null se não sobrar nenhuma (aí abre uma aba nova).
     */
    fun ativaDepois(abas: List<AbaDoNavegadorChromebrothers>, idAtiva: Long, fechando: Set<Long>): Long? {
        if (idAtiva !in fechando && abas.any { it.id == idAtiva }) return idAtiva
        val indice = abas.indexOfFirst { it.id == idAtiva }.coerceAtLeast(0)
        val direita = abas.drop(indice + 1).firstOrNull { it.id !in fechando }
        val esquerda = abas.take(indice).lastOrNull { it.id !in fechando }
        return (direita ?: esquerda)?.id
    }

    /** "Copiar endereços": um por linha, na ordem das abas. */
    fun enderecosParaCopiar(abas: List<AbaDoNavegadorChromebrothers>, ids: Set<Long>): String =
        abas.filter { it.id in ids }.joinToString("\n") { it.endereco }

    fun textoDoDesfazer(fechadas: Int, anonimas: Int): String {
        val base = if (fechadas == 1) "1 aba fechada" else "$fechadas abas fechadas"
        return when {
            anonimas == 0 -> base
            anonimas == fechadas -> base + " (anônimas não voltam)"
            else -> base + " ($anonimas anônima${if (anonimas == 1) "" else "s"} não volta${if (anonimas == 1) "" else "m"})"
        }
    }
}
