package com.chromebrothers.navegador

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Tela inicial do Estúdio (na aba "Estúdio", atrás do editor): criar do zero ou continuar um projeto.
 * Os rascunhos da edição de imagem moram aqui (saíram da gaveta, que ficou só para o acervo).
 */
class TelaInicialDoEstudioDeCriacao(
    private val activity: Activity,
    private val gravacaoDoRascunho: GravacaoDoRascunhoDaEdicaoDeImagem,
    private val gravacaoDosProjetosDeVideo: GravacaoDosProjetosDeVideoDoEstudio,
    private val aoNovaImagem: () -> Unit,
    private val aoNovoVideo: () -> Unit,
    private val aoContinuarRascunho: (id: String) -> Unit,
    private val aoAbrirProjetoDeVideo: (id: String) -> Unit,
    /** Apagar um projeto (rascunho de imagem ou projeto de vídeo; o id diz qual é). */
    private val aoPedirParaApagarRascunho: (id: String, ehVideo: Boolean) -> Unit,
) {
    private data class Projeto(val id: String, val instante: Long, val ehVideo: Boolean)

    private val densidade = activity.resources.displayMetrics.density
    private fun dp(valor: Int) = (valor * densidade).toInt()

    private val grade = GridLayout(activity)
    private val textoSemProjetos = TextView(activity).apply {
        setText(R.string.estudio_sem_projetos)
        setTextColor(Color.parseColor("#8A9099"))
        textSize = 14f
        setPadding(0, dp(8), 0, 0)
    }
    private val miniaturas = mutableMapOf<String, Bitmap>()
    private var geracao = 0
    private var idsDesenhados: List<Projeto> = emptyList()
    private var colunasDesenhadas = 0

    val vista: View = ScrollView(activity).apply {
        setBackgroundColor(Color.parseColor("#121418"))
        isFillViewport = true
        isClickable = true
        visibility = View.GONE
    }

    init {
        val coluna = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(28), dp(24), dp(28), dp(28))
        }
        coluna.addView(
            TextView(activity).apply {
                setText(R.string.titulo_do_estudio)
                setTextColor(Color.parseColor("#F4F7FB"))
                textSize = 26f
            },
        )
        coluna.addView(
            TextView(activity).apply {
                setText(R.string.subtitulo_do_estudio)
                setTextColor(Color.parseColor("#8A9099"))
                textSize = 14f
                setPadding(0, dp(4), 0, dp(20))
            },
        )
        val criar = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
        criar.addView(
            cartaoDeCriar(R.drawable.icone_de_editar_imagem_da_biblioteca, R.string.estudio_nova_imagem, null, ativo = true) {
                aoNovaImagem()
            },
        )
        criar.addView(
            cartaoDeCriar(
                R.drawable.icone_de_tesoura_do_recorte_de_trecho_do_video,
                R.string.estudio_novo_video,
                null,
                ativo = true,
            ) { aoNovoVideo() },
        )
        coluna.addView(criar)
        coluna.addView(
            TextView(activity).apply {
                setText(R.string.estudio_projetos_recentes)
                setTextColor(Color.parseColor("#C5CAD3"))
                textSize = 16f
                setPadding(0, dp(28), 0, dp(10))
            },
        )
        coluna.addView(textoSemProjetos)
        coluna.addView(grade, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        (vista as ScrollView).addView(coluna)
        vista.addOnLayoutChangeListener { _, esq, _, dir, _, antEsq, _, antDir, _ ->
            if (dir - esq != antDir - antEsq && vista.visibility == View.VISIBLE) desenhar(forcar = false)
        }
    }

    /** Relê os rascunhos (depois de guardar, apagar ou ao abrir a tela). */
    fun atualizar() {
        if (vista.visibility != View.VISIBLE) return
        desenhar(forcar = true)
    }

    /** Solta as miniaturas (a aba fechou). */
    fun limpar() {
        geracao += 1
        grade.removeAllViews()
        miniaturas.values.forEach { if (!it.isRecycled) it.recycle() }
        miniaturas.clear()
        idsDesenhados = emptyList()
        colunasDesenhadas = 0
    }

    private val ladoDoCartao get() = dp(168)
    private val espaco get() = dp(16)

    private fun desenhar(forcar: Boolean) {
        val largura = vista.width - dp(56)
        if (largura <= 0) {
            vista.post { if (vista.visibility == View.VISIBLE) desenhar(forcar) }
            return
        }
        val colunas = ((largura + espaco) / (ladoDoCartao + espaco)).coerceAtLeast(1)
        val ids = (
            gravacaoDoRascunho.listar().map { Projeto(it, gravacaoDoRascunho.instante(it), ehVideo = false) } +
                gravacaoDosProjetosDeVideo.listar().map { Projeto(it, gravacaoDosProjetosDeVideo.instante(it), ehVideo = true) }
            ).sortedByDescending { it.instante }
        textoSemProjetos.visibility = if (ids.isEmpty()) View.VISIBLE else View.GONE
        if (!forcar && colunas == colunasDesenhadas && ids == idsDesenhados) return
        // Miniaturas de projetos que mudaram (ou sumiram) são refeitas.
        val validas = ids.map { "${it.id}@${it.instante}" }.toSet()
        miniaturas.keys.toList().forEach { chave ->
            if (chave !in validas) miniaturas.remove(chave)?.let { if (!it.isRecycled) it.recycle() }
        }
        geracao += 1
        grade.removeAllViews()
        grade.columnCount = colunas
        ids.forEach { grade.addView(cartaoDoRascunho(it)) }
        idsDesenhados = ids
        colunasDesenhadas = colunas
    }

    private fun cartaoDeCriar(icone: Int, titulo: Int, detalhe: Int?, ativo: Boolean, aoToque: () -> Unit): View {
        val cartao = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                cornerRadius = 16f * densidade
                setColor(Color.parseColor("#1C2028"))
                setStroke(dp(1).coerceAtLeast(1), Color.parseColor("#2E3440"))
            }
            alpha = if (ativo) 1f else 0.45f
            isClickable = ativo
            contentDescription = activity.getString(titulo)
            if (ativo) setOnClickListener { aoToque() }
        }
        cartao.layoutParams = LinearLayout.LayoutParams(dp(168), dp(120)).apply { marginEnd = espaco }
        cartao.addView(
            ImageView(activity).apply {
                setImageResource(icone)
                imageTintList = android.content.res.ColorStateList.valueOf(Color.parseColor("#8AB4F8"))
                layoutParams = LinearLayout.LayoutParams(dp(32), dp(32))
            },
        )
        cartao.addView(
            TextView(activity).apply {
                setText(titulo)
                setTextColor(Color.parseColor("#F4F7FB"))
                textSize = 15f
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(0, dp(10), 0, 0)
            },
        )
        if (detalhe != null) {
            cartao.addView(
                TextView(activity).apply {
                    setText(detalhe)
                    setTextColor(Color.parseColor("#8A9099"))
                    textSize = 12f
                    gravity = Gravity.CENTER_HORIZONTAL
                },
            )
        }
        return cartao
    }

    private val formatoDaData = SimpleDateFormat("dd/MM HH:mm", Locale.getDefault())

    private fun cartaoDoRascunho(projeto: Projeto): View {
        val (id, instante, ehVideo) = projeto
        val lado = ladoDoCartao
        val cartao = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            contentDescription = activity.getString(R.string.continuar_edicao_da_imagem)
            setOnClickListener { if (ehVideo) aoAbrirProjetoDeVideo(id) else aoContinuarRascunho(id) }
            setOnLongClickListener {
                aoPedirParaApagarRascunho(id, ehVideo)
                true
            }
        }
        cartao.layoutParams = GridLayout.LayoutParams().apply {
            width = lado
            setMargins(0, 0, espaco, espaco)
        }
        val moldura = FrameLayout(activity)
        val imagem = ImageView(activity).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = GradientDrawable().apply {
                cornerRadius = 12f * densidade
                setColor(Color.parseColor("#22262E"))
            }
            outlineProvider = ViewOutlineProvider.BACKGROUND
            clipToOutline = true
        }
        moldura.addView(imagem, FrameLayout.LayoutParams(lado, lado))
        moldura.addView(
            TextView(activity).apply {
                setText(if (ehVideo) R.string.estudio_selo_video else R.string.estudio_nova_imagem_selo)
                setTextColor(Color.WHITE)
                textSize = 11f
                setPadding(dp(6), dp(2), dp(6), dp(2))
                background = GradientDrawable().apply {
                    cornerRadius = 4f * densidade
                    setColor(Color.parseColor(if (ehVideo) "#C03B6FD8" else "#B0000000"))
                }
            },
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.START)
                .apply { setMargins(dp(6), dp(6), 0, 0) },
        )
        cartao.addView(moldura)
        cartao.addView(
            TextView(activity).apply {
                text = formatoDaData.format(Date(instante))
                setTextColor(Color.parseColor("#8A9099"))
                textSize = 12f
                setPadding(dp(2), dp(6), 0, 0)
            },
        )
        mostrarMiniatura(id, instante, ehVideo, imagem, lado)
        return cartao
    }

    private fun mostrarMiniatura(id: String, instante: Long, ehVideo: Boolean, imagem: ImageView, lado: Int) {
        val chave = "$id@$instante"
        miniaturas[chave]?.takeIf { !it.isRecycled }?.let {
            imagem.setImageBitmap(it)
            return
        }
        val minhaGeracao = geracao
        Thread {
            val quadro = if (ehVideo) {
                gravacaoDosProjetosDeVideo.capa(id, lado)
            } else {
                gravacaoDoRascunho.arquivoDaMiniatura(id)?.let { gravacaoDoRascunho.miniatura(it, lado) }
            }
            activity.runOnUiThread {
                if (quadro == null) return@runOnUiThread
                if (minhaGeracao != geracao) {
                    if (!quadro.isRecycled) quadro.recycle()
                    return@runOnUiThread
                }
                miniaturas.put(chave, quadro)?.let { if (it !== quadro && !it.isRecycled) it.recycle() }
                if (imagem.parent != null) imagem.setImageBitmap(quadro)
            }
        }.start()
    }
}
