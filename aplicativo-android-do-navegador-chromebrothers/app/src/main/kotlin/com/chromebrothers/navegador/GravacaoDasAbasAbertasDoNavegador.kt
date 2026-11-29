package com.chromebrothers.navegador

import android.content.Context
import android.util.AtomicFile
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.Executors

/**
 * Estado do Gecko de uma aba. Virar texto custa caro (há estados de 200 KB): só acontece na thread de
 * gravação e uma vez por estado, e as abas que não mudaram reaproveitam o texto já pronto.
 */
class EstadoDaAbaParaGravar(gerar: () -> String?) {
    val texto: String? by lazy { runCatching(gerar).getOrNull()?.takeIf { it.isNotBlank() } }

    /** Já entre aspas e escapado, pronto para entrar no JSON. */
    val json: String? by lazy { texto?.let { JSONObject.quote(it) } }
}

/** Uma aba como foi salva: endereço, título e o estado do Gecko (histórico de voltar/avançar). */
data class AbaSalvaDoNavegador(
    val titulo: String,
    val endereco: String,
    val estadoDaSessao: EstadoDaAbaParaGravar?,
    /** Arquivo da miniatura da gestão de abas (em MiniaturasDasAbasNoDisco), se houver. */
    val miniatura: String? = null,
)

data class JanelaSalvaDoNavegador(
    val abas: List<AbaSalvaDoNavegador>,
    val indiceDaAtiva: Int,
)

/**
 * Guarda as abas abertas de cada janela (slot) num arquivo próprio, para reabrir tudo
 * na próxima vez que o app abrir — como o Chrome.
 */
class GravacaoDasAbasAbertasDoNavegador(context: Context, slot: Int) {
    private val arquivo = AtomicFile(
        File(File(context.filesDir, "abas-abertas").apply { mkdirs() }, "janela-$slot.json"),
    )

    fun ler(): JanelaSalvaDoNavegador? = runCatching {
        if (!arquivo.baseFile.exists()) return null
        val json = JSONObject(arquivo.readFully().toString(Charsets.UTF_8))
        val lista = json.optJSONArray("abas") ?: JSONArray()
        val abas = (0 until lista.length()).mapNotNull { indice ->
            val item = lista.optJSONObject(indice) ?: return@mapNotNull null
            val endereco = item.optString("endereco").trim()
            if (endereco.isEmpty()) return@mapNotNull null
            AbaSalvaDoNavegador(
                titulo = item.optString("titulo"),
                endereco = endereco,
                estadoDaSessao = item.optString("estado").takeIf { it.isNotBlank() }
                    ?.let { texto -> EstadoDaAbaParaGravar { texto } },
                miniatura = item.optString("miniatura").takeIf { it.isNotBlank() },
            )
        }
        JanelaSalvaDoNavegador(abas, json.optInt("ativa", 0))
    }.onFailure { Log.w(TAG, "falha ao ler abas salvas: $it") }.getOrNull()

    fun gravar(janela: JanelaSalvaDoNavegador) {
        gravador.execute {
            var saida: java.io.FileOutputStream? = null
            try {
                val texto = montar(janela)
                if (texto == ultimoTextoGravado) return@execute
                saida = arquivo.startWrite()
                saida.write(texto.toByteArray(Charsets.UTF_8))
                arquivo.finishWrite(saida)
                ultimoTextoGravado = texto
            } catch (erro: Exception) {
                saida?.let { arquivo.failWrite(it) }
                Log.w(TAG, "falha ao salvar abas: $erro")
            }
        }
    }

    private fun montar(janela: JanelaSalvaDoNavegador): String = buildString {
        append("{\"versao\":1,\"ativa\":").append(janela.indiceDaAtiva).append(",\"abas\":[")
        janela.abas.forEachIndexed { indice, aba ->
            if (indice > 0) append(',')
            append("{\"titulo\":").append(JSONObject.quote(aba.titulo))
            append(",\"endereco\":").append(JSONObject.quote(aba.endereco))
            aba.miniatura?.let { append(",\"miniatura\":").append(JSONObject.quote(it)) }
            aba.estadoDaSessao?.json?.let { append(",\"estado\":").append(it) }
            append('}')
        }
        append("]}")
    }

    /** Só a thread de gravação mexe. */
    private var ultimoTextoGravado: String? = null

    fun apagar() {
        gravador.execute {
            ultimoTextoGravado = null
            runCatching { arquivo.delete() }
        }
    }

    companion object {
        private const val TAG = "ChromeBrothersAbas"
        private val gravador = Executors.newSingleThreadExecutor { r -> Thread(r, "abas-salvas") }
    }
}
