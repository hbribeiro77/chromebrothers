package com.chromebrothers.navegador

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Color
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.Transformer
import com.chromebrothers.navegador.regras.LeituraDaCriacaoDoTopview
import com.chromebrothers.navegador.regras.SubtracaoDosSonsSeparados
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.ByteOrder
import java.util.UUID
import java.util.concurrent.CountDownLatch

/**
 * Separa os sons de um trecho com as ferramentas do Board do Topview: voz, fundo (música + efeitos)
 * ou o vídeo sem a música. Etapas: recortar o trecho (cache) → enviar → orçar (grátis) → [confirmação]
 * → criar (cobra) → acompanhar → baixar o resultado.
 */
@UnstableApi
class SeparacaoDosSonsDoAudioPeloTopview(private val activity: Activity) {
    enum class Modo(val taskType: String, val separationMode: String?, val rotulo: String) {
        VOZ("video_separate_audio", "vocals", "Voz"),
        FUNDO("video_separate_audio", "background", "Fundo"),
        SEM_MUSICA("video_remove_bgm", null, "Sem música"),
    }

    data class Orcamento(val modo: Modo, val quoteId: String, val creditos: Double?, val texto: String)

    /** Resultado de "separar em trilhas": voz, efeitos (fundo sem música) e música (fundo − efeitos). */
    class Trilhas(val voz: File, val efeitos: File, val musica: File)

    class PrecoMudou(val creditos: Double) : Exception()

    private val cliente = ClienteMcpDoTopviewParaGeracaoNoChromebrothers(activity, SessaoDaContaTopviewNoAparelho(activity))
    private var transformer: Transformer? = null

    /**
     * Recorta [inicioMs, fimMs) de [uri] para um mp4 no cache (sem reencodar quando dá). Na thread principal.
     * As ferramentas do Topview só aceitam vídeo: se a fonte for só áudio (um mp3 já separado, por exemplo),
     * o trecho vira um vídeo de tela preta com aquele som.
     */
    fun recortar(uri: String, inicioMs: Long, fimMs: Long, aoFim: (Result<File>) -> Unit) {
        val pasta = File(activity.cacheDir, "separacao-de-sons").apply { mkdirs() }
        pasta.listFiles()?.forEach { it.delete() }
        val destino = File(pasta, "trecho-${System.currentTimeMillis()}.mp4")
        val fonte = if (uri.startsWith("/")) Uri.fromFile(File(uri)) else Uri.parse(uri)
        val item = MediaItem.Builder()
            .setUri(fonte)
            .setClippingConfiguration(
                MediaItem.ClippingConfiguration.Builder().setStartPositionMs(inicioMs).setEndPositionMs(fimMs).build(),
            )
            .build()
        val composicao = if (temVideo(fonte)) {
            Composition.Builder(EditedMediaItemSequence.Builder(EditedMediaItem.Builder(item).build()).build()).build()
        } else {
            composicaoComTelaPreta(pasta, item, fimMs - inicioMs)
        }
        val t = Transformer.Builder(activity)
            .experimentalSetMp4EditListTrimEnabled(true)
            .addListener(object : Transformer.Listener {
                override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                    transformer = null
                    aoFim(Result.success(destino))
                }

                override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                    transformer = null
                    destino.delete()
                    aoFim(Result.failure(exportException))
                }
            })
            .build()
        transformer = t
        t.start(composicao, destino.absolutePath)
    }

    private fun temVideo(fonte: Uri): Boolean {
        val r = MediaMetadataRetriever()
        return try {
            if (fonte.scheme == "file") r.setDataSource(fonte.path) else r.setDataSource(activity, fonte)
            r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO) == "yes"
        } catch (_: Exception) {
            true // Na dúvida, manda como veio (é o caminho que já funcionava).
        } finally {
            runCatching { r.release() }
        }
    }

    /** Vídeo preto de [duracaoMs] (uma imagem parada a 30 qps) + o som de [audio], numa composição só. */
    private fun composicaoComTelaPreta(pasta: File, audio: MediaItem, duracaoMs: Long): Composition {
        val png = File(pasta, "preto.png")
        val bitmap = Bitmap.createBitmap(640, 360, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.BLACK) }
        png.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
        val imagem = MediaItem.Builder()
            .setUri(Uri.fromFile(png))
            .setMimeType(MimeTypes.IMAGE_PNG)
            .setImageDurationMs(duracaoMs)
            .build()
        val video = EditedMediaItemSequence.Builder(
            EditedMediaItem.Builder(imagem).setDurationUs(duracaoMs * 1000).setFrameRate(30).build(),
        ).build()
        val som = EditedMediaItemSequence.Builder(setOf(C.TRACK_TYPE_AUDIO))
            .addItem(EditedMediaItem.Builder(audio).build())
            .build()
        return Composition.Builder(listOf(video, som)).build()
    }

    fun cancelar() {
        transformer?.cancel()
        transformer = null
    }

    /** Em segundo plano. Devolve o storageKey do trecho enviado. */
    fun enviar(arquivo: File): String = cliente.enviarArquivoParaCriacao(arquivo)

    /** Em segundo plano. Lê as opções (diagnóstico) e pede o orçamento; não cobra nada. */
    fun orcar(storageKey: String, modo: Modo): Orcamento {
        runCatching {
            cliente.chamarFerramentaDeCriacao(
                ClienteMcpDoTopviewParaGeracaoNoChromebrothers.TOOL_GET_CREATION_OPTIONS,
                JSONObject().put("taskType", modo.taskType),
            )
        }
        val req = JSONObject()
            .put("taskType", modo.taskType)
            .put("inputVideos", JSONArray().put(JSONObject().put("storageKey", storageKey)))
            .put("timezone", java.util.TimeZone.getDefault().id)
        modo.separationMode?.let { req.put("separationMode", it) }
        val texto = cliente.chamarFerramentaDeCriacao(ClienteMcpDoTopviewParaGeracaoNoChromebrothers.TOOL_QUOTE_CREATION, req)
        val quoteId = LeituraDaCriacaoDoTopview.quoteId(texto)
            ?: error("O Topview não devolveu o orçamento.\n${texto.take(400)}")
        return Orcamento(modo, quoteId, LeituraDaCriacaoDoTopview.creditos(texto), texto)
    }

    /**
     * Em segundo plano. Os três orçamentos (voz, fundo e sem música, este pedido em cima do trecho original
     * só para saber o preço) já foram confirmados. Voz e fundo correm juntos; quando o fundo chega, ele vai
     * de novo ao Topview para tirar a música (orçado de novo: se ficar mais caro, para antes de cobrar);
     * a música é o fundo menos esse resultado, calculada aqui.
     */
    fun executarTrilhas(orcamentos: List<Orcamento>, cancelado: () -> Boolean, aoEstado: (String) -> Unit): Trilhas {
        val voz = orcamentos.first { it.modo == Modo.VOZ }
        val fundo = orcamentos.first { it.modo == Modo.FUNDO }
        val precoSemMusica = orcamentos.firstOrNull { it.modo == Modo.SEM_MUSICA }?.creditos
        var resultadoDaVoz: Result<File>? = null
        val linhaDaVoz = Thread { resultadoDaVoz = runCatching { executar(voz) {} } }.apply { start() }
        aoEstado(activity.getString(R.string.estudio_trilhas_voz_e_fundo))
        val arquivoDoFundo = executar(fundo) { aoEstado(activity.getString(R.string.estudio_trilhas_voz_e_fundo_estado, it)) }
        try {
            if (cancelado()) error("cancelado")
            aoEstado(activity.getString(R.string.estudio_trilhas_preparando_fundo))
            val trecho = recortarEsperando(arquivoDoFundo.absolutePath, 0L, duracaoMs(arquivoDoFundo))
            val orcamento = orcar(enviar(trecho), Modo.SEM_MUSICA)
            val creditos = orcamento.creditos
            if (creditos != null && precoSemMusica != null && creditos > precoSemMusica + 1e-9) throw PrecoMudou(creditos)
            if (cancelado()) error("cancelado")
            aoEstado(activity.getString(R.string.estudio_trilhas_tirando_musica))
            val efeitos = executar(orcamento) { aoEstado(activity.getString(R.string.estudio_trilhas_tirando_musica_estado, it)) }
            aoEstado(activity.getString(R.string.estudio_trilhas_calculando_musica))
            val musica = calcularMusica(arquivoDoFundo, efeitos)
            linhaDaVoz.join()
            return Trilhas(resultadoDaVoz!!.getOrThrow(), efeitos, musica)
        } finally {
            arquivoDoFundo.delete() // O fundo inteiro não entra no projeto: virou efeitos + música.
        }
    }

    /** [recortar] chamado da thread de trabalho, esperando o fim. */
    private fun recortarEsperando(uri: String, inicioMs: Long, fimMs: Long): File {
        val fim = CountDownLatch(1)
        var resultado: Result<File>? = null
        activity.runOnUiThread {
            recortar(uri, inicioMs, fimMs) {
                resultado = it
                fim.countDown()
            }
        }
        fim.await()
        return resultado!!.getOrElse { throw IllegalStateException(activity.getString(R.string.estudio_separacao_sem_video), it) }
    }

    private fun duracaoMs(arquivo: File): Long {
        val r = MediaMetadataRetriever()
        return try {
            r.setDataSource(arquivo.absolutePath)
            r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: error("Sem duração: ${arquivo.name}")
        } finally {
            runCatching { r.release() }
        }
    }

    /** Música = fundo − efeitos (alinhados e no mesmo volume), num WAV ao lado dos outros resultados. */
    private fun calcularMusica(fundo: File, efeitos: File): File {
        val a = decodificar(fundo)
        val b = decodificar(efeitos)
        val musica = SubtracaoDosSonsSeparados.subtrair(a, b)
        val destino = File(File(activity.filesDir, "midia-do-estudio"), "topview-musica-${System.currentTimeMillis()}.wav")
        destino.writeBytes(SubtracaoDosSonsSeparados.wav(musica))
        return destino
    }

    /** Primeira faixa de áudio do arquivo, decodificada para PCM 16 bits. */
    private fun decodificar(arquivo: File): SubtracaoDosSonsSeparados.Pcm {
        val extrator = MediaExtractor()
        extrator.setDataSource(arquivo.absolutePath)
        val faixa = (0 until extrator.trackCount).firstOrNull {
            extrator.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
        } ?: run {
            extrator.release()
            error("Sem áudio: ${arquivo.name}")
        }
        extrator.selectTrack(faixa)
        val formato = extrator.getTrackFormat(faixa)
        var canais = formato.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
        var taxa = formato.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        val codec = MediaCodec.createDecoderByType(formato.getString(MediaFormat.KEY_MIME)!!)
        var saida = ShortArray(1 shl 20)
        var usados = 0
        try {
            codec.configure(formato, null, null, 0)
            codec.start()
            val info = MediaCodec.BufferInfo()
            var acabouEntrada = false
            var acabouSaida = false
            while (!acabouSaida) {
                if (!acabouEntrada) {
                    val i = codec.dequeueInputBuffer(10_000)
                    if (i >= 0) {
                        val n = extrator.readSampleData(codec.getInputBuffer(i)!!, 0)
                        if (n < 0) {
                            codec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            acabouEntrada = true
                        } else {
                            codec.queueInputBuffer(i, 0, n, extrator.sampleTime, 0)
                            extrator.advance()
                        }
                    }
                }
                val o = codec.dequeueOutputBuffer(info, 10_000)
                if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    canais = codec.outputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    taxa = codec.outputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                } else if (o >= 0) {
                    if (info.size > 0) {
                        val buffer = codec.getOutputBuffer(o)!!
                        buffer.position(info.offset)
                        buffer.limit(info.offset + info.size)
                        val curtos = buffer.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                        val n = curtos.remaining()
                        if (usados + n > saida.size) saida = saida.copyOf(maxOf(saida.size * 2, usados + n))
                        curtos.get(saida, usados, n)
                        usados += n
                    }
                    codec.releaseOutputBuffer(o, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) acabouSaida = true
                }
            }
        } finally {
            runCatching { codec.stop() }
            codec.release()
            extrator.release()
        }
        return SubtracaoDosSonsSeparados.Pcm(saida.copyOf(usados - usados % canais), canais, taxa)
    }

    /** Em segundo plano. Cria (cobra os créditos), espera ficar pronto e baixa o resultado. */
    fun executar(orcamento: Orcamento, aoEstado: (String) -> Unit): File {
        val enviado = cliente.chamarFerramentaDeCriacao(
            ClienteMcpDoTopviewParaGeracaoNoChromebrothers.TOOL_SUBMIT_CREATION,
            JSONObject().put("quoteId", orcamento.quoteId).put("idempotencyKey", UUID.randomUUID().toString()),
        )
        val creationId = LeituraDaCriacaoDoTopview.creationId(enviado)
            ?: error("O Topview não devolveu o id da criação.\n${enviado.take(400)}")
        val limite = System.currentTimeMillis() + 10 * 60_000L
        while (System.currentTimeMillis() < limite) {
            Thread.sleep(4_000L)
            val estado = runCatching {
                cliente.chamarFerramentaDeCriacao(
                    ClienteMcpDoTopviewParaGeracaoNoChromebrothers.TOOL_SHOW_CREATION,
                    JSONObject().put("creationId", creationId),
                )
            }.getOrElse { continue }
            if (LeituraDaCriacaoDoTopview.falhou(estado)) {
                error("O Topview não conseguiu separar.\n${LeituraDaCriacaoDoTopview.motivo(estado).take(300)}")
            }
            val url = if (LeituraDaCriacaoDoTopview.emAndamento(estado)) null else LeituraDaCriacaoDoTopview.urlDoResultado(estado)
            if (url == null) {
                aoEstado(LeituraDaCriacaoDoTopview.estado(estado) ?: "processando")
                continue
            }
            val extensao = LeituraDaCriacaoDoTopview.extensao(url)
            val destino = File(File(activity.filesDir, "midia-do-estudio"), "topview-${orcamento.modo.name.lowercase()}-${System.currentTimeMillis()}.$extensao")
            if (!cliente.baixarParaArquivo(url, destino)) error("Não consegui baixar o resultado do Topview.")
            return destino
        }
        error("O Topview demorou demais. A criação continua no seu Board do Topview.")
    }
}
