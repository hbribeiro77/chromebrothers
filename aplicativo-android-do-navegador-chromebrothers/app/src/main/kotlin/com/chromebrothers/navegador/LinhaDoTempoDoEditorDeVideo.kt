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
        /** Toque longo num bloco de áudio (já fica selecionado). */
        fun aoSegurarAudio(indice: Int) = Unit
        /** Tentou arrastar um bloco vinculado ao vídeo (ele não sai do lugar). */
        fun aoTentarMoverAudioVinculado(indice: Int) = Unit
        /** Toque num controle da coluna de trilhas (toque longo no nome: [AcaoDoCabecalho.NOME]). */
        fun aoTocarNoCabecalho(alvo: AlvoDoCabecalho, acao: AcaoDoCabecalho) = Unit
    }

    sealed class AlvoDoCabecalho {
        object Video : AlvoDoCabecalho()
        data class Trilha(val id: String) : AlvoDoCabecalho()
        data class Grupo(val id: String) : AlvoDoCabecalho()
    }

    enum class AcaoDoCabecalho { VISIVEL, MUDO, VOLUME, EXPANDIR, NOME }

    var ouvinte: Ouvinte? = null
    var projeto = ProjetoDeVideoDoEstudio()
        set(valor) {
            field = valor
            if (selecionado != null && selecionado!! !in valor.clipes.indices) selecionado = null
            if (audioSelecionado != null && audioSelecionado!! !in valor.audios.indices) audioSelecionado = null
            linhasDeAudio = TrilhasDoProjetoDeVideoDoEstudio.linhas(valor)
            faixasDosAudios = TrilhasDoProjetoDeVideoDoEstudio.linhaDosBlocos(valor)
            organizado = TrilhasDoProjetoDeVideoDoEstudio.organizar(valor)
            val faixas = faixasVisiveis()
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
            invalidate()
        }

    /** Bloco selecionado na faixa de áudio (exclusivo com [selecionado]). */
    var audioSelecionado: Int? = null
        set(valor) {
            field = valor
            invalidate()
        }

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

    /** Onde um clipe arrastado da gaveta vai entrar (índice de inserção); null: nada sendo arrastado. */
    var marcaDeInsercao: Int? = null
        set(valor) {
            if (field == valor) return
            field = valor
            invalidate()
        }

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
    private val alturaDoClipe = 58f * d
    private val larguraDaAlca = 14f * d
    private val raio = 8f * d
    private val topoDoClipe get() = alturaDaRegua + 6f * d
    private val alturaDoAudio = 30f * d
    private val espacoEntreFaixas = 4f * d
    private val topoDoAudio get() = topoDoClipe + alturaDoClipe + 8f * d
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
        val topo = alturaDaRegua + 6f * d
        canvas.save()
        canvas.clipRect(larguraDoCabecalho, 0f, width.toFloat(), height.toFloat())
        desenharRegua(canvas)
        var inicio = 0L
        projeto.clipes.forEachIndexed { i, c ->
            val esquerda = xDe(inicio)
            val direita = xDe(inicio + c.duracaoNaLinhaMs)
            inicio += c.duracaoNaLinhaMs
            if (direita < 0 || esquerda > width) return@forEachIndexed
            retangulo.set(esquerda + 1f * d, topo, direita - 1f * d, topo + alturaDoClipe)
            canvas.drawRoundRect(retangulo, raio, raio, tintaDoClipe)
            desenharFilmstrip(canvas, c, retangulo)
            desenharSelos(canvas, c, retangulo)
        }
        selecionado?.let { i ->
            val c = projeto.clipes.getOrNull(i) ?: return@let
            val esquerda = xDe(EdicaoDoProjetoDeVideoDoEstudio.inicioNaLinhaMs(projeto, i))
            val direita = esquerda + c.duracaoNaLinhaMs * pxPorMs
            retangulo.set(esquerda, topo, direita, topo + alturaDoClipe)
            canvas.drawRoundRect(retangulo, raio, raio, tintaDaBorda)
            desenharAlca(canvas, esquerda - larguraDaAlca, topo, esquerda + 2f * d)
            desenharAlca(canvas, direita - 2f * d, topo, direita + larguraDaAlca)
        }
        desenharFaixasDeAudio(canvas)
        marcaDeInsercao?.let { i ->
            val x = xDe(EdicaoDoProjetoDeVideoDoEstudio.inicioNaLinhaMs(projeto, i))
            retangulo.set(x - 3f * d, topo - 4f * d, x + 3f * d, topo + alturaDoClipe + 4f * d)
            canvas.drawRoundRect(retangulo, 3f * d, 3f * d, tintaDaAlca)
        }
        if (!organizado.trilhaDeVideo.visivel) {
            // Trilha escondida: a imagem sai preta.
            retangulo.set(larguraDoCabecalho, topo, width.toFloat(), topo + alturaDoClipe)
            canvas.drawRect(retangulo, tintaDoEscondido)
        }
        val meio = centro
        canvas.drawLine(meio, alturaDaRegua, meio, height.toFloat(), tintaDaAgulha)
        guiaMs?.let { ms ->
            val x = xDe(ms)
            canvas.drawLine(x, alturaDaRegua, x, height.toFloat(), tintaDaGuia)
        }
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
        canvas.drawLine(c, 0f, c, height.toFloat(), tintaDaDivisaDoCabecalho)
        canvas.drawText("Trilhas", 10f * d, alturaDaRegua - 4f * d, tintaDoControle)
        // Vídeo: nome em cima, olho, som e volume embaixo.
        val v = organizado.trilhaDeVideo
        val topoV = topoDoClipe
        canvas.drawText("🎬 Vídeo", 10f * d, topoV + 18f * d, tintaDoNomeDaTrilha)
        val linhaDosControles = topoV + alturaDoClipe - 14f * d
        controle(canvas, if (v.visivel) "👁" else "🚫", 10f * d, linhaDosControles, AlvoDoCabecalho.Video, AcaoDoCabecalho.VISIVEL)
        controle(canvas, if (v.mudo) "🔇" else "🔊", 42f * d, linhaDosControles, AlvoDoCabecalho.Video, AcaoDoCabecalho.MUDO)
        volumeNaColuna(canvas, v.volume, v.mudo, 74f * d, linhaDosControles, AlvoDoCabecalho.Video)
        linhasDoCabecalho += (topoV..topoV + alturaDoClipe) to AlvoDoCabecalho.Video
        canvas.drawLine(0f, topoV + alturaDoClipe + 4f * d, c, topoV + alturaDoClipe + 4f * d, tintaDaDivisaDoCabecalho)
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
        if (audios.isEmpty()) {
            val topo = topoDaFaixa(0)
            retangulo.set(larguraDoCabecalho + 4f * d, topo, width - 4f * d, topo + alturaDoAudio)
            canvas.drawRoundRect(retangulo, raio, raio, tintaDaFaixaVazia)
            val dica = context.getString(R.string.estudio_faixa_de_audio_vazia)
            canvas.drawText(dica, larguraDoCabecalho + 14f * d, topo + alturaDoAudio / 2f + 4f * d, tintaDaDicaDoAudio)
        }
        audios.forEachIndexed { i, a ->
            val esquerda = xDe(a.posicaoMs)
            val direita = xDe(a.fimNaLinhaMs)
            if (direita < 0 || esquerda > width) return@forEachIndexed
            val topo = topoDaFaixa(faixasDosAudios.getOrElse(i) { 0 })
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
        audioSelecionado?.let { i ->
            val a = audios.getOrNull(i) ?: return@let
            val topo = topoDaFaixa(faixasDosAudios.getOrElse(i) { 0 })
            val esquerda = xDe(a.posicaoMs)
            val direita = xDe(a.fimNaLinhaMs)
            retangulo.set(esquerda, topo, direita, topo + alturaDoAudio)
            canvas.drawRoundRect(retangulo, raio / 2, raio / 2, tintaDaBorda)
            desenharAlca(canvas, esquerda - larguraDaAlca, topo, esquerda + 2f * d, alturaDoAudio)
            desenharAlca(canvas, direita - 2f * d, topo, direita + larguraDaAlca, alturaDoAudio)
        }
        marcaDeAudioMs?.let { ms ->
            val x = xDe(ms)
            retangulo.set(x - 3f * d, topoDoAudio - 4f * d, x + 3f * d, topoDaFaixa(faixasVisiveis() - 1) + alturaDoAudio + 4f * d)
            canvas.drawRoundRect(retangulo, 3f * d, 3f * d, tintaDaOndaDoAudio)
        }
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
    private var aparando: Int? = null
    private var aparandoNoInicio = false
    private var msDoToqueAoAparar = 0L
    private var limiteDoAparoMs = 0L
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
            val indice = if (e.y < alturaDaRegua || e.y > topoDoClipe + alturaDoClipe + 4f * d) null else indiceEm(ms)
            selecionado = if (indice == selecionado) null else indice
            if (selecionado != null && audioSelecionado != null) {
                audioSelecionado = null
                ouvinte?.aoSelecionarAudio(null)
            }
            ouvinte?.aoSelecionar(selecionado)
            return true
        }

        override fun onLongPress(e: MotionEvent) {
            // O arraste do bloco selecionado não passa os MOVE ao detector: o "longo" dispararia no meio dele.
            if (mexeuNoAudio || aparando != null || pinca.isInProgress) return
            if (e.y < topoDoAudio - espacoEntreFaixas) return
            val faixa = ((e.y - topoDoAudio) / (alturaDoAudio + espacoEntreFaixas)).toInt().coerceAtLeast(0)
            val indice = blocoEm(msDe(e.x), faixa) ?: return
            mexendoNoAudio = null
            if (audioSelecionado != indice) {
                audioSelecionado = indice
                if (selecionado != null) {
                    selecionado = null
                    ouvinte?.aoSelecionar(null)
                }
                ouvinte?.aoSelecionarAudio(indice)
                invalidate()
            }
            performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
            ouvinte?.aoSegurarAudio(indice)
        }

        override fun onScroll(e1: MotionEvent?, e2: MotionEvent, dx: Float, dy: Float): Boolean {
            avisarVinculado?.let { i ->
                if (abs(e2.x - xAoComecar) > 6f * d) {
                    avisarVinculado = null
                    ouvinte?.aoTentarMoverAudioVinculado(i)
                }
            }
            if (pinca.isInProgress || aparando != null || mexendoNoAudio != null) return false
            if (abs(e2.x - xAoComecar) < 2f * d) return true
            navegarPara(posicaoMs + (dx / pxPorMs).roundToLong())
            return true
        }

        override fun onFling(e1: MotionEvent?, e2: MotionEvent, vx: Float, vy: Float): Boolean {
            if (aparando != null || mexendoNoAudio != null) return false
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

    private fun indiceEm(ms: Long): Int? {
        var inicio = 0L
        projeto.clipes.forEachIndexed { i, c ->
            if (ms >= inicio && ms < inicio + c.duracaoNaLinhaMs) return i
            inicio += c.duracaoNaLinhaMs
        }
        return null
    }

    /** Toque numa alça do selecionado? Devolve (índice, é a do início). */
    private fun alcaEm(x: Float, y: Float): Pair<Int, Boolean>? {
        val i = selecionado ?: return null
        val c = projeto.clipes.getOrNull(i) ?: return null
        if (y < alturaDaRegua || y > topoDoClipe + alturaDoClipe + 4f * d) return null
        val esquerda = xDe(EdicaoDoProjetoDeVideoDoEstudio.inicioNaLinhaMs(projeto, i))
        val direita = esquerda + c.duracaoNaLinhaMs * pxPorMs
        val folga = 10f * d
        return when {
            x in (esquerda - larguraDaAlca - folga)..(esquerda + folga) -> i to true
            x in (direita - folga)..(direita + larguraDaAlca + folga) -> i to false
            else -> null
        }
    }

    /** O gesto começou na coluna de trilhas: não navega nem seleciona. */
    private var naColuna = false
    private var colunaConsumida = false
    private var yNaColuna = 0f
    private val segurarNaColuna = Runnable {
        colunaConsumida = true
        val alvo = linhasDoCabecalho.firstOrNull { yNaColuna in it.first }?.second ?: return@Runnable
        if (alvo == AlvoDoCabecalho.Video) return@Runnable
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

    override fun onTouchEvent(event: MotionEvent): Boolean {
        parent?.requestDisallowInterceptTouchEvent(true)
        if (event.actionMasked == MotionEvent.ACTION_DOWN) naColuna = event.x < larguraDoCabecalho
        if (naColuna) return toqueNaColuna(event)
        if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) guiaMs = null
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                xAoComecar = event.x
                mexeuNoAudio = false
                guiaMs = null
                avisarVinculado = null
                mexendoNoAudio = toqueNoAudioSelecionado(event.x, event.y)
                audioNoToque = audioSelecionado?.let { projeto.audios.getOrNull(it) }
                if (mexendoNoAudio == ParteDoAudio.CORPO && audioNoToque?.vinculado == true) {
                    // Vinculado ao vídeo: o corpo não arrasta (o dedo navega); as alças continuam aparando.
                    mexendoNoAudio = null
                    avisarVinculado = audioSelecionado
                }
                val alca = if (mexendoNoAudio != null) null else alcaEm(event.x, event.y)
                if (mexendoNoAudio != null) {
                    val a = projeto.audios[audioSelecionado!!]
                    msDoToqueNoAudio = when (mexendoNoAudio) {
                        ParteDoAudio.INICIO -> a.inicioMs
                        ParteDoAudio.FIM -> a.fimMs
                        else -> a.posicaoMs
                    }
                } else if (alca != null) {
                    aparando = alca.first
                    aparandoNoInicio = alca.second
                    val c = projeto.clipes[alca.first]
                    msDoToqueAoAparar = if (alca.second) c.inicioMs else c.fimMs
                    limiteDoAparoMs = msDoToqueAoAparar
                } else {
                    ouvinte?.aoComecarANavegar()
                }
            }
            MotionEvent.ACTION_MOVE -> if (mexendoNoAudio != null) {
                val i = audioSelecionado
                val a = i?.let { projeto.audios.getOrNull(it) }
                if (i != null && a != null && (mexeuNoAudio || abs(event.x - xAoComecar) > 6f * d)) {
                    mexeuNoAudio = true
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
            } else aparando?.let { i ->
                val c = projeto.clipes.getOrNull(i) ?: return@let
                val deltaMs = ((event.x - xAoComecar) / pxPorMs * c.velocidade).roundToLong()
                var alvo = msDoToqueAoAparar + deltaMs
                if (!aparandoNoInicio) {
                    // Borda direita do clipe: gruda nas emendas de antes e nos blocos de áudio que não andam junto.
                    val inicioDoClipe = EdicaoDoProjetoDeVideoDoEstudio.inicioNaLinhaMs(projeto, i)
                    val v = c.velocidade.toDouble()
                    val borda = inicioDoClipe + ((alvo - c.inicioMs) / v).roundToLong()
                    val depois = projeto.clipes.drop(i + 1).map { it.id }.toSet()
                    val encaixada = encaixarBorda(borda) {
                        ImaDaLinhaDoTempoDoEstudio.pontos(
                            projeto.copy(audios = projeto.audios.filter { it.clipeVinculado !in depois }),
                            ateOClipe = i,
                        )
                    }
                    alvo = c.inicioMs + ((encaixada - inicioDoClipe) * v).roundToLong()
                }
                projeto = if (aparandoNoInicio) {
                    ouvinte?.aoAparar(i, alvo, null) ?: projeto
                } else {
                    ouvinte?.aoAparar(i, null, alvo) ?: projeto
                }
                // A agulha acompanha a borda que está sendo aparada (a prévia mostra esse quadro ao soltar).
                val inicioDoClipe = EdicaoDoProjetoDeVideoDoEstudio.inicioNaLinhaMs(projeto, i)
                val novo = projeto.clipes[i]
                posicaoMs = if (aparandoNoInicio) inicioDoClipe else inicioDoClipe + novo.duracaoNaLinhaMs - 1
                invalidate()
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> if (mexendoNoAudio != null) {
                mexendoNoAudio = null
                if (mexeuNoAudio) {
                    mexeuNoAudio = false
                    audioSelecionado?.let { ouvinte?.aoTerminarDeMexerNoAudio(it) }
                    return true
                }
                // Só tocou: segue para o gesto (o toque seleciona/desseleciona).
            } else aparando?.let { i ->
                aparando = null
                ouvinte?.aoTerminarDeAparar(i, aparandoNoInicio)
                return true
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
