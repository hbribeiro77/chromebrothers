package com.chromebrothers.navegador

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.widget.OverScroller
import com.chromebrothers.navegador.regras.TrilhasDeVideoDoEstudio
import com.chromebrothers.navegador.regras.EdicaoDoProjetoDeVideoDoEstudio
import com.chromebrothers.navegador.regras.EdicaoDosAudiosDoProjetoDeVideo
import com.chromebrothers.navegador.regras.ImaDaLinhaDoTempoDoEstudio
import com.chromebrothers.navegador.regras.TrilhasDoProjetoDeVideoDoEstudio
import com.chromebrothers.navegador.regras.ProjetoDeVideoDoEstudio
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.roundToLong

/**
 * Linha do tempo do editor de vídeo: a agulha fica parada no meio e os clipes correm por baixo dela.
 * Arrastar navega (com inércia), pinça dá zoom, toque seleciona um clipe e as alças do selecionado aparam.
 * As trilhas de vídeo são todas iguais: o clipe selecionado (ou puxado na vertical) anda no tempo e entre elas.
 */
class LinhaDoTempoDoEditorDeVideo(context: Context) : View(context) {
    interface Ouvinte {
        /** O usuário mexeu na posição (arrastando ou na inércia). */
        fun aoNavegar(ms: Long)
        fun aoComecarANavegar()
        fun aoSelecionar(indice: Int?)
        /** Aparando ao vivo: devolve o projeto já aparado (para a linha redesenhar). */
        fun aoAparar(indice: Int, inicioMs: Long?, fimMs: Long?): ProjetoDeVideoDoEstudio
        fun aoTerminarDeAparar(indice: Int, noInicio: Boolean)

        /** Bloco da faixa de áudio tocado (null: nenhum). */
        fun aoSelecionarAudio(indice: Int?) = Unit
        /** Arrastando o bloco selecionado: devolve o projeto com ele na nova posição. */
        fun aoMoverAudio(indice: Int, posicaoMs: Long): ProjetoDeVideoDoEstudio
        /** Aparando o bloco pelas alças: devolve o projeto já aparado. */
        fun aoApararAudio(indice: Int, inicioMs: Long?, fimMs: Long?): ProjetoDeVideoDoEstudio
        /** Soltou o bloco (depois de mover ou aparar). */
        fun aoTerminarDeMexerNoAudio(indice: Int)
        /** Modo de vários: o conjunto marcado mudou. */
        fun aoMarcar(marcados: com.chromebrothers.navegador.regras.SelecaoDoEstudio) = Unit
        /** Arrastando o lote marcado: devolve o projeto com ele andado [deltaMs] desde o começo do gesto. */
        fun aoMoverLote(deltaMs: Long): ProjetoDeVideoDoEstudio? = null
        /** Soltou o lote. */
        fun aoTerminarDeMoverLote() = Unit
        /** Caneta pairando sobre a linha do tempo em [ms] (null: saiu). */
        fun aoPairar(ms: Long?) = Unit
        /** Laço da caneta (botão lateral apertado): o que ele pegou. */
        fun aoLaco(pegos: com.chromebrothers.navegador.regras.SelecaoDoEstudio) = Unit
        /** Botão lateral apertado e um toque só (sem arrastar): concluir a seleção. */
        fun aoTocarComBotaoDaCaneta() = Unit
        /** Risco vertical rápido com o botão da caneta: cortar na agulha o que está marcado/selecionado. */
        fun aoRiscarParaCortar() = Unit
        /** Toque rápido com dois dedos (desfazer) ou três (refazer). */
        fun aoTocarComDedos(dedos: Int) = Unit
        /** Toque longo num bloco de áudio (já fica selecionado). */
        fun aoSegurarAudio(indice: Int) = Unit
        /** Tentou arrastar um bloco vinculado ao vídeo (ele não sai do lugar). */
        fun aoTentarMoverAudioVinculado(indice: Int) = Unit
        /** Toque num controle da coluna de trilhas (toque longo no nome: [AcaoDoCabecalho.NOME]). */
        fun aoTocarNoCabecalho(alvo: AlvoDoCabecalho, acao: AcaoDoCabecalho) = Unit
        /**
         * Soltou o bloco arrastado sobre outra trilha ([trilha]; null = abaixo da última: trilha nova).
         * Devolve o projeto com ele lá, ou null se não coube (o bloco volta).
         */
        fun aoMoverAudioParaTrilha(indice: Int, trilha: String?): ProjetoDeVideoDoEstudio? = null

        /** Soltou o clipe arrastado em [posicaoMs] na trilha [trilha] (null: uma nova no topo). */
        fun aoMoverClipe(indice: Int, posicaoMs: Long, trilha: String?) = Unit
        /** Plano tocado na trilha de planos (null: desselecionou). */
        fun aoSelecionarPlano(id: String?) = Unit
        /** Corpo do plano arrastado e solto em [posicaoMs] (o vídeo dele, se tiver, vai junto). */
        fun aoMoverPlano(id: String, posicaoMs: Long) = Unit
        /** Alça do plano sem vídeo solta: começo e/ou fim novos. */
        fun aoApararPlano(id: String, inicioMs: Long?, fimMs: Long?) = Unit
    }

    sealed class AlvoDoCabecalho {
        /** Trilha de vídeo. */
        data class Video(val id: String) : AlvoDoCabecalho()
        /** O título da coluna ("+" cria trilha). */
        object Coluna : AlvoDoCabecalho()
        data class Trilha(val id: String) : AlvoDoCabecalho()
        data class Grupo(val id: String) : AlvoDoCabecalho()
        /** A trilha de planos. */
        object Planos : AlvoDoCabecalho()
    }

    enum class AcaoDoCabecalho { VISIVEL, MUDO, VOLUME, EXPANDIR, NOME, NOVA }

    var ouvinte: Ouvinte? = null
    var projeto = ProjetoDeVideoDoEstudio()
        set(valor) {
            field = valor
            if (selecionado != null && selecionado!! !in valor.clipes.indices) selecionado = null
            if (audioSelecionado != null && audioSelecionado!! !in valor.audios.indices) audioSelecionado = null
            if (planoSelecionado != null && valor.planos.none { it.id == planoSelecionado }) planoSelecionado = null
            linhasDeAudio = TrilhasDoProjetoDeVideoDoEstudio.linhas(valor)
            faixasDosAudios = TrilhasDoProjetoDeVideoDoEstudio.linhaDosBlocos(valor)
            organizado = TrilhasDeVideoDoEstudio.organizar(TrilhasDoProjetoDeVideoDoEstudio.organizar(valor))
            trilhasDeVideo = organizado.trilhasDeVideo
            linhaDosClipes = TrilhasDeVideoDoEstudio.linhaDosClipes(organizado)
            val faixas = faixasVisiveis() * 1000 + trilhasDeVideo.size
            if (faixas != faixasMedidas) {
                faixasMedidas = faixas
                requestLayout()
            }
            invalidate()
        }
    var posicaoMs = 0L
        private set
    var selecionado: Int? = null
        set(valor) {
            field = valor
            if (valor != null) planoSelecionado = null
            invalidate()
        }

    /** Bloco selecionado na faixa de áudio (exclusivo com [selecionado]). */
    var audioSelecionado: Int? = null
        set(valor) {
            field = valor
            if (valor != null) planoSelecionado = null
            invalidate()
        }

    /** Plano selecionado na trilha de planos (exclusivo com clipe e bloco de áudio). */
    var planoSelecionado: String? = null
        set(valor) {
            field = valor
            if (valor != null) {
                selecionado = null
                audioSelecionado = null
            }
            invalidate()
        }

    /** Trilhas de vídeo (a 0 é a de cima) e a linha de cada clipe. */
    private var trilhasDeVideo: List<com.chromebrothers.navegador.regras.TrilhaDeVideo> = emptyList()
    private var linhaDosClipes: List<Int> = emptyList()

    /** Linha (abaixo da do vídeo) de cada bloco de áudio (mesma ordem de projeto.audios). */
    private var faixasDosAudios: List<Int> = emptyList()
    private var linhasDeAudio: List<TrilhasDoProjetoDeVideoDoEstudio.Linha> = emptyList()
    /** O projeto com as trilhas em ordem (nomes, mudo e volume da coluna saem dele). */
    private var organizado = ProjetoDeVideoDoEstudio()
    private var faixasMedidas = 1

    /** Sempre ao menos uma linha à mostra: vazia, ela é o lugar de soltar áudio. */
    private fun faixasVisiveis(): Int = maxOf(1, linhasDeAudio.size)

    /** Bloco da [linha] sob [ms] (o de cima, se o grupo recolhido tiver vários). */
    private fun blocoEm(ms: Long, linha: Int): Int? = projeto.audios.indices.lastOrNull { i ->
        faixasDosAudios.getOrNull(i) == linha && ms >= projeto.audios[i].posicaoMs && ms < projeto.audios[i].fimNaLinhaMs
    }

    /** Posicionamento magnético ao arrastar/aparar (ver [ImaDaLinhaDoTempoDoEstudio]). */
    var ima = true

    /** Modo de vários: o toque marca/desmarca, e arrastar um marcado leva o lote todo no tempo. */
    var multipla = false
        set(valor) {
            field = valor
            if (!valor) marcados = com.chromebrothers.navegador.regras.SelecaoDoEstudio()
            invalidate()
        }
    var marcados = com.chromebrothers.navegador.regras.SelecaoDoEstudio()
        set(valor) {
            field = valor
            invalidate()
        }

    /** Planos com pedido no gerador em andamento (ids de clipe): mostram "gerando…". */
    var planosGerando: Set<String> = emptySet()
        set(valor) {
            if (field == valor) return
            field = valor
            invalidate()
        }
    private var movendoLote = false
    private var mexeuNoLote = false
    private val tintaDoMarcado by lazy { Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3f * d
        color = Color.parseColor("#F5C518")
    } }
    /** Áudio marcado: rosa, para não confundir com o vídeo (amarelo). */
    private val tintaDoAudioMarcado by lazy { Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3f * d
        color = Color.parseColor("#FF8AD8")
    } }

    /** Onde a borda grudou (linha de guia enquanto arrasta). */
    private var guiaMs: Long? = null
        set(valor) {
            if (field == valor) return
            if (valor != null) performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
            field = valor
            invalidate()
        }

    /** Alcance do ímã: 10dp na tela, no zoom de agora. */
    private val limiarDoImaMs get() = (10f * d / pxPorMs).toLong().coerceAtLeast(1L)

    private fun encaixarBorda(msNaLinha: Long, pontos: () -> List<Long>): Long {
        if (!ima) return msNaLinha
        val e = ImaDaLinhaDoTempoDoEstudio.encaixarBorda(msNaLinha, pontos(), limiarDoImaMs)
        guiaMs = e.guiaMs
        return e.valor
    }

    /** Ponto (ms) onde um vídeo/áudio arrastado entraria na faixa de áudio; null: fora dela. */
    var marcaDeAudioMs: Long? = null
        set(valor) {
            if (field == valor) return
            field = valor
            invalidate()
        }

    /** Ms na linha do tempo sob o ponto da tela, se ele está sobre a faixa de áudio. */
    fun msNaFaixaDeAudio(xNaTela: Float, yNaTela: Float): Long? {
        val loc = IntArray(2)
        getLocationOnScreen(loc)
        val y = yNaTela - loc[1]
        if (xNaTela < loc[0] || xNaTela > loc[0] + width || y < topoDoAudio - 4f * d || y > height) return null
        return msDe(xNaTela - loc[0]).coerceAtLeast(0L)
    }

    /** Onde um clipe arrastado da gaveta vai entrar: (linha de vídeo, ms); null: nada sendo arrastado. */
    var marcaDeInsercao: Pair<Int, Long>? = null
        set(valor) {
            if (field == valor) return
            field = valor
            invalidate()
        }

    /** Trilha de vídeo e ms sob um ponto da tela; null: fora das linhas de vídeo. */
    fun lugarDeVideoNoPontoDaTela(xNaTela: Float, yNaTela: Float): Pair<String, Long>? {
        val loc = IntArray(2)
        getLocationOnScreen(loc)
        val x = xNaTela - loc[0]
        val y = yNaTela - loc[1]
        if (x < larguraDoCabecalho || x > width || !naAreaDoVideo(y)) return null
        val t = trilhasDeVideo.getOrNull(linhaDeVideoEm(y).coerceAtLeast(0)) ?: return null
        return t.id to msDe(x).coerceAtLeast(0L)
    }

    fun linhaDaTrilhaDeVideo(id: String): Int = trilhasDeVideo.indexOfFirst { it.id == id }

    /** Ponto na linha do tempo (ms) sob um x da tela; null se o x está fora desta vista. */
    fun msNoPontoDaTela(xNaTela: Float, yNaTela: Float): Long? {
        val loc = IntArray(2)
        getLocationOnScreen(loc)
        if (xNaTela < loc[0] || xNaTela > loc[0] + width || yNaTela < loc[1] || yNaTela > loc[1] + height) return null
        return msDe(xNaTela - loc[0]).coerceAtLeast(0L)
    }

    private val d = resources.displayMetrics.density
    private var pxPorSegundo = 60f * d
    private val pxPorMs get() = pxPorSegundo / 1000f

    /** Coluna fixa à esquerda com o nome e os controles de cada trilha. */
    private val larguraDoCabecalho = 168f * d
    /** Meio da área da linha do tempo (à direita da coluna): onde fica a agulha. */
    private val centro get() = larguraDoCabecalho + (width - larguraDoCabecalho) / 2f
    private val alturaDaRegua = 18f * d
    private val alturaDoClipe = 48f * d
    private val larguraDaAlca = 14f * d
    private val raio = 8f * d
    /** Trilhas de vídeo: entre a régua e as de áudio (a de cima primeiro). */
    private val passoDoVideo get() = alturaDoClipe + espacoEntreFaixas
    /** Trilha de planos: logo abaixo da régua, acima das de vídeo. */
    private val topoDosPlanos get() = alturaDaRegua + 6f * d
    private val alturaDosPlanos = 34f * d
    private val vaoDosPlanos = 10f * d
    private fun topoDaLinhaDeVideo(k: Int) = topoDosPlanos + alturaDosPlanos + vaoDosPlanos + k * passoDoVideo
    private fun naTrilhaDePlanos(y: Float) = y >= topoDosPlanos - espacoEntreFaixas && y < topoDosPlanos + alturaDosPlanos + vaoDosPlanos / 2
    private val alturaDoAudio = 30f * d
    private val espacoEntreFaixas = 4f * d
    /** Espaço maior entre o bloco das trilhas de vídeo e o das de áudio (com uma linha no meio). */
    private val vaoEntreVideoEAudio = 14f * d
    private val topoDoAudio get() = topoDaLinhaDeVideo(maxOf(1, trilhasDeVideo.size)) - espacoEntreFaixas + vaoEntreVideoEAudio
    private fun topoDaFaixa(faixa: Int) = topoDoAudio + faixa * (alturaDoAudio + espacoEntreFaixas)

    private val tintaDoAudio = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#1F5C46") }
    private val tintaDaOndaDoAudio = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#5FD3A2")
        strokeWidth = 2f * d
        strokeCap = Paint.Cap.ROUND
    }
    private val tintaDaFaixaVazia = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1f * d
        color = Color.parseColor("#3A404A")
        pathEffect = android.graphics.DashPathEffect(floatArrayOf(6f * d, 4f * d), 0f)
    }
    private val tintaDoTextoDoAudio = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#E6FFF4")
        textSize = 11f * d
    }
    private val tintaDaDicaDoAudio = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#6B7280")
        textSize = 11f * d
    }

    private val tintaDoClipe = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#2A2F38") }
    private val tintaDaBorda = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f * d
        color = Color.parseColor("#8AB4F8")
    }
    private val tintaDaAlca = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#8AB4F8") }
    private val tintaDoTracoDaAlca = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#121418")
        strokeWidth = 2f * d
        strokeCap = Paint.Cap.ROUND
    }
    private val tintaDaAgulha = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        strokeWidth = 2f * d
    }
    private val tintaDaRegua = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#8A9099")
        textSize = 10f * d
    }
    private val tintaDoSelo = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 11f * d
        isFakeBoldText = true
    }
    private val tintaDoFundoDoSelo = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#B0000000") }
    private val tintaDoPlano by lazy { Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#1F2530") } }
    private val tintaDoPlanoComVideo by lazy { Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#3A3320") } }
    private val tintaDaBordaDoPlano by lazy {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1.5f * d
            color = Color.parseColor("#8AB4F8")
            pathEffect = android.graphics.DashPathEffect(floatArrayOf(6f * d, 4f * d), 0f)
        }
    }
    private val tintaDoTextoDoPlano by lazy {
        android.text.TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#DCE3EE")
            textSize = 12f * d
        }
    }
    private val tintaDoFundoDoSeloNovo = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#8AB4F8") }
    private val tintaDoSeloNovo = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#121418")
        textSize = 11f * d
        isFakeBoldText = true
    }
    private val tintaDaSequencia = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#B388FF") }
    private val tintaDoGerando by lazy {
        android.text.TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#F5C518")
            textSize = 11f * d
            isFakeBoldText = true
        }
    }
    private val tintaDaImagem = Paint(Paint.FILTER_BITMAP_FLAG)
    private val retangulo = RectF()
    private val recorte = Path()
    private val origemDaImagem = Rect()
    private val destinoDaImagem = RectF()

    // ---- miniaturas (filmstrip) ----
    private val miniaturas = object : LruCache<String, Bitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }
    private val pedidas = HashSet<String>()
    private val leitor = Executors.newSingleThreadExecutor()
    private val leitores = HashMap<String, MediaMetadataRetriever>()
    private val principal = Handler(Looper.getMainLooper())
    @Volatile private var solto = false

    fun soltar() {
        solto = true
        rolagem.forceFinished(true)
        leitor.execute {
            leitores.values.forEach { runCatching { it.release() } }
            leitores.clear()
        }
        leitor.shutdown()
        miniaturas.evictAll()
    }

    private fun miniatura(uri: String, msNaFonte: Long, altura: Int, ehImagem: Boolean = false): Bitmap? {
        val passo = 500L
        val chave = if (ehImagem) "$uri@imagem" else "$uri@${(msNaFonte / passo) * passo}"
        miniaturas.get(chave)?.let { return it }
        if (solto || chave in pedidas) return null
        pedidas += chave
        leitor.execute {
            val quadro = if (ehImagem) imagemReduzida(uri, altura * 2) else runCatching {
                val r = leitores.getOrPut(uri) {
                    MediaMetadataRetriever().apply {
                        if (uri.startsWith("/")) setDataSource(uri) else setDataSource(context, Uri.parse(uri))
                    }
                }
                val alvo = altura * 2
                r.getScaledFrameAtTime((msNaFonte / passo) * passo * 1000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, alvo, alvo)
            }.getOrNull()
            principal.post {
                pedidas -= chave
                if (quadro != null && !solto) {
                    miniaturas.put(chave, quadro)
                    invalidate()
                }
            }
        }
        return null
    }

    private fun imagemReduzida(uri: String, lado: Int): Bitmap? = runCatching {
        val caminho = if (uri.startsWith("file:")) Uri.parse(uri).path.orEmpty() else uri
        val limites = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        android.graphics.BitmapFactory.decodeFile(caminho, limites)
        var amostra = 1
        while (limites.outWidth / (amostra * 2) >= lado && limites.outHeight / (amostra * 2) >= lado) amostra *= 2
        android.graphics.BitmapFactory.decodeFile(caminho, android.graphics.BitmapFactory.Options().apply { inSampleSize = amostra })
    }.getOrNull()

    // ---- posição ----

    /** Posição vinda do player (tocando) ou do editor; não avisa o ouvinte. */
    fun definirPosicao(ms: Long) {
        val limitada = ms.coerceIn(0L, EdicaoDoProjetoDeVideoDoEstudio.duracaoTotalMs(projeto))
        if (limitada == posicaoMs) return
        posicaoMs = limitada
        invalidate()
    }

    private fun navegarPara(ms: Long) {
        val total = EdicaoDoProjetoDeVideoDoEstudio.duracaoTotalMs(projeto)
        val limitada = ms.coerceIn(0L, total)
        if (limitada == posicaoMs) return
        posicaoMs = limitada
        invalidate()
        ouvinte?.aoNavegar(limitada)
    }

    private fun xDe(ms: Long): Float = centro + (ms - posicaoMs) * pxPorMs
    private fun msDe(x: Float): Long = posicaoMs + ((x - centro) / pxPorMs).roundToLong()

    // ---- desenho ----

    override fun onDraw(canvas: Canvas) {
        desenharFaixasDeFundo(canvas, 0f)
        canvas.save()
        canvas.clipRect(larguraDoCabecalho, 0f, width.toFloat(), height.toFloat())
        desenharRegua(canvas)
        desenharPlanos(canvas)
        desenharVideo(canvas)
        desenharFaixasDeAudio(canvas)
        val meio = centro
        canvas.drawLine(meio, alturaDaRegua, meio, height.toFloat(), tintaDaAgulha)
        guiaMs?.let { ms ->
            val x = xDe(ms)
            canvas.drawLine(x, alturaDaRegua, x, height.toFloat(), tintaDaGuia)
        }
        desenharPairar(canvas)
        desenharLaco(canvas)
        canvas.restore()
        desenharCabecalho(canvas)
    }

    private val tintaDoEscondido = Paint().apply { color = Color.parseColor("#B0000000") }
    private val tintaDoFundoDoCabecalho = Paint().apply { color = Color.parseColor("#16191F") }
    private val tintaDaDivisaDoCabecalho = Paint().apply {
        color = Color.parseColor("#2A2F38")
        strokeWidth = 1f * d
    }
    private val tintaDoNomeDaTrilha = android.text.TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#E8EAED")
        textSize = 12f * d
    }
    private val tintaDoControle = android.text.TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#AEB4BE")
        textSize = 11f * d
    }
    private val tintaDoIcone = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 13f * d }
    private val tintaDoMais = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#8AB4F8") }
    private val tintaDoDestinoRuim = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f * d
        color = Color.parseColor("#F28B82")
    }
    private val tintaDoDestino = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#228AB4F8") }

    /** Onde cada controle da coluna foi desenhado (para o toque). */
    private data class Zona(val caixa: RectF, val alvo: AlvoDoCabecalho, val acao: AcaoDoCabecalho)
    private val zonas = mutableListOf<Zona>()
    /** Faixa vertical de cada linha da coluna (o toque longo renomeia o que estiver nela). */
    private val linhasDoCabecalho = mutableListOf<Pair<ClosedFloatingPointRange<Float>, AlvoDoCabecalho>>()

    private fun desenharCabecalho(canvas: Canvas) {
        zonas.clear()
        linhasDoCabecalho.clear()
        val c = larguraDoCabecalho
        canvas.drawRect(0f, 0f, c, height.toFloat(), tintaDoFundoDoCabecalho)
        desenharFaixasDeFundo(canvas, 0f, c, naColuna = true)
        canvas.drawLine(c, 0f, c, height.toFloat(), tintaDaDivisaDoCabecalho)
        canvas.drawText("Trilhas", 10f * d, alturaDaRegua - 4f * d, tintaDoControle)
        // "+": trilha de áudio nova (vazia) no fim.
        tintaDoMais.textSize = 16f * d
        canvas.drawText("＋", c - 26f * d, alturaDaRegua - 2f * d, tintaDoMais)
        zonas += Zona(RectF(c - 44f * d, 0f, c, alturaDaRegua + 6f * d), AlvoDoCabecalho.Coluna, AcaoDoCabecalho.NOVA)
        // Trilha de planos: nome e olho (cartão na prévia onde ainda não há vídeo).
        run {
            val base = topoDosPlanos + alturaDosPlanos / 2f + 5f * d
            tintaDoNomeDaTrilha.alpha = if (projeto.planosVisiveis) 255 else 110
            canvas.drawText("🎬 Planos", 10f * d, base, tintaDoNomeDaTrilha)
            tintaDoNomeDaTrilha.alpha = 255
            controle(canvas, if (projeto.planosVisiveis) "👁" else "🚫", c - 34f * d, base, AlvoDoCabecalho.Planos, AcaoDoCabecalho.VISIVEL)
        }
        // Trilhas de vídeo (a de cima cobre as de baixo): nome em cima; olho, som e volume embaixo.
        trilhasDeVideo.forEachIndexed { k, t ->
            val topo = topoDaLinhaDeVideo(k)
            val alvo = AlvoDoCabecalho.Video(t.id)
            tintaDoNomeDaTrilha.alpha = if (t.visivel) 255 else 110
            val texto = android.text.TextUtils.ellipsize("🎞 ${t.nome}", tintaDoNomeDaTrilha, c - 20f * d, android.text.TextUtils.TruncateAt.END)
            canvas.drawText(texto, 0, texto.length, 10f * d, topo + 15f * d, tintaDoNomeDaTrilha)
            tintaDoNomeDaTrilha.alpha = 255
            val base = topo + alturaDoClipe - 8f * d
            controle(canvas, if (t.visivel) "👁" else "🚫", 10f * d, base, alvo, AcaoDoCabecalho.VISIVEL)
            controle(canvas, if (t.mudo) "🔇" else "🔊", 42f * d, base, alvo, AcaoDoCabecalho.MUDO)
            volumeNaColuna(canvas, t.volume, t.mudo, 74f * d, base, alvo)
            linhasDoCabecalho += (topo..topo + alturaDoClipe) to alvo
        }
        // Áudio: uma linha por trilha solta, grupo ou trilha de grupo expandido.
        if (linhasDeAudio.isEmpty()) {
            tintaDoControle.alpha = 140
            canvas.drawText("♪ Áudio", 10f * d, topoDaFaixa(0) + alturaDoAudio / 2f + 4f * d, tintaDoControle)
            tintaDoControle.alpha = 255
        }
        linhasDeAudio.forEachIndexed { r, linha ->
            val topo = topoDaFaixa(r)
            val base = topo + alturaDoAudio / 2f + 4f * d
            val (alvo, nome, mudo, volume) = when (linha) {
                is TrilhasDoProjetoDeVideoDoEstudio.Linha.Trilha -> {
                    val tr = TrilhasDoProjetoDeVideoDoEstudio.trilha(organizado, linha.id)
                    Quatro(AlvoDoCabecalho.Trilha(linha.id), tr?.nome.orEmpty(), tr?.mudo == true, tr?.volume ?: 1f)
                }
                is TrilhasDoProjetoDeVideoDoEstudio.Linha.Grupo -> {
                    val g = TrilhasDoProjetoDeVideoDoEstudio.grupo(organizado, linha.id)
                    Quatro(AlvoDoCabecalho.Grupo(linha.id), g?.nome.orEmpty(), g?.mudo == true, g?.volume ?: 1f)
                }
            }
            var x = 10f * d
            if (linha is TrilhasDoProjetoDeVideoDoEstudio.Linha.Trilha && linha.noGrupo) x += 12f * d
            val inicioDoNome = x
            if (linha is TrilhasDoProjetoDeVideoDoEstudio.Linha.Grupo) {
                val expandido = TrilhasDoProjetoDeVideoDoEstudio.grupo(organizado, linha.id)?.expandido == true
                canvas.drawText(if (expandido) "▾" else "▸", x, base, tintaDoNomeDaTrilha)
                x += 14f * d
            }
            val espaco = c - 70f * d - x
            tintaDoNomeDaTrilha.alpha = if (mudo) 110 else 255
            val texto = android.text.TextUtils.ellipsize(nome, tintaDoNomeDaTrilha, espaco, android.text.TextUtils.TruncateAt.END)
            canvas.drawText(texto, 0, texto.length, x, base, tintaDoNomeDaTrilha)
            tintaDoNomeDaTrilha.alpha = 255
            if (linha is TrilhasDoProjetoDeVideoDoEstudio.Linha.Grupo) {
                zonas += Zona(RectF(0f, topo, x + espaco, topo + alturaDoAudio), alvo, AcaoDoCabecalho.EXPANDIR)
            }
            controle(canvas, if (mudo) "🔇" else "🔊", c - 66f * d, base, alvo, AcaoDoCabecalho.MUDO)
            volumeNaColuna(canvas, volume, mudo, c - 38f * d, base, alvo)
            linhasDoCabecalho += (topo..topo + alturaDoAudio) to alvo
            if (inicioDoNome > 10f * d) canvas.drawLine(14f * d, topo - 2f * d, 14f * d, topo + alturaDoAudio, tintaDaDivisaDoCabecalho)
        }
    }

    // ---- faixas de fundo: cada trilha numa faixa própria, vídeo e áudio separados ----

    private val tintaDaFaixaA = Paint().apply { color = Color.parseColor("#1A1E25") }
    private val tintaDaFaixaB = Paint().apply { color = Color.parseColor("#15181E") }
    private val tintaDaFaixaNaColunaA = Paint().apply { color = Color.parseColor("#1E232B") }
    private val tintaDaFaixaNaColunaB = Paint().apply { color = Color.parseColor("#1A1E25") }
    private val tintaDaLinhaEntreFaixas = Paint().apply {
        color = Color.parseColor("#262B34")
        strokeWidth = 1f * d
    }
    private val tintaDaDivisaVideoAudio = Paint().apply {
        color = Color.parseColor("#3A414D")
        strokeWidth = 1.5f * d
    }
    private val tintaDaMarcaDeVideo = Paint().apply { color = Color.parseColor("#8AB4F8") }
    private val tintaDaMarcaDeAudio = Paint().apply { color = Color.parseColor("#5FD3A2") }
    private val tintaDaMarcaDosPlanos = Paint().apply { color = Color.parseColor("#E8C766") }

    /**
     * Uma faixa de fundo por trilha (tons alternados e linha fina entre elas), de [esquerda] a [direita].
     * [naColuna]: um tom mais claro e a marquinha colorida do tipo (azul vídeo, verde áudio) na borda.
     */
    private fun desenharFaixasDeFundo(canvas: Canvas, esquerda: Float, direita: Float = width.toFloat(), naColuna: Boolean = false) {
        val meio = espacoEntreFaixas / 2
        fun faixa(topo: Float, altura: Float, par: Boolean, marca: Paint) {
            val cima = topo - meio
            val baixo = topo + altura + meio
            val tinta = if (naColuna) {
                if (par) tintaDaFaixaNaColunaA else tintaDaFaixaNaColunaB
            } else {
                if (par) tintaDaFaixaA else tintaDaFaixaB
            }
            canvas.drawRect(esquerda, cima, direita, baixo, tinta)
            canvas.drawLine(esquerda, baixo, direita, baixo, tintaDaLinhaEntreFaixas)
            if (naColuna) canvas.drawRect(esquerda, cima + 1f * d, esquerda + 3f * d, baixo - 1f * d, marca)
        }
        faixa(topoDosPlanos, alturaDosPlanos, false, tintaDaMarcaDosPlanos)
        val divisaDosPlanos = topoDosPlanos + alturaDosPlanos + vaoDosPlanos / 2
        canvas.drawLine(esquerda, divisaDosPlanos, direita, divisaDosPlanos, tintaDaDivisaVideoAudio)
        for (k in 0 until maxOf(1, trilhasDeVideo.size)) faixa(topoDaLinhaDeVideo(k), alturaDoClipe, k % 2 == 0, tintaDaMarcaDeVideo)
        for (r in 0 until maxOf(1, linhasDeAudio.size)) faixa(topoDaFaixa(r), alturaDoAudio, r % 2 == 0, tintaDaMarcaDeAudio)
        val divisa = topoDoAudio - vaoEntreVideoEAudio / 2
        canvas.drawLine(esquerda, divisa, direita, divisa, tintaDaDivisaVideoAudio)
    }

    private data class Quatro(val alvo: AlvoDoCabecalho, val nome: String, val mudo: Boolean, val volume: Float)

    private fun controle(canvas: Canvas, icone: String, x: Float, base: Float, alvo: AlvoDoCabecalho, acao: AcaoDoCabecalho) {
        canvas.drawText(icone, x, base, tintaDoIcone)
        zonas += Zona(RectF(x - 6f * d, base - 20f * d, x + 24f * d, base + 10f * d), alvo, acao)
    }

    private fun volumeNaColuna(canvas: Canvas, volume: Float, mudo: Boolean, x: Float, base: Float, alvo: AlvoDoCabecalho) {
        tintaDoControle.alpha = if (mudo) 110 else 255
        canvas.drawText("${(volume * 100).toInt()}%", x, base, tintaDoControle)
        tintaDoControle.alpha = 255
        zonas += Zona(RectF(x - 4f * d, base - 20f * d, x + 36f * d, base + 10f * d), alvo, AcaoDoCabecalho.VOLUME)
    }

    private val tintaDaGuia = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#F5C518")
        strokeWidth = 2f * d
    }

    private fun desenharFaixasDeAudio(canvas: Canvas) {
        val audios = projeto.audios
        // Trilha sem bloco: contorno tracejado (é um lugar para soltar).
        linhasDeAudio.forEachIndexed { r, l ->
            if (l is TrilhasDoProjetoDeVideoDoEstudio.Linha.Trilha && faixasDosAudios.none { it == r }) {
                val topo = topoDaFaixa(r)
                retangulo.set(larguraDoCabecalho + 4f * d, topo, width - 4f * d, topo + alturaDoAudio)
                canvas.drawRoundRect(retangulo, raio / 2, raio / 2, tintaDaFaixaVazia)
            }
        }
        if (linhasDeAudio.isEmpty()) {
            val topo = topoDaFaixa(0)
            retangulo.set(larguraDoCabecalho + 4f * d, topo, width - 4f * d, topo + alturaDoAudio)
            canvas.drawRoundRect(retangulo, raio, raio, tintaDaFaixaVazia)
            val dica = context.getString(R.string.estudio_faixa_de_audio_vazia)
            canvas.drawText(dica, larguraDoCabecalho + 14f * d, topo + alturaDoAudio / 2f + 4f * d, tintaDaDicaDoAudio)
        }
        audios.forEachIndexed { i, a ->
            // O que está sendo levado para outra trilha vai por cima de tudo (desenhado no fim).
            if (destino == null || i != audioSelecionado) desenharBloco(canvas, i, a)
        }
        if (multipla) {
            audios.forEachIndexed { i, a ->
                if (a.id !in marcados.audios) return@forEachIndexed
                val topo = topoDoBloco(i)
                retangulo.set(xDe(a.posicaoMs) + 1.5f * d, topo + 1.5f * d, xDe(a.fimNaLinhaMs) - 1.5f * d, topo + alturaDoAudio - 1.5f * d)
                canvas.drawRoundRect(retangulo, raio / 2, raio / 2, tintaDoAudioMarcado)
            }
        }
        audioSelecionado?.let { i ->
            val a = audios.getOrNull(i) ?: return@let
            val topo = topoDoBloco(i)
            val esquerda = xDe(a.posicaoMs)
            val direita = xDe(a.fimNaLinhaMs)
            destino?.let {
                // Arrastando para outra trilha: a linha de destino acende.
                retangulo.set(larguraDoCabecalho, topo - espacoEntreFaixas / 2, width.toFloat(), topo + alturaDoAudio + espacoEntreFaixas / 2)
                canvas.drawRect(retangulo, tintaDoDestino)
                desenharBloco(canvas, i, a)
            }
            retangulo.set(esquerda, topo, direita, topo + alturaDoAudio)
            canvas.drawRoundRect(retangulo, raio / 2, raio / 2, if (destino?.cabe == false) tintaDoDestinoRuim else tintaDaBorda)
            desenharAlca(canvas, esquerda - larguraDaAlca, topo, esquerda + 2f * d, alturaDoAudio)
            desenharAlca(canvas, direita - 2f * d, topo, direita + larguraDaAlca, alturaDoAudio)
            destino?.let { dest ->
                val texto = when {
                    dest.nova -> context.getString(R.string.estudio_solte_para_trilha_nova)
                    !dest.cabe -> context.getString(R.string.estudio_nao_cabe_na_trilha)
                    else -> null
                } ?: return@let
                etiqueta(canvas, texto, topo + alturaDoAudio / 2f, if (dest.cabe) tintaDaAlca else tintaDoDestinoRuimCheio)
            }
        }
        marcaDeAudioMs?.let { ms ->
            val x = xDe(ms)
            retangulo.set(x - 3f * d, topoDoAudio - 4f * d, x + 3f * d, topoDaFaixa(faixasVisiveis() - 1) + alturaDoAudio + 4f * d)
            canvas.drawRoundRect(retangulo, 3f * d, 3f * d, tintaDaOndaDoAudio)
        }
    }

    private val tintaDoDestinoRuimCheio = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#F28B82") }
    private val tintaDaEtiqueta = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#121418")
        textSize = 12f * d
        isFakeBoldText = true
    }

    /** Pílula com [texto] no meio da área da linha do tempo, centrada em [meioY]. */
    private fun etiqueta(canvas: Canvas, texto: String, meioY: Float, fundo: Paint) {
        val largura = tintaDaEtiqueta.measureText(texto) + 20f * d
        val x = centro + 16f * d
        retangulo.set(x, meioY - 11f * d, x + largura, meioY + 11f * d)
        canvas.drawRoundRect(retangulo, 11f * d, 11f * d, fundo)
        canvas.drawText(texto, x + 10f * d, meioY + 4f * d, tintaDaEtiqueta)
    }

    private fun desenharBloco(canvas: Canvas, i: Int, a: com.chromebrothers.navegador.regras.AudioDoProjetoDeVideo) {
        val esquerda = xDe(a.posicaoMs)
        val direita = xDe(a.fimNaLinhaMs)
        if (direita < 0 || esquerda > width) return
        val topo = topoDoBloco(i)
        retangulo.set(esquerda + 1f * d, topo, direita - 1f * d, topo + alturaDoAudio)
        val calado = TrilhasDoProjetoDeVideoDoEstudio.volumeEfetivo(organizado, organizado.audios.getOrElse(i) { a }) == 0f
        tintaDoAudio.alpha = if (calado) 110 else 255
        canvas.drawRoundRect(retangulo, raio / 2, raio / 2, tintaDoAudio)
        tintaDoAudio.alpha = 255
        desenharOnda(canvas, a.id, retangulo, if (calado) 0f else a.volume)
        if (retangulo.width() > 40f * d) {
            val volume = when {
                a.volume == 0f -> " · mudo"
                a.volume != 1f -> " · ${(a.volume * 100).toInt()}%"
                else -> ""
            }
            canvas.save()
            canvas.clipRect(retangulo)
            val marca = if (a.vinculado) "🔒" else "♪"
            canvas.drawText("$marca ${a.titulo.replace(ESPACOS, " ")}$volume", maxOf(retangulo.left, 0f) + 6f * d, topo + 13f * d, tintaDoTextoDoAudio)
            canvas.restore()
        }
    }

    // ---- trilha de planos ----

    /** Plano sendo arrastado ou aparado: (id, começo, duração) provisórios até soltar. */
    private var ajusteDoPlano: Triple<String, Long, Long>? = null

    private fun caixaDoPlano(pl: com.chromebrothers.navegador.regras.PlanoDoProjetoDeVideo): RectF {
        val (inicio, duracao) = ajusteDoPlano?.takeIf { it.first == pl.id }?.let { it.second to it.third } ?: (pl.posicaoMs to pl.duracaoMs)
        return RectF(xDe(inicio) + 1f * d, topoDosPlanos, xDe(inicio + duracao) - 1f * d, topoDosPlanos + alturaDosPlanos)
    }

    private fun desenharPlanos(canvas: Canvas) {
        if (projeto.planos.isEmpty()) {
            canvas.drawText(context.getString(R.string.estudio_trilha_de_planos_vazia), larguraDoCabecalho + 14f * d, topoDosPlanos + alturaDosPlanos / 2f + 4f * d, tintaDaDicaDoAudio)
        }
        projeto.planos.forEach { pl ->
            val caixa = caixaDoPlano(pl)
            if (caixa.right < larguraDoCabecalho || caixa.left > width) return@forEach
            if (pl.temVideo) {
                canvas.drawRoundRect(caixa, raio, raio, tintaDoPlanoComVideo)
            } else {
                canvas.drawRoundRect(caixa, raio, raio, tintaDoPlano)
                val meia = tintaDaBordaDoPlano.strokeWidth / 2f
                canvas.drawRoundRect(caixa.left + meia, caixa.top + meia, caixa.right - meia, caixa.bottom - meia, raio, raio, tintaDaBordaDoPlano)
            }
            if (caixa.width() < 20f * d) return@forEach
            canvas.save()
            canvas.clipRect(caixa)
            val x = maxOf(caixa.left, larguraDoCabecalho) + 6f * d
            val prefixo = when {
                pl.id in planosGerando -> "⏳ "
                pl.temVideo -> "✓ "
                else -> ""
            }
            val emSequencia = pl.sequencia.isNotBlank() && projeto.planos.count { it.sequencia == pl.sequencia } > 1
            val primeiroDaSequencia = emSequencia &&
                com.chromebrothers.navegador.regras.SequenciasDePlanosDoEstudio.daSequencia(projeto, pl).first().id == pl.id
            // Dentro da sequência a ligação não conta (é o mesmo vídeo): mostra a corrente.
            val ligacao = if (emSequencia && !primeiroDaSequencia) "⛓ "
            else com.chromebrothers.navegador.regras.LigacaoEntreOsPlanos.efetiva(projeto, pl)?.let { it.emoji + " " }.orEmpty() +
                if (emSequencia) "⛓ " else ""
            val contagem = ligacao + (if (pl.takes.size > 1) "🎞${pl.takes.size} " else "") +
                com.chromebrothers.navegador.regras.PapeisDasReferencias.icones(pl.referencias).let { if (it.isEmpty()) "" else "$it " }
            val texto = prefixo + contagem + pl.titulo.ifBlank { context.getString(R.string.estudio_plano_sem_descricao) }
            // Take novo esperando: selo azul "novo" no fim do plano.
            var direita = caixa.right
            if (pl.takesNovos > 0) {
                val rotulo = context.getString(R.string.estudio_take_novo)
                val larguraDoSelo = tintaDoSeloNovo.measureText(rotulo) + 12f * d
                val alto = 18f * d
                val topo = caixa.top + (alturaDosPlanos - alto) / 2f
                retangulo.set(caixa.right - larguraDoSelo - 5f * d, topo, caixa.right - 5f * d, topo + alto)
                if (retangulo.left > x + 30f * d) {
                    canvas.drawRoundRect(retangulo, alto / 2f, alto / 2f, tintaDoFundoDoSeloNovo)
                    canvas.drawText(rotulo, retangulo.left + 6f * d, retangulo.centerY() + 4f * d, tintaDoSeloNovo)
                    direita = retangulo.left
                }
            }
            val cabe = android.text.TextUtils.ellipsize(texto, tintaDoTextoDoPlano, direita - x - 6f * d, android.text.TextUtils.TruncateAt.END)
            canvas.drawText(cabe, 0, cabe.length, x, caixa.top + alturaDosPlanos / 2f + 4f * d, if (pl.id in planosGerando) tintaDoGerando else tintaDoTextoDoPlano)
            canvas.restore()
        }
        // Sequências: uma faixa roxa embaixo dos planos que saem do mesmo vídeo (por cima das caixas).
        projeto.planos.filter { it.sequencia.isNotBlank() }.groupBy { it.sequencia }.values.forEach { grupo ->
            if (grupo.size < 2) return@forEach
            val caixas = grupo.map { caixaDoPlano(it) }
            val esquerda = maxOf(caixas.minOf { it.left }, larguraDoCabecalho)
            if (esquerda >= caixas.maxOf { it.right }) return@forEach
            retangulo.set(esquerda, caixas.maxOf { it.bottom } - 4f * d, caixas.maxOf { it.right }, caixas.maxOf { it.bottom })
            canvas.drawRect(retangulo, tintaDaSequencia)
        }
        if (!projeto.planosVisiveis) {
            retangulo.set(larguraDoCabecalho, topoDosPlanos, width.toFloat(), topoDosPlanos + alturaDosPlanos)
            canvas.drawRect(retangulo, tintaDoEscondido)
        }
        val sel = planoSelecionado?.let { id -> projeto.planos.firstOrNull { it.id == id } } ?: return
        val caixa = caixaDoPlano(sel)
        canvas.drawRoundRect(caixa, raio, raio, tintaDaBorda)
        if (!sel.temVideo) {
            desenharAlca(canvas, caixa.left - larguraDaAlca, caixa.top, caixa.left + 2f * d, alturaDosPlanos)
            desenharAlca(canvas, caixa.right - 2f * d, caixa.top, caixa.right + larguraDaAlca, alturaDosPlanos)
        }
    }

    private fun planoEm(x: Float, y: Float): com.chromebrothers.navegador.regras.PlanoDoProjetoDeVideo? {
        if (!naTrilhaDePlanos(y)) return null
        val ms = msDe(x)
        return projeto.planos.lastOrNull { ms >= it.posicaoMs && ms < it.fimMs }
    }

    private enum class ParteDoPlano { INICIO, FIM, CORPO }
    private var mexendoNoPlano: ParteDoPlano? = null
    private var planoNoToque: com.chromebrothers.navegador.regras.PlanoDoProjetoDeVideo? = null
    private var mexeuNoPlano = false

    /** Arrastar o plano selecionado (corpo) ou as alças dele (sem vídeo). true: o evento foi usado aqui. */
    private fun toqueNosPlanos(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                mexendoNoPlano = null
                mexeuNoPlano = false
                val pl = planoSelecionado?.let { id -> projeto.planos.firstOrNull { it.id == id } } ?: return false
                if (event.y < topoDosPlanos - 6f * d || event.y > topoDosPlanos + alturaDosPlanos + 6f * d) return false
                val esquerda = xDe(pl.posicaoMs)
                val direita = xDe(pl.fimMs)
                val folga = 10f * d
                mexendoNoPlano = when {
                    !pl.temVideo && event.x in (esquerda - larguraDaAlca - folga)..(esquerda + folga) -> ParteDoPlano.INICIO
                    !pl.temVideo && event.x in (direita - folga)..(direita + larguraDaAlca + folga) -> ParteDoPlano.FIM
                    event.x in esquerda..direita -> ParteDoPlano.CORPO
                    else -> null
                }
                planoNoToque = pl
                return mexendoNoPlano != null
            }
            MotionEvent.ACTION_MOVE -> {
                val parte = mexendoNoPlano ?: return false
                val pl = planoNoToque ?: return false
                val dx = event.x - xAoComecar
                if (!mexeuNoPlano && abs(dx) <= 6f * d) return true
                if (!mexeuNoPlano) {
                    mexeuNoPlano = true
                    rolagem.forceFinished(true)
                }
                val delta = (dx / pxPorMs).roundToLong()
                val pontos = { ImaDaLinhaDoTempoDoEstudio.pontos(projeto, agulhaMs = posicaoMs) + projeto.planos.filter { it.id != pl.id }.flatMap { listOf(it.posicaoMs, it.fimMs) } }
                ajusteDoPlano = when (parte) {
                    ParteDoPlano.CORPO -> {
                        var alvo = (pl.posicaoMs + delta).coerceAtLeast(0L)
                        if (ima) {
                            val e = ImaDaLinhaDoTempoDoEstudio.encaixarBloco(alvo, pl.duracaoMs, pontos(), limiarDoImaMs)
                            alvo = e.valor.coerceAtLeast(0L)
                            guiaMs = e.guiaMs
                        }
                        Triple(pl.id, alvo, pl.duracaoMs)
                    }
                    ParteDoPlano.INICIO -> {
                        val inicio = encaixarBorda((pl.posicaoMs + delta).coerceIn(0L, pl.fimMs - EdicaoDoProjetoDeVideoDoEstudio.DURACAO_MINIMA_MS), pontos)
                            .coerceIn(0L, pl.fimMs - EdicaoDoProjetoDeVideoDoEstudio.DURACAO_MINIMA_MS)
                        Triple(pl.id, inicio, pl.fimMs - inicio)
                    }
                    ParteDoPlano.FIM -> {
                        val fim = encaixarBorda(pl.fimMs + delta, pontos).coerceAtLeast(pl.posicaoMs + EdicaoDoProjetoDeVideoDoEstudio.DURACAO_MINIMA_MS)
                        Triple(pl.id, pl.posicaoMs, fim - pl.posicaoMs)
                    }
                }
                invalidate()
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val parte = mexendoNoPlano ?: return false
                mexendoNoPlano = null
                val pl = planoNoToque
                val ajuste = ajusteDoPlano
                ajusteDoPlano = null
                guiaMs = null
                if (!mexeuNoPlano) {
                    // Só tocou no plano selecionado: desseleciona.
                    if (event.actionMasked == MotionEvent.ACTION_UP) {
                        planoSelecionado = null
                        ouvinte?.aoSelecionarPlano(null)
                    }
                } else if (event.actionMasked == MotionEvent.ACTION_UP && pl != null && ajuste != null) {
                    when (parte) {
                        ParteDoPlano.CORPO -> ouvinte?.aoMoverPlano(pl.id, ajuste.second)
                        ParteDoPlano.INICIO -> ouvinte?.aoApararPlano(pl.id, ajuste.second, null)
                        ParteDoPlano.FIM -> ouvinte?.aoApararPlano(pl.id, null, ajuste.second + ajuste.third)
                    }
                }
                mexeuNoPlano = false
                cancelarGestos(event)
                invalidate()
                return true
            }
        }
        return mexendoNoPlano != null
    }

    // ---- trilhas de vídeo ----

    private fun linhaDoClipe(i: Int) = linhaDosClipes.getOrElse(i) { trilhasDeVideo.lastIndex }.coerceAtLeast(0)

    private fun naAreaDoVideo(y: Float) = y >= topoDaLinhaDeVideo(0) - espacoEntreFaixas && y < topoDoAudio - espacoEntreFaixas

    /** Linha de vídeo sob o y (-1: acima de todas, onde nasce uma trilha nova; abaixo, a última). */
    private fun linhaDeVideoEm(y: Float): Int {
        if (y < topoDaLinhaDeVideo(0) - espacoEntreFaixas) return -1
        return ((y - topoDaLinhaDeVideo(0)) / passoDoVideo).toInt().coerceIn(0, maxOf(0, trilhasDeVideo.lastIndex))
    }

    private fun desenharVideo(canvas: Canvas) {
        // Trilha sem clipe: contorno tracejado (é um lugar para soltar).
        trilhasDeVideo.forEachIndexed { k, _ ->
            if (linhaDosClipes.none { it == k }) {
                val topo = topoDaLinhaDeVideo(k)
                retangulo.set(larguraDoCabecalho + 4f * d, topo, width - 4f * d, topo + alturaDoClipe)
                canvas.drawRoundRect(retangulo, raio, raio, tintaDaFaixaVazia)
                val dica = context.getString(R.string.estudio_arraste_para_esta_trilha)
                canvas.drawText(dica, larguraDoCabecalho + 14f * d, topo + alturaDoClipe / 2f + 4f * d, tintaDaDicaDoAudio)
            }
        }
        projeto.clipes.forEachIndexed { i, c -> desenharClipe(canvas, c, topoDaLinhaDeVideo(linhaDoClipe(i)), apagado = i == arrastando) }
        // Trilha escondida: escurecida.
        trilhasDeVideo.forEachIndexed { k, t ->
            if (!t.visivel) {
                val topo = topoDaLinhaDeVideo(k)
                retangulo.set(larguraDoCabecalho, topo, width.toFloat(), topo + alturaDoClipe)
                canvas.drawRect(retangulo, tintaDoEscondido)
            }
        }
        if (multipla) {
            projeto.clipes.forEachIndexed { k, cl ->
                if (cl.id !in marcados.clipes) return@forEachIndexed
                val topo = topoDaLinhaDeVideo(linhaDoClipe(k))
                retangulo.set(xDe(cl.posicaoMs) + 1.5f * d, topo + 1.5f * d, xDe(cl.fimNaLinhaMs) - 1.5f * d, topo + alturaDoClipe - 1.5f * d)
                canvas.drawRoundRect(retangulo, raio, raio, tintaDoMarcado)
            }
        }
        val i = selecionado
        val c = i?.let { projeto.clipes.getOrNull(it) }
        if (i != null && c != null && arrastando == null) {
            val topo = topoDaLinhaDeVideo(linhaDoClipe(i))
            val esquerda = xDe(c.posicaoMs)
            val direita = xDe(c.fimNaLinhaMs)
            retangulo.set(esquerda, topo, direita, topo + alturaDoClipe)
            canvas.drawRoundRect(retangulo, raio, raio, tintaDaBorda)
            desenharAlca(canvas, esquerda - larguraDaAlca, topo, esquerda + 2f * d)
            desenharAlca(canvas, direita - 2f * d, topo, direita + larguraDaAlca)
        }
        desenharArraste(canvas)
        marcaDeInsercao?.let { (k, ms) ->
            val x = xDe(ms)
            val topo = topoDaLinhaDeVideo(k.coerceIn(0, maxOf(0, trilhasDeVideo.lastIndex)))
            // A faixa de destino acende inteira.
            retangulo.set(larguraDoCabecalho, topo - espacoEntreFaixas / 2, width.toFloat(), topo + alturaDoClipe + espacoEntreFaixas / 2)
            canvas.drawRect(retangulo, tintaDoDestino)
            retangulo.set(x - 3f * d, topo - 4f * d, x + 3f * d, topo + alturaDoClipe + 4f * d)
            canvas.drawRoundRect(retangulo, 3f * d, 3f * d, tintaDaAlca)
        }
    }

    private fun desenharClipe(canvas: Canvas, c: com.chromebrothers.navegador.regras.ClipeDoProjetoDeVideo, topo: Float, apagado: Boolean) {
        val esquerda = xDe(c.posicaoMs)
        val direita = xDe(c.fimNaLinhaMs)
        if (direita < 0 || esquerda > width) return
        val caixa = RectF(esquerda + 1f * d, topo, direita - 1f * d, topo + alturaDoClipe)
        canvas.drawRoundRect(caixa, raio, raio, tintaDoClipe)
        desenharFilmstrip(canvas, c, caixa)
        desenharSelos(canvas, c, caixa)
        // O que está sendo arrastado fica apagado no lugar de onde sai.
        if (apagado) canvas.drawRoundRect(caixa, raio, raio, tintaDoEscondido)
    }

    /** Para onde o clipe arrastado vai: a linha (-1: nova no topo) e se lá ele bate em outro (vai para uma nova acima). */
    private data class DestinoDoClipe(val linha: Int, val trilha: String?, val desvia: Boolean)

    private var arrastando: Int? = null
    private var msDoArraste = 0L
    private var yDoArraste = 0f
    private var destinoDoClipe: DestinoDoClipe? = null
        set(valor) {
            if (valor != null && field?.linha != valor.linha) performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
            field = valor
        }

    private fun calcularDestinoDoClipe(i: Int, y: Float): DestinoDoClipe {
        val c = projeto.clipes[i]
        val k = linhaDeVideoEm(y)
        val id = trilhasDeVideo.getOrNull(k)?.id ?: return DestinoDoClipe(-1, null, false)
        return DestinoDoClipe(k, id, !TrilhasDeVideoDoEstudio.cabe(projeto, id, c.copy(posicaoMs = msDoArraste)))
    }

    /** O clipe sendo arrastado: fantasma na linha de destino (acesa), ou no dedo se for virar trilha nova. */
    private fun desenharArraste(canvas: Canvas) {
        val i = arrastando ?: return
        val c = projeto.clipes.getOrNull(i) ?: return
        val dest = destinoDoClipe ?: return
        val topo = if (dest.linha >= 0) topoDaLinhaDeVideo(dest.linha) else (yDoArraste - alturaDoClipe / 2).coerceAtLeast(0f)
        if (dest.linha >= 0) {
            retangulo.set(larguraDoCabecalho, topo - espacoEntreFaixas / 2, width.toFloat(), topo + alturaDoClipe + espacoEntreFaixas / 2)
            canvas.drawRect(retangulo, tintaDoDestino)
        }
        val caixa = RectF(xDe(msDoArraste), topo, xDe(msDoArraste + c.duracaoNaLinhaMs), topo + alturaDoClipe)
        canvas.drawRoundRect(caixa, raio, raio, tintaDoClipe)
        desenharFilmstrip(canvas, c, caixa)
        canvas.drawRoundRect(caixa, raio, raio, tintaDaBorda)
        val texto = when {
            dest.trilha == null -> context.getString(R.string.estudio_solte_para_trilha_de_video_nova)
            dest.desvia -> context.getString(R.string.estudio_vai_para_trilha_nova_acima)
            else -> null
        } ?: return
        etiqueta(canvas, texto, topo + alturaDoClipe / 2f, tintaDaAlca)
    }

    /** Clipe sob o ponto (linha + tempo). */
    private fun clipeEm(x: Float, y: Float): Int? {
        if (!naAreaDoVideo(y)) return null
        val k = linhaDeVideoEm(y).takeIf { it >= 0 } ?: return null
        if (y > topoDaLinhaDeVideo(k) + alturaDoClipe + espacoEntreFaixas / 2) return null
        val ms = msDe(x)
        return projeto.clipes.indices.lastOrNull { i ->
            linhaDoClipe(i) == k && ms >= projeto.clipes[i].posicaoMs && ms < projeto.clipes[i].fimNaLinhaMs
        }
    }

    private enum class ParteDoClipe { INICIO, FIM, CORPO }

    private fun parteDoSelecionado(x: Float, y: Float): ParteDoClipe? {
        val i = selecionado ?: return null
        val c = projeto.clipes.getOrNull(i) ?: return null
        val topo = topoDaLinhaDeVideo(linhaDoClipe(i))
        if (y < topo - 6f * d || y > topo + alturaDoClipe + 6f * d) return null
        val esquerda = xDe(c.posicaoMs)
        val direita = xDe(c.fimNaLinhaMs)
        val folga = 10f * d
        return when {
            x in (esquerda - larguraDaAlca - folga)..(esquerda + folga) -> ParteDoClipe.INICIO
            x in (direita - folga)..(direita + larguraDaAlca + folga) -> ParteDoClipe.FIM
            x in esquerda..direita -> ParteDoClipe.CORPO
            else -> null
        }
    }

    private var mexendoNoVideo: ParteDoClipe? = null
    private var mexeuNoVideo = false
    private var indiceNoToque: Int? = null
    private var clipeNoToque: com.chromebrothers.navegador.regras.ClipeDoProjetoDeVideo? = null

    private fun cancelarGestos(event: MotionEvent) {
        val cancelar = MotionEvent.obtain(event).apply { action = MotionEvent.ACTION_CANCEL }
        gestos.onTouchEvent(cancelar)
        cancelar.recycle()
    }

    /**
     * Gesto sobre os clipes de vídeo: alças do selecionado aparam; o corpo dele (ou um clipe puxado na
     * vertical) arrasta no tempo e entre as trilhas. true: o evento foi usado aqui.
     */
    private fun toqueNoVideo(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                mexeuNoVideo = false
                arrastando = null
                destinoDoClipe = null
                mexendoNoVideo = parteDoSelecionado(event.x, event.y)
                indiceNoToque = if (mexendoNoVideo != null) selecionado else null
                clipeNoToque = indiceNoToque?.let { projeto.clipes.getOrNull(it) }
                return false
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = event.x - xAoComecar
                val dy = event.y - yAoComecar
                if (mexendoNoVideo == null) return false
                val parte = mexendoNoVideo ?: return false
                val i = indiceNoToque ?: return false
                val c = clipeNoToque ?: return false
                if (!mexeuNoVideo && abs(dx) <= 6f * d && abs(dy) <= 6f * d) return true
                if (!mexeuNoVideo) {
                    mexeuNoVideo = true
                    rolagem.forceFinished(true)
                    if (parte == ParteDoClipe.CORPO) arrastando = i
                }
                val delta = (dx / pxPorMs).roundToLong()
                val v = c.velocidade.toDouble()
                when (parte) {
                    // Aparar não mexe na agulha nem rola a linha do tempo: só a borda acompanha o dedo.
                    ParteDoClipe.INICIO -> {
                        projeto = ouvinte?.aoAparar(i, c.inicioMs + (delta * v).roundToLong(), null) ?: projeto
                    }
                    ParteDoClipe.FIM -> {
                        // Com ímã, os de depois andam junto: as bordas deles não atraem.
                        val depois = if (ima) projeto.clipes.filter { it.trilha == c.trilha && it.posicaoMs >= c.fimNaLinhaMs }.map { it.id }.toSet() else emptySet()
                        val borda = encaixarBorda(c.fimNaLinhaMs + delta) { ImaDaLinhaDoTempoDoEstudio.pontos(projeto, semOsClipes = depois + c.id) }
                        projeto = ouvinte?.aoAparar(i, null, c.inicioMs + ((borda - c.posicaoMs) * v).roundToLong()) ?: projeto
                    }
                    ParteDoClipe.CORPO -> {
                        var alvo = (c.posicaoMs + delta).coerceAtLeast(0L)
                        if (ima) {
                            val pontos = ImaDaLinhaDoTempoDoEstudio.pontos(projeto, agulhaMs = posicaoMs, semOsClipes = setOf(c.id))
                            val e = ImaDaLinhaDoTempoDoEstudio.encaixarBloco(alvo, c.duracaoNaLinhaMs, pontos, limiarDoImaMs)
                            alvo = e.valor.coerceAtLeast(0L)
                            guiaMs = e.guiaMs
                        }
                        msDoArraste = alvo
                        yDoArraste = event.y
                        // Só depois do toque longo o clipe troca de trilha; antes, anda no tempo na dele.
                        val y = if (levantado) event.y else topoDaLinhaDeVideo(linhaDoClipe(i)) + alturaDoClipe / 2
                        destinoDoClipe = calcularDestinoDoClipe(i, y)
                    }
                }
                invalidate()
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val parte = mexendoNoVideo ?: return false
                mexendoNoVideo = null
                // Só tocou: segue para o gesto (o toque seleciona/desseleciona).
                if (!mexeuNoVideo) return false
                mexeuNoVideo = false
                guiaMs = null
                val i = indiceNoToque
                if (parte == ParteDoClipe.CORPO) {
                    val dest = destinoDoClipe
                    arrastando = null
                    destinoDoClipe = null
                    if (event.actionMasked == MotionEvent.ACTION_UP && i != null && dest != null) ouvinte?.aoMoverClipe(i, msDoArraste, dest.trilha)
                } else if (i != null) {
                    ouvinte?.aoTerminarDeAparar(i, parte == ParteDoClipe.INICIO)
                }
                cancelarGestos(event)
                invalidate()
                return true
            }
        }
        return false
    }

    /** Para onde o bloco arrastado iria, se o dedo saiu da linha dele (null: fica na trilha em que está). */
    private data class Destino(val linha: Int, val trilha: String?, val cabe: Boolean) {
        val nova get() = trilha == null
    }
    private var destino: Destino? = null
        set(valor) {
            if (field == valor) return
            if (valor != null && field?.linha != valor.linha) performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
            field = valor
            invalidate()
        }

    /** Topo do bloco [i]: a linha dele, ou a de destino enquanto ele é arrastado para outra trilha. */
    private fun topoDoBloco(i: Int): Float {
        val dest = destino
        if (dest != null && i == audioSelecionado) return topoDaFaixa(minOf(dest.linha, faixasVisiveis() - 1))
        return topoDaFaixa(faixasDosAudios.getOrElse(i) { 0 })
    }

    /** Linha de áudio sob o y (pode passar da última: [linhasDeAudio].size = trilha nova); null: acima delas. */
    private fun linhaEm(y: Float): Int? {
        if (y < topoDoAudio - espacoEntreFaixas) return null
        return ((y - topoDoAudio) / (alturaDoAudio + espacoEntreFaixas)).toInt().coerceIn(0, linhasDeAudio.size)
    }

    private fun calcularDestino(i: Int, y: Float): Destino? {
        val a = projeto.audios.getOrNull(i) ?: return null
        val atual = faixasDosAudios.getOrElse(i) { 0 }
        val linha = linhaEm(y) ?: return null
        if (linha == atual) return null
        if (linha >= linhasDeAudio.size) {
            // Abaixo da última: trilha nova (se o bloco já está sozinho numa trilha solta lá embaixo, nem precisa).
            return Destino(linha, null, cabe = true)
        }
        val l = linhasDeAudio[linha] as? TrilhasDoProjetoDeVideoDoEstudio.Linha.Trilha ?: return Destino(linha, "", cabe = false)
        return Destino(linha, l.id, TrilhasDoProjetoDeVideoDoEstudio.cabe(organizado, l.id, a, semOIndice = i))
    }

    /** Onda decorativa (estável por bloco): mostra que ali tem som, sem ler o arquivo. */
    private fun desenharOnda(canvas: Canvas, id: String, caixa: RectF, volume: Float) {
        if (volume == 0f) return
        val passo = 5f * d
        val meio = caixa.centerY() + 4f * d
        val maximo = (caixa.height() * 0.32f) * volume.coerceAtMost(1.4f)
        var x = maxOf(caixa.left + passo, 0f)
        var semente = id.hashCode()
        while (x < caixa.right - 2f * d && x < width) {
            semente = semente * 1103515245 + 12345 + (x / passo).toInt()
            val h = maximo * (0.25f + ((semente ushr 16) and 0xFF) / 255f * 0.75f)
            canvas.drawLine(x, meio - h / 2, x, meio + h / 2, tintaDaOndaDoAudio)
            x += passo
        }
    }

    private fun desenharRegua(canvas: Canvas) {
        val passos = longArrayOf(500, 1_000, 2_000, 5_000, 10_000, 30_000, 60_000)
        val passo = passos.firstOrNull { it * pxPorMs >= 70f * d } ?: 60_000
        val total = EdicaoDoProjetoDeVideoDoEstudio.duracaoTotalMs(projeto)
        var t = (msDe(0f).coerceAtLeast(0L) / passo) * passo
        while (t <= total) {
            val x = xDe(t)
            if (x > width) break
            canvas.drawLine(x, alturaDaRegua - 5f * d, x, alturaDaRegua, tintaDaRegua)
            canvas.drawText(tempo(t), x + 3f * d, alturaDaRegua - 6f * d, tintaDaRegua)
            t += passo
        }
    }

    private fun desenharFilmstrip(canvas: Canvas, c: com.chromebrothers.navegador.regras.ClipeDoProjetoDeVideo, caixa: RectF) {
        val altura = caixa.height()
        val largura = altura * 16f / 9f
        canvas.save()
        recorte.reset()
        recorte.addRoundRect(caixa, raio, raio, Path.Direction.CW)
        canvas.clipPath(recorte)
        var x = caixa.left
        // Só os ladrilhos visíveis.
        if (x < -largura) x += (((-largura - x) / largura).toInt()) * largura
        while (x < caixa.right && x < width) {
            val msNaLinha = ((x - caixa.left) / pxPorMs).roundToLong()
            val msNaFonte = c.inicioMs + (msNaLinha * c.velocidade).toLong()
            val quadro = miniatura(c.uri, msNaFonte.coerceAtMost(c.fimMs), altura.toInt(), c.ehImagem)
            if (quadro != null && !quadro.isRecycled) {
                // Corte central para preencher o ladrilho.
                val razao = largura / altura
                val lq = quadro.width.toFloat()
                val aq = quadro.height.toFloat()
                if (lq / aq > razao) {
                    val l = (aq * razao).toInt()
                    origemDaImagem.set(((lq - l) / 2).toInt(), 0, ((lq + l) / 2).toInt(), aq.toInt())
                } else {
                    val a = (lq / razao).toInt()
                    origemDaImagem.set(0, ((aq - a) / 2).toInt(), lq.toInt(), ((aq + a) / 2).toInt())
                }
                destinoDaImagem.set(x, caixa.top, x + largura, caixa.bottom)
                canvas.drawBitmap(quadro, origemDaImagem, destinoDaImagem, tintaDaImagem)
            }
            x += largura
        }
        canvas.restore()
    }

    private fun desenharSelos(canvas: Canvas, c: com.chromebrothers.navegador.regras.ClipeDoProjetoDeVideo, caixa: RectF) {
        val selos = buildList {
            if (c.ehImagem) add("imagem")
            if (c.velocidade != 1f) add(formatarVelocidade(c.velocidade))
            if (c.semAudio) add("sem áudio")
        }
        if (selos.isEmpty() || caixa.width() < 40f * d) return
        val texto = selos.joinToString(" · ")
        val largura = tintaDoSelo.measureText(texto) + 10f * d
        val esquerda = caixa.left + 4f * d
        val topo = caixa.top + 4f * d
        canvas.drawRoundRect(esquerda, topo, esquerda + largura, topo + 16f * d, 4f * d, 4f * d, tintaDoFundoDoSelo)
        canvas.drawText(texto, esquerda + 5f * d, topo + 12f * d, tintaDoSelo)
    }

    private fun desenharAlca(canvas: Canvas, esquerda: Float, topo: Float, direita: Float, altura: Float = alturaDoClipe) {
        retangulo.set(esquerda, topo, direita, topo + altura)
        canvas.drawRoundRect(retangulo, 4f * d, 4f * d, tintaDaAlca)
        val meio = (esquerda + direita) / 2f
        canvas.drawLine(meio, topo + altura * 0.35f, meio, topo + altura * 0.65f, tintaDoTracoDaAlca)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val altura = (topoDaFaixa(faixasVisiveis()) + 6f * d).toInt()
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), resolveSize(altura, heightMeasureSpec))
    }

    // ---- toque ----

    private enum class ParteDoAudio { INICIO, FIM, CORPO }

    /** O toque começou no bloco de áudio selecionado: numa alça ou no corpo (arrasta o bloco). */
    private var mexendoNoAudio: ParteDoAudio? = null
    private var mexeuNoAudio = false
    private var msDoToqueNoAudio = 0L
    /** Bloco no começo do gesto (o ímã das alças calcula a borda a partir dele). */
    private var audioNoToque: com.chromebrothers.navegador.regras.AudioDoProjetoDeVideo? = null
    /** O toque começou no corpo de um bloco vinculado: avisa uma vez se o dedo andar. */
    private var avisarVinculado: Int? = null
    /** Bloco vinculado: só troca de trilha (o tempo dele não muda). */
    private var soVertical = false
    private var yAoComecar = 0f
    private var andouNaHorizontal = false

    private fun toqueNoAudioSelecionado(x: Float, y: Float): ParteDoAudio? {
        val i = audioSelecionado ?: return null
        val a = projeto.audios.getOrNull(i) ?: return null
        val topo = topoDaFaixa(faixasDosAudios.getOrElse(i) { 0 })
        if (y < topo - 6f * d || y > topo + alturaDoAudio + 6f * d) return null
        val esquerda = xDe(a.posicaoMs)
        val direita = xDe(a.fimNaLinhaMs)
        val folga = 10f * d
        return when {
            x in (esquerda - larguraDaAlca - folga)..(esquerda + folga) -> ParteDoAudio.INICIO
            x in (direita - folga)..(direita + larguraDaAlca + folga) -> ParteDoAudio.FIM
            x in esquerda..direita -> ParteDoAudio.CORPO
            else -> null
        }
    }

    private val rolagem = OverScroller(context)
    private var xAoComecar = 0f

    private val pinca = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(detector: ScaleGestureDetector): Boolean {
            pxPorSegundo = (pxPorSegundo * detector.scaleFactor).coerceIn(6f * d, 600f * d)
            invalidate()
            return true
        }
    })

    private val gestos = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent): Boolean {
            rolagem.forceFinished(true)
            return true
        }

        override fun onSingleTapUp(e: MotionEvent): Boolean {
            if (canetaNoVazio(e)) {
                if (!multipla) {
                    if (selecionado != null) { selecionado = null; ouvinte?.aoSelecionar(null) }
                    if (audioSelecionado != null) { audioSelecionado = null; ouvinte?.aoSelecionarAudio(null) }
                }
                return true
            }
            if (multipla) {
                audioEm(e.x, e.y)?.let { i -> marcados = marcados.alternarAudio(projeto.audios[i].id) }
                    ?: clipeEm(e.x, e.y)?.let { i ->
                        marcados = com.chromebrothers.navegador.regras.SelecaoDoProjetoDeVideoDoEstudio.alternarClipe(projeto, marcados, projeto.clipes[i].id)
                    }
                ouvinte?.aoMarcar(marcados)
                return true
            }
            if (naTrilhaDePlanos(e.y)) {
                val pl = planoEm(e.x, e.y)
                val novo = if (pl == null || pl.id == planoSelecionado) null else pl.id
                val tinhaClipe = selecionado != null
                val tinhaAudio = audioSelecionado != null
                planoSelecionado = novo
                if (novo == null) {
                    // Tocou no vazio da trilha: tira qualquer seleção.
                    selecionado = null
                    audioSelecionado = null
                }
                if (tinhaClipe && selecionado == null) ouvinte?.aoSelecionar(null)
                if (tinhaAudio && audioSelecionado == null) ouvinte?.aoSelecionarAudio(null)
                ouvinte?.aoSelecionarPlano(novo)
                return true
            }
            val ms = msDe(e.x)
            if (e.y >= topoDoAudio - espacoEntreFaixas) {
                val faixa = ((e.y - topoDoAudio) / (alturaDoAudio + espacoEntreFaixas)).toInt().coerceAtLeast(0)
                val indice = blocoEm(ms, faixa)
                audioSelecionado = if (indice == audioSelecionado) null else indice
                if (audioSelecionado != null && selecionado != null) {
                    selecionado = null
                    ouvinte?.aoSelecionar(null)
                }
                ouvinte?.aoSelecionarAudio(audioSelecionado)
                return true
            }
            val indice = clipeEm(e.x, e.y)
            selecionado = if (indice == selecionado) null else indice
            if (selecionado != null && audioSelecionado != null) {
                audioSelecionado = null
                ouvinte?.aoSelecionarAudio(null)
            }
            ouvinte?.aoSelecionar(selecionado)
            return true
        }

        // O toque longo sobre clipe/bloco é tratado por [levantar] (com tempo próprio).
        override fun onLongPress(e: MotionEvent) = Unit

        override fun onScroll(e1: MotionEvent?, e2: MotionEvent, dx: Float, dy: Float): Boolean {
            avisarVinculado?.let { i ->
                if (abs(e2.x - xAoComecar) > 6f * d) {
                    avisarVinculado = null
                    ouvinte?.aoTentarMoverAudioVinculado(i)
                }
            }
            if (pinca.isInProgress || mexendoNoVideo != null || mexendoNoAudio != null) return false
            if (abs(e2.x - xAoComecar) < 2f * d) return true
            navegarPara(posicaoMs + (dx / pxPorMs).roundToLong())
            return true
        }

        override fun onFling(e1: MotionEvent?, e2: MotionEvent, vx: Float, vy: Float): Boolean {
            if (mexendoNoVideo != null || mexendoNoAudio != null) return false
            val total = EdicaoDoProjetoDeVideoDoEstudio.duracaoTotalMs(projeto)
            rolagem.fling(
                (posicaoMs * pxPorMs).toInt(), 0, -vx.toInt(), 0,
                0, (total * pxPorMs).toInt(), 0, 0,
            )
            postInvalidateOnAnimation()
            return true
        }
    })

    override fun computeScroll() {
        if (rolagem.computeScrollOffset()) {
            navegarPara((rolagem.currX / pxPorMs).roundToLong())
            postInvalidateOnAnimation()
        }
    }

    /** O gesto começou na coluna de trilhas: não navega nem seleciona. */
    private var naColuna = false
    private var colunaConsumida = false
    private var yNaColuna = 0f
    private val segurarNaColuna = Runnable {
        colunaConsumida = true
        val alvo = linhasDoCabecalho.firstOrNull { yNaColuna in it.first }?.second ?: return@Runnable
        performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
        ouvinte?.aoTocarNoCabecalho(alvo, AcaoDoCabecalho.NOME)
    }

    private fun toqueNaColuna(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                colunaConsumida = false
                yNaColuna = event.y
                xAoComecar = event.x
                postDelayed(segurarNaColuna, android.view.ViewConfiguration.getLongPressTimeout().toLong())
            }
            MotionEvent.ACTION_MOVE -> if (abs(event.y - yNaColuna) > 10f * d || abs(event.x - xAoComecar) > 10f * d) {
                removeCallbacks(segurarNaColuna)
                colunaConsumida = true
            }
            MotionEvent.ACTION_UP -> {
                removeCallbacks(segurarNaColuna)
                naColuna = false
                if (!colunaConsumida) {
                    zonas.firstOrNull { it.caixa.contains(event.x, event.y) }?.let { ouvinte?.aoTocarNoCabecalho(it.alvo, it.acao) }
                }
            }
            MotionEvent.ACTION_CANCEL -> {
                removeCallbacks(segurarNaColuna)
                naColuna = false
            }
        }
        return true
    }

    // ---- caneta (S Pen): atalhos; tudo continua possível com o dedo ----

    private fun ehCaneta(e: MotionEvent) = e.pointerCount > 0 &&
        (e.getToolType(0) == MotionEvent.TOOL_TYPE_STYLUS || e.getToolType(0) == MotionEvent.TOOL_TYPE_ERASER)

    /** Onde a caneta paira (ms), para a guia e a prévia daquele ponto. */
    private var pairandoMs: Long? = null

    override fun onHoverEvent(event: MotionEvent): Boolean {
        if (!ehCaneta(event)) return super.onHoverEvent(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_HOVER_ENTER, MotionEvent.ACTION_HOVER_MOVE -> {
                val ms = if (event.x < larguraDoCabecalho) null
                else msDe(event.x).coerceIn(0L, EdicaoDoProjetoDeVideoDoEstudio.duracaoTotalMs(projeto))
                if (ms != pairandoMs) {
                    pairandoMs = ms
                    ouvinte?.aoPairar(ms)
                    invalidate()
                }
            }
            MotionEvent.ACTION_HOVER_EXIT -> if (pairandoMs != null) {
                pairandoMs = null
                ouvinte?.aoPairar(null)
                invalidate()
            }
        }
        return true
    }

    private val tintaDoPairar = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#B3FFFFFF")
        strokeWidth = 1.5f * resources.displayMetrics.density
        pathEffect = android.graphics.DashPathEffect(floatArrayOf(6f * resources.displayMetrics.density, 4f * resources.displayMetrics.density), 0f)
    }
    private val tintaDoFundoDoPairar = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#E6202329") }
    private val tintaDoTextoDoPairar = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#F4F7FB")
        textSize = 11f * resources.displayMetrics.density
        typeface = android.graphics.Typeface.MONOSPACE
    }

    private fun desenharPairar(canvas: Canvas) {
        val ms = pairandoMs ?: return
        val x = xDe(ms)
        canvas.drawLine(x, alturaDaRegua, x, height.toFloat(), tintaDoPairar)
        val texto = "%d:%02d.%02d".format(ms / 60_000, (ms / 1000) % 60, (ms % 1000) / 10)
        val largura = tintaDoTextoDoPairar.measureText(texto) + 12f * d
        val esquerda = (x - largura / 2).coerceIn(larguraDoCabecalho, width - largura)
        retangulo.set(esquerda, 0f, esquerda + largura, alturaDaRegua)
        canvas.drawRoundRect(retangulo, 4f * d, 4f * d, tintaDoFundoDoPairar)
        canvas.drawText(texto, esquerda + 6f * d, alturaDaRegua - 5f * d, tintaDoTextoDoPairar)
    }

    /** Laço: caneta encostada com o botão lateral apertado desenha um retângulo; o que ele tocar é marcado. */
    private var laco: RectF? = null
    private val tintaDoLaco = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#33F5C518") }
    private val tintaDaBordaDoLaco = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.5f * resources.displayMetrics.density
        color = Color.parseColor("#F5C518")
    }

    private fun desenharLaco(canvas: Canvas) {
        val r = laco ?: return
        canvas.drawRect(r, tintaDoLaco)
        canvas.drawRect(r, tintaDaBordaDoLaco)
    }

    private fun toqueDoLaco(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (!ehCaneta(event) || event.buttonState and MotionEvent.BUTTON_STYLUS_PRIMARY == 0) return false
                laco = RectF(event.x, event.y, event.x, event.y)
                invalidate()
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val r = laco ?: return false
                r.set(minOf(xAoComecar, event.x), minOf(yAoComecar, event.y), maxOf(xAoComecar, event.x), maxOf(yAoComecar, event.y))
                invalidate()
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val r = laco ?: return false
                laco = null
                invalidate()
                if (event.actionMasked == MotionEvent.ACTION_UP) {
                    val rapido = event.eventTime - event.downTime < 400
                    when {
                        r.width() <= 8f * d && r.height() <= 8f * d -> ouvinte?.aoTocarComBotaoDaCaneta()
                        // Risco rápido, estreito e em pé: tesoura na agulha, só no que está marcado (onde riscou não importa).
                        rapido && r.width() < 24f * d && r.height() > 30f * d && r.height() > r.width() * 2 ->
                            ouvinte?.aoRiscarParaCortar()
                        else -> ouvinte?.aoLaco(pegosPeloLaco(r))
                    }
                }
                return true
            }
        }
        return laco != null
    }

    private fun pegosPeloLaco(r: RectF): com.chromebrothers.navegador.regras.SelecaoDoEstudio {
        val caixa = RectF()
        val clipes = projeto.clipes.indices.filter { k ->
            val c = projeto.clipes[k]
            val topo = topoDaLinhaDeVideo(linhaDoClipe(k))
            caixa.set(xDe(c.posicaoMs), topo, xDe(c.fimNaLinhaMs), topo + alturaDoClipe)
            RectF.intersects(caixa, r)
        }.mapTo(mutableSetOf()) { projeto.clipes[it].id }
        val audios = projeto.audios.indices.filter { i ->
            val a = projeto.audios[i]
            val topo = topoDoBloco(i)
            caixa.set(xDe(a.posicaoMs), topo, xDe(a.fimNaLinhaMs), topo + alturaDoAudio)
            RectF.intersects(caixa, r)
        }.mapTo(mutableSetOf()) { projeto.audios[it].id }
        return com.chromebrothers.navegador.regras.SelecaoDoEstudio(clipes, audios)
    }

    // ---- toque com vários dedos: dois desfaz, três refaz ----

    private var dedosNoToque = 0
    private var dedosMexeram = false
    private val ondeOsDedosEncostaram = mutableMapOf<Int, Pair<Float, Float>>()

    private fun acompanharDedos(event: MotionEvent) {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                dedosNoToque = 1
                dedosMexeram = ehCaneta(event)
                ondeOsDedosEncostaram.clear()
                ondeOsDedosEncostaram[event.getPointerId(0)] = event.x to event.y
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                dedosNoToque = maxOf(dedosNoToque, event.pointerCount)
                val k = event.actionIndex
                ondeOsDedosEncostaram[event.getPointerId(k)] = event.getX(k) to event.getY(k)
            }
            MotionEvent.ACTION_MOVE -> if (!dedosMexeram) {
                for (k in 0 until event.pointerCount) {
                    val (x, y) = ondeOsDedosEncostaram[event.getPointerId(k)] ?: continue
                    if (abs(event.getX(k) - x) > 12f * d || abs(event.getY(k) - y) > 12f * d) dedosMexeram = true
                }
            }
            MotionEvent.ACTION_UP -> {
                val rapido = event.eventTime - event.downTime < 350
                if (dedosNoToque in 2..3 && !dedosMexeram && rapido) ouvinte?.aoTocarComDedos(dedosNoToque)
                dedosNoToque = 0
            }
            MotionEvent.ACTION_CANCEL -> dedosNoToque = 0
        }
    }

    /** Toque da caneta num lugar vazio: leva a agulha até ali. */
    private fun canetaNoVazio(e: MotionEvent): Boolean {
        if (!ehCaneta(e) || audioEm(e.x, e.y) != null || clipeEm(e.x, e.y) != null) return false
        ouvinte?.aoComecarANavegar()
        navegarPara(msDe(e.x))
        return true
    }

    // ---- modo de vários ----

    /** Bloco de áudio sob o ponto. */
    private fun audioEm(x: Float, y: Float): Int? {
        if (y < topoDoAudio - espacoEntreFaixas) return null
        val faixa = ((y - topoDoAudio) / (alturaDoAudio + espacoEntreFaixas)).toInt().coerceAtLeast(0)
        return blocoEm(msDe(x), faixa)
    }

    private fun marcadoEm(x: Float, y: Float): Boolean {
        audioEm(x, y)?.let { return projeto.audios[it].id in marcados.audios }
        clipeEm(x, y)?.let { return projeto.clipes[it].id in marcados.clipes }
        return false
    }

    /** Arrastar um marcado leva o lote; o resto (tocar, rolar, pinça) segue como sempre. */
    private fun toqueNoModoDeVarios(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                mexeuNoLote = false
                movendoLote = !marcados.vazia && marcadoEm(event.x, event.y)
                if (!movendoLote) ouvinte?.aoComecarANavegar()
            }
            MotionEvent.ACTION_MOVE -> if (movendoLote) {
                val dx = event.x - xAoComecar
                if (!mexeuNoLote && abs(dx) <= 6f * d) return true
                if (!mexeuNoLote) {
                    mexeuNoLote = true
                    rolagem.forceFinished(true)
                    cancelarGestos(event)
                }
                ouvinte?.aoMoverLote((dx / pxPorMs).roundToLong())?.let { projeto = it }
                invalidate()
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> if (movendoLote) {
                movendoLote = false
                if (mexeuNoLote) {
                    mexeuNoLote = false
                    ouvinte?.aoTerminarDeMoverLote()
                    invalidate()
                    return true
                }
            }
        }
        pinca.onTouchEvent(event)
        if (!pinca.isInProgress) gestos.onTouchEvent(event)
        return true
    }

    // ---- toque longo: solta o clipe/bloco para trocar de trilha ----

    /** O item sob o dedo foi segurado: agora pode ir para outra trilha. */
    private var levantado = false
    private var audioLevantado: Int? = null
    private var eventoDoToque: MotionEvent? = null
    private val levantar = Runnable { levantarSobODedo() }

    private fun levantarSobODedo() {
        val e = eventoDoToque ?: return
        if (pinca.isInProgress) return
        val x = xAoComecar
        val y = yAoComecar
        val k = clipeEm(x, y)
        if (k != null) {
            val c = projeto.clipes.getOrNull(k) ?: return
            levantado = true
            if (selecionado != k) {
                selecionado = k
                if (audioSelecionado != null) {
                    audioSelecionado = null
                    ouvinte?.aoSelecionarAudio(null)
                }
                ouvinte?.aoSelecionar(k)
            }
            mexendoNoAudio = null
            mexendoNoVideo = ParteDoClipe.CORPO
            mexeuNoVideo = false
            indiceNoToque = k
            clipeNoToque = c
            msDoArraste = c.posicaoMs
            cancelarGestos(e)
            performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
            invalidate()
            return
        }
        if (y < topoDoAudio - espacoEntreFaixas) return
        val faixa = ((y - topoDoAudio) / (alturaDoAudio + espacoEntreFaixas)).toInt().coerceAtLeast(0)
        val i = blocoEm(msDe(x), faixa) ?: return
        val a = projeto.audios.getOrNull(i) ?: return
        levantado = true
        audioLevantado = i
        if (audioSelecionado != i) {
            audioSelecionado = i
            if (selecionado != null) {
                selecionado = null
                ouvinte?.aoSelecionar(null)
            }
            ouvinte?.aoSelecionarAudio(i)
        }
        avisarVinculado = null
        mexendoNoVideo = null
        mexendoNoAudio = ParteDoAudio.CORPO
        mexeuNoAudio = false
        audioNoToque = a
        msDoToqueNoAudio = a.posicaoMs
        // Vinculado: só troca de trilha (o tempo segue o do clipe).
        soVertical = a.vinculado
        cancelarGestos(e)
        performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
        invalidate()
    }

    /** Antes de [onTouchEvent] tratar: arma, desarma e conclui o toque longo. */
    private fun acompanharToqueLongo(event: MotionEvent) {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                levantado = false
                audioLevantado = null
                eventoDoToque?.recycle()
                eventoDoToque = MotionEvent.obtain(event)
                removeCallbacks(levantar)
                // Sobre a alça do selecionado o gesto é aparar, não levantar.
                val alca = parteDoSelecionado(event.x, event.y).let { it == ParteDoClipe.INICIO || it == ParteDoClipe.FIM } ||
                    toqueNoAudioSelecionado(event.x, event.y).let { it == ParteDoAudio.INICIO || it == ParteDoAudio.FIM }
                if (!alca) postDelayed(levantar, android.view.ViewConfiguration.getLongPressTimeout().toLong())
            }
            MotionEvent.ACTION_MOVE -> if (!levantado) {
                val dx = abs(event.x - xAoComecar)
                val dy = abs(event.y - yAoComecar)
                if (ehCaneta(event) && dy > 12f * d && dy > dx * 1.2f) {
                    // Caneta não esbarra sem querer: puxou na vertical, já solta o item para outra trilha.
                    removeCallbacks(levantar)
                    levantarSobODedo()
                } else if (dx > 10f * d || dy > 10f * d) {
                    removeCallbacks(levantar)
                }
            }
            MotionEvent.ACTION_POINTER_DOWN -> removeCallbacks(levantar)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                removeCallbacks(levantar)
                val i = audioLevantado
                val parado = abs(event.x - xAoComecar) <= 10f * d && abs(event.y - yAoComecar) <= 10f * d
                // Segurou um bloco de áudio e soltou sem arrastar: o menu de antes (separar sons).
                if (i != null && parado && event.actionMasked == MotionEvent.ACTION_UP) post { ouvinte?.aoSegurarAudio(i) }
            }
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        parent?.requestDisallowInterceptTouchEvent(true)
        if (event.actionMasked == MotionEvent.ACTION_DOWN) naColuna = event.x < larguraDoCabecalho
        if (naColuna) return toqueNaColuna(event)
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            xAoComecar = event.x
            yAoComecar = event.y
        }
        acompanharDedos(event)
        if (toqueDoLaco(event)) return true
        if (multipla) return toqueNoModoDeVarios(event)
        if (toqueNosPlanos(event)) return true
        acompanharToqueLongo(event)
        if (toqueNoVideo(event)) return true
        if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) guiaMs = null
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                xAoComecar = event.x
                yAoComecar = event.y
                mexeuNoAudio = false
                guiaMs = null
                destino = null
                avisarVinculado = null
                soVertical = false
                andouNaHorizontal = false
                mexendoNoAudio = toqueNoAudioSelecionado(event.x, event.y)
                audioNoToque = audioSelecionado?.let { projeto.audios.getOrNull(it) }
                if (mexendoNoAudio == ParteDoAudio.CORPO && audioNoToque?.vinculado == true) {
                    // Vinculado ao vídeo: o corpo não anda no tempo (o dedo navega, ou, na vertical, troca de trilha).
                    mexendoNoAudio = null
                    avisarVinculado = audioSelecionado
                }
                if (mexendoNoVideo != null) mexendoNoAudio = null
                if (mexendoNoAudio != null) {
                    val a = projeto.audios[audioSelecionado!!]
                    msDoToqueNoAudio = when (mexendoNoAudio) {
                        ParteDoAudio.INICIO -> a.inicioMs
                        ParteDoAudio.FIM -> a.fimMs
                        else -> a.posicaoMs
                    }
                } else if (mexendoNoVideo == null) {
                    ouvinte?.aoComecarANavegar()
                }
            }
            MotionEvent.ACTION_MOVE -> if (mexendoNoAudio != null) {
                val i = audioSelecionado
                val a = i?.let { projeto.audios.getOrNull(it) }
                if (i != null && a != null && soVertical) {
                    destino = calcularDestino(i, event.y)
                    return true
                }
                if (i != null && a != null && (mexeuNoAudio || abs(event.x - xAoComecar) > 6f * d || abs(event.y - yAoComecar) > 6f * d)) {
                    mexeuNoAudio = true
                    if (abs(event.x - xAoComecar) > 6f * d) andouNaHorizontal = true
                    if (mexendoNoAudio == ParteDoAudio.CORPO) {
                        destino = if (levantado) calcularDestino(i, event.y) else null
                        // Só na vertical: o tempo fica como está (nem o ímã mexe).
                        if (!andouNaHorizontal) return true
                    }
                    val deltaNaLinha = ((event.x - xAoComecar) / pxPorMs).roundToLong()
                    val deltaNaFonte = (deltaNaLinha * a.velocidade).roundToLong()
                    val inicial = audioNoToque ?: a
                    val pontos = { ImaDaLinhaDoTempoDoEstudio.pontos(projeto, semOAudio = i, agulhaMs = posicaoMs) }
                    val v = a.velocidade.toDouble()
                    projeto = when (mexendoNoAudio) {
                        ParteDoAudio.INICIO -> {
                            // Borda esquerda na linha do tempo ↔ início no arquivo.
                            val novo = msDoToqueNoAudio + deltaNaFonte
                            val borda = inicial.posicaoMs + ((novo - inicial.inicioMs) / v).roundToLong()
                            val encaixada = encaixarBorda(borda, pontos)
                            ouvinte?.aoApararAudio(i, inicial.inicioMs + ((encaixada - inicial.posicaoMs) * v).roundToLong(), null)
                        }
                        ParteDoAudio.FIM -> {
                            val novo = msDoToqueNoAudio + deltaNaFonte
                            val borda = a.posicaoMs + ((novo - a.inicioMs) / v).roundToLong()
                            val encaixada = encaixarBorda(borda, pontos)
                            ouvinte?.aoApararAudio(i, null, a.inicioMs + ((encaixada - a.posicaoMs) * v).roundToLong())
                        }
                        else -> {
                            var alvo = msDoToqueNoAudio + deltaNaLinha
                            if (ima) {
                                val e = ImaDaLinhaDoTempoDoEstudio.encaixarBloco(alvo, a.duracaoNaLinhaMs, pontos(), limiarDoImaMs)
                                alvo = e.valor
                                guiaMs = e.guiaMs
                            }
                            ouvinte?.aoMoverAudio(i, alvo)
                        }
                    } ?: projeto
                    invalidate()
                }
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> if (mexendoNoAudio != null) {
                mexendoNoAudio = null
                soVertical = false
                if (mexeuNoAudio) {
                    mexeuNoAudio = false
                    val dest = destino
                    destino = null
                    val i = audioSelecionado
                    if (dest != null && i != null && dest.cabe && event.actionMasked == MotionEvent.ACTION_UP) {
                        ouvinte?.aoMoverAudioParaTrilha(i, dest.trilha)?.let { projeto = it }
                    }
                    // O detector não viu o arraste: sem isto, o "toque longo" dele dispararia depois.
                    val cancelar = MotionEvent.obtain(event).apply { action = MotionEvent.ACTION_CANCEL }
                    gestos.onTouchEvent(cancelar)
                    cancelar.recycle()
                    audioSelecionado?.let { ouvinte?.aoTerminarDeMexerNoAudio(it) }
                    return true
                }
                // Só tocou: segue para o gesto (o toque seleciona/desseleciona).
            }
        }
        pinca.onTouchEvent(event)
        if (!pinca.isInProgress) gestos.onTouchEvent(event)
        return true
    }

    companion object {
        /** Títulos com quebra de linha (prompt dos geradores) viram uma linha só no bloco. */
        private val ESPACOS = Regex("\\s+")

        fun tempo(ms: Long): String {
            val s = ms / 1000
            return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, (s / 60) % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
        }

        fun formatarVelocidade(v: Float): String =
            (if (v == v.toInt().toFloat()) v.toInt().toString() else v.toString().trimEnd('0')) + "x"
    }
}
