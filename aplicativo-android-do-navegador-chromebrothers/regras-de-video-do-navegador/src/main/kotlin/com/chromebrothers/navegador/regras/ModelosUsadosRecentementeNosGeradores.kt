package com.chromebrothers.navegador.regras

/**
 * Últimos modelos usados em cada gerador, por combinação de MCPs (os ids mudam de um MCP para outro).
 * Aparecem no topo da lista de modelos, no grupo "Recentes".
 */
object ModelosUsadosRecentementeNosGeradores {
    const val QUANTOS = 3

    /** `video:sjinn` / `imagem:higgsfield,sjinn` (MCPs em ordem alfabética). */
    fun chave(tipo: String, mcps: Collection<String>): String =
        tipo.trim().lowercase() + ":" +
            mcps.map { it.trim().lowercase() }.filter { it.isNotEmpty() }.distinct().sorted().joinToString(",")

    /** [modelo] vai para o topo; repetido não duplica; guarda no máximo [QUANTOS]. */
    fun registrar(atuais: List<String>, modelo: String): List<String> {
        val m = modelo.trim()
        if (m.isEmpty()) return atuais.take(QUANTOS)
        return (listOf(m) + atuais.filter { it != m }).take(QUANTOS)
    }

    fun codificar(lista: List<String>): String = lista.joinToString("\n")

    fun decodificar(texto: String?): List<String> =
        texto.orEmpty().split('\n').map { it.trim() }.filter { it.isNotEmpty() }.distinct().take(QUANTOS)
}
