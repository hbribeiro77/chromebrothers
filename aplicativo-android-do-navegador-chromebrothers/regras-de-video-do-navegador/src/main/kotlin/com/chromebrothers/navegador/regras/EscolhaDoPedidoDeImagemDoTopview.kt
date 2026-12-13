package com.chromebrothers.navegador.regras

/**
 * Monta o pedido de `topview_generate_image` a partir do modelo escolhido (tarefas que ele aceita, lidas
 * de `topview_get_generation_config`) e do que está no gerador (referências, proporção, resolução).
 * Com referência: `image_edit` (imagens de entrada) se o modelo tiver; senão `text_to_image` com
 * `referenceFileIds`. Sem referência: `text_to_image`.
 */
object EscolhaDoPedidoDeImagemDoTopview {
    const val TEXTO_PARA_IMAGEM = "text_to_image"
    const val EDITAR_IMAGEM = "image_edit"
    val TAREFAS = listOf(TEXTO_PARA_IMAGEM, EDITAR_IMAGEM)

    data class Tarefa(
        val taskType: String,
        val obrigatorios: List<String> = emptyList(),
        val proporcoes: List<String> = emptyList(),
        val resolucoes: List<String> = emptyList(),
        val proporcaoPadrao: String = "",
        val resolucaoPadrao: String = "",
    )

    data class Escolha(
        val taskType: String,
        val aspectRatio: String?,
        val resolution: String?,
        /** true: referências vão em `inputImages` (editar); false: em `referenceFileIds`. */
        val referenciasComoEntrada: Boolean,
    )

    sealed class Resultado {
        data class Ok(val escolha: Escolha) : Resultado()
        data class Recusado(val mensagem: String) : Resultado()
    }

    /** [tarefas] vazio = não sabemos nada do modelo: tenta pelo tipo óbvio e manda os valores do gerador. */
    fun escolher(tarefas: List<Tarefa>, temReferencias: Boolean, proporcao: String, resolucao: String): Resultado {
        val porTipo = tarefas.associateBy { it.taskType }
        val editar = porTipo[EDITAR_IMAGEM]
        val texto = porTipo[TEXTO_PARA_IMAGEM]
        if (tarefas.isEmpty()) {
            val tipo = if (temReferencias) EDITAR_IMAGEM else TEXTO_PARA_IMAGEM
            return Resultado.Ok(Escolha(tipo, proporcao, resolucao.uppercase(), temReferencias))
        }
        val tarefa = when {
            temReferencias -> editar ?: texto
            else -> texto
        } ?: return Resultado.Recusado(
            if (!temReferencias && editar != null) "Este modelo do Topview só edita imagem: escolha uma imagem de referência."
            else "Este modelo do Topview não gera imagem.",
        )
        return Resultado.Ok(
            Escolha(
                taskType = tarefa.taskType,
                aspectRatio = valor(tarefa.proporcoes, proporcao, tarefa.proporcaoPadrao, "aspectRatio" in tarefa.obrigatorios),
                resolution = valor(tarefa.resolucoes, resolucao, tarefa.resolucaoPadrao, "resolution" in tarefa.obrigatorios)
                    ?.let { if (tarefa.resolucoes.isEmpty()) it.uppercase() else it },
                referenciasComoEntrada = temReferencias && tarefa.taskType == EDITAR_IMAGEM,
            ),
        )
    }

    /** O valor do gerador se o modelo aceita (sem diferenciar maiúsculas); senão o padrão do modelo; senão o 1º. */
    private fun valor(opcoes: List<String>, pedido: String, padrao: String, obrigatorio: Boolean): String? {
        if (opcoes.isEmpty()) return pedido.takeIf { obrigatorio && it.isNotBlank() }
        opcoes.firstOrNull { it.equals(pedido.trim(), ignoreCase = true) }?.let { return it }
        return opcoes.firstOrNull { it.equals(padrao, ignoreCase = true) } ?: opcoes.first()
    }
}
