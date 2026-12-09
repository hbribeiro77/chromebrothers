package com.chromebrothers.navegador

import android.app.Activity
import android.app.AlertDialog
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout

/** Caixas de projeto usadas fora do Visualizador (cards da geração MCP, exportação do Estúdio). */
object EscolhaDeProjetoDeMidia {
    /**
     * Lista os projetos e "＋ Novo projeto…"; devolve o id escolhido (ou criado).
     * [marcado] aparece com ✓ (ex.: projeto em que o item já está).
     */
    fun escolher(activity: Activity, titulo: String, marcados: Set<String> = emptySet(), aoEscolher: (String) -> Unit) {
        val projetos = CatalogoDaMidiaNoAparelho.projetos()
        val rotulos = projetos.map { p ->
            (if (p.id in marcados) "✓ " else "") + p.nome + (if (p.ativo) "  ● ativo" else "")
        } + "＋ Novo projeto…"
        AlertDialog.Builder(activity)
            .setTitle(titulo)
            .setItems(rotulos.toTypedArray()) { _, i ->
                if (i < projetos.size) aoEscolher(projetos[i].id) else criar(activity, sugerirAtivo = false, aoCriar = aoEscolher)
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    /** Nome do projeto e, opcionalmente, já torná-lo o ativo. */
    fun criar(activity: Activity, sugerirAtivo: Boolean, aoCriar: (String) -> Unit) {
        val d = activity.resources.displayMetrics.density
        val caixa = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((20 * d).toInt(), (8 * d).toInt(), (20 * d).toInt(), 0)
        }
        val campo = EditText(activity).apply {
            hint = "Nome do projeto"
            isSingleLine = true
        }
        val ativo = CheckBox(activity).apply {
            text = "Adicionar sozinho o que eu gerar, baixar ou exportar daqui em diante"
            isChecked = sugerirAtivo
        }
        caixa.addView(campo)
        caixa.addView(ativo)
        AlertDialog.Builder(activity)
            .setTitle("Novo projeto")
            .setView(caixa)
            .setNegativeButton("Cancelar", null)
            .setPositiveButton("Criar") { _, _ ->
                val p = CatalogoDaMidiaNoAparelho.criarProjeto(campo.text.toString())
                if (ativo.isChecked) CatalogoDaMidiaNoAparelho.ativar(p.id)
                aoCriar(p.id)
            }
            .show()
    }
}
