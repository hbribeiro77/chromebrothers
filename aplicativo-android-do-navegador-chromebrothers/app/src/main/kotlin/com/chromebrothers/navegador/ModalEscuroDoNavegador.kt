package com.chromebrothers.navegador

import android.app.Activity
import android.app.Dialog
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Modal no visual do app (a mesma caixa escura da confirmação do editor), para quem monta o conteúdo
 * em código: título, corpo livre e os botões lado a lado no rodapé, à direita. Nunca usar o AlertDialog
 * do Android, e nunca deixar a caixa no tamanho do conteúdo: ela fica estreita e os botões se empilham.
 */
class ModalEscuroDoNavegador(
    private val activity: Activity,
    titulo: String?,
    private val larguraDp: Int = LARGURA_PADRAO_DP,
) {
    enum class Botao { SECUNDARIO, PRINCIPAL, DESTRUTIVO }

    private val d = activity.resources.displayMetrics.density
    val dialogo = Dialog(activity)

    /** Onde entra o conteúdo (mensagem, opções, campos). */
    val corpo = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }

    private val rodape = LinearLayout(activity).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.END or Gravity.CENTER_VERTICAL
        visibility = View.GONE
    }

    private val caixa = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        setBackgroundResource(R.drawable.fundo_arredondado_da_caixa_de_dialogo_do_editor_de_imagem)
        setPadding(dp(24), dp(22), dp(24), dp(18))
    }

    init {
        if (!titulo.isNullOrBlank()) {
            caixa.addView(
                TextView(activity).apply {
                    text = titulo
                    setTextColor(Color.parseColor("#F4F7FB"))
                    textSize = 20f
                    paint.isFakeBoldText = true
                },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                    .apply { bottomMargin = dp(12) },
            )
        }
        caixa.addView(corpo, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        caixa.addView(
            rodape,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = dp(18) },
        )
    }

    fun dp(v: Int): Int = (v * d).toInt()

    /** Texto corrido do corpo. */
    fun mensagem(texto: String): TextView = TextView(activity).apply {
        text = texto
        setTextColor(Color.parseColor("#C4C7CE"))
        textSize = 15f
        setLineSpacing(0f, 1.15f)
        corpo.addView(this, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }

    /** Linha de escolha, larga e alinhada à esquerda; tocar fecha e executa. */
    fun opcao(texto: String, marcada: Boolean = false, aoEscolher: () -> Unit): TextView = TextView(activity).apply {
        text = if (marcada) "✓  $texto" else texto
        setTextColor(Color.parseColor(if (marcada) "#8AB4F8" else "#F4F7FB"))
        textSize = 16f
        gravity = Gravity.START or Gravity.CENTER_VERTICAL
        minHeight = dp(50)
        setPadding(dp(12), dp(6), dp(12), dp(6))
        val toque = android.util.TypedValue()
        activity.theme.resolveAttribute(android.R.attr.selectableItemBackground, toque, true)
        setBackgroundResource(toque.resourceId)
        isClickable = true
        setOnClickListener {
            aoEscolher()
            fechar()
        }
        corpo.addView(this, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }

    /** Botão do rodapé (entram da esquerda para a direita: cancelar primeiro, a ação principal por último). */
    fun botao(texto: String, tipo: Botao = Botao.SECUNDARIO, fecha: Boolean = true, aoTocar: () -> Unit = {}): Button =
        Button(activity).apply {
            text = texto
            isAllCaps = false
            textSize = 15f
            minWidth = 0
            minimumWidth = 0
            minHeight = 0
            minimumHeight = 0
            backgroundTintList = null
            stateListAnimator = null
            if (tipo == Botao.SECUNDARIO) {
                setBackgroundColor(Color.TRANSPARENT)
                setTextColor(Color.parseColor("#8A9099"))
            } else {
                setBackgroundResource(R.drawable.fundo_do_campo_da_caixa_de_dialogo_do_editor_de_imagem)
                setTextColor(if (tipo == Botao.DESTRUTIVO) CaixaDeConfirmacaoDoNavegador.COR_DE_EXCLUIR else Color.parseColor("#8AB4F8"))
            }
            setPadding(dp(18), 0, dp(18), 0)
            setOnClickListener {
                // A ação antes de fechar: quem escuta o fechamento já sabe o que foi escolhido.
                aoTocar()
                if (fecha) fechar()
            }
            rodape.visibility = View.VISIBLE
            rodape.addView(
                this,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(42)).apply {
                    if (rodape.childCount > 0) marginStart = dp(8)
                },
            )
        }

    fun aoFechar(acao: () -> Unit) {
        dialogo.setOnDismissListener { acao() }
    }

    fun mostrar(cancelavel: Boolean = true) {
        if (activity.isFinishing || activity.isDestroyed) return
        dialogo.setCancelable(cancelavel)
        dialogo.setContentView(caixa)
        dialogo.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        dialogo.show()
        dialogo.window?.setLayout(largura(activity, larguraDp), WindowManager.LayoutParams.WRAP_CONTENT)
    }

    fun fechar() {
        if (dialogo.isShowing) dialogo.dismiss()
    }

    val aberto: Boolean get() = dialogo.isShowing

    companion object {
        const val LARGURA_PADRAO_DP = 560

        /** [larguraDp], sem passar da tela (folga de 24dp de cada lado). */
        fun largura(activity: Activity, larguraDp: Int): Int {
            val m = activity.resources.displayMetrics
            return minOf((larguraDp * m.density).toInt(), m.widthPixels - (48 * m.density).toInt())
        }
    }
}
