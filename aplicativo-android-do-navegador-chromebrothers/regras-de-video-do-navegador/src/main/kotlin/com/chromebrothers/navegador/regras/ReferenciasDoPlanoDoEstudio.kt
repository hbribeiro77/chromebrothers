package com.chromebrothers.navegador.regras

/**
 * Para que serve uma referência no plano. Fora o quadro inicial, nenhum modelo tem campo para isso:
 * o papel vira uma instrução no prompt ("Imagem de referência 3: use somente a paleta…").
 */
enum class PapelDaReferencia(
    val id: String,
    val emoji: String,
    val rotulo: String,
    val instrucao: String,
    /** A mesma instrução para filmes em inglês. */
    val instrucaoEn: String,
) {
    PERSONAGEM(
        "personagem", "👤", "Personagem", "mantenha este personagem igual (rosto, cabelo, roupa e corpo)",
        "keep this character identical (face, hair, clothing and body)",
    ),
    CENARIO(
        "cenario", "🏙", "Cenário", "mantenha este lugar (arquitetura, objetos e disposição)",
        "keep this location (architecture, objects and layout)",
    ),
    OBJETO("objeto", "📦", "Objeto", "mantenha este objeto igual", "keep this object identical"),
    CLIMA(
        "clima", "🎨", "Clima",
        "use somente a paleta de cores, a iluminação e a atmosfera; não copie personagens, lugar nem composição",
        "use only the color palette, lighting and atmosphere; do not copy characters, location or composition",
    ),
    QUADRO_INICIAL(
        "inicio", "▶", "Quadro inicial", "o vídeo começa exatamente nesta imagem e continua a partir dela",
        "the video starts exactly on this image and continues from it",
    ),
    ;

    fun instrucao(ingles: Boolean) = if (ingles) instrucaoEn else instrucao

    companion object {
        fun de(id: String): PapelDaReferencia? = entries.firstOrNull { it.id == id.trim().lowercase() }

        /** Papel de um elemento de geração pelo tipo dele (estilo = clima). */
        fun doTipoDoElemento(tipo: String): PapelDaReferencia = when (tipo.trim().lowercase()) {
            "cenario" -> CENARIO
            "objeto" -> OBJETO
            "estilo" -> CLIMA
            else -> PERSONAGEM
        }
    }
}

/**
 * Uma referência guardada no plano. Elemento ([token]): entra no prompt como `@token` (o gerador põe a
 * descrição e as imagens dele). Arquivo ([arquivo], nome dentro da pasta de referências do projeto): vai
 * para as referências do gerador com o [papel].
 */
data class ReferenciaDoPlano(
    val id: String,
    val papel: PapelDaReferencia,
    val token: String = "",
    val arquivo: String = "",
    val nome: String = "",
) {
    val ehElemento: Boolean get() = token.isNotBlank()
}

object PapeisDasReferencias {
    /** Começo do bloco de instruções que o app acrescenta ao prompt (trocado a cada geração). */
    const val MARCA = "Papel das imagens de referência:"
    const val MARCA_EN = "Role of the reference images:"

    /** Tira o bloco de instruções de uma geração anterior ("gerar de novo assim" traz o prompt já com ele). */
    fun semInstrucoes(prompt: String): String {
        val i = listOf(prompt.indexOf(MARCA), prompt.indexOf(MARCA_EN)).filter { it >= 0 }.minOrNull() ?: return prompt
        return prompt.substring(0, i).trimEnd()
    }

    /**
     * [papeis]: um por imagem de referência, na ordem em que vão para o modelo (null = sem papel).
     * Devolve o prompt com uma linha por imagem que tem papel; sem nenhum papel, o prompt fica como está.
     * [ingles]: o filme é em inglês (as instruções também vão em inglês).
     */
    fun comInstrucoes(prompt: String, papeis: List<PapelDaReferencia?>, ingles: Boolean = false): String {
        val base = semInstrucoes(prompt)
        val linhas = papeis.mapIndexedNotNull { i, p ->
            p?.let { if (ingles) "Reference image ${i + 1}: ${it.instrucaoEn}." else "Imagem de referência ${i + 1}: ${it.instrucao}." }
        }
        if (linhas.isEmpty()) return base
        return base + "\n\n" + (if (ingles) MARCA_EN else MARCA) + "\n" + linhas.joinToString("\n")
    }

    /** Descrição do plano + os elementos dele que o texto ainda não cita (`@token`), para o gerador. */
    fun promptDoPlano(descricao: String, refs: List<ReferenciaDoPlano>, ingles: Boolean = false): String {
        val citados = ElementosDeGeracaoNoPrompt.mencoes(descricao).toSet()
        val faltam = refs.filter { it.ehElemento && it.token !in citados }.map { "@" + it.token }.distinct()
        if (faltam.isEmpty()) return descricao
        return descricao.trimEnd() + (if (ingles) "\n\nIn the shot: " else "\n\nNo plano: ") + faltam.joinToString(", ") + "."
    }

    /** Ícones dos papéis em uso, na ordem do enum, sem repetir (para a trilha de planos). */
    fun icones(refs: List<ReferenciaDoPlano>): String =
        PapelDaReferencia.entries.filter { p -> refs.any { it.papel == p } }.joinToString("") { it.emoji }
}
