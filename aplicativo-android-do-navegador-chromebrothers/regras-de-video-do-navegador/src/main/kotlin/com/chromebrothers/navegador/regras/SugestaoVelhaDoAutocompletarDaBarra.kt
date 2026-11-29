package com.chromebrothers.navegador.regras

/**
 * O autocompletar põe o resto do endereço selecionado depois do que foi digitado ("you" + "tube.com").
 * Teclado que ainda está compondo a palavra (Samsung, Gboard) não substitui a seleção: reescreve só a
 * palavra em composição, e o resto ficava grudado como sufixo ("youx" + "tube.com"). Uma edição que só
 * mexe na parte digitada descarta a sugestão antiga, que é recalculada a partir do texto novo.
 */
object SugestaoVelhaDoAutocompletarDaBarra {
    /**
     * Quantos caracteres do fim do texto são a sugestão antiga que sobrou, ou 0.
     * [inicio]/[removidos]/[inseridos] são os de `beforeTextChanged`, medidos no texto antes da edição.
     */
    fun tamanhoQueSobrou(
        digitado: String,
        completo: String,
        textoAntes: String,
        inicio: Int,
        removidos: Int,
        textoDepois: String,
    ): Int {
        if (textoAntes != completo || completo.length <= digitado.length) return 0
        // A edição alcançou a sugestão (o caso normal: a letra nova substituiu a seleção).
        if (inicio + removidos > digitado.length) return 0
        val sobra = completo.substring(digitado.length)
        return if (textoDepois.endsWith(sobra)) sobra.length else 0
    }
}
