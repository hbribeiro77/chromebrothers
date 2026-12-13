package com.chromebrothers.navegador

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.media3.common.C
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.audio.ChannelMixingAudioProcessor
import androidx.media3.common.audio.ChannelMixingMatrix
import androidx.media3.common.audio.SpeedProvider
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Brightness
import androidx.media3.effect.Presentation
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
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
    fun montar(projeto: ProjetoDeVideoDoEstudio): Composition? {
        if (projeto.clipes.isEmpty()) return null
        // Todos os clipes saem no mesmo quadro: a proporção escolhida (cortando) ou a do 1º clipe (com faixas).
        val razao = EdicaoDoProjetoDeVideoDoEstudio.razaoDeSaida(projeto)
        val apresentacao: Effect? = razao?.let {
            Presentation.createForAspectRatio(
                it,
                if (projeto.proporcao.razao != null) Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP else Presentation.LAYOUT_SCALE_TO_FIT,
            )
        }
        // Trilha de vídeo: escondida sai preta; muda/volume valem para o som de todos os clipes.
        val trilha = projeto.trilhaDeVideo
        val efeitosDeImagem: List<Effect> = listOfNotNull(apresentacao, if (trilha.visivel) null else Brightness(-1f))
        val processadoresDoSom = if (trilha.volume == 1f) emptyList() else listOf(volume(trilha.volume))
        val itens = projeto.clipes.map { clipe ->
            if (clipe.ehImagem) {
                // Imagem parada: vira vídeo de [duracaoDoTrechoMs] a 30 qps.
                val duracao = clipe.duracaoDoTrechoMs
                val imagem = MediaItem.Builder()
                    .setUri(Uri.parse(clipe.uri))
                    .setMimeType(mimeDaImagem(clipe.uri))
                    .setImageDurationMs(duracao)
                    .build()
                return@map EditedMediaItem.Builder(imagem)
                    .setDurationUs(duracao * 1000)
                    .setFrameRate(30)
                    .setEffects(Effects(emptyList(), efeitosDeImagem))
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
            EditedMediaItem.Builder(midia)
                // A prévia (CompositionPlayer) exige a duração do arquivo inteiro, antes do recorte.
                .setDurationUs(clipe.duracaoDaFonteMs * 1000)
                .setRemoveAudio(clipe.semAudio || trilha.mudo)
                .apply { if (clipe.velocidade != 1f) setSpeed(velocidadeFixa(clipe.velocidade)) }
                .setEffects(Effects(processadoresDoSom, efeitosDeImagem))
                .build()
        }
        val sequencia = EditedMediaItemSequence.Builder(itens)
            // Clipes sem áudio (ou com o áudio tirado) no meio de outros: o silêncio preenche.
            .experimentalSetForceAudioTrack(true)
            .build()
        // Faixa de áudio: uma sequência só de áudio por faixa, com silêncio entre os blocos; o Media3 mistura.
        val faixasDeAudio = EdicaoDosAudiosDoProjetoDeVideo
            .pedacosDasFaixas(projeto, EdicaoDoProjetoDeVideoDoEstudio.duracaoTotalMs(projeto))
            .map { pedacos ->
                val faixa = EditedMediaItemSequence.Builder(setOf(C.TRACK_TYPE_AUDIO))
                pedacos.forEach { pedaco ->
                    when (pedaco) {
                        is PedacoDaFaixaDeAudio.Silencio -> faixa.addGap(pedaco.duracaoMs * 1000)
                        is PedacoDaFaixaDeAudio.Trecho -> faixa.addItem(itemDeAudio(pedaco))
                    }
                }
                faixa.build()
            }
        return Composition.Builder(listOf(sequencia) + faixasDeAudio).build()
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
