package com.chromebrothers.navegador.regras

/**
 * Ângulos no gerador de imagem: a partir da(s) imagem(ns) de referência, a mesma cena vista de outros ângulos
 * de câmera, com zoom in ou zoom out. Uma geração por ângulo marcado (em cada MCP); o prompt de cada uma
 * descreve só a câmera nova e pede para manter todo o resto.
 */
object AngulosNaGeracaoDeImagem {
    data class Angulo(val id: String, val rotulo: String, val camera: String)

    val ANGULOS: List<Angulo> = listOf(
        Angulo("frente", "Frente", "straight in front of the subject, at eye level (front view)"),
        Angulo("tres_quartos_esquerda", "3/4 esquerda", "at a three-quarter angle on the subject's left side"),
        Angulo("perfil_esquerdo", "Perfil esquerdo", "in full profile from the subject's left side"),
        Angulo("costas", "Costas", "directly behind the subject (back view)"),
        Angulo("perfil_direito", "Perfil direito", "in full profile from the subject's right side"),
        Angulo("tres_quartos_direita", "3/4 direita", "at a three-quarter angle on the subject's right side"),
        Angulo("de_cima", "De cima", "above the subject, high angle looking down"),
        Angulo("de_baixo", "De baixo", "below the subject, low angle looking up"),
        Angulo("aerea", "Vista aérea", "directly overhead, top-down bird's-eye view"),
        Angulo("holandes", "Inclinado", "at eye level with the camera tilted sideways (Dutch angle)"),
    )

    const val ZOOM_LONGE = "longe"
    const val ZOOM_IGUAL = "igual"
    const val ZOOM_PERTO = "perto"
    val ZOOMS = listOf(ZOOM_LONGE, ZOOM_IGUAL, ZOOM_PERTO)

    /** No máximo tantos ângulos por pedido (cada um é uma geração). */
    const val MAXIMO = 9

    fun angulo(id: String): Angulo? = ANGULOS.firstOrNull { it.id == id.trim() }

    private fun frase(zoom: String): String = when (zoom) {
        ZOOM_LONGE -> "Pull the camera back (zoom out): a wider framing that shows the whole subject and more of the surroundings."
        ZOOM_PERTO -> "Move the camera closer (zoom in): a tighter close-up framing on the subject."
        else -> "Keep about the same framing distance as the reference."
    }

    /** Prompt de um ângulo; [extra] é o prompt do gerador (opcional: detalhes que o usuário quer). */
    fun prompt(angulo: Angulo, zoom: String, extra: String): String = buildString {
        append("Re-photograph the exact same subject and scene from the reference image with a new camera position. ")
        append("New camera: ").append(angulo.camera).append(". ")
        append(frase(zoom)).append(' ')
        append("Keep the same identity, face, hair, body, clothes, colors, lighting, time of day and setting; ")
        append("change only the camera angle and the framing. Do not add text, borders or watermarks.")
        val e = extra.trim()
        if (e.isNotEmpty()) append("\nExtra details: ").append(e)
    }

    /** Ângulos válidos, sem repetir, na ordem da lista. */
    fun escolhidos(ids: List<String>): List<Angulo> {
        val marcados = ids.map { it.trim() }.toSet()
        return ANGULOS.filter { it.id in marcados }
    }

    fun validar(ids: List<String>, zoom: String, temReferencia: Boolean): String? {
        val lista = escolhidos(ids)
        return when {
            !temReferencia -> "Adicione a imagem de referência (a cena que vai ser vista de outros ângulos)."
            lista.isEmpty() -> "Marque pelo menos um ângulo."
            lista.size > MAXIMO -> "Marque no máximo $MAXIMO ângulos."
            zoom !in ZOOMS -> "Zoom inválido."
            else -> null
        }
    }
}
