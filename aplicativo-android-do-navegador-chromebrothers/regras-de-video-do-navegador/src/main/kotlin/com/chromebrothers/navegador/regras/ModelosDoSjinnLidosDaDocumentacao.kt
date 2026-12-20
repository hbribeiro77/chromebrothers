package com.chromebrothers.navegador.regras

/**
 * O Sjinn não tem API que liste modelos: a lista vem da documentação pública
 * ([URL_DO_INDICE]) e os campos de cada modelo vêm da página dele. Cada modelo tem nomes de
 * campo próprios (`image` × `image_urls` × `image_list`, `ratio` × `aspect_ratio`...) e
 * valores próprios (durações, resoluções), por isso o pedido é montado a partir do que a página diz.
 */
object ModelosDoSjinnLidosDaDocumentacao {
    const val URL_DO_INDICE = "https://sjinn.ai/docs/api/tool"
    const val URL_DO_SITE = "https://sjinn.ai"
    const val TIPO_VIDEO = "video"
    const val TIPO_IMAGEM = "imagem"

    data class Ferramenta(val nome: String, val toolType: String, val caminho: String, val tipo: String)

    data class Campo(
        val nome: String,
        val obrigatorio: Boolean = false,
        val valores: List<String> = emptyList(),
        val minimo: Int? = null,
        val maximo: Int? = null,
        /** Quantos itens um campo de lista aceita ("Up to 14 ..."); null se a página não diz. */
        val limite: Int? = null,
        /** Duração de cada vídeo/áudio e da soma, quando a página diz. */
        val duracoes: LimitesDeReferenciaDosModelos.Duracoes? = null,
        /** Campo misto (`media_urls`): "Images: up to 6 / Videos: up to 3 / Audio: up to 2". */
        val limitesPorTipo: Map<String, Int> = emptyMap(),
    )

    data class Modelo(val toolType: String, val nome: String, val campos: Map<String, Campo>) {
        val aceitaImagem: Boolean get() = CAMPOS_DE_IMAGEM.any { it in campos }
        val aceitaVideo: Boolean get() = CAMPOS_DE_VIDEO.any { it in campos }
        val aceitaAudio: Boolean get() = (limiteDeAudios ?: 1) > 0
        val maximoDeImagens: Int
            get() = limiteDeImagens ?: Int.MAX_VALUE

        private val campoDeAudio: Campo? get() = CAMPOS_DE_AUDIO.firstOrNull { it in campos }?.let { campos.getValue(it) }
        private val campoDeVideo: Campo? get() = listOf("video_urls", "reference_video_urls").firstOrNull { it in campos }?.let { campos.getValue(it) }

        /** Imagens que o modelo aceita (null se a página não diz). */
        val limiteDeImagens: Int?
            get() {
                val lista = listOf("image_urls", "reference_image_urls", "image_list").firstOrNull { it in campos }
                return when {
                    lista != null -> campos.getValue(lista).limite
                    "media_urls" in campos -> campos.getValue("media_urls").let { it.limitesPorTipo[TIPO_IMAGEM] ?: it.limite }
                    "image" in campos -> if (CAMPOS_DE_IMAGEM_FINAL.any { it in campos }) 2 else 1
                    else -> 0
                }
            }

        /** Vídeos que o modelo aceita (null se a página não diz). */
        val limiteDeVideos: Int?
            get() = when {
                campoDeVideo != null -> campoDeVideo?.limite
                "media_urls" in campos -> campos.getValue("media_urls").let { it.limitesPorTipo[TIPO_VIDEO] ?: it.limite }
                "video" in campos -> 1
                else -> 0
            }

        /** Áudios que o modelo aceita (0 = não aceita; null = aceita, mas a página não diz quantos). */
        val limiteDeAudios: Int?
            get() = when {
                campoDeAudio != null -> campoDeAudio?.limite
                "media_urls" in campos -> campos.getValue("media_urls").limitesPorTipo[TIPO_AUDIO] ?: 0
                else -> 0
            }

        val duracaoDosVideos: LimitesDeReferenciaDosModelos.Duracoes?
            get() = (campoDeVideo ?: campos["media_urls"])?.duracoes

        val duracaoDosAudios: LimitesDeReferenciaDosModelos.Duracoes?
            get() = campoDeAudio?.duracoes ?: campos["media_urls"]?.takeIf { (limiteDeAudios ?: 0) > 0 }?.duracoes

        val limites: LimitesDeReferenciaDosModelos.Limite
            get() = LimitesDeReferenciaDosModelos.Limite(
                limiteDeImagens, limiteDeVideos,
                // Aceita sem dizer quantos: 1 (o seguro).
                limiteDeAudios ?: 1,
                duracaoDosVideos, duracaoDosAudios,
                campos["resolution"]?.valores?.map { it.lowercase() }?.takeIf { it.isNotEmpty() },
            )
    }

    const val TIPO_AUDIO = "audio"

    private val CAMPOS_DE_IMAGEM = listOf("image_urls", "reference_image_urls", "image_list", "media_urls", "image")
    private val CAMPOS_DE_VIDEO = listOf("video_urls", "reference_video_urls", "media_urls", "video")
    private val CAMPOS_DE_AUDIO = listOf("audio_urls", "reference_audio_urls")
    private val CAMPOS_DE_IMAGEM_FINAL = listOf("end_image_url", "tail_image_url")
    private val CAMPOS_DE_PROPORCAO = listOf("aspect_ratio", "ratio", "image_size")

    /** Edição, extensão e upscale pedem um vídeo de origem: não geram do zero. */
    private val NAO_GERA = Regex("-(edit|extend|upscale)-")
    private val IDENTIFICADOR = Regex("[a-z][a-z0-9_]*")
    private val DOT = setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)

    // ---------- leitura das páginas ----------

    /** Ferramentas das seções "Video Generation" / "Image Generation" da página de índice. */
    fun ferramentas(htmlDoIndice: String, tipo: String): List<Ferramenta> {
        val html = semScripts(htmlDoIndice)
        val secoes = Regex("<h3[^>]*>(.*?)</h3>", DOT).findAll(html)
            .map { it.range.first to texto(it.groupValues[1]) }.toList()
        val item = Regex("""<li[^>]*>\s*<a[^>]*href="(/docs/api/tool/[^"]+)"[^>]*>(.*?)</a>[^<]*<code[^>]*>([a-z0-9.\-]+-api)</code>""", DOT)
        return item.findAll(html).mapNotNull { m ->
            val secao = secoes.lastOrNull { it.first < m.range.first }?.second.orEmpty().lowercase()
            val tipoDaSecao = when {
                "video generation" in secao -> TIPO_VIDEO
                "image generation" in secao -> TIPO_IMAGEM
                else -> return@mapNotNull null
            }
            val toolType = m.groupValues[3].trim()
            if (tipoDaSecao != tipo || NAO_GERA.containsMatchIn(toolType)) return@mapNotNull null
            Ferramenta(texto(m.groupValues[2]).trim(), toolType, m.groupValues[1], tipoDaSecao)
        }.distinctBy { it.toolType }.toList()
    }

    /** Campos da página de um modelo: aceita o formato com `<h4>` por campo e o de tabela. */
    fun campos(htmlDaPagina: String): Map<String, Campo> {
        val html = semScripts(htmlDaPagina)
        val saida = linkedMapOf<String, Campo>()
        val marcos = Regex("<(h[234])[^>]*>(.*?)</\\1>", DOT).findAll(html).toList()
        var secao = ""
        marcos.forEachIndexed { i, m ->
            val titulo = texto(m.groupValues[2]).trim()
            if (!m.groupValues[1].equals("h4", true)) { secao = titulo; return@forEachIndexed }
            if (!titulo.matches(IDENTIFICADOR)) return@forEachIndexed
            val fim = marcos.getOrNull(i + 1)?.range?.first ?: html.length
            val corpo = html.substring(m.range.last + 1, fim)
            val obrigatorio = (secao.contains("required", true) && !secao.contains("optional", true)) ||
                texto(corpo).contains("(required)", true)
            saida.putIfAbsent(titulo, campo(titulo, obrigatorio, corpo))
        }
        Regex("<table.*?</table>", DOT).findAll(html).forEach { tabela ->
            val cabecalho = Regex("<th[^>]*>(.*?)</th>", DOT).findAll(tabela.value)
                .map { texto(it.groupValues[1]).trim().lowercase() }.toList()
            if (cabecalho.firstOrNull() != "parameter") return@forEach
            val colunaObrigatorio = cabecalho.indexOf("required")
            Regex("<tr[^>]*>(.*?)</tr>", DOT).findAll(tabela.value).forEach linha@{ tr ->
                val celulas = Regex("<td[^>]*>(.*?)</td>", DOT).findAll(tr.groupValues[1]).map { it.groupValues[1] }.toList()
                val nome = celulas.firstOrNull()?.let { texto(it).trim() } ?: return@linha
                if (!nome.matches(IDENTIFICADOR)) return@linha
                val obrigatorio = colunaObrigatorio > 0 &&
                    celulas.getOrNull(colunaObrigatorio)?.let { texto(it).trim().equals("yes", true) } == true
                saida.putIfAbsent(nome, campo(nome, obrigatorio, celulas.drop(1).joinToString(" ")))
            }
        }
        return saida
    }

    private fun campo(nome: String, obrigatorio: Boolean, corpoHtml: String): Campo {
        val textoDoCorpo = texto(corpoHtml)
        val candidatos = (
            Regex("<code[^>]*>(.*?)</code>", DOT).findAll(corpoHtml).map { texto(it.groupValues[1]) } +
                Regex("\"([^\"]*)\"").findAll(textoDoCorpo).map { it.groupValues[1] }
            ).map { it.trim().trim('"').trim() }.filter { it.isNotEmpty() }.distinct().toList()
        return when {
            nome in CAMPOS_DE_PROPORCAO ->
                Campo(nome, obrigatorio, candidatos.filter { it.matches(Regex("\\d+:\\d+|auto|adaptive", RegexOption.IGNORE_CASE)) })
            nome == "resolution" ->
                Campo(nome, obrigatorio, candidatos.filter { it.matches(Regex("\\d+[pk]", RegexOption.IGNORE_CASE)) })
            nome == "duration" -> {
                val numeros = Regex("(?<![\\w.:])(\\d{1,3})(?![\\w.:])").findAll(textoDoCorpo)
                    .mapNotNull { it.groupValues[1].toIntOrNull() }.filter { it in 1..600 }.toList()
                val faixa = Regex("range|from|\\d\\s*[–—-]\\s*\\d", RegexOption.IGNORE_CASE).containsMatchIn(textoDoCorpo)
                when {
                    numeros.isEmpty() -> Campo(nome, obrigatorio)
                    faixa -> Campo(nome, obrigatorio, minimo = numeros.min(), maximo = numeros.max())
                    else -> Campo(nome, obrigatorio, numeros.distinct().sorted().map { it.toString() })
                }
            }
            nome.endsWith("_urls") || nome.endsWith("_list") -> {
                val limite = Regex("(?:up to|max(?:imum)?(?: of)?)\\s+(\\d+)", RegexOption.IGNORE_CASE)
                    .find(textoDoCorpo)?.groupValues?.get(1)?.toIntOrNull()
                val tipoDoCampo = when {
                    "audio" in nome -> "audio"
                    "video" in nome || nome == "media_urls" -> "video"
                    else -> null
                }
                val porTipo = if (nome != "media_urls") emptyMap() else {
                    Regex("""\b(images?|videos?|audios?|audio clips?)\s*:\s*up to\s+(\d+)""", RegexOption.IGNORE_CASE)
                        .findAll(textoDoCorpo).associate { m ->
                            val t = m.groupValues[1].lowercase()
                            val chave = when {
                                t.startsWith("image") -> TIPO_IMAGEM
                                t.startsWith("video") -> TIPO_VIDEO
                                else -> TIPO_AUDIO
                            }
                            chave to m.groupValues[2].toInt()
                        }
                }
                val duracoes = tipoDoCampo?.let { LimitesDeReferenciaDosModelos.duracoesNoTexto(textoDoCorpo, it) }
                Campo(nome, obrigatorio, limite = limite, duracoes = duracoes, limitesPorTipo = porTipo)
            }
            else -> Campo(nome, obrigatorio)
        }
    }

    private fun semScripts(html: String): String =
        html.replace(Regex("<script.*?</script>", DOT), "").replace(Regex("<style.*?</style>", DOT), "")

    private fun texto(html: String): String =
        html.replace(Regex("<[^>]+>"), " ")
            .replace("&quot;", "\"").replace("&#x27;", "'").replace("&#39;", "'")
            .replace("&lt;", "<").replace("&gt;", ">").replace("&nbsp;", " ").replace("&amp;", "&")

    // ---------- montagem do pedido ----------

    /** Erro antes de enviar qualquer arquivo (sem gastar crédito); null se o modelo aceita. */
    fun validar(modelo: Modelo, imagens: Int, videos: Int, audios: Int = 0): String? {
        val c = modelo.campos
        if (imagens == 0 && (c["image"]?.obrigatorio == true || c["image_urls"]?.obrigatorio == true || c["image_list"]?.obrigatorio == true)) {
            return "O modelo ${modelo.nome} precisa de uma imagem de referência."
        }
        if (imagens > 0 && !modelo.aceitaImagem) return "O modelo ${modelo.nome} não aceita imagem de referência."
        if (imagens > modelo.maximoDeImagens) {
            return when {
                "image" in c && modelo.maximoDeImagens == 1 -> "O modelo ${modelo.nome} aceita só 1 imagem (o quadro inicial)."
                "image" in c -> "O modelo ${modelo.nome} aceita só ${modelo.maximoDeImagens} imagens (quadro inicial e final)."
                else -> "O modelo ${modelo.nome} aceita só ${modelo.maximoDeImagens} imagens."
            }
        }
        modelo.limiteDeVideos?.let { if (videos > it && it > 0) return "O modelo ${modelo.nome} aceita só $it vídeos de referência." }
        if (videos > 0 && !modelo.aceitaVideo) return "O modelo ${modelo.nome} não aceita vídeo de referência."
        if (videos > 1 && "video" in c && "video_urls" !in c && "reference_video_urls" !in c && "media_urls" !in c) {
            return "O modelo ${modelo.nome} aceita só 1 vídeo de referência."
        }
        if (audios > 0 && !modelo.aceitaAudio) return "O modelo ${modelo.nome} não aceita áudio de referência."
        modelo.limiteDeAudios?.let { if (audios > it) return "O modelo ${modelo.nome} aceita só $it ${if (it == 1) "áudio" else "áudios"} de referência." }
        return null
    }

    /** `input` do `create_tool_task` com os nomes e valores que a página do modelo aceita. */
    fun montar(
        modelo: Modelo,
        prompt: String,
        proporcao: String,
        resolucao: String,
        duracao: Int,
        imagens: List<String>,
        videos: List<String>,
        audios: List<String> = emptyList(),
    ): Map<String, Any> {
        val c = modelo.campos
        val saida = linkedMapOf<String, Any>()
        if ("prompt" in c || prompt.isNotBlank()) saida["prompt"] = prompt
        when {
            imagens.isEmpty() -> Unit
            "image_urls" in c -> saida["image_urls"] = imagens
            "reference_image_urls" in c -> saida["reference_image_urls"] = imagens
            "image_list" in c -> saida["image_list"] = imagens
            "image" in c -> {
                saida["image"] = imagens[0]
                val final = CAMPOS_DE_IMAGEM_FINAL.firstOrNull { it in c }
                if (final != null && imagens.size > 1) saida[final] = imagens[1]
            }
        }
        when {
            videos.isEmpty() -> Unit
            "video_urls" in c -> saida["video_urls"] = videos
            "reference_video_urls" in c -> saida["reference_video_urls"] = videos
            "video" in c && "media_urls" !in c -> saida["video"] = videos[0]
        }
        CAMPOS_DE_AUDIO.firstOrNull { it in c }?.let { if (audios.isNotEmpty()) saida[it] = audios }
        if ("media_urls" in c && listOf("image_urls", "reference_image_urls", "image_list", "image").none { it in c }) {
            val midias = imagens + videos + (if (CAMPOS_DE_AUDIO.none { it in c }) audios else emptyList())
            if (midias.isNotEmpty()) saida["media_urls"] = midias
        }
        CAMPOS_DE_PROPORCAO.firstOrNull { it in c }?.let { nome ->
            escolherProporcao(c.getValue(nome).valores, proporcao)?.let { saida[nome] = it }
        }
        c["resolution"]?.let { campo -> escolherResolucao(campo.valores, resolucao)?.let { saida["resolution"] = it } }
        c["duration"]?.let { saida["duration"] = escolherDuracao(it, duracao) }
        return saida
    }

    /** Fora da lista do modelo: "adaptive" vira "auto" (e vice-versa); senão fica o padrão do modelo. */
    fun escolherProporcao(valores: List<String>, pedida: String): String? {
        val p = pedida.trim()
        if (p.isEmpty()) return null
        if (valores.isEmpty()) return p
        valores.firstOrNull { it.equals(p, true) }?.let { return it }
        if (p.equals("adaptive", true) || p.equals("auto", true)) {
            return valores.firstOrNull { it.equals("auto", true) || it.equals("adaptive", true) }
        }
        return null
    }

    /** Escrita do modelo ("480P" × "480p"); fora da lista, a mais próxima. */
    fun escolherResolucao(valores: List<String>, pedida: String): String? {
        val p = pedida.trim()
        if (p.isEmpty()) return valores.firstOrNull()
        if (valores.isEmpty()) return p
        valores.firstOrNull { it.equals(p, true) }?.let { return it }
        val numero = p.filter(Char::isDigit).toIntOrNull() ?: return null
        val pedidaEmK = p.endsWith("k", true)
        val comparaveis = valores.filter { it.endsWith("k", true) == pedidaEmK }
        return comparaveis.minByOrNull { kotlin.math.abs((it.filter(Char::isDigit).toIntOrNull() ?: 0) - numero) }
    }

    fun escolherDuracao(campo: Campo, pedida: Int): Int {
        if (campo.minimo != null && campo.maximo != null) return pedida.coerceIn(campo.minimo, campo.maximo)
        val opcoes = campo.valores.mapNotNull { it.toIntOrNull() }
        return opcoes.minByOrNull { kotlin.math.abs(it - pedida) } ?: pedida
    }

    // ---------- catálogo guardado (JSON da ponte) ----------

    /** Lista para o seletor: os modelos fixos do app primeiro, depois os novos lidos da documentação. */
    fun jsonParaPonte(
        fixos: List<Pair<String, String>>,
        novos: List<Modelo>,
        limitesDosFixos: Map<String, LimitesDeReferenciaDosModelos.Limite> = emptyMap(),
    ): String {
        val itens = fixos.map { (id, nome) ->
            val l = limitesDosFixos[id]
            """{"id":"${escapar(id)}","nome":"${escapar(nome)}"""" + LimitesDeReferenciaDosModelos.camposJson(l) + "}"
        } + novos.map { m ->
            """{"id":"${escapar(m.toolType)}","nome":"${escapar(m.nome)}","esquema":"${escapar(codificar(m.campos))}"""" +
                LimitesDeReferenciaDosModelos.camposJson(m.limites) + "}"
        }
        return """{"ok":true,"itens":[${itens.joinToString(",")}]}"""
    }

    @Volatile
    private var porId: Map<String, Modelo> = emptyMap()

    /** Guarda em memória os modelos lidos da documentação que estão em [json] (lista da ponte). */
    fun registrar(json: String) {
        val lidos = lerDoJson(json)
        if (lidos.isNotEmpty()) porId = porId + lidos.associateBy { it.toolType }
    }

    fun modelo(id: String): Modelo? = porId[id.trim()]

    fun lerDoJson(json: String): List<Modelo> {
        val s = "\"((?:[^\"\\\\]|\\\\.)*)\""
        return Regex("""\{"id":$s,"nome":$s,"esquema":$s[,}]""").findAll(json).map { m ->
            Modelo(desescapar(m.groupValues[1]), desescapar(m.groupValues[2]), decodificar(desescapar(m.groupValues[3])))
        }.toList()
    }

    /** `nome/obrigatorio/valores separados por espaço/minimo/maximo`, campos separados por `;`. */
    fun codificar(campos: Map<String, Campo>): String = campos.values.joinToString(";") { c ->
        val valores = c.valores.filter { v -> v.none { it in "/; " } }.joinToString(" ")
        val d = c.duracoes
        val t = c.limitesPorTipo
        "${c.nome}/${if (c.obrigatorio) 1 else 0}/$valores/${c.minimo ?: ""}/${c.maximo ?: ""}/${c.limite ?: ""}" +
            "/${d?.cadaMinS ?: ""}/${d?.cadaMaxS ?: ""}/${d?.somaMaxS ?: ""}" +
            "/${t[TIPO_IMAGEM] ?: ""}/${t[TIPO_VIDEO] ?: ""}/${t[TIPO_AUDIO] ?: ""}"
    }

    fun decodificar(texto: String): Map<String, Campo> =
        texto.split(';').mapNotNull { parte ->
            val p = parte.split('/')
            if (p.size < 5 || !p[0].matches(IDENTIFICADOR)) return@mapNotNull null
            fun n(i: Int) = p.getOrNull(i)?.toIntOrNull()
            val duracoes = LimitesDeReferenciaDosModelos.Duracoes(n(6), n(7), n(8)).takeUnless { it.vazia }
            val porTipo = listOf(TIPO_IMAGEM to n(9), TIPO_VIDEO to n(10), TIPO_AUDIO to n(11))
                .mapNotNull { (k, v) -> v?.let { k to it } }.toMap()
            Campo(p[0], p[1] == "1", p[2].split(' ').filter { it.isNotEmpty() }, n(3), n(4), n(5), duracoes, porTipo)
        }.associateBy { it.nome }

    private fun escapar(s: String): String = buildString {
        s.forEach { ch ->
            when {
                ch == '"' -> append("\\\"")
                ch == '\\' -> append("\\\\")
                ch < ' ' -> append(' ')
                else -> append(ch)
            }
        }
    }

    private fun desescapar(s: String): String = s.replace("\\\"", "\"").replace("\\\\", "\\")
}
