package com.chromebrothers.navegador

import android.content.Context
import com.chromebrothers.navegador.regras.ModelosUsadosRecentementeNosGeradores as Regra

/** Últimos modelos usados em cada gerador (por combinação de MCPs), para o topo da lista de modelos. */
class ModelosUsadosRecentementeGuardadosNoAparelho(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("modelos-usados-recentemente", Context.MODE_PRIVATE)

    fun listar(tipo: String, mcps: Collection<String>): List<String> =
        Regra.decodificar(prefs.getString(Regra.chave(tipo, mcps), null))

    @Synchronized
    fun registrar(tipo: String, mcps: Collection<String>, modelo: String) {
        val chave = Regra.chave(tipo, mcps)
        val nova = Regra.registrar(Regra.decodificar(prefs.getString(chave, null)), modelo)
        prefs.edit().putString(chave, Regra.codificar(nova)).apply()
    }
}
