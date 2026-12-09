package com.chromebrothers.navegador

/**
 * Trechos (ou vídeos inteiros) que o player em tela cheia mandou para o Estúdio. O player é outra
 * Activity: ele só enfileira; a tela principal esvazia a fila quando volta à frente e põe tudo,
 * na ordem, no fim do projeto aberto no editor de vídeo (ou num projeto novo).
 */
object FilaDeEnviosDoPlayerParaOEstudio {
    data class Envio(val uri: String, val titulo: String, val inicioMs: Long?, val fimMs: Long?) {
        val trecho: Pair<Long, Long>? get() = if (inicioMs != null && fimMs != null) inicioMs to fimMs else null
    }

    private val fila = mutableListOf<Envio>()

    @Synchronized
    fun enfileirar(envio: Envio) {
        fila += envio
    }

    @Synchronized
    fun tamanho(): Int = fila.size

    /** Tira tudo da fila, na ordem de chegada. */
    @Synchronized
    fun retirarTodos(): List<Envio> = fila.toList().also { fila.clear() }
}
