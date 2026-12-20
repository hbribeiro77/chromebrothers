package com.chromebrothers.navegador

import java.io.File
import java.io.RandomAccessFile

/**
 * Diagnóstico dos clientes MCP em arquivo de cache com teto: passou de [LIMITE] bytes, fica só a parte
 * mais recente ([MANTER] bytes, a partir de uma linha inteira). Cada mensagem é cortada em [LINHA] caracteres.
 */
object DiagnosticoLimitadoEmArquivo {
    const val LIMITE = 4L * 1024 * 1024
    const val MANTER = 2L * 1024 * 1024
    const val LINHA = 20_000

    private val trava = Any()

    fun acrescentar(arquivo: File, mensagem: String) {
        runCatching {
            synchronized(trava) {
                val texto = if (mensagem.length > LINHA) mensagem.take(LINHA) + " …(cortado)" else mensagem
                arquivo.appendText("${System.currentTimeMillis()} $texto\n")
                if (arquivo.length() > LIMITE) aparar(arquivo)
            }
        }
    }

    private fun aparar(arquivo: File) {
        val tamanho = arquivo.length()
        val fim = ByteArray(MANTER.toInt().coerceAtMost(tamanho.toInt()))
        RandomAccessFile(arquivo, "r").use { r ->
            r.seek(tamanho - fim.size)
            r.readFully(fim)
        }
        val quebra = fim.indexOf('\n'.code.toByte()).let { if (it < 0) 0 else it + 1 }
        val tmp = File(arquivo.parentFile, arquivo.name + ".tmp")
        tmp.outputStream().use { it.write(fim, quebra, fim.size - quebra) }
        if (!tmp.renameTo(arquivo)) {
            arquivo.delete()
            tmp.renameTo(arquivo)
        }
    }
}
