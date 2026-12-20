package com.chromebrothers.navegador

import android.app.Activity
import android.app.Dialog
import android.content.ContentValues
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.view.Gravity
import android.view.SurfaceView
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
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
import com.chromebrothers.navegador.regras.AudioDoProjetoDeVideo
import com.chromebrothers.navegador.LinhaDoTempoDoEditorDeVideo.AcaoDoCabecalho
import com.chromebrothers.navegador.regras.ClipeDoProjetoDeVideo
import com.chromebrothers.navegador.regras.PapelDaReferencia as PR
import com.chromebrothers.navegador.regras.TrilhasDeVideoDoEstudio as V
import com.chromebrothers.navegador.regras.SelecaoDoProjetoDeVideoDoEstudio as S
import com.chromebrothers.navegador.regras.SequenciasDePlanosDoEstudio as SQ
import com.chromebrothers.navegador.regras.EdicaoDosAudiosDoProjetoDeVideo
import com.chromebrothers.navegador.regras.EdicaoDoProjetoDeVideoDoEstudio
import com.chromebrothers.navegador.regras.MovimentoDaMidiaGeradaParaAGaleria
import com.chromebrothers.navegador.regras.OrigemDaMidiaNaBibliotecaDoNavegador
import com.chromebrothers.navegador.regras.ProjetoDeVideoDoEstudio
import com.chromebrothers.navegador.regras.ProporcaoDoVideoDoEstudio
import com.chromebrothers.navegador.regras.RespostaJsonDaPonteDeGeracaoMcp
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
    /** Toque longo na prévia: o quadro (arquivo no cache) começa um arraste fantasma sob o dedo. */
    private val aoArrastarQuadro: (arquivo: File, miniatura: Bitmap?, xNaTela: Float, yNaTela: Float) -> Unit,
    /** "Gerar" num plano: abrir o gerador de vídeo preenchido para ele. */
    private val aoGerarPlano: (PedidoDoPlano) -> Unit = {},
    /** Ficha do plano: o que o gerador receberia com este pedido. Fora da thread principal. */
    private val aoPreverPlano: (PedidoDoPlano) -> ServicoDeGeracaoDeImagemViaMcpParaAColecaoDoChromebrothers.PreviaDaGeracao? = { null },
    /** Abrir o gerador de imagem só com este prompt (sem plano, sem referências): fichas do elenco. */
    private val aoGerarImagemLivre: (String) -> Unit = {},
) {
    /** O que o gerador precisa para gerar o vídeo de um plano (e mandar de volta para ele). */
    data class PedidoDoPlano(
        val projeto: String,
        val plano: String,
        val titulo: String,
        val descricao: String,
        val duracaoS: Int,
        /** Proporção do projeto no formato do gerador ("16:9"…); null = deixar a do gerador. */
        val proporcao: String?,
        /** "Gerar de novo assim": a receita de um take (modelo, parâmetros e referências iguais). */
        val idDaReceita: String = "",
        /** Referências do plano (arquivo, nome, papel) no lugar das do gerador; null = deixar as do gerador. */
        val referencias: List<Triple<File, String, com.chromebrothers.navegador.regras.PapelDaReferencia>>? = null,
        /** false: [referencias] entram junto das que já estão no gerador (o plano não tem referências próprias). */
        val substituirReferencias: Boolean = true,
        /** true: gerar a imagem do quadro-chave (gerador de imagem), que volta como quadro inicial do plano. */
        val quadroChave: Boolean = false,
        /** Idioma do filme ("pt"/"en"): as instruções que o gerador acrescenta saem nele. */
        val idioma: String = "pt",
        /** Continua e corta: o fim do vídeo do plano anterior, como vídeo de referência. */
        val videoDoAnterior: File? = null,
        /** Continua e corta: o take chega aparado logo depois do corte. */
        val cortarOComeco: Boolean = false,
        /** Sequência: os planos (id, duração) que saem deste vídeo, na ordem; vazio = só [plano]. */
        val planosDaSequencia: List<Pair<String, Long>> = emptyList(),
    )

    private val d = activity.resources.displayMetrics.density
    private fun dp(v: Int) = (v * d).toInt()
    private val principal = Handler(Looper.getMainLooper())
    private val trabalho = Executors.newSingleThreadExecutor()
    private val E = EdicaoDoProjetoDeVideoDoEstudio
    private val P = com.chromebrothers.navegador.regras.EdicaoDosPlanosDoProjetoDeVideo
    private val EA = EdicaoDosAudiosDoProjetoDeVideo
    private val T = com.chromebrothers.navegador.regras.TrilhasDoProjetoDeVideoDoEstudio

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
    private val preferencias = activity.getSharedPreferences("estudio-editor-de-video", android.content.Context.MODE_PRIVATE)
    private val botaoIma = botaoDeTexto("🧲 " + activity.getString(R.string.estudio_ima)) {
        linha.ima = !linha.ima
        preferencias.edit().putBoolean("ima", linha.ima).apply()
        estiloDoIma()
        Toast.makeText(activity, if (linha.ima) R.string.estudio_ima_ligado else R.string.estudio_ima_desligado, Toast.LENGTH_SHORT).show()
    }
    private var botaoVinculo: Button? = null
    private val botaoExportar = botaoDeTexto(activity.getString(R.string.estudio_exportar_video), destaque = true) { escolherDestinoDaExportacao() }
    private val moldura = AspectRatioFrameLayout(activity)
    /** Trocada a cada player novo (ver [trocarSuperficie]). */
    private var superficie = SurfaceView(activity)
    private val textoVazio = TextView(activity)
    private val botaoTocar = botaoDeIcone(R.drawable.icone_de_reproduzir_do_player_de_video, R.string.estudio_tocar) { alternarReproducao() }
    private val tempo = TextView(activity)
    private val linha = LinhaDoTempoDoEditorDeVideo(activity)
    private val ferramentasQuePrecisamDeClipe = mutableListOf<View>()
    private var fileiraDoPlano: View? = null
    private var botaoTakesDoPlano: Button? = null
    /** Fileiras de ferramentas: a dos clipes some quando um bloco de áudio está selecionado. */
    private var fileiraDosClipes: View? = null
    private var fileiraDoAudio: View? = null
    private var fileiraDaSelecao: View? = null
    private val contagemDaSelecao by lazy { TextView(activity) }
    private val botoesDoLote = mutableListOf<View>()
    /** Lote sendo arrastado: o projeto do começo do gesto. */
    private var loteDesde: ProjetoDeVideoDoEstudio? = null
    private var botaoJuntarAudio: View? = null

    /** Pedidos do gerador que vão para planos: o editor marca "gerando" e põe o vídeo pronto no lugar. */
    private val ouvinteDosPlanos = object : PlanosDoEstudioEmGeracao.Ouvinte {
        override fun aoMudarPlanos() {
            principal.post { atualizarPlanosGerando() }
        }

        override fun aoTakePronto(destino: PlanosDoEstudioEmGeracao.Destino, take: com.chromebrothers.navegador.regras.TakeDoPlano): Boolean {
            if (!estaAberto() || destino.projeto != idDoProjeto) return false
            val antes = P.plano(projeto, destino.plano) ?: return true
            val novo = P.adicionarTake(projeto, destino.plano, take, novoIdDeClipe()) ?: return true
            if (!antes.temVideo) {
                // Plano vazio: o primeiro take entra na linha do tempo (dá para desfazer).
                aplicar(novo)
                if (take.inicioMs > 0) {
                    val s = String.format(Locale.getDefault(), "%.1f", take.inicioMs / 1000.0)
                    Toast.makeText(activity, activity.getString(R.string.estudio_take_aparado_no_corte, s), Toast.LENGTH_LONG).show()
                } else {
                    Toast.makeText(activity, R.string.estudio_plano_preenchido, Toast.LENGTH_SHORT).show()
                }
            } else {
                // Plano já com vídeo: o take só entra na lista, marcado como novo.
                mudarSemDesfazer(novo)
                Toast.makeText(activity, activity.getString(R.string.estudio_take_novo_no_plano, antes.titulo), Toast.LENGTH_LONG).show()
            }
            janelaDeTakes?.let { if (it.aberto) it.atualizar?.invoke() }
            return true
        }

        override fun aoSequenciaPronta(
            destino: PlanosDoEstudioEmGeracao.Destino,
            takes: List<Pair<String, com.chromebrothers.navegador.regras.TakeDoPlano>>,
        ): Boolean {
            if (!estaAberto() || destino.projeto != idDoProjeto) return false
            val novo = P.adicionarTakesDaSequencia(projeto, takes) { novoIdDeClipe() }
            if (novo == projeto) return true
            // Uma mudança só (um desfazer tira a sequência inteira da linha do tempo).
            aplicar(novo)
            Toast.makeText(activity, activity.getString(R.string.estudio_sequencia_pronta, takes.size), Toast.LENGTH_LONG).show()
            janelaDeTakes?.let { if (it.aberto) it.atualizar?.invoke() }
            return true
        }

        override fun aoQuadroChavePronto(
            destino: PlanosDoEstudioEmGeracao.Destino,
            ref: com.chromebrothers.navegador.regras.ReferenciaDoPlano,
        ): Boolean {
            if (!estaAberto() || destino.projeto != idDoProjeto) return false
            val pl = P.plano(projeto, destino.plano) ?: return true
            val novo = P.adicionarQuadroChave(projeto, destino.plano, ref)
            if (novo === projeto) return true
            // Entra no desfazer: desfazer tira o quadro-chave do plano (a imagem continua na galeria).
            aplicar(novo)
            Toast.makeText(activity, activity.getString(R.string.estudio_quadro_chave_pronto, pl.titulo), Toast.LENGTH_LONG).show()
            return true
        }
    }

    private fun atualizarPlanosGerando() {
        linha.planosGerando = idDoProjeto?.let { PlanosDoEstudioEmGeracao.gerando(it) }.orEmpty()
    }

    init {
        PlanosDoEstudioEmGeracao.iniciar(activity)
        PlanosDoEstudioEmGeracao.ouvinte = ouvinteDosPlanos
        MontagemDaComposicaoDoProjetoDeVideo.preparar(activity)
        montar()
        linha.ouvinte = object : LinhaDoTempoDoEditorDeVideo.Ouvinte {
            override fun aoComecarANavegar() {
                val p = player ?: return
                tocandoAntesDeNavegar = p.isPlaying
                if (p.isPlaying) p.pause()
                p.setScrubbingModeEnabled(true)
            }

            override fun aoNavegar(ms: Long) {
                pedirSeekDoArraste(ms)
                atualizarTempo()
            }

            override fun aoSelecionar(indice: Int?) = atualizarFerramentas()

            override fun aoAparar(indice: Int, inicioMs: Long?, fimMs: Long?): ProjetoDeVideoDoEstudio {
                // Sempre a partir do começo do gesto: quem saiu da frente volta se o clipe encolher de novo.
                val base = aparandoDesde ?: projeto.also { aparandoDesde = it }
                // Os áudios vinculados andam junto já durante o gesto.
                projeto = EA.acompanharClipes(base, E.aparar(base, indice, inicioMs, fimMs, linha.ima, arrastando = true))
                atualizarTempo()
                return projeto
            }

            override fun aoTerminarDeAparar(indice: Int, noInicio: Boolean) {
                val antes = aparandoDesde ?: return
                aparandoDesde = null
                // Ao soltar, com ímã, o vão aberto pela esquerda se fecha.
                val agora = projeto.clipes.getOrNull(indice)
                val depois = if (agora == null) projeto else EA.acompanharClipes(
                    antes,
                    E.aparar(antes, indice, agora.inicioMs.takeIf { noInicio }, agora.fimMs.takeUnless { noInicio }, linha.ima),
                )
                projeto = antes
                aplicar(depois, posicaoMs = linha.posicaoMs)
            }

            override fun aoSelecionarAudio(indice: Int?) = atualizarFerramentas()

            override fun aoMarcar(marcados: com.chromebrothers.navegador.regras.SelecaoDoEstudio) = atualizarFerramentas()

            override fun aoMoverLote(deltaMs: Long): ProjetoDeVideoDoEstudio {
                val base = loteDesde ?: projeto.also { loteDesde = it }
                projeto = EA.acompanharClipes(base, S.mover(base, linha.marcados, deltaMs))
                atualizarTempo()
                return projeto
            }

            override fun aoPairar(ms: Long?) {
                val p = player ?: return
                if (p.isPlaying) return
                // Caneta pairando: a prévia mostra aquele ponto; saiu, volta para a agulha.
                if (ms != null) p.setScrubbingModeEnabled(true)
                pedirSeekDoArraste(ms ?: linha.posicaoMs)
            }

            override fun aoLaco(pegos: com.chromebrothers.navegador.regras.SelecaoDoEstudio) {
                if (pegos.vazia) return
                if (!linha.multipla) {
                    linha.selecionado = null
                    linha.audioSelecionado = null
                    linha.multipla = true
                }
                val atual = linha.marcados
                linha.marcados = S.comVinculados(projeto, atual.copy(clipes = atual.clipes + pegos.clipes, audios = atual.audios + pegos.audios))
                atualizarFerramentas()
            }

            override fun aoTocarComBotaoDaCaneta() {
                if (linha.multipla) sairDoModoDeVarios()
            }

            override fun aoRiscarParaCortar() {
                // Só corta o que está marcado (ou o clipe/áudio selecionado), para não cortar nada sem querer.
                val pegos = if (linha.multipla) linha.marcados else com.chromebrothers.navegador.regras.SelecaoDoEstudio(
                    clipes = linha.selecionado?.let { projeto.clipes.getOrNull(it)?.id }?.let { setOf(it) }.orEmpty(),
                    audios = linha.audioSelecionado?.let { projeto.audios.getOrNull(it)?.id }?.let { setOf(it) }.orEmpty(),
                )
                if (pegos.vazia) {
                    Toast.makeText(activity, R.string.estudio_risco_sem_marcados, Toast.LENGTH_SHORT).show()
                    return
                }
                val novo = S.dividir(projeto, pegos, linha.posicaoMs) { novoIdDeClipe() }
                if (novo == null) {
                    Toast.makeText(activity, R.string.estudio_risco_sem_corte, Toast.LENGTH_SHORT).show()
                    return
                }
                linha.performHapticFeedback(android.view.HapticFeedbackConstants.CONFIRM)
                aplicar(novo)
            }

            override fun aoTocarComDedos(dedos: Int) {
                if (dedos == 2) desfazer() else refazer()
            }

            override fun aoTerminarDeMoverLote() {
                val antes = loteDesde ?: return
                loteDesde = null
                val depois = projeto
                projeto = antes
                aplicar(depois, posicaoMs = linha.posicaoMs)
            }

            override fun aoSegurarAudio(indice: Int) = escolherSeparacaoDeSons(indice)

            override fun aoSelecionarPlano(id: String?) = atualizarFerramentas()

            override fun aoMoverPlano(id: String, posicaoMs: Long) {
                aplicar(P.mover(projeto, id, posicaoMs), selecionar = null, audio = null)
                linha.planoSelecionado = id
                atualizarFerramentas()
            }

            override fun aoApararPlano(id: String, inicioMs: Long?, fimMs: Long?) {
                aplicar(P.aparar(projeto, id, inicioMs, fimMs), selecionar = null, audio = null)
                linha.planoSelecionado = id
                atualizarFerramentas()
            }

            override fun aoTocarNoCabecalho(alvo: LinhaDoTempoDoEditorDeVideo.AlvoDoCabecalho, acao: LinhaDoTempoDoEditorDeVideo.AcaoDoCabecalho) =
                tocarNoCabecalho(alvo, acao)

            override fun aoTentarMoverAudioVinculado(indice: Int) {
                Toast.makeText(activity, R.string.estudio_audio_vinculado_nao_move, Toast.LENGTH_SHORT).show()
            }

            override fun aoMoverAudio(indice: Int, posicaoMs: Long): ProjetoDeVideoDoEstudio {
                if (aparandoDesde == null) aparandoDesde = projeto
                projeto = EA.mover(projeto, indice, posicaoMs)
                return projeto
            }

            override fun aoMoverAudioParaTrilha(indice: Int, trilha: String?): ProjetoDeVideoDoEstudio? {
                if (aparandoDesde == null) aparandoDesde = projeto
                val movido = T.moverParaTrilha(projeto, indice, trilha)
                if (movido == null) {
                    Toast.makeText(activity, R.string.estudio_nao_cabe_na_trilha, Toast.LENGTH_SHORT).show()
                    return null
                }
                projeto = movido
                return projeto
            }

            override fun aoMoverClipe(indice: Int, posicaoMs: Long, trilha: String?) {
                val clipe = projeto.clipes.getOrNull(indice) ?: return
                val novo = E.moverClipe(projeto, indice, posicaoMs, trilha)
                if (trilha != null && novo.clipes.getOrNull(indice)?.trilha != trilha) {
                    Toast.makeText(activity, R.string.estudio_foi_para_trilha_nova_acima, Toast.LENGTH_SHORT).show()
                }
                aplicar(novo, selecionar = novo.clipes.indexOfFirst { it.id == clipe.id }.takeIf { it >= 0 }, audio = null)
            }

            override fun aoApararAudio(indice: Int, inicioMs: Long?, fimMs: Long?): ProjetoDeVideoDoEstudio {
                if (aparandoDesde == null) aparandoDesde = projeto
                projeto = EA.aparar(projeto, indice, inicioMs, fimMs)
                return projeto
            }

            override fun aoTerminarDeMexerNoAudio(indice: Int) {
                val antes = aparandoDesde ?: return
                aparandoDesde = null
                val depois = projeto
                projeto = antes
                aplicar(depois, posicaoMs = linha.posicaoMs, audio = indice)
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
        linha.planoSelecionado = null
        linha.multipla = false
        linha.projeto = inicial
        linha.definirPosicao(0)
        vista.visibility = View.VISIBLE
        criarPlayer()
        reconstruirPrevia(0)
        atualizarTudo()
        lerQuadrosPorSegundo()
        atualizarPlanosGerando()
        if (inicial.clipes.isEmpty() && inicial.planos.isEmpty()) principal.post { escolherClipe() }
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
        // Tirou todos os clipes de um projeto que já existia: só apaga se a pessoa confirmar.
        val id = idDoProjeto
        if (id != null && projeto.clipes.isEmpty() && projeto.planos.isEmpty() && gravacaoDosProjetos.instante(id) > 0L) {
            confirmarProjetoVazio(id)
            return
        }
        fecharEVoltar()
    }

    private fun fecharEVoltar() {
        fechar()
        aoVoltar()
        trabalho.execute { principal.post { aoProjetoGuardado() } }
    }

    private fun confirmarProjetoVazio(id: String) {
        val modal = ModalEscuroDoNavegador(activity, activity.getString(R.string.estudio_projeto_vazio_titulo))
        modal.mensagem(activity.getString(R.string.estudio_projeto_vazio_mensagem))
        modal.botao(activity.getString(R.string.estudio_projeto_vazio_apagar), ModalEscuroDoNavegador.Botao.DESTRUTIVO) {
            principal.removeCallbacks(gravacaoAgendada)
            trabalho.execute { gravacaoDosProjetos.apagar(id) }
            fecharEVoltar()
        }
        modal.botao(activity.getString(R.string.estudio_projeto_vazio_desfazer), ModalEscuroDoNavegador.Botao.PRINCIPAL) {
            while (projeto.clipes.isEmpty() && desfazer.isNotEmpty()) desfazer()
        }
        modal.mostrar()
    }

    /** A aba do Estúdio saiu de vista: a prévia para. */
    fun pausar() {
        player?.pause()
    }

    private fun criarPlayer() {
        if (player != null) return
        trocarSuperficie()
        val p = CompositionPlayer.Builder(activity).build()
        p.setVideoSurfaceView(superficie)
        p.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                botaoTocar.setImageResource(
                    if (isPlaying) R.drawable.icone_de_pausa_do_player_de_video else R.drawable.icone_de_reproduzir_do_player_de_video,
                )
                if (isPlaying) acompanharReproducao() else atualizarTempo()
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED) {
                    linha.definirPosicao(E.duracaoTotalMs(projeto))
                    atualizarTempo()
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                android.util.Log.w("EstudioVideo", "prévia falhou: ${error.errorCodeName}", error)
                // Fora do aviso do próprio player: soltar/criar aqui dentro é reentrância.
                principal.post { recuperarPrevia() }
            }
        })
        player = p
    }

    // ---- seeks do arraste na linha do tempo ----

    /**
     * Arrastar a agulha gerava um seek a cada ~8 ms; o processamento de quadros do Media3 se perde
     * nessa rajada (NoSuchElementException no ExternalTextureManager) e o player cai. No máximo um
     * seek a cada [INTERVALO_DO_SEEK_DO_ARRASTE_MS], sempre para a posição mais recente.
     */
    private var seekPendenteMs: Long? = null
    private var ultimoSeekDoArrasteEm = 0L
    private val aplicarSeekPendente = Runnable { executarSeekPendente() }

    private fun pedirSeekDoArraste(ms: Long) {
        seekPendenteMs = ms
        val espera = INTERVALO_DO_SEEK_DO_ARRASTE_MS - (android.os.SystemClock.uptimeMillis() - ultimoSeekDoArrasteEm)
        principal.removeCallbacks(aplicarSeekPendente)
        if (espera <= 0) executarSeekPendente() else principal.postDelayed(aplicarSeekPendente, espera)
    }

    private fun executarSeekPendente() {
        val ms = seekPendenteMs ?: return
        seekPendenteMs = null
        ultimoSeekDoArrasteEm = android.os.SystemClock.uptimeMillis()
        player?.seekTo(ms)
    }

    // ---- recuperação da prévia ----

    private var falhasRecentes = 0
    private var primeiraFalhaRecenteEm = 0L

    /**
     * O player caiu (quase sempre o processamento de quadros do Media3): monta outro na mesma
     * posição, sem alarde. Só avisa se cair de novo e de novo em pouco tempo.
     */
    private fun recuperarPrevia() {
        if (!estaAberto()) return
        val agora = android.os.SystemClock.uptimeMillis()
        if (agora - primeiraFalhaRecenteEm > JANELA_DAS_FALHAS_MS) {
            primeiraFalhaRecenteEm = agora
            falhasRecentes = 0
        }
        falhasRecentes++
        principal.removeCallbacks(aplicarSeekPendente)
        seekPendenteMs = null
        soltarPlayer()
        if (falhasRecentes > MAXIMO_DE_RECUPERACOES) {
            Toast.makeText(activity, R.string.estudio_previa_falhou, Toast.LENGTH_LONG).show()
            // Player solto: a próxima mudança no projeto (ou reabrir) tenta de novo.
            return
        }
        criarPlayer()
        reconstruirPrevia(linha.posicaoMs)
    }

    private fun soltarPlayer() {
        principal.removeCallbacks(acompanhamento)
        player?.release()
        player = null
        botaoTocar.setImageResource(R.drawable.icone_de_reproduzir_do_player_de_video)
    }

    /**
     * O CompositionPlayer só liga a saída de vídeo a uma superfície que nasce depois dele; uma
     * superfície já pronta, ou recriada (app em segundo plano e de volta), fica sem quadros:
     * prévia preta e o play anda sem imagem. Cada player novo ganha uma SurfaceView nova,
     * cuja superfície nasce no próximo layout, já com a composição montada.
     */
    private fun trocarSuperficie() {
        val antiga = superficie
        antiga.holder.removeCallback(vigiaDaSuperficie)
        val indice = moldura.indexOfChild(antiga)
        val nova = SurfaceView(activity).apply { visibility = antiga.visibility }
        if (indice >= 0) {
            moldura.removeViewAt(indice)
            moldura.addView(nova, indice, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        }
        nova.holder.addCallback(vigiaDaSuperficie)
        superficie = nova
    }

    /** A superfície sumiu (segundo plano, troca de aba): solta o player e monta de novo na volta. */
    private var playerSoltoPelaSuperficie = false

    private val vigiaDaSuperficie = object : android.view.SurfaceHolder.Callback {
        override fun surfaceCreated(holder: android.view.SurfaceHolder) {
            if (!playerSoltoPelaSuperficie || !estaAberto()) return
            principal.post {
                if (!playerSoltoPelaSuperficie || !estaAberto() || player != null) return@post
                playerSoltoPelaSuperficie = false
                criarPlayer()
                reconstruirPrevia(linha.posicaoMs)
            }
        }

        /** A prévia mudou de tamanho (a linha do tempo cresceu ou encolheu): pausado, nenhum quadro novo
         *  chega e o antigo fica esticado (um seek no mesmo ponto não basta); um seek de 1 ms ao lado redesenha. */
        private var tamanho = 0 to 0

        override fun surfaceChanged(holder: android.view.SurfaceHolder, format: Int, width: Int, height: Int) {
            val anterior = tamanho
            tamanho = width to height
            if (anterior.first == 0 || anterior == tamanho) return
            principal.removeCallbacks(redesenharPrevia)
            principal.postDelayed(redesenharPrevia, 120L)
        }

        override fun surfaceDestroyed(holder: android.view.SurfaceHolder) {
            if (player == null) return
            soltarPlayer()
            playerSoltoPelaSuperficie = true
        }
    }

    private val redesenharPrevia = Runnable {
        val p = player ?: return@Runnable
        if (p.isPlaying || !estaAberto()) return@Runnable
        val ms = p.currentPosition
        p.seekTo(if (ms > 0) ms - 1 else ms + 1)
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
        // Player solto depois de falhas seguidas: o play tenta montar de novo.
        if (player == null && projeto.clipes.isNotEmpty()) reconstruirPrevia(linha.posicaoMs)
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
    private fun aplicar(
        mudanca: ProjetoDeVideoDoEstudio,
        posicaoMs: Long = linha.posicaoMs,
        selecionar: Int? = linha.selecionado,
        audio: Int? = linha.audioSelecionado,
    ) {
        // Mexeu nos clipes: os áudios vinculados acompanham a imagem do clipe deles. Cada bloco numa trilha.
        val novo = P.acompanharVideos(V.organizar(T.organizar(EA.acompanharClipes(projeto, mudanca))))
        if (novo == projeto) return
        desfazer.addLast(projeto)
        while (desfazer.size > 60) desfazer.removeFirst()
        refazer.clear()
        trocarProjeto(novo, posicaoMs, selecionar, audio)
    }

    /** Mudança que não entra no desfazer (takes chegando, takes vistos). */
    private fun mudarSemDesfazer(novo: ProjetoDeVideoDoEstudio) {
        if (novo == projeto) return
        projeto = novo
        linha.projeto = novo
        atualizarTudo()
        agendarGravacao()
    }

    private fun trocarProjeto(novoSemOrdem: ProjetoDeVideoDoEstudio, posicaoMs: Long, selecionar: Int?, audio: Int? = null) {
        val novo = V.organizar(T.organizar(novoSemOrdem))
        projeto = novo
        linha.projeto = novo
        linha.audioSelecionado = audio?.takeIf { it in novo.audios.indices && selecionar == null }
        linha.selecionado = selecionar?.takeIf { it in novo.clipes.indices }
        if (linha.multipla) linha.marcados = S.limpar(novo, linha.marcados)
        linha.definirPosicao(posicaoMs)
        reconstruirPrevia(linha.posicaoMs)
        atualizarTudo()
        agendarGravacao()
        lerQuadrosPorSegundo()
    }

    // ---- quadro a quadro ----

    /** Quadros por segundo de cada arquivo de vídeo do projeto (lidos uma vez, fora da tela). */
    private val quadrosPorSegundo = java.util.concurrent.ConcurrentHashMap<String, Float>()

    private fun lerQuadrosPorSegundo() {
        val faltam = projeto.clipes.filter { !it.ehImagem && !quadrosPorSegundo.containsKey(it.uri) }.map { it.uri }.distinct()
        if (faltam.isEmpty()) return
        trabalho.execute {
            faltam.forEach { uri ->
                val qps = runCatching {
                    val extrator = android.media.MediaExtractor()
                    try {
                        if (uri.startsWith("content:")) extrator.setDataSource(activity, Uri.parse(uri), null)
                        else extrator.setDataSource(Uri.parse(uri).path.orEmpty())
                        (0 until extrator.trackCount).map { extrator.getTrackFormat(it) }
                            .firstOrNull { it.getString(android.media.MediaFormat.KEY_MIME).orEmpty().startsWith("video/") }
                            ?.takeIf { it.containsKey(android.media.MediaFormat.KEY_FRAME_RATE) }
                            ?.let { f ->
                                runCatching { f.getInteger(android.media.MediaFormat.KEY_FRAME_RATE).toFloat() }
                                    .getOrElse { f.getFloat(android.media.MediaFormat.KEY_FRAME_RATE) }
                            }
                    } finally {
                        extrator.release()
                    }
                }.getOrNull()?.takeIf { it in 1f..240f } ?: E.QPS_PADRAO
                quadrosPorSegundo[uri] = qps
            }
            principal.post { if (estaAberto()) atualizarTempo() }
        }
    }

    private fun qpsDe(c: ClipeDoProjetoDeVideo): Float? = quadrosPorSegundo[c.uri]

    /** Um quadro para a frente (+1) ou para trás (-1); pausa se estiver tocando. */
    private fun andarUmQuadro(direcao: Int) {
        if (projeto.clipes.isEmpty()) return
        val p = player
        if (p?.isPlaying == true) p.pause()
        val ms = E.quadroVizinho(projeto, linha.posicaoMs, direcao, ::qpsDe)
        linha.definirPosicao(ms)
        principal.removeCallbacks(aplicarSeekPendente)
        seekPendenteMs = null
        p?.setScrubbingModeEnabled(false)
        p?.seekTo(linha.posicaoMs)
        atualizarTempo()
    }

    /** Botão de quadro: um toque anda um quadro; segurando, repete. */
    /**
     * Atalho da caneta na faixa dos controles (fora dos botões): tocar avança um quadro; tocar com o
     * botão lateral apertado volta um. O dedo continua só usando os botões.
     */
    private inner class ToqueDaCanetaNosControles : View.OnTouchListener {
        private var comBotao = false
        override fun onTouch(v: View, e: MotionEvent): Boolean {
            val tipo = e.getToolType(0)
            if (tipo != MotionEvent.TOOL_TYPE_STYLUS && tipo != MotionEvent.TOOL_TYPE_ERASER) return false
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> comBotao = (e.buttonState and MotionEvent.BUTTON_STYLUS_PRIMARY) != 0
                MotionEvent.ACTION_UP -> if (e.eventTime - e.downTime < 400) {
                    v.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
                    andarUmQuadro(if (comBotao || tipo == MotionEvent.TOOL_TYPE_ERASER) -1 else +1)
                }
            }
            return true
        }
    }

    private fun botaoDeQuadro(rotulo: String, descricao: Int, direcao: Int) = TextView(activity).apply {
        text = rotulo
        setTextColor(Color.parseColor("#F4F7FB"))
        textSize = 15f
        gravity = Gravity.CENTER
        contentDescription = activity.getString(descricao)
        layoutParams = LinearLayout.LayoutParams(dp(44), dp(44))
        val toque = android.util.TypedValue()
        activity.theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, toque, true)
        setBackgroundResource(toque.resourceId)
        val repetir = object : Runnable {
            override fun run() {
                andarUmQuadro(direcao)
                principal.postDelayed(this, 90L)
            }
        }
        setOnTouchListener { v, e ->
            when (e.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN -> {
                    v.isPressed = true
                    andarUmQuadro(direcao)
                    principal.postDelayed(repetir, 450L)
                }
                android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> {
                    v.isPressed = false
                    principal.removeCallbacks(repetir)
                    if (e.actionMasked == android.view.MotionEvent.ACTION_UP) v.performClick()
                }
            }
            true
        }
    }

    private fun desfazer() {
        val anterior = desfazer.removeLastOrNull() ?: return
        refazer.addLast(projeto)
        // Takes não se desfazem: vídeo gerado continua na lista do plano.
        trocarProjeto(P.manterTakes(projeto, anterior), linha.posicaoMs, linha.selecionado, linha.audioSelecionado)
    }

    private fun refazer() {
        val proximo = refazer.removeLastOrNull() ?: return
        desfazer.addLast(projeto)
        trocarProjeto(P.manterTakes(projeto, proximo), linha.posicaoMs, linha.selecionado, linha.audioSelecionado)
    }

    private fun reconstruirPrevia(posicaoMs: Long) {
        if (player == null && estaAberto()) {
            playerSoltoPelaSuperficie = false
            criarPlayer()
        }
        val p = player ?: return
        // Montagem que não vinga (combinação que o Media3 recusa) não derruba o app: a prévia fica parada.
        val composicao = runCatching { MontagemDaComposicaoDoProjetoDeVideo.montar(projeto, comPlanos = true) }
            .onFailure { android.util.Log.w("EstudioVideo", "montagem da prévia falhou", it) }
            .getOrElse {
                Toast.makeText(activity, R.string.estudio_previa_falhou, Toast.LENGTH_LONG).show()
                return
            }
        textoVazio.visibility = if (composicao == null) View.VISIBLE else View.GONE
        superficie.visibility = if (composicao == null) View.INVISIBLE else View.VISIBLE
        val razao = E.razaoDeSaida(projeto) ?: (16f / 9f)
        moldura.setAspectRatio(razao)
        fixarTamanhoDaSuperficie(razao)
        if (composicao == null) {
            p.pause()
            return
        }
        val tocava = p.isPlaying
        p.setComposition(composicao, posicaoMs.coerceAtMost((E.duracaoTotalMs(projeto) - 1).coerceAtLeast(0)))
        p.prepare()
        if (tocava) p.play()
    }

    /**
     * O buffer da prévia tem tamanho fixo (lado maior 1920, na proporção do vídeo): quando a linha do tempo
     * cresce ou encolhe, a tela só escala a imagem. Sem isso, pausado, o quadro antigo ficava congelado no
     * tamanho velho (esticado ou fora do lugar) até tocar de novo.
     */
    private fun fixarTamanhoDaSuperficie(razao: Float) {
        val (l, a) = if (razao >= 1f) 1920 to (1920 / razao) else (1920 * razao) to 1920
        val largura = ((l.toFloat() / 2).toInt() * 2).coerceAtLeast(2)
        val altura = ((a.toFloat() / 2).toInt() * 2).coerceAtLeast(2)
        if (tamanhoFixo == largura to altura && superficieFixada === superficie) return
        tamanhoFixo = largura to altura
        superficieFixada = superficie
        superficie.holder.setFixedSize(largura, altura)
    }

    private var tamanhoFixo = 0 to 0
    private var superficieFixada: SurfaceView? = null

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
            // Vazio não grava nem apaga: o arquivo fica com o último estado que tinha clipe (apagar só
            // com a confirmação de [voltar]). Projeto novo que nunca teve clipe nem chega a existir.
            if (retrato.clipes.isEmpty() && retrato.planos.isEmpty()) return@execute
            val capa = retrato.clipes.minByOrNull { it.posicaoMs }?.let {
                if (it.ehImagem) decodificarReduzida(File(Uri.parse(it.uri).path.orEmpty()), 480) else quadro(it.uri, it.inicioMs, 480)
            }
            gravacaoDosProjetos.guardar(id, retrato, capa)
            capa?.recycle()
        }
    }

    // ---- planos (roteiro) ----

    private val DURACOES_DO_PLANO_S = listOf(3, 5, 8, 10, 15)

    /** Durações que o gerador de vídeo oferece. */
    private val DURACOES_DO_GERADOR_S = listOf(2, 3, 4, 5, 6, 8, 10, 12, 15, 20, 25, 30, 35, 40, 45, 50, 60)

    private fun planoSelecionado() = linha.planoSelecionado?.let { P.plano(projeto, it) }

    private fun montarFerramentasDoPlano(): View {
        val fileira = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(6), dp(12), dp(10))
        }
        fileira.addView(botaoDeTexto(activity.getString(R.string.estudio_novo_plano)) { pedirPlano(null) })
        fileira.addView(botaoDeTexto(activity.getString(R.string.estudio_roteiro)) { abrirRoteiro() })
        // Tudo o que vai para o gerador mora na ficha (prompt, imagens, ligação, quadro-chave).
        fileira.addView(botaoDeTexto(activity.getString(R.string.estudio_ficha_do_plano), destaque = true) {
            planoSelecionado()?.let { abrirFichaDoPlano(it) }
        })
        botaoTakesDoPlano = botaoDeTexto(activity.getString(R.string.estudio_takes)) {
            planoSelecionado()?.let { abrirTakes(it) }
        }.also { fileira.addView(it) }
        fileira.addView(botaoDeTexto(activity.getString(R.string.estudio_ir_para_o_plano)) {
            val pl = planoSelecionado() ?: return@botaoDeTexto
            navegarParaOPlano(pl)
        })
        fileira.addView(botaoDeTexto(activity.getString(R.string.estudio_excluir_plano)) {
            val pl = planoSelecionado() ?: return@botaoDeTexto
            linha.planoSelecionado = null
            aplicar(P.remover(projeto, pl.id))
        })
        return HorizontalScrollView(activity).apply {
            isHorizontalScrollBarEnabled = false
            visibility = View.GONE
            addView(fileira)
        }
    }

    /** Gerador de roteiro (ideia → história → planos), com a chave e o modelo do chat. */
    private fun abrirRoteiro() {
        val elementos = runCatching {
            ElementosDeGeracaoGuardadosNoAparelho(activity.filesDir).listar().map {
                com.chromebrothers.navegador.regras.ElementoParaORoteiro(
                    it.token,
                    com.chromebrothers.navegador.regras.ElementosDeGeracaoNoPrompt.rotuloDoTipo(it.tipo).lowercase(),
                    it.descricao,
                )
            }
        }.getOrDefault(emptyList())
        val modelo = PreferenciasVisuaisEDeNavegacaoDoChromebrothers(activity).modeloDoChatNoModoConversa
        GeradorDeRoteiroDoEstudio(
            activity,
            projeto.roteiro ?: com.chromebrothers.navegador.regras.RoteiroDoProjetoDeVideo(idioma = projeto.idioma),
            elementos,
            CofreDaChaveDaOpenRouter(activity).ler(),
            modelo,
            aoMudarRoteiro = { r ->
                // O roteiro não entra no desfazer: é texto de trabalho, guardado junto do projeto.
                // O idioma escolhido no roteiro é o do filme.
                projeto = projeto.copy(roteiro = r, idioma = r.idioma)
                agendarGravacao()
            },
            aoCriarPlanos = { lista -> criarPlanosDoRoteiro(lista) },
            aoCriarElemento = { item ->
                ElementosDeGeracaoGuardadosNoAparelho(activity.filesDir)
                    .salvar(null, item.tipo, item.nome, item.descricao, emptyList())
                    .map { it.token }
            },
            aoGerarReferencia = { prompt ->
                guardarAgora()
                aoGerarImagemLivre(prompt)
            },
            duracaoMaximaS = projeto.duracaoMaximaS,
        ).mostrar()
    }

    private fun criarPlanosDoRoteiro(lista: List<com.chromebrothers.navegador.regras.PlanoSugeridoPeloRoteiro>) {
        val novos0 = lista.map {
            P.novo("p-" + novoIdDeClipe(), it.textoDoPlano(projeto.idioma == "en"), it.duracaoS * 1000L, 0)
                .copy(ligacao = it.ligacao, enquadramento = it.enquadramento)
        }
        // Sequências pedidas pela IA (até a duração por geração): cada grupo ganha um id.
        val grupos = com.chromebrothers.navegador.regras.RoteiroDoEstudio.gruposDeSequencia(lista, projeto.duracaoMaximaS)
        val sequenciaDe = mutableMapOf<Int, String>()
        grupos.forEach { g -> val sid = "s-" + novoIdDeClipe(); g.forEach { sequenciaDe[it] = sid } }
        val novos = novos0.mapIndexed { i, pl -> sequenciaDe[i]?.let { pl.copy(sequencia = it) } ?: pl }
        aplicar(P.adicionarEmSequencia(projeto, novos), selecionar = null, audio = null)
        val primeiro = novos.firstOrNull()?.let { P.plano(projeto, it.id) } ?: return
        linha.planoSelecionado = primeiro.id
        navegarParaOPlano(primeiro)
        atualizarFerramentas()
        Toast.makeText(activity, activity.resources.getQuantityString(R.plurals.estudio_roteiro_planos_criados, novos.size, novos.size), Toast.LENGTH_LONG).show()
    }

    private fun navegarParaOPlano(pl: com.chromebrothers.navegador.regras.PlanoDoProjetoDeVideo) {
        player?.pause()
        linha.definirPosicao(pl.posicaoMs)
        player?.seekTo(linha.posicaoMs)
        atualizarTempo()
    }

    /**
     * Plano novo ([existente] null: entra na trilha de planos, logo depois do selecionado ou no fim) ou a
     * descrição de um plano que já existe. A descrição vira o prompt do gerador.
     */
    private fun pedirPlano(existente: com.chromebrothers.navegador.regras.PlanoDoProjetoDeVideo?) {
        val modal = ModalEscuroDoNavegador(
            activity,
            activity.getString(if (existente == null) R.string.estudio_novo_plano_titulo else R.string.estudio_descrever_plano),
        )
        modal.mensagem(activity.getString(R.string.estudio_plano_explicacao))
        val campo = EditText(activity).apply {
            setText(existente?.descricao.orEmpty())
            hint = activity.getString(R.string.estudio_plano_dica)
            setHintTextColor(Color.parseColor("#6B7280"))
            setTextColor(Color.parseColor("#F4F7FB"))
            textSize = 15f
            minLines = 3
            maxLines = 8
            gravity = Gravity.TOP or Gravity.START
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            background = android.graphics.drawable.GradientDrawable().apply {
                cornerRadius = 10f * d
                setColor(Color.parseColor("#1B1E24"))
                setStroke(dp(1), Color.parseColor("#3A3F48"))
            }
            setPadding(dp(12), dp(10), dp(12), dp(10))
        }
        modal.corpo.addView(campo, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) })
        var duracaoS = 5
        if (existente == null) {
            val fileira = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            fileira.addView(TextView(activity).apply {
                text = activity.getString(R.string.estudio_plano_duracao)
                setTextColor(Color.parseColor("#C5CAD3"))
                textSize = 14f
                setPadding(0, 0, dp(8), 0)
            })
            val botoes = mutableListOf<Button>()
            fun pintar() = botoes.forEachIndexed { k, b ->
                b.alpha = if (DURACOES_DO_PLANO_S[k] == duracaoS) 1f else 0.45f
            }
            DURACOES_DO_PLANO_S.forEach { s ->
                val b = botaoDeTexto("${s}s") { duracaoS = s; pintar() }
                botoes += b
                fileira.addView(b)
            }
            pintar()
            modal.corpo.addView(fileira, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) })
        }
        modal.botao(activity.getString(R.string.cancelar_caixa_do_editor))
        modal.botao(
            activity.getString(if (existente == null) R.string.estudio_criar_plano else R.string.estudio_salvar_plano),
            ModalEscuroDoNavegador.Botao.PRINCIPAL,
        ) {
            val texto = campo.text.toString().trim()
            if (existente == null) {
                val id = "p-" + novoIdDeClipe()
                val novo = P.adicionar(projeto, P.novo(id, texto, duracaoS * 1000L, 0), depoisDe = linha.planoSelecionado)
                aplicar(novo, selecionar = null, audio = null)
                linha.planoSelecionado = id
                P.plano(projeto, id)?.let { navegarParaOPlano(it) }
                atualizarFerramentas()
            } else {
                aplicar(P.descrever(projeto, existente.id, texto))
            }
        }
        modal.mostrar()
        campo.requestFocus()
    }

    private fun proporcaoDoGerador(): String? = when (projeto.proporcao) {
        com.chromebrothers.navegador.regras.ProporcaoDoVideoDoEstudio.PAISAGEM -> "16:9"
        com.chromebrothers.navegador.regras.ProporcaoDoVideoDoEstudio.RETRATO -> "9:16"
        com.chromebrothers.navegador.regras.ProporcaoDoVideoDoEstudio.QUADRADO -> "1:1"
        // Original: a forma dos vídeos que já estão no projeto (o primeiro com tamanho conhecido).
        com.chromebrothers.navegador.regras.ProporcaoDoVideoDoEstudio.ORIGINAL ->
            projeto.clipes.firstOrNull { it.largura > 0 && it.altura > 0 }?.let { c ->
                val r = c.largura.toFloat() / c.altura
                when {
                    r >= 1.2f -> "16:9"
                    r <= 0.83f -> "9:16"
                    else -> "1:1"
                }
            }
        else -> null
    }

    /** Abre o gerador de vídeo com a descrição, a duração e a proporção do plano. */
    private fun gerarPlano(pl: com.chromebrothers.navegador.regras.PlanoDoProjetoDeVideo, idDaReceita: String = "") {
        val id = idDoProjeto ?: return
        // O projeto precisa existir em disco: o vídeo pode ficar pronto com o editor fechado.
        guardarAgora()
        if (idDaReceita.isNotBlank()) {
            aoGerarPlano(PedidoDoPlano(id, pl.id, pl.titulo, pl.descricao, duracaoDoGerador(pl), proporcaoDoGerador(), idDaReceita))
            return
        }
        montarPedido(pl, quadroChave = false) { pedido, aviso ->
            aviso?.let { Toast.makeText(activity, it, Toast.LENGTH_LONG).show() }
            aoGerarPlano(pedido)
        }
    }

    /**
     * Quadro-chave: abre o gerador de imagem com o plano pedido como um fotograma (mesmas referências,
     * ligação e enquadramento). A imagem pronta volta como quadro inicial do plano; o vídeo parte dela.
     */
    private fun gerarQuadroChave(pl: com.chromebrothers.navegador.regras.PlanoDoProjetoDeVideo) {
        idDoProjeto ?: return
        guardarAgora()
        player?.pause()
        montarPedido(pl, quadroChave = true) { pedido, aviso ->
            aviso?.let { Toast.makeText(activity, it, Toast.LENGTH_LONG).show() }
            aoGerarPlano(pedido)
        }
    }

    private fun duracaoDoGerador(pl: com.chromebrothers.navegador.regras.PlanoDoProjetoDeVideo): Int = duracaoDoGerador(pl.duracaoMs)

    private fun duracaoDoGerador(duracaoMs: Long): Int {
        val segundos = ((duracaoMs + 999) / 1000).toInt()
        return DURACOES_DO_GERADOR_S.firstOrNull { it >= segundos } ?: DURACOES_DO_GERADOR_S.last()
    }

    /**
     * O pedido que vai para o gerador (vídeo ou quadro-chave): prompt, referências do plano e o último quadro
     * do anterior. [pronto] roda na thread principal; [aviso] = algo que faltou (anterior sem vídeo…).
     */
    private fun montarPedido(
        pl: com.chromebrothers.navegador.regras.PlanoDoProjetoDeVideo,
        quadroChave: Boolean,
        /** Só para a ficha: o fim do vídeo anterior vai para um arquivo de rascunho (não para o gerador). */
        paraPrevia: Boolean = false,
        pronto: (PedidoDoPlano, aviso: String?) -> Unit,
    ) {
        val id = idDoProjeto ?: return
        val proporcao = proporcaoDoGerador()
        val idioma = projeto.idioma
        if (quadroChave) {
            val prompt = LG.promptDoQuadroChave(projeto, pl)
            // O quadro inicial que o plano já tem não vai: a imagem nova é que vai ocupar esse lugar.
            val refs = referenciasParaGerar(pl)?.filter { it.third != PR.QUADRO_INICIAL }
            comUltimoQuadroDoAnterior(pl, LG.papelDoUltimoQuadroNoQuadroChave(projeto, pl), refs, null) { todas, substituir, aviso, _ ->
                pronto(
                    PedidoDoPlano(
                        id, pl.id, pl.titulo, prompt, 0, proporcao,
                        referencias = todas, substituirReferencias = substituir, quadroChave = true, idioma = idioma,
                    ),
                    aviso,
                )
            }
            return
        }
        // Sequência: os planos saem de um só vídeo; a ligação e o quadro inicial são os do primeiro.
        val seq = SQ.daSequencia(projeto, pl)
        val primeiro = seq.first()
        val refs = if (seq.size > 1) referenciasDaSequencia(seq) else referenciasParaGerar(pl)
        val ligacao = LG.efetiva(projeto, primeiro)
        // Ligação com o anterior: o último quadro do vídeo dele vai junto (como clima ou quadro inicial).
        // Se o plano já tem quadro inicial (um quadro-chave), o do anterior fica só como clima.
        val temInicio = primeiro.referencias.any { !it.ehElemento && it.papel == PR.QUADRO_INICIAL }
        val papelDoQuadro = ligacao?.papelDoUltimoQuadro
            ?.let { if (temInicio && it == PR.QUADRO_INICIAL) PR.CLIMA else it }
        // Continua e corta: o fim do vídeo anterior também vai, como vídeo de referência.
        val destinoDoFim = if (ligacao?.mandaOFimDoAnterior != true) null else if (paraPrevia) {
            File(activity.cacheDir, "quadros-do-estudio").apply { mkdirs() }.let { File(it, "previa-fim-do-anterior.mp4") }
        } else {
            File(activity.filesDir, AtividadePrincipalDoNavegadorChromebrothers.PASTA_DOS_VIDEOS_DE_REFERENCIA)
                .apply { mkdirs() }.let { File(it, "fim-do-anterior-${UUID.randomUUID().toString().take(12)}.mp4") }
        }
        comUltimoQuadroDoAnterior(primeiro, papelDoQuadro, refs, destinoDoFim) { todas, substituir, aviso, video ->
            val emSequencia = seq.size > 1
            val duracao = if (emSequencia) duracaoDoGerador(SQ.duracaoDoVideoMs(projeto, seq)) else duracaoDoGerador(pl)
            // O gerador só tem durações fixas: a sobra fica com o último plano (no prompt e na divisão).
            val duracoesNoVideo = SQ.duracoesNoVideo(projeto, seq, duracao * 1000L)
            val prompt = if (emSequencia) SQ.prompt(projeto, seq, comVideoDoAnterior = video != null, duracaoPedidaMs = duracao * 1000L)
            else LG.promptParaGerar(projeto, pl, comVideoDoAnterior = video != null)
            pronto(
                PedidoDoPlano(
                    id, primeiro.id, primeiro.titulo, prompt, duracao, proporcao,
                    referencias = todas, substituirReferencias = substituir, idioma = idioma, videoDoAnterior = video,
                    cortarOComeco = ligacao == com.chromebrothers.navegador.regras.LigacaoComOAnterior.CONTINUA_E_CORTA,
                    planosDaSequencia = if (emSequencia) seq.map { it.id }.zip(duracoesNoVideo) else emptyList(),
                ),
                aviso,
            )
        }
    }

    /**
     * Junta às [refs] do plano o último quadro do vídeo do plano anterior com o [papel] (null = não vai).
     * [fimDoVideo]: se não for null, o fim do vídeo anterior é recortado nesse arquivo (continua e corta).
     * [pronto] recebe (referências, que tomam o lugar de tudo o que estiver no gerador; substituir; aviso;
     * o fim do vídeo anterior, se deu).
     */
    private fun comUltimoQuadroDoAnterior(
        pl: com.chromebrothers.navegador.regras.PlanoDoProjetoDeVideo,
        papel: com.chromebrothers.navegador.regras.PapelDaReferencia?,
        refs: List<Triple<File, String, com.chromebrothers.navegador.regras.PapelDaReferencia>>?,
        fimDoVideo: File?,
        pronto: (List<Triple<File, String, com.chromebrothers.navegador.regras.PapelDaReferencia>>, Boolean, String?, File?) -> Unit,
    ) {
        val anterior = LG.anterior(projeto, pl.id)
        val clipe = anterior?.idDoVideo?.takeIf { it.isNotBlank() }
            ?.let { v -> projeto.clipes.firstOrNull { it.id == v } }?.takeIf { !it.ehImagem }
        // O gerador fica só com o que vem do plano: a lista vai sempre (mesmo vazia) e substitui tudo.
        if (papel == null || anterior == null) {
            pronto(refs.orEmpty(), true, null, null)
            return
        }
        if (clipe == null) {
            pronto(refs.orEmpty(), true, activity.getString(R.string.estudio_ligacao_anterior_sem_quadro), null)
            return
        }
        val nome = activity.getString(R.string.estudio_ligacao_nome_do_quadro, anterior.titulo)
        trabalho.execute {
            val quadro = ultimoQuadroDoClipe(clipe)
            val video = fimDoVideo?.let { destino ->
                runCatching {
                    destino.delete()
                    val inicio = (clipe.fimMs - LG.FIM_DO_ANTERIOR_MS).coerceAtLeast(clipe.inicioMs)
                    RecortadorDeTrechoDeVideoSemReencode(activity).recortarParaArquivo(clipe.uri, inicio, clipe.fimMs, destino)
                    destino.takeIf { it.isFile && it.length() > 0 }
                }.getOrNull() ?: run { destino.delete(); null }
            }
            principal.post {
                val aviso = when {
                    quadro == null -> activity.getString(R.string.estudio_ligacao_quadro_falhou)
                    fimDoVideo != null && video == null -> activity.getString(R.string.estudio_ligacao_fim_falhou)
                    else -> null
                }
                val extra = quadro?.let { listOf(Triple(it, nome, papel)) }.orEmpty()
                val todas = if (papel == PR.QUADRO_INICIAL) extra + refs.orEmpty() else refs.orEmpty() + extra
                pronto(todas, true, aviso, video)
            }
        }
    }

    // ---- ficha do plano: o que vai para o gerador ----

    private class FichaDoPlano(val modal: ModalEscuroDoNavegador) {
        var atualizar: (() -> Unit)? = null
        val aberto: Boolean get() = modal.aberto
    }

    private var fichaDoPlano: FichaDoPlano? = null

    /**
     * Uma janela com tudo o que o gerador vai receber deste plano, na ordem em que vai: o prompt final
     * (com ligação, elementos e o papel de cada imagem), as imagens numeradas, a duração e a proporção.
     * Cada parte tem o botão que muda ela; a ficha se refaz a cada mudança.
     */
    private fun abrirFichaDoPlano(pl0: com.chromebrothers.navegador.regras.PlanoDoProjetoDeVideo) {
        player?.pause()
        val idDoPlano = pl0.id
        val modal = ModalEscuroDoNavegador(activity, activity.getString(R.string.estudio_ficha_titulo, pl0.titulo), larguraDp = 900)
        val ficha = FichaDoPlano(modal)
        fichaDoPlano = ficha
        var quadroChave = false
        var versao = 0
        var rotularGerar: ((com.chromebrothers.navegador.regras.PlanoDoProjetoDeVideo) -> Unit)? = null

        val modos = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val resumo = TextView(activity).apply {
            setTextColor(Color.parseColor("#8A9099"))
            textSize = 13f
            setPadding(dp(4), 0, 0, 0)
        }
        modal.corpo.addView(modos, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        val conteudo = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        modal.corpo.addView(
            ScrollView(activity).apply { addView(conteudo) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (activity.resources.displayMetrics.heightPixels * 0.58f).toInt())
                .apply { topMargin = dp(8) },
        )

        fun cabecalho(titulo: String, botao: String? = null, aoTocar: (() -> Unit)? = null) {
            val linhaDoTitulo = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(14), 0, dp(6))
            }
            linhaDoTitulo.addView(
                TextView(activity).apply {
                    text = titulo
                    setTextColor(Color.parseColor("#E8B04A"))
                    textSize = 12f
                    letterSpacing = 0.06f
                    typeface = android.graphics.Typeface.DEFAULT_BOLD
                },
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
            )
            if (botao != null && aoTocar != null) linhaDoTitulo.addView(botaoDeTexto(botao) { aoTocar() })
            conteudo.addView(linhaDoTitulo)
        }

        fun texto(t: String, cor: String = "#C4C7CE", tamanho: Float = 14f) = TextView(activity).apply {
            text = t
            setTextColor(Color.parseColor(cor))
            textSize = tamanho
        }

        fun pintar(
            pl: com.chromebrothers.navegador.regras.PlanoDoProjetoDeVideo,
            pedido: PedidoDoPlano,
            aviso: String?,
            previa: ServicoDeGeracaoDeImagemViaMcpParaAColecaoDoChromebrothers.PreviaDaGeracao?,
            miniaturas: List<Bitmap?>,
        ) {
            conteudo.removeAllViews()
            val partes = mutableListOf<String>()
            if (!quadroChave) partes += "${pedido.duracaoS}s"
            partes += pedido.proporcao ?: activity.getString(R.string.estudio_ficha_proporcao_do_gerador)
            previa?.modelo?.takeIf { it.isNotBlank() }?.let { m ->
                partes += m + (previa.mcps.takeIf { it.isNotEmpty() }?.joinToString(", ", " (", ")") ?: "")
            }
            resumo.text = partes.joinToString(" · ")
            if (aviso != null) conteudo.addView(texto("⚠ $aviso", "#E8B04A", 13f).apply { setPadding(0, dp(6), 0, 0) })

            // Prompt final, exatamente como sai.
            cabecalho(
                activity.getString(if (quadroChave) R.string.estudio_ficha_prompt_do_quadro else R.string.estudio_ficha_prompt),
                activity.getString(R.string.estudio_descrever_plano),
            ) { pedirPlano(pl) }
            conteudo.addView(
                TextView(activity).apply {
                    text = previa?.prompt ?: pedido.descricao
                    setTextColor(Color.parseColor("#F4F7FB"))
                    textSize = 14f
                    setTextIsSelectable(true)
                    setPadding(dp(12), dp(10), dp(12), dp(10))
                    background = GradientDrawable().apply {
                        cornerRadius = 10f * d
                        setColor(Color.parseColor("#1B1E24"))
                        setStroke(dp(1), Color.parseColor("#3A3F48"))
                    }
                },
            )

            // Imagens, numeradas na ordem em que vão (o número bate com "Imagem de referência N" no prompt).
            val imagens = previa?.imagens.orEmpty()
            cabecalho(
                activity.getString(R.string.estudio_ficha_imagens, imagens.size),
                rotuloDoBotaoDeReferencias(pl),
            ) { abrirReferenciasDoPlano(pl) }
            if (imagens.isEmpty()) {
                conteudo.addView(texto(activity.getString(if (previa == null) R.string.estudio_ficha_calculando else R.string.estudio_ficha_sem_imagens)))
            } else {
                val fileira = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
                imagens.forEachIndexed { i, im ->
                    val coluna = LinearLayout(activity).apply {
                        orientation = LinearLayout.VERTICAL
                        gravity = Gravity.CENTER_HORIZONTAL
                    }
                    val quadro = android.widget.FrameLayout(activity)
                    quadro.addView(
                        ImageView(activity).apply {
                            scaleType = ImageView.ScaleType.CENTER_CROP
                            miniaturas.getOrNull(i)?.let { setImageBitmap(it) }
                            background = GradientDrawable().apply {
                                cornerRadius = 8f * d
                                setColor(Color.parseColor("#22262E"))
                            }
                            clipToOutline = true
                            outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
                        },
                        android.widget.FrameLayout.LayoutParams(dp(104), dp(104)),
                    )
                    quadro.addView(
                        TextView(activity).apply {
                            text = (i + 1).toString()
                            setTextColor(Color.WHITE)
                            textSize = 12f
                            typeface = android.graphics.Typeface.DEFAULT_BOLD
                            setPadding(dp(7), dp(1), dp(7), dp(1))
                            background = GradientDrawable().apply {
                                cornerRadius = 9f * d
                                setColor(Color.parseColor("#B8000000"))
                            }
                        },
                        android.widget.FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                            .apply { leftMargin = dp(4); topMargin = dp(4) },
                    )
                    coluna.addView(quadro)
                    val rotulo = when {
                        im.video && im.elemento.isBlank() -> activity.getString(R.string.estudio_ficha_fim_do_anterior)
                        im.video -> activity.getString(R.string.estudio_ficha_video_do_elemento, im.elemento)
                        im.elemento.isNotBlank() -> "@" + im.elemento
                        im.papel != null -> im.papel.emoji + " " + im.papel.rotulo
                        im.doGerador -> activity.getString(R.string.estudio_ficha_do_gerador)
                        else -> activity.getString(R.string.estudio_referencia_imagem)
                    }
                    coluna.addView(
                        texto(rotulo, "#C5CAD3", 12f).apply {
                            maxLines = 1
                            ellipsize = android.text.TextUtils.TruncateAt.END
                            gravity = Gravity.CENTER_HORIZONTAL
                            setPadding(0, dp(4), 0, 0)
                        },
                        LinearLayout.LayoutParams(dp(104), ViewGroup.LayoutParams.WRAP_CONTENT),
                    )
                    fileira.addView(coluna, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(10) })
                }
                conteudo.addView(HorizontalScrollView(activity).apply { isHorizontalScrollBarEnabled = false; addView(fileira) })
            }

            // Ligação com o anterior.
            val ligacao = LG.efetiva(projeto, pl)
            if (ligacao == null) {
                cabecalho(activity.getString(R.string.estudio_ficha_ligacao))
                conteudo.addView(texto(activity.getString(R.string.estudio_ficha_primeiro_plano)))
            } else {
                cabecalho(activity.getString(R.string.estudio_ficha_ligacao), activity.getString(R.string.estudio_ficha_trocar)) { escolherLigacao(pl) }
                conteudo.addView(texto(rotuloDaLigacao(pl), "#F4F7FB", 15f))
                conteudo.addView(texto(ligacao.explicacao, "#8A9099", 12f))
            }

            // Sequência: os planos que saem do mesmo vídeo.
            if (!quadroChave) {
                val seq = SQ.daSequencia(projeto, pl)
                val maximoMs = projeto.duracaoMaximaS * 1000L
                cabecalho(activity.getString(R.string.estudio_ficha_sequencia))
                if (seq.size > 1) {
                    val inicios = SQ.inicios(seq, SQ.comContinuacao(projeto, seq))
                    // Os tempos são os do vídeo pedido ao gerador (durações fixas: a sobra fica com o último plano).
                    val pedidoS = duracaoDoGerador(SQ.duracaoDoVideoMs(projeto, seq))
                    val duracoes = SQ.duracoesNoVideo(projeto, seq, pedidoS * 1000L)
                    seq.forEachIndexed { k, s ->
                        val marca = if (s.id == pl.id) "▶ " else "   "
                        conteudo.addView(texto(
                            marca + activity.getString(
                                R.string.estudio_ficha_sequencia_item, k + 1, inicios[k] / 1000.0, (inicios[k] + duracoes[k]) / 1000.0,
                                s.titulo.ifBlank { activity.getString(R.string.estudio_plano_sem_descricao) },
                            ),
                            if (s.id == pl.id) "#F4F7FB" else "#C4C7CE", 13f,
                        ))
                    }
                    conteudo.addView(texto(
                        activity.getString(R.string.estudio_ficha_sequencia_total, pedidoS.toDouble(), projeto.duracaoMaximaS),
                        "#8A9099", 12f,
                    ))
                    if (SQ.duracaoDoVideoMs(projeto, seq) > maximoMs) {
                        conteudo.addView(texto(activity.getString(R.string.estudio_ficha_sequencia_passa_do_limite, projeto.duracaoMaximaS), "#FFB74D", 12f))
                    }
                } else {
                    conteudo.addView(texto(activity.getString(R.string.estudio_ficha_sequencia_sozinho, projeto.duracaoMaximaS), "#8A9099", 12f))
                }
                val botoes = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
                val prox = SQ.proximo(projeto, pl)
                if (prox != null) {
                    val cabe = SQ.duracaoDoVideoMs(projeto, seq + SQ.daSequencia(projeto, prox)) <= maximoMs
                    botoes.addView(botaoDeTexto(activity.getString(R.string.estudio_ficha_juntar_com_o_proximo)) {
                        val novo = SQ.juntarComOProximo(projeto, pl.id, maximoMs, "s-" + novoIdDeClipe())
                        if (novo == null) {
                            Toast.makeText(activity, activity.getString(R.string.estudio_ficha_sequencia_nao_cabe, projeto.duracaoMaximaS), Toast.LENGTH_LONG).show()
                        } else {
                            aplicar(novo)
                        }
                    }.apply { alpha = if (cabe) 1f else 0.45f })
                }
                if (seq.size > 1) {
                    botoes.addView(botaoDeTexto(activity.getString(R.string.estudio_ficha_separar_da_sequencia)) {
                        aplicar(SQ.separar(projeto, pl.id, "s-" + novoIdDeClipe()))
                    })
                }
                if (botoes.childCount > 0) conteudo.addView(HorizontalScrollView(activity).apply { isHorizontalScrollBarEnabled = false; addView(botoes) })
            }

            // Som e idioma do filme (valem para todos os planos do projeto).
            cabecalho(activity.getString(R.string.estudio_ficha_som_e_idioma))
            val opcoes = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            listOf("pt" to R.string.estudio_ficha_idioma_pt, "en" to R.string.estudio_ficha_idioma_en).forEach { (codigo, rotulo) ->
                opcoes.addView(botaoDeTexto(activity.getString(rotulo), destaque = projeto.idioma == codigo) {
                    if (projeto.idioma != codigo) {
                        mudarSemDesfazer(projeto.copy(idioma = codigo, roteiro = projeto.roteiro?.copy(idioma = codigo)))
                    }
                })
            }
            if (!quadroChave) {
                opcoes.addView(botaoDeTexto(
                    activity.getString(if (projeto.semMusica) R.string.estudio_ficha_sem_musica_sim else R.string.estudio_ficha_sem_musica_nao),
                    destaque = projeto.semMusica,
                ) { mudarSemDesfazer(projeto.copy(semMusica = !projeto.semMusica)) })
            }
            conteudo.addView(HorizontalScrollView(activity).apply { isHorizontalScrollBarEnabled = false; addView(opcoes) })
            if (!quadroChave) {
                // Duração máxima por geração (limite das sequências).
                val maximos = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
                SQ.DURACOES_MAXIMAS_S.forEach { s ->
                    maximos.addView(botaoDeTexto(activity.getString(R.string.estudio_ficha_ate_segundos, s), destaque = projeto.duracaoMaximaS == s) {
                        if (projeto.duracaoMaximaS != s) mudarSemDesfazer(projeto.copy(duracaoMaximaS = s))
                    })
                }
                conteudo.addView(HorizontalScrollView(activity).apply { isHorizontalScrollBarEnabled = false; addView(maximos) },
                    LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(6) })
                val modelo = previa?.modelo.orEmpty()
                SQ.duracaoMaximaDoModelo(modelo)?.let { maximo ->
                    conteudo.addView(texto(activity.getString(R.string.estudio_ficha_modelo_faz_ate, modelo, maximo), "#81C995", 12f).apply { setPadding(0, dp(4), 0, 0) })
                }
            }
            conteudo.addView(texto(activity.getString(R.string.estudio_ficha_som_e_idioma_nota), "#8A9099", 12f).apply { setPadding(0, dp(4), 0, 0) })

            // Quadro inicial (o quadro-chave).
            cabecalho(activity.getString(R.string.estudio_ficha_quadro_inicial))
            val inicio = pl.referencias.firstOrNull { !it.ehElemento && it.papel == PR.QUADRO_INICIAL }
            conteudo.addView(
                texto(
                    if (inicio != null) activity.getString(R.string.estudio_ficha_com_quadro_inicial, inicio.nome.ifBlank { activity.getString(R.string.estudio_referencia_imagem) })
                    else activity.getString(R.string.estudio_ficha_sem_quadro_inicial),
                ),
            )

            // Takes.
            if (pl.takes.isNotEmpty()) {
                cabecalho(activity.getString(R.string.estudio_ficha_takes), activity.getString(R.string.estudio_ficha_abrir)) { abrirTakes(pl) }
                conteudo.addView(
                    texto(
                        if (pl.takesNovos > 0) activity.getString(R.string.estudio_takes_com_novos, pl.takes.size, pl.takesNovos)
                        else activity.getString(R.string.estudio_takes_contagem, pl.takes.size),
                    ),
                )
            }

            conteudo.addView(texto(activity.getString(R.string.estudio_ficha_nota), "#6B7280", 12f).apply { setPadding(0, dp(16), 0, dp(4)) })
        }

        fun montar() {
            val pl = P.plano(projeto, idDoPlano) ?: run { modal.fechar(); return }
            rotularGerar?.invoke(pl)
            modos.removeAllViews()
            listOf(false to R.string.estudio_ficha_modo_video, true to R.string.estudio_ficha_modo_quadro).forEach { (q, rotulo) ->
                val marcado = q == quadroChave
                modos.addView(
                    TextView(activity).apply {
                        text = activity.getString(rotulo)
                        textSize = 13f
                        setTextColor(Color.parseColor(if (marcado) "#121418" else "#C5CAD3"))
                        setPadding(dp(14), dp(6), dp(14), dp(6))
                        background = GradientDrawable().apply {
                            cornerRadius = 14f * d
                            setColor(Color.parseColor(if (marcado) "#E8B04A" else "#22262E"))
                        }
                        setOnClickListener {
                            if (quadroChave != q) {
                                quadroChave = q
                                montar()
                            }
                        }
                    },
                    LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(6) },
                )
            }
            modos.addView(resumo, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            val minha = ++versao
            montarPedido(pl, quadroChave, paraPrevia = true) { pedido, aviso ->
                if (minha != versao || !modal.aberto) return@montarPedido
                pintar(pl, pedido, aviso, null, emptyList())
                trabalho.execute {
                    val previa = runCatching { aoPreverPlano(pedido) }.getOrNull()
                    val miniaturas = previa?.imagens.orEmpty().map { decodificarReduzida(it.bytes, 200) }
                    principal.post {
                        if (minha != versao || !modal.aberto) return@post
                        val atual = P.plano(projeto, idDoPlano) ?: return@post
                        pintar(atual, pedido, aviso, previa, miniaturas)
                    }
                }
            }
        }

        ficha.atualizar = { montar() }
        modal.botao(activity.getString(R.string.estudio_fechar))
        modal.botao(activity.getString(R.string.estudio_quadro_chave)) { P.plano(projeto, idDoPlano)?.let { gerarQuadroChave(it) } }
        val botaoGerar = modal.botao(
            activity.getString(if (pl0.temVideo) R.string.estudio_gerar_outro_take else R.string.estudio_gerar_plano),
            ModalEscuroDoNavegador.Botao.PRINCIPAL,
        ) { P.plano(projeto, idDoPlano)?.let { gerarPlano(it) } }
        rotularGerar = { pl ->
            botaoGerar.text = activity.getString(
                when {
                    SQ.emSequencia(projeto, pl) -> R.string.estudio_gerar_sequencia
                    pl.temVideo -> R.string.estudio_gerar_outro_take
                    else -> R.string.estudio_gerar_plano
                },
            )
        }
        modal.aoFechar {
            versao++
            if (fichaDoPlano === ficha) fichaDoPlano = null
        }
        modal.mostrar()
        montar()
    }

    private fun decodificarReduzida(bytes: ByteArray, lado: Int): Bitmap? = runCatching {
        val limites = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, limites)
        var amostra = 1
        while (limites.outWidth / (amostra * 2) >= lado && limites.outHeight / (amostra * 2) >= lado) amostra *= 2
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = amostra })
    }.getOrNull()

    // ---- ligação com o plano anterior ----

    private val LG = com.chromebrothers.navegador.regras.LigacaoEntreOsPlanos

    private fun rotuloDaLigacao(pl: com.chromebrothers.navegador.regras.PlanoDoProjetoDeVideo): String {
        val l = LG.efetiva(projeto, pl) ?: return ""
        return "${l.emoji} ${l.rotulo}" + (pl.enquadramento?.let { " · ${it.rotulo}" } ?: "")
    }

    /** Último quadro do trecho usado do clipe, em JPEG no cache. Fora da thread principal. */
    private fun ultimoQuadroDoClipe(c: ClipeDoProjetoDeVideo): File? {
        val bmp = runCatching { lerQuadroDoArquivo(c.uri, (c.fimMs - 60).coerceAtLeast(c.inicioMs)) }.getOrNull() ?: return null
        return try {
            val pasta = File(activity.cacheDir, "quadros-do-estudio").apply { mkdirs() }
            File(pasta, "ultimo-${c.id}-${System.currentTimeMillis()}.jpg").also { f ->
                f.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 92, it) }
            }
        } catch (_: Exception) {
            null
        } finally {
            bmp.recycle()
        }
    }

    private fun escolherLigacao(pl0: com.chromebrothers.navegador.regras.PlanoDoProjetoDeVideo) {
        val idDoPlano = pl0.id
        val anterior = LG.anterior(projeto, idDoPlano) ?: return
        val modal = ModalEscuroDoNavegador(activity, activity.getString(R.string.estudio_ligacao_titulo, pl0.titulo), larguraDp = 900)
        modal.mensagem(
            activity.getString(
                if (anterior.temVideo) R.string.estudio_ligacao_anterior_com_video else R.string.estudio_ligacao_anterior_sem_video,
                anterior.titulo.ifBlank { activity.getString(R.string.estudio_plano_sem_descricao) },
            ),
        )
        val conteudo = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        modal.corpo.addView(
            ScrollView(activity).apply { addView(conteudo) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) },
        )

        fun montar() {
            conteudo.removeAllViews()
            val pl = P.plano(projeto, idDoPlano) ?: run { modal.fechar(); return }
            val atual = pl.ligacao ?: com.chromebrothers.navegador.regras.LigacaoComOAnterior.PADRAO
            com.chromebrothers.navegador.regras.LigacaoComOAnterior.entries.forEach { l ->
                val marcada = l == atual
                val item = LinearLayout(activity).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(dp(12), dp(8), dp(12), dp(8))
                    background = GradientDrawable().apply {
                        cornerRadius = 10f * d
                        setColor(Color.parseColor(if (marcada) "#3A3320" else "#1C2028"))
                        if (marcada) setStroke(dp(2), Color.parseColor("#E8B04A"))
                    }
                    setOnClickListener {
                        aplicar(P.definirLigacao(projeto, idDoPlano, l, pl.enquadramento))
                        montar()
                    }
                }
                item.addView(
                    TextView(activity).apply {
                        text = "${l.emoji}  ${l.rotulo}" +
                            if (l == com.chromebrothers.navegador.regras.LigacaoComOAnterior.PADRAO) activity.getString(R.string.estudio_ligacao_padrao) else ""
                        setTextColor(Color.parseColor("#F4F7FB"))
                        textSize = 15f
                    },
                )
                item.addView(
                    TextView(activity).apply {
                        text = l.explicacao
                        setTextColor(Color.parseColor("#8A9099"))
                        textSize = 12f
                    },
                )
                conteudo.addView(item, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(6) })
            }
            conteudo.addView(
                TextView(activity).apply {
                    setText(R.string.estudio_enquadramento)
                    setTextColor(Color.parseColor("#C4C7CE"))
                    textSize = 14f
                    setPadding(0, dp(10), 0, dp(6))
                },
            )
            val fileira = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
            val opcoes = listOf<com.chromebrothers.navegador.regras.EnquadramentoDoPlano?>(null) +
                com.chromebrothers.navegador.regras.EnquadramentoDoPlano.entries
            opcoes.forEach { e ->
                val marcado = e == pl.enquadramento
                fileira.addView(
                    TextView(activity).apply {
                        text = e?.rotulo ?: activity.getString(R.string.estudio_enquadramento_livre)
                        textSize = 13f
                        setTextColor(Color.parseColor(if (marcado) "#121418" else "#C5CAD3"))
                        setPadding(dp(12), dp(6), dp(12), dp(6))
                        background = GradientDrawable().apply {
                            cornerRadius = 14f * d
                            setColor(Color.parseColor(if (marcado) "#E8B04A" else "#22262E"))
                        }
                        setOnClickListener {
                            aplicar(P.definirLigacao(projeto, idDoPlano, pl.ligacao ?: atual, e))
                            montar()
                        }
                    },
                    LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(6) },
                )
            }
            conteudo.addView(HorizontalScrollView(activity).apply { isHorizontalScrollBarEnabled = false; addView(fileira) })
        }

        montar()
        modal.botao(activity.getString(R.string.estudio_fechar), ModalEscuroDoNavegador.Botao.PRINCIPAL)
        modal.mostrar()
    }

    // ---- referências do plano (com papel) ----


    private fun pastaDasReferenciasDoPlano(): File? = idDoProjeto?.let { gravacaoDosProjetos.pastaDasReferencias(it) }

    /** Arquivo de uma referência do plano (só o nome dentro da pasta do projeto: nada de caminho vindo do texto). */
    private fun arquivoDaReferencia(r: com.chromebrothers.navegador.regras.ReferenciaDoPlano): File? =
        r.arquivo.takeIf { it.isNotBlank() }?.let { nome -> pastaDasReferenciasDoPlano()?.let { File(it, File(nome).name) } }?.takeIf { it.isFile }

    /** Copia [origem] para a pasta de referências do projeto; devolve o nome do arquivo. Fora da thread principal. */
    private fun guardarArquivoDeReferencia(origem: File): String? = runCatching {
        val pasta = pastaDasReferenciasDoPlano()?.apply { mkdirs() } ?: return null
        val ext = origem.extension.lowercase().takeIf { it in setOf("jpg", "jpeg", "png", "webp") } ?: "jpg"
        val nome = "ref-" + UUID.randomUUID().toString().take(12) + "." + ext
        origem.copyTo(File(pasta, nome))
        nome
    }.getOrNull()

    private fun rotuloDoBotaoDeReferencias(pl: com.chromebrothers.navegador.regras.PlanoDoProjetoDeVideo): String {
        val icones = com.chromebrothers.navegador.regras.PapeisDasReferencias.icones(pl.referencias)
        return activity.getString(R.string.estudio_referencias_do_plano) + if (icones.isEmpty()) "" else " $icones"
    }

    /** Referências que vão para o gerador (arquivos; o quadro inicial primeiro); null = o plano não tem nenhuma. */
    /** Referências de todos os planos da sequência, sem repetir; só o primeiro leva quadro inicial. */
    private fun referenciasDaSequencia(seq: List<com.chromebrothers.navegador.regras.PlanoDoProjetoDeVideo>) =
        seq.flatMapIndexed { k, pl ->
            referenciasParaGerar(pl).orEmpty().filter { k == 0 || it.third != PR.QUADRO_INICIAL }
        }.distinctBy { it.first.absolutePath }.ifEmpty { null }

    private fun referenciasParaGerar(pl: com.chromebrothers.navegador.regras.PlanoDoProjetoDeVideo) =
        if (pl.referencias.isEmpty()) null else pl.referencias
            .filterNot { it.ehElemento }
            .sortedBy { if (it.papel == PR.QUADRO_INICIAL) 0 else 1 }
            .mapNotNull { r -> arquivoDaReferencia(r)?.let { Triple(it, r.nome, r.papel) } }

    private fun abrirReferenciasDoPlano(pl0: com.chromebrothers.navegador.regras.PlanoDoProjetoDeVideo) {
        player?.pause()
        val idDoPlano = pl0.id
        val modal = ModalEscuroDoNavegador(activity, activity.getString(R.string.estudio_referencias_titulo, pl0.titulo), larguraDp = 900)
        modal.mensagem(activity.getString(R.string.estudio_referencias_explicacao))
        val lista = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        modal.corpo.addView(
            ScrollView(activity).apply { addView(lista) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (activity.resources.displayMetrics.heightPixels * 0.5f).toInt())
                .apply { topMargin = dp(8) },
        )
        val elementos = runCatching { ElementosDeGeracaoGuardadosNoAparelho(activity.filesDir) }.getOrNull()
        val miniaturas = mutableMapOf<String, Bitmap?>()

        fun chip(texto: String, marcado: Boolean, aoTocar: (() -> Unit)?) = TextView(activity).apply {
            text = texto
            textSize = 12f
            setTextColor(Color.parseColor(if (marcado) "#121418" else "#C5CAD3"))
            setPadding(dp(10), dp(4), dp(10), dp(4))
            background = GradientDrawable().apply {
                cornerRadius = 12f * d
                setColor(Color.parseColor(if (marcado) "#E8B04A" else "#22262E"))
            }
            if (aoTocar != null) setOnClickListener { aoTocar() }
        }

        fun montar() {
            lista.removeAllViews()
            val pl = P.plano(projeto, idDoPlano) ?: run { modal.fechar(); return }
            if (pl.referencias.isEmpty()) lista.addView(textoDaLista(activity.getString(R.string.estudio_referencias_vazio)))
            pl.referencias.forEach { r ->
                val item = LinearLayout(activity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(10), dp(8), dp(10), dp(8))
                    background = GradientDrawable().apply {
                        cornerRadius = 12f * d
                        setColor(Color.parseColor("#1C2028"))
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
                item.addView(imagem, LinearLayout.LayoutParams(dp(72), dp(72)))
                val coluna = LinearLayout(activity).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(dp(12), 0, dp(8), 0)
                }
                coluna.addView(
                    TextView(activity).apply {
                        text = if (r.ehElemento) "@${r.token}" else r.nome.ifBlank { activity.getString(R.string.estudio_referencia_imagem) }
                        setTextColor(Color.parseColor("#F4F7FB"))
                        textSize = 14f
                        maxLines = 1
                        ellipsize = android.text.TextUtils.TruncateAt.END
                    },
                )
                coluna.addView(
                    TextView(activity).apply {
                        text = if (r.ehElemento) activity.getString(R.string.estudio_referencia_de_elemento, r.papel.emoji + " " + r.papel.rotulo)
                        else r.papel.instrucao.replaceFirstChar { it.uppercase() }
                        setTextColor(Color.parseColor("#8A9099"))
                        textSize = 12f
                        maxLines = 2
                        setPadding(0, dp(2), 0, dp(6))
                    },
                )
                if (!r.ehElemento) {
                    // O papel de uma imagem: um toque troca.
                    val papeis = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
                    PR.entries.forEach { papel ->
                        papeis.addView(
                            chip(papel.emoji + " " + papel.rotulo, papel == r.papel) {
                                aplicar(P.mudarPapel(projeto, idDoPlano, r.id, papel))
                                montar()
                            },
                            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(6) },
                        )
                    }
                    coluna.addView(HorizontalScrollView(activity).apply { isHorizontalScrollBarEnabled = false; addView(papeis) })
                }
                item.addView(coluna, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                item.addView(botaoDeTexto(activity.getString(R.string.estudio_referencia_tirar)) {
                    aplicar(P.removerReferencia(projeto, idDoPlano, r.id))
                    montar()
                })
                lista.addView(item, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(8) })
                val chave = r.id
                if (miniaturas.containsKey(chave)) {
                    miniaturas[chave]?.let { imagem.setImageBitmap(it) }
                } else {
                    trabalho.execute {
                        val arquivo = if (r.ehElemento) {
                            elementos?.listar()?.firstOrNull { it.token == r.token }?.imagens?.firstOrNull()?.let { elementos.arquivoDoQuadro(it) }
                        } else {
                            arquivoDaReferencia(r)
                        }
                        val bmp = arquivo?.takeIf { it.isFile }?.let { decodificarReduzida(it, 160) }
                        principal.post {
                            miniaturas[chave] = bmp
                            if (modal.aberto && bmp != null) imagem.setImageBitmap(bmp)
                        }
                    }
                }
            }
        }

        fun adicionar(ref: com.chromebrothers.navegador.regras.ReferenciaDoPlano) {
            aplicar(P.adicionarReferencia(projeto, idDoPlano, ref))
            montar()
        }

        fun adicionarArquivo(origem: () -> File?, papel: com.chromebrothers.navegador.regras.PapelDaReferencia, nome: String) {
            trabalho.execute {
                val nomeDoArquivo = origem()?.let { guardarArquivoDeReferencia(it) }
                principal.post {
                    if (nomeDoArquivo == null) {
                        Toast.makeText(activity, R.string.estudio_referencia_nao_deu, Toast.LENGTH_SHORT).show()
                        return@post
                    }
                    adicionar(
                        com.chromebrothers.navegador.regras.ReferenciaDoPlano(
                            "r-" + UUID.randomUUID().toString().take(8), papel, arquivo = nomeDoArquivo, nome = nome,
                        ),
                    )
                }
            }
        }

        montar()
        modal.botao(activity.getString(R.string.estudio_referencia_mais_elemento), fecha = false) {
            escolherElementoParaOPlano(elementos) { e ->
                adicionar(
                    com.chromebrothers.navegador.regras.ReferenciaDoPlano(
                        "r-" + UUID.randomUUID().toString().take(8), PR.doTipoDoElemento(e.tipo), token = e.token, nome = e.nome,
                    ),
                )
            }
        }
        modal.botao(activity.getString(R.string.estudio_referencia_mais_imagem), fecha = false) {
            escolherImagemParaOPlano { c ->
                adicionarArquivo({ Uri.parse(c.uri).path?.let { File(it) }?.takeIf { it.isFile } }, PR.PERSONAGEM, c.titulo.take(60))
            }
        }
        modal.botao(activity.getString(R.string.estudio_referencia_mais_quadro), fecha = false) {
            val ms = linha.posicaoMs
            adicionarArquivo(
                { capturarQuadroEmArquivo(ms) },
                PR.CLIMA,
                activity.getString(R.string.estudio_referencia_quadro_em, String.format(Locale("pt", "BR"), "%.1f s", ms / 1000f)),
            )
        }
        modal.botao(activity.getString(R.string.estudio_fechar), ModalEscuroDoNavegador.Botao.PRINCIPAL)
        modal.mostrar()
    }

    private fun escolherElementoParaOPlano(
        repo: ElementosDeGeracaoGuardadosNoAparelho?,
        aoEscolher: (ElementosDeGeracaoGuardadosNoAparelho.Elemento) -> Unit,
    ) {
        val modal = ModalEscuroDoNavegador(activity, activity.getString(R.string.estudio_referencia_mais_elemento), larguraDp = 900)
        val lista = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        modal.corpo.addView(
            ScrollView(activity).apply { addView(lista) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (activity.resources.displayMetrics.heightPixels * 0.55f).toInt()),
        )
        val todos = runCatching { repo?.listar() }.getOrNull().orEmpty()
        if (todos.isEmpty()) lista.addView(textoDaLista(activity.getString(R.string.estudio_referencia_sem_elementos)))
        todos.forEach { e ->
            val linhaDoItem = linhaDeEscolha(
                "@${e.token}",
                com.chromebrothers.navegador.regras.ElementosDeGeracaoNoPrompt.rotuloDoTipo(e.tipo) +
                    (e.descricao.takeIf { it.isNotBlank() }?.let { " · $it" } ?: ""),
            ) {
                modal.fechar()
                aoEscolher(e)
            }
            lista.addView(linhaDoItem.first)
            trabalho.execute {
                val bmp = e.imagens.firstOrNull()?.let { repo?.arquivoDoQuadro(it) }?.takeIf { it.isFile }?.let { decodificarReduzida(it, 160) }
                principal.post { if (bmp != null && modal.aberto) linhaDoItem.second.setImageBitmap(bmp) }
            }
        }
        modal.botao(activity.getString(R.string.estudio_fechar), ModalEscuroDoNavegador.Botao.PRINCIPAL)
        modal.mostrar()
    }

    private fun escolherImagemParaOPlano(aoEscolher: (Candidato) -> Unit) {
        val modal = ModalEscuroDoNavegador(activity, activity.getString(R.string.estudio_referencia_mais_imagem), larguraDp = 900)
        val lista = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        modal.corpo.addView(
            ScrollView(activity).apply { addView(lista) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (activity.resources.displayMetrics.heightPixels * 0.55f).toInt()),
        )
        val imagens = imagensCandidatas()
        if (imagens.isEmpty()) lista.addView(textoDaLista(activity.getString(R.string.estudio_referencia_sem_imagens)))
        imagens.forEach { c ->
            val linhaDoItem = linhaDeEscolha(c.titulo, null) {
                modal.fechar()
                aoEscolher(c)
            }
            lista.addView(linhaDoItem.first)
            trabalho.execute {
                val bmp = c.miniatura?.takeIf { it.isFile }?.let { decodificarReduzida(it, 160) }
                principal.post { if (bmp != null && modal.aberto) linhaDoItem.second.setImageBitmap(bmp) }
            }
        }
        modal.botao(activity.getString(R.string.estudio_fechar), ModalEscuroDoNavegador.Botao.PRINCIPAL)
        modal.mostrar()
    }

    /** Aviso dentro de uma lista (o `mensagem` do modal já entra no corpo dele). */
    private fun textoDaLista(texto: String) = TextView(activity).apply {
        text = texto
        setTextColor(Color.parseColor("#C4C7CE"))
        textSize = 15f
        setPadding(0, dp(8), 0, dp(8))
    }

    /** Linha de lista com miniatura (preenchida depois), título e subtítulo. */
    private fun linhaDeEscolha(titulo: String, subtitulo: String?, aoTocar: () -> Unit): Pair<View, ImageView> {
        val linhaDoItem = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(6), 0, dp(6))
            val toque = android.util.TypedValue()
            activity.theme.resolveAttribute(android.R.attr.selectableItemBackground, toque, true)
            setBackgroundResource(toque.resourceId)
            setOnClickListener { aoTocar() }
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
        linhaDoItem.addView(imagem, LinearLayout.LayoutParams(dp(64), dp(64)))
        val coluna = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), 0, 0, 0)
        }
        coluna.addView(
            TextView(activity).apply {
                text = titulo
                setTextColor(Color.parseColor("#F4F7FB"))
                textSize = 14f
                maxLines = 2
                ellipsize = android.text.TextUtils.TruncateAt.END
            },
        )
        if (subtitulo != null) {
            coluna.addView(
                TextView(activity).apply {
                    text = subtitulo
                    setTextColor(Color.parseColor("#8A9099"))
                    textSize = 12f
                    maxLines = 2
                    ellipsize = android.text.TextUtils.TruncateAt.END
                },
            )
        }
        linhaDoItem.addView(coluna, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        return linhaDoItem to imagem
    }

    // ---- takes do plano ----

    /** A janela de takes aberta (atualiza quando chega take novo). */
    private class JanelaDeTakes(val modal: ModalEscuroDoNavegador) {
        var atualizar: (() -> Unit)? = null
        val aberto: Boolean get() = modal.aberto
    }

    private var janelaDeTakes: JanelaDeTakes? = null

    /** Uma referência usada num take: o arquivo para mostrar (o quadro, se for vídeo). */
    private data class RefDoTake(
        val miniatura: File,
        val ehVideo: Boolean,
        val nome: String,
        val papel: com.chromebrothers.navegador.regras.PapelDaReferencia? = null,
    )

    /** Registro do catálogo da biblioteca (ele guarda `file:/…`; a lista do Estúdio usa `file:///…`). */
    private fun registroDoCatalogo(uri: String): com.chromebrothers.navegador.regras.RegistroDaMidiaNoCatalogo? {
        CatalogoDaMidiaNoAparelho.iniciar(activity)
        CatalogoDaMidiaNoAparelho.registro(uri)?.let { return it }
        val caminho = runCatching { Uri.parse(uri).takeIf { it.scheme == "file" }?.path }.getOrNull() ?: return null
        return CatalogoDaMidiaNoAparelho.registro(File(caminho).toURI().toString())
            ?: CatalogoDaMidiaNoAparelho.registro(Uri.fromFile(File(caminho)).toString())
    }

    /** Referências do take: pela receita da geração; senão, pelo catálogo da biblioteca. */
    private fun refsDoTake(t: com.chromebrothers.navegador.regras.TakeDoPlano): List<RefDoTake> = runCatching {
        val registro = registroDoCatalogo(t.uri)
        val guardadas = ReceitasDeGeracaoMcpGuardadasNoAparelho(activity)
        val idDaReceita = t.idDaReceita.ifBlank { registro?.receita.orEmpty() }
        val receita = idDaReceita.takeIf { it.isNotBlank() }?.let { guardadas.obter(it) }
        if (receita != null) {
            receita.refs.filterNot { it.ehAudio }.mapNotNull { r ->
                val arquivo = (if (r.ehVideo) guardadas.arquivoDaRef(r.nomeDoQuadro) else guardadas.arquivoDaRef(r.nomeDoArquivo))
                    ?: return@mapNotNull null
                RefDoTake(arquivo, r.ehVideo, r.nome.ifBlank { arquivo.name }, com.chromebrothers.navegador.regras.PapelDaReferencia.de(r.papel))
            }
        } else {
            registro?.refs.orEmpty().mapNotNull { nome ->
                val absoluto = File(nome)
                val arquivo = if (absoluto.isAbsolute) absoluto else File(File(activity.filesDir, "refs-de-geracao-da-biblioteca"), nome)
                arquivo.takeIf { it.isFile }?.let { RefDoTake(it, false, it.name) }
            }
        }
    }.getOrDefault(emptyList())

    /** Todos os vídeos já feitos para o plano: ver, escolher qual entra, gerar mais. */
    private fun abrirTakes(pl0: com.chromebrothers.navegador.regras.PlanoDoProjetoDeVideo) {
        player?.pause()
        val idDoPlano = pl0.id
        val modal = ModalEscuroDoNavegador(activity, activity.getString(R.string.estudio_takes_do_plano, pl0.titulo), larguraDp = 900)
        val janela = JanelaDeTakes(modal)
        janelaDeTakes = janela
        val altura = activity.resources.displayMetrics.heightPixels

        // Prévia do take escolhido.
        val previa = android.widget.VideoView(activity)
        val caixaDaPrevia = FrameLayout(activity).apply {
            setBackgroundColor(Color.BLACK)
            addView(previa, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.CENTER))
        }
        modal.corpo.addView(caixaDaPrevia, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (altura * 0.28f).toInt()))
        previa.setOnPreparedListener { mp -> mp.isLooping = true; previa.start() }
        previa.setOnErrorListener { _, _, _ -> true }
        var emPrevia: String? = null
        val novosNaJanela = mutableSetOf<String>()
        fun mostrar(uri: String) {
            if (emPrevia == uri) return
            emPrevia = uri
            runCatching { previa.setVideoURI(Uri.parse(uri)) }
        }

        val lista = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        val rolagem = ScrollView(activity).apply { addView(lista) }
        modal.corpo.addView(rolagem, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (altura * 0.36f).toInt()).apply { topMargin = dp(10) })
        val formatoDaData = SimpleDateFormat("dd/MM HH:mm", Locale("pt", "BR"))

        fun selo(texto: String, cor: String) = TextView(activity).apply {
            text = texto
            textSize = 11f
            setTextColor(Color.parseColor("#121418"))
            setPadding(dp(8), dp(2), dp(8), dp(2))
            background = GradientDrawable().apply {
                cornerRadius = 10f * d
                setColor(Color.parseColor(cor))
            }
        }

        fun montar() {
            lista.removeAllViews()
            val pl = P.plano(projeto, idDoPlano) ?: run { modal.fechar(); return }
            val emUso = P.takeEmUso(projeto, pl)
            if (pl.takes.isEmpty()) {
                lista.addView(textoDaLista(activity.getString(R.string.estudio_takes_vazio)))
            }
            // Mais novo primeiro.
            pl.takes.sortedByDescending { it.criadoEmMs }.forEach { t ->
                val usado = emUso?.id == t.id
                val item = LinearLayout(activity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    setPadding(dp(10), dp(10), dp(10), dp(10))
                    background = GradientDrawable().apply {
                        cornerRadius = 12f * d
                        setColor(Color.parseColor(if (emPrevia == t.uri) "#2A3140" else "#1C2028"))
                        if (usado) setStroke(dp(2), Color.parseColor("#E8B04A"))
                    }
                    setOnClickListener { mostrar(t.uri); montar() }
                }
                val miniatura = ImageView(activity).apply {
                    scaleType = ImageView.ScaleType.CENTER_CROP
                    background = GradientDrawable().apply {
                        cornerRadius = 6f * d
                        setColor(Color.parseColor("#22262E"))
                    }
                    clipToOutline = true
                    outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
                }
                item.addView(miniatura, LinearLayout.LayoutParams(dp(144), dp(81)))
                val coluna = LinearLayout(activity).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(dp(12), 0, 0, 0)
                }
                val topo = LinearLayout(activity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                }
                topo.addView(
                    TextView(activity).apply {
                        text = t.titulo
                        setTextColor(Color.parseColor("#F4F7FB"))
                        textSize = 14f
                        maxLines = 1
                        ellipsize = android.text.TextUtils.TruncateAt.END
                    },
                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
                )
                if (usado) topo.addView(selo(activity.getString(R.string.estudio_take_em_uso), "#E8B04A"), LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(6) })
                if (!t.visto || t.id in novosNaJanela) topo.addView(selo(activity.getString(R.string.estudio_take_novo), "#8AB4F8"), LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(6) })
                coluna.addView(topo)
                val origem = t.origem.takeIf { it.isNotBlank() }?.let { bruto ->
                    OrigemDaMidiaNaBibliotecaDoNavegador.rotulo(bruto).takeIf { it != "Desconhecido" } ?: bruto
                }
                val meta = listOfNotNull(
                    origem,
                    t.modelo.ifBlank { null },
                    t.criadoEmMs.takeIf { it > 0 }?.let { formatoDaData.format(Date(it)) },
                    String.format(Locale("pt", "BR"), "%.1f s", t.duracaoMs / 1000f),
                ).joinToString(" · ")
                coluna.addView(
                    TextView(activity).apply {
                        text = meta
                        setTextColor(Color.parseColor("#8A9099"))
                        textSize = 12f
                        setPadding(0, dp(2), 0, 0)
                    },
                )
                if (t.prompt.isNotBlank()) {
                    coluna.addView(
                        TextView(activity).apply {
                            text = t.prompt
                            setTextColor(Color.parseColor("#C5CAD3"))
                            textSize = 12f
                            maxLines = 3
                            ellipsize = android.text.TextUtils.TruncateAt.END
                            setPadding(0, dp(4), 0, 0)
                        },
                    )
                }
                val fileiraDasRefs = LinearLayout(activity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    visibility = View.GONE
                    setPadding(0, dp(6), 0, 0)
                }
                coluna.addView(fileiraDasRefs)
                val acoes = LinearLayout(activity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    setPadding(0, dp(8), 0, 0)
                }
                if (!usado) {
                    acoes.addView(botaoDeTexto(activity.getString(R.string.estudio_take_usar), destaque = true) {
                        aplicar(P.usarTake(projeto, idDoPlano, t.id, novoIdDeClipe()))
                        lerQuadrosPorSegundo()
                        montar()
                    })
                }
                if (t.idDaReceita.isNotBlank()) {
                    acoes.addView(botaoDeTexto(activity.getString(R.string.estudio_take_gerar_assim)) {
                        modal.fechar()
                        P.plano(projeto, idDoPlano)?.let { gerarPlano(it, t.idDaReceita) }
                    })
                }
                if (!usado) {
                    acoes.addView(botaoDeTexto(activity.getString(R.string.estudio_take_tirar)) {
                        aplicar(P.removerTake(projeto, idDoPlano, t.id))
                        if (emPrevia == t.uri) emPrevia = null
                        montar()
                    })
                }
                coluna.addView(acoes)
                item.addView(coluna, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                lista.addView(item, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(8) })
                trabalho.execute {
                    val q = quadro(t.uri, minOf(1_000L, t.duracaoMs / 2), 288)
                    val refs = refsDoTake(t).map { it to decodificarReduzida(it.miniatura, 120) }
                    principal.post {
                        if (!modal.aberto) return@post
                        if (q != null) miniatura.setImageBitmap(q)
                        if (refs.isEmpty()) return@post
                        fileiraDasRefs.visibility = View.VISIBLE
                        fileiraDasRefs.addView(
                            TextView(activity).apply {
                                text = activity.getString(R.string.estudio_take_referencias)
                                setTextColor(Color.parseColor("#8A9099"))
                                textSize = 12f
                                setPadding(0, 0, dp(6), 0)
                            },
                        )
                        refs.forEach { (ref, bmp) ->
                            val caixaDaRef = FrameLayout(activity)
                            caixaDaRef.addView(
                                ImageView(activity).apply {
                                    scaleType = ImageView.ScaleType.CENTER_CROP
                                    contentDescription = ref.nome
                                    background = GradientDrawable().apply {
                                        cornerRadius = 4f * d
                                        setColor(Color.parseColor("#22262E"))
                                        if (ref.ehVideo) setStroke(dp(1), Color.parseColor("#8AB4F8"))
                                    }
                                    clipToOutline = true
                                    outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
                                    bmp?.let { setImageBitmap(it) }
                                    setOnClickListener {
                                        val papel = ref.papel?.let { "${it.emoji} ${it.rotulo} · " }.orEmpty()
                                        Toast.makeText(activity, papel + ref.nome, Toast.LENGTH_SHORT).show()
                                    }
                                },
                                FrameLayout.LayoutParams(dp(40), dp(40)),
                            )
                            ref.papel?.let { papel ->
                                caixaDaRef.addView(
                                    TextView(activity).apply {
                                        text = papel.emoji
                                        textSize = 10f
                                        setPadding(dp(2), 0, dp(2), 0)
                                        background = GradientDrawable().apply {
                                            cornerRadius = 4f * d
                                            setColor(Color.parseColor("#B3000000"))
                                        }
                                    },
                                    FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.START),
                                )
                            }
                            fileiraDasRefs.addView(caixaDaRef, LinearLayout.LayoutParams(dp(40), dp(40)).apply { marginEnd = dp(4) })
                        }
                    }
                }
            }
        }

        janela.atualizar = { montar() }
        // Abrir a janela = os takes novos foram vistos (o selo fica nesta janela, para saber quais chegaram).
        P.plano(projeto, idDoPlano)?.takes?.filterNot { it.visto }?.forEach { novosNaJanela += it.id }
        mudarSemDesfazer(P.marcarVistos(projeto, idDoPlano))
        val pl = P.plano(projeto, idDoPlano)
        (pl?.let { P.takeEmUso(projeto, it) } ?: pl?.takes?.maxByOrNull { it.criadoEmMs })?.let { mostrar(it.uri) }
        montar()
        modal.botao(activity.getString(R.string.estudio_take_da_biblioteca), fecha = false) { escolherTakeDaBiblioteca(idDoPlano) }
        modal.botao(activity.getString(R.string.estudio_gerar_outro_take), fecha = true) {
            P.plano(projeto, idDoPlano)?.let { gerarPlano(it) }
        }
        modal.botao(activity.getString(R.string.estudio_fechar), ModalEscuroDoNavegador.Botao.PRINCIPAL)
        modal.aoFechar {
            runCatching { previa.stopPlayback() }
            if (janelaDeTakes === janela) janelaDeTakes = null
            // Takes que chegaram com a janela aberta já foram vistos.
            P.plano(projeto, idDoPlano)?.takeIf { it.takesNovos > 0 }?.let { mudarSemDesfazer(P.marcarVistos(projeto, idDoPlano)) }
        }
        modal.mostrar()
    }

    /** Um vídeo da biblioteca vira take do plano (só na lista; se o plano está vazio, entra na linha do tempo). */
    private fun escolherTakeDaBiblioteca(idDoPlano: String) {
        val modal = ModalEscuroDoNavegador(activity, activity.getString(R.string.estudio_take_da_biblioteca), larguraDp = 900)
        val lista = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        modal.corpo.addView(
            ScrollView(activity).apply { addView(lista) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (activity.resources.displayMetrics.heightPixels * 0.6f).toInt()),
        )
        val videos = candidatos()
        if (videos.isEmpty()) lista.addView(textoDaLista(activity.getString(R.string.estudio_sem_videos_para_adicionar)))
        videos.forEach { c ->
            val linhaDoItem = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(6), 0, dp(6))
                val toque = android.util.TypedValue()
                activity.theme.resolveAttribute(android.R.attr.selectableItemBackground, toque, true)
                setBackgroundResource(toque.resourceId)
                setOnClickListener {
                    modal.fechar()
                    adicionarTakeDaBiblioteca(idDoPlano, c)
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
                val q = c.miniatura?.takeIf { it.isFile }?.let { decodificarReduzida(it, 192) } ?: quadro(c.uri, 1_000, 192)
                principal.post { if (q != null && modal.aberto) imagem.setImageBitmap(q) }
            }
        }
        modal.botao(activity.getString(R.string.estudio_fechar), ModalEscuroDoNavegador.Botao.PRINCIPAL)
        modal.mostrar()
    }

    private fun adicionarTakeDaBiblioteca(idDoPlano: String, c: Candidato) {
        trabalho.execute {
            val registro = registroDoCatalogo(c.uri)
            val base = com.chromebrothers.navegador.regras.TakeDoPlano(
                id = "t-" + UUID.randomUUID().toString().take(8),
                uri = c.uri,
                titulo = c.titulo.take(80).ifBlank { "Vídeo" },
                duracaoMs = 0,
                criadoEmMs = System.currentTimeMillis(),
                origem = registro?.servico.orEmpty(),
                modelo = registro?.modelo.orEmpty(),
                prompt = registro?.prompt.orEmpty(),
                idDaReceita = registro?.receita.orEmpty(),
            )
            val take = PlanosDoEstudioEmGeracao.medir(activity, base)
            principal.post {
                if (take == null) {
                    Toast.makeText(activity, R.string.estudio_take_nao_deu, Toast.LENGTH_SHORT).show()
                    return@post
                }
                val antes = P.plano(projeto, idDoPlano) ?: return@post
                val novo = P.adicionarTake(projeto, idDoPlano, take, novoIdDeClipe()) ?: return@post
                if (!antes.temVideo) aplicar(novo) else mudarSemDesfazer(P.marcarVistos(novo, idDoPlano))
                lerQuadrosPorSegundo()
                janelaDeTakes?.let { if (it.aberto) it.atualizar?.invoke() }
            }
        }
    }

    // ---- ferramentas ----

    private fun dividir() {
        val id = novoIdDeClipe()
        val novo = E.dividir(projeto, linha.posicaoMs, id, linha.selecionado)
        if (novo == null) {
            Toast.makeText(activity, R.string.estudio_dividir_fora, Toast.LENGTH_SHORT).show()
            return
        }
        aplicar(novo, selecionar = novo.clipes.indexOfFirst { it.id == id }.takeIf { it >= 0 })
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
                aplicar(E.definirVelocidade(projeto, i, v, linha.ima), posicaoMs = inicio, selecionar = i)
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

    private data class Candidato(
        val uri: String,
        val titulo: String,
        val miniatura: File?,
        val ehImagem: Boolean = false,
        /** Trecho da fonte (tesoura do player); null = o vídeo inteiro. */
        val trecho: Pair<Long, Long>? = null,
    )

    /**
     * Onde um clipe novo entra, resolvido na hora de inserir. [trilha] null: a do clipe selecionado (logo
     * depois dele) ou a de baixo, no fim. [ms] null: no fim da trilha. [noFim]: no fim da trilha de baixo.
     * [lote]: vários escolhidos de uma vez entram um depois do outro.
     */
    private data class Lugar(val trilha: String? = null, val ms: Long? = null, val noFim: Boolean = false, val lote: Int? = null)

    private var proximoLote = 0
    private val ultimoDoLote = mutableMapOf<Int, String>()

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

    /** [naTrilha]: o escolhido vai para essa trilha de vídeo, na agulha. */
    private fun escolherClipe(naTrilha: String? = null) {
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
                galeriaLugar = naTrilha?.let { Lugar(it, E.posicaoParaSoltar(projeto, it, linha.posicaoMs)) }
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
                    adicionarClipe(c, naTrilha?.let { Lugar(it, E.posicaoParaSoltar(projeto, it, linha.posicaoMs)) } ?: Lugar())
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

    /** A galeria do aparelho foi aberta para pôr o escolhido neste lugar (null: o de sempre). */
    private var galeriaLugar: Lugar? = null

    private fun adicionarClipe(c: Candidato, lugar: Lugar = Lugar()) {
        if (c.ehImagem) {
            adicionarImagem(c, lugar)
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
                    inicioMs = c.trecho?.first?.coerceIn(0L, info.first - E.DURACAO_MINIMA_MS) ?: 0L,
                    fimMs = c.trecho?.second?.coerceIn(
                        (c.trecho.first + E.DURACAO_MINIMA_MS).coerceAtMost(info.first),
                        info.first,
                    ) ?: info.first,
                    largura = info.second,
                    altura = info.third,
                )
                inserirClipe(clipe, lugar)
            }
        }
    }

    private fun adicionarImagem(c: Candidato, lugar: Lugar) {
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
                val clipe = E.clipeDeImagem(novoIdDeClipe(), c.uri, c.titulo, limites.outWidth, limites.outHeight)
                inserirClipe(clipe, lugar)
            }
        }
    }

    private fun inserirClipe(clipe: ClipeDoProjetoDeVideo, lugar: Lugar) {
        val anterior = lugar.lote?.let { ultimoDoLote[it] }?.let { id -> projeto.clipes.firstOrNull { it.id == id } }
        val selecionado = linha.selecionado?.let { projeto.clipes.getOrNull(it) }
        val (trilha, ms) = when {
            anterior != null -> anterior.trilha to anterior.fimNaLinhaMs
            lugar.noFim -> V.daBase(projeto).let { it to E.fimDaTrilha(projeto, it) }
            lugar.trilha != null -> lugar.trilha to (lugar.ms ?: E.fimDaTrilha(projeto, lugar.trilha))
            selecionado != null -> selecionado.trilha to selecionado.fimNaLinhaMs
            else -> V.daBase(projeto).let { it to E.fimDaTrilha(projeto, it) }
        }
        lugar.lote?.let { ultimoDoLote[it] = clipe.id }
        val novo = E.inserir(projeto, clipe, trilha, ms)
        val i = novo.clipes.indexOfFirst { it.id == clipe.id }.takeIf { it >= 0 }
        aplicar(novo, posicaoMs = i?.let { E.inicioNaLinhaMs(novo, it) } ?: linha.posicaoMs, selecionar = i)
    }

    // ---- soltar vindo da gaveta (arrasto fantasma) ----

    /** O ponto da tela está sobre o editor (prévia ou linha do tempo)? */
    fun aceitaSoltarEm(xNaTela: Float, yNaTela: Float): Boolean {
        if (!estaAberto() || !vista.isShown) return false
        val loc = IntArray(2)
        vista.getLocationOnScreen(loc)
        return xNaTela >= loc[0] && xNaTela <= loc[0] + vista.width && yNaTela >= loc[1] && yNaTela <= loc[1] + vista.height
    }

    /** Onde o clipe entraria se soltasse aqui: numa trilha de vídeo, pelo ponto; fora delas, o de sempre. */
    private fun lugarParaSoltar(xNaTela: Float, yNaTela: Float): Lugar {
        val (trilha, ms) = linha.lugarDeVideoNoPontoDaTela(xNaTela, yNaTela) ?: return Lugar()
        return Lugar(trilha, E.posicaoParaSoltar(projeto, trilha, ms))
    }

    fun indicarSoltura(xNaTela: Float, yNaTela: Float) {
        val aceita = aceitaSoltarEm(xNaTela, yNaTela)
        val naFaixaDeAudio = if (aceita) linha.msNaFaixaDeAudio(xNaTela, yNaTela) else null
        linha.marcaDeAudioMs = naFaixaDeAudio
        linha.marcaDeInsercao = if (aceita && naFaixaDeAudio == null) {
            lugarParaSoltar(xNaTela, yNaTela).let { l ->
                l.trilha?.let { linha.linhaDaTrilhaDeVideo(it) to (l.ms ?: 0L) }
            }
        } else {
            null
        }
    }

    fun limparIndicacaoDeSoltura() {
        linha.marcaDeInsercao = null
        linha.marcaDeAudioMs = null
    }

    fun soltar(ehImagem: Boolean, caminhoLocal: String, titulo: String, xNaTela: Float, yNaTela: Float): Boolean {
        if (caminhoLocal.isBlank()) return false
        return soltarUri(ehImagem, Uri.fromFile(File(caminhoLocal)).toString(), titulo, xNaTela, yNaTela)
    }

    /** Como [soltar], com a uri da fonte (vídeo da galeria fica no content://, sem cópia). */
    fun soltarUri(ehImagem: Boolean, uri: String, titulo: String, xNaTela: Float, yNaTela: Float): Boolean {
        if (!aceitaSoltarEm(xNaTela, yNaTela) || uri.isBlank()) return false
        // Vídeo solto na faixa de áudio: entra só o som dele, a partir do ponto.
        val naFaixaDeAudio = linha.msNaFaixaDeAudio(xNaTela, yNaTela)
        if (!ehImagem && naFaixaDeAudio != null) {
            limparIndicacaoDeSoltura()
            adicionarAudio(uri, titulo, naFaixaDeAudio)
            return true
        }
        val lugar = lugarParaSoltar(xNaTela, yNaTela)
        limparIndicacaoDeSoltura()
        adicionarClipe(Candidato(uri, titulo, null, ehImagem), lugar)
        return true
    }

    /** "Enviar para o editor de vídeo": o vídeo entra no fim do projeto. */
    fun adicionarVideoNoFim(uri: String, titulo: String, trecho: Pair<Long, Long>? = null) {
        if (!estaAberto() || uri.isBlank()) return
        // Lugar resolvido na hora de inserir: vários envios seguidos entram na ordem em que chegaram.
        adicionarClipe(Candidato(uri, titulo, null, trecho = trecho), Lugar(noFim = true))
    }

    // ---- exportar ----

    private fun escolherDestinoDaExportacao() {
        if (projeto.clipes.isEmpty() || exportacao.exportando()) return
        val modal = ModalEscuroDoNavegador(activity, activity.getString(R.string.estudio_exportar_para))
        // Marcações do Visualizador de mídia: projeto (padrão = o ativo) e favorito.
        CatalogoDaMidiaNoAparelho.iniciar(activity)
        var projetoEscolhido: String? = CatalogoDaMidiaNoAparelho.projetoAtivo()?.id
        val botaoDoProjeto = botaoDeTexto("") {}
        fun mostrarProjeto() {
            val nome = projetoEscolhido?.let { CatalogoDaMidiaNoAparelho.projeto(it)?.nome } ?: "Nenhum"
            botaoDoProjeto.text = "📁 Projeto: $nome ▾"
        }
        botaoDoProjeto.setOnClickListener { ancora ->
            val projetos = CatalogoDaMidiaNoAparelho.projetos()
            val menu = PopupMenu(activity, ancora)
            menu.menu.add(0, 0, 0, "Nenhum")
            projetos.forEachIndexed { i, p -> menu.menu.add(0, i + 1, i + 1, p.nome + if (p.ativo) "  ● ativo" else "") }
            menu.menu.add(0, projetos.size + 1, projetos.size + 1, "＋ Novo projeto…")
            menu.setOnMenuItemClickListener { item ->
                when (val i = item.itemId) {
                    0 -> { projetoEscolhido = null; mostrarProjeto() }
                    in 1..projetos.size -> { projetoEscolhido = projetos[i - 1].id; mostrarProjeto() }
                    else -> EscolhaDeProjetoDeMidia.criar(activity, sugerirAtivo = false) { id ->
                        projetoEscolhido = id
                        mostrarProjeto()
                    }
                }
                true
            }
            menu.show()
        }
        mostrarProjeto()
        val favorito = android.widget.CheckBox(activity).apply {
            text = "★ Marcar como favorito"
            textSize = 15f
            setTextColor(Color.parseColor("#F4F7FB"))
            buttonTintList = android.content.res.ColorStateList.valueOf(Color.parseColor("#8AB4F8"))
        }
        // Projeto e favorito lado a lado, numa linha só.
        modal.corpo.addView(
            LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(botaoDoProjeto, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(40)).apply { marginEnd = dp(16) })
                addView(favorito)
            },
        )
        modal.botao(activity.getString(R.string.cancelar_caixa_do_editor))
        modal.botao(activity.getString(R.string.estudio_exportar_para_a_galeria), ModalEscuroDoNavegador.Botao.PRINCIPAL) {
            exportar(paraAGaleria = true, projetoId = projetoEscolhido, favorito = favorito.isChecked)
        }
        modal.botao(activity.getString(R.string.estudio_exportar_para_a_biblioteca), ModalEscuroDoNavegador.Botao.PRINCIPAL) {
            exportar(paraAGaleria = false, projetoId = projetoEscolhido, favorito = favorito.isChecked)
        }
        modal.mostrar()
    }

    private fun exportar(paraAGaleria: Boolean, projetoId: String?, favorito: Boolean) {
        if (projeto.clipes.isEmpty() || exportacao.exportando()) return
        player?.pause()
        val modal = ModalEscuroDoNavegador(activity, null)
        val dialogo = modal.dialogo
        val texto = modal.mensagem(activity.getString(R.string.estudio_exportando, 0)).apply {
            setTextColor(Color.parseColor("#F4F7FB"))
            textSize = 16f
        }
        val barra = android.widget.ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progressTintList = android.content.res.ColorStateList.valueOf(Color.parseColor("#8AB4F8"))
        }
        modal.corpo.addView(barra, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(14) })
        modal.botao(activity.getString(R.string.cancelar_caixa_do_editor)) { exportacao.cancelar() }
        modal.mostrar(cancelavel = false)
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
                texto.setText(if (paraAGaleria) R.string.estudio_guardando_na_galeria else R.string.estudio_guardando_na_biblioteca)
                trabalho.execute {
                    val uri: String? = if (paraAGaleria) {
                        val publicado = runCatching { publicarNaGaleria(arquivo, nome) }.getOrNull()
                        arquivo.delete()
                        publicado
                    } else {
                        GravacaoDaMidiaGeradaPeloHiggsfieldNaBibliotecaDoChromebrothers(activity)
                            .guardarVideoDoArquivo(arquivo, nome, OrigemDaMidiaNaBibliotecaDoNavegador.ESTUDIO)
                            ?.let { RespostaJsonDaPonteDeGeracaoMcp.fileUrlDeCaminho(it.caminhoArquivo) }
                    }
                    val guardado = uri != null
                    if (uri != null) {
                        CatalogoDaMidiaNoAparelho.iniciar(activity)
                        CatalogoDaMidiaNoAparelho.destinar(uri, projetoId)
                        if (favorito) CatalogoDaMidiaNoAparelho.definirFavorito(listOf(uri), true)
                    }
                    principal.post {
                        dialogo.dismiss()
                        Toast.makeText(
                            activity,
                            when {
                                !guardado -> R.string.estudio_exportacao_falhou
                                paraAGaleria -> R.string.estudio_video_exportado_na_galeria
                                else -> R.string.estudio_video_exportado
                            },
                            Toast.LENGTH_LONG,
                        ).show()
                    }
                }
            },
        )
    }

    /** Copia o vídeo exportado para Movies/ChromeBrothers (Galeria do aparelho). Fora da thread principal. */
    private fun publicarNaGaleria(arquivo: File, nome: String): String {
        if (!arquivo.isFile || arquivo.length() <= 0L) error("exportação vazia")
        val resolvedor = activity.contentResolver
        val valores = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, nomeDoArquivoNaGaleria(nome))
            put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
            put(MediaStore.MediaColumns.RELATIVE_PATH, MovimentoDaMidiaGeradaParaAGaleria.PASTA_DOS_VIDEOS)
            put(MediaStore.MediaColumns.DATE_TAKEN, System.currentTimeMillis())
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val colecao = MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val destino = resolvedor.insert(colecao, valores) ?: error("sem destino na Galeria")
        try {
            resolvedor.openOutputStream(destino)?.use { saida ->
                arquivo.inputStream().use { it.copyTo(saida, 256 * 1024) }
            } ?: error("sem saída na Galeria")
            valores.clear()
            valores.put(MediaStore.MediaColumns.IS_PENDING, 0)
            resolvedor.update(destino, valores, null, null)
        } catch (e: Exception) {
            runCatching { resolvedor.delete(destino, null, null) }
            throw e
        }
        // O Visualizador lista pela coleção "external" — mesma forma de URI para o catálogo casar.
        return android.content.ContentUris.withAppendedId(
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
            android.content.ContentUris.parseId(destino),
        ).toString()
    }

    private fun nomeDoArquivoNaGaleria(titulo: String): String =
        titulo.replace(Regex("""[\\/:*?"<>|]"""), "-").replace(Regex("""\s+"""), " ").trim().ifBlank { "Estudio" } + ".mp4"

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
        fichaDoPlano?.let { if (it.aberto) it.atualizar?.invoke() }
        atualizarTempo()
    }

    private fun atualizarFerramentas() {
        val tem = alvo() != null
        ferramentasQuePrecisamDeClipe.forEach {
            it.isEnabled = tem
            it.alpha = if (tem) 1f else 0.35f
        }
        val audio = linha.audioSelecionado
        val varios = linha.multipla
        val plano = linha.planoSelecionado?.let { P.plano(projeto, it) }
        fileiraDoPlano?.visibility = if (plano != null && !varios) View.VISIBLE else View.GONE
        if (plano != null) {
            botaoTakesDoPlano?.visibility = if (plano.takes.isEmpty()) View.GONE else View.VISIBLE
            botaoTakesDoPlano?.text = if (plano.takesNovos > 0) {
                activity.getString(R.string.estudio_takes_com_novos, plano.takes.size, plano.takesNovos)
            } else {
                activity.getString(R.string.estudio_takes_contagem, plano.takes.size)
            }
        }
        fileiraDosClipes?.visibility = if (audio == null && plano == null && !varios) View.VISIBLE else View.GONE
        fileiraDoAudio?.visibility = if (audio != null && !varios) View.VISIBLE else View.GONE
        fileiraDaSelecao?.visibility = if (varios) View.VISIBLE else View.GONE
        if (varios) {
            val n = linha.marcados.tamanho
            contagemDaSelecao.text = if (n == 0) activity.getString(R.string.estudio_nenhum_marcado)
            else activity.resources.getQuantityString(R.plurals.estudio_selecionados, n, n)
            botoesDoLote.forEach {
                it.isEnabled = n > 0
                it.alpha = if (n > 0) 1f else 0.35f
            }
        }
        botaoJuntarAudio?.visibility = if (audio != null && EA.podeJuntar(projeto, audio)) View.VISIBLE else View.GONE
        val vinculado = audio?.let { projeto.audios.getOrNull(it)?.vinculado } == true
        botaoVinculo?.text = activity.getString(if (vinculado) R.string.estudio_desvincular else R.string.estudio_vincular)
    }

    private fun atualizarTempo() {
        // Pausado: o quadro dentro do segundo, para os ajustes finos.
        val quadro = if (player?.isPlaying == true || projeto.clipes.isEmpty()) "" else
            " +%02dq".format(E.quadroNoSegundo(projeto, linha.posicaoMs, ::qpsDe))
        tempo.text = "${LinhaDoTempoDoEditorDeVideo.tempo(linha.posicaoMs)}$quadro / ${LinhaDoTempoDoEditorDeVideo.tempo(E.duracaoTotalMs(projeto))}"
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
        linha.ima = preferencias.getBoolean("ima", true)
        estiloDoIma()
        topo.addView(botaoIma, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(8) })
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
        // Toque: tocar/pausar. Toque longo: o quadro vira arraste fantasma.
        previa.setOnTouchListener(ToqueNaPrevia())
        vistaDaPrevia = previa
        vista.addView(previa, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        val controles = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(4), dp(16), 0)
        }
        controles.addView(botaoDeQuadro("◀|", R.string.estudio_quadro_anterior, -1))
        controles.addView(botaoTocar)
        controles.addView(botaoDeQuadro("|▶", R.string.estudio_proximo_quadro, +1))
        tempo.setTextColor(Color.parseColor("#C5CAD3"))
        tempo.textSize = 13f
        tempo.typeface = android.graphics.Typeface.MONOSPACE
        controles.addView(tempo)
        controles.setOnTouchListener(ToqueDaCanetaNosControles())
        vista.addView(controles)

        vista.addView(linha, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        val ferramentas = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(6), dp(12), dp(10))
        }
        ferramentas.addView(botaoDeTexto(activity.getString(R.string.estudio_adicionar)) { escolherClipe() })
        ferramentas.addView(botaoDeTexto(activity.getString(R.string.estudio_adicionar_audio)) { escolherAudioDoAparelho() })
        ferramentas.addView(botaoDeTexto(activity.getString(R.string.estudio_novo_plano)) { pedirPlano(null) })
        ferramentas.addView(botaoDeTexto(activity.getString(R.string.estudio_roteiro)) { abrirRoteiro() })
        ferramentas.addView(botaoDeTexto(activity.getString(R.string.estudio_selecionar_varios)) { entrarNoModoDeVarios() })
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
        ferramenta(R.string.estudio_separar_audio) { separarAudio() }
        ferramenta(R.string.estudio_duplicar) {
            val i = alvo() ?: return@ferramenta
            val id = novoIdDeClipe()
            val novo = E.duplicar(projeto, i, id)
            val j = novo.clipes.indexOfFirst { it.id == id }.takeIf { it >= 0 }
            aplicar(novo, posicaoMs = j?.let { E.inicioNaLinhaMs(novo, it) } ?: linha.posicaoMs, selecionar = j)
        }
        ferramenta(R.string.estudio_mover_para_tras) {
            val i = alvo() ?: return@ferramenta
            val novo = E.trocarComVizinho(projeto, i, -1) ?: return@ferramenta
            aplicar(novo, posicaoMs = E.inicioNaLinhaMs(novo, i), selecionar = i)
        }
        ferramenta(R.string.estudio_mover_para_frente) {
            val i = alvo() ?: return@ferramenta
            val novo = E.trocarComVizinho(projeto, i, +1) ?: return@ferramenta
            aplicar(novo, posicaoMs = E.inicioNaLinhaMs(novo, i), selecionar = i)
        }
        ferramenta(R.string.estudio_excluir_clipe) {
            val i = alvo() ?: return@ferramenta
            val inicio = E.inicioNaLinhaMs(projeto, i)
            aplicar(E.remover(projeto, i, linha.ima), posicaoMs = inicio, selecionar = null)
        }
        val rolagemDosClipes = HorizontalScrollView(activity).apply {
            isHorizontalScrollBarEnabled = false
            addView(ferramentas)
        }
        fileiraDosClipes = rolagemDosClipes
        vista.addView(rolagemDosClipes)
        vista.addView(montarFerramentasDoAudio().also { fileiraDoAudio = it })
        vista.addView(montarFerramentasDoPlano().also { fileiraDoPlano = it })
        vista.addView(montarFerramentasDaSelecao().also { fileiraDaSelecao = it })
    }

    // ---- modo de vários ----

    private fun entrarNoModoDeVarios() {
        val marcados = com.chromebrothers.navegador.regras.SelecaoDoEstudio(
            clipes = linha.selecionado?.let { projeto.clipes.getOrNull(it)?.id }?.let { setOf(it) }.orEmpty(),
            audios = linha.audioSelecionado?.let { projeto.audios.getOrNull(it)?.id }?.let { setOf(it) }.orEmpty(),
        )
        linha.selecionado = null
        linha.audioSelecionado = null
        linha.multipla = true
        linha.marcados = S.comVinculados(projeto, marcados)
        atualizarFerramentas()
    }

    private fun sairDoModoDeVarios() {
        linha.multipla = false
        atualizarFerramentas()
    }

    private fun montarFerramentasDaSelecao(): View {
        val fileira = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(6), dp(12), dp(10))
        }
        fileira.addView(botaoDeTexto(activity.getString(R.string.estudio_concluir), destaque = true) { sairDoModoDeVarios() })
        contagemDaSelecao.setTextColor(Color.parseColor("#F5C518"))
        contagemDaSelecao.textSize = 14f
        contagemDaSelecao.setPadding(dp(4), 0, dp(12), 0)
        fileira.addView(contagemDaSelecao)
        fileira.addView(botaoDeTexto(activity.getString(R.string.estudio_marcar_depois_da_agulha)) {
            linha.marcados = S.depoisDe(projeto, linha.posicaoMs)
            atualizarFerramentas()
        })
        fun lote(rotulo: Int, acao: () -> Unit) {
            val b = botaoDeTexto(activity.getString(rotulo)) { acao() }
            botoesDoLote += b
            fileira.addView(b)
        }
        lote(R.string.estudio_desmarcar_tudo) {
            linha.marcados = com.chromebrothers.navegador.regras.SelecaoDoEstudio()
            atualizarFerramentas()
        }
        lote(R.string.estudio_dividir) {
            val novo = S.dividir(projeto, linha.marcados, linha.posicaoMs) { novoIdDeClipe() }
            if (novo == null) Toast.makeText(activity, R.string.estudio_dividir_lote_fora, Toast.LENGTH_SHORT).show()
            else aplicar(novo, selecionar = null, audio = null)
        }
        lote(R.string.estudio_duplicar) {
            val (novo, copias) = S.duplicar(projeto, linha.marcados) { novoIdDeClipe() }
            aplicar(novo, selecionar = null, audio = null)
            linha.marcados = S.comVinculados(projeto, S.limpar(projeto, copias))
            atualizarFerramentas()
        }
        lote(R.string.estudio_audio) { aplicar(S.alternarSom(projeto, linha.marcados), selecionar = null, audio = null) }
        lote(R.string.estudio_excluir_clipe) {
            val marcados = linha.marcados
            linha.marcados = com.chromebrothers.navegador.regras.SelecaoDoEstudio()
            aplicar(S.excluir(projeto, marcados, linha.ima), selecionar = null, audio = null)
            atualizarFerramentas()
        }
        return HorizontalScrollView(activity).apply {
            isHorizontalScrollBarEnabled = false
            visibility = View.GONE
            addView(fileira)
        }
    }

    // ---- faixa de áudio ----

    /** Ligado: preenchido em azul (como os botões de destaque); desligado: discreto. */
    private fun estiloDoIma() {
        botaoIma.setTextColor(Color.parseColor(if (linha.ima) "#121418" else "#8A9099"))
        botaoIma.background = GradientDrawable().apply {
            cornerRadius = 18f * d
            setColor(Color.parseColor(if (linha.ima) "#8AB4F8" else "#22262E"))
        }
    }

    private fun montarFerramentasDoAudio(): View {
        val fileira = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(6), dp(12), dp(10))
        }
        fun ferramenta(rotulo: Int, acao: (Int, View) -> Unit): View {
            val b = botaoDeTexto(activity.getString(rotulo)) { v -> linha.audioSelecionado?.let { acao(it, v) } }
            fileira.addView(b)
            return b
        }
        ferramenta(R.string.estudio_dividir) { i, _ ->
            val novo = EA.dividir(projeto, i, linha.posicaoMs, novoIdDeClipe())
            if (novo == null) {
                Toast.makeText(activity, R.string.estudio_dividir_audio_fora, Toast.LENGTH_SHORT).show()
            } else {
                aplicar(novo, audio = i + 1)
            }
        }
        botaoVinculo = ferramenta(R.string.estudio_desvincular) { i, _ ->
            val a = projeto.audios.getOrNull(i) ?: return@ferramenta
            if (a.vinculado) {
                aplicar(EA.desvincular(projeto, i), audio = i)
                Toast.makeText(activity, R.string.estudio_audio_desvinculado, Toast.LENGTH_SHORT).show()
            } else {
                val novo = EA.vincular(projeto, i)
                if (novo == null) {
                    Toast.makeText(activity, R.string.estudio_sem_clipe_para_vincular, Toast.LENGTH_SHORT).show()
                } else {
                    aplicar(novo, audio = i)
                    Toast.makeText(activity, R.string.estudio_audio_vinculado, Toast.LENGTH_SHORT).show()
                }
            }
        } as Button
        ferramenta(R.string.estudio_volume) { i, v -> escolherVolume(i, v) }
        ferramenta(R.string.estudio_separar_sons) { i, _ -> escolherSeparacaoDeSons(i) }
        botaoJuntarAudio = ferramenta(R.string.estudio_juntar_audio) { i, _ ->
            val novo = EA.juntar(projeto, i)
            if (novo == null) {
                Toast.makeText(activity, R.string.estudio_nao_da_para_juntar, Toast.LENGTH_SHORT).show()
            } else {
                val clipe = novo.clipes.indexOfFirst { it.id == projeto.audios[i].idDoClipe }
                aplicar(novo, selecionar = clipe.takeIf { it >= 0 }, audio = null)
            }
        }
        ferramenta(R.string.estudio_duplicar) { i, _ ->
            val novo = EA.duplicar(projeto, i, novoIdDeClipe())
            aplicar(novo, posicaoMs = novo.audios[i + 1].posicaoMs.coerceAtMost(E.duracaoTotalMs(novo)), audio = i + 1)
        }
        ferramenta(R.string.estudio_excluir_audio) { i, _ -> aplicar(EA.remover(projeto, i), audio = null) }
        return HorizontalScrollView(activity).apply {
            isHorizontalScrollBarEnabled = false
            visibility = View.GONE
            addView(fileira)
        }
    }

    private fun separarAudio() {
        val i = alvo() ?: return
        if (projeto.clipes[i].ehImagem) {
            Toast.makeText(activity, R.string.estudio_imagem_sem_audio, Toast.LENGTH_SHORT).show()
            return
        }
        val novo = EA.separar(projeto, i, novoIdDeClipe())
        if (novo == null) {
            Toast.makeText(activity, R.string.estudio_clipe_ja_sem_audio, Toast.LENGTH_SHORT).show()
            return
        }
        aplicar(novo, selecionar = null, audio = novo.audios.lastIndex)
        Toast.makeText(activity, R.string.estudio_audio_separado, Toast.LENGTH_SHORT).show()
    }

    // ---- separar sons pelo Topview ----

    private val separacao by lazy { SeparacaoDosSonsDoAudioPeloTopview(activity) }
    private var separando = false

    /** Bloco que já é resultado de uma separação (não oferece "em trilhas" de novo, para não cobrar à toa). */
    private fun ehResultadoDeSeparacao(a: AudioDoProjetoDeVideo) = a.uri.contains("/midia-do-estudio/topview-")

    /** Escolha da separação (pela ferramenta ou pelo toque longo no bloco). */
    private fun escolherSeparacaoDeSons(i: Int) {
        if (separando) {
            Toast.makeText(activity, R.string.estudio_separacao_em_andamento, Toast.LENGTH_SHORT).show()
            return
        }
        val bloco = projeto.audios.getOrNull(i) ?: return
        val voz = SeparacaoDosSonsDoAudioPeloTopview.Modo.VOZ
        val fundo = SeparacaoDosSonsDoAudioPeloTopview.Modo.FUNDO
        val semMusica = SeparacaoDosSonsDoAudioPeloTopview.Modo.SEM_MUSICA
        val modal = ModalEscuroDoNavegador(activity, activity.getString(R.string.estudio_separar_sons))
        if (!ehResultadoDeSeparacao(bloco)) {
            modal.opcao(activity.getString(R.string.estudio_separar_em_trilhas)) { separarSons(i, listOf(voz, fundo, semMusica), trilhas = true) }
        }
        modal.opcao(activity.getString(R.string.estudio_separar_voz_e_fundo)) { separarSons(i, listOf(voz, fundo)) }
        modal.opcao(activity.getString(R.string.estudio_separar_so_a_voz)) { separarSons(i, listOf(voz)) }
        modal.opcao(activity.getString(R.string.estudio_separar_so_o_fundo)) { separarSons(i, listOf(fundo)) }
        modal.opcao(activity.getString(R.string.estudio_separar_sem_musica)) { separarSons(i, listOf(semMusica)) }
        modal.botao(activity.getString(R.string.estudio_cancelar))
        modal.mostrar()
    }

    /** Janela simples de progresso (texto que muda); o botão cancela o que ainda não cobrou. */
    private inner class Progresso(aoCancelar: () -> Unit) {
        private val modal = ModalEscuroDoNavegador(activity, activity.getString(R.string.estudio_separar_sons))
        private val texto = modal.mensagem("").apply {
            setTextColor(Color.parseColor("#F4F7FB"))
            textSize = 16f
        }

        init {
            modal.corpo.addView(
                android.widget.ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal).apply {
                    isIndeterminate = true
                    indeterminateTintList = android.content.res.ColorStateList.valueOf(Color.parseColor("#8AB4F8"))
                },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(14) },
            )
            modal.botao(activity.getString(R.string.estudio_cancelar)) { aoCancelar() }
        }

        fun mostrar(t: String) {
            texto.text = t
            if (!modal.aberto) modal.mostrar(cancelavel = false)
        }

        fun fechar() = modal.fechar()
    }

    private fun separarSons(i: Int, modos: List<SeparacaoDosSonsDoAudioPeloTopview.Modo>, trilhas: Boolean = false) {
        val bloco = projeto.audios.getOrNull(i) ?: return
        player?.pause()
        separando = true
        var cancelado = false
        val progresso = Progresso {
            cancelado = true
            separando = false
            separacao.cancelar()
        }
        fun falhar(e: Throwable) {
            principal.post {
                progresso.fechar()
                separando = false
                if (cancelado) return@post
                android.util.Log.w("EstudioVideo", "separação falhou", e)
                mostrarAviso(e.message ?: activity.getString(R.string.estudio_separacao_falhou))
            }
        }
        progresso.mostrar(activity.getString(R.string.estudio_separacao_preparando))
        separacao.recortar(bloco.uri, bloco.inicioMs, bloco.fimMs) { recorte ->
            if (cancelado) return@recortar
            val arquivo = recorte.getOrElse {
                falhar(IllegalStateException(activity.getString(R.string.estudio_separacao_sem_video)))
                return@recortar
            }
            progresso.mostrar(activity.getString(R.string.estudio_separacao_enviando))
            trabalho.execute {
                val orcamentos = runCatching {
                    val chave = separacao.enviar(arquivo)
                    modos.map { separacao.orcar(chave, it) }
                }.getOrElse { falhar(it); return@execute }
                principal.post {
                    if (cancelado) return@post
                    progresso.fechar()
                    confirmarSeparacao(orcamentos) { sim ->
                        if (!sim) {
                            separando = false
                            return@confirmarSeparacao
                        }
                        progresso.mostrar(activity.getString(R.string.estudio_separacao_no_topview))
                        if (trilhas) {
                            Thread {
                                val r = runCatching {
                                    separacao.executarTrilhas(orcamentos, { cancelado }) { texto ->
                                        principal.post { if (!cancelado) progresso.mostrar(texto) }
                                    }
                                }.getOrElse { e ->
                                    falhar(
                                        if (e is SeparacaoDosSonsDoAudioPeloTopview.PrecoMudou) {
                                            IllegalStateException(activity.getString(R.string.estudio_trilhas_preco_mudou, formatarCreditos(e.creditos)))
                                        } else {
                                            e
                                        },
                                    )
                                    return@Thread
                                }
                                principal.post {
                                    progresso.fechar()
                                    separando = false
                                    if (cancelado) return@post
                                    aplicarTrilhas(bloco, r)
                                }
                            }.start()
                            return@confirmarSeparacao
                        }
                        Thread {
                            val arquivos = runCatching {
                                orcamentos.map { o ->
                                    o.modo to separacao.executar(o) { estado ->
                                        principal.post {
                                            if (!cancelado) progresso.mostrar(activity.getString(R.string.estudio_separacao_no_topview_estado, estado))
                                        }
                                    }
                                }
                            }.getOrElse { falhar(it); return@Thread }
                            principal.post {
                                progresso.fechar()
                                separando = false
                                if (cancelado) return@post
                                aplicarSeparacao(bloco, arquivos)
                            }
                        }.start()
                    }
                }
            }
        }
    }

    private fun confirmarSeparacao(orcamentos: List<SeparacaoDosSonsDoAudioPeloTopview.Orcamento>, aoResponder: (Boolean) -> Unit) {
        val conhecidos = orcamentos.mapNotNull { it.creditos }
        fun formatar(v: Double) = formatarCreditos(v)
        val preco = if (conhecidos.size == orcamentos.size) {
            val total = conhecidos.sum()
            val saldo = com.chromebrothers.navegador.regras.LeituraDaCriacaoDoTopview.creditosDisponiveis(orcamentos.first().texto)
            if (saldo != null) {
                activity.getString(R.string.estudio_separacao_custa_com_saldo, formatar(total), formatar(saldo))
            } else {
                activity.getString(R.string.estudio_separacao_custa, formatar(total))
            }
        } else {
            activity.getString(R.string.estudio_separacao_custa_desconhecido, orcamentos.first().texto.take(300))
        }
        val modal = ModalEscuroDoNavegador(activity, activity.getString(R.string.estudio_separar_sons))
        modal.mensagem(preco)
        var respondeu = false
        modal.aoFechar { if (!respondeu) aoResponder(false) }
        modal.botao(activity.getString(R.string.estudio_cancelar))
        modal.botao(activity.getString(R.string.estudio_separacao_confirmar), ModalEscuroDoNavegador.Botao.PRINCIPAL) {
            respondeu = true
            aoResponder(true)
        }
        modal.mostrar()
    }

    // ---- coluna de trilhas ----

    private fun tocarNoCabecalho(alvo: LinhaDoTempoDoEditorDeVideo.AlvoDoCabecalho, acao: LinhaDoTempoDoEditorDeVideo.AcaoDoCabecalho) {
        when (alvo) {
            is LinhaDoTempoDoEditorDeVideo.AlvoDoCabecalho.Video -> {
                val t = V.trilha(projeto, alvo.id) ?: return
                when (acao) {
                    AcaoDoCabecalho.VISIVEL -> aplicar(V.alternarVisivel(projeto, t.id))
                    AcaoDoCabecalho.MUDO -> aplicar(V.alternarMudo(projeto, t.id))
                    AcaoDoCabecalho.VOLUME -> escolherVolumeDaTrilha(t.nome, t.volume) { aplicar(V.definirVolume(projeto, t.id, it)) }
                    AcaoDoCabecalho.NOME -> menuDaTrilhaDeVideo(t.id)
                    else -> Unit
                }
            }
            LinhaDoTempoDoEditorDeVideo.AlvoDoCabecalho.Coluna -> if (acao == AcaoDoCabecalho.NOVA) escolherTrilhaNova()
            LinhaDoTempoDoEditorDeVideo.AlvoDoCabecalho.Planos -> if (acao == AcaoDoCabecalho.VISIVEL) aplicar(P.alternarVisivel(projeto))
            is LinhaDoTempoDoEditorDeVideo.AlvoDoCabecalho.Trilha -> {
                val t = T.trilha(projeto, alvo.id) ?: return
                when (acao) {
                    AcaoDoCabecalho.MUDO -> aplicar(T.alternarMudoDaTrilha(projeto, t.id))
                    AcaoDoCabecalho.VOLUME -> escolherVolumeDaTrilha(t.nome, t.volume) { aplicar(T.definirVolumeDaTrilha(projeto, t.id, it)) }
                    AcaoDoCabecalho.NOME -> menuDaTrilha(t.id)
                    else -> Unit
                }
            }
            is LinhaDoTempoDoEditorDeVideo.AlvoDoCabecalho.Grupo -> {
                val g = T.grupo(projeto, alvo.id) ?: return
                when (acao) {
                    AcaoDoCabecalho.EXPANDIR -> aplicar(T.alternarGrupoExpandido(projeto, g.id), audio = null)
                    AcaoDoCabecalho.MUDO -> aplicar(T.alternarMudoDoGrupo(projeto, g.id))
                    AcaoDoCabecalho.VOLUME -> escolherVolumeDaTrilha(g.nome, g.volume) { aplicar(T.definirVolumeDoGrupo(projeto, g.id, it)) }
                    AcaoDoCabecalho.NOME -> menuDoGrupo(g.id)
                    else -> Unit
                }
            }
        }
    }

    /** "+" da coluna: trilha de áudio ou de vídeo (por cima; já abre a escolha do que pôr nela, na agulha). */
    private fun escolherTrilhaNova() {
        val modal = ModalEscuroDoNavegador(activity, activity.getString(R.string.estudio_trilha_nova))
        modal.opcao(activity.getString(R.string.estudio_trilha_de_audio)) { aplicar(T.criarTrilha(projeto).first, audio = null) }
        modal.opcao(activity.getString(R.string.estudio_trilha_de_video_por_cima)) {
            // Trilha vazia no topo: o clipe vem arrastado de outra (ou pelo toque longo no nome).
            aplicar(V.criarTrilha(projeto).first, audio = null)
        }
        modal.botao(activity.getString(R.string.estudio_cancelar))
        modal.mostrar()
    }

    /** Toque longo no nome de uma trilha de vídeo. */
    private fun menuDaTrilhaDeVideo(id: String) {
        val t = V.trilha(projeto, id) ?: return
        val modal = ModalEscuroDoNavegador(activity, t.nome)
        modal.opcao(activity.getString(R.string.estudio_por_video_aqui_na_agulha)) { escolherClipe(naTrilha = id) }
        modal.opcao(activity.getString(R.string.estudio_renomear)) {
            renomear(R.string.estudio_renomear_trilha, t.nome) { aplicar(V.renomear(projeto, id, it)) }
        }
        modal.opcao(activity.getString(R.string.estudio_trilha_de_video_nova_acima)) {
            aplicar(V.criarTrilha(projeto, acimaDe = id).first, audio = null)
        }
        if (projeto.trilhasDeVideo.size > 1) {
            modal.opcao(activity.getString(R.string.estudio_excluir_trilha)) {
                val blocos = V.blocosNaTrilha(projeto, id)
                if (blocos == 0) {
                    aplicar(V.excluirTrilha(projeto, id))
                } else {
                    CaixaDeConfirmacaoDoNavegador.mostrar(
                        activity,
                        activity.getString(R.string.estudio_excluir_trilha_titulo, t.nome),
                        activity.resources.getQuantityString(R.plurals.estudio_excluir_trilha_de_video_mensagem, blocos, blocos),
                        activity.getString(R.string.estudio_excluir_clipe),
                    ) {
                        aplicar(V.excluirTrilha(projeto, id), selecionar = null)
                    }
                }
            }
        }
        modal.botao(activity.getString(R.string.estudio_cancelar))
        modal.mostrar()
    }

    /** Toque longo no nome de uma trilha: renomear, criar outra abaixo, excluir. */
    private fun menuDaTrilha(id: String) {
        val t = T.trilha(projeto, id) ?: return
        val modal = ModalEscuroDoNavegador(activity, t.nome)
        modal.opcao(activity.getString(R.string.estudio_renomear)) {
            renomear(R.string.estudio_renomear_trilha, t.nome) { aplicar(T.renomearTrilha(projeto, id, it)) }
        }
        modal.opcao(activity.getString(R.string.estudio_nova_trilha_abaixo)) { aplicar(T.criarTrilha(projeto, depoisDe = id).first, audio = null) }
        modal.opcao(activity.getString(R.string.estudio_excluir_trilha)) {
            val blocos = T.blocosNaTrilha(projeto, id)
            if (blocos == 0) {
                aplicar(T.excluirTrilha(projeto, id), audio = null)
            } else {
                CaixaDeConfirmacaoDoNavegador.mostrar(
                    activity,
                    activity.getString(R.string.estudio_excluir_trilha_titulo, t.nome),
                    activity.resources.getQuantityString(R.plurals.estudio_excluir_trilha_mensagem, blocos, blocos),
                    activity.getString(R.string.estudio_excluir_clipe),
                ) { aplicar(T.excluirTrilha(projeto, id), audio = null) }
            }
        }
        modal.botao(activity.getString(R.string.estudio_cancelar))
        modal.mostrar()
    }

    /** Toque longo no nome de um grupo: renomear, desagrupar, excluir. */
    private fun menuDoGrupo(id: String) {
        val g = T.grupo(projeto, id) ?: return
        val modal = ModalEscuroDoNavegador(activity, g.nome)
        modal.opcao(activity.getString(R.string.estudio_renomear)) {
            renomear(R.string.estudio_renomear_grupo, g.nome) { aplicar(T.renomearGrupo(projeto, id, it)) }
        }
        modal.opcao(activity.getString(R.string.estudio_desfazer_grupo)) { aplicar(T.desfazerGrupo(projeto, id), audio = null) }
        modal.opcao(activity.getString(R.string.estudio_excluir_grupo)) {
            val blocos = T.blocosNoGrupo(projeto, id)
            CaixaDeConfirmacaoDoNavegador.mostrar(
                activity,
                activity.getString(R.string.estudio_excluir_trilha_titulo, g.nome),
                activity.resources.getQuantityString(R.plurals.estudio_excluir_trilha_mensagem, blocos, blocos),
                activity.getString(R.string.estudio_excluir_clipe),
            ) { aplicar(T.excluirGrupo(projeto, id), audio = null) }
        }
        modal.botao(activity.getString(R.string.estudio_cancelar))
        modal.mostrar()
    }

    private fun escolherVolumeDaTrilha(nome: String, atual: Float, aoEscolher: (Float) -> Unit) {
        val modal = ModalEscuroDoNavegador(activity, activity.getString(R.string.estudio_volume_da_trilha, nome))
        EA.VOLUMES.filter { it > 0f }.forEach { v ->
            modal.opcao("${(v * 100).toInt()}%", marcada = v == atual) { aoEscolher(v) }
        }
        modal.botao(activity.getString(R.string.estudio_cancelar))
        modal.mostrar()
    }

    private fun renomear(titulo: Int, atual: String, aoConfirmar: (String) -> Unit) {
        CaixaDeConfirmacaoDoNavegador.pedirTexto(
            activity, activity.getString(titulo), "", atual, activity.getString(R.string.estudio_renomear),
            corConfirmar = Color.parseColor("#8AB4F8"),
        ) { aoConfirmar(it) }
    }

    private fun formatarCreditos(v: Double) = if (v == v.toLong().toDouble()) v.toLong().toString() else "%.2f".format(v).trimEnd('0').trimEnd(',', '.')

    /** Bloco novo com o som de [arquivo], no lugar de [bloco] (mesma posição, velocidade e volume). */
    private fun blocoSeparado(bloco: AudioDoProjetoDeVideo, arquivo: File, rotulo: String): AudioDoProjetoDeVideo? {
        val duracao = runCatching {
            val r = MediaMetadataRetriever()
            try {
                r.setDataSource(arquivo.absolutePath)
                r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
            } finally {
                runCatching { r.release() }
            }
        }.getOrNull() ?: return null
        return AudioDoProjetoDeVideo(
            id = novoIdDeClipe(),
            uri = Uri.fromFile(arquivo).toString(),
            titulo = "$rotulo · ${bloco.titulo}",
            duracaoDaFonteMs = duracao,
            inicioMs = 0,
            fimMs = minOf(duracao, bloco.duracaoDoTrechoMs).coerceAtLeast(E.DURACAO_MINIMA_MS.coerceAtMost(duracao)),
            posicaoMs = bloco.posicaoMs,
            velocidade = bloco.velocidade,
            volume = bloco.volume,
            clipeVinculado = bloco.clipeVinculado,
        )
    }

    /**
     * Quatro trilhas empilhadas no lugar do bloco: o original mudo (voz + efeitos + música já somam ele;
     * tocar os quatro dobraria o som), a voz, os efeitos e a música.
     */
    private fun aplicarTrilhas(bloco: AudioDoProjetoDeVideo, t: SeparacaoDosSonsDoAudioPeloTopview.Trilhas) {
        trabalho.execute {
            val separados = listOf(t.voz to "Voz", t.efeitos to "Efeitos", t.musica to "Música")
                .map { (arquivo, rotulo) -> blocoSeparado(bloco, arquivo, rotulo) }
            principal.post {
                if (!estaAberto()) return@post
                val i = projeto.audios.indexOfFirst { it.id == bloco.id }
                if (separados.any { it == null } || i < 0) {
                    mostrarAviso(activity.getString(R.string.estudio_separacao_falhou))
                    return@post
                }
                val original = projeto.audios[i].let {
                    it.copy(volume = 0f, titulo = if (it.titulo.startsWith("Original · ")) it.titulo else "Original · ${it.titulo}")
                }
                val (voz, efeitos, musica) = separados.filterNotNull()
                val agrupado = T.agruparSeparacao(
                    projeto, i, activity.getString(R.string.estudio_grupo_da_separacao),
                    listOf("Original" to original, "Voz" to voz, "Efeitos" to efeitos, "Música" to musica),
                )
                aplicar(agrupado, selecionar = null, audio = i)
                Toast.makeText(activity, R.string.estudio_trilhas_prontas, Toast.LENGTH_LONG).show()
            }
        }
    }

    /** Troca o bloco pelos sons separados, no mesmo lugar e com o mesmo volume e velocidade. */
    private fun aplicarSeparacao(bloco: AudioDoProjetoDeVideo, arquivos: List<Pair<SeparacaoDosSonsDoAudioPeloTopview.Modo, File>>) {
        trabalho.execute {
            val novos = arquivos.mapNotNull { (modo, arquivo) -> blocoSeparado(bloco, arquivo, modo.rotulo) }
            principal.post {
                if (!estaAberto()) return@post
                val i = projeto.audios.indexOfFirst { it.id == bloco.id }
                if (novos.isEmpty() || i < 0) {
                    mostrarAviso(activity.getString(R.string.estudio_separacao_falhou))
                    return@post
                }
                aplicar(EA.trocarPor(projeto, i, novos), selecionar = null, audio = i)
                Toast.makeText(activity, R.string.estudio_separacao_pronta, Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun mostrarAviso(mensagem: String) {
        ModalEscuroDoNavegador(activity, null).apply {
            mensagem(mensagem)
            botao(activity.getString(android.R.string.ok), ModalEscuroDoNavegador.Botao.PRINCIPAL)
        }.mostrar()
    }

    private fun escolherVolume(i: Int, ancora: View) {
        val menu = PopupMenu(activity, ancora)
        EA.VOLUMES.forEach { v ->
            val item = menu.menu.add(if (v == 0f) "Mudo" else "${(v * 100).toInt()}%")
            item.isCheckable = true
            item.isChecked = projeto.audios.getOrNull(i)?.volume == v
            item.setOnMenuItemClickListener {
                aplicar(EA.definirVolume(projeto, i, v), audio = i)
                true
            }
        }
        menu.show()
    }

    /** Põe o áudio de [uri] (vídeo ou arquivo de áudio) como bloco na faixa, começando em [posicaoMs]. */
    private fun adicionarAudio(uri: String, titulo: String, posicaoMs: Long) {
        trabalho.execute {
            val info = runCatching {
                val r = MediaMetadataRetriever()
                try {
                    abrirFonte(r, uri)
                    val duracao = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                    val temAudio = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) == "yes"
                    duracao to temAudio
                } finally {
                    runCatching { r.release() }
                }
            }.getOrNull()
            principal.post {
                if (!estaAberto()) return@post
                if (info == null || info.first <= E.DURACAO_MINIMA_MS) {
                    Toast.makeText(activity, R.string.estudio_clipe_ilegivel, Toast.LENGTH_LONG).show()
                    return@post
                }
                if (!info.second) {
                    Toast.makeText(activity, R.string.estudio_arquivo_sem_audio, Toast.LENGTH_LONG).show()
                    return@post
                }
                val audio = AudioDoProjetoDeVideo(
                    id = novoIdDeClipe(),
                    uri = uri,
                    titulo = titulo,
                    duracaoDaFonteMs = info.first,
                    inicioMs = 0,
                    fimMs = info.first,
                    posicaoMs = posicaoMs,
                )
                val novo = EA.adicionar(projeto, audio)
                aplicar(novo, selecionar = null, audio = novo.audios.lastIndex)
                if (audio.fimNaLinhaMs > E.duracaoTotalMs(novo)) {
                    Toast.makeText(activity, R.string.estudio_audio_alem_do_fim, Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private val seletorDeAudio by lazy {
        (activity as androidx.activity.ComponentActivity).activityResultRegistry.register(
            "estudio-video-audio-do-aparelho",
            androidx.activity.result.contract.ActivityResultContracts.OpenDocument(),
        ) { uri ->
            if (uri == null) return@register
            runCatching {
                activity.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val nome = nomeNoAparelho(uri).ifBlank { activity.getString(R.string.estudio_adicionar_audio) }
            adicionarAudio(uri.toString(), nome, linha.posicaoMs)
        }
    }

    private fun escolherAudioDoAparelho() {
        player?.pause()
        seletorDeAudio.launch(arrayOf("audio/*", "video/*"))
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
        val lote = proximoLote++
        val lugar = (galeriaLugar ?: Lugar()).copy(lote = lote)
        galeriaLugar = null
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
                    adicionarClipe(Candidato(uri.toString(), nome, null), lugar)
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
                        adicionarClipe(Candidato(Uri.fromFile(copia).toString(), nome, null, ehImagem = true), lugar)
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

    // ---- capturar quadro (botão e toque longo na prévia) ----

    private enum class DestinoDoQuadro { SALVAR, EDITAR, CONGELAR }

    /** Vista da prévia: âncora do menu do quadro. */
    private var vistaDaPrevia: View? = null

    private fun escolherCapturaDeQuadro(ancora: View) {
        if (projeto.clipes.isEmpty()) return
        player?.pause()
        val msGlobal = linha.posicaoMs
        mostrarMenuDoQuadro(ancora, comCancelar = false) { destino ->
            trabalho.execute {
                val arquivo = capturarQuadroEmArquivo(msGlobal)
                principal.post { agirComQuadro(destino, arquivo, msGlobal) }
            }
        }
    }

    private fun mostrarMenuDoQuadro(
        ancora: View,
        comCancelar: Boolean,
        aoFechar: () -> Unit = {},
        aoEscolher: (DestinoDoQuadro) -> Unit,
    ) {
        val menu = PopupMenu(activity, ancora)
        menu.setOnDismissListener { aoFechar() }
        menu.menu.add(0, 0, 0, R.string.estudio_quadro_salvar)
        menu.menu.add(0, 1, 1, R.string.estudio_quadro_editar)
        menu.menu.add(0, 2, 2, R.string.estudio_quadro_congelar)
        if (comCancelar) menu.menu.add(0, 3, 3, R.string.cancelar_caixa_do_editor)
        menu.setOnMenuItemClickListener { item ->
            DestinoDoQuadro.entries.getOrNull(item.itemId)?.let(aoEscolher)
            true
        }
        menu.show()
    }

    /**
     * Quadro sob [msGlobal] gravado em JPEG no cache. Clipe de imagem: a própria imagem. Vídeo: o que
     * a prévia está mostrando (cópia dos pixels da superfície), para a captura ser exatamente a imagem
     * vista — reler o arquivo pelo "quadro mais próximo" pode cair do outro lado de um corte de cena.
     * Sem prévia utilizável, lê do arquivo. Roda fora da thread principal; null se não deu.
     */
    private fun capturarQuadroEmArquivo(msGlobal: Long): File? {
        val pos = E.localizar(projeto, msGlobal) ?: return null
        val clipe = projeto.clipes[pos.indice]
        val bmp = runCatching {
            if (clipe.ehImagem) {
                BitmapFactory.decodeFile(Uri.parse(clipe.uri).path.orEmpty())
            } else {
                copiarQuadroDaPrevia(msGlobal) ?: lerQuadroDoArquivo(clipe.uri, pos.msNaFonte)
            }
        }.getOrNull() ?: return null
        return try {
            val pasta = File(activity.cacheDir, "quadros-do-estudio").apply { mkdirs() }
            pasta.listFiles()?.filter { System.currentTimeMillis() - it.lastModified() > 86_400_000L }?.forEach { it.delete() }
            File(pasta, "quadro-${System.currentTimeMillis()}.jpg").also { f ->
                f.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 92, it) }
            }
        } catch (_: Exception) {
            null
        } finally {
            bmp.recycle()
        }
    }

    /** Pixels da superfície da prévia, se ela está parada em [msGlobal]. Bloqueia a thread de trabalho até 1,5 s. */
    private fun copiarQuadroDaPrevia(msGlobal: Long): Bitmap? {
        val pronto = java.util.concurrent.CountDownLatch(1)
        var resultado: Bitmap? = null
        principal.post {
            val sv = superficie
            val p = player
            val ret = sv.holder.surfaceFrame
            if (p == null || playerSoltoPelaSuperficie || !sv.holder.surface.isValid || ret.width() <= 0 || ret.height() <= 0 ||
                kotlin.math.abs(linha.posicaoMs - msGlobal) > 50L
            ) {
                pronto.countDown()
                return@post
            }
            val bmp = Bitmap.createBitmap(ret.width(), ret.height(), Bitmap.Config.ARGB_8888)
            runCatching {
                android.view.PixelCopy.request(sv, bmp, { codigo ->
                    if (codigo == android.view.PixelCopy.SUCCESS) resultado = bmp else bmp.recycle()
                    pronto.countDown()
                }, principal)
            }.onFailure {
                bmp.recycle()
                pronto.countDown()
            }
        }
        pronto.await(1500, java.util.concurrent.TimeUnit.MILLISECONDS)
        return resultado?.takeUnless { quadroTodoPreto(it) }
    }

    /** Prévia ainda sem imagem (superfície recém-criada) sai preta: aí vale mais ler do arquivo. */
    private fun quadroTodoPreto(bmp: Bitmap): Boolean {
        val passoX = (bmp.width / 16).coerceAtLeast(1)
        val passoY = (bmp.height / 16).coerceAtLeast(1)
        for (y in passoY / 2 until bmp.height step passoY) {
            for (x in passoX / 2 until bmp.width step passoX) {
                val c = bmp.getPixel(x, y)
                if (Color.red(c) + Color.green(c) + Color.blue(c) > 24) return false
            }
        }
        bmp.recycle()
        return true
    }

    private fun lerQuadroDoArquivo(uri: String, msNaFonte: Long): Bitmap? {
        val r = MediaMetadataRetriever()
        return try {
            abrirFonte(r, uri)
            r.getFrameAtTime(msNaFonte * 1000, MediaMetadataRetriever.OPTION_CLOSEST)
        } finally {
            runCatching { r.release() }
        }
    }

    private fun agirComQuadro(destino: DestinoDoQuadro, arquivo: File?, msGlobal: Long) {
        if (arquivo == null || !arquivo.isFile) {
            Toast.makeText(activity, R.string.estudio_quadro_falhou, Toast.LENGTH_LONG).show()
            return
        }
        when (destino) {
            DestinoDoQuadro.SALVAR -> {
                val bmp = BitmapFactory.decodeFile(arquivo.absolutePath)
                val ok = bmp != null && aoGuardarQuadro(bmp)
                bmp?.recycle()
                Toast.makeText(
                    activity,
                    if (ok) R.string.estudio_quadro_salvo else R.string.estudio_quadro_falhou,
                    Toast.LENGTH_SHORT,
                ).show()
            }
            DestinoDoQuadro.EDITAR -> {
                val bmp = BitmapFactory.decodeFile(arquivo.absolutePath)
                if (bmp == null) {
                    Toast.makeText(activity, R.string.estudio_quadro_falhou, Toast.LENGTH_LONG).show()
                } else {
                    aoEditarQuadro(bmp) // o editor de imagem recicla
                }
            }
            DestinoDoQuadro.CONGELAR -> {
                if (!estaAberto()) return
                // O projeto guarda a uri: o quadro sai do cache para a pasta do Estúdio.
                val pasta = File(activity.filesDir, "midia-do-estudio").apply { mkdirs() }
                val fixo = runCatching { arquivo.copyTo(File(pasta, arquivo.name), overwrite = true) }.getOrNull()
                val limites = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(arquivo.absolutePath, limites)
                if (fixo == null || limites.outWidth <= 0) {
                    Toast.makeText(activity, R.string.estudio_quadro_falhou, Toast.LENGTH_LONG).show()
                    return
                }
                congelarEm(msGlobal, fixo, limites.outWidth, limites.outHeight)
            }
        }
    }

    /** Divide o clipe na agulha e põe o quadro parado no meio (um passo só no desfazer). */
    private fun congelarEm(msGlobal: Long, arquivo: File, largura: Int, altura: Int) {
        val titulo = "Quadro ${LinhaDoTempoDoEditorDeVideo.tempo(msGlobal)}"
        val clipe = E.clipeDeImagem(novoIdDeClipe(), Uri.fromFile(arquivo).toString(), titulo, largura, altura)
        val pos = E.localizar(projeto, msGlobal) ?: return
        val trilha = projeto.clipes[pos.indice].trilha
        val base = E.dividir(projeto, msGlobal, novoIdDeClipe(), pos.indice) ?: projeto
        val novo = E.inserir(base, clipe, trilha, E.posicaoParaSoltar(base, trilha, msGlobal))
        val i = novo.clipes.indexOfFirst { it.id == clipe.id }.takeIf { it >= 0 }
        aplicar(novo, posicaoMs = i?.let { E.inicioNaLinhaMs(novo, it) } ?: linha.posicaoMs, selecionar = i)
    }

    // ---- toque longo na prévia: o quadro vira arraste fantasma ----

    /** Ponto (ms) do quadro que está sendo arrastado: o menu ao soltar usa este instante. */
    private var msDoQuadroArrastado = 0L

    private inner class ToqueNaPrevia : View.OnTouchListener {
        private val folga = android.view.ViewConfiguration.get(activity).scaledTouchSlop.toFloat()
        private var x0 = 0f
        private var y0 = 0f
        private var xAgora = 0f
        private var yAgora = 0f
        private var dedoNaTela = false
        private var longo = false
        private var geracao = 0
        private val disparo = Runnable { comecarQuadroArrastado() }

        override fun onTouch(v: View, ev: android.view.MotionEvent): Boolean {
            when (ev.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN -> {
                    x0 = ev.rawX; y0 = ev.rawY; xAgora = x0; yAgora = y0
                    dedoNaTela = true
                    longo = false
                    geracao++
                    if (projeto.clipes.isNotEmpty()) {
                        v.postDelayed(disparo, android.view.ViewConfiguration.getLongPressTimeout().toLong())
                    }
                }
                android.view.MotionEvent.ACTION_MOVE -> {
                    xAgora = ev.rawX; yAgora = ev.rawY
                    if (!longo && kotlin.math.hypot(xAgora - x0, yAgora - y0) > folga) v.removeCallbacks(disparo)
                }
                android.view.MotionEvent.ACTION_UP -> {
                    v.removeCallbacks(disparo)
                    dedoNaTela = false
                    if (!longo && kotlin.math.hypot(xAgora - x0, yAgora - y0) <= folga) alternarReproducao()
                }
                android.view.MotionEvent.ACTION_CANCEL -> {
                    v.removeCallbacks(disparo)
                    dedoNaTela = false
                }
            }
            return true
        }

        private fun comecarQuadroArrastado() {
            longo = true
            val minhaGeracao = geracao
            player?.pause()
            vistaDaPrevia?.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
            val msGlobal = linha.posicaoMs
            msDoQuadroArrastado = msGlobal
            trabalho.execute {
                val arquivo = capturarQuadroEmArquivo(msGlobal)
                val miniatura = arquivo?.let { decodificarReduzida(it, 256) }
                principal.post {
                    if (minhaGeracao != geracao) return@post
                    if (arquivo == null) {
                        Toast.makeText(activity, R.string.estudio_quadro_falhou, Toast.LENGTH_LONG).show()
                        return@post
                    }
                    if (dedoNaTela) {
                        // Daqui em diante a Activity conduz o gesto (chat, página, MCP, X de cancelar...).
                        aoArrastarQuadro(arquivo, miniatura, xAgora, yAgora)
                    } else {
                        // Soltou antes do quadro ficar pronto: mesmo menu do soltar parado.
                        mostrarMenuDoQuadroArrastado(arquivo, xAgora, yAgora)
                    }
                }
            }
        }
    }

    /**
     * Soltar o quadro arrastado sobre a prévia (ou parado): Salvar / Editar / Congelar / Cancelar,
     * aberto onde o dedo soltou (âncora de 1 px posta ali enquanto o menu está aberto).
     */
    fun mostrarMenuDoQuadroArrastado(arquivo: File, xNaTela: Float, yNaTela: Float) {
        val previa = vistaDaPrevia as? FrameLayout ?: return
        val ms = msDoQuadroArrastado
        val loc = IntArray(2)
        previa.getLocationOnScreen(loc)
        val ancora = View(activity)
        previa.addView(ancora, FrameLayout.LayoutParams(1, 1))
        ancora.x = (xNaTela - loc[0]).coerceIn(0f, (previa.width - 1).toFloat().coerceAtLeast(0f))
        ancora.y = (yNaTela - loc[1]).coerceIn(0f, (previa.height - 1).toFloat().coerceAtLeast(0f))
        ancora.post {
            mostrarMenuDoQuadro(ancora, comCancelar = true, aoFechar = { previa.removeView(ancora) }) { destino ->
                agirComQuadro(destino, arquivo, ms)
            }
        }
    }

    /** O ponto (tela) está sobre a linha do tempo (soltar o quadro ali vira clipe de imagem)? */
    fun pontoSobreALinhaDoTempo(xNaTela: Float, yNaTela: Float): Boolean =
        estaAberto() && linha.msNoPontoDaTela(xNaTela, yNaTela) != null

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

/** Intervalo mínimo entre seeks ao arrastar a agulha (rajadas derrubam o Media3). */
private const val INTERVALO_DO_SEEK_DO_ARRASTE_MS = 40L

/** Recuperações silenciosas da prévia dentro de [JANELA_DAS_FALHAS_MS] antes de avisar. */
private const val MAXIMO_DE_RECUPERACOES = 3
private const val JANELA_DAS_FALHAS_MS = 10_000L
