package com.chromebrothers.navegador

import com.chromebrothers.navegador.regras.EscolhaDoPedidoDeImagemDoTopview
import org.json.JSONArray
import org.json.JSONObject

/**
 * Lê as respostas de `topview_get_generation_config(type=image, taskType=…)` e monta
 * `{ok, itens:[{id, nome, tarefas:[…], maxImagens?}]}`: `id` = `submitModel`; cada tarefa guarda
 * campos obrigatórios, opções e padrões de proporção/resolução (o envio usa isso depois).
 */
object LeituraDosModelosDeImagemDaConfiguracaoDoTopview {
    private class Juntado(val nome: String) {
        val tarefas = linkedMapOf<String, JSONObject>()
        var maxImagens: Int? = null
    }

    fun jsonParaPonte(brutos: List<String>): String {
        val modelos = linkedMapOf<String, Juntado>()
        brutos.forEach { bruto ->
            val (tarefaDoBloco, lista) = modelosDe(bruto) ?: return@forEach
            for (i in 0 until lista.length()) {
                val m = lista.optJSONObject(i) ?: continue
                val id = m.optString("submitModel").ifBlank { m.optString("model") }.trim()
                if (id.isEmpty()) continue
                val tarefa = m.optString("taskType").ifBlank { tarefaDoBloco }.trim()
                if (tarefa !in EscolhaDoPedidoDeImagemDoTopview.TAREFAS) continue
                val j = modelos.getOrPut(id) { Juntado(m.optString("displayName").ifBlank { id }.trim()) }
                j.tarefas.putIfAbsent(tarefa, jsonDaTarefa(tarefa, m))
                maximoDeImagens(m)?.let { j.maxImagens = maxOf(j.maxImagens ?: 0, it) }
            }
        }
        if (modelos.isEmpty()) error("O Topview não devolveu modelos de imagem.")
        val itens = JSONArray()
        modelos.forEach { (id, j) ->
            val item = JSONObject().put("id", id).put("nome", j.nome).put("tarefas", JSONArray(j.tarefas.values))
            j.maxImagens?.let { item.put("maxImagens", it).put("maxVideos", 0) }
            itens.put(item)
        }
        return JSONObject().put("ok", true).put("itens", itens).toString()
    }

    /** Tarefas do modelo [id] guardadas no JSON da ponte (vazio se não achar). */
    fun tarefasDe(jsonDaPonte: String, id: String): List<EscolhaDoPedidoDeImagemDoTopview.Tarefa> {
        val itens = runCatching { JSONObject(jsonDaPonte).optJSONArray("itens") }.getOrNull() ?: return emptyList()
        for (i in 0 until itens.length()) {
            val item = itens.optJSONObject(i) ?: continue
            if (item.optString("id") != id) continue
            val tarefas = item.optJSONArray("tarefas") ?: return emptyList()
            return (0 until tarefas.length()).mapNotNull { k ->
                val t = tarefas.optJSONObject(k) ?: return@mapNotNull null
                EscolhaDoPedidoDeImagemDoTopview.Tarefa(
                    taskType = t.optString("taskType"),
                    obrigatorios = textos(t.optJSONArray("obrigatorios")),
                    proporcoes = textos(t.optJSONArray("proporcoes")),
                    resolucoes = textos(t.optJSONArray("resolucoes")),
                    proporcaoPadrao = t.optString("proporcaoPadrao"),
                    resolucaoPadrao = t.optString("resolucaoPadrao"),
                )
            }
        }
        return emptyList()
    }

    private fun jsonDaTarefa(tarefa: String, m: JSONObject): JSONObject {
        val opcoes = m.optJSONObject("submitParameterOptions") ?: JSONObject()
        val padroes = m.optJSONObject("defaultSubmitParameters") ?: JSONObject()
        return JSONObject()
            .put("taskType", tarefa)
            .put("obrigatorios", JSONArray(textos(m.optJSONArray("requiredSubmitFields"))))
            .put("proporcoes", JSONArray(textos(opcoes.optJSONArray("aspectRatio"))))
            .put("resolucoes", JSONArray(textos(opcoes.optJSONArray("resolution"))))
            .put("proporcaoPadrao", padroes.opt("aspectRatio")?.toString().orEmpty())
            .put("resolucaoPadrao", padroes.opt("resolution")?.toString().orEmpty())
    }

    /** Algum campo inteiro tipo `maxReferenceImages` / `maxInputImages` no modelo ou em `capabilities`. */
    private fun maximoDeImagens(m: JSONObject): Int? {
        val lugares = listOfNotNull(m, m.optJSONObject("capabilities"))
        for (o in lugares) {
            val chaves = o.keys()
            while (chaves.hasNext()) {
                val k = chaves.next()
                val baixo = k.lowercase()
                if (!baixo.startsWith("max") || !(baixo.contains("image") || baixo.contains("reference") || baixo.contains("input"))) continue
                if (baixo.contains("prompt") || baixo.contains("size") || baixo.contains("length")) continue
                val v = o.optInt(k, -1)
                if (v in 0..50) return v
            }
        }
        return null
    }

    private fun textos(a: JSONArray?): List<String> =
        if (a == null) emptyList() else (0 until a.length()).map { a.opt(it)?.toString().orEmpty() }.filter { it.isNotBlank() }

    /** (taskType do bloco, `models[]`) achados no `structuredContent` ou no texto do `content`. */
    private fun modelosDe(bruto: String): Pair<String, JSONArray>? {
        val raiz = runCatching { JSONObject(bruto.trim()) }.getOrNull() ?: return null
        val candidatos = mutableListOf<Any>()
        raiz.optJSONObject("structuredContent")?.let { candidatos += it }
        raiz.optJSONArray("content")?.let { content ->
            for (i in 0 until content.length()) {
                val texto = content.optJSONObject(i)?.optString("text").orEmpty().trim()
                runCatching { JSONObject(texto) }.getOrNull()?.let { candidatos += it }
            }
        }
        for (c in candidatos) blocoComModelos(c, 0)?.let { b -> return b.optString("taskType") to b.getJSONArray("models") }
        return null
    }

    private fun blocoComModelos(no: Any?, profundidade: Int): JSONObject? {
        if (profundidade > 6) return null
        return when (no) {
            is JSONObject -> {
                if (no.optJSONArray("models") != null) return no
                val chaves = no.keys()
                while (chaves.hasNext()) blocoComModelos(no.opt(chaves.next()), profundidade + 1)?.let { return it }
                null
            }
            is JSONArray -> {
                for (i in 0 until no.length()) blocoComModelos(no.opt(i), profundidade + 1)?.let { return it }
                null
            }
            else -> null
        }
    }
}
