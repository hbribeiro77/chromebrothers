package com.chromebrothers.navegador.regras

/**
 * Lê as respostas das ferramentas de criação do Board do Topview (orçar, criar, acompanhar).
 * O formato exato não é documentado: procura os campos pelo nome em qualquer nível do texto.
 */
object LeituraDaCriacaoDoTopview {
    private fun campo(texto: String, vararg chaves: String): String? {
        chaves.forEach { chave ->
            Regex(""""$chave"\s*:\s*"([^"]+)"""").find(texto)?.groupValues?.get(1)?.takeIf { it.isNotBlank() }?.let { return it }
        }
        return null
    }

    fun quoteId(texto: String): String? = campo(texto, "quoteId", "quote_id")

    fun creationId(texto: String): String? = campo(texto, "creationId", "creation_id")

    private fun numero(texto: String, chave: String): Double? =
        Regex(""""$chave"\s*:\s*"?(\d+(?:\.\d+)?)""").find(texto)?.groupValues?.get(1)?.toDoubleOrNull()

    /** Créditos do orçamento: requiredCredits (o Topview); senão, o primeiro campo com "credit"/"cost"/"price". */
    fun creditos(texto: String): Double? = numero(texto, "requiredCredits")
        ?: Regex(""""(\w*(?:[Cc]redit|[Cc]ost|[Pp]rice)\w*)"\s*:\s*"?(\d+(?:\.\d+)?)""").find(texto)
            ?.groupValues?.get(2)?.toDoubleOrNull()

    /** Saldo da conta que veio junto com o orçamento. */
    fun creditosDisponiveis(texto: String): Double? = numero(texto, "availableCredits")

    private val ESTADOS_DE_FALHA = setOf("failed", "fail", "failure", "error", "cancelled", "canceled", "rejected", "timeout")

    fun estado(texto: String): String? = campo(texto, "status", "state", "taskStatus")

    fun falhou(texto: String): Boolean = estado(texto)?.lowercase() in ESTADOS_DE_FALHA

    private val ESTADOS_EM_ANDAMENTO = setOf(
        "pending", "queued", "queue", "waiting", "running", "processing", "in_progress", "inprogress", "submitted", "created", "generating",
    )

    /** Ainda trabalhando: a url que aparecer pode ser a da entrada, não a do resultado. */
    fun emAndamento(texto: String): Boolean = estado(texto)?.lowercase() in ESTADOS_EM_ANDAMENTO

    fun motivo(texto: String): String = campo(texto, "errorMessage", "error", "message", "reason") ?: texto

    private val URL_DE_MIDIA = Regex("""https://[^"\s\\]+?\.(?:mp3|wav|m4a|aac|flac|ogg|mp4|mov)(?:\?[^"\s\\]*)?""", RegexOption.IGNORE_CASE)

    /** Url do arquivo pronto; prefere áudio a vídeo (a separação costuma devolver os dois). */
    fun urlDoResultado(texto: String): String? {
        val urls = URL_DE_MIDIA.findAll(texto.replace("\\/", "/")).map { it.value }.toList()
        return urls.firstOrNull { extensao(it) in setOf("mp3", "wav", "m4a", "aac", "flac", "ogg") } ?: urls.firstOrNull()
    }

    fun extensao(url: String): String = url.substringBefore('?').substringAfterLast('.', "mp3").lowercase()
}
