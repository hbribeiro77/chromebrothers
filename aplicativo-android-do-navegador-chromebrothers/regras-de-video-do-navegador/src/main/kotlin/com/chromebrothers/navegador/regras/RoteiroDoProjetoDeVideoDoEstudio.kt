package com.chromebrothers.navegador.regras

/**
 * O roteiro do projeto (gerador de história): a ideia, as escolhas e a história aprovada. Fica guardado
 * no projeto para continuar depois (refazer os planos, ajustar a história).
 */
data class RoteiroDoProjetoDeVideo(
    val ideia: String = "",
    val duracaoAlvoS: Int = 180,
    val estilo: String = "",
    /** Idioma do filme ("pt" ou "en"): prompts dos planos, falas e narração. A história fica em português. */
    val idioma: String = "pt",
    /** Elementos escolhidos (o que vem depois do @ no prompt). */
    val elementos: List<String> = emptyList(),
    val historia: String = "",
    /** Personagens, cenários e objetos que a história usa (levantados pela IA, ligados aos elementos). */
    val elenco: List<ItemDoElenco> = emptyList(),
) {
    val vazio get() = ideia.isBlank() && historia.isBlank()
}

/**
 * Um personagem, cenário ou objeto da história. [token]: o elemento de geração ligado a ele ("" = nenhum
 * ainda; os planos descrevem a aparência por [descricao]).
 */
data class ItemDoElenco(val nome: String, val tipo: String, val descricao: String, val token: String = "") {
    val ligado: Boolean get() = token.isNotBlank()
}

data class CenaDoRoteiro(val titulo: String, val resumo: String, val duracaoS: Int)

data class PlanoSugeridoPeloRoteiro(
    val descricao: String,
    val duracaoS: Int,
    val fala: String = "",
    val cena: String = "",
    /** Como emenda no plano anterior (null = a IA não disse: fica o padrão). */
    val ligacao: LigacaoComOAnterior? = null,
    val enquadramento: EnquadramentoDoPlano? = null,
    /** Número da sequência dentro da cena (planos com o mesmo número saem de um só vídeo); null = sozinho. */
    val sequencia: Int? = null,
) {
    /** O que vai para a descrição do plano (e daí para o prompt do gerador). */
    val textoDoPlano get() = textoDoPlano(false)

    fun textoDoPlano(ingles: Boolean) =
        if (fala.isBlank()) descricao else "$descricao\n${if (ingles) "Dialogue" else "Fala"}: \"$fala\""
}

/** Um elemento oferecido à IA: o @token, o tipo e a descrição. */
data class ElementoParaORoteiro(val token: String, val tipo: String, val descricao: String)

/**
 * Pedidos à IA do chat (OpenRouter) para escrever a história, dividir em cenas e detalhar cada cena em
 * planos, e a leitura das respostas. As respostas vêm num formato de linhas ("CENA: … | 20",
 * "PLANO | 6", "PROMPT: …", "FALA: …"): fácil de ler mesmo quando a IA enfeita (negrito, números).
 */
object RoteiroDoEstudio {
    val DURACOES_ALVO_S = listOf(60, 180, 300, 600)
    const val PLANO_MINIMO_S = 2
    const val PLANO_MAXIMO_S = 15

    private const val SISTEMA = "Você é roteirista de curtas-metragens feitos com geradores de vídeo por IA. " +
        "Cada plano do filme tem de 3 a 15 segundos e é gerado sozinho, a partir de um texto, então a história " +
        "precisa ser visual, com ação clara, poucos diálogos e personagens e lugares recorrentes que possam ser " +
        "mantidos iguais de um plano para o outro. Responda em português do Brasil."

    private fun minutos(s: Int) = if (s % 60 == 0) "${s / 60} minuto" + (if (s / 60 == 1) "" else "s") else "$s segundos"

    private fun contexto(r: RoteiroDoProjetoDeVideo, elementos: List<ElementoParaORoteiro>): String = buildString {
        appendLine("Ideia: ${r.ideia.trim()}")
        appendLine("Duração do filme: cerca de ${minutos(r.duracaoAlvoS)}.")
        if (r.estilo.isNotBlank()) appendLine("Estilo e tom: ${r.estilo.trim()}")
        val tokens = (r.elementos + r.elenco.filter { it.ligado }.map { it.token }).distinct()
        val usados = elementos.filter { it.token in tokens }
        if (usados.isNotEmpty()) {
            appendLine("Elementos do filme (sempre chame pelo @nome exato, sem descrever a aparência de novo):")
            usados.forEach { e ->
                val papel = r.elenco.firstOrNull { it.token == e.token }?.nome?.let { " — é ${it.trim()} na história" }.orEmpty()
                appendLine("- @${e.token} (${e.tipo})$papel" + if (e.descricao.isNotBlank()) ": ${e.descricao.trim()}" else "")
            }
        }
        val soltos = r.elenco.filter { !it.ligado || it.token !in usados.map { e -> e.token } }
        if (soltos.isNotEmpty()) {
            appendLine("Personagens, lugares e objetos sem elemento (sempre que aparecerem, descreva a aparência com estas mesmas palavras, para ficarem iguais em todos os planos):")
            soltos.forEach { appendLine("- ${it.nome.trim()} (${it.tipo}): ${it.descricao.trim()}") }
        }
    }.trim()

    /** Escrever a história (ou reescrever [anterior] com o [ajuste] pedido). */
    fun mensagensDaHistoria(
        r: RoteiroDoProjetoDeVideo,
        elementos: List<ElementoParaORoteiro>,
        anterior: String? = null,
        ajuste: String? = null,
    ): List<MensagemDeChat> {
        val palavras = (r.duracaoAlvoS * 1.3).toInt().coerceIn(150, 900)
        val pedido = if (anterior.isNullOrBlank()) {
            "${contexto(r, elementos)}\n\nEscreva a história em prosa, em parágrafos curtos, com começo, " +
                "desenvolvimento, clímax e final, com cerca de $palavras palavras. Ainda não divida em planos. " +
                "Responda só com a história, sem título nem comentários."
        } else {
            "${contexto(r, elementos)}\n\nHistória atual:\n${anterior.trim()}\n\n" +
                (if (ajuste.isNullOrBlank()) "Escreva outra versão, diferente desta." else "Reescreva aplicando este ajuste: ${ajuste.trim()}") +
                " Mantenha cerca de $palavras palavras. Responda só com a história, sem título nem comentários."
        }
        return listOf(MensagemDeChat("system", SISTEMA), MensagemDeChat("user", pedido))
    }

    /**
     * Levantar o elenco da história aprovada: personagens, cenários e objetos importantes, cada um com a
     * aparência e, se servir, o elemento já existente ([todos]: todos os elementos do aparelho).
     */
    fun mensagensDoElenco(r: RoteiroDoProjetoDeVideo, todos: List<ElementoParaORoteiro>): List<MensagemDeChat> {
        val pedido = buildString {
            appendLine("Ideia: ${r.ideia.trim()}")
            if (r.estilo.isNotBlank()) appendLine("Estilo e tom: ${r.estilo.trim()}")
            appendLine()
            appendLine("História aprovada:")
            appendLine(r.historia.trim())
            appendLine()
            if (todos.isNotEmpty()) {
                appendLine("Elementos que já existem (personagens, cenários e objetos com imagens de referência prontas):")
                todos.forEach { appendLine("- @${it.token} (${it.tipo})" + if (it.descricao.isNotBlank()) ": ${it.descricao.trim()}" else "") }
                appendLine()
            }
            appendLine(
                "Liste os personagens, os cenários e os objetos importantes que aparecem na história (os que " +
                    "precisam ficar iguais de um plano para o outro). Para cada um, se um dos elementos que já " +
                    "existem servir, escreva o @nome dele; senão, escreva NOVO. Em VISUAL, descreva a aparência " +
                    "em 1 ou 2 frases (rosto, cabelo, corpo, roupa e cores; para lugares, arquitetura, luz e clima).",
            )
            appendLine("Use exatamente este formato, um bloco por item, sem nenhum outro texto:")
            appendLine("ITEM: <nome curto> | <personagem, cenario ou objeto> | <@nome existente ou NOVO>")
            append("VISUAL: <aparência>")
        }
        return listOf(MensagemDeChat("system", SISTEMA), MensagemDeChat("user", pedido))
    }

    /** Lê a resposta do elenco; só aceita @nome de elemento que existe ([tokens]). */
    fun lerElenco(texto: String, tokens: Set<String>): List<ItemDoElenco> {
        val itens = mutableListOf<ItemDoElenco>()
        var atual: ItemDoElenco? = null
        val visual = StringBuilder()
        var noVisual = false
        fun fechar() {
            val i = atual ?: return
            itens += i.copy(descricao = visual.toString().trim())
            atual = null
            visual.clear()
            noVisual = false
        }
        texto.lines().forEach { linha ->
            val k = chaveDaLinha(linha, setOf("ITEM", "VISUAL"))
            when (k?.first) {
                "ITEM" -> {
                    fechar()
                    val partes = k.second.split('|').map { limpar(it) }
                    val nome = partes.getOrNull(0).orEmpty().ifBlank { return@forEach }
                    val tipo = semAcento(partes.getOrNull(1).orEmpty().lowercase()).let { t ->
                        when {
                            "cenario" in t || "lugar" in t || "local" in t -> "cenario"
                            "objeto" in t -> "objeto"
                            else -> "personagem"
                        }
                    }
                    val token = partes.getOrNull(2).orEmpty().trim().removePrefix("@").let { ElementosDeGeracaoNoPrompt.token(it) }
                        .takeIf { it in tokens }.orEmpty()
                    atual = ItemDoElenco(nome, tipo, "", token)
                }
                "VISUAL" -> if (atual != null) { visual.append(k.second); noVisual = true }
                else -> if (noVisual && linha.isNotBlank()) visual.append(' ').append(limpar(linha))
            }
        }
        fechar()
        return itens.distinctBy { it.nome.lowercase() }
    }

    /** Prompt para o gerador de imagem criar a referência de um item do elenco (ficha de personagem, cenário…). */
    fun promptDaReferencia(item: ItemDoElenco, ingles: Boolean): String {
        val nome = item.nome.trim()
        val visual = item.descricao.trim().trimEnd('.')
        return if (ingles) when (item.tipo) {
            "cenario" -> "Empty film set location, $nome: $visual. Wide establishing shot, no people, cinematic lighting, no text."
            "objeto" -> "Film prop, $nome: $visual. Shown from several angles on a plain neutral background, even lighting, no text."
            else -> "Character sheet of $nome: $visual. Full body from the front, from the side and from the back, plus a close-up " +
                "of the face, plain light neutral background, even lighting, no text."
        } else when (item.tipo) {
            "cenario" -> "Cenário de filme vazio, $nome: $visual. Plano geral, sem pessoas, iluminação de cinema, sem texto."
            "objeto" -> "Objeto de cena, $nome: $visual. Visto de vários ângulos sobre fundo neutro liso, luz uniforme, sem texto."
            else -> "Ficha de personagem de $nome: $visual. Corpo inteiro de frente, de perfil e de costas, e um close do rosto, " +
                "fundo neutro claro e liso, luz uniforme, sem texto."
        }
    }

    /** Dividir a história aprovada em cenas. */
    fun mensagensDasCenas(r: RoteiroDoProjetoDeVideo, elementos: List<ElementoParaORoteiro>): List<MensagemDeChat> {
        val quantas = (r.duracaoAlvoS / 30).coerceIn(2, 24)
        val pedido = "${contexto(r, elementos)}\n\nHistória aprovada:\n${r.historia.trim()}\n\n" +
            "Divida a história em cerca de $quantas cenas, na ordem, somando cerca de ${r.duracaoAlvoS} segundos. " +
            "Use exatamente este formato, um bloco por cena, sem nenhum outro texto:\n" +
            "CENA: <título curto> | <duração em segundos>\nRESUMO: <o que acontece, em 1 a 3 frases>"
        return listOf(MensagemDeChat("system", SISTEMA), MensagemDeChat("user", pedido))
    }

    /** Detalhar a cena [indice] de [cenas] em planos. */
    fun mensagensDosPlanos(
        r: RoteiroDoProjetoDeVideo,
        elementos: List<ElementoParaORoteiro>,
        cenas: List<CenaDoRoteiro>,
        indice: Int,
        ultimoPlanoAnterior: String? = null,
        /** Quanto o gerador faz numa geração: acima de 15 s, a IA agrupa planos em sequências. */
        duracaoMaximaS: Int = 15,
    ): List<MensagemDeChat> {
        val cena = cenas[indice]
        val lingua = if (r.idioma == "en") "inglês" else "português"
        val pedido = buildString {
            appendLine(contexto(r, elementos))
            appendLine()
            appendLine("História aprovada:")
            appendLine(r.historia.trim())
            appendLine()
            appendLine("Cenas:")
            cenas.forEachIndexed { k, c -> appendLine("${k + 1}. ${c.titulo} (${c.duracaoS} s): ${c.resumo}") }
            appendLine()
            if (!ultimoPlanoAnterior.isNullOrBlank()) {
                appendLine("Último plano da cena anterior (para a continuidade): ${ultimoPlanoAnterior.trim()}")
                appendLine()
            }
            appendLine(
                "Agora detalhe só a cena ${indice + 1}, \"${cena.titulo}\", em planos de 3 a 10 segundos (no máximo " +
                    "15) que somem cerca de ${cena.duracaoS} segundos. Cada plano é gerado sozinho por um gerador de " +
                    "vídeo, então o PROMPT precisa ser completo: quem aparece (pelo @nome), onde, o que acontece, " +
                    "movimento de câmera, luz e clima. O filme é falado em $lingua: escreva o PROMPT e a FALA em " +
                    "$lingua (a fala é dita assim no filme).",
            )
            appendLine()
            appendLine(
                "Monte como um filme de verdade: os planos emendam por cortes, não continuando o quadro anterior. " +
                    "Para cada plano diga a LIGACAO com o plano anterior e o ENQUADRAMENTO; o app transforma isso " +
                    "em instruções para o gerador, então não repita a ligação dentro do PROMPT.",
            )
            appendLine("LIGACAO, uma destas:")
            appendLine("- angulo: mesma cena, corte para outro ângulo (a mais comum)")
            appendLine("- acao: corte na ação, a ação segue de onde parou vista de outro ângulo (bom para lutas e movimentos)")
            appendLine("- detalhe: close curto de um detalhe da mesma cena (mão, objeto, rosto), para emendar planos maiores")
            appendLine("- cortar: continua o plano anterior por 1 segundo e corta para um close (reação de alguém, um objeto); ótima para emendar sem perder a continuidade")
            appendLine("- nova: começa uma cena ou lugar novo (use no primeiro plano de cada cena)")
            appendLine("- continua: continuação sem corte, a partir do último quadro (use raramente)")
            appendLine("ENQUADRAMENTO, um destes: geral, medio, close, contraplano, ombro, pov, cima, baixo.")
            appendLine(
                "Varie os enquadramentos de propósito: abra a cena com um plano geral para situar, alterne médios " +
                    "e closes, use contraplano em diálogos e confrontos.",
            )
            val sequencias = duracaoMaximaS > PLANO_MAXIMO_S
            if (sequencias) {
                appendLine()
                appendLine(
                    "O gerador de vídeo faz vídeos de até $duracaoMaximaS segundos, com vários planos e cortes dentro do " +
                        "mesmo vídeo (assim personagens, roupa, luz e lugar ficam iguais). Junte planos seguidos do mesmo " +
                        "lugar em SEQUENCIAS de até $duracaoMaximaS segundos somando as durações: numere as sequências " +
                        "da cena (1, 2, 3…); planos com o mesmo número saem do mesmo vídeo. Comece uma sequência nova " +
                        "quando o lugar mudar ou quando a soma passaria do limite.",
                )
            }
            appendLine()
            appendLine("Use exatamente este formato, um bloco por plano, sem nenhum outro texto:")
            appendLine("PLANO | <duração em segundos>")
            if (sequencias) appendLine("SEQUENCIA: <número da sequência>")
            appendLine("LIGACAO: <angulo, acao, cortar, detalhe, nova ou continua>")
            appendLine("ENQUADRAMENTO: <geral, medio, close, contraplano, ombro, pov, cima ou baixo>")
            appendLine("PROMPT: <descrição do plano>")
            append("FALA: <fala ou narração do plano, ou deixe vazio>")
        }
        return listOf(MensagemDeChat("system", SISTEMA), MensagemDeChat("user", pedido))
    }

    // ---- leitura das respostas ----

    private val chave = Regex("""^[\s>*#_`\-\d.)]*([A-ZÇÃÉÍÓÚÂÊÔ]+)\b[^:|]*?(?:[:|]|$)(.*)$""", RegexOption.IGNORE_CASE)

    /** (CHAVE em maiúsculas sem acento, resto da linha) se a linha começa com uma das [chaves]. */
    private fun chaveDaLinha(linha: String, chaves: Set<String>): Pair<String, String>? {
        val m = chave.find(linha.trim()) ?: return null
        val nome = semAcento(m.groupValues[1].uppercase())
        if (nome !in chaves) return null
        val resto = linha.trim().replaceFirst(Regex("""^[\s>*#_`\-\d.)]*[A-Za-zÇçÃãÉéÍíÓóÚúÂâÊêÔô]+\**\s*\d*\s*\**\s*[:|]?"""), "")
        return nome to limpar(resto)
    }

    private fun semAcento(s: String) = java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "")

    private fun limpar(s: String) = s.trim().trim('*', '_', '`').trim()

    /** Primeiro número de segundos do texto ("6", "6s", "6 segundos"). */
    private fun segundos(s: String): Int? = Regex("""(\d{1,4})\s*(s\b|seg|segundos)?""", RegexOption.IGNORE_CASE).find(s)?.groupValues?.get(1)?.toIntOrNull()

    fun lerCenas(texto: String): List<CenaDoRoteiro> {
        val cenas = mutableListOf<CenaDoRoteiro>()
        var titulo: String? = null
        var duracao = 0
        val resumo = StringBuilder()
        fun fechar() {
            val t = titulo ?: return
            cenas += CenaDoRoteiro(t, resumo.toString().trim(), duracao.coerceAtLeast(PLANO_MINIMO_S))
            titulo = null
            resumo.clear()
        }
        texto.lines().forEach { linha ->
            val k = chaveDaLinha(linha, setOf("CENA", "RESUMO"))
            when (k?.first) {
                "CENA" -> {
                    fechar()
                    val partes = k.second.split('|')
                    titulo = limpar(partes.first()).ifBlank { "Cena ${cenas.size + 1}" }
                    duracao = partes.drop(1).firstNotNullOfOrNull { segundos(it) } ?: 30
                }
                "RESUMO" -> if (titulo != null) resumo.append(k.second)
                else -> if (titulo != null && resumo.isNotEmpty() && linha.isNotBlank()) resumo.append(' ').append(limpar(linha))
            }
        }
        fechar()
        return cenas
    }

    /**
     * Grupos de planos seguidos que saem do mesmo vídeo: mesma cena e mesmo número de sequência, sem
     * passar de [maximoS] (quem não cabe começa outro grupo). Índices em [planos]; grupos de um ficam de fora.
     */
    fun gruposDeSequencia(planos: List<PlanoSugeridoPeloRoteiro>, maximoS: Int): List<List<Int>> {
        val grupos = mutableListOf<MutableList<Int>>()
        var atual = mutableListOf<Int>()
        var soma = 0
        planos.forEachIndexed { i, pl ->
            val ant = planos.getOrNull(i - 1)
            val mesma = ant != null && pl.sequencia != null && ant.sequencia == pl.sequencia && ant.cena == pl.cena
            if (!mesma || soma + pl.duracaoS > maximoS) {
                grupos += atual
                atual = mutableListOf()
                soma = 0
            }
            atual += i
            soma += pl.duracaoS
        }
        grupos += atual
        return grupos.filter { it.size > 1 }
    }

    /** "angulo", "Corte na ação", "outro ângulo"… → a ligação (null se não deu para entender). */
    fun lerLigacao(s: String): LigacaoComOAnterior? {
        val t = semAcento(s.lowercase())
        LigacaoComOAnterior.de(t.trim().trim('.', '<', '>'))?.let { return it }
        return when {
            "acao" in t || "action" in t -> LigacaoComOAnterior.CORTE_NA_ACAO
            t.trim().startsWith("cortar") || "e corta" in t || "and cut" in t -> LigacaoComOAnterior.CONTINUA_E_CORTA
            "detalhe" in t || "insert" in t || "detail" in t -> LigacaoComOAnterior.DETALHE
            "continu" in t -> LigacaoComOAnterior.CONTINUACAO
            "nova" in t || "novo" in t || "new" in t -> LigacaoComOAnterior.NOVA_CENA
            "angulo" in t || "angle" in t -> LigacaoComOAnterior.OUTRO_ANGULO
            else -> null
        }
    }

    /** "close", "plano geral", "contraplano", "over the shoulder"… → o enquadramento (null = livre). */
    fun lerEnquadramento(s: String): EnquadramentoDoPlano? {
        val t = semAcento(s.lowercase())
        EnquadramentoDoPlano.de(t.trim().trim('.', '<', '>'))?.let { return it }
        return when {
            "contraplano" in t || "reverse" in t -> EnquadramentoDoPlano.CONTRAPLANO
            "ombro" in t || "shoulder" in t -> EnquadramentoDoPlano.OMBRO
            "pov" in t || "ponto de vista" in t -> EnquadramentoDoPlano.POV
            "cima" in t || "high" in t || "plongee" in t -> EnquadramentoDoPlano.DE_CIMA
            "baixo" in t || "low" in t || "contra-plongee" in t -> EnquadramentoDoPlano.DE_BAIXO
            "close" in t || "detalhe" in t -> EnquadramentoDoPlano.CLOSE
            "medio" in t || "medium" in t || "americano" in t -> EnquadramentoDoPlano.MEDIO
            "geral" in t || "wide" in t || "aberto" in t || "estabelec" in t -> EnquadramentoDoPlano.GERAL
            else -> null
        }
    }

    fun lerPlanos(texto: String, cena: String = ""): List<PlanoSugeridoPeloRoteiro> {
        val planos = mutableListOf<PlanoSugeridoPeloRoteiro>()
        var duracao: Int? = null
        val prompt = StringBuilder()
        val fala = StringBuilder()
        var campo: StringBuilder? = null
        var ligacao: LigacaoComOAnterior? = null
        var enquadramento: EnquadramentoDoPlano? = null
        var sequencia: Int? = null
        fun fechar() {
            val d = duracao ?: return
            val p = prompt.toString().trim()
            if (p.isNotBlank()) {
                val f = fala.toString().trim().trim('"', '“', '”').trim()
                val semFala = f.isBlank() || f.lowercase().let { it in setOf("-", "—", "vazio", "(vazio)", "nenhuma", "(nenhuma)", "nenhum", "sem fala", "(sem fala)", "none", "n/a") }
                planos += PlanoSugeridoPeloRoteiro(
                    p, d.coerceIn(PLANO_MINIMO_S, PLANO_MAXIMO_S), if (semFala) "" else f, cena, ligacao, enquadramento,
                    sequencia,
                )
            }
            duracao = null
            ligacao = null
            enquadramento = null
            sequencia = null
            prompt.clear()
            fala.clear()
            campo = null
        }
        texto.lines().forEach { linha ->
            val k = chaveDaLinha(linha, setOf("PLANO", "PROMPT", "FALA", "LIGACAO", "ENQUADRAMENTO", "SEQUENCIA"))
            when (k?.first) {
                "PLANO" -> {
                    fechar()
                    duracao = segundos(k.second) ?: 5
                }
                "PROMPT" -> if (duracao != null) { prompt.append(k.second); campo = prompt }
                "FALA" -> if (duracao != null) { fala.append(k.second); campo = fala }
                "LIGACAO" -> if (duracao != null) { ligacao = lerLigacao(k.second); campo = null }
                "ENQUADRAMENTO" -> if (duracao != null) { enquadramento = lerEnquadramento(k.second); campo = null }
                "SEQUENCIA" -> if (duracao != null) { sequencia = Regex("""\d+""").find(k.second)?.value?.toIntOrNull(); campo = null }
                else -> {
                    val c = campo
                    if (c != null && linha.isNotBlank()) c.append(' ').append(limpar(linha))
                }
            }
        }
        fechar()
        return planos
    }
}
