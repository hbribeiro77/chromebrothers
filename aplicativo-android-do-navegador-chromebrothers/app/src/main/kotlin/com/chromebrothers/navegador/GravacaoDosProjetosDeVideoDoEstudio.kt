package com.chromebrothers.navegador

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.chromebrothers.navegador.regras.EdicaoDoProjetoDeVideoDoEstudio
import com.chromebrothers.navegador.regras.ProjetoDeVideoDoEstudio
import java.io.File
import java.util.UUID

/**
 * Projetos do editor de vídeo do Estúdio: uma pasta por projeto, com o texto do projeto e uma capa
 * (o primeiro quadro), em `projetos-de-video-do-estudio/<id>/`. Os vídeos em si não são copiados:
 * o projeto aponta para os arquivos da biblioteca.
 */
class GravacaoDosProjetosDeVideoDoEstudio(private val raiz: File) {
    constructor(contexto: Context) : this(File(contexto.filesDir, "projetos-de-video-do-estudio"))

    private val trava = Any()

    fun novoId(): String = "video-" + UUID.randomUUID().toString().take(12)

    /** Do mais recente para o mais antigo. */
    fun listar(): List<String> = synchronized(trava) {
        raiz.listFiles()
            ?.filter { it.isDirectory && aceito(it.name) && File(it, ARQUIVO).isFile }
            ?.sortedByDescending { File(it, ARQUIVO).lastModified() }
            ?.map { it.name }
            .orEmpty()
    }

    fun instante(id: String): Long = pasta(id)?.let { File(it, ARQUIVO).lastModified() } ?: 0L

    fun carregar(id: String): ProjetoDeVideoDoEstudio? = synchronized(trava) {
        val arquivo = pasta(id)?.let { File(it, ARQUIVO) }?.takeIf { it.isFile } ?: return null
        runCatching { EdicaoDoProjetoDeVideoDoEstudio.desserializar(arquivo.readText()) }.getOrNull()
    }

    fun guardar(id: String, projeto: ProjetoDeVideoDoEstudio, capa: Bitmap?) = synchronized(trava) {
        if (!aceito(id)) return@synchronized
        val pasta = File(raiz, id).apply { mkdirs() }
        if (capa != null && !capa.isRecycled) {
            runCatching { File(pasta, CAPA).outputStream().use { capa.compress(Bitmap.CompressFormat.JPEG, 82, it) } }
        }
        val temporario = File(pasta, "$ARQUIVO.tmp")
        temporario.writeText(EdicaoDoProjetoDeVideoDoEstudio.serializar(projeto))
        temporario.renameTo(File(pasta, ARQUIVO))
    }

    fun capa(id: String, lado: Int): Bitmap? = synchronized(trava) {
        val arquivo = pasta(id)?.let { File(it, CAPA) }?.takeIf { it.isFile } ?: return null
        val limites = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(arquivo.absolutePath, limites)
        var amostra = 1
        while (limites.outWidth / (amostra * 2) >= lado && limites.outHeight / (amostra * 2) >= lado) amostra *= 2
        BitmapFactory.decodeFile(arquivo.absolutePath, BitmapFactory.Options().apply { inSampleSize = amostra })
    }

    /** Imagens de referência dos planos do projeto (apagadas junto com ele). */
    fun pastaDasReferencias(id: String): File? = pasta(id)?.let { File(it, "refs-dos-planos") }

    fun apagar(id: String) = synchronized(trava) {
        pasta(id)?.deleteRecursively()
    }

    private fun pasta(id: String): File? = if (aceito(id)) File(raiz, id) else null

    companion object {
        private const val ARQUIVO = "projeto.txt"
        private const val CAPA = "capa.jpg"

        /** Só nomes gerados aqui (sem barras nem ".."). */
        fun aceito(id: String): Boolean = id.startsWith("video-") && id.all { it.isLetterOrDigit() || it == '-' }
    }
}
