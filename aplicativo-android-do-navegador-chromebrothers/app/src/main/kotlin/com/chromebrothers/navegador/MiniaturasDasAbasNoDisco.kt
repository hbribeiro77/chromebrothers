package com.chromebrothers.navegador

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import java.io.File
import java.util.UUID
import java.util.concurrent.Executors

/**
 * Miniaturas da gestão de abas em disco. Na memória elas só existiam para as abas visitadas desde
 * que o app abriu: aba reaberta (ainda não carregada) ou app encerrado pelo Android deixava os cartões
 * pretos. Cada janela (slot) tem os próprios arquivos; o nome vai junto com a aba salva.
 */
class MiniaturasDasAbasNoDisco(context: Context, private val slot: Int) {
    private val pasta = File(context.filesDir, "miniaturas-das-abas").apply { mkdirs() }
    private val principal = Handler(Looper.getMainLooper())
    private val lidas = mutableMapOf<String, Bitmap>()

    fun novaChave(): String = "janela-$slot-${UUID.randomUUID()}.jpg"

    /** Copia o bitmap na hora (o original pode ser reciclado quando chegar a próxima captura). */
    fun gravar(chave: String, miniatura: Bitmap) {
        if (miniatura.isRecycled) return
        val copia = miniatura.copy(Bitmap.Config.ARGB_8888, false) ?: return
        lidas.remove(chave)
        executor.execute {
            runCatching {
                File(pasta, chave).outputStream().use { copia.compress(Bitmap.CompressFormat.JPEG, 80, it) }
            }
            copia.recycle()
        }
    }

    /** Lê fora da thread principal; responde nela (null se não houver arquivo). */
    fun ler(chave: String, aoLer: (Bitmap?) -> Unit) {
        lidas[chave]?.let { pronta ->
            aoLer(pronta)
            return
        }
        executor.execute {
            val bitmap = runCatching { BitmapFactory.decodeFile(File(pasta, chave).path) }.getOrNull()
            principal.post {
                if (bitmap != null) lidas[chave] = bitmap
                aoLer(bitmap)
            }
        }
    }

    /** Gestão de abas fechada: solta as lidas do disco (os cartões já não as mostram). */
    fun soltarLidas() = lidas.clear()

    /** Apaga as miniaturas desta janela que nenhuma aba salva usa mais. */
    fun limpar(emUso: Set<String>) {
        executor.execute {
            pasta.listFiles()
                ?.filter { it.name.startsWith("janela-$slot-") && it.name !in emUso }
                ?.forEach { runCatching { it.delete() } }
        }
    }

    private companion object {
        val executor = Executors.newSingleThreadExecutor()
    }
}
