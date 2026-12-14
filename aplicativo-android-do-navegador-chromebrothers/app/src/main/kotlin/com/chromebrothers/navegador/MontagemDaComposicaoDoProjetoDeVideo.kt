package com.chromebrothers.navegador

import kotlin.math.roundToLong
import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.media3.common.C
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.Size
import androidx.media3.common.audio.ChannelMixingAudioProcessor
import androidx.media3.common.audio.ChannelMixingMatrix
import androidx.media3.common.audio.SpeedProvider
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Presentation
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import com.chromebrothers.navegador.regras.ClipeDoProjetoDeVideo
import com.chromebrothers.navegador.regras.TrilhasDeVideoDoEstudio
import com.chromebrothers.navegador.regras.EdicaoDoProjetoDeVideoDoEstudio
import com.chromebrothers.navegador.regras.EdicaoDosAudiosDoProjetoDeVideo
import com.chromebrothers.navegador.regras.PedacoDaFaixaDeAudio
import com.chromebrothers.navegador.regras.ProjetoDeVideoDoEstudio
import java.io.File

/**
 * Projeto do Estúdio → Composition do Media3. A mesma composição alimenta a prévia (CompositionPlayer)
 * e a exportação (Transformer), então o que se vê é o que sai.
 */
@UnstableApi
object MontagemDaComposicaoDoProjetoDeVideo {
    @Volatile private var telaPreta: Uri? = null

    /** Gera (uma vez) a imagem preta dos vãos sem clipe em nenhuma trilha. */
    fun preparar(context: Context) {
        if (telaPreta != null) return
        runCatching {
            val arquivo = File(context.cacheDir, "estudio-tela-preta.png")
            if (!arquivo.isFile) {
                val bmp = android.graphics.Bitmap.createBitmap(16, 16, android.graphics.Bitmap.Config.ARGB_8888)
                bmp.eraseColor(android.graphics.Color.BLACK)
                arquivo.outputStream().use { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
                bmp.recycle()
            }
            telaPreta = Uri.fromFile(arquivo)
        }
    }

    /** Tamanho de saída: o lado maior do 1º clipe (640–1920), na proporção de saída. */
    private fun tamanhoDeSaida(projeto: ProjetoDeVideoDoEstudio): Size {
        val c = projeto.clipes.minByOrNull { it.posicaoMs }
        val l = c?.largura?.takeIf { it > 0 } ?: 1920
        val a = c?.altura?.takeIf { it > 0 } ?: 1080
        val razao = EdicaoDoProjetoDeVideoDoEstudio.razaoDeSaida(projeto) ?: (l.toFloat() / a)
        val lado = maxOf(l, a).coerceIn(640, 1920).toFloat()
        val (w, h) = if (razao >= 1f) lado to lado / razao else lado * razao to lado
        return Size((w / 2).toInt() * 2, (h / 2).toInt() * 2)
    }

    /**
     * O vídeo é uma sequência só: em cada trecho, o clipe da trilha visível mais alta (ver
     * [TrilhasDeVideoDoEstudio.achatar]); preto onde não há nada. O som de cada trilha de vídeo vai numa
     * sequência só de áudio, e o das trilhas de áudio também; o Media3 mistura tudo.
     */
    fun montar(projeto0: ProjetoDeVideoDoEstudio): Composition? {
        val projeto = TrilhasDeVideoDoEstudio.organizar(projeto0)
        if (projeto.clipes.isEmpty()) return null
        val total = EdicaoDoProjetoDeVideoDoEstudio.duracaoTotalMs(projeto)
        val tamanho = tamanhoDeSaida(projeto)
        // Todos no mesmo quadro: a proporção escolhida (cortando) ou a do 1º clipe (com faixas).
        val layout = if (projeto.proporcao.razao != null) Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP else Presentation.LAYOUT_SCALE_TO_FIT
        val quadro = listOf<Effect>(Presentation.createForWidthAndHeight(tamanho.width, tamanho.height, layout))
        val itens = TrilhasDeVideoDoEstudio.achatar(projeto).map { s ->
            s.clipe?.let { itemDeVideo(it, quadro) } ?: itemPreto(s.fimNaLinhaMs - s.inicioNaLinhaMs, quadro)
        }
        val sequencia = EditedMediaItemSequence.Builder(itens)
            // Só imagem: o som vem das sequências de áudio, mas a de vídeo precisa de uma faixa (silêncio).
            .experimentalSetForceAudioTrack(true)
            .build()
        val sons = TrilhasDeVideoDoEstudio.sons(projeto).map { (t, pedacos) ->
            val processadores = if (t.volume == 1f) emptyList() else listOf(volume(t.volume))
            val s = EditedMediaItemSequence.Builder(setOf(C.TRACK_TYPE_AUDIO))
            var fim = 0L
            pedacos.forEach { pd ->
                when (pd) {
                    is TrilhasDeVideoDoEstudio.PedacoDeSom.Silencio -> {
                        s.addGap(pd.duracaoMs * 1000)
                        fim += pd.duracaoMs
                    }
                    is TrilhasDeVideoDoEstudio.PedacoDeSom.Trecho -> {
                        s.addItem(itemSoDeSom(pd.clipe, processadores))
                        fim += pd.clipe.duracaoNaLinhaMs
                    }
                }
            }
            completarAte(s, fim, total)
            s.build()
        }
        // Trilhas de áudio: uma sequência só de áudio por faixa, com silêncio entre os blocos.
        val faixasDeAudio = EdicaoDosAudiosDoProjetoDeVideo
            .pedacosDasFaixas(projeto, total)
            .map { pedacos ->
                val faixa = EditedMediaItemSequence.Builder(setOf(C.TRACK_TYPE_AUDIO))
                var fim = 0L
                pedacos.forEach { pedaco ->
                    when (pedaco) {
                        is PedacoDaFaixaDeAudio.Silencio -> {
                            faixa.addGap(pedaco.duracaoMs * 1000)
                            fim += pedaco.duracaoMs
                        }
                        is PedacoDaFaixaDeAudio.Trecho -> {
                            faixa.addItem(itemDeAudio(pedaco))
                            fim += ((pedaco.fimMs - pedaco.inicioMs) / pedaco.audio.velocidade.toDouble()).roundToLong()
                        }
                    }
                }
                completarAte(faixa, fim, total)
                faixa.build()
            }
        return Composition.Builder(listOf(sequencia) + sons + faixasDeAudio).build()
    }

    /**
     * Sequência de som que acaba antes do vídeo: o resto vira silêncio. Sem isso, com a agulha depois do
     * fim dela, o CompositionPlayer fica esperando essa sequência e o play não começa.
     */
    private fun completarAte(s: EditedMediaItemSequence.Builder, fimMs: Long, totalMs: Long) {
        if (totalMs - fimMs > 1) s.addGap((totalMs - fimMs) * 1000)
    }

    private fun itemPreto(duracaoMs: Long, efeitos: List<Effect>): EditedMediaItem {
        val uri = telaPreta ?: throw IllegalStateException("tela preta não preparada")
        val imagem = MediaItem.Builder().setUri(uri).setMimeType(MimeTypes.IMAGE_PNG).setImageDurationMs(duracaoMs).build()
        return EditedMediaItem.Builder(imagem)
            .setDurationUs(duracaoMs * 1000)
            .setFrameRate(30)
            .setEffects(Effects(emptyList(), efeitos))
            .build()
    }

    /** Só a imagem do clipe (o som dele vai na sequência de áudio da trilha). */
    private fun itemDeVideo(clipe: ClipeDoProjetoDeVideo, efeitos: List<Effect>): EditedMediaItem {
        if (clipe.ehImagem) {
            // Imagem parada: vira vídeo de [duracaoDoTrechoMs] a 30 qps.
            val duracao = clipe.duracaoDoTrechoMs
            val imagem = MediaItem.Builder()
                .setUri(Uri.parse(clipe.uri))
                .setMimeType(mimeDaImagem(clipe.uri))
                .setImageDurationMs(duracao)
                .build()
            return EditedMediaItem.Builder(imagem)
                .setDurationUs(duracao * 1000)
                .setFrameRate(30)
                .setEffects(Effects(emptyList(), efeitos))
                .build()
        }
        val midia = MediaItem.Builder()
            .setUri(Uri.parse(clipe.uri))
            .setClippingConfiguration(
                MediaItem.ClippingConfiguration.Builder()
                    .setStartPositionMs(clipe.inicioMs)
                    .setEndPositionMs(clipe.fimMs)
                    .build(),
            )
            .build()
        return EditedMediaItem.Builder(midia)
            // A prévia (CompositionPlayer) exige a duração do arquivo inteiro, antes do recorte.
            .setDurationUs(clipe.duracaoDaFonteMs * 1000)
            .setRemoveAudio(true)
            .apply { if (clipe.velocidade != 1f) setSpeed(velocidadeFixa(clipe.velocidade)) }
            .setEffects(Effects(emptyList(), efeitos))
            .build()
    }

    private fun itemSoDeSom(c: ClipeDoProjetoDeVideo, processadores: List<androidx.media3.common.audio.AudioProcessor>): EditedMediaItem {
        val midia = MediaItem.Builder()
            .setUri(Uri.parse(c.uri))
            .setClippingConfiguration(
                MediaItem.ClippingConfiguration.Builder()
                    .setStartPositionMs(c.inicioMs)
                    .setEndPositionMs(c.fimMs)
                    .build(),
            )
            .build()
        return EditedMediaItem.Builder(midia)
            .setDurationUs(c.duracaoDaFonteMs * 1000)
            .setRemoveVideo(true)
            .apply { if (c.velocidade != 1f) setSpeed(velocidadeFixa(c.velocidade)) }
            .setEffects(Effects(processadores, emptyList()))
            .build()
    }

    private fun itemDeAudio(pedaco: PedacoDaFaixaDeAudio.Trecho): EditedMediaItem {
        val a = pedaco.audio
        val midia = MediaItem.Builder()
            .setUri(Uri.parse(a.uri))
            .setClippingConfiguration(
                MediaItem.ClippingConfiguration.Builder()
                    .setStartPositionMs(pedaco.inicioMs)
                    .setEndPositionMs(pedaco.fimMs)
                    .build(),
            )
            .build()
        val processadores = if (a.volume == 1f) emptyList() else listOf(volume(a.volume))
        return EditedMediaItem.Builder(midia)
            .setDurationUs(a.duracaoDaFonteMs * 1000)
            .setRemoveVideo(true)
            .apply { if (a.velocidade != 1f) setSpeed(velocidadeFixa(a.velocidade)) }
            .setEffects(Effects(processadores, emptyList()))
            .build()
    }

    /** Ganho constante em cada canal (mono até 7.1), sem misturar canais. */
    private fun volume(ganho: Float) = ChannelMixingAudioProcessor().apply {
        (1..8).forEach { canais -> putChannelMixingMatrix(ChannelMixingMatrix.createForConstantGain(canais, canais).scaleBy(ganho)) }
    }

    private fun mimeDaImagem(uri: String): String = when (uri.substringAfterLast('.').substringBefore('?').lowercase()) {
        "jpg", "jpeg" -> MimeTypes.IMAGE_JPEG
        "webp" -> MimeTypes.IMAGE_WEBP
        "bmp" -> MimeTypes.IMAGE_BMP
        "heic", "heif" -> MimeTypes.IMAGE_HEIF
        else -> MimeTypes.IMAGE_PNG
    }

    private fun velocidadeFixa(velocidade: Float) = object : SpeedProvider {
        override fun getSpeed(timeUs: Long): Float = velocidade
        override fun getNextSpeedChangeTimeUs(timeUs: Long): Long = C.TIME_UNSET
    }
}

/** Exporta o projeto para MP4 (H.264 + AAC), com progresso. Um por vez. */
@UnstableApi
class ExportacaoDoProjetoDeVideoDoEstudio(private val context: Context) {
    private val principal = Handler(Looper.getMainLooper())
    private var transformerAtual: Transformer? = null
    private var acompanhar: Runnable? = null

    fun exportando(): Boolean = transformerAtual != null

    fun exportar(
        projeto: ProjetoDeVideoDoEstudio,
        aoProgresso: (Int) -> Unit,
        aoTerminar: (Result<File>) -> Unit,
    ) {
        MontagemDaComposicaoDoProjetoDeVideo.preparar(context)
        val composicao = MontagemDaComposicaoDoProjetoDeVideo.montar(projeto)
        if (composicao == null) {
            aoTerminar(Result.failure(IllegalStateException("projeto vazio")))
            return
        }
        val destino = File(context.cacheDir, "exportacao-do-estudio").apply { mkdirs() }
            .let { pasta ->
                pasta.listFiles()?.forEach { it.delete() }
                File(pasta, "estudio-${System.currentTimeMillis()}.mp4")
            }
        val progresso = ProgressHolder()
        val transformer = Transformer.Builder(context)
            .setVideoMimeType(MimeTypes.VIDEO_H264)
            .setAudioMimeType(MimeTypes.AUDIO_AAC)
            .addListener(object : Transformer.Listener {
                override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                    encerrar()
                    aoTerminar(Result.success(destino))
                }

                override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                    android.util.Log.w("EstudioVideo", "exportação falhou: ${exportException.errorCodeName}", exportException)
                    encerrar()
                    destino.delete()
                    aoTerminar(Result.failure(exportException))
                }
            })
            .build()
        transformerAtual = transformer
        val tarefa = object : Runnable {
            override fun run() {
                val atual = transformerAtual ?: return
                if (atual.getProgress(progresso) == Transformer.PROGRESS_STATE_AVAILABLE) aoProgresso(progresso.progress)
                principal.postDelayed(this, 250L)
            }
        }
        acompanhar = tarefa
        transformer.start(composicao, destino.absolutePath)
        principal.postDelayed(tarefa, 250L)
    }

    fun cancelar() {
        transformerAtual?.cancel()
        encerrar()
    }

    private fun encerrar() {
        acompanhar?.let { principal.removeCallbacks(it) }
        acompanhar = null
        transformerAtual = null
    }
}
