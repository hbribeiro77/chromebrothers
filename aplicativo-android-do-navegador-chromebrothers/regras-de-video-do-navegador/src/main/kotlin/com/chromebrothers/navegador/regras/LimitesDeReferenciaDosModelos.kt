package com.chromebrothers.navegador.regras

/**
 * Quantas imagens / vídeos de referência cada modelo aceita, lido das listas de modelos dos MCPs
 * (campos `maxImagens` / `maxVideos` dos itens da ponte). Sem informação vale o padrão antigo.
 */
object LimitesDeReferenciaDosModelos {
    const val PADRAO_DE_IMAGENS = 4
    const val PADRAO_DE_VIDEOS = 3

    /** Teto do app, para não travar a tela nem o envio com centenas de arquivos. */
    const val TETO = 50

    data class Limite(val imagens: Int?, val videos: Int?)

    /** Limite já resolvido para a seleção atual (sempre com número). */
    data class Efetivo(val imagens: Int, val videos: Int) {
        val total: Int get() = imagens + videos
    }

    @Volatile
    private var porMcp: Map<String, Map<String, Limite>> = emptyMap()

    /** Pedaço de JSON para acrescentar a um item da ponte (vazio se não sabe). */
    fun camposJson(imagens: Int?, videos: Int?): String = buildString {
        if (imagens != null) append(",\"maxImagens\":").append(imagens.coerceIn(0, TETO))
        if (videos != null) append(",\"maxVideos\":").append(videos.coerceIn(0, TETO))
    }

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
            val imagens = Regex(""""maxImagens":(\d+)""").find(trecho)?.groupValues?.get(1)?.toIntOrNull()
            val videos = Regex(""""maxVideos":(\d+)""").find(trecho)?.groupValues?.get(1)?.toIntOrNull()
            if (imagens != null || videos != null) {
                saida[m.groupValues[1].replace("\\\"", "\"").lowercase()] = Limite(imagens, videos)
            }
        }
        return saida
    }

    fun limite(mcp: String, idDoModelo: String): Limite? =
        porMcp[mcp.trim().lowercase()]?.get(idDoModelo.trim().lowercase())

    /**
     * Limite para os [mcps] marcados com [modelo]: com vários, vale o menor de cada tipo.
     * [idNoMcp] traduz o modelo (família) para o id de cada MCP.
     */
    fun efetivo(
        mcps: List<String>,
        modelo: String,
        idNoMcp: (mcp: String, modelo: String) -> String,
        aceitaVideo: Boolean,
    ): Efetivo {
        val lista = mcps.map { it.trim().lowercase() }.filter { it.isNotEmpty() }.distinct()
        if (lista.isEmpty()) return Efetivo(PADRAO_DE_IMAGENS, if (aceitaVideo) PADRAO_DE_VIDEOS else 0)
        val limites = lista.map { limite(it, idNoMcp(it, modelo)) }
        val imagens = limites.minOf { (it?.imagens ?: PADRAO_DE_IMAGENS).coerceIn(0, TETO) }
        val videos = if (!aceitaVideo) 0 else limites.minOf { (it?.videos ?: PADRAO_DE_VIDEOS).coerceIn(0, TETO) }
        return Efetivo(imagens, videos)
    }

    /** Aviso quando já há mais referências do que o modelo aceita (null se cabe). */
    fun excesso(limite: Efetivo, imagens: Int, videos: Int): String? {
        val sobraImagem = imagens - limite.imagens
        val sobraVideo = videos - limite.videos
        return when {
            sobraImagem > 0 && limite.imagens == 0 -> "Este modelo não aceita imagem de referência: tire ${plural(imagens, "a imagem", "as $imagens imagens")}."
            sobraImagem > 0 -> "Este modelo aceita até ${limite.imagens} ${if (limite.imagens == 1) "imagem" else "imagens"}: tire ${plural(sobraImagem, "1", "$sobraImagem")}."
            sobraVideo > 0 && limite.videos == 0 -> "Este modelo não aceita vídeo de referência: tire ${plural(videos, "o vídeo", "os $videos vídeos")}."
            sobraVideo > 0 -> "Este modelo aceita até ${limite.videos} ${if (limite.videos == 1) "vídeo" else "vídeos"}: tire ${plural(sobraVideo, "1", "$sobraVideo")}."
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
        return Limite(imagens, videos)
    }

    /** Magnific (vídeo): `references[]` com `- type: image` / `allowed: true` / `limit: N`. */
    fun doMagnific(blocoDoModelo: String, tipo: String): Int? =
        Regex("""- type: $tipo\n(?:\s+assetType: \w+\n)?\s+allowed: true\n\s+limit: (\d+)""")
            .find(blocoDoModelo)?.groupValues?.get(1)?.toIntOrNull()

    /** Magnific (imagem): `images_generate` aceita no máximo 12 referências ao todo. */
    const val MAXIMO_DO_MAGNIFIC_IMAGEM = 12
}
