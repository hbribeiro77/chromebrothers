package com.chromebrothers.navegador

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import com.chromebrothers.navegador.regras.AjusteDoPedidoAoModeloDoMagnific
import com.chromebrothers.navegador.regras.CardDoPedidoDeVideoViaMcp
import com.chromebrothers.navegador.regras.ElementosDeGeracaoNoPrompt
import com.chromebrothers.navegador.regras.LimitesDeReferenciaDosModelos
import com.chromebrothers.navegador.regras.ModelosDoSjinnLidosDaDocumentacao
import com.chromebrothers.navegador.regras.CatalogoDeModelosDeVideoDoSjinnNaColecao
import com.chromebrothers.navegador.regras.CatalogoDeModelosDeImagemDoSjinnNaColecao
import com.chromebrothers.navegador.regras.ValidadeDosCatalogosDeModelosDosMcps
import com.chromebrothers.navegador.regras.CatalogoDeModelosDoMagnific
import com.chromebrothers.navegador.regras.CatalogoDeModelosDeVideoDoTopviewNaColecao
import com.chromebrothers.navegador.regras.CatalogoDeModelosDeVideoDoVivixNaColecao
import com.chromebrothers.navegador.regras.FilaDosCardsDosPedidosDeVideoViaMcpComEstadoPorCard as Fila
import com.chromebrothers.navegador.regras.EquivalenciaDeModelosDeImagemEntreMcps
import com.chromebrothers.navegador.regras.EquivalenciaDeModelosDeVideoEntreMcps
import com.chromebrothers.navegador.regras.ImagemGeradaNaColecao
import com.chromebrothers.navegador.regras.GeracaoDeImagemEVideoPeloHiggsfieldNoChat
import com.chromebrothers.navegador.regras.GeracaoDeVideoPeloTopviewNoChat
import com.chromebrothers.navegador.regras.ListagemDeModelosDoHiggsfieldNoChat
import com.chromebrothers.navegador.regras.PedidoDeGeracaoDeImagemViaMcpNaColecao
import com.chromebrothers.navegador.regras.PedidoDeGeracaoDeVideoViaMcpNaColecao
import com.chromebrothers.navegador.regras.ReceitaDeGeracaoMcp
import com.chromebrothers.navegador.regras.ReferenciaDeVideoNaGeracaoMcp
import com.chromebrothers.navegador.regras.StoryboardNaGeracaoDeImagem
import com.chromebrothers.navegador.regras.AngulosNaGeracaoDeImagem
import com.chromebrothers.navegador.regras.RespostaJsonDaPonteDeGeracaoDeVideoMcp
import com.chromebrothers.navegador.regras.RespostaJsonDaPonteDeGeracaoMcp
import com.chromebrothers.navegador.regras.ResultadoDoPedidoDeGeracaoDeImagemViaMcp
import com.chromebrothers.navegador.regras.ResultadoDoPedidoDeGeracaoDeVideoViaMcp
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * Fachada usada pela ponte JS da coleção: lista MCPs/modelos, guarda até 4 imagens de referência
 * e gera N imagens em background, devolvendo ids da biblioteca + preview JPEG pequeno.
 */
class ServicoDeGeracaoDeImagemViaMcpParaAColecaoDoChromebrothers(
    private val cliente: ClienteMcpDoHiggsfieldParaGeracaoNoChatDoChromebrothers,
    private val sessao: SessaoDaContaHiggsfieldNoAparelho,
    private val gravacao: GravacaoDaMidiaGeradaPeloHiggsfieldNaBibliotecaDoChromebrothers,
    private val clienteSjinn: ClienteApiDoSjinnParaGeracaoDeImagemNoChromebrothers,
    private val sessaoSjinn: SessaoDaContaSjinnNoAparelho,
    private val clienteTopview: ClienteMcpDoTopviewParaGeracaoNoChromebrothers,
    private val sessaoTopview: SessaoDaContaTopviewNoAparelho,
    private val cardsDeVideo: CardsDosPedidosDeVideoViaMcpGuardadosNoAparelho,
    private val cardsDeImagem: CardsDosPedidosDeVideoViaMcpGuardadosNoAparelho,
    private val catalogos: CatalogosDeModelosDosMcpsGuardadosNoAparelho,
    private val clienteMagnific: ClienteMcpDoMagnificParaGeracaoNoChromebrothers,
    private val sessaoMagnific: SessaoDaContaMagnificNoAparelho,
    private val receitas: ReceitasDeGeracaoMcpGuardadasNoAparelho,
    private val clienteVivix: ClienteApiDoVivixParaGeracaoDeVideoNoChromebrothers,
    private val sessaoVivix: SessaoDaContaVivixNoAparelho,
    /** Miniaturas JPEG dos cards de imagem prontos (o card volta com prévia ao reabrir o gerador). */
    private val pastaDasMiniaturasDosCards: File,
    /** `content://` ainda existe? (card cuja mídia foi movida para a Galeria). */
    private val existeConteudo: (String) -> Boolean = { true },
    /** Rascunho dos geradores (referências e formulário): sobrevive a fechar o app. null = só em memória. */
    private val pastaDosRascunhos: File? = null,
) {
    /**
     * Imagem: [bytes] é a própria imagem. Vídeo: [bytes] é um quadro JPEG (prévia/metadados)
     * e o vídeo fica em [video] (cópia em cache, apagada ao limpar). Áudio: igual ao vídeo, com [mime]
     * `audio/...`, o arquivo em [video] e um ícone em [bytes].
     */
    private class Referencia(
        val bytes: ByteArray,
        val nome: String,
        val mime: String,
        val video: File? = null,
        val duracaoMs: Long = 0L,
        /** false quando [video] é a cópia permanente da receita ("Usar de novo"): limpar o slot não apaga. */
        val apagarAoLimpar: Boolean = true,
        /** Papel dado no plano do Estúdio (vira instrução no prompt); null = referência comum. */
        val papel: com.chromebrothers.navegador.regras.PapelDaReferencia? = null,
    ) {
        val ehAudio: Boolean get() = video != null && mime.startsWith("audio/")
        val ehVideo: Boolean get() = video != null && !ehAudio
        val ehImagem: Boolean get() = video == null
    }

    private fun apagarArquivoDoSlot(ref: Referencia) {
        if (ref.apagarAoLimpar) ref.video?.let { runCatching { it.delete() } }
    }

    private val trava = Any()

    /**
     * Uma lista de referências por gerador ("imagem" / "video"): antes era uma só, e o que entrava num
     * gerador aparecia no outro (ou voltava escondido ao reabrir).
     */
    private val referenciasPorTipo = mapOf(
        ReceitaDeGeracaoMcp.TIPO_IMAGEM to mutableListOf<Referencia>(),
        ReceitaDeGeracaoMcp.TIPO_VIDEO to mutableListOf<Referencia>(),
        // Imagens do elemento aberto na tela "Elementos de geração".
        ElementosDeGeracaoNoPrompt.TIPO_ELEMENTO to mutableListOf<Referencia>(),
    )

    // ---------- Rascunho dos geradores (sobrevive a fechar o app) ----------

    private val gravacaoDosRascunhos = java.util.concurrent.Executors.newSingleThreadExecutor()
    private val assinaturaGravada = mutableMapOf<String, List<Int>>()

    private fun pastaDosSlots(tipo: String): File? = pastaDosRascunhos?.let { File(it, "slots-$tipo") }

    /** A lista do [tipo] mudou desde a última gravação? Então grava (fora da thread). Chamar com [trava]. */
    private fun agendarGravacaoDosSlotsLocked(tipo: String) {
        val pasta = pastaDosSlots(tipo) ?: return
        val lista = referencias(tipo).toList()
        val assinatura = lista.map { System.identityHashCode(it) }
        if (assinaturaGravada[tipo] == assinatura) return
        assinaturaGravada[tipo] = assinatura
        gravacaoDosRascunhos.execute {
            runCatching {
                pasta.mkdirs()
                pasta.listFiles()?.forEach { it.delete() }
                val itens = org.json.JSONArray()
                lista.forEachIndexed { i, ref ->
                    val nomeDoArquivo = "ref-$i.bin"
                    File(pasta, nomeDoArquivo).writeBytes(ref.bytes)
                    val o = org.json.JSONObject()
                        .put("arquivo", nomeDoArquivo)
                        .put("nome", ref.nome)
                        .put("mime", ref.mime)
                        .put("apagarAoLimpar", ref.apagarAoLimpar)
                    ref.video?.let { o.put("video", it.absolutePath).put("duracaoMs", ref.duracaoMs) }
                    ref.papel?.let { o.put("papel", it.id) }
                    itens.put(o)
                }
                val tmp = File(pasta, "manifesto.json.tmp")
                tmp.writeText(org.json.JSONObject().put("itens", itens).toString())
                tmp.renameTo(File(pasta, "manifesto.json"))
            }
        }
    }

    /**
     * Ao abrir o app: as referências que estavam nos geradores voltam. Vídeo que sumiu do aparelho fica de fora.
     * Devolve os vídeos que continuam em uso (para limpar os órfãos da pasta de vídeos de referência).
     */
    fun restaurarRascunhos(): Set<String> {
        val emUso = mutableSetOf<String>()
        referenciasPorTipo.keys.forEach { tipo ->
            val pasta = pastaDosSlots(tipo) ?: return@forEach
            val manifesto = File(pasta, "manifesto.json").takeIf { it.isFile } ?: return@forEach
            val itens = runCatching { org.json.JSONObject(manifesto.readText()).optJSONArray("itens") }.getOrNull() ?: return@forEach
            val refs = (0 until itens.length()).mapNotNull { i ->
                val o = itens.optJSONObject(i) ?: return@mapNotNull null
                val bytes = runCatching { File(pasta, File(o.optString("arquivo")).name).readBytes() }.getOrNull() ?: return@mapNotNull null
                val video = o.optString("video").takeIf { it.isNotBlank() }?.let { File(it) }
                if (video != null && !video.isFile) return@mapNotNull null
                video?.let { emUso += it.absolutePath }
                Referencia(
                    bytes, o.optString("nome"), o.optString("mime", "image/jpeg"), video, o.optLong("duracaoMs"),
                    apagarAoLimpar = o.optBoolean("apagarAoLimpar", true),
                    papel = com.chromebrothers.navegador.regras.PapelDaReferencia.de(o.optString("papel")),
                )
            }
            synchronized(trava) {
                val lista = referencias(tipo)
                if (lista.isEmpty()) {
                    lista += refs
                    assinaturaGravada[tipo] = lista.map { System.identityHashCode(it) }
                }
            }
        }
        return emUso
    }

    private fun arquivoDoFormulario(tipo: String): File? = pastaDosRascunhos?.let { File(it, "formulario-${File(tipo).name}.json") }

    /** Prompt e escolhas do formulário do gerador [tipo] (o HTML manda a cada mudança). */
    fun guardarFormulario(tipo: String, json: String) {
        val arquivo = arquivoDoFormulario(tipo) ?: return
        if (runCatching { org.json.JSONObject(json) }.isFailure) return
        gravacaoDosRascunhos.execute {
            runCatching {
                arquivo.parentFile?.mkdirs()
                val tmp = File(arquivo.parentFile, arquivo.name + ".tmp")
                tmp.writeText(json)
                tmp.renameTo(arquivo)
            }
        }
    }

    fun formularioGuardado(tipo: String): String =
        arquivoDoFormulario(tipo)?.takeIf { it.isFile }?.let { runCatching { it.readText() }.getOrNull() } ?: "{}"

    /** Personagens/cenários citados por `@nome` nos prompts (definido pela Activity). */
    @Volatile var elementos: ElementosDeGeracaoGuardadosNoAparelho? = null

    /** Storyboards 3×3 gerados (por receita). */
    @Volatile var storyboards: StoryboardsGuardadosNoAparelho? = null

    /** Lê um `content://` (card cuja imagem foi para a Galeria). */
    @Volatile var abrirConteudo: (String) -> java.io.InputStream? = { null }

    /** Últimos modelos usados (topo da lista de modelos dos geradores). Definido pela Activity. */
    @Volatile var modelosRecentes: ModelosUsadosRecentementeGuardadosNoAparelho? = null

    /** `{ok, ids}`: últimos modelos usados no gerador [tipo] com estes MCPs. */
    fun modelosRecentesJson(tipo: String, mcpsCsv: String): String {
        val mcps = mcpsCsv.split(',', ' ').map { it.trim().lowercase() }.filter { it.isNotEmpty() }
        val ids = org.json.JSONArray()
        modelosRecentes?.listar(tipo, mcps)?.forEach { ids.put(it) }
        return org.json.JSONObject().put("ok", true).put("ids", ids).toString()
    }

    /** Pedido aceito: o modelo dele vai para o topo dos recentes. */
    private fun lembrarModeloUsado(tipo: String, pedidoJson: String, resposta: String) {
        val repo = modelosRecentes ?: return
        runCatching {
            if (!org.json.JSONObject(resposta).optBoolean("ok")) return
            val o = org.json.JSONObject(pedidoJson)
            val a = o.optJSONArray("mcps")
            val mcps = if (a != null) (0 until a.length()).map { a.optString(it) } else listOf(o.optString("mcp"))
            repo.registrar(tipo, mcps, o.optString("modelo"))
        }
    }

    /** Elemento aberto na tela de edição (null = novo). */
    @Volatile private var idDoElementoEmEdicao: String? = null

    /** Tipo desconhecido cai no de imagem. Chamar com [trava]. */
    private fun referencias(tipo: String): MutableList<Referencia> =
        referenciasPorTipo[tipo.trim().lowercase()] ?: referenciasPorTipo.getValue(ReceitaDeGeracaoMcp.TIPO_IMAGEM)

    /** MCPs e modelo escolhidos agora no componente de vídeo (informados pelo HTML). */
    @Volatile private var mcpsDoVideoAtual: List<String> = emptyList()
    @Volatile private var modeloDoVideoAtual: String = ""

    @Volatile private var mcpsDaImagemAtual: List<String> = emptyList()
    @Volatile private var modeloDaImagemAtual: String = ""

    /** Guarda a seleção do componente de vídeo e diz se ela aceita vídeo de referência e quantas referências. */
    fun definirModeloDeVideoAtual(mcpsCsv: String, modelo: String): String {
        val mcps = mcpsCsv.split(',', ' ').map { it.trim().lowercase() }.filter { it.isNotEmpty() }.distinct()
        mcpsDoVideoAtual = mcps
        modeloDoVideoAtual = modelo.trim()
        garantirLimitesLidos(ReceitaDeGeracaoMcp.TIPO_VIDEO, mcps)
        val aceita = ReferenciaDeVideoNaGeracaoMcp.aceitaEmTodos(mcps, modelo)
        val limite = limiteAtual(ReceitaDeGeracaoMcp.TIPO_VIDEO)
        return jsonDoLimite(ReceitaDeGeracaoMcp.TIPO_VIDEO, limite).put("aceitaVideo", aceita).toString()
    }

    /** O componente de imagem avisa MCPs/modelo atuais; devolve quantas referências cabem. */
    fun definirModeloDeImagemAtual(mcpsCsv: String, modelo: String): String {
        val mcps = mcpsCsv.split(',', ' ').map { it.trim().lowercase() }.filter { it.isNotEmpty() }.distinct()
        mcpsDaImagemAtual = mcps
        modeloDaImagemAtual = modelo.trim()
        garantirLimitesLidos(ReceitaDeGeracaoMcp.TIPO_IMAGEM, mcps)
        return jsonDoLimite(ReceitaDeGeracaoMcp.TIPO_IMAGEM, limiteAtual(ReceitaDeGeracaoMcp.TIPO_IMAGEM)).toString()
    }

    private fun jsonDoLimite(tipo: String, limite: LimitesDeReferenciaDosModelos.Efetivo): org.json.JSONObject {
        val refs = synchronized(trava) { referencias(tipo).toList() }
        val ehVideo = tipo == ReceitaDeGeracaoMcp.TIPO_VIDEO
        val excesso = LimitesDeReferenciaDosModelos.excesso(
            limite, refs.count { it.ehImagem }, refs.count { it.ehVideo }, refs.count { it.ehAudio },
        ) ?: erroDeDuracao(refs, limite)
        fun ms(v: Long) = if (v == Long.MAX_VALUE) 0L else v
        return org.json.JSONObject().put("ok", true)
            .put("maxImagens", limite.imagens)
            .put("maxVideos", limite.videos)
            .put("maxAudios", limite.audios)
            .put("limite", limite.total)
            .put("videoCadaMinMs", limite.faixaDosVideos.cadaMinMs)
            .put("videoCadaMaxMs", ms(limite.faixaDosVideos.cadaMaxMs))
            .put("videoSomaMaxMs", ms(limite.faixaDosVideos.somaMaxMs))
            .put("audioCadaMinMs", limite.faixaDosAudios.cadaMinMs)
            .put("audioCadaMaxMs", ms(limite.faixaDosAudios.cadaMaxMs))
            .put("audioSomaMaxMs", ms(limite.faixaDosAudios.somaMaxMs))
            .put("resumo", if (tipo == ElementosDeGeracaoNoPrompt.TIPO_ELEMENTO) "" else LimitesDeReferenciaDosModelos.resumo(limite, ehVideo))
            .put("excesso", excesso ?: "")
            // Resoluções que todos os MCPs marcados aceitam neste modelo (ausente = algum não informa).
            .apply { limite.resolucoes?.let { put("resolucoes", org.json.JSONArray(it)) } }
    }

    /** Vídeos/áudios do slot fora da duração que o modelo aceita (null se cabem). */
    private fun erroDeDuracao(refs: List<Referencia>, limite: LimitesDeReferenciaDosModelos.Efetivo): String? =
        LimitesDeReferenciaDosModelos.erroDeDuracao(refs.filter { it.ehVideo }.map { it.duracaoMs }, limite.faixaDosVideos, "vídeo")
            ?: LimitesDeReferenciaDosModelos.erroDeDuracao(refs.filter { it.ehAudio }.map { it.duracaoMs }, limite.faixaDosAudios, "áudio")

    /** Chave do registro de limites: o mesmo MCP tem listas diferentes de imagem e de vídeo. */
    private fun chaveDoLimite(tipo: String, mcp: String) = "$tipo:${mcp.trim().lowercase()}"

    /** Lê (do guardado, ou da rede se nunca buscou) a lista de cada MCP marcado. Fora da thread principal. */
    private fun garantirLimitesLidos(tipo: String, mcps: List<String>) {
        mcps.filterNot { LimitesDeReferenciaDosModelos.conhecido(chaveDoLimite(tipo, it)) }.forEach { mcp ->
            runCatching {
                if (tipo == ReceitaDeGeracaoMcp.TIPO_VIDEO) listarModelosDeVideoDeUmMcp(mcp) else listarModelosJson(mcp)
            }
        }
    }

    /** Quantas imagens/vídeos o modelo escolhido agora no gerador [tipo] aceita. */
    fun limiteAtual(tipo: String): LimitesDeReferenciaDosModelos.Efetivo =
        if (tipo == ElementosDeGeracaoNoPrompt.TIPO_ELEMENTO) {
            LimitesDeReferenciaDosModelos.Efetivo(ElementosDeGeracaoNoPrompt.LIMITE_DE_IMAGENS, ElementosDeGeracaoNoPrompt.LIMITE_DE_VIDEOS)
        } else if (tipo == ReceitaDeGeracaoMcp.TIPO_VIDEO) {
            limiteDe(tipo, mcpsDoVideoAtual, modeloDoVideoAtual)
        } else {
            limiteDe(tipo, mcpsDaImagemAtual, modeloDaImagemAtual)
        }

    private fun limiteDe(tipo: String, mcps: List<String>, modelo: String): LimitesDeReferenciaDosModelos.Efetivo {
        val ehVideo = tipo == ReceitaDeGeracaoMcp.TIPO_VIDEO
        return LimitesDeReferenciaDosModelos.efetivo(
            mcps = mcps.map { chaveDoLimite(tipo, it) },
            modelo = modelo,
            idNoMcp = { chave, m ->
                val mcp = chave.substringAfter(':')
                if (ehVideo) modeloLocalParaMcp(m, mcp) else EquivalenciaDeModelosDeImagemEntreMcps.idParaMcp(m, mcp)
            },
            aceitaVideo = ehVideo && (mcps.isEmpty() || ReferenciaDeVideoNaGeracaoMcp.aceitaEmTodos(mcps, modelo)),
            faixaPadrao = { chave, m ->
                val mcp = chave.substringAfter(':')
                ReferenciaDeVideoNaGeracaoMcp.faixaPadrao(mcp, modeloLocalParaMcp(m, mcp))
            },
            mandaAudio = { chave -> ehVideo && chave.substringAfter(':') in MCPS_QUE_RECEBEM_AUDIO },
        )
    }

    /** Vagas que ainda cabem no gerador [tipo] (imagens, vídeos). */
    fun vagasDeReferencia(tipo: String): Pair<Int, Int> {
        val limite = limiteAtual(tipo)
        return synchronized(trava) {
            val refs = referencias(tipo)
            (limite.imagens - refs.count { it.ehImagem }).coerceAtLeast(0) to
                (limite.videos - refs.count { it.ehVideo }).coerceAtLeast(0)
        }
    }

    fun aceitaVideoNoModeloAtual(): Boolean =
        ReferenciaDeVideoNaGeracaoMcp.aceitaEmTodos(mcpsDoVideoAtual, modeloDoVideoAtual)

    /**
     * Acrescenta um vídeo de referência (já copiado para o cache do app). Só o gerador de vídeo e a tela
     * de elementos ([tipo] "elemento") guardam vídeo.
     */
    fun adicionarReferenciaDeVideo(
        video: File,
        nome: String,
        quadroJpeg: ByteArray,
        duracaoMs: Long,
        tipo: String = ReceitaDeGeracaoMcp.TIPO_VIDEO,
    ): String {
        val destino = if (tipo == ElementosDeGeracaoNoPrompt.TIPO_ELEMENTO) tipo else ReceitaDeGeracaoMcp.TIPO_VIDEO
        synchronized(trava) {
            val referencias = referencias(destino)
            val limite = limiteAtual(destino)
            if (referencias.count { it.ehVideo } >= limite.videos) {
                runCatching { video.delete() }
                return RespostaJsonDaPonteDeGeracaoMcp.erro(
                    when {
                        destino == ElementosDeGeracaoNoPrompt.TIPO_ELEMENTO -> "Um elemento guarda até ${limite.videos} vídeos."
                        limite.videos == 0 -> "Este modelo não aceita vídeo de referência."
                        else -> "Este modelo aceita até ${limite.videos} ${if (limite.videos == 1) "vídeo" else "vídeos"} de referência."
                    },
                )
            }
            referencias += Referencia(quadroJpeg, nome.ifBlank { video.name }, "video/mp4", video, duracaoMs)
            return jsonDasReferenciasLocked(destino)
        }
    }

    /**
     * Acrescenta um áudio de referência (já copiado para a pasta do app) ao gerador de vídeo.
     * Só entra se o modelo escolhido aceita áudio e ainda há vaga.
     */
    fun adicionarReferenciaDeAudio(arquivo: File, nome: String, mime: String, duracaoMs: Long): String {
        val tipo = ReceitaDeGeracaoMcp.TIPO_VIDEO
        synchronized(trava) {
            val referencias = referencias(tipo)
            val limite = limiteAtual(tipo)
            if (referencias.count { it.ehAudio } >= limite.audios) {
                runCatching { arquivo.delete() }
                return RespostaJsonDaPonteDeGeracaoMcp.erro(
                    if (limite.audios == 0) "Este modelo não aceita áudio de referência."
                    else "Este modelo aceita até ${limite.audios} ${if (limite.audios == 1) "áudio" else "áudios"} de referência.",
                )
            }
            val tipoDoAudio = mime.takeIf { it.startsWith("audio/") } ?: "audio/mpeg"
            referencias += Referencia(iconeDoAudio, nome.ifBlank { arquivo.name }, tipoDoAudio, arquivo, duracaoMs)
            return jsonDasReferenciasLocked(tipo)
        }
    }

    /** Miniatura das referências de áudio: uma nota musical num quadrado escuro (JPEG). */
    private val iconeDoAudio: ByteArray by lazy {
        val lado = 320
        val bitmap = Bitmap.createBitmap(lado, lado, Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(bitmap)
        canvas.drawColor(android.graphics.Color.parseColor("#3B2A5C"))
        val pincel = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.WHITE
            textSize = lado * 0.55f
            textAlign = android.graphics.Paint.Align.CENTER
        }
        canvas.drawText("♪", lado / 2f, lado / 2f - (pincel.descent() + pincel.ascent()) / 2f, pincel)
        ByteArrayOutputStream().use { saida ->
            bitmap.compress(Bitmap.CompressFormat.JPEG, 85, saida)
            bitmap.recycle()
            saida.toByteArray()
        }
    }

    /** Um quadro do começo de [video] em JPEG (a miniatura da referência de vídeo). */
    private fun quadroDoVideo(video: File): ByteArray? = runCatching {
        val r = android.media.MediaMetadataRetriever()
        try {
            r.setDataSource(video.absolutePath)
            val b = r.getFrameAtTime(0, android.media.MediaMetadataRetriever.OPTION_CLOSEST_SYNC) ?: return@runCatching null
            val lado = maxOf(b.width, b.height)
            val reduzido = if (lado > 720) Bitmap.createScaledBitmap(b, b.width * 720 / lado, b.height * 720 / lado, true) else b
            ByteArrayOutputStream().use { saida ->
                reduzido.compress(Bitmap.CompressFormat.JPEG, 85, saida)
                saida.toByteArray()
            }
        } finally {
            r.release()
        }
    }.getOrNull()

    private fun duracaoDoVideo(video: File): Long = runCatching {
        val r = android.media.MediaMetadataRetriever()
        try {
            r.setDataSource(video.absolutePath)
            r.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
        } finally {
            r.release()
        }
    }.getOrDefault(0L)

    fun quantidadeDeVideosDeReferencia(): Int =
        synchronized(trava) { referencias(ReceitaDeGeracaoMcp.TIPO_VIDEO).count { it.ehVideo } }

    fun listarMcpsJson(): String = RespostaJsonDaPonteDeGeracaoMcp.okMcps()

    fun listarMcpsDeVideoJson(): String = RespostaJsonDaPonteDeGeracaoDeVideoMcp.okMcps()

    fun listarModelosDeVideoJson(mcpId: String): String {
        val ids = mcpId.split(',', ' ')
            .map { it.trim().lowercase() }
            .filter { it.isNotEmpty() }
            .distinct()
        if (ids.isEmpty()) {
            return listarModelosDeVideoDeUmMcp(PedidoDeGeracaoDeVideoViaMcpNaColecao.MCP_SJINN)
        }
        if (ids.size >= 2) {
            val desconhecido = ids.firstOrNull { it !in PedidoDeGeracaoDeVideoViaMcpNaColecao.MCPS_CONHECIDOS }
            if (desconhecido != null) {
                return RespostaJsonDaPonteDeGeracaoMcp.erro("MCP não suportado: $desconhecido")
            }
            return EquivalenciaDeModelosDeVideoEntreMcps.jsonDaIntersecao(ids)
        }
        return listarModelosDeVideoDeUmMcp(ids.first())
    }

    private fun listarModelosDeVideoDeUmMcp(id: String): String =
        listaDeVideoDeUmMcp(id).also {
            LimitesDeReferenciaDosModelos.registrar(chaveDoLimite(ReceitaDeGeracaoMcp.TIPO_VIDEO, id), it)
        }

    private fun listaDeVideoDeUmMcp(id: String): String {
        if (id !in PedidoDeGeracaoDeVideoViaMcpNaColecao.MCPS_CONHECIDOS) {
            return RespostaJsonDaPonteDeGeracaoMcp.erro("MCP não suportado: $id")
        }
        if (id == PedidoDeGeracaoDeVideoViaMcpNaColecao.MCP_HIGGSFIELD) {
            if (!sessao.temSessao()) {
                return RespostaJsonDaPonteDeGeracaoMcp.erro(GeracaoDeImagemEVideoPeloHiggsfieldNoChat.SEM_SESSAO)
            }
            return catalogoDeVideoDoHiggsfield.obter()
        }
        if (id == PedidoDeGeracaoDeVideoViaMcpNaColecao.MCP_MAGNIFIC) {
            if (!sessaoMagnific.temSessao()) return RespostaJsonDaPonteDeGeracaoMcp.erro(SessaoDaContaMagnificNoAparelho.SEM_SESSAO)
            return catalogoDeVideoDoMagnific.obter()
        }
        if (id == PedidoDeGeracaoDeVideoViaMcpNaColecao.MCP_VIVIX) {
            if (!sessaoVivix.temSessao()) return RespostaJsonDaPonteDeGeracaoMcp.erro(SessaoDaContaVivixNoAparelho.SEM_SESSAO)
            return CatalogoDeModelosDeVideoDoVivixNaColecao.jsonDosItensParaPonte()
        }
        if (id == PedidoDeGeracaoDeVideoViaMcpNaColecao.MCP_TOPVIEW) {
            if (!sessaoTopview.temSessao()) {
                return RespostaJsonDaPonteDeGeracaoMcp.erro(GeracaoDeVideoPeloTopviewNoChat.SEM_SESSAO)
            }
            return catalogoDeVideoDoTopview.obter()
        }
        if (!sessaoSjinn.temSessao()) {
            return RespostaJsonDaPonteDeGeracaoMcp.erro(SessaoDaContaSjinnNoAparelho.SEM_SESSAO)
        }
        return listaDoSjinn(catalogoDeVideoDoSjinn) { clienteSjinn.listarModelosDeVideoJson() }
    }

    /**
     * Sjinn: a lista lida da documentação, se já foi buscada (↻ ou a busca automática de 6 h);
     * senão a lista fixa do app. Nunca vai à rede aqui: a página travaria esperando.
     */
    private fun listaDoSjinn(
        catalogo: CatalogosDeModelosDosMcpsGuardadosNoAparelho.Catalogo,
        fixa: () -> String,
    ): String {
        val guardada = catalogo.guardadoSemBuscar()
        if (guardada != null && ValidadeDosCatalogosDeModelosDosMcps.valeGuardar(guardada)) {
            ModelosDoSjinnLidosDaDocumentacao.registrar(guardada)
            return guardada
        }
        return fixa()
    }

    /** Lista fixa do app + os modelos da documentação do Sjinn que o app ainda não conhecia. */
    private fun catalogoDoSjinnDaDocumentacao(tipo: String): String = try {
        val ehVideo = tipo == ModelosDoSjinnLidosDaDocumentacao.TIPO_VIDEO
        val fixos = if (ehVideo) CatalogoDeModelosDeVideoDoSjinnNaColecao.itens() else CatalogoDeModelosDeImagemDoSjinnNaColecao.itens()
        val conhecidos = if (ehVideo) CatalogoDeModelosDeVideoDoSjinnNaColecao.toolTypes() else CatalogoDeModelosDeImagemDoSjinnNaColecao.toolTypes()
        val indice = clienteSjinn.baixarPaginaDaDocumentacao(ModelosDoSjinnLidosDaDocumentacao.URL_DO_INDICE)
        val ferramentas = ModelosDoSjinnLidosDaDocumentacao.ferramentas(indice, tipo)
        if (ferramentas.isEmpty()) error("Não achei a lista de modelos na documentação do Sjinn.")
        // Página de cada modelo: campos dos novos e quantas referências cada um (fixos inclusive) aceita.
        val lidos = ferramentas.mapNotNull { f ->
            runCatching {
                val pagina = clienteSjinn.baixarPaginaDaDocumentacao(ModelosDoSjinnLidosDaDocumentacao.URL_DO_SITE + f.caminho)
                ModelosDoSjinnLidosDaDocumentacao.Modelo(f.toolType, f.nome, ModelosDoSjinnLidosDaDocumentacao.campos(pagina))
            }.getOrNull()?.takeIf { "prompt" in it.campos }
        }.associateBy { it.toolType }
        DiagnosticoDasListasDeModelos.gravar(
            "sjinn-$tipo",
            lidos.values.joinToString("\n\n") { m ->
                "${m.toolType} · ${m.nome}\n  limites: ${m.limites}\n  campos: " +
                    ModelosDoSjinnLidosDaDocumentacao.codificar(m.campos).replace(";", "\n          ")
            },
        )
        val novos = lidos.values.filter { it.toolType !in conhecidos }
        val limitesDosFixos = fixos.mapNotNull { (id, _) ->
            val toolType = if (ehVideo) CatalogoDeModelosDeVideoDoSjinnNaColecao.toolTypeDe(id) else CatalogoDeModelosDeImagemDoSjinnNaColecao.toolTypeDe(id)
            lidos[toolType]?.let { m -> id to m.limites }
        }.toMap()
        ModelosDoSjinnLidosDaDocumentacao.jsonParaPonte(fixos, novos, limitesDosFixos)
            .also(ModelosDoSjinnLidosDaDocumentacao::registrar)
    } catch (e: Exception) {
        RespostaJsonDaPonteDeGeracaoMcp.erro(e.message ?: "Falha ao ler a lista de modelos do Sjinn.")
    }

    private fun modeloLocalParaMcp(modeloPedido: String, mcp: String): String {
        // Só traduz id de família (vários MCPs marcados). Com um MCP, o id veio da lista dele:
        // adivinhar pelo nome trocaria "Seedance 2.0 Fast" por "Seedance 2.0".
        val idFamilia = EquivalenciaDeModelosDeVideoEntreMcps.familiaPorId(modeloPedido)?.id
        val mapeado = idFamilia?.let { EquivalenciaDeModelosDeVideoEntreMcps.idParaMcp(it, mcp) }
        return when {
            mapeado != null -> mapeado
            mcp == PedidoDeGeracaoDeVideoViaMcpNaColecao.MCP_HIGGSFIELD ->
                GeracaoDeImagemEVideoPeloHiggsfieldNoChat.resolverModeloVideo(modeloPedido)
            mcp == PedidoDeGeracaoDeVideoViaMcpNaColecao.MCP_TOPVIEW ->
                CatalogoDeModelosDeVideoDoTopviewNaColecao.displayNameDe(modeloPedido)
            else -> modeloPedido
        }
    }

    /** Bloqueante (rede): chamar fora da thread principal. */
    fun listarModelosJson(mcpId: String): String {
        val ids = mcpId.split(',', ' ').map { it.trim().lowercase() }.filter { it.isNotEmpty() }.distinct()
        if (ids.size >= 2) {
            val desconhecido = ids.firstOrNull { it !in PedidoDeGeracaoDeImagemViaMcpNaColecao.MCPS_CONHECIDOS }
            if (desconhecido != null) return RespostaJsonDaPonteDeGeracaoMcp.erro("MCP não suportado: $desconhecido")
            return EquivalenciaDeModelosDeImagemEntreMcps.jsonDaIntersecao(ids)
        }
        val id = ids.firstOrNull() ?: PedidoDeGeracaoDeImagemViaMcpNaColecao.MCP_HIGGSFIELD
        return listaDeImagemDeUmMcp(id).also {
            LimitesDeReferenciaDosModelos.registrar(chaveDoLimite(ReceitaDeGeracaoMcp.TIPO_IMAGEM, id), it)
        }
    }

    private fun listaDeImagemDeUmMcp(id: String): String {
        if (id !in PedidoDeGeracaoDeImagemViaMcpNaColecao.MCPS_CONHECIDOS) {
            return RespostaJsonDaPonteDeGeracaoMcp.erro("MCP não suportado: $id")
        }
        if (id == PedidoDeGeracaoDeImagemViaMcpNaColecao.MCP_SJINN) {
            if (!sessaoSjinn.temSessao()) {
                return RespostaJsonDaPonteDeGeracaoMcp.erro(SessaoDaContaSjinnNoAparelho.SEM_SESSAO)
            }
            return listaDoSjinn(catalogoDeImagemDoSjinn) { clienteSjinn.listarModelosJson() }
        }
        if (id == PedidoDeGeracaoDeImagemViaMcpNaColecao.MCP_MAGNIFIC) {
            if (!sessaoMagnific.temSessao()) return RespostaJsonDaPonteDeGeracaoMcp.erro(SessaoDaContaMagnificNoAparelho.SEM_SESSAO)
            return catalogoDeImagemDoMagnific.obter()
        }
        if (id == PedidoDeGeracaoDeImagemViaMcpNaColecao.MCP_TOPVIEW) {
            if (!sessaoTopview.temSessao()) return RespostaJsonDaPonteDeGeracaoMcp.erro(GeracaoDeVideoPeloTopviewNoChat.SEM_SESSAO)
            return catalogoDeImagemDoTopview.obter()
        }
        if (!sessao.temSessao()) {
            return RespostaJsonDaPonteDeGeracaoMcp.erro(GeracaoDeImagemEVideoPeloHiggsfieldNoChat.SEM_SESSAO)
        }
        return catalogoDeImagemDoHiggsfield.obter()
    }

    private val catalogoDeVideoDoSjinn = catalogos.registrar(CATALOGO_SJINN_VIDEO) {
        catalogoDoSjinnDaDocumentacao(ModelosDoSjinnLidosDaDocumentacao.TIPO_VIDEO)
    }

    private val catalogoDeImagemDoSjinn = catalogos.registrar(CATALOGO_SJINN_IMAGEM) {
        catalogoDoSjinnDaDocumentacao(ModelosDoSjinnLidosDaDocumentacao.TIPO_IMAGEM)
    }

    init {
        // Modelos do Sjinn lidos da documentação: valem já ao abrir o app (ex.: "Usar de novo").
        listOf(catalogoDeVideoDoSjinn, catalogoDeImagemDoSjinn).forEach { c ->
            c.guardadoSemBuscar()?.let(ModelosDoSjinnLidosDaDocumentacao::registrar)
        }
    }

    private val catalogoDeImagemDoHiggsfield = catalogos.registrar(CATALOGO_HIGGSFIELD_IMAGEM) {
        try {
            ListagemDeModelosDoHiggsfieldNoChat.jsonDosItensParaPonte(cliente.listarModelosDeImagemBruto())
        } catch (e: Exception) {
            RespostaJsonDaPonteDeGeracaoMcp.erro(e.message ?: "Falha ao listar modelos.")
        }
    }

    /** Topview: lista vinda do próprio serviço; reserva = última lista boa guardada. */
    private val catalogoDeVideoDoTopview = catalogos.registrar(CATALOGO_TOPVIEW_VIDEO) {
        try {
            val brutos = clienteTopview.buscarConfiguracoesDeVideoBrutas { LeituraDosModelosDaConfiguracaoDoTopview.modelos(it).isNotEmpty() }
            DiagnosticoDasListasDeModelos.gravar("topview-video", brutos.joinToString("\n\n===== próxima resposta =====\n\n"))
            LeituraDosModelosDaConfiguracaoDoTopview.jsonParaPonte(brutos)
        } catch (e: Exception) {
            RespostaJsonDaPonteDeGeracaoMcp.erro(e.message ?: "Falha ao listar modelos do Topview.")
        }
    }

    /** Topview imagem: uma busca por tarefa (texto→imagem e editar), com as opções de cada modelo. */
    private val catalogoDeImagemDoTopview = catalogos.registrar(CATALOGO_TOPVIEW_IMAGEM) {
        try {
            val brutos = clienteTopview.buscarConfiguracoesDeImagemBrutas { bruto ->
                runCatching { LeituraDosModelosDeImagemDaConfiguracaoDoTopview.jsonParaPonte(listOf(bruto)) }.isSuccess
            }
            DiagnosticoDasListasDeModelos.gravar("topview-imagem", brutos.joinToString("\n\n===== próxima resposta =====\n\n"))
            LeituraDosModelosDeImagemDaConfiguracaoDoTopview.jsonParaPonte(brutos)
        } catch (e: Exception) {
            RespostaJsonDaPonteDeGeracaoMcp.erro(e.message ?: "Falha ao listar modelos de imagem do Topview.")
        }
    }

    private val catalogoDeVideoDoHiggsfield = catalogos.registrar(CATALOGO_HIGGSFIELD_VIDEO) {
        try {
            ListagemDeModelosDoHiggsfieldNoChat.jsonDosItensParaPonte(
                cliente.listarModelosDeVideoBruto(),
                idPreferido = GeracaoDeImagemEVideoPeloHiggsfieldNoChat.MODELO_PADRAO_VIDEO,
            )
        } catch (e: Exception) {
            RespostaJsonDaPonteDeGeracaoMcp.erro(e.message ?: "Falha ao listar modelos de vídeo.")
        }
    }

    /** Magnific: listas vindas do próprio serviço, com durações/resoluções/proporções de cada modelo. */
    private val catalogoDeImagemDoMagnific = catalogos.registrar(CATALOGO_MAGNIFIC_IMAGEM) {
        listaDoMagnific(ClienteMcpDoMagnificParaGeracaoNoChromebrothers.TOOL_IMAGES_MODELS_LIST) {
            CatalogoDeModelosDoMagnific.serveParaImagem(it)
        }
    }

    private val catalogoDeVideoDoMagnific = catalogos.registrar(CATALOGO_MAGNIFIC_VIDEO) {
        listaDoMagnific(ClienteMcpDoMagnificParaGeracaoNoChromebrothers.TOOL_VIDEO_MODELS_LIST) {
            CatalogoDeModelosDoMagnific.serveParaVideo(it)
        }
    }

    private fun listaDoMagnific(ferramenta: String, serve: (CatalogoDeModelosDoMagnific.Modelo) -> Boolean): String =
        try {
            val bruto = clienteMagnific.listarModelosBruto(ferramenta)
            DiagnosticoDasListasDeModelos.gravar("magnific-$ferramenta", bruto)
            val texto = runCatching {
                org.json.JSONObject(bruto).optJSONArray("content")?.optJSONObject(0)?.optString("text")
            }.getOrNull().orEmpty()
            val modelos = CatalogoDeModelosDoMagnific.ler(texto).filter(serve)
            if (modelos.isEmpty()) error("O Magnific não devolveu modelos.")
            CatalogoDeModelosDoMagnific.jsonParaPonte(modelos)
        } catch (e: Exception) {
            RespostaJsonDaPonteDeGeracaoMcp.erro(e.message ?: "Falha ao listar modelos do Magnific.")
        }

    /** Detalhes de um modelo do Magnific, lidos da lista guardada (sem rede se houver cache). */
    private class DetalheDoModeloMagnific(
        val duracoes: List<Int>,
        val resolucoes: List<String>,
        val proporcoes: List<String>,
        val aceitaImagem: Boolean,
    )

    private fun detalheDoModeloMagnific(json: String, slug: String): DetalheDoModeloMagnific? = runCatching {
        val itens = org.json.JSONObject(json).optJSONArray("itens") ?: return null
        for (i in 0 until itens.length()) {
            val it = itens.optJSONObject(i) ?: continue
            if (it.optString("id") != slug) continue
            fun textos(nome: String) = it.optJSONArray(nome)?.let { a -> (0 until a.length()).map { a.optString(it) } }.orEmpty()
            val duracoes = it.optJSONArray("duracoes")?.let { a -> (0 until a.length()).map { a.optInt(it) } }.orEmpty()
            return DetalheDoModeloMagnific(duracoes, textos("resolucoes"), textos("proporcoes"), it.optBoolean("aceitaImagem", true))
        }
        null
    }.getOrNull()

    /** Só busca catálogo de MCP com login feito (sem login a busca só daria erro). */
    private fun podeBuscarCatalogo(id: String): Boolean = when {
        id.startsWith("higgsfield") -> sessao.temSessao()
        id.startsWith("sjinn") -> sessaoSjinn.temSessao()
        id.startsWith("topview") -> sessaoTopview.temSessao()
        id.startsWith("magnific") -> sessaoMagnific.temSessao()
        else -> false
    }

    /** Início do app e abertura da gaveta do chat: busca só o que passou de 6 h, sem travar a tela. */
    fun preaquecerCatalogosEmSegundoPlano() {
        catalogos.atualizarVencidosEmSegundoPlano(::podeBuscarCatalogo)
    }

    /** Menu "Atualizar listas de modelos". [aoTerminar] roda fora da thread principal. */
    fun apagarEBuscarCatalogosDeNovo(aoTerminar: (ok: Int, total: Int) -> Unit) {
        catalogos.apagarEBuscarDeNovo(::podeBuscarCatalogo, aoTerminar)
    }

    /**
     * Botão "Atualizar modelos" do gerador [tipo] (`imagem`/`video`): busca agora as listas dos
     * [mcps] marcados que vêm da rede. Bloqueante. Devolve `{ok, mensagem, falhou}`.
     */
    fun buscarCatalogosAgora(tipo: String, mcps: String): String {
        val marcados = mcps.split(',', ' ').map { it.trim().lowercase() }.filter { it.isNotEmpty() }.toSet()
        val ids = listOf(
            CATALOGO_HIGGSFIELD_IMAGEM, CATALOGO_HIGGSFIELD_VIDEO, CATALOGO_TOPVIEW_VIDEO, CATALOGO_TOPVIEW_IMAGEM,
            CATALOGO_MAGNIFIC_IMAGEM, CATALOGO_MAGNIFIC_VIDEO, CATALOGO_SJINN_IMAGEM, CATALOGO_SJINN_VIDEO,
        ).filter { it.endsWith("-$tipo") && it.substringBefore('-') in marcados }
        val semLogin = ids.filterNot(::podeBuscarCatalogo)
        val (ok, total) = catalogos.buscarAgora(ids - semLogin.toSet())
        val nomes = { lista: List<String> -> lista.joinToString(", ") { it.substringBefore('-').replaceFirstChar(Char::uppercase) } }
        val mensagem = when {
            ids.isEmpty() -> "A lista desse MCP vem embutida no app; não há o que buscar."
            total == 0 -> "Sem login em ${nomes(semLogin)}; não deu para buscar a lista."
            ok == total && semLogin.isEmpty() -> "Lista de modelos atualizada."
            ok == total -> "Lista atualizada; sem login em ${nomes(semLogin)}."
            else -> {
                val motivos = (ids - semLogin.toSet()).mapNotNull { id ->
                    catalogos.erroDe(id)?.let { "${nomes(listOf(id))}: $it" }
                }
                "Não consegui buscar ${total - ok} de $total listas; ficou a anterior." +
                    if (motivos.isEmpty()) "" else " " + motivos.joinToString(" ")
            }
        }
        val falhou = total == 0 && ids.isNotEmpty() || ok < total
        return org.json.JSONObject().put("ok", true).put("mensagem", mensagem).put("falhou", falhou).toString()
    }

    /** Acrescenta uma imagem de referência (até o limite do modelo escolhido) ao gerador [tipo]. Devolve JSON `{ok, itens, quantidade}` ou erro. */
    fun adicionarReferencia(tipo: String, bytes: ByteArray, nome: String, mime: String): String {
        synchronized(trava) {
            val referencias = referencias(tipo)
            val limite = limiteAtual(tipo)
            if (referencias.count { it.ehImagem } >= limite.imagens) {
                return RespostaJsonDaPonteDeGeracaoMcp.erro(
                    if (limite.imagens == 0) "Este modelo não aceita imagem de referência."
                    else "Este modelo aceita até ${limite.imagens} ${if (limite.imagens == 1) "imagem" else "imagens"} de referência.",
                )
            }
            referencias += Referencia(
                bytes = bytes,
                nome = nome.ifBlank { "referencia.jpg" },
                mime = mime.ifBlank { "image/jpeg" },
            )
            return jsonDasReferenciasLocked(tipo)
        }
    }

    fun limparReferencia(tipo: String) {
        synchronized(trava) {
            val referencias = referencias(tipo)
            referencias.forEach(::apagarArquivoDoSlot)
            referencias.clear()
            agendarGravacaoDosSlotsLocked(tipo)
        }
    }

    fun limparReferenciaNoIndice(tipo: String, indice: Int): String {
        synchronized(trava) {
            val referencias = referencias(tipo)
            if (indice !in referencias.indices) {
                return RespostaJsonDaPonteDeGeracaoMcp.erro("Índice de referência inválido.")
            }
            apagarArquivoDoSlot(referencias.removeAt(indice))
            return jsonDasReferenciasLocked(tipo)
        }
    }

    /** Muda a referência de [de] para a posição [para] (a ordem vai assim para o MCP: Image1, Image2...). */
    fun moverReferencia(tipo: String, de: Int, para: Int): String {
        synchronized(trava) {
            val referencias = referencias(tipo)
            if (de !in referencias.indices || para !in referencias.indices) {
                return RespostaJsonDaPonteDeGeracaoMcp.erro("Índice de referência inválido.")
            }
            if (de != para) referencias.add(para, referencias.removeAt(de))
            return jsonDasReferenciasLocked(tipo)
        }
    }

    fun quantidadeDeReferencias(tipo: String): Int = synchronized(trava) { referencias(tipo).size }

    /**
     * Um item por referência do gerador [tipo], na ordem dos slots: (é vídeo, `file://`), ou null se falhou
     * (o índice continua batendo com o do HTML).
     * Imagem: grava em [pasta] os bytes exatos que serão enviados (apaga as prévias anteriores deste tipo).
     * Vídeo: o próprio arquivo do slot. Bloqueante (disco): chamar fora da thread principal.
     */
    fun arquivosDasReferencias(tipo: String, pasta: File): List<Pair<Boolean, String>?> {
        val regra = com.chromebrothers.navegador.regras.PreviaDaReferenciaDaGeracaoMcpNoVisor
        val refs = synchronized(trava) { referencias(tipo).toList() }
        pasta.mkdirs()
        val prefixo = regra.prefixo(tipo)
        pasta.listFiles()?.filter { it.name.startsWith(prefixo) }?.forEach { runCatching { it.delete() } }
        val carimbo = System.currentTimeMillis()
        return refs.mapIndexed { i, ref ->
            val video = ref.video
            if (video != null) {
                return@mapIndexed if (video.isFile) true to video.toURI().toString() else null
            }
            val arquivo = File(pasta, regra.nomeDoArquivo(tipo, i, carimbo, regra.extensaoDoMime(mimeDaImagem(ref.bytes))))
            runCatching { arquivo.writeBytes(ref.bytes) }.getOrNull() ?: return@mapIndexed null
            false to arquivo.toURI().toString()
        }
    }

    /** O que está guardado agora para o gerador [tipo] (o HTML pinta isso ao abrir/reabrir). */
    fun jsonDasReferencias(tipo: String): String = synchronized(trava) { jsonDasReferenciasLocked(tipo) }

    private fun jsonDasReferenciasLocked(tipo: String): String {
        agendarGravacaoDosSlotsLocked(tipo)
        val referencias = referencias(tipo)
        val itens = org.json.JSONArray()
        referencias.forEach { ref ->
            val item = org.json.JSONObject()
                .put("previewDataUrl", previewDataUrl(ref.bytes))
                .put("nome", ref.nome)
            ref.papel?.let { item.put("papel", it.emoji + " " + it.rotulo) }
            if (ref.ehVideo || ref.ehAudio) {
                item.put(if (ref.ehAudio) "audio" else "video", true)
                item.put("duracaoMs", ref.duracaoMs)
                item.put("duracao", ReferenciaDeVideoNaGeracaoMcp.duracaoCurta(ref.duracaoMs))
            }
            itens.put(item)
        }
        return org.json.JSONObject()
            .put("ok", true)
            .put("itens", itens)
            .put("quantidade", referencias.size)
            .put("videos", referencias.count { it.ehVideo })
            .put("audios", referencias.count { it.ehAudio })
            .toString()
    }

    private fun previewDataUrlDeArquivoJpeg(caminho: String?): String {
        if (caminho.isNullOrBlank()) return ""
        val arquivo = File(caminho)
        if (!arquivo.isFile) return ""
        return try {
            "data:image/jpeg;base64," + Base64.encodeToString(arquivo.readBytes(), Base64.NO_WRAP)
        } catch (_: Exception) {
            ""
        }
    }

    /** Preview JPEG de até 320px de largura, como data URL; vazio se não decodificar. */
    fun previewDataUrl(bytes: ByteArray): String {
        return try {
            val limites = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, limites)
            if (limites.outWidth <= 0 || limites.outHeight <= 0) return ""
            var amostra = 1
            while (limites.outWidth / (amostra * 2) >= LARGURA_MAXIMA_DO_PREVIEW) amostra *= 2
            val opcoes = BitmapFactory.Options().apply { inSampleSize = amostra }
            val original = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opcoes) ?: return ""
            val reduzido = if (original.width > LARGURA_MAXIMA_DO_PREVIEW) {
                val altura = (original.height.toLong() * LARGURA_MAXIMA_DO_PREVIEW / original.width)
                    .toInt().coerceAtLeast(1)
                Bitmap.createScaledBitmap(original, LARGURA_MAXIMA_DO_PREVIEW, altura, true)
            } else {
                original
            }
            val saida = ByteArrayOutputStream()
            reduzido.compress(Bitmap.CompressFormat.JPEG, 80, saida)
            if (reduzido !== original) reduzido.recycle()
            original.recycle()
            "data:image/jpeg;base64," + Base64.encodeToString(saida.toByteArray(), Base64.NO_WRAP)
        } catch (e: Throwable) {
            ""
        }
    }

    /**
     * Cria um card por imagem esperada (quantidade × MCPs) e devolve na hora `{ok, cards:[...]}`.
     * Cada card evolui em thread própria; [aoCard] recebe `{ok, card}` a cada mudança (em qualquer thread).
     * Mesmo fluxo do vídeo: enviando → gerando → pronto / demorou / falhou.
     */
    fun iniciarImagensPorCards(pedidoJson: String, aoCard: (String) -> Unit, aoTerminarCard: () -> Unit): String {
        iniciarAngulos(pedidoJson, aoCard, aoTerminarCard)?.let { return it }
        val storyboard = storyboardDoPedido(pedidoJson)
        if (storyboard is ResultadoDoStoryboard.Erro) return RespostaJsonDaPonteDeGeracaoMcp.erro(storyboard.mensagem)
        val json = (storyboard as? ResultadoDoStoryboard.Ok)?.pedidoJson ?: pedidoJson
        return iniciarImagensComElementos(json, aoCard, aoTerminarCard)
            .also { lembrarModeloUsado(ReceitaDeGeracaoMcp.TIPO_IMAGEM, json, it) }
            .also { resposta -> (storyboard as? ResultadoDoStoryboard.Ok)?.let { guardarStoryboardDosCards(resposta, it.guardado) } }
    }

    // ---------- Ângulos ----------

    /**
     * Pedido com `angulos: {lista, zoom}`: uma geração por ângulo (quantidade 1, com as referências do
     * gerador), cada uma com o prompt da câmera nova. Devolve os cards de todas juntos; null = pedido comum.
     */
    private fun iniciarAngulos(pedidoJson: String, aoCard: (String) -> Unit, aoTerminarCard: () -> Unit): String? {
        val obj = runCatching { org.json.JSONObject(pedidoJson) }.getOrNull() ?: return null
        val ang = obj.optJSONObject("angulos") ?: return null
        val ids = ang.optJSONArray("lista")?.let { a -> (0 until a.length()).map { a.optString(it) } }.orEmpty()
        val zoom = ang.optString("zoom").ifBlank { AngulosNaGeracaoDeImagem.ZOOM_IGUAL }
        val temRef = synchronized(trava) { referencias(ReceitaDeGeracaoMcp.TIPO_IMAGEM).any { it.ehImagem } }
        AngulosNaGeracaoDeImagem.validar(ids, zoom, temRef)?.let { return RespostaJsonDaPonteDeGeracaoMcp.erro(it) }
        val extra = obj.optString("prompt")
        val todos = org.json.JSONArray()
        var erro: String? = null
        for (angulo in AngulosNaGeracaoDeImagem.escolhidos(ids)) {
            val um = org.json.JSONObject(obj.toString())
            um.remove("angulos")
            um.put("prompt", AngulosNaGeracaoDeImagem.prompt(angulo, zoom, extra))
            um.put("quantidade", 1)
            um.put("temReferencia", true)
            val resposta = iniciarImagensComElementos(um.toString(), aoCard, aoTerminarCard)
                .also { lembrarModeloUsado(ReceitaDeGeracaoMcp.TIPO_IMAGEM, um.toString(), it) }
            val r = runCatching { org.json.JSONObject(resposta) }.getOrNull()
            if (r == null || !r.optBoolean("ok")) {
                erro = r?.optString("erro")?.ifBlank { null } ?: "Falha ao pedir o ângulo ${angulo.rotulo}."
                break
            }
            r.optJSONArray("cards")?.let { c -> for (i in 0 until c.length()) todos.put(c.get(i)) }
        }
        if (todos.length() == 0) return RespostaJsonDaPonteDeGeracaoMcp.erro(erro ?: "Nenhum ângulo foi pedido.")
        return org.json.JSONObject().put("ok", true).put("cards", todos).apply { erro?.let { put("aviso", it) } }.toString()
    }

    // ---------- Storyboard 3×3 ----------

    private sealed class ResultadoDoStoryboard {
        class Ok(val pedidoJson: String, val guardado: StoryboardNaGeracaoDeImagem.Guardado) : ResultadoDoStoryboard()
        class Erro(val mensagem: String) : ResultadoDoStoryboard()
    }

    /** Pedido com `storyboard: {geral, quadros}`: monta o prompt da grade e força 4K. null = pedido comum. */
    private fun storyboardDoPedido(pedidoJson: String): ResultadoDoStoryboard? {
        val obj = runCatching { org.json.JSONObject(pedidoJson) }.getOrNull() ?: return null
        val sb = obj.optJSONObject("storyboard") ?: return null
        val quadros = sb.optJSONArray("quadros")?.let { a -> (0 until a.length()).map { a.optString(it) } }.orEmpty()
        val pedido = StoryboardNaGeracaoDeImagem.Pedido(sb.optString("geral"), quadros)
        StoryboardNaGeracaoDeImagem.validar(pedido)?.let { return ResultadoDoStoryboard.Erro(it) }
        val proporcao = obj.optString("proporcao").ifBlank { "16:9" }
        val prompt = StoryboardNaGeracaoDeImagem.prompt(pedido, proporcao)
        if (prompt.length > GeracaoDeImagemEVideoPeloHiggsfieldNoChat.LIMITE_DO_PROMPT) {
            return ResultadoDoStoryboard.Erro("Os textos somados passaram do limite do prompt: encurte alguns quadros.")
        }
        obj.put("prompt", prompt)
        obj.put("resolucao", StoryboardNaGeracaoDeImagem.RESOLUCAO)
        val guardado = StoryboardNaGeracaoDeImagem.Guardado(pedido.geral.trim(), pedido.quadrosCompletos, emptyList(), proporcao)
        return ResultadoDoStoryboard.Ok(obj.toString(), guardado)
    }

    private fun guardarStoryboardDosCards(resposta: String, guardado: StoryboardNaGeracaoDeImagem.Guardado) {
        val repo = storyboards ?: return
        val cards = runCatching { org.json.JSONObject(resposta).optJSONArray("cards") }.getOrNull() ?: return
        (0 until cards.length()).mapNotNull { cards.optJSONObject(it)?.optString("idDaReceita")?.takeIf { id -> id.isNotBlank() } }
            .distinct().forEach { repo.guardar(it, guardado) }
    }

    fun ehStoryboard(idDaReceita: String): Boolean = storyboards?.existe(idDaReceita.trim()) == true

    /** Bytes da imagem pronta de um card de imagem (arquivo ou `content://`). */
    private fun bytesDoCardDeImagem(card: CardDoPedidoDeVideoViaMcp): ByteArray? =
        if (card.fileUrl.startsWith("content:", ignoreCase = true)) {
            runCatching { abrirConteudo(card.fileUrl)?.use { it.readBytes() } }.getOrNull()
        } else {
            arquivoDeFileUrl(card.fileUrl)?.takeIf { it.isFile }?.let { runCatching { it.readBytes() }.getOrNull() }
        }

    /** Quadros detectados por card (frações da imagem), para o recorte em resolução cheia. */
    private val celulasDosStoryboards = java.util.concurrent.ConcurrentHashMap<String, List<StoryboardNaGeracaoDeImagem.Celula>>()

    /** Acha as bordas da grade numa versão reduzida da imagem. */
    private fun celulasDaImagem(bitmap: Bitmap): List<StoryboardNaGeracaoDeImagem.Celula> {
        val w = bitmap.width
        val h = bitmap.height
        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
        fun luz(c: Int) = (0.299 * ((c shr 16) and 0xFF) + 0.587 * ((c shr 8) and 0xFF) + 0.114 * (c and 0xFF)) / 255.0
        fun perfil(n: Int, m: Int, px: (i: Int, j: Int) -> Int): DoubleArray {
            val brilhos = DoubleArray(n)
            val desvios = DoubleArray(n)
            for (i in 0 until n) {
                var soma = 0.0
                var soma2 = 0.0
                var k = 0
                var j = 0
                while (j < m) {
                    val v = luz(px(i, j)); soma += v; soma2 += v * v; k++; j += 2
                }
                val media = soma / k
                brilhos[i] = media
                desvios[i] = kotlin.math.sqrt((soma2 / k - media * media).coerceAtLeast(0.0))
            }
            return StoryboardNaGeracaoDeImagem.perfil(brilhos, desvios)
        }
        val bx = StoryboardNaGeracaoDeImagem.bordas(perfil(w, h) { x, y -> pixels[y * w + x] })
        val by = StoryboardNaGeracaoDeImagem.bordas(perfil(h, w) { y, x -> pixels[y * w + x] })
        return StoryboardNaGeracaoDeImagem.celulas(w, h, bx, by)
    }

    /**
     * Abre o storyboard de um card pronto: imagem reduzida (data URL), os 9 quadros detectados e os textos.
     * Bloqueante (decodifica a imagem): fora da thread principal.
     */
    fun abrirStoryboard(idDoCard: String): String {
        val card = cardsDeImagem.obter(idDoCard) ?: return RespostaJsonDaPonteDeGeracaoMcp.erro("Card não encontrado.")
        val guardado = storyboards?.obter(card.idDaReceita) ?: return RespostaJsonDaPonteDeGeracaoMcp.erro("Este card não é um storyboard.")
        val bytes = bytesDoCardDeImagem(card) ?: return RespostaJsonDaPonteDeGeracaoMcp.erro("Não achei a imagem deste card (foi apagada?).")
        val limites = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, limites)
        var amostra = 1
        while (maxOf(limites.outWidth, limites.outHeight) / (amostra * 2) >= 1600) amostra *= 2
        val reduzido = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = amostra })
            ?: return RespostaJsonDaPonteDeGeracaoMcp.erro("Não consegui abrir a imagem.")
        val celulas = celulasDaImagem(reduzido)
        celulasDosStoryboards[card.id] = celulas
        val jpeg = ByteArrayOutputStream().use { reduzido.compress(Bitmap.CompressFormat.JPEG, 85, it); it.toByteArray() }
        reduzido.recycle()
        val arr = org.json.JSONArray()
        celulas.forEach { c -> arr.put(org.json.JSONObject().put("x", c.x).put("y", c.y).put("w", c.w).put("h", c.h)) }
        return org.json.JSONObject().put("ok", true)
            .put("imagem", "data:image/jpeg;base64," + Base64.encodeToString(jpeg, Base64.NO_WRAP))
            .put("largura", limites.outWidth).put("altura", limites.outHeight)
            .put("celulas", arr)
            .put("geral", guardado.geral)
            .put("proporcao", guardado.proporcao)
            .put("quadros", org.json.JSONArray(guardado.quadros))
            .put("legendas", org.json.JSONArray((0 until StoryboardNaGeracaoDeImagem.QUADROS).map { guardado.legenda(it) }))
            .put("upscaleNoHiggsfield", sessao.temSessao())
            .toString()
    }

    fun salvarLegendasDoStoryboard(idDoCard: String, legendasJson: String): String {
        val card = cardsDeImagem.obter(idDoCard) ?: return RespostaJsonDaPonteDeGeracaoMcp.erro("Card não encontrado.")
        val legendas = runCatching { org.json.JSONArray(legendasJson) }.getOrNull()
            ?.let { a -> (0 until a.length()).map { a.optString(it) } }
            ?: return RespostaJsonDaPonteDeGeracaoMcp.erro("Legendas inválidas.")
        val ok = storyboards?.salvarLegendas(card.idDaReceita, legendas) == true
        return if (ok) """{"ok":true}""" else RespostaJsonDaPonteDeGeracaoMcp.erro("Não consegui salvar as legendas.")
    }

    /** O quadro [indice] (0..8) em resolução cheia, como JPEG. */
    private fun recorteDoQuadro(card: CardDoPedidoDeVideoViaMcp, indice: Int): ByteArray? {
        val bytes = bytesDoCardDeImagem(card) ?: return null
        val celulas = celulasDosStoryboards[card.id] ?: run {
            val reduzido = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = 4 }) ?: return null
            celulasDaImagem(reduzido).also { reduzido.recycle(); celulasDosStoryboards[card.id] = it }
        }
        val c = celulas.getOrNull(indice) ?: return null
        @Suppress("DEPRECATION")
        val decodificador = android.graphics.BitmapRegionDecoder.newInstance(bytes, 0, bytes.size, false) ?: return null
        return try {
            val w = decodificador.width
            val h = decodificador.height
            val r = android.graphics.Rect(
                (c.x * w).toInt(), (c.y * h).toInt(),
                ((c.x + c.w) * w).toInt().coerceAtMost(w), ((c.y + c.h) * h).toInt().coerceAtMost(h),
            )
            val quadro = decodificador.decodeRegion(r, null) ?: return null
            ByteArrayOutputStream().use { quadro.compress(Bitmap.CompressFormat.JPEG, 95, it); quadro.recycle(); it.toByteArray() }
        } finally {
            decodificador.recycle()
        }
    }

    /**
     * Ação num quadro do storyboard: `referencia` (vai para as referências do gerador de imagem),
     * `biblioteca` (salva o quadro), `upscale` (Higgsfield Bytedance Image Upscale em 4K; gasta crédito).
     */
    fun acaoNoQuadroDoStoryboard(
        idDoCard: String,
        indice: Int,
        acao: String,
        aoCard: (String) -> Unit,
        aoTerminarCard: () -> Unit,
    ): String {
        val card = cardsDeImagem.obter(idDoCard) ?: return RespostaJsonDaPonteDeGeracaoMcp.erro("Card não encontrado.")
        val guardado = storyboards?.obter(card.idDaReceita) ?: return RespostaJsonDaPonteDeGeracaoMcp.erro("Este card não é um storyboard.")
        val bytes = recorteDoQuadro(card, indice) ?: return RespostaJsonDaPonteDeGeracaoMcp.erro("Não consegui recortar o quadro.")
        val nome = "storyboard-quadro-${indice + 1}.jpg"
        val texto = guardado.legenda(indice).ifBlank { guardado.geral }
        return when (acao) {
            "referencia" -> adicionarReferencia(ReceitaDeGeracaoMcp.TIPO_IMAGEM, bytes, nome, "image/jpeg")
            "biblioteca" -> {
                val salvo = gravacao.guardarImagemComMetadados(bytes, texto.ifBlank { "Quadro ${indice + 1} do storyboard" }, card.mcp, card.modelo)
                if (salvo == null) RespostaJsonDaPonteDeGeracaoMcp.erro("Não consegui salvar o quadro.")
                else """{"ok":true,"mensagem":"Quadro ${indice + 1} salvo na biblioteca."}"""
            }
            "upscale" -> {
                if (!sessao.temSessao()) return RespostaJsonDaPonteDeGeracaoMcp.erro(GeracaoDeImagemEVideoPeloHiggsfieldNoChat.SEM_SESSAO)
                val pedido = org.json.JSONObject()
                    .put("mcps", org.json.JSONArray(listOf(PedidoDeGeracaoDeImagemViaMcpNaColecao.MCP_HIGGSFIELD)))
                    .put("mcp", PedidoDeGeracaoDeImagemViaMcpNaColecao.MCP_HIGGSFIELD)
                    .put("prompt", "Upscale this image to 4K, keeping every detail." + if (texto.isBlank()) "" else " ($texto)")
                    .put("modelo", MODELO_DE_UPSCALE)
                    .put("quantidade", 1)
                    .put("temReferencia", true)
                    .put("proporcao", "1:1")
                    .put("resolucao", "4k")
                    .toString()
                iniciarImagens(pedido, aoCard, aoTerminarCard, refsFixas = listOf(Referencia(bytes, nome, "image/jpeg")), receitaExistente = null)
            }
            else -> RespostaJsonDaPonteDeGeracaoMcp.erro("Ação desconhecida: $acao")
        }
    }

    /** A imagem inteira com a legenda de cada quadro desenhada embaixo dele; salva na biblioteca. */
    fun exportarStoryboardComTextos(idDoCard: String): String {
        val card = cardsDeImagem.obter(idDoCard) ?: return RespostaJsonDaPonteDeGeracaoMcp.erro("Card não encontrado.")
        val guardado = storyboards?.obter(card.idDaReceita) ?: return RespostaJsonDaPonteDeGeracaoMcp.erro("Este card não é um storyboard.")
        val bytes = bytesDoCardDeImagem(card) ?: return RespostaJsonDaPonteDeGeracaoMcp.erro("Não achei a imagem deste card.")
        // Já decodifica editável: uma imagem 4K só uma vez na memória.
        val saida = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inMutable = true })
            ?: return RespostaJsonDaPonteDeGeracaoMcp.erro("Não consegui abrir a imagem.")
        val celulas = celulasDosStoryboards[card.id] ?: run {
            val reduzido = Bitmap.createScaledBitmap(saida, (saida.width / 4).coerceAtLeast(9), (saida.height / 4).coerceAtLeast(9), true)
            celulasDaImagem(reduzido).also { reduzido.recycle(); celulasDosStoryboards[card.id] = it }
        }
        val canvas = android.graphics.Canvas(saida)
        val fundo = android.graphics.Paint().apply { color = android.graphics.Color.argb(185, 0, 0, 0) }
        val tinta = android.text.TextPaint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.WHITE }
        celulas.forEachIndexed { i, c ->
            val legenda = guardado.legenda(i).trim()
            val x = (c.x * saida.width).toFloat()
            val y = (c.y * saida.height).toFloat()
            val w = (c.w * saida.width).toInt()
            val h = (c.h * saida.height).toFloat()
            tinta.textSize = (w / 26f).coerceAtLeast(14f)
            val texto = "${i + 1}" + if (legenda.isEmpty()) "" else "  $legenda"
            val margem = tinta.textSize * 0.6f
            @Suppress("DEPRECATION")
            val layout = android.text.StaticLayout(
                texto, tinta, (w - 2 * margem).toInt().coerceAtLeast(1), android.text.Layout.Alignment.ALIGN_NORMAL, 1.05f, 0f, false,
            )
            val linhas = minOf(layout.lineCount, 4)
            val alturaDoTexto = layout.getLineBottom(linhas - 1).toFloat()
            val topo = y + h - alturaDoTexto - 2 * margem
            canvas.drawRect(x, topo, x + w, y + h, fundo)
            canvas.save()
            canvas.translate(x + margem, topo + margem)
            canvas.clipRect(0f, 0f, w.toFloat(), alturaDoTexto)
            layout.draw(canvas)
            canvas.restore()
        }
        val jpeg = ByteArrayOutputStream().use { saida.compress(Bitmap.CompressFormat.JPEG, 92, it); it.toByteArray() }
        saida.recycle()
        val salvo = gravacao.guardarImagemComMetadados(jpeg, "Storyboard com textos: ${guardado.geral}".trim(), card.mcp, card.modelo)
            ?: return RespostaJsonDaPonteDeGeracaoMcp.erro("Não consegui salvar a imagem com textos.")
        return org.json.JSONObject().put("ok", true).put("mensagem", "Storyboard com textos salvo na biblioteca.")
            .put("fileUrl", RespostaJsonDaPonteDeGeracaoMcp.fileUrlDeCaminho(salvo.caminhoArquivo)).toString()
    }

    private fun iniciarImagensComElementos(pedidoJson: String, aoCard: (String) -> Unit, aoTerminarCard: () -> Unit): String {
        val comElementos = aplicarElementos(ReceitaDeGeracaoMcp.TIPO_IMAGEM, pedidoJson)
        // Quadro-chave de um plano do Estúdio: as referências com papel viram instruções no prompt.
        val json = aplicarPapeis(ReceitaDeGeracaoMcp.TIPO_IMAGEM, comElementos?.first ?: pedidoJson, comElementos?.second)
        return iniciarImagens(json, aoCard, aoTerminarCard, refsFixas = comElementos?.second, receitaExistente = null)
    }

    // ---------- Elementos de geração (@nome no prompt) ----------

    /**
     * Troca os `@nome` do prompt pelos elementos e põe as imagens deles antes das referências do gerador.
     * Devolve (pedido reescrito, referências) ou null se o prompt não cita nenhum elemento.
     */
    private fun aplicarElementos(tipo: String, pedidoJson: String): Pair<String, List<Referencia>>? {
        val obj = runCatching { org.json.JSONObject(pedidoJson) }.getOrNull() ?: return null
        val prompt = obj.optString("prompt")
        val mcps = obj.optJSONArray("mcps")?.let { a -> (0 until a.length()).map { a.optString(it).trim().lowercase() } }
            ?.filter { it.isNotEmpty() }.orEmpty()
        val limite = limiteDe(tipo, mcps, obj.optString("modelo"))
        val doSlot = if (obj.optBoolean("temReferencia")) synchronized(trava) { referencias(tipo).toList() } else emptyList()
        val m = midiasDosElementos(tipo, prompt, limite, doSlot.count { it.ehImagem }, doSlot.count { it.ehVideo }, filmeEmIngles(obj)) ?: return null
        val refs = m.imagens + doSlot + m.videos
        obj.put("prompt", m.prompt)
        obj.put("temReferencia", refs.isNotEmpty())
        return obj.toString() to refs
    }

    /** Pedido de um plano do Estúdio de um filme em inglês: as instruções que o app acrescenta vão em inglês. */
    private fun filmeEmIngles(pedido: org.json.JSONObject): Boolean = pedido.optJSONObject("estudio")?.optString("idioma") == "en"

    /** O que os elementos citados num prompt mandam: o prompt expandido, as imagens (antes das do gerador) e os vídeos. */
    private class MidiasDosElementos(val prompt: String, val imagens: List<Referencia>, val videos: List<Referencia>, val tokens: List<String>, val tokensDosVideos: List<String>)

    /**
     * Elementos citados por `@nome` no [prompt]: as imagens deles vão antes das do gerador, até o limite do
     * modelo. Vídeo do elemento: inteiro se o gerador é de vídeo e o modelo aceita vídeo (até as vagas de
     * vídeo); senão vai o quadro dele, como imagem. null = o prompt não cita nenhum elemento.
     */
    private fun midiasDosElementos(
        tipo: String,
        prompt: String,
        limite: LimitesDeReferenciaDosModelos.Efetivo,
        imagensNoSlot: Int,
        videosNoSlot: Int,
        ingles: Boolean = false,
    ): MidiasDosElementos? {
        val repo = elementos ?: return null
        if (ElementosDeGeracaoNoPrompt.mencoes(prompt).isEmpty()) return null
        val todos = repo.listar()
        val porToken = todos.associateBy { it.token }
        if (ElementosDeGeracaoNoPrompt.mencoes(prompt).none { it in porToken }) return null
        val videoInteiro = tipo == ReceitaDeGeracaoMcp.TIPO_VIDEO && limite.videos > 0
        fun comoImagem(e: ElementosDeGeracaoGuardadosNoAparelho.Elemento) = if (videoInteiro) e.imagens.filterNot { it.ehVideo } else e.imagens
        val expansao = ElementosDeGeracaoNoPrompt.expandir(
            prompt,
            todos.map { ElementosDeGeracaoNoPrompt.Resumo(it.token, it.nome, it.descricao, comoImagem(it).size) },
            aceitaImagem = limite.imagens > 0,
            vagas = limite.imagens - imagensNoSlot,
            ingles = ingles,
        )
        val tokens = mutableListOf<String>()
        val imagens = expansao.usados.flatMap { t ->
            val e = porToken.getValue(t)
            comoImagem(e).take(expansao.imagensPorElemento[t] ?: 0).mapNotNull { im ->
                val bytes = runCatching { repo.arquivoDoQuadro(im).readBytes() }.getOrNull() ?: return@mapNotNull null
                tokens += t
                Referencia(bytes, im.nome.ifBlank { "${e.token}.jpg" }, if (im.ehVideo) "image/jpeg" else im.mime)
            }
        }
        val tokensDosVideos = mutableListOf<String>()
        val videos = if (!videoInteiro) emptyList() else {
            var vagas = limite.videos - videosNoSlot
            expansao.usados.flatMap { t ->
                porToken.getValue(t).imagens.filter { it.ehVideo }.mapNotNull { im ->
                    if (vagas <= 0) return@mapNotNull null
                    val arquivo = repo.arquivoDa(im).takeIf { it.isFile } ?: return@mapNotNull null
                    val quadro = runCatching { repo.arquivoDoQuadro(im).readBytes() }.getOrNull() ?: return@mapNotNull null
                    vagas--
                    tokensDosVideos += t
                    Referencia(quadro, im.nome.ifBlank { arquivo.name }, im.mime, arquivo, im.duracaoMs, apagarAoLimpar = false)
                }
            }
        }
        return MidiasDosElementos(expansao.prompt, imagens, videos, tokens, tokensDosVideos)
    }

    private fun jsonDoElemento(e: ElementosDeGeracaoGuardadosNoAparelho.Elemento, comMiniatura: Boolean): org.json.JSONObject {
        val o = org.json.JSONObject()
            .put("id", e.id)
            .put("tipo", e.tipo)
            .put("rotulo", ElementosDeGeracaoNoPrompt.rotuloDoTipo(e.tipo))
            .put("nome", e.nome)
            .put("token", e.token)
            .put("descricao", e.descricao)
            .put("imagens", e.imagens.count { !it.ehVideo })
            .put("videos", e.imagens.count { it.ehVideo })
        if (comMiniatura) {
            val primeira = e.imagens.firstOrNull()?.let { runCatching { elementos?.arquivoDoQuadro(it)?.readBytes() }.getOrNull() }
            o.put("miniatura", primeira?.let { previewDataUrl(it) }.orEmpty())
        }
        return o
    }

    /** `{ok, itens:[{id,tipo,rotulo,nome,token,descricao,imagens,miniatura?}]}`. */
    fun listarElementosJson(comMiniaturas: Boolean): String {
        val repo = elementos ?: return RespostaJsonDaPonteDeGeracaoMcp.erro("Elementos indisponíveis.")
        val itens = org.json.JSONArray()
        repo.listar().forEach { itens.put(jsonDoElemento(it, comMiniaturas)) }
        val tipos = org.json.JSONArray()
        ElementosDeGeracaoNoPrompt.TIPOS.forEach { (id, rotulo) -> tipos.put(org.json.JSONObject().put("id", id).put("rotulo", rotulo)) }
        return org.json.JSONObject().put("ok", true).put("itens", itens).put("tipos", tipos)
            .put("limiteDeImagens", ElementosDeGeracaoNoPrompt.LIMITE_DE_IMAGENS)
            .put("limiteDeVideos", ElementosDeGeracaoNoPrompt.LIMITE_DE_VIDEOS).toString()
    }

    /** Todas as imagens de [id] (vídeo: o quadro), em prévia: `{ok, imagens:[{src, video}]}`. Só leitura. */
    fun imagensDoElementoJson(id: String): String {
        val repo = elementos ?: return RespostaJsonDaPonteDeGeracaoMcp.erro("Elementos indisponíveis.")
        val e = repo.obter(id) ?: return RespostaJsonDaPonteDeGeracaoMcp.erro("Esse elemento não existe mais.")
        val imagens = org.json.JSONArray()
        e.imagens.forEach { im ->
            val bytes = runCatching { repo.arquivoDoQuadro(im).readBytes() }.getOrNull() ?: return@forEach
            val src = previewDataUrl(bytes).takeIf { it.isNotEmpty() } ?: return@forEach
            imagens.put(org.json.JSONObject().put("src", src).put("video", im.ehVideo))
        }
        return org.json.JSONObject().put("ok", true).put("imagens", imagens).toString()
    }

    /** Começa um elemento novo: esvazia as imagens da tela de edição. */
    fun novoElemento(): String {
        idDoElementoEmEdicao = null
        limparReferencia(ElementosDeGeracaoNoPrompt.TIPO_ELEMENTO)
        return jsonDasReferencias(ElementosDeGeracaoNoPrompt.TIPO_ELEMENTO)
    }

    /** Abre [id] para editar: as imagens dele vão para a lista "elemento". `{ok, elemento, refs}`. */
    fun editarElemento(id: String): String {
        val repo = elementos ?: return RespostaJsonDaPonteDeGeracaoMcp.erro("Elementos indisponíveis.")
        val e = repo.obter(id) ?: return RespostaJsonDaPonteDeGeracaoMcp.erro("Esse elemento não existe mais.")
        val novas = e.imagens.mapNotNull { im ->
            val bytes = runCatching { repo.arquivoDoQuadro(im).readBytes() }.getOrNull() ?: return@mapNotNull null
            // Vídeo: o arquivo é o do próprio elemento (limpar a tela não pode apagá-lo).
            if (im.ehVideo) Referencia(bytes, im.nome, im.mime, repo.arquivoDa(im).takeIf { it.isFile } ?: return@mapNotNull null, im.duracaoMs, apagarAoLimpar = false)
            else Referencia(bytes, im.nome, im.mime)
        }
        val refs = synchronized(trava) {
            val lista = referencias(ElementosDeGeracaoNoPrompt.TIPO_ELEMENTO)
            lista.forEach(::apagarArquivoDoSlot)
            lista.clear()
            lista += novas
            idDoElementoEmEdicao = e.id
            jsonDasReferenciasLocked(ElementosDeGeracaoNoPrompt.TIPO_ELEMENTO)
        }
        return org.json.JSONObject().put("ok", true).put("elemento", jsonDoElemento(e, false))
            .put("refs", org.json.JSONObject(refs)).toString()
    }

    /** Grava o elemento aberto com as imagens que estão na tela. [json]: `{tipo, nome, descricao}`. */
    fun salvarElemento(json: String): String {
        val repo = elementos ?: return RespostaJsonDaPonteDeGeracaoMcp.erro("Elementos indisponíveis.")
        val o = runCatching { org.json.JSONObject(json) }.getOrNull()
            ?: return RespostaJsonDaPonteDeGeracaoMcp.erro("Pedido inválido.")
        val imagens = synchronized(trava) {
            referencias(ElementosDeGeracaoNoPrompt.TIPO_ELEMENTO).map {
                ElementosDeGeracaoGuardadosNoAparelho.MidiaParaSalvar(
                    it.bytes, it.nome, if (it.ehVideo) it.mime else mimeDaImagem(it.bytes), it.video, it.duracaoMs,
                )
            }
        }
        val resultado = repo.salvar(
            id = idDoElementoEmEdicao,
            tipo = o.optString("tipo"),
            nome = o.optString("nome"),
            descricao = o.optString("descricao"),
            imagens = imagens,
        )
        val salvo = resultado.getOrElse { return RespostaJsonDaPonteDeGeracaoMcp.erro(it.message ?: "Não deu para salvar.") }
        idDoElementoEmEdicao = salvo.id
        return org.json.JSONObject().put("ok", true).put("elemento", jsonDoElemento(salvo, false)).toString()
    }

    fun excluirElemento(id: String): Boolean {
        val ok = elementos?.excluir(id) == true
        if (ok && idDoElementoEmEdicao == id) novoElemento()
        return ok
    }

    fun nomeDoElemento(id: String): String? = elementos?.obter(id)?.nome

    private fun iniciarImagens(
        pedidoJson: String,
        aoCard: (String) -> Unit,
        aoTerminarCard: () -> Unit,
        refsFixas: List<Referencia>?,
        receitaExistente: ReceitaDeGeracaoMcp?,
    ): String {
        val pedido = when (val lido = PedidoDeGeracaoDeImagemViaMcpNaColecao.ler(pedidoJson)) {
            is ResultadoDoPedidoDeGeracaoDeImagemViaMcp.Recusado -> return RespostaJsonDaPonteDeGeracaoMcp.erro(lido.mensagem)
            is ResultadoDoPedidoDeGeracaoDeImagemViaMcp.Ok -> lido.pedido
        }
        // Vídeos de referência só servem ao gerador de vídeo.
        val refs = (refsFixas ?: synchronized(trava) { referencias(ReceitaDeGeracaoMcp.TIPO_IMAGEM).toList() })
            .filter { it.ehImagem }
        if (pedido.temReferencia && refs.isEmpty()) {
            return RespostaJsonDaPonteDeGeracaoMcp.erro(
                "Escolha a imagem de referência antes de gerar (vídeos só valem no gerador de vídeo).",
            )
        }
        if (pedido.temReferencia) {
            val limite = limiteDe(ReceitaDeGeracaoMcp.TIPO_IMAGEM, pedido.mcps, pedido.modelo)
            LimitesDeReferenciaDosModelos.excesso(limite, refs.size, 0)
                ?.let { return RespostaJsonDaPonteDeGeracaoMcp.erro(it) }
        }
        val listaRefs = if (pedido.temReferencia) refs.map { it.bytes to it.nome } else emptyList()
        val receita = receitaExistente ?: criarReceita(
            ReceitaDeGeracaoMcp.TIPO_IMAGEM,
            pedidoJson,
            if (pedido.temReferencia) refs else emptyList(),
        )
        val novos = cardsDeImagem.criar(
            quantidade = pedido.quantidade,
            mcps = pedido.mcps,
            modeloDoMcp = { pedido.modeloPara(it) },
            prompt = pedido.prompt,
            idDaReceita = receita?.id.orEmpty(),
        )
        val emitir: (CardDoPedidoDeVideoViaMcp, ImagemGeradaNaColecao?) -> Unit = { card, pronta ->
            aoCard("""{"ok":true,"card":${jsonDoCardDeImagem(card, pronta)}}""")
            if (card.status != Fila.STATUS_ENVIANDO && card.status != Fila.STATUS_GERANDO) aoTerminarCard()
        }
        for ((mcp, doMcp) in novos.groupBy { it.mcp }) {
            Thread {
                try {
                    gerarCardsDeImagemDoMcp(mcp, doMcp, pedido, listaRefs, emitir)
                } catch (e: Throwable) {
                    doMcp.forEach { card ->
                        val atual = cardsDeImagem.obter(card.id) ?: card
                        if (atual.status == Fila.STATUS_ENVIANDO || atual.status == Fila.STATUS_GERANDO) {
                            emitir(cardsDeImagem.atualizar(atual.copy(status = Fila.STATUS_FALHOU, mensagem = e.message ?: "Falha.")), null)
                        }
                    }
                }
            }.start()
        }
        return jsonDosCards(novos)
    }

    private fun gerarCardsDeImagemDoMcp(
        mcp: String,
        cards: List<CardDoPedidoDeVideoViaMcp>,
        pedido: PedidoDeGeracaoDeImagemViaMcpNaColecao,
        listaRefs: List<Pair<ByteArray, String>>,
        emitir: (CardDoPedidoDeVideoViaMcp, ImagemGeradaNaColecao?) -> Unit,
    ) {
        val falharTodos: (String) -> Unit = { msg ->
            cards.forEach { emitir(cardsDeImagem.atualizar(it.copy(status = Fila.STATUS_FALHOU, mensagem = msg)), null) }
        }
        mcpSemSessao(mcp)?.let { return falharTodos(it) }
        val modelo = pedido.modeloPara(mcp)
        if (mcp == PedidoDeGeracaoDeImagemViaMcpNaColecao.MCP_MAGNIFIC) {
            // Uma chamada com count = N; cada criação devolvida vira a tarefa de um card.
            val detalhe = detalheDoModeloMagnific(catalogoDeImagemDoMagnific.obter(), modelo)
            val ids = try {
                val refs = listaRefs.map { (bytes, nome) -> clienteMagnific.enviarArquivo(bytes, mimeDaImagem(bytes), nome) }
                clienteMagnific.pedirImagens(
                    prompt = pedido.prompt,
                    slug = modelo,
                    proporcao = AjusteDoPedidoAoModeloDoMagnific.proporcao(pedido.proporcao, detalhe?.proporcoes.orEmpty()),
                    resolucao = AjusteDoPedidoAoModeloDoMagnific.resolucao(pedido.resolucao, detalhe?.resolucoes.orEmpty()),
                    referencias = refs,
                    quantidade = cards.size,
                )
            } catch (e: Exception) {
                return falharTodos(e.message ?: "Falha ao pedir as imagens ao Magnific.")
            }
            cards.forEachIndexed { i, card ->
                val id = ids.getOrNull(i)
                if (id == null) {
                    emitir(cardsDeImagem.atualizar(card.copy(status = Fila.STATUS_FALHOU, mensagem = "O Magnific devolveu menos imagens.")), null)
                    return@forEachIndexed
                }
                val gerando = marcarImagemGerando(card, id, emitir)
                Thread {
                    val inicio = System.currentTimeMillis()
                    concluirCardDeImagem(
                        gerando,
                        clienteMagnific.esperarImagem(id),
                        inicio,
                        ClienteMcpDoMagnificParaGeracaoNoChromebrothers.TIMEOUT_IMAGEM_MS,
                        listaRefs,
                        emitir,
                    )
                }.start()
            }
            return
        }
        if (mcp == PedidoDeGeracaoDeImagemViaMcpNaColecao.MCP_TOPVIEW) {
            // Uma chamada por card; a tarefa (taskId + taskType) fica no card para o Verificar.
            val tarefas = LeituraDosModelosDeImagemDaConfiguracaoDoTopview.tarefasDe(catalogoDeImagemDoTopview.obter(), modelo)
            val escolha = when (
                val r = com.chromebrothers.navegador.regras.EscolhaDoPedidoDeImagemDoTopview.escolher(
                    tarefas, listaRefs.isNotEmpty(), pedido.proporcao, pedido.resolucao,
                )
            ) {
                is com.chromebrothers.navegador.regras.EscolhaDoPedidoDeImagemDoTopview.Resultado.Ok -> r.escolha
                is com.chromebrothers.navegador.regras.EscolhaDoPedidoDeImagemDoTopview.Resultado.Recusado -> return falharTodos(r.mensagem)
            }
            cards.forEach { card ->
                Thread {
                    var atual = card
                    var inicio = System.currentTimeMillis()
                    val resultado = clienteTopview.gerarImagem(
                        prompt = pedido.prompt,
                        modelo = modelo,
                        escolha = escolha,
                        referenciasLocais = listaRefs,
                        aoCriarTarefa = { taskId, taskType ->
                            atual = cardsDeImagem.atualizar(
                                card.copy(status = Fila.STATUS_GERANDO, idDaTarefa = taskId, detalheDaTarefa = taskType),
                            )
                            emitir(atual, null)
                            inicio = System.currentTimeMillis()
                        },
                    )
                    if (atual === card) atual = marcarImagemGerando(card, "", emitir)
                    concluirCardDeImagem(atual, resultado, inicio, ClienteMcpDoTopviewParaGeracaoNoChromebrothers.TIMEOUT_MS, listaRefs, emitir)
                }.start()
            }
            return
        }
        // Higgsfield e Sjinn: uma chamada por imagem, sem identificador para consultar depois.
        val ehSjinn = mcp == PedidoDeGeracaoDeImagemViaMcpNaColecao.MCP_SJINN
        cards.forEach { card ->
            Thread {
                val gerando = marcarImagemGerando(card, "", emitir)
                val inicio = System.currentTimeMillis()
                val resultado = if (ehSjinn) {
                    clienteSjinn.gerarImagem(
                        prompt = pedido.prompt,
                        modelo = modelo,
                        aspectRatio = pedido.proporcao,
                        resolution = pedido.resolucao,
                        referenciasLocais = listaRefs,
                    )
                } else {
                    cliente.gerarImagem(
                        prompt = pedido.prompt,
                        modelo = modelo,
                        referencias = listaRefs,
                        aspectRatio = pedido.proporcao,
                        resolution = pedido.resolucao,
                        quantidade = 1,
                    )
                }
                concluirCardDeImagem(gerando, resultado, inicio, ClienteMcpDoHiggsfieldParaGeracaoNoChatDoChromebrothers.TIMEOUT_MS, listaRefs, emitir)
            }.start()
        }
    }

    private fun marcarImagemGerando(
        card: CardDoPedidoDeVideoViaMcp,
        idDaTarefa: String,
        emitir: (CardDoPedidoDeVideoViaMcp, ImagemGeradaNaColecao?) -> Unit,
    ): CardDoPedidoDeVideoViaMcp {
        val gerando = cardsDeImagem.atualizar(card.copy(status = Fila.STATUS_GERANDO, idDaTarefa = idDaTarefa))
        emitir(gerando, null)
        return gerando
    }

    private fun concluirCardDeImagem(
        card: CardDoPedidoDeVideoViaMcp,
        resultado: ResultadoDaGeracaoMcpHiggsfield,
        inicioDaEsperaMs: Long,
        limiteMs: Long,
        listaRefs: List<Pair<ByteArray, String>>,
        emitir: (CardDoPedidoDeVideoViaMcp, ImagemGeradaNaColecao?) -> Unit,
    ) {
        when (resultado) {
            is ResultadoDaGeracaoMcpHiggsfield.Pronto -> guardarCardDeImagemPronto(card, resultado.bytes, listaRefs, emitir)
            is ResultadoDaGeracaoMcpHiggsfield.Erro -> {
                val status = Fila.statusAposErroDaEspera(
                    temTarefa = card.idDaTarefa.isNotBlank(),
                    decorridoMs = System.currentTimeMillis() - inicioDaEsperaMs,
                    limiteMs = limiteMs,
                )
                emitir(cardsDeImagem.atualizar(card.copy(status = status, mensagem = resultado.mensagem)), null)
            }
        }
    }

    private fun guardarCardDeImagemPronto(
        card: CardDoPedidoDeVideoViaMcp,
        bytes: ByteArray,
        listaRefs: List<Pair<ByteArray, String>>,
        emitir: (CardDoPedidoDeVideoViaMcp, ImagemGeradaNaColecao?) -> Unit,
    ) {
        val modeloGuardado = if (card.mcp == PedidoDeGeracaoDeImagemViaMcpNaColecao.MCP_HIGGSFIELD) {
            GeracaoDeImagemEVideoPeloHiggsfieldNoChat.resolverModeloImagem(card.modelo)
        } else {
            card.modelo
        }
        val guardada = gravacao.guardarImagemComMetadados(
            bytes = bytes,
            prompt = card.prompt,
            origem = card.mcp,
            modelo = modeloGuardado,
            refsBytes = listaRefs,
            idDaReceita = card.idDaReceita,
        )
        if (guardada == null) {
            emitir(
                cardsDeImagem.atualizar(
                    card.copy(status = Fila.STATUS_FALHOU, mensagem = "Gerei a imagem, mas não consegui salvar na biblioteca."),
                ),
                null,
            )
            return
        }
        val preview = previewDataUrl(bytes)
        val fileUrl = RespostaJsonDaPonteDeGeracaoMcp.fileUrlDeCaminho(guardada.caminhoArquivo)
        val pronta = ImagemGeradaNaColecao(guardada.id, fileUrl, preview, card.mcp)
        val atualizado = card.copy(
            status = Fila.STATUS_PRONTO,
            mensagem = "",
            idBiblioteca = guardada.id,
            fileUrl = fileUrl,
            caminhoMiniatura = salvarMiniaturaDoCard(card.id, preview),
        )
        emitir(cardsDeImagem.atualizar(atualizado), pronta)
    }

    fun listarCardsDeImagemJson(): String = jsonDosCardsGuardados(cardsDeImagem.listar())

    fun removerCardDeImagem(id: String): String {
        apagarMiniaturaDoCard(cardsDeImagem.obter(id))
        cardsDeImagem.remover(id)
        return """{"ok":true}"""
    }

    private val cardsDeImagemEmVerificacao = java.util.Collections.synchronizedSet(mutableSetOf<String>())

    /** Bloqueante (rede): uma consulta da criação do card (só Magnific tem identificador). */
    fun verificarCardDeImagem(id: String, aoCard: (String) -> Unit) {
        val original = cardsDeImagem.obter(id) ?: return
        if (!cardsDeImagemEmVerificacao.add(id)) return
        val emitir: (CardDoPedidoDeVideoViaMcp, ImagemGeradaNaColecao?) -> Unit = { c, p ->
            aoCard("""{"ok":true,"card":${jsonDoCardDeImagem(c, p)}}""")
        }
        try {
            val card = comTarefaRecuperada(original, TIPO_IMAGEM_NO_HIGGSFIELD, cardsDeImagem) { emitir(it, null) } ?: return
            val consulta = when (card.mcp) {
                PedidoDeGeracaoDeImagemViaMcpNaColecao.MCP_MAGNIFIC -> clienteMagnific.consultarCriacaoUmaVez(card.idDaTarefa)
                PedidoDeGeracaoDeImagemViaMcpNaColecao.MCP_TOPVIEW ->
                    clienteTopview.consultarImagemDaTarefaUmaVez(card.idDaTarefa, card.detalheDaTarefa)
                // job_status serve para imagem e vídeo (a URL do resultado aceita os dois).
                PedidoDeGeracaoDeImagemViaMcpNaColecao.MCP_HIGGSFIELD -> cliente.consultarVideoDoJobUmaVez(card.idDaTarefa)
                else -> ResultadoDaConsultaUnicaDoVideoGeradoViaMcpPeloIdDaTarefa.Falhou("Este serviço não permite consultar a imagem depois.")
            }
            when (consulta) {
                is ResultadoDaConsultaUnicaDoVideoGeradoViaMcpPeloIdDaTarefa.Pronto ->
                    guardarCardDeImagemPronto(card, consulta.bytes, refsDaReceita(card), emitir)
                ResultadoDaConsultaUnicaDoVideoGeradoViaMcpPeloIdDaTarefa.AindaGerando ->
                    emitir(
                        cardsDeImagem.atualizar(
                            card.copy(status = Fila.STATUS_DEMOROU, mensagem = "Ainda gerando. Tente de novo em instantes."),
                        ),
                        null,
                    )
                is ResultadoDaConsultaUnicaDoVideoGeradoViaMcpPeloIdDaTarefa.Falhou ->
                    emitir(cardsDeImagem.atualizar(card.copy(status = Fila.STATUS_FALHOU, mensagem = consulta.mensagem)), null)
            }
        } finally {
            cardsDeImagemEmVerificacao.remove(id)
        }
    }

    private fun jsonDoCardDeImagem(card: CardDoPedidoDeVideoViaMcp, pronta: ImagemGeradaNaColecao?): String =
        if (pronta == null) {
            Fila.jsonDoCard(card)
        } else {
            Fila.jsonDoCard(card, idBiblioteca = pronta.idBiblioteca, fileUrl = pronta.fileUrl, previewDataUrl = pronta.previewDataUrl)
        }

    private fun mimeDaImagem(bytes: ByteArray): String = when {
        bytes.size > 3 && bytes[0] == 0x89.toByte() && bytes[1] == 'P'.code.toByte() -> "image/png"
        bytes.size > 11 && String(bytes, 8, 4, Charsets.US_ASCII) == "WEBP" -> "image/webp"
        else -> "image/jpeg"
    }

    private fun mcpSemSessao(mcp: String): String? = when {
        mcp == PedidoDeGeracaoDeImagemViaMcpNaColecao.MCP_SJINN ->
            if (sessaoSjinn.temSessao()) null else SessaoDaContaSjinnNoAparelho.SEM_SESSAO
        mcp == PedidoDeGeracaoDeImagemViaMcpNaColecao.MCP_MAGNIFIC ->
            if (sessaoMagnific.temSessao()) null else SessaoDaContaMagnificNoAparelho.SEM_SESSAO
        mcp == PedidoDeGeracaoDeImagemViaMcpNaColecao.MCP_TOPVIEW ->
            if (sessaoTopview.temSessao()) null else GeracaoDeVideoPeloTopviewNoChat.SEM_SESSAO
        sessao.temSessao() -> null
        else -> GeracaoDeImagemEVideoPeloHiggsfieldNoChat.SEM_SESSAO
    }

    private fun nomeDoMcp(mcp: String): String = when (mcp) {
        PedidoDeGeracaoDeImagemViaMcpNaColecao.MCP_SJINN -> "Sjinn"
        PedidoDeGeracaoDeImagemViaMcpNaColecao.MCP_MAGNIFIC -> "Magnific"
        PedidoDeGeracaoDeImagemViaMcpNaColecao.MCP_TOPVIEW -> "Topview"
        else -> "Higgsfield"
    }

    fun listarCardsDeVideoJson(): String = jsonDosCardsGuardados(cardsDeVideo.listar())

    fun removerCardDeVideo(id: String): String {
        cardsDeVideo.remover(id)
        return """{"ok":true}"""
    }

    /**
     * Cria um card por vídeo esperado e devolve na hora `{ok, cards:[...]}`.
     * Cada card evolui em thread própria; [aoCard] recebe `{ok, card}` a cada mudança (em qualquer thread).
     */
    fun iniciarVideosPorCards(pedidoJson: String, aoCard: (String) -> Unit, aoTerminarCard: () -> Unit): String =
        iniciarVideosComElementos(pedidoJson, aoCard, aoTerminarCard)
            .also { lembrarModeloUsado(ReceitaDeGeracaoMcp.TIPO_VIDEO, pedidoJson, it) }

    private fun iniciarVideosComElementos(pedidoJson: String, aoCard: (String) -> Unit, aoTerminarCard: () -> Unit): String {
        val comElementos = aplicarElementos(ReceitaDeGeracaoMcp.TIPO_VIDEO, pedidoJson)
        val json = aplicarPapeis(ReceitaDeGeracaoMcp.TIPO_VIDEO, comElementos?.first ?: pedidoJson, comElementos?.second)
        return iniciarVideos(json, aoCard, aoTerminarCard, refsFixas = comElementos?.second, receitaExistente = null)
    }

    /**
     * Referências com papel (vindas de um plano do Estúdio): uma linha no fim do prompt para cada imagem,
     * na ordem em que vão para o modelo ("Imagem de referência 3: use somente a paleta…").
     * [refsFixas]: as finais, quando os elementos já as montaram; null = as do gerador.
     */
    private fun aplicarPapeis(tipo: String, pedidoJson: String, refsFixas: List<Referencia>?): String {
        val obj = runCatching { org.json.JSONObject(pedidoJson) }.getOrNull() ?: return pedidoJson
        val refs = refsFixas ?: if (obj.optBoolean("temReferencia")) synchronized(trava) { referencias(tipo).toList() } else emptyList()
        val papeis = refs.filter { it.ehImagem }.map { it.papel }
        val prompt = obj.optString("prompt")
        val novo = com.chromebrothers.navegador.regras.PapeisDasReferencias.comInstrucoes(prompt, papeis, filmeEmIngles(obj))
        if (novo == prompt) return pedidoJson
        return obj.put("prompt", novo).toString()
    }

    /** Uma imagem da prévia, na ordem em que vai para o modelo. [elemento]: token, se veio de um elemento. */
    class ImagemDaPrevia(
        val bytes: ByteArray,
        val nome: String,
        val papel: com.chromebrothers.navegador.regras.PapelDaReferencia?,
        val elemento: String,
        /** Já estava no gerador (não veio do plano). */
        val doGerador: Boolean,
        /** Vai como vídeo de referência inteiro ([bytes] = um quadro dele). */
        val video: Boolean = false,
    )

    class PreviaDaGeracao(val prompt: String, val imagens: List<ImagemDaPrevia>, val modelo: String, val mcps: List<String>)

    /**
     * O que um plano do Estúdio mandaria ao gerador [tipo], sem mudar nada: as mesmas contas do Gerar
     * ([usarReferenciasDoPlano] + elementos + papéis), com o modelo e os MCPs escolhidos agora no gerador.
     * Lê disco: fora da thread principal.
     */
    fun previaDoPlano(
        tipo: String,
        prompt: String,
        itens: List<Triple<File, String, com.chromebrothers.navegador.regras.PapelDaReferencia>>?,
        substituir: Boolean,
        ingles: Boolean = false,
        videoDoAnterior: File? = null,
    ): PreviaDaGeracao {
        val ehVideo = tipo == ReceitaDeGeracaoMcp.TIPO_VIDEO
        val doPlano = itens.orEmpty().mapNotNull { (arquivo, nome, papel) ->
            val bytes = runCatching { arquivo.readBytes() }.getOrNull()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            ImagemDaPrevia(bytes, nome.ifBlank { arquivo.name }, papel, "", doGerador = false)
        }
        val atuais = synchronized(trava) {
            referencias(tipo).filter { it.ehImagem }.map { ImagemDaPrevia(it.bytes, it.nome, it.papel, "", doGerador = true) }
        }
        val modelo = if (ehVideo) modeloDoVideoAtual else modeloDaImagemAtual
        val mcps = if (ehVideo) mcpsDoVideoAtual else mcpsDaImagemAtual
        val limite = limiteAtual(tipo)
        // As do gerador que ficam; as do plano entram (o quadro inicial na frente).
        val slots = if (itens == null) {
            atuais
        } else {
            val ficam = if (substituir) emptyList() else atuais.filter { it.papel == null }
            val inicio = doPlano.filter { it.papel == com.chromebrothers.navegador.regras.PapelDaReferencia.QUADRO_INICIAL }
            (inicio + ficam + (doPlano - inicio.toSet())).take(LimitesDeReferenciaDosModelos.TETO)
        }
        // Elementos citados: as imagens deles vão antes das do gerador; os vídeos (se o modelo aceita) depois.
        // O fim do vídeo anterior (continua e corta) vai como vídeo, se o modelo aceita.
        val videoDoPlano = videoDoAnterior?.takeIf { ehVideo && limite.videos > 0 && it.isFile }
            ?.let { v -> quadroDoVideo(v)?.let { ImagemDaPrevia(it, v.name, null, "", doGerador = false, video = true) } }
        val m = midiasDosElementos(tipo, prompt, limite, slots.size, if (videoDoPlano != null) 1 else 0, ingles)
        val texto = m?.prompt ?: prompt
        val dosElementos = m?.imagens.orEmpty().mapIndexed { i, r -> ImagemDaPrevia(r.bytes, r.nome, null, m!!.tokens[i], doGerador = false) }
        val videosDosElementos = m?.videos.orEmpty().mapIndexed { i, r ->
            ImagemDaPrevia(r.bytes, r.nome, null, m!!.tokensDosVideos[i], doGerador = false, video = true)
        }
        val imagens = dosElementos + slots
        val final = com.chromebrothers.navegador.regras.PapeisDasReferencias.comInstrucoes(texto, imagens.map { it.papel }, ingles)
        return PreviaDaGeracao(final, imagens + listOfNotNull(videoDoPlano) + videosDosElementos, modelo, mcps)
    }

    /**
     * Gerar um plano do Estúdio: as referências do plano (com papel) tomam o lugar das do gerador [tipo].
     * Devolve o JSON das referências (como [jsonDasReferencias]). Lê disco: fora da thread principal.
     */
    fun usarReferenciasDoPlano(
        tipo: String,
        itens: List<Triple<File, String, com.chromebrothers.navegador.regras.PapelDaReferencia>>,
        substituir: Boolean = true,
        /** Continua e corta: o fim do vídeo anterior, como vídeo de referência (o arquivo passa a ser do slot). */
        videoDoAnterior: File? = null,
    ): String {
        val imagens = itens.mapNotNull { (arquivo, nome, papel) ->
            val bytes = runCatching { arquivo.readBytes() }.getOrNull()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            Referencia(bytes, nome.ifBlank { arquivo.name }, mimeDaImagem(bytes), papel = papel)
        }
        val video = videoDoAnterior?.takeIf { it.isFile && limiteAtual(tipo).videos > 0 }?.let { v ->
            quadroDoVideo(v)?.let { Referencia(it, v.name, "video/mp4", v, duracaoDoVideo(v)) }
        }
        if (video == null) videoDoAnterior?.let { runCatching { it.delete() } }
        val novas = imagens + listOfNotNull(video)
        synchronized(trava) {
            val referencias = referencias(tipo)
            // Sem substituir: ficam as do gerador, menos as que vieram de outro plano (as que têm papel).
            val sair = if (substituir) referencias.toList() else referencias.filter { it.papel != null }
            sair.forEach(::apagarArquivoDoSlot)
            referencias.removeAll(sair)
            val inicio = novas.filter { it.papel == com.chromebrothers.navegador.regras.PapelDaReferencia.QUADRO_INICIAL }
            referencias.addAll(0, inicio)
            referencias += novas - inicio.toSet()
            while (referencias.size > LimitesDeReferenciaDosModelos.TETO) apagarArquivoDoSlot(referencias.removeAt(referencias.lastIndex))
            return jsonDasReferenciasLocked(tipo)
        }
    }

    private fun iniciarVideos(
        pedidoJson: String,
        aoCard: (String) -> Unit,
        aoTerminarCard: () -> Unit,
        refsFixas: List<Referencia>?,
        receitaExistente: ReceitaDeGeracaoMcp?,
    ): String {
        val pedido = when (val lido = PedidoDeGeracaoDeVideoViaMcpNaColecao.ler(pedidoJson)) {
            is ResultadoDoPedidoDeGeracaoDeVideoViaMcp.Recusado -> return RespostaJsonDaPonteDeGeracaoMcp.erro(lido.mensagem)
            is ResultadoDoPedidoDeGeracaoDeVideoViaMcp.Ok -> lido.pedido
        }
        val refs = refsFixas ?: synchronized(trava) { referencias(ReceitaDeGeracaoMcp.TIPO_VIDEO).toList() }
        if (pedido.temReferencia && refs.isEmpty()) {
            return RespostaJsonDaPonteDeGeracaoMcp.erro("Escolha a imagem de referência antes de gerar.")
        }
        val refsUsadas = if (pedido.temReferencia) refs else emptyList()
        val imagens = refsUsadas.filter { it.ehImagem }.map { it.bytes to it.nome }
        val videosDoSlot = refsUsadas.filter { it.ehVideo }.mapNotNull { it.video }
        val audiosDoSlot = refsUsadas.filter { it.ehAudio }.mapNotNull { it.video }
        if (videosDoSlot.any { !it.isFile }) {
            return RespostaJsonDaPonteDeGeracaoMcp.erro("Um vídeo de referência sumiu do aparelho. Tire e escolha de novo.")
        }
        if (audiosDoSlot.any { !it.isFile }) {
            return RespostaJsonDaPonteDeGeracaoMcp.erro("Um áudio de referência sumiu do aparelho. Tire e escolha de novo.")
        }
        val modelosLocais = pedido.mcps.associateWith { modeloLocalParaMcp(pedido.modelo, it) }
        val limite = limiteDe(ReceitaDeGeracaoMcp.TIPO_VIDEO, pedido.mcps, pedido.modelo)
        ReferenciaDeVideoNaGeracaoMcp.validar(
            refsUsadas.filter { it.ehVideo }.map { it.duracaoMs },
            pedido.mcps,
            pedido.modelo,
            limite.videos.coerceAtLeast(1),
            limite.faixaDosVideos,
        )?.let { return RespostaJsonDaPonteDeGeracaoMcp.erro(it) }
        LimitesDeReferenciaDosModelos.excesso(limite.copy(videos = Int.MAX_VALUE), imagens.size, 0, audiosDoSlot.size)
            ?.let { return RespostaJsonDaPonteDeGeracaoMcp.erro(it) }
        LimitesDeReferenciaDosModelos.erroDeDuracao(refsUsadas.filter { it.ehAudio }.map { it.duracaoMs }, limite.faixaDosAudios, "áudio")
            ?.let { return RespostaJsonDaPonteDeGeracaoMcp.erro(it) }
        // Metadados da biblioteca: imagens + um quadro de cada vídeo de referência.
        val listaRefs = refsUsadas.filterNot { it.ehAudio }.map { it.bytes to it.nome }
        val receita = receitaExistente ?: criarReceita(ReceitaDeGeracaoMcp.TIPO_VIDEO, pedidoJson, refsUsadas)
        // Os vídeos saem da cópia permanente da receita: o slot em cache pode ser limpo durante a geração.
        val videosDaReceita = receita?.refs.orEmpty().filter { it.ehVideo }.mapNotNull { receitas.arquivoDaRef(it.nomeDoArquivo) }
        val videos = if (videosDaReceita.size == videosDoSlot.size) videosDaReceita else videosDoSlot
        val audiosDaReceita = receita?.refs.orEmpty().filter { it.ehAudio }.mapNotNull { receitas.arquivoDaRef(it.nomeDoArquivo) }
        val audios = if (audiosDaReceita.size == audiosDoSlot.size) audiosDaReceita else audiosDoSlot
        val quantidade = pedido.quantidade.coerceIn(1, PedidoDeGeracaoDeVideoViaMcpNaColecao.QUANTIDADE_MAXIMA)
        val novos = cardsDeVideo.criar(
            quantidade = quantidade,
            mcps = pedido.mcps,
            modeloDoMcp = { modeloLocalParaMcp(pedido.modelo, it) },
            prompt = pedido.prompt,
            idDaReceita = receita?.id.orEmpty(),
        )
        val emitir: (CardDoPedidoDeVideoViaMcp, VideoHiggsfieldGuardado?) -> Unit = { card, guardado ->
            aoCard("""{"ok":true,"card":${jsonDoCard(card, guardado)}}""")
            if (card.status != Fila.STATUS_ENVIANDO && card.status != Fila.STATUS_GERANDO) aoTerminarCard()
        }
        for ((mcp, doMcp) in novos.groupBy { it.mcp }) {
            val local = pedido.copy(mcps = listOf(mcp), modelo = modelosLocais.getValue(mcp))
            Thread {
                try {
                    gerarCardsDoMcp(mcp, doMcp, local, imagens, videos, audios, listaRefs, emitir)
                } catch (e: Throwable) {
                    doMcp.forEach { card ->
                        val atual = cardsDeVideo.obter(card.id) ?: card
                        if (atual.status == Fila.STATUS_ENVIANDO || atual.status == Fila.STATUS_GERANDO) {
                            emitir(cardsDeVideo.atualizar(atual.copy(status = Fila.STATUS_FALHOU, mensagem = e.message ?: "Falha.")), null)
                        }
                    }
                }
            }.start()
        }
        return jsonDosCards(novos)
    }

    private fun gerarCardsDoMcp(
        mcp: String,
        cards: List<CardDoPedidoDeVideoViaMcp>,
        pedido: PedidoDeGeracaoDeVideoViaMcpNaColecao,
        imagens: List<Pair<ByteArray, String>>,
        videos: List<File>,
        audios: List<File>,
        listaRefs: List<Pair<ByteArray, String>>,
        emitir: (CardDoPedidoDeVideoViaMcp, VideoHiggsfieldGuardado?) -> Unit,
    ) {
        val falharTodos: (String) -> Unit = { msg ->
            cards.forEach { emitir(cardsDeVideo.atualizar(it.copy(status = Fila.STATUS_FALHOU, mensagem = msg)), null) }
        }
        if (audios.isNotEmpty() && mcp !in MCPS_QUE_RECEBEM_AUDIO) {
            return falharTodos("${nomeDoMcp(mcp)} não recebe áudio de referência pelo app.")
        }
        when (mcp) {
            PedidoDeGeracaoDeVideoViaMcpNaColecao.MCP_HIGGSFIELD -> {
                if (!sessao.temSessao()) return falharTodos(GeracaoDeImagemEVideoPeloHiggsfieldNoChat.SEM_SESSAO)
                val modelo = GeracaoDeImagemEVideoPeloHiggsfieldNoChat.resolverModeloVideo(pedido.modelo)
                val mediaIds = when (val up = cliente.enviarReferenciasDeVideo(imagens, videos, audios)) {
                    is ResultadoDoUploadDeReferenciasHiggsfield.Erro -> return falharTodos(up.mensagem)
                    is ResultadoDoUploadDeReferenciasHiggsfield.Ok -> up.mediaIds
                }
                val extras = ReferenciaDeVideoNaGeracaoMcp.parametrosExtrasDoHiggsfield(modelo, videos.isNotEmpty())
                cards.forEach { card ->
                    Thread {
                        val criado = cliente.criarJobDeVideo(
                            prompt = pedido.prompt,
                            modelo = modelo,
                            aspectRatio = pedido.proporcao,
                            resolution = pedido.resolucao,
                            duracaoSegundos = pedido.duracaoSegundos,
                            mediaIds = mediaIds,
                            parametrosExtras = extras,
                        )
                        when (criado) {
                            is ResultadoDaCriacaoDeJobHiggsfield.Erro ->
                                emitir(cardsDeVideo.atualizar(card.copy(status = Fila.STATUS_FALHOU, mensagem = criado.mensagem)), null)
                            is ResultadoDaCriacaoDeJobHiggsfield.Criado -> {
                                val gerando = marcarGerando(card, criado.jobId, "", emitir)
                                val inicio = System.currentTimeMillis()
                                concluirCard(
                                    gerando,
                                    cliente.aguardarEBaixarVideoDoJob(criado.jobId),
                                    inicio,
                                    ClienteMcpDoHiggsfieldParaGeracaoNoChatDoChromebrothers.TIMEOUT_MS,
                                    listaRefs,
                                    emitir,
                                )
                            }
                        }
                    }.start()
                }
            }
            PedidoDeGeracaoDeVideoViaMcpNaColecao.MCP_SJINN -> {
                if (!sessaoSjinn.temSessao()) return falharTodos(SessaoDaContaSjinnNoAparelho.SEM_SESSAO)
                cards.forEach { card ->
                    Thread {
                        var atual = card
                        var inicio = System.currentTimeMillis()
                        val resultado = clienteSjinn.gerarVideo(
                            prompt = pedido.prompt,
                            modelo = pedido.modelo,
                            aspectRatio = pedido.proporcao,
                            resolution = pedido.resolucao,
                            duracaoSegundos = pedido.duracaoSegundos,
                            referenciasLocais = imagens,
                            videosLocais = videos,
                            audiosLocais = audios,
                            aoCriarTarefa = { taskId, urls ->
                                atual = marcarGerando(card, taskId, urls.joinToString("\n"), emitir)
                                inicio = System.currentTimeMillis()
                            },
                        )
                        concluirCard(atual, resultado, inicio, ClienteApiDoSjinnParaGeracaoDeImagemNoChromebrothers.TIMEOUT_MS, listaRefs, emitir)
                    }.start()
                }
            }
            PedidoDeGeracaoDeVideoViaMcpNaColecao.MCP_TOPVIEW -> {
                if (!sessaoTopview.temSessao()) return falharTodos(GeracaoDeVideoPeloTopviewNoChat.SEM_SESSAO)
                cards.forEach { card ->
                    Thread {
                        var atual = card
                        var inicio = System.currentTimeMillis()
                        val resultado = clienteTopview.gerarVideo(
                            prompt = pedido.prompt,
                            modelo = pedido.modelo,
                            aspectRatio = pedido.proporcao,
                            resolution = pedido.resolucao,
                            duracaoSegundos = pedido.duracaoSegundos,
                            referenciasLocais = imagens,
                            videosLocais = videos,
                            aoCriarTarefa = { taskId, taskType ->
                                atual = marcarGerando(card, taskId, taskType, emitir)
                                inicio = System.currentTimeMillis()
                            },
                        )
                        concluirCard(atual, resultado, inicio, ClienteMcpDoTopviewParaGeracaoNoChromebrothers.TIMEOUT_MS, listaRefs, emitir)
                    }.start()
                }
            }
            PedidoDeGeracaoDeVideoViaMcpNaColecao.MCP_MAGNIFIC -> {
                if (!sessaoMagnific.temSessao()) return falharTodos(SessaoDaContaMagnificNoAparelho.SEM_SESSAO)
                val detalhe = detalheDoModeloMagnific(catalogoDeVideoDoMagnific.obter(), pedido.modelo)
                // Referências enviadas uma vez e usadas por todos os cards deste pedido.
                audios.firstOrNull { it.extension.lowercase() !in setOf("mp3", "wav") }?.let {
                    return falharTodos("O Magnific só aceita áudio em mp3 ou wav (${it.extension}).")
                }
                val (idsImagens, idsVideos) = try {
                    imagens.map { (bytes, nome) -> clienteMagnific.enviarArquivo(bytes, mimeDaImagem(bytes), nome) } to
                        videos.map { clienteMagnific.enviarVideo(it) }
                } catch (e: Exception) {
                    return falharTodos(e.message ?: "Falha ao enviar as referências ao Magnific.")
                }
                val idsAudios = try {
                    audios.map { clienteMagnific.enviarAudio(it) }
                } catch (e: Exception) {
                    return falharTodos(e.message ?: "Falha ao enviar o áudio ao Magnific.")
                }
                cards.forEach { card ->
                    Thread {
                        var atual = card
                        var inicio = System.currentTimeMillis()
                        val resultado = clienteMagnific.gerarVideo(
                            prompt = pedido.prompt,
                            slug = pedido.modelo,
                            duracao = AjusteDoPedidoAoModeloDoMagnific.duracao(pedido.duracaoSegundos, detalhe?.duracoes.orEmpty()),
                            proporcao = AjusteDoPedidoAoModeloDoMagnific.proporcao(pedido.proporcao, detalhe?.proporcoes.orEmpty()),
                            resolucao = AjusteDoPedidoAoModeloDoMagnific.resolucao(pedido.resolucao, detalhe?.resolucoes.orEmpty()),
                            imagens = idsImagens,
                            videos = idsVideos,
                            imagemComoReferencia = detalhe?.aceitaImagem ?: true,
                            audios = idsAudios,
                            aoCriarTarefa = { id ->
                                atual = marcarGerando(card, id, "", emitir)
                                inicio = System.currentTimeMillis()
                            },
                        )
                        concluirCard(atual, resultado, inicio, ClienteMcpDoMagnificParaGeracaoNoChromebrothers.TIMEOUT_MS, listaRefs, emitir)
                    }.start()
                }
            }
            PedidoDeGeracaoDeVideoViaMcpNaColecao.MCP_VIVIX -> {
                if (!sessaoVivix.temSessao()) return falharTodos(SessaoDaContaVivixNoAparelho.SEM_SESSAO)
                cards.forEach { card ->
                    Thread {
                        var atual = card
                        var inicio = System.currentTimeMillis()
                        val resultado = clienteVivix.gerarVideo(
                            prompt = pedido.prompt,
                            modelo = pedido.modelo,
                            aspectRatio = pedido.proporcao,
                            resolution = pedido.resolucao,
                            duracaoSegundos = pedido.duracaoSegundos,
                            referenciasLocais = imagens,
                            videosLocais = videos,
                            aoCriarTarefa = { jobId ->
                                atual = marcarGerando(card, jobId, "", emitir)
                                inicio = System.currentTimeMillis()
                            },
                        )
                        concluirCard(atual, resultado, inicio, ClienteApiDoVivixParaGeracaoDeVideoNoChromebrothers.TIMEOUT_MS, listaRefs, emitir)
                    }.start()
                }
            }
            else -> falharTodos("MCP não suportado para vídeo: $mcp")
        }
    }

    private fun marcarGerando(
        card: CardDoPedidoDeVideoViaMcp,
        idDaTarefa: String,
        detalhe: String,
        emitir: (CardDoPedidoDeVideoViaMcp, VideoHiggsfieldGuardado?) -> Unit,
    ): CardDoPedidoDeVideoViaMcp {
        val gerando = cardsDeVideo.atualizar(
            card.copy(status = Fila.STATUS_GERANDO, idDaTarefa = idDaTarefa, detalheDaTarefa = detalhe),
        )
        emitir(gerando, null)
        return gerando
    }

    private fun concluirCard(
        card: CardDoPedidoDeVideoViaMcp,
        resultado: ResultadoDaGeracaoMcpHiggsfield,
        inicioDaEsperaMs: Long,
        limiteMs: Long,
        listaRefs: List<Pair<ByteArray, String>>,
        emitir: (CardDoPedidoDeVideoViaMcp, VideoHiggsfieldGuardado?) -> Unit,
    ) {
        when (resultado) {
            is ResultadoDaGeracaoMcpHiggsfield.Pronto -> guardarCardPronto(card, resultado.bytes, listaRefs, emitir)
            is ResultadoDaGeracaoMcpHiggsfield.Erro -> {
                val status = Fila.statusAposErroDaEspera(
                    temTarefa = card.idDaTarefa.isNotBlank(),
                    decorridoMs = System.currentTimeMillis() - inicioDaEsperaMs,
                    limiteMs = limiteMs,
                )
                emitir(cardsDeVideo.atualizar(card.copy(status = status, mensagem = resultado.mensagem)), null)
            }
        }
    }

    private fun guardarCardPronto(
        card: CardDoPedidoDeVideoViaMcp,
        bytes: ByteArray,
        listaRefs: List<Pair<ByteArray, String>>,
        emitir: (CardDoPedidoDeVideoViaMcp, VideoHiggsfieldGuardado?) -> Unit,
    ) {
        val guardado = gravacao.guardarVideoComMetadados(
            bytes = bytes,
            prompt = card.prompt,
            origem = card.mcp,
            modelo = card.modelo,
            refsBytes = listaRefs,
            idDaReceita = card.idDaReceita,
        )
        if (guardado == null) {
            emitir(
                cardsDeVideo.atualizar(
                    card.copy(status = Fila.STATUS_FALHOU, mensagem = "Gerei o vídeo, mas não consegui salvar na biblioteca."),
                ),
                null,
            )
            return
        }
        val atualizado = card.copy(
            status = Fila.STATUS_PRONTO,
            mensagem = "",
            idBiblioteca = guardado.id,
            fileUrl = RespostaJsonDaPonteDeGeracaoMcp.fileUrlDeCaminho(guardado.caminhoArquivo),
            caminhoMiniatura = guardado.caminhoMiniatura.orEmpty(),
        )
        emitir(cardsDeVideo.atualizar(atualizado), guardado)
    }

    private val cardsEmVerificacao = java.util.Collections.synchronizedSet(mutableSetOf<String>())

    /** Bloqueante (rede): uma consulta da tarefa do card; o resultado sai por [aoCard]. */
    fun verificarCardDeVideo(id: String, aoCard: (String) -> Unit) {
        val original = cardsDeVideo.obter(id) ?: return
        if (!cardsEmVerificacao.add(id)) return
        val emitir: (CardDoPedidoDeVideoViaMcp, VideoHiggsfieldGuardado?) -> Unit = { c, g ->
            aoCard("""{"ok":true,"card":${jsonDoCard(c, g)}}""")
        }
        try {
            val card = comTarefaRecuperada(original, TIPO_VIDEO_NO_HIGGSFIELD, cardsDeVideo) { emitir(it, null) } ?: return
            val consulta = when (card.mcp) {
                PedidoDeGeracaoDeVideoViaMcpNaColecao.MCP_HIGGSFIELD -> cliente.consultarVideoDoJobUmaVez(card.idDaTarefa)
                PedidoDeGeracaoDeVideoViaMcpNaColecao.MCP_SJINN -> clienteSjinn.consultarVideoDaTarefaUmaVez(
                    card.idDaTarefa,
                    card.detalheDaTarefa.lines().map { it.trim() }.filter { it.isNotEmpty() }.toSet(),
                )
                PedidoDeGeracaoDeVideoViaMcpNaColecao.MCP_TOPVIEW ->
                    clienteTopview.consultarVideoDaTarefaUmaVez(card.idDaTarefa, card.detalheDaTarefa)
                PedidoDeGeracaoDeVideoViaMcpNaColecao.MCP_MAGNIFIC ->
                    clienteMagnific.consultarCriacaoUmaVez(card.idDaTarefa)
                PedidoDeGeracaoDeVideoViaMcpNaColecao.MCP_VIVIX ->
                    clienteVivix.consultarVideoDoJobUmaVez(card.idDaTarefa)
                else -> ResultadoDaConsultaUnicaDoVideoGeradoViaMcpPeloIdDaTarefa.Falhou("MCP desconhecido: ${card.mcp}")
            }
            when (consulta) {
                is ResultadoDaConsultaUnicaDoVideoGeradoViaMcpPeloIdDaTarefa.Pronto ->
                    guardarCardPronto(card, consulta.bytes, refsDaReceita(card), emitir)
                ResultadoDaConsultaUnicaDoVideoGeradoViaMcpPeloIdDaTarefa.AindaGerando ->
                    emitir(
                        cardsDeVideo.atualizar(
                            card.copy(status = Fila.STATUS_DEMOROU, mensagem = "Ainda gerando. Tente de novo em alguns minutos."),
                        ),
                        null,
                    )
                is ResultadoDaConsultaUnicaDoVideoGeradoViaMcpPeloIdDaTarefa.Falhou ->
                    emitir(cardsDeVideo.atualizar(card.copy(status = Fila.STATUS_FALHOU, mensagem = consulta.mensagem)), null)
            }
        } finally {
            cardsEmVerificacao.remove(id)
        }
    }

    private fun jsonDoCard(card: CardDoPedidoDeVideoViaMcp, guardado: VideoHiggsfieldGuardado?): String =
        if (guardado == null) {
            Fila.jsonDoCard(card)
        } else {
            Fila.jsonDoCard(
                card,
                idBiblioteca = guardado.id,
                fileUrl = RespostaJsonDaPonteDeGeracaoMcp.fileUrlDeCaminho(guardado.caminhoArquivo),
                previewDataUrl = previewDataUrlDeArquivoJpeg(guardado.caminhoMiniatura),
            )
        }

    private fun jsonDosCards(cards: List<CardDoPedidoDeVideoViaMcp>): String =
        """{"ok":true,"cards":[${cards.joinToString(",") { Fila.jsonDoCard(it) }}]}"""

    // ---- "Usar de novo" e "Tentar de novo" ----

    /** Preenchimento pendente por tipo, para o componente buscar ao abrir (fluxo vindo do ⓘ da gaveta). */
    private val preenchimentosPendentes = java.util.concurrent.ConcurrentHashMap<String, String>()

    fun tipoDaReceita(idDaReceita: String): String? = receitas.obter(idDaReceita)?.tipo

    fun guardarParaPreencher(tipo: String, json: String) {
        preenchimentosPendentes[tipo] = json
    }

    /** Entrega (uma vez) o preenchimento guardado para o tipo do componente. */
    fun receitaParaPreencher(tipo: String): String =
        preenchimentosPendentes.remove(tipo.trim().lowercase()) ?: """{"ok":false}"""

    /**
     * Recoloca as refs da receita nos slots e devolve `{ok, tipo, pedido, refs, avisos}`
     * para o componente preencher prompt, MCPs, modelo e parâmetros. Não gera nada.
     */
    fun prepararReceitaParaPreencher(idDaReceita: String): String {
        val receita = receitas.obter(idDaReceita)
            ?: return RespostaJsonDaPonteDeGeracaoMcp.erro("Não achei a receita deste pedido.")
        val avisos = mutableListOf<String>()
        val refs = referenciasDaReceita(receita, avisos)
        val pedido = runCatching { org.json.JSONObject(receita.pedidoJson) }.getOrElse { org.json.JSONObject() }
        return jsonDePreencher(receita.tipo, pedido, refs, avisos)
    }

    /**
     * "Usar de novo" num card do gerador: com receita, ela inteira; sem receita (card antigo),
     * o prompt, o MCP e o modelo que o próprio card guarda.
     */
    fun prepararPreenchimentoDoCard(tipo: String, idDoCard: String): String {
        val cards = if (tipo == ReceitaDeGeracaoMcp.TIPO_VIDEO) cardsDeVideo else cardsDeImagem
        val card = cards.obter(idDoCard) ?: return RespostaJsonDaPonteDeGeracaoMcp.erro("Card não encontrado.")
        if (card.idDaReceita.isNotBlank() && receitas.obter(card.idDaReceita) != null) {
            return prepararReceitaParaPreencher(card.idDaReceita)
        }
        return prepararReceitaParcial(
            tipo,
            card.prompt,
            card.mcp,
            card.modelo,
            emptyList(),
            aviso = "Este pedido é de antes das receitas: parâmetros e referências não foram guardados.",
        )
    }

    /** Item de antes das receitas: usa o prompt, a origem, o modelo e as imagens de referência que ele guardou. */
    fun prepararReceitaParcial(
        tipo: String,
        prompt: String,
        origem: String,
        modelo: String,
        imagens: List<File>,
        aviso: String = "Este item é de antes das receitas: parâmetros e vídeos de referência não foram guardados.",
    ): String {
        val avisos = listOf(aviso).filter { it.isNotBlank() }.toMutableList()
        val refs = imagens.mapNotNull { arquivo ->
            val bytes = runCatching { arquivo.readBytes() }.getOrNull()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            Referencia(bytes, arquivo.name, mimeDaImagem(bytes))
        }
        val pedido = org.json.JSONObject().put("prompt", prompt).put("temReferencia", refs.isNotEmpty())
        val mcp = origem.trim().lowercase()
        if (mcp.isNotEmpty()) pedido.put("mcps", org.json.JSONArray(listOf(mcp))).put("mcp", mcp)
        if (modelo.isNotBlank()) pedido.put("modelo", modelo)
        return jsonDePreencher(tipo, pedido, refs, avisos)
    }

    private fun jsonDePreencher(
        tipo: String,
        pedido: org.json.JSONObject,
        refs: List<Referencia>,
        avisos: MutableList<String>,
    ): String {
        val usadas = if (tipo == ReceitaDeGeracaoMcp.TIPO_IMAGEM) {
            refs.filter { it.ehImagem }.also {
                if (it.size < refs.size) avisos += "Vídeos e áudios de referência só valem no gerador de vídeo."
            }
        } else {
            refs
        }
        val refsJson = synchronized(trava) {
            val referencias = referencias(tipo)
            referencias.forEach(::apagarArquivoDoSlot)
            referencias.clear()
            referencias += usadas.take(LimitesDeReferenciaDosModelos.TETO)
            jsonDasReferenciasLocked(tipo)
        }
        return org.json.JSONObject()
            .put("ok", true)
            .put("tipo", tipo)
            .put("pedido", pedido)
            .put("refs", org.json.JSONObject(refsJson))
            .put("avisos", org.json.JSONArray(avisos))
            .toString()
    }

    /** Refs da receita como slots; as que sumiram do disco viram aviso. */
    private fun referenciasDaReceita(receita: ReceitaDeGeracaoMcp, avisos: MutableList<String>): List<Referencia> =
        receita.refs.mapNotNull { ref ->
            if (ref.ehAudio) {
                val audio = receitas.arquivoDaRef(ref.nomeDoArquivo)
                if (audio == null) {
                    avisos += "Referência não encontrada: ${ref.nome.ifBlank { "áudio" }}."
                    return@mapNotNull null
                }
                return@mapNotNull Referencia(
                    iconeDoAudio, ref.nome.ifBlank { audio.name }, mimeDoAudio(audio.name), audio, ref.duracaoMs, apagarAoLimpar = false,
                )
            }
            if (ref.ehVideo) {
                val video = receitas.arquivoDaRef(ref.nomeDoArquivo)
                if (video == null) {
                    avisos += "Referência não encontrada: ${ref.nome.ifBlank { "vídeo" }}."
                    return@mapNotNull null
                }
                val quadro = receitas.arquivoDaRef(ref.nomeDoQuadro)?.let { runCatching { it.readBytes() }.getOrNull() }
                    ?: ByteArray(0)
                Referencia(
                    quadro, ref.nome.ifBlank { video.name }, "video/mp4", video, ref.duracaoMs, apagarAoLimpar = false,
                    papel = com.chromebrothers.navegador.regras.PapelDaReferencia.de(ref.papel),
                )
            } else {
                val bytes = receitas.arquivoDaRef(ref.nomeDoArquivo)?.let { runCatching { it.readBytes() }.getOrNull() }
                if (bytes == null || bytes.isEmpty()) {
                    avisos += "Referência não encontrada: ${ref.nome.ifBlank { "imagem" }}."
                    return@mapNotNull null
                }
                Referencia(
                    bytes, ref.nome.ifBlank { "referencia.${ref.extensao}" }, mimeDaImagem(bytes),
                    papel = com.chromebrothers.navegador.regras.PapelDaReferencia.de(ref.papel),
                )
            }
        }

    /** Card com falha: reenvia a mesma receita só para o MCP dele, 1 geração, sem mexer nos slots do componente. */
    fun repetirCardDeImagem(id: String, aoCard: (String) -> Unit, aoTerminarCard: () -> Unit): String =
        repetirCard(cardsDeImagem, id) { pedido, refs, receita -> iniciarImagens(pedido, aoCard, aoTerminarCard, refs, receita) }

    fun repetirCardDeVideo(id: String, aoCard: (String) -> Unit, aoTerminarCard: () -> Unit): String =
        repetirCard(cardsDeVideo, id) { pedido, refs, receita -> iniciarVideos(pedido, aoCard, aoTerminarCard, refs, receita) }

    private fun repetirCard(
        cards: CardsDosPedidosDeVideoViaMcpGuardadosNoAparelho,
        id: String,
        iniciar: (String, List<Referencia>, ReceitaDeGeracaoMcp) -> String,
    ): String {
        val card = cards.obter(id) ?: return RespostaJsonDaPonteDeGeracaoMcp.erro("Card não encontrado.")
        val receita = receitas.obter(card.idDaReceita)
            ?: return RespostaJsonDaPonteDeGeracaoMcp.erro("Este pedido é de antes das receitas: gere de novo pelo formulário.")
        val avisos = mutableListOf<String>()
        val refs = referenciasDaReceita(receita, avisos)
        if (avisos.isNotEmpty()) {
            return RespostaJsonDaPonteDeGeracaoMcp.erro(avisos.first() + " Use \"Usar de novo\" para escolher outra.")
        }
        val pedido = runCatching {
            org.json.JSONObject(receita.pedidoJson)
                .put("mcps", org.json.JSONArray(listOf(card.mcp)))
                .put("mcp", card.mcp)
                .put("quantidade", 1)
                .toString()
        }.getOrElse { return RespostaJsonDaPonteDeGeracaoMcp.erro("A receita deste pedido está corrompida.") }
        val resposta = iniciar(pedido, refs, receita)
        val objeto = runCatching { org.json.JSONObject(resposta) }.getOrNull()
        if (objeto?.optBoolean("ok") == true) {
            apagarMiniaturaDoCard(card)
            cards.remover(card.id)
            return objeto.put("removido", card.id).toString()
        }
        return resposta
    }

    /**
     * Card já com id da tarefa: segue igual. Higgsfield sem id (a criação chegou lá, mas a resposta se perdeu
     * na rede): procura no histórico (`show_generations`) o job com o mesmo prompt, criado logo depois do card
     * e que nenhum outro card usa; achando, grava o id no card. Sem como consultar, avisa e devolve null.
     */
    private fun comTarefaRecuperada(
        card: CardDoPedidoDeVideoViaMcp,
        tipoNoHiggsfield: String,
        cards: CardsDosPedidosDeVideoViaMcpGuardadosNoAparelho,
        emitirFalha: (CardDoPedidoDeVideoViaMcp) -> Unit,
    ): CardDoPedidoDeVideoViaMcp? {
        if (card.idDaTarefa.isNotBlank()) return card
        if (card.mcp != Fila.MCP_QUE_TEM_HISTORICO) return null
        if (!sessao.temSessao()) {
            emitirFalha(cards.atualizar(card.copy(mensagem = GeracaoDeImagemEVideoPeloHiggsfieldNoChat.SEM_SESSAO)))
            return null
        }
        val achado = runCatching { localizarJobPerdidoNoHiggsfield(card, tipoNoHiggsfield, cards) }
        val idDoJob = achado.getOrNull()
        if (idDoJob == null) {
            val mensagem = achado.exceptionOrNull()?.let { "Não consegui ler o histórico do Higgsfield: ${it.message}" }
                ?: "Não achei este pedido no histórico do Higgsfield. Se ele não aparece no site, use Tentar de novo."
            emitirFalha(cards.atualizar(card.copy(status = Fila.STATUS_FALHOU, mensagem = mensagem)))
            return null
        }
        return cards.atualizar(card.copy(idDaTarefa = idDoJob, status = Fila.STATUS_DEMOROU, mensagem = "Achei o pedido no Higgsfield."))
    }

    private fun localizarJobPerdidoNoHiggsfield(
        card: CardDoPedidoDeVideoViaMcp,
        tipoNoHiggsfield: String,
        cards: CardsDosPedidosDeVideoViaMcpGuardadosNoAparelho,
    ): String? {
        val bruto = cliente.listarGeracoesRecentesBruto(tipoNoHiggsfield, 50)
        val itens = org.json.JSONObject(bruto).optJSONObject("structuredContent")?.optJSONArray("items")
            ?: error("resposta sem a lista de gerações")
        val historico = (0 until itens.length()).mapNotNull { i ->
            val item = itens.optJSONObject(i) ?: return@mapNotNull null
            com.chromebrothers.navegador.regras.ItemDoHistoricoDoHiggsfield(
                id = item.optString("id"),
                prompt = item.optJSONObject("params")?.optString("prompt").orEmpty(),
                modelo = item.optString("model"),
                criadoEmMs = (item.optDouble("createdAt", 0.0) * 1000).toLong(),
                status = item.optString("status"),
            )
        }
        val usados = cards.listar().map { it.idDaTarefa }.filter { it.isNotBlank() }.toSet()
        return com.chromebrothers.navegador.regras.LocalizacaoDoJobPerdidoNoHistoricoDoHiggsfield.escolher(
            itens = historico,
            prompt = card.prompt,
            modelo = card.modelo,
            criadoEmMs = card.criadoEmMs,
            idsJaUsados = usados,
        )
    }

    /** Cards guardados para o gerador reaberto: prontos levam a prévia; arquivo sumido vira aviso. */
    private fun jsonDosCardsGuardados(cards: List<CardDoPedidoDeVideoViaMcp>): String =
        """{"ok":true,"cards":[${cards.joinToString(",") { jsonDoCardGuardado(it) }}]}"""

    private fun jsonDoCardGuardado(card: CardDoPedidoDeVideoViaMcp): String {
        if (card.status != Fila.STATUS_PRONTO) return Fila.jsonDoCard(card)
        if (!arquivoDoCardExiste(card.fileUrl)) {
            return Fila.jsonDoCard(card.copy(fileUrl = "", mensagem = "Removido da biblioteca."))
        }
        return Fila.jsonDoCard(card, previewDataUrl = previewDataUrlDeArquivoJpeg(card.caminhoMiniatura))
    }

    private fun arquivoDoCardExiste(fileUrl: String): Boolean =
        if (fileUrl.startsWith("content:", ignoreCase = true)) {
            existeConteudo(fileUrl)
        } else {
            arquivoDeFileUrl(fileUrl)?.isFile == true
        }

    /**
     * Mídia movida para a Galeria ([novos] = uri interna → `content://` da cópia): os cards que apontavam
     * para o arquivo interno passam a apontar para a cópia. Chamar antes de apagar o original — a miniatura
     * do card de vídeo é da biblioteca e some junto, então é copiada para a pasta dos cards.
     * Devolve (tipo do gerador, `{ok, card, movido}`) de cada card mudado.
     */
    fun acompanharArquivosMovidos(novos: Map<String, String>): List<Pair<String, String>> {
        val porCaminho = novos.mapNotNull { (original, novo) ->
            val caminho = arquivoDeFileUrl(original.substringBefore('?'))?.let { runCatching { it.canonicalPath }.getOrNull() }
            caminho?.let { it to novo }
        }.toMap()
        if (porCaminho.isEmpty()) return emptyList()
        val saida = mutableListOf<Pair<String, String>>()
        listOf(ReceitaDeGeracaoMcp.TIPO_IMAGEM to cardsDeImagem, ReceitaDeGeracaoMcp.TIPO_VIDEO to cardsDeVideo)
            .forEach { (tipo, cards) ->
                cards.listar().forEach { card ->
                    val caminho = arquivoDeFileUrl(card.fileUrl)?.let { runCatching { it.canonicalPath }.getOrNull() }
                    val novo = caminho?.let { porCaminho[it] } ?: return@forEach
                    val atualizado = cards.atualizar(
                        card.copy(fileUrl = novo, caminhoMiniatura = miniaturaPropriaDoCard(card)),
                    )
                    val json = org.json.JSONObject(jsonDoCardGuardado(atualizado))
                    saida += tipo to org.json.JSONObject().put("ok", true).put("card", json).put("movido", true).toString()
                }
            }
        return saida
    }

    /** Miniatura na pasta dos cards (copia a da biblioteca, que é apagada ao mover). */
    private fun miniaturaPropriaDoCard(card: CardDoPedidoDeVideoViaMcp): String {
        val atual = card.caminhoMiniatura.takeIf { it.isNotBlank() }?.let { File(it) } ?: return ""
        if (!atual.isFile) return ""
        if (atual.parentFile?.canonicalPath == pastaDasMiniaturasDosCards.canonicalPath) return atual.absolutePath
        return runCatching {
            pastaDasMiniaturasDosCards.mkdirs()
            val destino = File(pastaDasMiniaturasDosCards, "${card.id}.jpg")
            atual.copyTo(destino, overwrite = true)
            destino.absolutePath
        }.getOrDefault("")
    }

    private fun arquivoDeFileUrl(fileUrl: String): File? =
        if (fileUrl.isBlank()) null else runCatching { File(java.net.URI(fileUrl)) }.getOrNull()

    /** Guarda a receita do pedido; se o disco falhar, a geração segue sem receita (não trava o Gerar). */
    private fun criarReceita(tipo: String, pedidoJson: String, refs: List<Referencia>): ReceitaDeGeracaoMcp? =
        runCatching {
            receitas.criar(
                tipo,
                pedidoJson,
                refs.map {
                    ReceitasDeGeracaoMcpGuardadasNoAparelho.RefParaGuardar(it.bytes, it.nome, it.mime, it.video, it.duracaoMs, it.papel?.id.orEmpty())
                },
            )
        }.getOrNull()

    private fun refsDaReceita(card: CardDoPedidoDeVideoViaMcp): List<Pair<ByteArray, String>> =
        receitas.obter(card.idDaReceita)?.let { receitas.refsParaMetadadosDaBiblioteca(it) }.orEmpty()

    /** Grava a prévia (data URL JPEG) do card pronto em disco; devolve o caminho ou vazio. */
    private fun salvarMiniaturaDoCard(idDoCard: String, previewDataUrl: String): String {
        if (!previewDataUrl.startsWith("data:image/jpeg;base64,")) return ""
        return runCatching {
            pastaDasMiniaturasDosCards.mkdirs()
            val arquivo = File(pastaDasMiniaturasDosCards, "$idDoCard.jpg")
            arquivo.writeBytes(Base64.decode(previewDataUrl.substringAfter(','), Base64.NO_WRAP))
            arquivo.absolutePath
        }.getOrDefault("")
    }

    /** Só apaga miniaturas da pasta dos cards (as de vídeo pertencem à biblioteca). */
    private fun apagarMiniaturaDoCard(card: CardDoPedidoDeVideoViaMcp?) {
        val caminho = card?.caminhoMiniatura?.takeIf { it.isNotBlank() } ?: return
        val arquivo = File(caminho)
        if (arquivo.parentFile?.canonicalPath == pastaDasMiniaturasDosCards.canonicalPath) runCatching { arquivo.delete() }
    }


    companion object {
        /** MCPs a que o app sabe mandar áudio de referência (os outros ficam com 0, mesmo que o modelo aceite). */
        val MCPS_QUE_RECEBEM_AUDIO = setOf(
            PedidoDeGeracaoDeVideoViaMcpNaColecao.MCP_SJINN,
            PedidoDeGeracaoDeVideoViaMcpNaColecao.MCP_HIGGSFIELD,
            PedidoDeGeracaoDeVideoViaMcpNaColecao.MCP_MAGNIFIC,
        )

        /** Upscaler de imagem do Higgsfield (uma imagem de referência, resolução 2k/4k). */
        const val MODELO_DE_UPSCALE = "bytedance_image_upscale"

        fun mimeDoAudio(nome: String): String = when (nome.substringAfterLast('.', "").lowercase()) {
            "m4a", "aac", "mp4" -> "audio/mp4"
            "wav" -> "audio/wav"
            "ogg", "oga", "opus" -> "audio/ogg"
            "flac" -> "audio/flac"
            "webm" -> "audio/webm"
            else -> "audio/mpeg"
        }

        const val LARGURA_MAXIMA_DO_PREVIEW = 320
        private const val TIPO_VIDEO_NO_HIGGSFIELD = "video"
        private const val TIPO_IMAGEM_NO_HIGGSFIELD = "image"
        const val CATALOGO_HIGGSFIELD_IMAGEM = "higgsfield-imagem"
        const val CATALOGO_HIGGSFIELD_VIDEO = "higgsfield-video"
        const val CATALOGO_TOPVIEW_VIDEO = "topview-video"
        const val CATALOGO_TOPVIEW_IMAGEM = "topview-imagem"
        const val CATALOGO_MAGNIFIC_IMAGEM = "magnific-imagem"
        const val CATALOGO_MAGNIFIC_VIDEO = "magnific-video"
        const val CATALOGO_SJINN_IMAGEM = "sjinn-imagem"
        const val CATALOGO_SJINN_VIDEO = "sjinn-video"
    }
}
