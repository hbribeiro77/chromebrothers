package com.chromebrothers.navegador.regras

/**
 * Quantas imagens / vídeos / áudios de referência cada modelo aceita e quanto cada vídeo/áudio pode durar,
 * lido das listas de modelos dos MCPs (campos `maxImagens`, `maxVideos`, `maxAudios`, `videoCadaMin`... dos
 * itens da ponte). Sem informação vale o padrão antigo (áudio: não aceita).
 */
object LimitesDeReferenciaDosModelos {
    const val PADRAO_DE_IMAGENS = 4
    const val PADRAO_DE_VIDEOS = 3

    /** Teto do app, para não travar a tela nem o envio com centenas de arquivos. */
    const val TETO = 50

    /** Durações em segundos que o MCP informou (null = não disse). */
    data class Duracoes(val cadaMinS: Int? = null, val cadaMaxS: Int? = null, val somaMaxS: Int? = null) {
        val vazia: Boolean get() = cadaMinS == null && cadaMaxS == null && somaMaxS == null
    }

    data class Limite(
        val imagens: Int?,
        val videos: Int?,
        val audios: Int? = null,
        val duracaoDosVideos: Duracoes? = null,
        val duracaoDosAudios: Duracoes? = null,
        /** Resoluções que o modelo aceita ("1k", "2k", "4k"...), em minúsculas; null = a lista não diz. */
        val resolucoes: List<String>? = null,
    )

    /** Faixa já resolvida, em milissegundos (sem limite = 0 / [Long.MAX_VALUE]). */
    data class Faixa(val cadaMinMs: Long = 0L, val cadaMaxMs: Long = Long.MAX_VALUE, val somaMaxMs: Long = Long.MAX_VALUE) {
        /** O que o MCP informou vale mais que esta faixa (a padrão), campo a campo. */
        fun com(d: Duracoes?): Faixa {
            if (d == null) return this
            val cadaMax = d.cadaMaxS?.let { it * 1000L }
            val soma = d.somaMaxS?.let { it * 1000L }
            return Faixa(
                cadaMinMs = d.cadaMinS?.let { it * 1000L } ?: cadaMinMs,
                // Só a soma informada ("45 s no total"): um sozinho pode ir até ela.
                cadaMaxMs = cadaMax ?: soma?.let { maxOf(cadaMaxMs, it) } ?: cadaMaxMs,
                // Só o máximo de cada um ("cada 2–45 s"): a soma não fica abaixo dele.
                somaMaxMs = soma ?: cadaMax?.let { maxOf(somaMaxMs, it) } ?: somaMaxMs,
            )
        }

        /** Com vários MCPs: a mais restrita de cada campo. */
        fun e(outra: Faixa) = Faixa(maxOf(cadaMinMs, outra.cadaMinMs), minOf(cadaMaxMs, outra.cadaMaxMs), minOf(somaMaxMs, outra.somaMaxMs))
    }

    /** Limite já resolvido para a seleção atual (sempre com número). */
    data class Efetivo(
        val imagens: Int,
        val videos: Int,
        val audios: Int = 0,
        val faixaDosVideos: Faixa = Faixa(),
        val faixaDosAudios: Faixa = Faixa(),
        /** Resoluções aceitas por todos os MCPs marcados; null = algum não diz. */
        val resolucoes: List<String>? = null,
    ) {
        val total: Int get() = imagens + videos + audios
    }

    @Volatile
    private var porMcp: Map<String, Map<String, Limite>> = emptyMap()

    /** Pedaço de JSON para acrescentar a um item da ponte (vazio se não sabe). */
    fun camposJson(
        imagens: Int?,
        videos: Int?,
        audios: Int? = null,
        duracaoDosVideos: Duracoes? = null,
        duracaoDosAudios: Duracoes? = null,
    ): String = buildString {
        if (imagens != null) append(",\"maxImagens\":").append(imagens.coerceIn(0, TETO))
        if (videos != null) append(",\"maxVideos\":").append(videos.coerceIn(0, TETO))
        if (audios != null) append(",\"maxAudios\":").append(audios.coerceIn(0, TETO))
        fun duracoes(prefixo: String, d: Duracoes?) {
            d?.cadaMinS?.let { append(",\"${prefixo}CadaMin\":").append(it) }
            d?.cadaMaxS?.let { append(",\"${prefixo}CadaMax\":").append(it) }
            d?.somaMaxS?.let { append(",\"${prefixo}SomaMax\":").append(it) }
        }
        duracoes("video", duracaoDosVideos)
        duracoes("audio", duracaoDosAudios)
    }

    fun camposJson(l: Limite?): String =
        if (l == null) "" else camposJson(l.imagens, l.videos, l.audios, l.duracaoDosVideos, l.duracaoDosAudios) + camposDeResolucao(l.resolucoes)

    /** `,"resolucoes":["1k","4k"]` (vazio se não sabe). */
    fun camposDeResolucao(resolucoes: List<String>?): String =
        if (resolucoes.isNullOrEmpty()) "" else
            ",\"resolucoes\":[" + resolucoes.joinToString(",") { "\"" + TextoJsonDoChat.escapar(it.trim().lowercase()) + "\"" } + "]"

    /** Lê os limites dos itens de uma lista da ponte de [mcp] (substitui o que havia desse MCP). */
    fun registrar(mcp: String, json: String) {
        if (!json.contains("\"ok\":true")) return
        val m = mcp.trim().lowercase()
        porMcp = porMcp + (m to ler(json))
    }

    fun conhecido(mcp: String): Boolean = porMcp.containsKey(mcp.trim().lowercase())

    fun ler(json: String): Map<String, Limite> {
        val inicios = Regex("""\{"id":"((?:[^"\\]|\\.)*)"""").findAll(json).toList()
        val saida = linkedMapOf<String, Limite>()
        inicios.forEachIndexed { i, m ->
            val fim = inicios.getOrNull(i + 1)?.range?.first ?: json.length
            val trecho = json.substring(m.range.first, fim)
            val limite = limiteDoTrecho(trecho)
            if (limite != null) saida[m.groupValues[1].replace("\\\"", "\"").lowercase()] = limite
        }
        return saida
    }

    /** Campos nossos (`maxImagens`, `videoCadaMin`...) num objeto da ponte; null se não há nenhum. */
    fun limiteDoTrecho(trecho: String): Limite? {
        fun n(chave: String) = Regex(""""$chave":(\d+)""").find(trecho)?.groupValues?.get(1)?.toIntOrNull()
        fun d(prefixo: String) = Duracoes(n("${prefixo}CadaMin"), n("${prefixo}CadaMax"), n("${prefixo}SomaMax")).takeUnless { it.vazia }
        val resolucoes = Regex(""""resolucoes":\[([^\]]*)\]""").find(trecho)?.groupValues?.get(1)
            ?.let { Regex(""""([^"]+)"""").findAll(it).map { m -> m.groupValues[1].trim().lowercase() }.toList() }
            ?.takeIf { it.isNotEmpty() }
        val l = Limite(n("maxImagens"), n("maxVideos"), n("maxAudios"), d("video"), d("audio"), resolucoes)
        return if (l == Limite(null, null)) null else l
    }

    fun limite(mcp: String, idDoModelo: String): Limite? =
        porMcp[mcp.trim().lowercase()]?.get(idDoModelo.trim().lowercase())

    /**
     * Limite para os [mcps] marcados com [modelo]: com vários, vale o menor de cada tipo.
     * [idNoMcp] traduz o modelo (família) para o id de cada MCP. [faixaPadrao] é a duração que o app
     * conhece de cada modelo (usada no que o MCP não informa). Áudio só conta onde [mandaAudio] (o app
     * sabe enviar áudio àquele MCP) e o MCP disse quantos aceita.
     */
    fun efetivo(
        mcps: List<String>,
        modelo: String,
        idNoMcp: (mcp: String, modelo: String) -> String,
        aceitaVideo: Boolean,
        faixaPadrao: (mcp: String, modelo: String) -> Faixa = { _, _ -> Faixa() },
        mandaAudio: (mcp: String) -> Boolean = { false },
    ): Efetivo {
        val lista = mcps.map { it.trim().lowercase() }.filter { it.isNotEmpty() }.distinct()
        if (lista.isEmpty()) return Efetivo(PADRAO_DE_IMAGENS, if (aceitaVideo) PADRAO_DE_VIDEOS else 0)
        val limites = lista.map { it to limite(it, idNoMcp(it, modelo)) }
        val imagens = limites.minOf { (it.second?.imagens ?: PADRAO_DE_IMAGENS).coerceIn(0, TETO) }
        val videos = if (!aceitaVideo) 0 else limites.minOf { (it.second?.videos ?: PADRAO_DE_VIDEOS).coerceIn(0, TETO) }
        val audios = limites.minOf { (mcp, l) -> if (mandaAudio(mcp)) (l?.audios ?: 0).coerceIn(0, TETO) else 0 }
        val faixas = limites.map { (mcp, l) ->
            val padrao = faixaPadrao(mcp, modelo)
            padrao.com(l?.duracaoDosVideos) to padrao.com(l?.duracaoDosAudios)
        }
        val listas = limites.map { it.second?.resolucoes }
        val resolucoes = if (listas.any { it == null }) null else listas.filterNotNull().reduce { a, b -> a.filter { it in b } }
        return Efetivo(
            imagens,
            videos,
            audios,
            resolucoes = resolucoes,
            faixaDosVideos = if (videos == 0) Faixa() else faixas.map { it.first }.reduce(Faixa::e),
            faixaDosAudios = if (audios == 0) Faixa() else faixas.map { it.second }.reduce(Faixa::e),
        )
    }

    /** Erro de duração dos vídeos/áudios de referência ([rotulo] "vídeo"/"áudio"); null se cabe. */
    fun erroDeDuracao(duracoesMs: List<Long>, faixa: Faixa, rotulo: String): String? {
        if (duracoesMs.isEmpty()) return null
        if (faixa.cadaMinMs > 0 && duracoesMs.any { it in 1 until faixa.cadaMinMs }) {
            return "Cada $rotulo de referência precisa ter pelo menos ${segundos(faixa.cadaMinMs)} s."
        }
        if (faixa.cadaMaxMs < faixa.somaMaxMs && duracoesMs.any { it > faixa.cadaMaxMs }) {
            return "Cada $rotulo de referência pode ter no máximo ${segundos(faixa.cadaMaxMs)} s."
        }
        val total = duracoesMs.sum()
        if (faixa.somaMaxMs != Long.MAX_VALUE && total > faixa.somaMaxMs) {
            val plural = if (rotulo == "áudio") "áudios" else "vídeos"
            return "Os $plural de referência somam ${segundos(total)} s; o limite deste modelo é ${segundos(faixa.somaMaxMs)} s."
        }
        if (faixa.cadaMaxMs != Long.MAX_VALUE && duracoesMs.any { it > faixa.cadaMaxMs }) {
            return "Cada $rotulo de referência pode ter no máximo ${segundos(faixa.cadaMaxMs)} s."
        }
        return null
    }

    /**
     * Uma linha para mostrar sob o modelo: "Aceita até 50 imagens · 10 vídeos (cada 2–45 s, soma ≤ 45 s) · 10 áudios".
     * [geradorDeVideo] diz se vale falar de vídeo/áudio.
     */
    fun resumo(l: Efetivo, geradorDeVideo: Boolean): String {
        val aceita = mutableListOf<String>()
        val sem = mutableListOf<String>()
        if (l.imagens > 0) aceita += if (l.imagens == 1) "1 imagem" else "${l.imagens} imagens" else sem += "imagem"
        if (geradorDeVideo) {
            if (l.videos > 0) aceita += (if (l.videos == 1) "1 vídeo" else "${l.videos} vídeos") + textoDaFaixa(l.faixaDosVideos) else sem += "vídeo"
            if (l.audios > 0) aceita += (if (l.audios == 1) "1 áudio" else "${l.audios} áudios") + textoDaFaixa(l.faixaDosAudios) else sem += "áudio"
        }
        if (aceita.isEmpty()) return "Este modelo não aceita referência"
        return "Aceita até " + aceita.joinToString(" · ") + if (sem.isEmpty()) "" else " · sem " + sem.joinToString(" nem ")
    }

    private fun textoDaFaixa(f: Faixa): String {
        val partes = mutableListOf<String>()
        val temMin = f.cadaMinMs > 0
        val temMax = f.cadaMaxMs != Long.MAX_VALUE && f.cadaMaxMs < f.somaMaxMs
        when {
            temMin && temMax -> partes += "cada ${segundos(f.cadaMinMs)}–${segundos(f.cadaMaxMs)} s"
            temMin -> partes += "cada ≥ ${segundos(f.cadaMinMs)} s"
            temMax -> partes += "cada ≤ ${segundos(f.cadaMaxMs)} s"
        }
        if (f.somaMaxMs != Long.MAX_VALUE) partes += "soma ≤ ${segundos(f.somaMaxMs)} s"
        else if (f.cadaMaxMs != Long.MAX_VALUE && !temMax) partes += "cada ≤ ${segundos(f.cadaMaxMs)} s"
        return if (partes.isEmpty()) "" else " (" + partes.joinToString(", ") + ")"
    }

    fun segundos(ms: Long): String {
        val s = ms / 1000.0
        return if (s == s.toLong().toDouble()) s.toLong().toString() else String.format(java.util.Locale.ROOT, "%.1f", s)
    }

    /** Aviso quando já há mais referências do que o modelo aceita (null se cabe). */
    fun excesso(limite: Efetivo, imagens: Int, videos: Int, audios: Int = 0): String? {
        val sobraImagem = imagens - limite.imagens
        val sobraVideo = videos - limite.videos
        val sobraAudio = audios - limite.audios
        return when {
            sobraImagem > 0 && limite.imagens == 0 -> "Este modelo não aceita imagem de referência: tire ${plural(imagens, "a imagem", "as $imagens imagens")}."
            sobraImagem > 0 -> "Este modelo aceita até ${limite.imagens} ${if (limite.imagens == 1) "imagem" else "imagens"}: tire ${plural(sobraImagem, "1", "$sobraImagem")}."
            sobraVideo > 0 && limite.videos == 0 -> "Este modelo não aceita vídeo de referência: tire ${plural(videos, "o vídeo", "os $videos vídeos")}."
            sobraVideo > 0 -> "Este modelo aceita até ${limite.videos} ${if (limite.videos == 1) "vídeo" else "vídeos"}: tire ${plural(sobraVideo, "1", "$sobraVideo")}."
            sobraAudio > 0 && limite.audios == 0 -> "Este modelo não aceita áudio de referência: tire ${plural(audios, "o áudio", "os $audios áudios")}."
            sobraAudio > 0 -> "Este modelo aceita até ${limite.audios} ${if (limite.audios == 1) "áudio" else "áudios"}: tire ${plural(sobraAudio, "1", "$sobraAudio")}."
            else -> null
        }
    }

    private fun plural(n: Int, um: String, varios: String) = if (n == 1) um else varios

    // ---------- leitura das listas de cada MCP ----------

    /**
     * Higgsfield: a descrição de `medias` diz "image_references — ... (array, max 14)".
     * Sem `image_references` mas com `start_image`, o app manda 1 imagem (quadro inicial).
     */
    fun doHiggsfield(objetoDoModelo: String): Limite {
        val texto = objetoDoModelo.replace("\\\"", "\"")
        fun maximo(papel: String): Int? =
            Regex("""$papel\b[^|"]*?\(array, max (\d+)\)""").find(texto)?.groupValues?.get(1)?.toIntOrNull()
        val temImagens = Regex("""\bimage_references\b""").containsMatchIn(texto)
        val imagens = when {
            temImagens -> maximo("image_references")
            Regex("""\bstart_image\b""").containsMatchIn(texto) -> 1
            else -> null
        }
        val videos = if (Regex("""\bvideo_references\b""").containsMatchIn(texto)) maximo("video_references") else null
        val audios = if (Regex("""\baudio_references\b""").containsMatchIn(texto)) maximo("audio_references") ?: 1 else null
        val resolucoes = Regex(""""name"\s*:\s*"resolution"[^}]*?"options"\s*:\s*\[([^\]]*)\]""").find(texto)?.groupValues?.get(1)
            ?.let { Regex(""""([^"]+)"""").findAll(it).map { m -> m.groupValues[1].trim().lowercase() }.toList() }
            ?.takeIf { it.isNotEmpty() }
        // Só frases que falam de referência: a descrição também fala da duração do vídeo gerado.
        return Limite(
            imagens, videos, audios,
            duracoesNoTexto(texto, "video", exigir = "referenc"),
            duracoesNoTexto(texto, "audio", exigir = "referenc"),
            resolucoes,
        )
    }

    /**
     * Durações escritas em texto livre (documentação do Sjinn, descrições do Higgsfield):
     * "Each video must be 2–45 seconds long, and combined reference video duration must not exceed 45 seconds",
     * "each video must be at least 2 seconds", "Combined reference-audio duration must not exceed 15 seconds".
     * Com [tipo] ("video"/"audio") só vale a frase que fala dele; null = nada dito.
     */
    fun duracoesNoTexto(texto: String, tipo: String? = null, exigir: String? = null): Duracoes? {
        val t = texto.replace('\u00a0', ' ').replace('\u2013', '-').replace('\u2014', '-')
        val frases = t.split(Regex("""(?<=[.;)])\s+|\n""")).filter { f ->
            tipo == null || Regex("""\b$tipo""", RegexOption.IGNORE_CASE).containsMatchIn(f) ||
                // "each must be 3–30 seconds" sem dizer o tipo, logo depois de falar dele
                !Regex("""\b(video|audio|clip)""", RegexOption.IGNORE_CASE).containsMatchIn(f)
        }.filter { Regex("""seconds?|\d\s*s\b""", RegexOption.IGNORE_CASE).containsMatchIn(it) }
            .filter { exigir == null || it.contains(exigir, ignoreCase = true) }
        if (frases.isEmpty()) return null
        val i = RegexOption.IGNORE_CASE
        var cadaMin: Int? = null
        var cadaMax: Int? = null
        var soma: Int? = null
        for (f in frases) {
            Regex("""\beach\b[^.;]*?(?:must be|between|from)\s*(\d+)\s*(?:-|to|and)\s*(\d+)\s*s""", i).find(f)?.let {
                cadaMin = it.groupValues[1].toInt(); cadaMax = it.groupValues[2].toInt()
            }
            Regex("""\beach\b[^.;]*?at least\s*(\d+)\s*s""", i).find(f)?.let { cadaMin = it.groupValues[1].toInt() }
            Regex("""\beach\b[^.;]*?(?:at most|no more than|up to|not exceed)\s*(\d+)\s*s""", i).find(f)?.let { cadaMax = it.groupValues[1].toInt() }
            Regex("""\b(?:combined|total|sum)\b[^.;]*?(?:must not exceed|cannot exceed|can't exceed|not exceed|must be at most|at most|up to|no more than|<=|≤)\s*(\d+)\s*s""", i)
                .find(f)?.let { soma = it.groupValues[1].toInt() }
            // "Up to 10 videos, 45 seconds in total"
            Regex("""(\d+)\s*(?:seconds?|s)\s+(?:in total|total|combined)""", i).find(f)?.let { soma = it.groupValues[1].toInt() }
        }
        return Duracoes(cadaMin, cadaMax, soma).takeUnless { it.vazia }
    }

    /** Magnific (vídeo): `references[]` com `- type: image` / `allowed: true` / `limit: N`. */
    fun doMagnific(blocoDoModelo: String, tipo: String): Int? =
        Regex("""- type: $tipo\n(?:\s+assetType: \w+\n)?\s+allowed: true\n\s+limit: (\d+)""")
            .find(blocoDoModelo)?.groupValues?.get(1)?.toIntOrNull()

    /** Magnific (imagem): `images_generate` aceita no máximo 12 referências ao todo. */
    const val MAXIMO_DO_MAGNIFIC_IMAGEM = 12
}
