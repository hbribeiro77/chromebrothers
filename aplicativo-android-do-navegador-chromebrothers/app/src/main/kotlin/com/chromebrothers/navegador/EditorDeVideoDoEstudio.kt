package com.chromebrothers.navegador

import android.app.Activity
import android.app.Dialog
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.CompositionPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import com.chromebrothers.navegador.regras.ClipeDoProjetoDeVideo
import com.chromebrothers.navegador.regras.EdicaoDoProjetoDeVideoDoEstudio
import com.chromebrothers.navegador.regras.OrigemDaMidiaNaBibliotecaDoNavegador
import com.chromebrothers.navegador.regras.ProjetoDeVideoDoEstudio
import com.chromebrothers.navegador.regras.ProporcaoDoVideoDoEstudio
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.concurrent.Executors

/**
 * Editor de vídeo do Estúdio (v1): junta clipes da biblioteca, corta, divide, muda a velocidade,
 * tira o áudio, escolhe a proporção e exporta para a biblioteca. A prévia toca a mesma composição
 * que a exportação grava (CompositionPlayer + Transformer).
 */
@UnstableApi
class EditorDeVideoDoEstudio(
    private val activity: Activity,
    private val gravacaoDosProjetos: GravacaoDosProjetosDeVideoDoEstudio,
    private val aoVoltar: () -> Unit,
    /** O projeto terminou de ser gravado (a tela inicial relê a lista). */
    private val aoProjetoGuardado: () -> Unit,
    /** Capturar quadro › Salvar: grava o bitmap na biblioteca de imagens (true se gravou). */
    private val aoGuardarQuadro: (Bitmap) -> Boolean,
    /** Capturar quadro › Editar: o editor de imagem fica com o bitmap. */
    private val aoEditarQuadro: (Bitmap) -> Unit,
) {
    private val d = activity.resources.displayMetrics.density
    private fun dp(v: Int) = (v * d).toInt()
    private val principal = Handler(Looper.getMainLooper())
    private val trabalho = Executors.newSingleThreadExecutor()
    private val E = EdicaoDoProjetoDeVideoDoEstudio

    private var idDoProjeto: String? = null
    private var projeto = ProjetoDeVideoDoEstudio()
    private val desfazer = ArrayDeque<ProjetoDeVideoDoEstudio>()
    private val refazer = ArrayDeque<ProjetoDeVideoDoEstudio>()
    private var player: CompositionPlayer? = null
    private var tocandoAntesDeNavegar = false
    private val exportacao = ExportacaoDoProjetoDeVideoDoEstudio(activity)

    val vista: LinearLayout = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        setBackgroundColor(Color.parseColor("#121418"))
        isClickable = true
        visibility = View.GONE
    }

    private val titulo = TextView(activity)
    private val botaoDesfazer = botaoDeIcone(R.drawable.icone_estudio_desfazer, R.string.estudio_desfazer) { desfazer() }
    private val botaoRefazer = botaoDeIcone(R.drawable.icone_estudio_refazer, R.string.estudio_refazer) { refazer() }
    private val botaoProporcao = botaoDeTexto("") { escolherProporcao(it) }
    private val botaoExportar = botaoDeTexto(activity.getString(R.string.estudio_exportar_video), destaque = true) { exportar() }
    private val moldura = AspectRatioFrameLayout(activity)
    private val superficie = SurfaceView(activity)
    private val textoVazio = TextView(activity)
    private val botaoTocar = botaoDeIcone(R.drawable.icone_de_reproduzir_do_player_de_video, R.string.estudio_tocar) { alternarReproducao() }
    private val tempo = TextView(activity)
    private val linha = LinhaDoTempoDoEditorDeVideo(activity)
    private val ferramentasQuePrecisamDeClipe = mutableListOf<View>()

    init {
        montar()
        linha.ouvinte = object : LinhaDoTempoDoEditorDeVideo.Ouvinte {
            override fun aoComecarANavegar() {
                val p = player ?: return
                tocandoAntesDeNavegar = p.isPlaying
                if (p.isPlaying) p.pause()
                p.setScrubbingModeEnabled(true)
            }

            override fun aoNavegar(ms: Long) {
                player?.seekTo(ms)
                atualizarTempo()
            }

            override fun aoSelecionar(indice: Int?) = atualizarFerramentas()

            override fun aoAparar(indice: Int, inicioMs: Long?, fimMs: Long?): ProjetoDeVideoDoEstudio {
                if (aparandoDesde == null) aparandoDesde = projeto
                projeto = E.aparar(projeto, indice, inicioMs, fimMs)
                atualizarTempo()
                return projeto
            }

            override fun aoTerminarDeAparar(indice: Int, noInicio: Boolean) {
                val antes = aparandoDesde ?: return
                aparandoDesde = null
                val depois = projeto
                projeto = antes
                aplicar(depois, posicaoMs = linha.posicaoMs)
            }
        }
    }

    private var aparandoDesde: ProjetoDeVideoDoEstudio? = null

    // ---- abrir / fechar ----

    fun estaAberto(): Boolean = vista.visibility == View.VISIBLE

    fun abrirNovo() = abrir(gravacaoDosProjetos.novoId(), ProjetoDeVideoDoEstudio())

    fun abrirProjeto(id: String): Boolean {
        val carregado = gravacaoDosProjetos.carregar(id) ?: return false
        abrir(id, carregado)
        return true
    }

    private fun abrir(id: String, inicial: ProjetoDeVideoDoEstudio) {
        idDoProjeto = id
        projeto = inicial
        desfazer.clear()
        refazer.clear()
        linha.selecionado = null
        linha.projeto = inicial
        linha.definirPosicao(0)
        vista.visibility = View.VISIBLE
        criarPlayer()
        reconstruirPrevia(0)
        atualizarTudo()
        if (inicial.clipes.isEmpty()) principal.post { escolherClipe() }
    }

    /** Sai do editor guardando o projeto (vazio: não guarda nada). */
    fun fechar() {
        if (!estaAberto()) return
        if (exportacao.exportando()) exportacao.cancelar()
        guardarAgora()
        soltarPlayer()
        vista.visibility = View.GONE
        idDoProjeto = null
    }

    fun voltar() {
        fechar()
        aoVoltar()
        trabalho.execute { principal.post { aoProjetoGuardado() } }
    }

    /** A aba do Estúdio saiu de vista: a prévia para. */
    fun pausar() {
        player?.pause()
    }

    private fun criarPlayer() {
        if (player != null) return
        val p = CompositionPlayer.Builder(activity).build()
        p.setVideoSurfaceView(superficie)
        p.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                botaoTocar.setImageResource(
                    if (isPlaying) R.drawable.icone_de_pausa_do_player_de_video else R.drawable.icone_de_reproduzir_do_player_de_video,
                )
                if (isPlaying) acompanharReproducao()
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED) {
                    linha.definirPosicao(E.duracaoTotalMs(projeto))
                    atualizarTempo()
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                android.util.Log.w("EstudioVideo", "prévia falhou: ${error.errorCodeName}", error)
                Toast.makeText(activity, R.string.estudio_previa_falhou, Toast.LENGTH_LONG).show()
            }
        })
        player = p
    }

    private fun soltarPlayer() {
        principal.removeCallbacks(acompanhamento)
        player?.release()
        player = null
    }

    private val acompanhamento = object : Runnable {
        override fun run() {
            val p = player ?: return
            if (!p.isPlaying) return
            linha.definirPosicao(p.currentPosition)
            atualizarTempo()
            principal.postDelayed(this, 33L)
        }
    }

    private fun acompanharReproducao() {
        principal.removeCallbacks(acompanhamento)
        principal.post(acompanhamento)
    }

    private fun alternarReproducao() {
        val p = player ?: return
        if (projeto.clipes.isEmpty()) return
        if (p.isPlaying) {
            p.pause()
            return
        }
        p.setScrubbingModeEnabled(false)
        if (linha.posicaoMs >= E.duracaoTotalMs(projeto) - 50) {
            linha.definirPosicao(0)
            p.seekTo(0)
        }
        p.play()
    }

    // ---- projeto ----

    /** Toda mudança passa por aqui: desfazer, prévia, linha do tempo e gravação. */
    private fun aplicar(novo: ProjetoDeVideoDoEstudio, posicaoMs: Long = linha.posicaoMs, selecionar: Int? = linha.selecionado) {
        if (novo == projeto) return
        desfazer.addLast(projeto)
        while (desfazer.size > 60) desfazer.removeFirst()
        refazer.clear()
        trocarProjeto(novo, posicaoMs, selecionar)
    }

    private fun trocarProjeto(novo: ProjetoDeVideoDoEstudio, posicaoMs: Long, selecionar: Int?) {
        projeto = novo
        linha.projeto = novo
        linha.selecionado = selecionar?.takeIf { it in novo.clipes.indices }
        linha.definirPosicao(posicaoMs)
        reconstruirPrevia(linha.posicaoMs)
        atualizarTudo()
        agendarGravacao()
    }

    private fun desfazer() {
        val anterior = desfazer.removeLastOrNull() ?: return
        refazer.addLast(projeto)
        trocarProjeto(anterior, linha.posicaoMs, linha.selecionado)
    }

    private fun refazer() {
        val proximo = refazer.removeLastOrNull() ?: return
        desfazer.addLast(projeto)
        trocarProjeto(proximo, linha.posicaoMs, linha.selecionado)
    }

    private fun reconstruirPrevia(posicaoMs: Long) {
        val p = player ?: return
        val composicao = MontagemDaComposicaoDoProjetoDeVideo.montar(projeto)
        textoVazio.visibility = if (composicao == null) View.VISIBLE else View.GONE
        superficie.visibility = if (composicao == null) View.INVISIBLE else View.VISIBLE
        moldura.setAspectRatio(E.razaoDeSaida(projeto) ?: (16f / 9f))
        if (composicao == null) {
            p.pause()
            return
        }
        val tocava = p.isPlaying
        p.setComposition(composicao, posicaoMs.coerceAtMost((E.duracaoTotalMs(projeto) - 1).coerceAtLeast(0)))
        p.prepare()
        if (tocava) p.play()
    }

    /** Clipe em que as ferramentas agem: o selecionado ou o que está sob a agulha. */
    private fun alvo(): Int? = linha.selecionado ?: E.localizar(projeto, linha.posicaoMs)?.indice

    // ---- gravação do projeto ----

    private val gravacaoAgendada = Runnable { guardarAgora() }

    private fun agendarGravacao() {
        principal.removeCallbacks(gravacaoAgendada)
        principal.postDelayed(gravacaoAgendada, 800L)
    }

    private fun guardarAgora() {
        principal.removeCallbacks(gravacaoAgendada)
        val id = idDoProjeto ?: return
        val retrato = projeto
        trabalho.execute {
            if (retrato.clipes.isEmpty()) {
                gravacaoDosProjetos.apagar(id)
                return@execute
            }
            val capa = retrato.clipes.first().let {
                if (it.ehImagem) decodificarReduzida(File(Uri.parse(it.uri).path.orEmpty()), 480) else quadro(it.uri, it.inicioMs, 480)
            }
            gravacaoDosProjetos.guardar(id, retrato, capa)
            capa?.recycle()
        }
    }

    // ---- ferramentas ----

    private fun dividir() {
        val novo = E.dividir(projeto, linha.posicaoMs, novoIdDeClipe())
        if (novo == null) {
            Toast.makeText(activity, R.string.estudio_dividir_fora, Toast.LENGTH_SHORT).show()
            return
        }
        val indice = E.localizar(projeto, linha.posicaoMs)?.indice
        aplicar(novo, selecionar = indice?.plus(1))
    }

    private fun escolherVelocidade(ancora: View) {
        val i = alvo() ?: return
        if (projeto.clipes[i].ehImagem) {
            Toast.makeText(activity, R.string.estudio_imagem_sem_velocidade, Toast.LENGTH_SHORT).show()
            return
        }
        val menu = PopupMenu(activity, ancora)
        E.VELOCIDADES.forEach { v ->
            val item = menu.menu.add(LinhaDoTempoDoEditorDeVideo.formatarVelocidade(v))
            item.isCheckable = true
            item.isChecked = projeto.clipes[i].velocidade == v
            item.setOnMenuItemClickListener {
                val inicio = E.inicioNaLinhaMs(projeto, i)
                aplicar(E.definirVelocidade(projeto, i, v), posicaoMs = inicio, selecionar = i)
                true
            }
        }
        menu.show()
    }

    private fun escolherProporcao(ancora: View) {
        val menu = PopupMenu(activity, ancora)
        ProporcaoDoVideoDoEstudio.entries.forEach { p ->
            val item = menu.menu.add(p.rotulo)
            item.isCheckable = true
            item.isChecked = projeto.proporcao == p
            item.setOnMenuItemClickListener {
                aplicar(projeto.copy(proporcao = p))
                true
            }
        }
        menu.show()
    }

    private fun novoIdDeClipe() = UUID.randomUUID().toString().take(8)

    // ---- adicionar clipe ----

    private data class Candidato(val uri: String, val titulo: String, val miniatura: File?, val ehImagem: Boolean = false)

    private fun candidatos(): List<Candidato> {
        val gravacao = GravacaoDaBibliotecaDeVideosNoArmazenamentoDoAplicativo(activity)
        val daBiblioteca = gravacao.carregar().listar().mapNotNull { item ->
            val local = item.caminhoLocal.takeIf { it.isNotBlank() && File(it).isFile }
            val uri = when {
                local != null -> Uri.fromFile(File(local)).toString()
                item.abreNoPlayerDeArquivo &&
                    (item.enderecoParaAbrir.startsWith("file:") || item.enderecoParaAbrir.startsWith("content:")) -> item.enderecoParaAbrir
                else -> null
            } ?: return@mapNotNull null
            val miniatura = item.nomeDaMiniatura.takeIf { it.isNotBlank() }?.let { gravacao.arquivoDaMiniatura(it) }
            Candidato(uri, item.titulo, miniatura)
        }
        val baixados = runCatching {
            LeituraDosArquivosDeMidiaBaixadosNaPastaDoChromeBrothers.listar(activity.contentResolver)
                .filter { it.mime.startsWith("video/") || it.nomeDoArquivo.substringAfterLast('.').lowercase() in setOf("mp4", "webm", "mov", "mkv", "3gp") }
                .map { Candidato(it.uri, it.nomeDoArquivo, null) }
        }.getOrDefault(emptyList())
        return (daBiblioteca + baixados).distinctBy { it.uri }
    }

    private fun imagensCandidatas(): List<Candidato> {
        val gravacao = GravacaoDaBibliotecaDeImagensCapturadasNoArmazenamentoDoAplicativo(activity)
        return gravacao.carregar().listar().mapNotNull { item ->
            val arquivo = (gravacao.arquivo(item.nomeDoArquivo) ?: item.caminhoLocal.takeIf { it.isNotBlank() }?.let { File(it) })
                ?.takeIf { it.isFile } ?: return@mapNotNull null
            val titulo = item.nomeExibido?.trim().orEmpty().ifBlank { item.prompt.take(80) }.ifBlank { item.nomeDoArquivo }
            Candidato(Uri.fromFile(arquivo).toString(), titulo, arquivo, ehImagem = true)
        }.distinctBy { it.uri }
    }

    private fun escolherClipe() {
        val dialogo = Dialog(activity)
        val lista = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(18), dp(20), dp(12))
        }
        lista.addView(
            TextView(activity).apply {
                setText(R.string.estudio_adicionar_clipe)
                setTextColor(Color.parseColor("#F4F7FB"))
                textSize = 18f
                setPadding(0, 0, 0, dp(10))
            },
        )
        lista.addView(
            botaoDeTexto(activity.getString(R.string.estudio_da_galeria_do_aparelho), destaque = true) {
                dialogo.dismiss()
                escolherDaGaleriaDoAparelho()
            },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(6)
            },
        )
        val videos = candidatos()
        val imagens = imagensCandidatas()
        val itens = if (videos.isEmpty() || imagens.isEmpty()) videos + imagens else {
            // Cabeçalhos entram como "candidatos" vazios (uri em branco).
            listOf(Candidato("", activity.getString(R.string.biblioteca_de_videos), null)) + videos +
                listOf(Candidato("", activity.getString(R.string.secao_imagens_da_biblioteca), null)) + imagens
        }
        if (itens.isEmpty()) {
            lista.addView(
                TextView(activity).apply {
                    setText(R.string.estudio_sem_videos_para_adicionar)
                    setTextColor(Color.parseColor("#C5CAD3"))
                    textSize = 14f
                },
            )
        }
        itens.forEach { c ->
            if (c.uri.isEmpty()) {
                lista.addView(
                    TextView(activity).apply {
                        text = c.titulo
                        setTextColor(Color.parseColor("#8AB4F8"))
                        textSize = 13f
                        setPadding(0, dp(12), 0, dp(4))
                    },
                )
                return@forEach
            }
            val linhaDoItem = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(6), 0, dp(6))
                val toque = android.util.TypedValue()
                activity.theme.resolveAttribute(android.R.attr.selectableItemBackground, toque, true)
                setBackgroundResource(toque.resourceId)
                setOnClickListener {
                    dialogo.dismiss()
                    adicionarClipe(c)
                }
            }
            val imagem = ImageView(activity).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                background = GradientDrawable().apply {
                    cornerRadius = 6f * d
                    setColor(Color.parseColor("#22262E"))
                }
                clipToOutline = true
                outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
            }
            linhaDoItem.addView(imagem, LinearLayout.LayoutParams(dp(96), dp(54)))
            linhaDoItem.addView(
                TextView(activity).apply {
                    text = c.titulo
                    setTextColor(Color.parseColor("#F4F7FB"))
                    textSize = 14f
                    maxLines = 2
                    ellipsize = android.text.TextUtils.TruncateAt.END
                    setPadding(dp(12), 0, 0, 0)
                },
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
            )
            lista.addView(linhaDoItem)
            trabalho.execute {
                val quadro = c.miniatura?.takeIf { it.isFile }?.let { decodificarReduzida(it, 192) }
                    ?: if (c.ehImagem) null else quadro(c.uri, 1_000, 192)
                principal.post { if (quadro != null && dialogo.isShowing) imagem.setImageBitmap(quadro) }
            }
        }
        val rolagem = ScrollView(activity).apply {
            background = GradientDrawable().apply {
                cornerRadius = 16f * d
                setColor(Color.parseColor("#1C2028"))
            }
            addView(lista)
        }
        dialogo.setContentView(rolagem)
        dialogo.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        dialogo.window?.setLayout(
            (activity.resources.displayMetrics.widthPixels * 0.6f).toInt().coerceAtLeast(dp(320)),
            (activity.resources.displayMetrics.heightPixels * 0.75f).toInt(),
        )
        dialogo.show()
    }

    private fun adicionarClipe(c: Candidato, indice: Int? = null) {
        if (c.ehImagem) {
            adicionarImagem(c, indice)
            return
        }
        trabalho.execute {
            val info = runCatching {
                val r = MediaMetadataRetriever()
                try {
                    abrirFonte(r, c.uri)
                    val duracao = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                    val l = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
                    val a = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
                    val rot = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
                    Triple(duracao, if (rot % 180 != 0) a else l, if (rot % 180 != 0) l else a)
                } finally {
                    runCatching { r.release() }
                }
            }.getOrNull()
            principal.post {
                if (!estaAberto()) return@post
                if (info == null || info.first <= E.DURACAO_MINIMA_MS || info.second <= 0) {
                    Toast.makeText(activity, R.string.estudio_clipe_ilegivel, Toast.LENGTH_LONG).show()
                    return@post
                }
                val clipe = ClipeDoProjetoDeVideo(
                    id = novoIdDeClipe(),
                    uri = c.uri,
                    titulo = c.titulo,
                    duracaoDaFonteMs = info.first,
                    inicioMs = 0,
                    fimMs = info.first,
                    largura = info.second,
                    altura = info.third,
                )
                inserirClipe(clipe, indice)
            }
        }
    }

    private fun adicionarImagem(c: Candidato, indice: Int?) {
        trabalho.execute {
            val caminho = Uri.parse(c.uri).path.orEmpty()
            val limites = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(caminho, limites)
            principal.post {
                if (!estaAberto()) return@post
                if (limites.outWidth <= 0 || limites.outHeight <= 0) {
                    Toast.makeText(activity, R.string.estudio_clipe_ilegivel, Toast.LENGTH_LONG).show()
                    return@post
                }
                inserirClipe(E.clipeDeImagem(novoIdDeClipe(), c.uri, c.titulo, limites.outWidth, limites.outHeight), indice)
            }
        }
    }

    /** Sem [indice]: depois do clipe alvo (ou no fim). */
    private fun inserirClipe(clipe: ClipeDoProjetoDeVideo, indice: Int?) {
        val lugar = indice ?: alvo()?.plus(1) ?: projeto.clipes.size
        val novo = E.inserir(projeto, clipe, lugar)
        val i = lugar.coerceIn(0, novo.clipes.lastIndex)
        aplicar(novo, posicaoMs = E.inicioNaLinhaMs(novo, i), selecionar = i)
    }

    // ---- soltar vindo da gaveta (arrasto fantasma) ----

    /** O ponto da tela está sobre o editor (prévia ou linha do tempo)? */
    fun aceitaSoltarEm(xNaTela: Float, yNaTela: Float): Boolean {
        if (!estaAberto() || !vista.isShown) return false
        val loc = IntArray(2)
        vista.getLocationOnScreen(loc)
        return xNaTela >= loc[0] && xNaTela <= loc[0] + vista.width && yNaTela >= loc[1] && yNaTela <= loc[1] + vista.height
    }

    /** Onde o clipe entraria se soltasse aqui: na linha do tempo, pelo ponto; fora dela, depois do alvo. */
    private fun indiceParaSoltar(xNaTela: Float, yNaTela: Float): Int {
        val ms = linha.msNoPontoDaTela(xNaTela, yNaTela)
        return if (ms != null) E.indiceDeInsercao(projeto, ms) else (alvo()?.plus(1) ?: projeto.clipes.size)
    }

    fun indicarSoltura(xNaTela: Float, yNaTela: Float) {
        linha.marcaDeInsercao = if (aceitaSoltarEm(xNaTela, yNaTela)) indiceParaSoltar(xNaTela, yNaTela) else null
    }

    fun limparIndicacaoDeSoltura() {
        linha.marcaDeInsercao = null
    }

    fun soltar(ehImagem: Boolean, caminhoLocal: String, titulo: String, xNaTela: Float, yNaTela: Float): Boolean {
        if (caminhoLocal.isBlank()) return false
        return soltarUri(ehImagem, Uri.fromFile(File(caminhoLocal)).toString(), titulo, xNaTela, yNaTela)
    }

    /** Como [soltar], com a uri da fonte (vídeo da galeria fica no content://, sem cópia). */
    fun soltarUri(ehImagem: Boolean, uri: String, titulo: String, xNaTela: Float, yNaTela: Float): Boolean {
        if (!aceitaSoltarEm(xNaTela, yNaTela) || uri.isBlank()) return false
        val indice = indiceParaSoltar(xNaTela, yNaTela)
        limparIndicacaoDeSoltura()
        adicionarClipe(Candidato(uri, titulo, null, ehImagem), indice)
        return true
    }

    /** "Enviar para o editor de vídeo": o vídeo entra no fim do projeto. */
    fun adicionarVideoNoFim(uri: String, titulo: String) {
        if (!estaAberto() || uri.isBlank()) return
        adicionarClipe(Candidato(uri, titulo, null), projeto.clipes.size)
    }

    // ---- exportar ----

    private fun exportar() {
        if (projeto.clipes.isEmpty() || exportacao.exportando()) return
        player?.pause()
        val dialogo = Dialog(activity)
        dialogo.setCancelable(false)
        val caixa = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(20), dp(24), dp(12))
            background = GradientDrawable().apply {
                cornerRadius = 16f * d
                setColor(Color.parseColor("#1C2028"))
            }
        }
        val texto = TextView(activity).apply {
            text = activity.getString(R.string.estudio_exportando, 0)
            setTextColor(Color.parseColor("#F4F7FB"))
            textSize = 16f
        }
        val barra = android.widget.ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progressTintList = android.content.res.ColorStateList.valueOf(Color.parseColor("#8AB4F8"))
        }
        caixa.addView(texto)
        caixa.addView(barra, LinearLayout.LayoutParams(dp(280), ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(14) })
        caixa.addView(
            botaoDeTexto(activity.getString(R.string.cancelar_caixa_do_editor)) {
                exportacao.cancelar()
                dialogo.dismiss()
            },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                gravity = Gravity.END
                topMargin = dp(8)
            },
        )
        dialogo.setContentView(caixa)
        dialogo.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        dialogo.show()
        val nome = activity.getString(R.string.estudio_titulo_do_video_exportado, SimpleDateFormat("dd/MM HH:mm", Locale.getDefault()).format(Date()))
        exportacao.exportar(
            projeto,
            aoProgresso = { p ->
                texto.text = activity.getString(R.string.estudio_exportando, p)
                barra.progress = p
            },
            aoTerminar = { resultado ->
                val arquivo = resultado.getOrNull()
                if (arquivo == null) {
                    if (dialogo.isShowing) {
                        dialogo.dismiss()
                        Toast.makeText(activity, R.string.estudio_exportacao_falhou, Toast.LENGTH_LONG).show()
                    }
                    return@exportar
                }
                texto.setText(R.string.estudio_guardando_na_biblioteca)
                trabalho.execute {
                    val guardado = GravacaoDaMidiaGeradaPeloHiggsfieldNaBibliotecaDoChromebrothers(activity)
                        .guardarVideoDoArquivo(arquivo, nome, OrigemDaMidiaNaBibliotecaDoNavegador.ESTUDIO)
                    principal.post {
                        dialogo.dismiss()
                        Toast.makeText(
                            activity,
                            if (guardado != null) R.string.estudio_video_exportado else R.string.estudio_exportacao_falhou,
                            Toast.LENGTH_LONG,
                        ).show()
                    }
                }
            },
        )
    }

    // ---- interface ----

    private fun atualizarTudo() {
        titulo.text = activity.getString(
            if (projeto.clipes.isEmpty()) R.string.estudio_novo_video else R.string.estudio_video_com_clipes,
            projeto.clipes.size,
        )
        botaoProporcao.text = activity.getString(R.string.estudio_proporcao, projeto.proporcao.rotulo)
        botaoDesfazer.isEnabled = desfazer.isNotEmpty()
        botaoDesfazer.alpha = if (desfazer.isNotEmpty()) 1f else 0.35f
        botaoRefazer.isEnabled = refazer.isNotEmpty()
        botaoRefazer.alpha = if (refazer.isNotEmpty()) 1f else 0.35f
        botaoExportar.isEnabled = projeto.clipes.isNotEmpty()
        botaoExportar.alpha = if (projeto.clipes.isNotEmpty()) 1f else 0.4f
        atualizarFerramentas()
        atualizarTempo()
    }

    private fun atualizarFerramentas() {
        val tem = alvo() != null
        ferramentasQuePrecisamDeClipe.forEach {
            it.isEnabled = tem
            it.alpha = if (tem) 1f else 0.35f
        }
    }

    private fun atualizarTempo() {
        tempo.text = "${LinhaDoTempoDoEditorDeVideo.tempo(linha.posicaoMs)} / ${LinhaDoTempoDoEditorDeVideo.tempo(E.duracaoTotalMs(projeto))}"
        if (linha.selecionado == null) atualizarFerramentas()
    }

    private fun montar() {
        val topo = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(6), dp(12), dp(6))
        }
        topo.addView(botaoDeIcone(R.drawable.icone_estudio_voltar, R.string.estudio_voltar_ao_inicio) { voltar() })
        titulo.setTextColor(Color.parseColor("#F4F7FB"))
        titulo.textSize = 18f
        titulo.setPadding(dp(6), 0, 0, 0)
        topo.addView(titulo, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        topo.addView(botaoDesfazer)
        topo.addView(botaoRefazer)
        topo.addView(botaoProporcao, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(8) })
        topo.addView(botaoExportar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(8) })
        vista.addView(topo)

        val previa = FrameLayout(activity).apply { setBackgroundColor(Color.BLACK) }
        moldura.resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
        moldura.addView(superficie, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        previa.addView(moldura, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.CENTER))
        textoVazio.setText(R.string.estudio_video_vazio)
        textoVazio.setTextColor(Color.parseColor("#8A9099"))
        textoVazio.textSize = 15f
        textoVazio.gravity = Gravity.CENTER
        previa.addView(textoVazio, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        previa.setOnClickListener { alternarReproducao() }
        vista.addView(previa, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        val controles = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(4), dp(16), 0)
        }
        controles.addView(botaoTocar)
        tempo.setTextColor(Color.parseColor("#C5CAD3"))
        tempo.textSize = 13f
        tempo.typeface = android.graphics.Typeface.MONOSPACE
        controles.addView(tempo)
        vista.addView(controles)

        vista.addView(linha, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        val ferramentas = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(6), dp(12), dp(10))
        }
        ferramentas.addView(botaoDeTexto(activity.getString(R.string.estudio_adicionar)) { escolherClipe() })
        fun ferramenta(rotulo: Int, acao: (View) -> Unit) {
            val b = botaoDeTexto(activity.getString(rotulo), aoToque = acao)
            ferramentasQuePrecisamDeClipe += b
            ferramentas.addView(b)
        }
        ferramenta(R.string.estudio_dividir) { dividir() }
        ferramenta(R.string.estudio_capturar_quadro) { escolherCapturaDeQuadro(it) }
        ferramenta(R.string.estudio_velocidade) { escolherVelocidade(it) }
        ferramenta(R.string.estudio_audio) {
            val i = alvo() ?: return@ferramenta
            if (projeto.clipes[i].ehImagem) {
                Toast.makeText(activity, R.string.estudio_imagem_sem_audio, Toast.LENGTH_SHORT).show()
                return@ferramenta
            }
            aplicar(E.alternarAudio(projeto, i), selecionar = i)
        }
        ferramenta(R.string.estudio_duplicar) {
            val i = alvo() ?: return@ferramenta
            val novo = E.duplicar(projeto, i, novoIdDeClipe())
            aplicar(novo, posicaoMs = E.inicioNaLinhaMs(novo, i + 1), selecionar = i + 1)
        }
        ferramenta(R.string.estudio_mover_para_tras) {
            val i = alvo() ?: return@ferramenta
            if (i == 0) return@ferramenta
            val novo = E.mover(projeto, i, i - 1)
            aplicar(novo, posicaoMs = E.inicioNaLinhaMs(novo, i - 1), selecionar = i - 1)
        }
        ferramenta(R.string.estudio_mover_para_frente) {
            val i = alvo() ?: return@ferramenta
            if (i >= projeto.clipes.lastIndex) return@ferramenta
            val novo = E.mover(projeto, i, i + 1)
            aplicar(novo, posicaoMs = E.inicioNaLinhaMs(novo, i + 1), selecionar = i + 1)
        }
        ferramenta(R.string.estudio_excluir_clipe) {
            val i = alvo() ?: return@ferramenta
            val novo = E.remover(projeto, i)
            aplicar(novo, posicaoMs = E.inicioNaLinhaMs(novo, i), selecionar = null)
        }
        vista.addView(HorizontalScrollView(activity).apply {
            isHorizontalScrollBarEnabled = false
            addView(ferramentas)
        })
    }

    private fun botaoDeIcone(icone: Int, descricao: Int, aoToque: () -> Unit) = ImageButton(activity).apply {
        setImageResource(icone)
        imageTintList = android.content.res.ColorStateList.valueOf(Color.parseColor("#F4F7FB"))
        contentDescription = activity.getString(descricao)
        scaleType = ImageView.ScaleType.FIT_CENTER
        setPadding(dp(10), dp(10), dp(10), dp(10))
        val toque = android.util.TypedValue()
        activity.theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, toque, true)
        setBackgroundResource(toque.resourceId)
        layoutParams = LinearLayout.LayoutParams(dp(44), dp(44))
        setOnClickListener { aoToque() }
    }

    private fun botaoDeTexto(rotulo: String, destaque: Boolean = false, aoToque: (View) -> Unit) = Button(activity).apply {
        text = rotulo
        isAllCaps = false
        textSize = 14f
        minWidth = 0
        minimumWidth = 0
        minHeight = 0
        minimumHeight = 0
        backgroundTintList = null
        stateListAnimator = null
        setTextColor(Color.parseColor(if (destaque) "#121418" else "#F4F7FB"))
        background = GradientDrawable().apply {
            cornerRadius = 18f * d
            setColor(Color.parseColor(if (destaque) "#8AB4F8" else "#22262E"))
        }
        setPadding(dp(14), dp(8), dp(14), dp(8))
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(36)).apply { marginEnd = dp(8) }
        setOnClickListener { aoToque(it) }
    }

    // ---- galeria do aparelho (seletor de fotos do Android) ----

    private val seletorDaGaleria by lazy {
        (activity as androidx.activity.ComponentActivity).activityResultRegistry.register(
            "estudio-video-galeria-do-aparelho",
            androidx.activity.result.contract.ActivityResultContracts.PickMultipleVisualMedia(20),
        ) { uris -> if (uris.isNotEmpty()) adicionarDaGaleria(uris) }
    }

    private fun escolherDaGaleriaDoAparelho() {
        player?.pause()
        seletorDaGaleria.launch(
            androidx.activity.result.PickVisualMediaRequest(
                androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia.ImageAndVideo,
            ),
        )
    }

    /**
     * Na ordem escolhida, depois do clipe alvo (ou no fim). Vídeo fica na uri do aparelho (com a
     * permissão guardada, para o projeto abrir depois); imagem é copiada para a pasta do Estúdio.
     */
    private fun adicionarDaGaleria(uris: List<Uri>) {
        val base = alvo()?.plus(1) ?: projeto.clipes.size
        trabalho.execute {
            uris.forEachIndexed { i, uri ->
                val tipo = runCatching { activity.contentResolver.getType(uri) }.getOrNull().orEmpty()
                // O seletor de fotos esconde o nome do arquivo (devolve só o número da mídia).
                val nome = nomeNoAparelho(uri).takeUnless { n -> n.isBlank() || n.all { it.isDigit() } }
                    ?: activity.getString(
                        if (tipo.startsWith("video/")) R.string.estudio_video_da_galeria else R.string.estudio_imagem_da_galeria,
                    )
                if (tipo.startsWith("video/")) {
                    runCatching {
                        activity.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    adicionarClipe(Candidato(uri.toString(), nome, null), base + i)
                } else {
                    val copia = runCatching {
                        val pasta = File(activity.filesDir, "midia-do-estudio").apply { mkdirs() }
                        val extensao = android.webkit.MimeTypeMap.getSingleton().getExtensionFromMimeType(tipo) ?: "jpg"
                        val destino = File(pasta, "galeria-${System.currentTimeMillis()}-$i.$extensao")
                        activity.contentResolver.openInputStream(uri)?.use { entrada ->
                            destino.outputStream().use { entrada.copyTo(it) }
                        } ?: return@runCatching null
                        destino
                    }.getOrNull()
                    if (copia == null) {
                        principal.post { Toast.makeText(activity, R.string.estudio_clipe_ilegivel, Toast.LENGTH_LONG).show() }
                    } else {
                        adicionarClipe(Candidato(Uri.fromFile(copia).toString(), nome, null, ehImagem = true), base + i)
                    }
                }
            }
        }
    }

    private fun nomeNoAparelho(uri: Uri): String {
        val nome = runCatching {
            activity.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull() ?: uri.lastPathSegment.orEmpty()
        return nome.substringBeforeLast('.').ifBlank { nome }
    }

    // ---- capturar quadro ----

    private enum class DestinoDoQuadro { SALVAR, EDITAR, CONGELAR }

    private fun escolherCapturaDeQuadro(ancora: View) {
        if (projeto.clipes.isEmpty()) return
        player?.pause()
        val menu = PopupMenu(activity, ancora)
        menu.menu.add(0, 0, 0, R.string.estudio_quadro_salvar)
        menu.menu.add(0, 1, 1, R.string.estudio_quadro_editar)
        menu.menu.add(0, 2, 2, R.string.estudio_quadro_congelar)
        menu.setOnMenuItemClickListener { item ->
            capturarQuadro(DestinoDoQuadro.entries[item.itemId])
            true
        }
        menu.show()
    }

    /** Quadro sob a agulha, na resolução do arquivo (clipe de imagem: a própria imagem). */
    private fun capturarQuadro(destino: DestinoDoQuadro) {
        val msGlobal = linha.posicaoMs
        val pos = E.localizar(projeto, msGlobal) ?: return
        val clipe = projeto.clipes[pos.indice]
        trabalho.execute {
            val bmp = runCatching {
                if (clipe.ehImagem) {
                    BitmapFactory.decodeFile(Uri.parse(clipe.uri).path.orEmpty())
                } else {
                    val r = MediaMetadataRetriever()
                    try {
                        abrirFonte(r, clipe.uri)
                        r.getFrameAtTime(pos.msNaFonte * 1000, MediaMetadataRetriever.OPTION_CLOSEST)
                    } finally {
                        runCatching { r.release() }
                    }
                }
            }.getOrNull()
            // Congelar: o quadro vira arquivo do Estúdio (o projeto guarda a uri).
            val arquivo = if (bmp != null && destino == DestinoDoQuadro.CONGELAR) {
                runCatching {
                    val pasta = File(activity.filesDir, "midia-do-estudio").apply { mkdirs() }
                    File(pasta, "quadro-${System.currentTimeMillis()}.jpg").also { f ->
                        f.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 92, it) }
                    }
                }.getOrNull()
            } else {
                null
            }
            principal.post {
                if (bmp == null || (destino == DestinoDoQuadro.CONGELAR && arquivo == null)) {
                    Toast.makeText(activity, R.string.estudio_quadro_falhou, Toast.LENGTH_LONG).show()
                    bmp?.recycle()
                    return@post
                }
                when (destino) {
                    DestinoDoQuadro.SALVAR -> {
                        val ok = aoGuardarQuadro(bmp)
                        bmp.recycle()
                        Toast.makeText(
                            activity,
                            if (ok) R.string.estudio_quadro_salvo else R.string.estudio_quadro_falhou,
                            Toast.LENGTH_SHORT,
                        ).show()
                    }
                    DestinoDoQuadro.EDITAR -> aoEditarQuadro(bmp) // o editor de imagem recicla
                    DestinoDoQuadro.CONGELAR -> {
                        val (l, a) = bmp.width to bmp.height
                        bmp.recycle()
                        if (!estaAberto()) return@post
                        congelarEm(msGlobal, arquivo!!, l, a)
                    }
                }
            }
        }
    }

    /** Divide o clipe na agulha e põe o quadro parado no meio (um passo só no desfazer). */
    private fun congelarEm(msGlobal: Long, arquivo: File, largura: Int, altura: Int) {
        val titulo = "Quadro ${LinhaDoTempoDoEditorDeVideo.tempo(msGlobal)}"
        val clipe = E.clipeDeImagem(novoIdDeClipe(), Uri.fromFile(arquivo).toString(), titulo, largura, altura)
        val pos = E.localizar(projeto, msGlobal) ?: return
        val dividido = E.dividir(projeto, msGlobal, novoIdDeClipe())
        val (base, indice) = if (dividido != null) {
            dividido to pos.indice + 1
        } else {
            projeto to E.indiceDeInsercao(projeto, msGlobal)
        }
        val novo = E.inserir(base, clipe, indice)
        aplicar(novo, posicaoMs = E.inicioNaLinhaMs(novo, indice), selecionar = indice)
    }

    private fun abrirFonte(r: MediaMetadataRetriever, uri: String) {
        if (uri.startsWith("/")) r.setDataSource(uri) else r.setDataSource(activity, Uri.parse(uri))
    }

    private fun decodificarReduzida(arquivo: File, lado: Int): Bitmap? = runCatching {
        val limites = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(arquivo.absolutePath, limites)
        var amostra = 1
        while (limites.outWidth / (amostra * 2) >= lado && limites.outHeight / (amostra * 2) >= lado) amostra *= 2
        BitmapFactory.decodeFile(arquivo.absolutePath, BitmapFactory.Options().apply { inSampleSize = amostra })
    }.getOrNull()

    private fun quadro(uri: String, ms: Long, lado: Int): Bitmap? = runCatching {
        val r = MediaMetadataRetriever()
        try {
            abrirFonte(r, uri)
            r.getScaledFrameAtTime(ms * 1000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, lado, lado)
        } finally {
            runCatching { r.release() }
        }
    }.getOrNull()
}
