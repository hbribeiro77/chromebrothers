package com.chromebrothers.navegador.regras

/**
 * Tocar numa referência do gerador MCP abre o visor com os bytes exatos que serão enviados
 * (não a miniatura de 320px do HTML). Os bytes vão para arquivos temporários nesta pasta do cache.
 */
object PreviaDaReferenciaDaGeracaoMcpNoVisor {
    const val PASTA = "previas-de-referencia"

    /** Prefixo dos arquivos de um gerador ("imagem" / "video"): limpa só as prévias dele. */
    fun prefixo(tipo: String): String = "ref-" + tipo.trim().lowercase().ifBlank { "imagem" } + "-"

    /** Nome único por gravação: o cache de miniaturas é por endereço e não pode mostrar a ref antiga. */
    fun nomeDoArquivo(tipo: String, indice: Int, carimbo: Long, extensao: String): String =
        prefixo(tipo) + indice + "-" + carimbo + "." + extensao.ifBlank { "jpg" }

    fun extensaoDoMime(mime: String): String = when (mime.lowercase()) {
        "image/png" -> "png"
        "image/webp" -> "webp"
        "image/gif" -> "gif"
        else -> "jpg"
    }

    /**
     * Prévia de referência aberta no visor. É uma cópia temporária: o toque longo dela tem menu próprio
     * (sem mover nem excluir, que só mexeriam na cópia) e o arraste nunca volta para o próprio gerador.
     */
    fun ehPrevia(uri: String): Boolean = uri.substringBefore('?').contains("/$PASTA/")

    private fun partes(uri: String): List<String>? {
        if (!ehPrevia(uri)) return null
        val nome = uri.substringBefore('?').substringAfterLast('/').substringBeforeLast('.')
        return nome.split('-').takeIf { it.size >= 4 && it[0] == "ref" }
    }

    /** Gerador dono da prévia ("imagem" / "video"), lido do nome do arquivo. */
    fun tipo(uri: String): String? = partes(uri)?.get(1)

    /** Posição da referência no pedido (0 = primeira). */
    fun indice(uri: String): Int? = partes(uri)?.get(2)?.toIntOrNull()
}
