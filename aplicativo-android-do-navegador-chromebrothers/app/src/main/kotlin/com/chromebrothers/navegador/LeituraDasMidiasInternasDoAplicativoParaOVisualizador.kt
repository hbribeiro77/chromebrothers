package com.chromebrothers.navegador

import android.content.Context
import com.chromebrothers.navegador.regras.ArquivoDeMidiaSalvoNaGaveta
import com.chromebrothers.navegador.regras.ArquivoSemPrompt
import com.chromebrothers.navegador.regras.MidiaGeradaViaMcpListadaNoVisualizadorDeMidiaDaColecao
import com.chromebrothers.navegador.regras.OrigemDaMidiaNoVisualizadorDeMidia
import com.chromebrothers.navegador.regras.RespostaJsonDaPonteDeGeracaoMcp
import java.io.File

/**
 * Imagens e vídeos guardados nas pastas internas do app, lidos direto do disco. A biblioteca da
 * gaveta só guarda os 40 mais recentes; o que passa disso some da lista mas o arquivo fica — aqui
 * ele volta a aparecer. A biblioteca só ajuda a classificar (origem) e a evitar duplicata com a Galeria.
 * Chamado fora da thread principal.
 */
class LeituraDasMidiasInternasDoAplicativoParaOVisualizador(private val context: Context) {
    private val regra = MidiaGeradaViaMcpListadaNoVisualizadorDeMidiaDaColecao

    fun listar(): List<ArquivoDeMidiaSalvoNaGaveta> {
        CatalogoDaMidiaNoAparelho.iniciar(context)
        // Cards dos geradores: arquivo → receita exata (também os que já foram para a Galeria).
        runCatching { CatalogoDaMidiaNoAparelho.absorverCards(context.filesDir) }
        val todos = runCatching { videos() }.getOrDefault(emptyList()) +
            runCatching { imagens() }.getOrDefault(emptyList()) +
            runCatching { daPastaDoEstudio() }.getOrDefault(emptyList())
        // Gerações antigas sem prompt: tenta casar com as receitas guardadas (uma vez por execução).
        runCatching {
            CatalogoDaMidiaNoAparelho.recuperarPeloHistoricoDeReceitas(
                context,
                todos.filter { it.categoria == OrigemDaMidiaNoVisualizadorDeMidia.GERADOS.chave }.map {
                    ArquivoSemPrompt(it.uri, it.nomeDoArquivo, it.instante, it.mime.startsWith("video/"))
                },
            )
        }
        return todos
    }

    private fun videos(): List<ArquivoDeMidiaSalvoNaGaveta> {
        val pasta = File(context.filesDir, regra.PASTA_DOS_VIDEOS)
        val biblioteca = runCatching {
            GravacaoDaBibliotecaDeVideosNoArmazenamentoDoAplicativo(context).carregar().listar()
        }.getOrDefault(emptyList())
        CatalogoDaMidiaNoAparelho.absorverVideos(context.filesDir, biblioteca)
        val instantes = biblioteca
            .filter { it.caminhoLocal.isNotBlank() }
            .associate { File(it.caminhoLocal).name to it.instante }
        return arquivos(pasta, EXTENSOES_DE_VIDEO).map { arquivo ->
            item(
                arquivo,
                instante = instantes[arquivo.name] ?: arquivo.lastModified(),
                mime = "video/mp4",
                origem = OrigemDaMidiaNoVisualizadorDeMidia.doVideoInterno(arquivo.name),
            )
        }
    }

    private fun imagens(): List<ArquivoDeMidiaSalvoNaGaveta> {
        val pasta = File(context.filesDir, regra.PASTA_DAS_IMAGENS)
        val biblioteca = runCatching {
            GravacaoDaBibliotecaDeImagensCapturadasNoArmazenamentoDoAplicativo(context).carregar().listar()
        }.getOrDefault(emptyList())
        CatalogoDaMidiaNoAparelho.absorverImagens(pasta, biblioteca)
        val naBiblioteca = biblioteca
            .associateBy { item -> item.caminhoLocal.takeIf { it.isNotBlank() }?.let { File(it).name } ?: item.nomeDoArquivo }
        return arquivos(pasta, EXTENSOES_DE_IMAGEM).mapNotNull { arquivo ->
            val item = naBiblioteca[arquivo.name]
            // Captura que também foi para a Galeria: a cópia de lá já aparece (em "Galeria").
            if (item != null && item.naGaleria && !item.uriDaGaleria.isNullOrBlank()) return@mapNotNull null
            item(
                arquivo,
                instante = item?.instante ?: arquivo.lastModified(),
                mime = mimeDaImagem(arquivo.name),
                origem = OrigemDaMidiaNoVisualizadorDeMidia.daImagemInterna(item?.origem),
            )
        }
    }

    /** Quadros congelados e afins do Estúdio; as cópias de arquivos da galeria (`galeria-…`) ficam de fora. */
    private fun daPastaDoEstudio(): List<ArquivoDeMidiaSalvoNaGaveta> {
        val pasta = File(context.filesDir, PASTA_DO_ESTUDIO)
        return arquivos(pasta, EXTENSOES_DE_IMAGEM + EXTENSOES_DE_VIDEO)
            .filterNot { it.name.startsWith("galeria-") }
            .map { arquivo ->
                val video = arquivo.extension.lowercase() in EXTENSOES_DE_VIDEO
                item(
                    arquivo,
                    instante = arquivo.lastModified(),
                    mime = if (video) "video/mp4" else mimeDaImagem(arquivo.name),
                    origem = OrigemDaMidiaNoVisualizadorDeMidia.ESTUDIO,
                )
            }
    }

    private fun arquivos(pasta: File, extensoes: Set<String>): List<File> =
        pasta.listFiles().orEmpty().filter { it.isFile && it.length() > 0L && it.extension.lowercase() in extensoes }

    private fun item(arquivo: File, instante: Long, mime: String, origem: OrigemDaMidiaNoVisualizadorDeMidia) =
        ArquivoDeMidiaSalvoNaGaveta(
            uri = RespostaJsonDaPonteDeGeracaoMcp.fileUrlDeCaminho(arquivo.absolutePath),
            nomeDoArquivo = arquivo.name,
            instante = instante,
            tamanho = arquivo.length(),
            mime = mime,
            categoria = origem.chave,
        )

    private fun mimeDaImagem(nome: String): String = when (nome.substringAfterLast('.').lowercase()) {
        "png" -> "image/png"
        "webp" -> "image/webp"
        "gif" -> "image/gif"
        else -> "image/jpeg"
    }

    private companion object {
        const val PASTA_DO_ESTUDIO = "midia-do-estudio"
        val EXTENSOES_DE_VIDEO = setOf("mp4", "webm", "mov", "m4v", "mkv")
        val EXTENSOES_DE_IMAGEM = setOf("jpg", "jpeg", "png", "webp", "gif")
    }
}
