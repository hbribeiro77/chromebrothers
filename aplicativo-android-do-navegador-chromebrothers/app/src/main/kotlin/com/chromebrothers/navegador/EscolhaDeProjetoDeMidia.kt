package com.chromebrothers.navegador

import android.app.Activity
import android.app.Dialog
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView

/** Caixas de projeto (no visual escuro do app) usadas pelo Visualizador, cards da geração MCP e Estúdio. */
object EscolhaDeProjetoDeMidia {
    /**
     * Lista os projetos e "＋ Novo projeto…"; devolve o id escolhido (ou criado).
     * [marcados] aparecem com ✓ (ex.: projetos em que o item já está).
     */
    fun escolher(activity: Activity, titulo: String, marcados: Set<String> = emptySet(), aoEscolher: (String) -> Unit) {
        val opcoes = CatalogoDaMidiaNoAparelho.projetos().map { p ->
            ((if (p.id in marcados) "✓  " else "") + p.nome + (if (p.ativo) "  ● ativo" else "")) to p.id as String?
        } + ("＋ Novo projeto…" to null)
        CaixaDeEscolhaDoNavegador.mostrar(activity, titulo, opcoes) { id ->
            if (id != null) aoEscolher(id) else criar(activity, sugerirAtivo = false, aoCriar = aoEscolher)
        }
    }

    /** Nome do projeto e, opcionalmente, já torná-lo o ativo. */
    fun criar(activity: Activity, sugerirAtivo: Boolean, aoCriar: (String) -> Unit) {
        if (activity.isFinishing || activity.isDestroyed) return
        val densidade = activity.resources.displayMetrics.density
        val dialogo = Dialog(activity)
        val raiz = activity.layoutInflater.inflate(R.layout.layout_caixa_de_dialogo_do_editor_de_imagem, null) as LinearLayout
        raiz.findViewById<TextView>(R.id.titulo_da_caixa_de_dialogo_do_editor).text = "Novo projeto"
        val campo = raiz.findViewById<EditText>(R.id.campo_da_caixa_de_dialogo_do_editor).apply {
            visibility = View.VISIBLE
            hint = "Nome do projeto"
        }
        val ativo = CheckBox(activity).apply {
            text = "Adicionar sozinho o que eu gerar, baixar ou exportar daqui em diante"
            isChecked = sugerirAtivo
            textSize = 15f
            setTextColor(Color.parseColor("#C4C7CE"))
            buttonTintList = ColorStateList.valueOf(Color.parseColor("#8AB4F8"))
        }
        raiz.addView(
            ativo,
            raiz.indexOfChild(campo) + 1,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = (12 * densidade).toInt()
            },
        )
        val cancelar = raiz.findViewById<Button>(R.id.botao_cancelar_da_caixa_de_dialogo_do_editor)
        val confirmar = raiz.findViewById<Button>(R.id.botao_confirmar_da_caixa_de_dialogo_do_editor)
        cancelar.text = activity.getString(R.string.cancelar_caixa_do_editor)
        confirmar.text = "Criar"
        confirmar.setTextColor(Color.parseColor("#F5C518"))
        listOf(cancelar, confirmar).forEach {
            it.backgroundTintList = null
            it.stateListAnimator = null
        }
        cancelar.setOnClickListener { dialogo.dismiss() }
        confirmar.setOnClickListener {
            dialogo.dismiss()
            val p = CatalogoDaMidiaNoAparelho.criarProjeto(campo.text.toString())
            if (ativo.isChecked) CatalogoDaMidiaNoAparelho.ativar(p.id)
            aoCriar(p.id)
        }
        dialogo.setContentView(raiz)
        dialogo.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        dialogo.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
        dialogo.show()
        dialogo.window?.setLayout(ModalEscuroDoNavegador.largura(activity, 520), WindowManager.LayoutParams.WRAP_CONTENT)
        campo.requestFocus()
    }
}
