package com.chromebrothers.navegador

import android.content.Context
import android.util.AtomicFile
import android.util.Log
import com.chromebrothers.navegador.regras.Favorito
import com.chromebrothers.navegador.regras.FavoritosDoNavegador
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID
import java.util.concurrent.Executors

/**
 * Favoritos guardados em files/favoritos.json, os mesmos para todas as janelas. Lidos uma vez; cada
 * mudança vai para o disco numa thread própria. Usar só na thread principal.
 */
object FavoritosDoNavegadorChromebrothers {
    private const val TAG = "ChromeBrothersFavoritos"
    private val gravador = Executors.newSingleThreadExecutor()
    private var arquivo: AtomicFile? = null
    private var colecao = FavoritosDoNavegador()
    private val ouvintes = mutableListOf<() -> Unit>()

    fun iniciar(context: Context) {
        if (arquivo != null) return
        val novo = AtomicFile(File(context.applicationContext.filesDir, "favoritos.json"))
        arquivo = novo
        colecao = runCatching { ler(novo) }.onFailure { Log.w(TAG, "falha ao ler favoritos: $it") }
            .getOrNull() ?: FavoritosDoNavegador()
    }

    fun atual(): FavoritosDoNavegador = colecao

    fun novoId(): String = UUID.randomUUID().toString()

    fun aoMudar(ouvinte: () -> Unit) {
        ouvintes += ouvinte
    }

    fun deixarDeOuvir(ouvinte: () -> Unit) {
        ouvintes -= ouvinte
    }

    fun alterar(mudanca: (FavoritosDoNavegador) -> FavoritosDoNavegador) {
        val nova = mudanca(colecao)
        if (nova === colecao) return
        colecao = nova
        val texto = paraJson(nova)
        val destino = arquivo
        if (destino != null) {
            gravador.execute {
                var saida: java.io.FileOutputStream? = null
                try {
                    saida = destino.startWrite()
                    saida.write(texto.toByteArray(Charsets.UTF_8))
                    destino.finishWrite(saida)
                } catch (erro: Exception) {
                    saida?.let { destino.failWrite(it) }
                    Log.w(TAG, "falha ao salvar favoritos: $erro")
                }
            }
        }
        ouvintes.toList().forEach { it() }
    }

    private fun ler(origem: AtomicFile): FavoritosDoNavegador {
        if (!origem.baseFile.exists()) return FavoritosDoNavegador()
        val lista = JSONObject(origem.readFully().toString(Charsets.UTF_8)).optJSONArray("itens") ?: JSONArray()
        val itens = (0 until lista.length()).mapNotNull { i ->
            val item = lista.optJSONObject(i) ?: return@mapNotNull null
            val id = item.optString("id").takeIf { it.isNotBlank() } ?: return@mapNotNull null
            Favorito(
                id = id,
                titulo = item.optString("titulo"),
                endereco = item.optString("endereco").takeIf { it.isNotBlank() },
                pai = item.optString("pai").takeIf { it.isNotBlank() },
                criadoEmMs = item.optLong("criadoEm"),
            )
        }
        return FavoritosDoNavegador(itens)
    }

    private fun paraJson(colecao: FavoritosDoNavegador): String {
        val itens = JSONArray()
        colecao.itens.forEach { item ->
            itens.put(
                JSONObject()
                    .put("id", item.id)
                    .put("titulo", item.titulo)
                    .put("criadoEm", item.criadoEmMs)
                    .apply {
                        item.endereco?.let { put("endereco", it) }
                        item.pai?.let { put("pai", it) }
                    },
            )
        }
        return JSONObject().put("versao", 1).put("itens", itens).toString()
    }
}
