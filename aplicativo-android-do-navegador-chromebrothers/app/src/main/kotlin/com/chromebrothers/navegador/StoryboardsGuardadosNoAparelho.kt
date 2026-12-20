package com.chromebrothers.navegador

import com.chromebrothers.navegador.regras.StoryboardNaGeracaoDeImagem
import java.io.File

/**
 * Storyboards gerados: `files/storyboards/<idDaReceita>.json` com a ideia geral, o texto de cada quadro,
 * as legendas editadas e a proporção. A receita liga o card (e o "Tentar de novo") ao storyboard.
 */
class StoryboardsGuardadosNoAparelho(private val pasta: File) {
    private val trava = Any()

    @Volatile
    private var ids: Set<String>? = null

    private fun idValido(id: String) = id.isNotBlank() && id.all { it.isLetterOrDigit() || it == '-' }

    private fun arquivo(id: String) = File(pasta, "$id.json")

    fun existe(idDaReceita: String): Boolean {
        if (!idValido(idDaReceita)) return false
        val conhecidos = ids ?: synchronized(trava) {
            (pasta.listFiles()?.map { it.name.removeSuffix(".json") }?.toSet() ?: emptySet()).also { ids = it }
        }
        return idDaReceita in conhecidos
    }

    fun guardar(idDaReceita: String, g: StoryboardNaGeracaoDeImagem.Guardado) {
        if (!idValido(idDaReceita)) return
        synchronized(trava) {
            pasta.mkdirs()
            val tmp = File(pasta, "$idDaReceita.json.tmp")
            tmp.writeText(StoryboardNaGeracaoDeImagem.paraJson(g))
            tmp.renameTo(arquivo(idDaReceita))
            ids = (ids ?: emptySet()) + idDaReceita
        }
    }

    fun obter(idDaReceita: String): StoryboardNaGeracaoDeImagem.Guardado? {
        if (!idValido(idDaReceita)) return null
        val texto = runCatching { arquivo(idDaReceita).readText() }.getOrNull() ?: return null
        return runCatching {
            val o = org.json.JSONObject(texto)
            fun lista(nome: String) = o.optJSONArray(nome)?.let { a -> (0 until a.length()).map { a.optString(it) } }.orEmpty()
            StoryboardNaGeracaoDeImagem.Guardado(o.optString("geral"), lista("quadros"), lista("legendas"), o.optString("proporcao"))
        }.getOrNull()
    }

    fun salvarLegendas(idDaReceita: String, legendas: List<String>): Boolean {
        val atual = obter(idDaReceita) ?: return false
        guardar(idDaReceita, atual.copy(legendas = legendas.take(StoryboardNaGeracaoDeImagem.QUADROS)))
        return true
    }
}
