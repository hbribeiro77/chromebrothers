package com.chromebrothers.navegador

import android.content.Context
import com.chromebrothers.navegador.regras.ValidadeDosCatalogosDeModelosDosMcps

/**
 * Listas de modelos dos MCPs guardadas em disco (sobrevivem ao app ser fechado).
 * Genérico: cada catálogo tem um id (ex. `higgsfield-imagem`) e uma função de busca.
 */
class CatalogosDeModelosDosMcpsGuardadosNoAparelho(context: Context) {
    private val prefs = context.applicationContext
        // v2: itens com maxImagens/maxVideos (as listas antigas não tinham e são buscadas de novo).
        .getSharedPreferences("catalogos-de-modelos-dos-mcps-v2", Context.MODE_PRIVATE)
    /** Listas de antes da v2: reserva quando a busca falha e a v2 ainda não tem nada (ex.: login vencido). */
    private val prefsAntigas = context.applicationContext
        .getSharedPreferences("catalogos-de-modelos-dos-mcps", Context.MODE_PRIVATE)
    private val catalogos = linkedMapOf<String, Catalogo>()

    inner class Catalogo(val id: String, private val buscar: () -> String) {
        private val travaDaBusca = Any()

        /** Motivo da última busca que falhou (ex.: login vencido); null depois de uma busca boa. */
        @Volatile var ultimoErro: String? = null
            private set

        private fun guardado(): String? = prefs.getString("json:$id", null)
        private fun guardadoEmMs(): Long = prefs.getLong("em:$id", 0L)
        private fun reserva(): String? = prefsAntigas.getString("json:$id", null)

        fun estaVencido(agoraMs: Long = System.currentTimeMillis()): Boolean =
            guardado() == null || ValidadeDosCatalogosDeModelosDosMcps.vencido(guardadoEmMs(), agoraMs)

        /**
         * Usa o guardado; só vai à rede se não houver nada guardado (ou [forcar]).
         * Busca que falha devolve a lista antiga, se houver.
         */
        fun obter(forcar: Boolean = false): String {
            if (!forcar) guardado()?.let { return it }
            synchronized(travaDaBusca) {
                if (!forcar) guardado()?.let { return it }
                val novo = buscar()
                if (ValidadeDosCatalogosDeModelosDosMcps.valeGuardar(novo)) {
                    ultimoErro = null
                    prefs.edit()
                        .putString("json:$id", novo)
                        .putLong("em:$id", System.currentTimeMillis())
                        .apply()
                    return novo
                }
                ultimoErro = runCatching { org.json.JSONObject(novo).optString("erro") }.getOrNull()
                    ?.takeIf { it.isNotBlank() } ?: "resposta sem modelos"
                return guardado() ?: reserva() ?: novo
            }
        }

        /** Lista guardada, sem nunca ir à rede (null se nunca buscou). */
        fun guardadoSemBuscar(): String? = guardado() ?: reserva()

        /** Para a busca automática: só vai à rede quando vencido. */
        fun atualizarSeVencido() {
            if (estaVencido()) obter(forcar = true)
        }
    }

    fun registrar(id: String, buscar: () -> String): Catalogo =
        Catalogo(id, buscar).also { synchronized(catalogos) { catalogos[id] = it } }

    /** Motivo da última falha do catálogo [id], se a última busca falhou. */
    fun erroDe(id: String): String? = synchronized(catalogos) { catalogos[id] }?.ultimoErro

    private fun todos(): List<Catalogo> = synchronized(catalogos) { catalogos.values.toList() }

    /** Início do app / abertura da gaveta: busca em segundo plano só o que passou de 6 h. */
    fun atualizarVencidosEmSegundoPlano(podeBuscar: (String) -> Boolean) {
        val vencidos = todos().filter { podeBuscar(it.id) && it.estaVencido() }
        if (vencidos.isEmpty() || !emAndamento.compareAndSet(false, true)) return
        Thread {
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND)
            try {
                vencidos.forEach { runCatching { it.atualizarSeVencido() } }
            } finally {
                emAndamento.set(false)
            }
        }.apply { name = "catalogos-mcp"; isDaemon = true }.start()
    }

    /** Menu "Atualizar listas de modelos": apaga tudo e busca de novo. [aoTerminar] recebe quantas deram certo. */
    fun apagarEBuscarDeNovo(podeBuscar: (String) -> Boolean, aoTerminar: (ok: Int, total: Int) -> Unit) {
        prefs.edit().clear().apply()
        val alvo = todos().filter { podeBuscar(it.id) }
        Thread {
            var ok = 0
            alvo.forEach { c ->
                val json = runCatching { c.obter(forcar = true) }.getOrNull().orEmpty()
                if (ValidadeDosCatalogosDeModelosDosMcps.valeGuardar(json)) ok++
            }
            aoTerminar(ok, alvo.size)
        }.apply { name = "catalogos-mcp-forcado"; isDaemon = true }.start()
    }

    /**
     * Botão "Atualizar modelos": busca agora os catálogos [ids] (bloqueante, fora da thread principal).
     * Busca que falha mantém a lista antiga. Devolve (deram certo, total).
     */
    fun buscarAgora(ids: Collection<String>): Pair<Int, Int> {
        val alvo = todos().filter { it.id in ids }
        var ok = 0
        alvo.forEach { c ->
            val antes = prefs.getLong("em:${c.id}", 0L)
            runCatching { c.obter(forcar = true) }
            if (prefs.getLong("em:${c.id}", 0L) != antes) ok++
        }
        return ok to alvo.size
    }

    private val emAndamento = java.util.concurrent.atomic.AtomicBoolean(false)
}
