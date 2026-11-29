package com.chromebrothers.navegador.regras

/**
 * Links que o motor não abre (mailto:, tel:, whatsapp:, intent:…) vão para o app certo do Android;
 * links e textos que outros apps mandam para cá viram aba.
 */
object EnderecoParaOutroAppOuDeOutroApp {
    /** Esquemas que o próprio motor resolve; qualquer outro é de um app externo. */
    private val DO_MOTOR = setOf(
        "http", "https", "about", "data", "blob", "file", "moz-extension", "resource",
        "view-source", "javascript", "chrome", "jar", "ws", "wss",
    )

    fun ehDeOutroApp(endereco: String): Boolean {
        val esquema = endereco.substringBefore(':', "").trim().lowercase()
        if (esquema.isEmpty() || !esquema.all { it.isLetterOrDigit() || it in "+-." }) return false
        return esquema !in DO_MOTOR
    }

    /** Só a web entra por fora: file:, javascript: e afins vindos de outro app são ignorados. */
    fun enderecoRecebido(endereco: String?): String? {
        val texto = endereco?.trim().orEmpty()
        val esquema = texto.substringBefore("://", "").lowercase()
        return texto.takeIf { esquema == "http" || esquema == "https" }
    }

    private val PRIMEIRO_LINK = Regex("""https?://[^\s<>"']+""", RegexOption.IGNORE_CASE)

    /**
     * Texto compartilhado: o primeiro link dele (ex.: "Olha isso https://x.com/a"), sem pontuação
     * grudada no fim; null se não houver link (aí o texto vira pesquisa).
     */
    fun linkDoTextoCompartilhado(texto: String?): String? =
        PRIMEIRO_LINK.find(texto.orEmpty())?.value?.trimEnd('.', ',', ';', ':', '!', '?', ')', ']')
}
