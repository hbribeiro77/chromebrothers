package com.chromebrothers.navegador

import android.app.Activity
import android.app.Dialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.text.format.DateFormat
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.chromebrothers.navegador.regras.ItemDaPastaEscolhidaPeloComponente
import com.chromebrothers.navegador.regras.OrigemDaMidiaNaBibliotecaDoNavegador
import com.chromebrothers.navegador.regras.ReceitaDeGeracaoMcp
import com.chromebrothers.navegador.regras.RegrasDoCatalogoDaMidia
import org.json.JSONObject
import java.io.File
import java.util.Date

/**
 * Ficha de um arquivo do Visualizador de mídia: hub, modelo, parâmetros, prompt e as referências
 * usadas na geração, com o que dá para reusar (tudo de novo, só o prompt, uma referência).
 */
object FichaDaMidiaNoVisualizador {
    /** O que só a Activity sabe fazer (abrir geradores, Estúdio). Ligado por ela ao subir. */
    interface Acoes {
        fun usarDeNovo(pedido: PedidoDeUsarDeNovoNoGerador)
        fun usarComoReferencia(tipoDoGerador: String, arquivo: File, ehVideo: Boolean, nome: String)
        fun abrirNoEstudio(arquivo: File, titulo: String)
    }

    var acoes: Acoes? = null

    private class Ref(val arquivo: File, val ehVideo: Boolean, val nome: String, val capa: File?)

    private class Dados(
        val hub: String,
        val modelo: String,
        val prompt: String,
        val parametros: String,
        val tipo: String,
        val idDaReceita: String,
        val refs: List<Ref>,
    )

    private const val COR_TEXTO = "#F4F7FB"
    private const val COR_SECUNDARIA = "#A9AEB8"
    private const val COR_AMARELA = "#F5C518"
    private const val COR_AZUL = "#8AB4F8"

    fun mostrar(
        activity: Activity,
        item: ItemDaPastaEscolhidaPeloComponente,
        ehVideo: Boolean,
        miniatura: Bitmap?,
        abrir: (uri: String, ehVideo: Boolean) -> Unit,
        aoMudar: () -> Unit,
    ) {
        if (activity.isFinishing || activity.isDestroyed) return
        CatalogoDaMidiaNoAparelho.iniciar(activity)
        val densidade = activity.resources.displayMetrics.density
        fun dp(v: Int) = (v * densidade).toInt()
        val principal = Handler(Looper.getMainLooper())
        val dialogo = Dialog(activity)

        val caixa = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(20), dp(22), dp(14))
        }
        val rolagem = ScrollView(activity).apply {
            setBackgroundResource(R.drawable.fundo_arredondado_da_caixa_de_dialogo_do_editor_de_imagem)
            addView(caixa)
        }

        // ---- topo: miniatura + nome, hub · modelo, data ----
        val topo = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
        val capa = FrameLayout(activity).apply {
            background = GradientDrawable().apply {
                cornerRadius = 10f * densidade
                setColor(Color.parseColor("#0A0D12"))
            }
            outlineProvider = ViewOutlineProvider.BACKGROUND
            clipToOutline = true
            setOnClickListener {
                dialogo.dismiss()
                abrir(item.uri, ehVideo)
            }
        }
        capa.addView(
            ImageView(activity).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                miniatura?.takeIf { !it.isRecycled }?.let { setImageBitmap(it) }
            },
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
        )
        if (ehVideo) capa.addView(selo("▶", activity, densidade), FrameLayout.LayoutParams(dp(30), dp(30), Gravity.CENTER))
        topo.addView(capa, LinearLayout.LayoutParams(dp(112), dp(112)))
        val colunaDoTopo = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), 0, 0, 0)
        }
        colunaDoTopo.addView(texto(activity, item.nome, 17f, COR_TEXTO, negrito = true).apply { maxLines = 2 })
        val linhaDoHub = texto(activity, "", 14f, COR_AMARELA).apply { setPadding(0, dp(4), 0, 0) }
        colunaDoTopo.addView(linhaDoHub)
        val linhaDosParametros = texto(activity, "", 13f, COR_SECUNDARIA).apply { setPadding(0, dp(2), 0, 0) }
        colunaDoTopo.addView(linhaDosParametros)
        val quando = if (item.instante > 0L) {
            DateFormat.getMediumDateFormat(activity).format(Date(item.instante)) + " " +
                DateFormat.getTimeFormat(activity).format(Date(item.instante))
        } else {
            ""
        }
        colunaDoTopo.addView(
            texto(activity, listOf(quando, tamanhoLegivel(item.tamanho)).filter { it.isNotBlank() }.joinToString(" · "), 13f, COR_SECUNDARIA)
                .apply { setPadding(0, dp(2), 0, 0) },
        )
        topo.addView(colunaDoTopo, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        caixa.addView(topo)

        // ---- favorito e projetos ----
        val linhaDeMarcas = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(14), 0, 0)
        }
        val botaoFavorito = pilula(activity, densidade, "")
        val botaoProjetos = pilula(activity, densidade, "")
        fun pintarMarcas() {
            val fav = CatalogoDaMidiaNoAparelho.registro(item.uri)?.favorito == true
            botaoFavorito.text = if (fav) "★ Favorito" else "☆ Favoritar"
            botaoFavorito.setTextColor(Color.parseColor(if (fav) COR_AMARELA else COR_TEXTO))
            val nomes = CatalogoDaMidiaNoAparelho.projetos()
                .filter { it.contem(item.uri, item.instante, item.categoria) }
                .map { it.nome }
            botaoProjetos.text = if (nomes.isEmpty()) "📁 Pôr em projeto" else "📁 " + nomes.joinToString(", ")
        }
        botaoFavorito.setOnClickListener {
            CatalogoDaMidiaNoAparelho.alternarFavorito(item.uri)
            pintarMarcas()
            aoMudar()
        }
        botaoProjetos.setOnClickListener {
            val marcados = CatalogoDaMidiaNoAparelho.projetos()
                .filter { it.contem(item.uri, item.instante, item.categoria) }
                .map { it.id }
                .toSet()
            EscolhaDeProjetoDeMidia.escolher(activity, "Pôr em qual projeto?", marcados) { id ->
                if (id in marcados) CatalogoDaMidiaNoAparelho.remover(id, listOf(item.uri))
                else CatalogoDaMidiaNoAparelho.adicionar(id, listOf(item.uri))
                pintarMarcas()
                aoMudar()
            }
        }
        pintarMarcas()
        linhaDeMarcas.addView(botaoFavorito)
        linhaDeMarcas.addView(
            botaoProjetos,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(8) },
        )
        caixa.addView(linhaDeMarcas)

        // ---- prompt ----
        val tituloDoPrompt = rotulo(activity, densidade, "Prompt")
        val prompt = texto(activity, "", 15f, COR_TEXTO).apply {
            setTextIsSelectable(true)
            setLineSpacing(0f, 1.15f)
        }
        val copiar = pilula(activity, densidade, "Copiar prompt")
        val blocoDoPrompt = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            addView(tituloDoPrompt)
            addView(prompt)
            addView(
                copiar,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) },
            )
        }
        caixa.addView(blocoDoPrompt)

        // ---- referências ----
        val tituloDasRefs = rotulo(activity, densidade, "Referências")
        val faixaDasRefs = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
        val blocoDasRefs = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            addView(tituloDasRefs)
            addView(HorizontalScrollView(activity).apply {
                isHorizontalScrollBarEnabled = false
                addView(faixaDasRefs)
            })
        }
        caixa.addView(blocoDasRefs)

        val aviso = texto(activity, "Lendo a receita…", 13f, COR_SECUNDARIA).apply { setPadding(0, dp(14), 0, 0) }
        caixa.addView(aviso)

        // ---- ações ----
        val acoesDaFicha = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            setPadding(0, dp(16), 0, 0)
        }
        val soOPrompt = botaoDeTexto(activity, "Só o prompt", COR_AZUL).apply { visibility = View.GONE }
        val usarDeNovo = botaoDeTexto(activity, "Usar de novo", COR_AMARELA).apply { visibility = View.GONE }
        val fechar = botaoDeTexto(activity, "Fechar", COR_TEXTO).apply { setOnClickListener { dialogo.dismiss() } }
        acoesDaFicha.addView(fechar)
        acoesDaFicha.addView(soOPrompt)
        acoesDaFicha.addView(usarDeNovo)
        caixa.addView(acoesDaFicha)

        dialogo.setContentView(rolagem)
        dialogo.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        dialogo.show()
        val medidas = activity.resources.displayMetrics
        dialogo.window?.setLayout(
            minOf(dp(600), medidas.widthPixels - dp(32)),
            WindowManager.LayoutParams.WRAP_CONTENT,
        )

        // ---- dados (disco) fora da thread principal ----
        Thread {
            val dados = runCatching { lerDados(activity, item, ehVideo) }.getOrNull()
            principal.post {
                if (!dialogo.isShowing || dados == null) {
                    if (dados == null) aviso.text = "Não consegui ler as informações deste arquivo."
                    return@post
                }
                linhaDoHub.text = listOf(dados.hub, dados.modelo).filter { it.isNotBlank() }.joinToString(" · ")
                linhaDoHub.visibility = if (linhaDoHub.text.isBlank()) View.GONE else View.VISIBLE
                linhaDosParametros.text = dados.parametros
                linhaDosParametros.visibility = if (dados.parametros.isBlank()) View.GONE else View.VISIBLE
                if (dados.prompt.isNotBlank()) {
                    blocoDoPrompt.visibility = View.VISIBLE
                    prompt.text = dados.prompt
                    copiar.setOnClickListener {
                        val area = activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        area.setPrimaryClip(ClipData.newPlainText("prompt", dados.prompt))
                        Toast.makeText(activity, "Prompt copiado", Toast.LENGTH_SHORT).show()
                    }
                }
                if (dados.refs.isNotEmpty()) {
                    blocoDasRefs.visibility = View.VISIBLE
                    tituloDasRefs.text = "Referências (${dados.refs.size})"
                    dados.refs.forEach { ref ->
                        faixaDasRefs.addView(
                            cartaDaRef(activity, densidade, ref, dialogo, principal) {
                                escolherAcaoDaRef(activity, dialogo, ref, dados.tipo, abrir)
                            },
                        )
                    }
                }
                aviso.text = when {
                    dados.idDaReceita.isNotBlank() -> ""
                    dados.prompt.isNotBlank() -> "Geração de antes das receitas: parâmetros e vídeos de referência não foram guardados."
                    else -> "Sem informações de geração para este arquivo."
                }
                aviso.visibility = if (aviso.text.isBlank()) View.GONE else View.VISIBLE
                val acao = acoes
                if (acao != null && (dados.idDaReceita.isNotBlank() || dados.prompt.isNotBlank())) {
                    usarDeNovo.visibility = View.VISIBLE
                    usarDeNovo.setOnClickListener {
                        dialogo.dismiss()
                        acao.usarDeNovo(
                            PedidoDeUsarDeNovoNoGerador(
                                tipo = dados.tipo,
                                idDaReceita = dados.idDaReceita,
                                origem = dados.hub.lowercase(),
                                modelo = dados.modelo,
                                prompt = dados.prompt,
                                imagensDeReferencia = dados.refs.filterNot { it.ehVideo }.map { it.arquivo },
                            ),
                        )
                    }
                }
                if (acao != null && dados.prompt.isNotBlank() && dados.refs.isNotEmpty()) {
                    soOPrompt.visibility = View.VISIBLE
                    soOPrompt.setOnClickListener {
                        dialogo.dismiss()
                        acao.usarDeNovo(
                            PedidoDeUsarDeNovoNoGerador(
                                tipo = dados.tipo,
                                idDaReceita = "",
                                origem = dados.hub.lowercase(),
                                modelo = dados.modelo,
                                prompt = dados.prompt,
                                imagensDeReferencia = emptyList(),
                                aviso = "",
                            ),
                        )
                    }
                }
            }
        }.start()
    }

    private fun lerDados(activity: Activity, item: ItemDaPastaEscolhidaPeloComponente, ehVideo: Boolean): Dados {
        val registro = CatalogoDaMidiaNoAparelho.registro(item.uri)
        val receita = registro?.receita?.takeIf { it.isNotBlank() }?.let { ReceitasDeGeracaoMcpGuardadasNoAparelho(activity).obter(it) }
        val pedido = receita?.let { runCatching { JSONObject(it.pedidoJson) }.getOrNull() }
        val hubBruto = registro?.servico?.ifBlank { null } ?: pedido?.optString("mcp").orEmpty()
        val hub = hubBruto.takeIf { it.isNotBlank() }?.let { bruto ->
            OrigemDaMidiaNaBibliotecaDoNavegador.rotulo(bruto).takeIf { it != "Desconhecido" } ?: bruto
        }.orEmpty()
        val refs = if (receita != null) {
            val guardadas = ReceitasDeGeracaoMcpGuardadasNoAparelho(activity)
            receita.refs.filterNot { it.ehAudio }.mapNotNull { r ->
                val arquivo = guardadas.arquivoDaRef(r.nomeDoArquivo) ?: return@mapNotNull null
                Ref(arquivo, r.ehVideo, r.nome.ifBlank { arquivo.name }, if (r.ehVideo) guardadas.arquivoDaRef(r.nomeDoQuadro) else arquivo)
            }
        } else {
            registro?.refs.orEmpty().mapNotNull { nome ->
                val absoluto = File(nome)
                val arquivo = if (absoluto.isAbsolute) absoluto else File(File(activity.filesDir, "refs-de-geracao-da-biblioteca"), nome)
                arquivo.takeIf { it.isFile }?.let { Ref(it, false, it.name, it) }
            }
        }
        return Dados(
            hub = hub,
            modelo = registro?.modelo?.ifBlank { null } ?: pedido?.optString("modelo").orEmpty(),
            prompt = registro?.prompt?.ifBlank { null } ?: pedido?.optString("prompt").orEmpty(),
            parametros = pedido?.let {
                RegrasDoCatalogoDaMidia.resumoDosParametros(
                    it.optString("proporcao"),
                    it.optString("resolucao"),
                    it.optInt("duracao", 0),
                    it.optInt("quantidade", 1),
                )
            }.orEmpty(),
            tipo = receita?.tipo ?: if (ehVideo) ReceitaDeGeracaoMcp.TIPO_VIDEO else ReceitaDeGeracaoMcp.TIPO_IMAGEM,
            idDaReceita = receita?.id.orEmpty(),
            refs = refs,
        )
    }

    private fun escolherAcaoDaRef(
        activity: Activity,
        dialogo: Dialog,
        ref: Ref,
        tipo: String,
        abrir: (uri: String, ehVideo: Boolean) -> Unit,
    ) {
        val acao = acoes
        val gerador = if (tipo == ReceitaDeGeracaoMcp.TIPO_VIDEO) "vídeo" else "imagem"
        val opcoes = mutableListOf<Pair<String, () -> Unit>>(
            (if (ref.ehVideo) "Ver o vídeo" else "Ver a imagem") to {
                dialogo.dismiss()
                abrir(Uri.fromFile(ref.arquivo).toString(), ref.ehVideo)
            },
        )
        if (acao != null) {
            opcoes += "Usar como referência no gerador de $gerador" to {
                dialogo.dismiss()
                acao.usarComoReferencia(tipo, ref.arquivo, ref.ehVideo, ref.nome)
            }
            if (ref.ehVideo) {
                opcoes += "Abrir no Estúdio" to {
                    dialogo.dismiss()
                    acao.abrirNoEstudio(ref.arquivo, ref.nome.substringBeforeLast('.'))
                }
            }
        }
        CaixaDeEscolhaDoNavegador.mostrar(activity, ref.nome, opcoes) { it() }
    }

    private fun cartaDaRef(
        activity: Activity,
        densidade: Float,
        ref: Ref,
        dialogo: Dialog,
        principal: Handler,
        aoTocar: () -> Unit,
    ): View {
        val lado = (96 * densidade).toInt()
        val carta = FrameLayout(activity).apply {
            background = GradientDrawable().apply {
                cornerRadius = 10f * densidade
                setColor(Color.parseColor("#22262E"))
            }
            outlineProvider = ViewOutlineProvider.BACKGROUND
            clipToOutline = true
            layoutParams = LinearLayout.LayoutParams(lado, lado).apply { marginEnd = (8 * densidade).toInt() }
            setOnClickListener { aoTocar() }
        }
        val foto = ImageView(activity).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
        carta.addView(foto, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        if (ref.ehVideo) {
            val s = (28 * densidade).toInt()
            carta.addView(selo("▶", activity, densidade), FrameLayout.LayoutParams(s, s, Gravity.CENTER))
        }
        Thread {
            val quadro = runCatching { miniaturaDaRef(ref, lado) }.getOrNull()
            principal.post {
                if (quadro == null) return@post
                if (dialogo.isShowing) foto.setImageBitmap(quadro) else quadro.recycle()
            }
        }.start()
        return carta
    }

    private fun miniaturaDaRef(ref: Ref, lado: Int): Bitmap? {
        ref.capa?.takeIf { it.isFile }?.let { return decodificar(it, lado) }
        if (!ref.ehVideo) return null
        val leitor = MediaMetadataRetriever()
        return try {
            leitor.setDataSource(ref.arquivo.absolutePath)
            leitor.getScaledFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, lado * 2, lado * 2)
        } finally {
            runCatching { leitor.release() }
        }
    }

    private fun decodificar(arquivo: File, lado: Int): Bitmap? {
        val limites = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(arquivo.absolutePath, limites)
        var amostra = 1
        while (limites.outWidth / (amostra * 2) >= lado && limites.outHeight / (amostra * 2) >= lado) amostra *= 2
        return BitmapFactory.decodeFile(arquivo.absolutePath, BitmapFactory.Options().apply { inSampleSize = amostra })
    }

    // ---- peças visuais ----

    private fun texto(activity: Activity, conteudo: String, tamanho: Float, cor: String, negrito: Boolean = false) =
        TextView(activity).apply {
            text = conteudo
            textSize = tamanho
            setTextColor(Color.parseColor(cor))
            if (negrito) setTypeface(typeface, android.graphics.Typeface.BOLD)
        }

    private fun rotulo(activity: Activity, densidade: Float, conteudo: String) =
        texto(activity, conteudo, 13f, COR_SECUNDARIA, negrito = true).apply {
            isAllCaps = true
            letterSpacing = 0.06f
            setPadding(0, (18 * densidade).toInt(), 0, (8 * densidade).toInt())
        }

    private fun pilula(activity: Activity, densidade: Float, conteudo: String) =
        texto(activity, conteudo, 14f, COR_TEXTO).apply {
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            maxWidth = (300 * densidade).toInt()
            setPadding((14 * densidade).toInt(), (8 * densidade).toInt(), (14 * densidade).toInt(), (8 * densidade).toInt())
            background = GradientDrawable().apply {
                cornerRadius = 18f * densidade
                setColor(Color.parseColor("#2A2F39"))
            }
        }

    private fun botaoDeTexto(activity: Activity, conteudo: String, cor: String) =
        android.widget.Button(activity).apply {
            text = conteudo
            isAllCaps = false
            textSize = 15f
            setTextColor(Color.parseColor(cor))
            setBackgroundColor(Color.TRANSPARENT)
            backgroundTintList = null
            stateListAnimator = null
            minWidth = 0
            minimumWidth = 0
            val lado = (16 * activity.resources.displayMetrics.density).toInt()
            setPadding(lado, 0, lado, 0)
        }

    private fun selo(conteudo: String, activity: Activity, densidade: Float) = TextView(activity).apply {
        text = conteudo
        gravity = Gravity.CENTER
        setTextColor(Color.parseColor(COR_AMARELA))
        textSize = 12f
        background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.parseColor("#B806121F"))
        }
    }

    private fun tamanhoLegivel(bytes: Long): String = when {
        bytes <= 0L -> ""
        bytes < 1024L * 1024 -> "${bytes / 1024} KB"
        else -> String.format(java.util.Locale.ROOT, "%.1f MB", bytes / (1024.0 * 1024.0))
    }
}
