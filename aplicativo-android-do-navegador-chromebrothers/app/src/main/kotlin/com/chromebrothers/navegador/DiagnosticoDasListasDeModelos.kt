package com.chromebrothers.navegador

import java.io.File

/**
 * Guarda a resposta bruta de cada lista de modelos dos MCPs (Higgsfield, Sjinn, Topview, Magnific) em
 * `files/diagnostico-das-listas-de-modelos/<nome>.txt`, sobrescrevendo a anterior. Serve para ver o que
 * cada MCP informa de cada modelo (quantas referências, durações, áudio) sem gastar crédito.
 */
object DiagnosticoDasListasDeModelos {
    const val PASTA = "diagnostico-das-listas-de-modelos"
    private const val TAMANHO_MAXIMO = 4 * 1024 * 1024

    @Volatile
    var pasta: File? = null

    fun gravar(nome: String, texto: String) {
        val destino = pasta ?: return
        val seguro = nome.lowercase().replace(Regex("[^a-z0-9_-]+"), "-").trim('-').ifBlank { "lista" }
        runCatching {
            destino.mkdirs()
            val cabecalho = "# ${java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.ROOT).format(java.util.Date())} · ${texto.length} caracteres\n\n"
            val tmp = File(destino, "$seguro.txt.tmp")
            tmp.writeText(cabecalho + texto.take(TAMANHO_MAXIMO))
            tmp.renameTo(File(destino, "$seguro.txt"))
        }
    }
}
