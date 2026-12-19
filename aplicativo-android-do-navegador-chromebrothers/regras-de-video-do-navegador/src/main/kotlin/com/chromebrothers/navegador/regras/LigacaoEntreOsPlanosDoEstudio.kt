package com.chromebrothers.navegador.regras

/**
 * Como um plano emenda no anterior. O padrão é o corte para outro ângulo: esconde as diferenças entre
 * gerações (rosto, roupa, luz) e não acumula a degradação de gerar sempre a partir do último quadro.
 */
enum class LigacaoComOAnterior(val id: String, val emoji: String, val rotulo: String, val explicacao: String) {
    OUTRO_ANGULO(
        "angulo", "✂", "Outro ângulo",
        "Mesma cena, enquadramento novo. O último quadro do anterior vai só como clima (cor, luz, atmosfera).",
    ),
    CORTE_NA_ACAO(
        "acao", "🏃", "Corte na ação",
        "A ação segue de onde o anterior parou, vista de outro ângulo. O corte mais invisível, bom para luta.",
    ),
    CONTINUA_E_CORTA(
        "cortar", "▶✂", "Continua e corta",
        "O fim do vídeo anterior vai como referência e o último quadro dele como quadro inicial: o vídeo " +
            "continua a cena por cerca de 1 segundo e corta para o enquadramento escolhido (um close, se " +
            "nenhum). Quando o take chega, o app tira esse começo sozinho.",
    ),
    DETALHE(
        "detalhe", "🔍", "Detalhe",
        "Close de um detalhe da mesma cena (mão, objeto, rosto). Plano curto que emenda dois maiores.",
    ),
    NOVA_CENA("nova", "🎬", "Nova cena", "Nada do anterior: só a descrição e as referências deste plano."),
    CONTINUACAO(
        "continua", "▶", "Continuação direta",
        "O último quadro do anterior vira o quadro inicial: sem corte. Use pouco (acumula diferenças).",
    ),
    ;

    /** O último quadro do anterior vai para o gerador, e com qual papel (null = não vai). */
    val papelDoUltimoQuadro: PapelDaReferencia?
        get() = when (this) {
            NOVA_CENA -> null
            CONTINUACAO, CONTINUA_E_CORTA -> PapelDaReferencia.QUADRO_INICIAL
            else -> PapelDaReferencia.CLIMA
        }

    /** O fim do vídeo do anterior vai junto como vídeo de referência (se o modelo aceita vídeo). */
    val mandaOFimDoAnterior: Boolean get() = this == CONTINUA_E_CORTA

    companion object {
        val PADRAO = OUTRO_ANGULO

        fun de(id: String): LigacaoComOAnterior? = entries.firstOrNull { it.id == id.trim().lowercase() }
    }
}

/** Enquadramento pedido para o plano (vale com qualquer ligação). */
enum class EnquadramentoDoPlano(val id: String, val rotulo: String, val noPrompt: String, val noPromptEn: String) {
    GERAL("geral", "Geral", "plano geral (wide shot), mostrando o ambiente inteiro", "a wide shot showing the whole environment"),
    MEDIO("medio", "Médio", "plano médio (medium shot), da cintura para cima", "a medium shot, from the waist up"),
    CLOSE("close", "Close", "close-up no rosto", "a close-up on the face"),
    CONTRAPLANO(
        "contraplano", "Contraplano", "contraplano (reverse shot), com a câmera do lado oposto ao do plano anterior",
        "a reverse shot, with the camera on the opposite side from the previous shot",
    ),
    OMBRO("ombro", "Por cima do ombro", "por cima do ombro (over-the-shoulder)", "an over-the-shoulder shot"),
    POV("pov", "Ponto de vista", "ponto de vista (POV) do personagem", "the character's point of view (POV)"),
    DE_CIMA("cima", "De cima", "câmera alta, olhando de cima para baixo (high angle)", "a high angle, camera looking down"),
    DE_BAIXO("baixo", "De baixo", "câmera baixa, olhando de baixo para cima (low angle)", "a low angle, camera looking up"),
    ;

    fun noPrompt(ingles: Boolean) = if (ingles) noPromptEn else noPrompt

    companion object {
        fun de(id: String): EnquadramentoDoPlano? = entries.firstOrNull { it.id == id.trim().lowercase() }
    }
}

object LigacaoEntreOsPlanos {
    /** Quanto do fim do vídeo anterior vai como referência no "continua e corta". */
    const val FIM_DO_ANTERIOR_MS = 3_000L

    /** Quanto o "continua e corta" pede de continuação antes do corte (e quanto o app corta se não achar o corte). */
    const val CONTINUACAO_ANTES_DO_CORTE_MS = 1_000L

    /** O plano que vem antes de [id] na trilha (começa antes; empate: o que está antes na lista). */
    fun anterior(p: ProjetoDeVideoDoEstudio, id: String): PlanoDoProjetoDeVideo? {
        val i = p.planos.indexOfFirst { it.id == id }
        if (i < 0) return null
        val pl = p.planos[i]
        return p.planos.withIndex()
            .filter { (j, o) -> o.id != id && (o.posicaoMs < pl.posicaoMs || (o.posicaoMs == pl.posicaoMs && j < i)) }
            .maxWithOrNull(compareBy({ it.value.posicaoMs }, { it.index }))?.value
    }

    /** A ligação que vale para o plano: a escolhida, ou o padrão; null se ele é o primeiro. */
    fun efetiva(p: ProjetoDeVideoDoEstudio, pl: PlanoDoProjetoDeVideo): LigacaoComOAnterior? =
        if (anterior(p, pl.id) == null) null else pl.ligacao ?: LigacaoComOAnterior.PADRAO

    fun ingles(p: ProjetoDeVideoDoEstudio) = p.idioma == "en"

    /**
     * Instrução da ligação e do enquadramento para o fim do prompt ("" se não há o que dizer).
     * [anterior]: título do plano anterior (para o corte na ação saber de onde a ação segue).
     * [comVideoDoAnterior]: o fim do vídeo anterior vai como referência (continua e corta).
     */
    fun texto(
        ligacao: LigacaoComOAnterior?,
        enquadramento: EnquadramentoDoPlano?,
        anterior: String?,
        ingles: Boolean = false,
        comVideoDoAnterior: Boolean = false,
    ): String {
        val enq = enquadramento?.noPrompt(ingles)
        val deOnde = anterior?.takeIf { it.isNotBlank() }?.let { " ($it)" } ?: ""
        return if (ingles) when (ligacao) {
            LigacaoComOAnterior.OUTRO_ANGULO ->
                "Cut: same scene as the previous shot, now in ${enq ?: "a camera angle different from the previous one"}. " +
                    "Do not continue the previous frame."
            LigacaoComOAnterior.CORTE_NA_ACAO ->
                "Match cut on action: the action continues exactly where the previous shot stopped$deOnde, now seen in " +
                    "${enq ?: "another camera angle"}."
            LigacaoComOAnterior.CONTINUA_E_CORTA ->
                "Start: continue exactly the scene " +
                    (if (comVideoDoAnterior) "of the reference video (the end of the previous shot)" else "of the previous shot") +
                    ", starting from the initial frame, for about 1 second, without changing anything. Then make a hard " +
                    "cut to ${enq ?: "a close-up on a character's face or on an object in the scene"}: the rest of the " +
                    "video is the shot described above."
            LigacaoComOAnterior.DETALHE ->
                "Detail shot of the same scene: ${enq ?: "camera very close"} on a detail (hands, an object or a face)."
            LigacaoComOAnterior.CONTINUACAO ->
                "Direct continuation of the previous shot: the video starts exactly on the initial frame and the action " +
                    "goes on without a cut." + (enq?.let { " Framing: $it." } ?: "")
            LigacaoComOAnterior.NOVA_CENA, null -> enq?.let { "Framing: $it." }.orEmpty()
        } else when (ligacao) {
            LigacaoComOAnterior.OUTRO_ANGULO ->
                "Corte: mesma cena do plano anterior, agora em ${enq ?: "um ângulo de câmera diferente do anterior"}. " +
                    "Não continue o quadro anterior."
            LigacaoComOAnterior.CORTE_NA_ACAO ->
                "Corte na ação: a ação continua exatamente de onde o plano anterior parou$deOnde, agora vista em " +
                    "${enq ?: "outro ângulo de câmera"}."
            LigacaoComOAnterior.CONTINUA_E_CORTA ->
                "Começo: continue exatamente a cena " +
                    (if (comVideoDoAnterior) "do vídeo de referência (o fim do plano anterior)" else "do plano anterior") +
                    ", a partir do quadro inicial, por cerca de 1 segundo, sem mudar nada. Depois faça um corte seco " +
                    "para ${enq ?: "um close no rosto de um personagem ou num objeto da cena"}: o resto do vídeo é o " +
                    "plano descrito acima."
            LigacaoComOAnterior.DETALHE ->
                "Plano de detalhe da mesma cena: ${enq ?: "câmera bem próxima"} de um detalhe (mãos, objeto ou rosto)."
            LigacaoComOAnterior.CONTINUACAO ->
                "Continuação direta do plano anterior: o vídeo começa exatamente no quadro inicial e a ação segue sem corte." +
                    (enq?.let { " Enquadramento: $it." } ?: "")
            LigacaoComOAnterior.NOVA_CENA, null -> enq?.let { "Enquadramento: $it." }.orEmpty()
        }
    }

    /** Som e língua do vídeo: a língua das falas e, se pedido, sem música de fundo. */
    fun somDoVideo(p: ProjetoDeVideoDoEstudio): String {
        val ingles = ingles(p)
        val lingua = if (ingles) "All dialogue and narration are spoken in English." else "Falas e narração em português do Brasil."
        val musica = when {
            !p.semMusica -> null
            ingles -> "No background music: only ambient sound, sound effects and dialogue."
            else -> "Sem música de fundo: apenas som ambiente, efeitos sonoros e falas."
        }
        return listOfNotNull(lingua, musica).joinToString(" ")
    }

    /** A descrição do plano com o rótulo da fala na língua do filme ("Fala:" vira "Dialogue:"). */
    fun descricaoNoIdioma(descricao: String, ingles: Boolean): String =
        if (!ingles) descricao else descricao.replace(Regex("""(?m)^\s*Fala\s*:"""), "Dialogue:")

    /**
     * Quadro-chave: uma imagem (o primeiro quadro do plano) gerada antes do vídeo. Ela é revisada com calma
     * e depois entra como quadro inicial do vídeo, que só precisa animar a partir dela.
     * O último quadro do anterior vai junto só como clima (null = não vai: nova cena ou primeiro plano).
     */
    fun papelDoUltimoQuadroNoQuadroChave(p: ProjetoDeVideoDoEstudio, pl: PlanoDoProjetoDeVideo): PapelDaReferencia? =
        efetiva(p, pl)?.papelDoUltimoQuadro?.let { PapelDaReferencia.CLIMA }

    /** Prompt da imagem do quadro-chave: o mesmo plano, pedido como um fotograma parado. */
    fun promptDoQuadroChave(p: ProjetoDeVideoDoEstudio, pl: PlanoDoProjetoDeVideo): String {
        val ingles = ingles(p)
        val base = PapeisDasReferencias.promptDoPlano(
            descricaoNoIdioma(pl.descricao, ingles),
            pl.referencias.filter { it.papel != PapelDaReferencia.QUADRO_INICIAL },
            ingles,
        )
        val enq = pl.enquadramento?.noPrompt(ingles)
        val deOnde = anterior(p, pl.id)?.titulo?.takeIf { it.isNotBlank() }?.let { " ($it)" } ?: ""
        val ligacao = if (ingles) when (efetiva(p, pl)) {
            LigacaoComOAnterior.OUTRO_ANGULO ->
                "Same scene as the previous shot, now in ${enq ?: "a camera angle different from the previous one"}."
            LigacaoComOAnterior.CORTE_NA_ACAO ->
                "The action is at the point where the previous shot stopped$deOnde, now seen in ${enq ?: "another camera angle"}."
            LigacaoComOAnterior.CONTINUA_E_CORTA ->
                "Same scene as the previous shot, right after a cut to ${enq ?: "a close-up on a character's face or on an object in the scene"}."
            LigacaoComOAnterior.DETALHE ->
                "Detail of the same scene: ${enq ?: "camera very close"} on a detail (hands, an object or a face)."
            LigacaoComOAnterior.CONTINUACAO ->
                "The same instant as the end of the previous shot, without a cut." + (enq?.let { " Framing: $it." } ?: "")
            LigacaoComOAnterior.NOVA_CENA, null -> enq?.let { "Framing: $it." }.orEmpty()
        } else when (efetiva(p, pl)) {
            LigacaoComOAnterior.OUTRO_ANGULO ->
                "Mesma cena do plano anterior, agora em ${enq ?: "um ângulo de câmera diferente do anterior"}."
            LigacaoComOAnterior.CORTE_NA_ACAO ->
                "A ação está no ponto em que o plano anterior parou$deOnde, agora vista em ${enq ?: "outro ângulo de câmera"}."
            LigacaoComOAnterior.CONTINUA_E_CORTA ->
                "Mesma cena do plano anterior, logo depois de um corte para ${enq ?: "um close no rosto de um personagem ou num objeto da cena"}."
            LigacaoComOAnterior.DETALHE ->
                "Detalhe da mesma cena: ${enq ?: "câmera bem próxima"} de um detalhe (mãos, objeto ou rosto)."
            LigacaoComOAnterior.CONTINUACAO ->
                "O mesmo instante do fim do plano anterior, sem corte." + (enq?.let { " Enquadramento: $it." } ?: "")
            LigacaoComOAnterior.NOVA_CENA, null -> enq?.let { "Enquadramento: $it." }.orEmpty()
        }
        val inicio = if (ingles) QUADRO_CHAVE_INICIO_EN else QUADRO_CHAVE_INICIO
        return inicio + "\n\n" + base.trimEnd() + if (ligacao.isEmpty()) "" else "\n\n" + ligacao
    }

    const val QUADRO_CHAVE_INICIO =
        "Quadro-chave: o primeiro quadro de um plano de filme, como um fotograma parado de cinema " +
            "(sem texto, sem bordas, sem colagem)."

    const val QUADRO_CHAVE_INICIO_EN =
        "Key frame: the first frame of a film shot, like a still frame from a movie (no text, no borders, no collage)."

    /**
     * Prompt que vai para o gerador: descrição + elementos que faltam + ligação/enquadramento + som e língua.
     * [comVideoDoAnterior]: o fim do vídeo anterior vai como referência (continua e corta).
     */
    fun promptParaGerar(p: ProjetoDeVideoDoEstudio, pl: PlanoDoProjetoDeVideo, comVideoDoAnterior: Boolean = false): String {
        val ingles = ingles(p)
        val base = PapeisDasReferencias.promptDoPlano(descricaoNoIdioma(pl.descricao, ingles), pl.referencias, ingles)
        val partes = listOf(
            texto(efetiva(p, pl), pl.enquadramento, anterior(p, pl.id)?.titulo, ingles, comVideoDoAnterior),
            somDoVideo(p),
        ).filter { it.isNotEmpty() }
        return (listOf(base.trimEnd()) + partes).joinToString("\n\n")
    }
}
