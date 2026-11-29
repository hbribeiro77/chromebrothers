package com.chromebrothers.navegador.regras

/**
 * Miniatura arrastada de dentro do próprio gerador MCP: só vira referência no formulário (do topo do
 * painel até o botão Gerar). Sobre a grade, soltar cancela — antes o painel inteiro era alvo e qualquer
 * soltar, já no lugar de origem, virava referência. Arraste vindo de fora continua com o painel inteiro.
 *
 * Medidas em pixels, a partir do topo da área da página do gerador.
 */
object ZonaDeReferenciaNoArrasteDeDentroDoGerador {
    /** Base do botão Gerar em px CSS ("null" se a página não tem o botão). */
    const val SCRIPT_DA_MEDIDA: String =
        "(function(){var b=document.getElementById('btnGerar');" +
            "return b?b.getBoundingClientRect().bottom:null;})()"

    fun lerMedida(bruto: String?): Float? = bruto?.trim()?.trim('"')?.toFloatOrNull()

    /** Formulário rolado para fora (ou quase): precisa da faixa fixa para haver onde soltar. */
    fun precisaDaFaixa(baseDoFormulario: Float, alturaMinima: Float): Boolean = baseDoFormulario < alturaMinima

    fun baseDaZona(baseDoFormulario: Float, alturaDaFaixa: Float, alturaMinima: Float): Float =
        if (precisaDaFaixa(baseDoFormulario, alturaMinima)) alturaDaFaixa else baseDoFormulario

    /**
     * [baseDaZona] null = medida ainda não chegou: não aceita. [yInicio] dentro da zona = a miniatura já
     * saiu do formulário (uma referência): soltar ali de novo só duplicaria.
     */
    fun aceita(y: Float, baseDaZona: Float?, yInicio: Float?): Boolean {
        if (baseDaZona == null || y > baseDaZona) return false
        return yInicio == null || yInicio > baseDaZona
    }

    /** Realça o bloco Referências enquanto o dedo está na zona. */
    fun scriptDoDestaque(ligado: Boolean): String {
        val contorno = if (ligado) "2px solid #34C759" else ""
        return "(function(){var r=document.getElementById('refs');var b=r&&r.parentElement;if(!b)return;" +
            "b.style.outline='$contorno';b.style.outlineOffset='${if (ligado) "6px" else ""}';" +
            "b.style.borderRadius='${if (ligado) "6px" else ""}';})()"
    }
}
