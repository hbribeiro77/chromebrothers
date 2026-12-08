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
    }

    var ouvinte: Ouvinte? = null
    var projeto = ProjetoDeVideoDoEstudio()
        set(valor) {
            field = valor
            if (selecionado != null && selecionado!! !in valor.clipes.indices) selecionado = null
            invalidate()
        }
    var posicaoMs = 0L
        private set
    var selecionado: Int? = null
        set(valor) {
            field = valor
            invalidate()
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

    private val alturaDaRegua = 18f * d
    private val alturaDoClipe = 58f * d
    private val larguraDaAlca = 14f * d
    private val raio = 8f * d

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

    private fun xDe(ms: Long): Float = width / 2f + (ms - posicaoMs) * pxPorMs
    private fun msDe(x: Float): Long = posicaoMs + ((x - width / 2f) / pxPorMs).roundToLong()

    // ---- desenho ----

    override fun onDraw(canvas: Canvas) {
        val topo = alturaDaRegua + 6f * d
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
        marcaDeInsercao?.let { i ->
            val x = xDe(EdicaoDoProjetoDeVideoDoEstudio.inicioNaLinhaMs(projeto, i))
            retangulo.set(x - 3f * d, topo - 4f * d, x + 3f * d, topo + alturaDoClipe + 4f * d)
            canvas.drawRoundRect(retangulo, 3f * d, 3f * d, tintaDaAlca)
        }
        val meio = width / 2f
        canvas.drawLine(meio, alturaDaRegua, meio, height.toFloat(), tintaDaAgulha)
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

    private fun desenharAlca(canvas: Canvas, esquerda: Float, topo: Float, direita: Float) {
        retangulo.set(esquerda, topo, direita, topo + alturaDoClipe)
        canvas.drawRoundRect(retangulo, 4f * d, 4f * d, tintaDaAlca)
        val meio = (esquerda + direita) / 2f
        canvas.drawLine(meio, topo + alturaDoClipe * 0.35f, meio, topo + alturaDoClipe * 0.65f, tintaDoTracoDaAlca)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val altura = (alturaDaRegua + 6f * d + alturaDoClipe + 10f * d).toInt()
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), resolveSize(altura, heightMeasureSpec))
    }

    // ---- toque ----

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
            val indice = if (e.y < alturaDaRegua) null else indiceEm(ms)
            selecionado = if (indice == selecionado) null else indice
            ouvinte?.aoSelecionar(selecionado)
            return true
        }

        override fun onScroll(e1: MotionEvent?, e2: MotionEvent, dx: Float, dy: Float): Boolean {
            if (pinca.isInProgress || aparando != null) return false
            if (abs(e2.x - xAoComecar) < 2f * d) return true
            navegarPara(posicaoMs + (dx / pxPorMs).roundToLong())
            return true
        }

        override fun onFling(e1: MotionEvent?, e2: MotionEvent, vx: Float, vy: Float): Boolean {
            if (aparando != null) return false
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
        if (y < alturaDaRegua) return null
        val esquerda = xDe(EdicaoDoProjetoDeVideoDoEstudio.inicioNaLinhaMs(projeto, i))
        val direita = esquerda + c.duracaoNaLinhaMs * pxPorMs
        val folga = 10f * d
        return when {
            x in (esquerda - larguraDaAlca - folga)..(esquerda + folga) -> i to true
            x in (direita - folga)..(direita + larguraDaAlca + folga) -> i to false
            else -> null
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        parent?.requestDisallowInterceptTouchEvent(true)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                xAoComecar = event.x
                val alca = alcaEm(event.x, event.y)
                if (alca != null) {
                    aparando = alca.first
                    aparandoNoInicio = alca.second
                    val c = projeto.clipes[alca.first]
                    msDoToqueAoAparar = if (alca.second) c.inicioMs else c.fimMs
                    limiteDoAparoMs = msDoToqueAoAparar
                } else {
                    ouvinte?.aoComecarANavegar()
                }
            }
            MotionEvent.ACTION_MOVE -> aparando?.let { i ->
                val c = projeto.clipes.getOrNull(i) ?: return@let
                val deltaMs = ((event.x - xAoComecar) / pxPorMs * c.velocidade).roundToLong()
                val alvo = msDoToqueAoAparar + deltaMs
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
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> aparando?.let { i ->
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
        fun tempo(ms: Long): String {
            val s = ms / 1000
            return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, (s / 60) % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
        }

        fun formatarVelocidade(v: Float): String =
            (if (v == v.toInt().toFloat()) v.toInt().toString() else v.toString().trimEnd('0')) + "x"
    }
}
