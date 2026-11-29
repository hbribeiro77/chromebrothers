package com.chromebrothers.navegador

import android.app.Activity
import android.app.Dialog
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.widget.SwitchCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

/** Uma linha da tela de configurações. */
sealed class ItemDasConfiguracoes {
    data class Secao(val titulo: String) : ItemDasConfiguracoes()

    data class Interruptor(
        val titulo: String,
        val descricao: String?,
        val ligado: () -> Boolean,
        val alternar: () -> Unit,
    ) : ItemDasConfiguracoes()

    /** [valor] aparece embaixo do título (ex.: "Escura"); a linha abre uma escolha ou outra tela. */
    data class Acao(
        val titulo: String,
        val valor: () -> String?,
        val abrir: () -> Unit,
    ) : ItemDasConfiguracoes()
}

/**
 * Configurações do navegador (menu ⋮ → Configurações), no lugar dos interruptores que lotavam o menu.
 * As linhas se releem quando a tela volta ao foco (depois de uma escolha ou de outra tela).
 */
class TelaDeConfiguracoesDoNavegador(
    private val activity: Activity,
    private val paleta: PaletaDaInterfaceDoNavegadorChromebrothers,
    private val itens: List<ItemDasConfiguracoes>,
) {
    private val densidade = activity.resources.displayMetrics.density
    private fun dp(valor: Int) = (valor * densidade).toInt()
    private val dialogo = Dialog(activity, android.R.style.Theme_DeviceDefault_NoActionBar)
    private val releituras = mutableListOf<() -> Unit>()

    fun mostrar() {
        val raiz = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(paleta.fundoDaBarra)
        }
        raiz.addView(cabecalho())
        val lista = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 0, 0, dp(32))
        }
        itens.forEach { lista.addView(linha(it)) }
        val rolagem = ScrollView(activity).apply {
            setBackgroundColor(paleta.fundoDaPagina)
            addView(lista)
        }
        // Linhas largas demais no tablet deitado ficam difíceis de ler: coluna central como no Chrome.
        val coluna = LinearLayout(activity).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            setBackgroundColor(paleta.fundoDaPagina)
            addView(rolagem, LinearLayout.LayoutParams(minOf(dp(720), activity.resources.displayMetrics.widthPixels), ViewGroup.LayoutParams.MATCH_PARENT))
        }
        raiz.addView(coluna, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        ViewCompat.setOnApplyWindowInsetsListener(raiz) { vista, insets ->
            val barras = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            vista.setPadding(barras.left, barras.top, barras.right, barras.bottom)
            WindowInsetsCompat.CONSUMED
        }
        dialogo.setContentView(raiz)
        dialogo.window?.apply {
            setBackgroundDrawable(ColorDrawable(paleta.fundoDaPagina))
            setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT)
        }
        raiz.viewTreeObserver.addOnWindowFocusChangeListener { temFoco -> if (temFoco) releituras.forEach { it() } }
        dialogo.show()
    }

    fun fechar() = dialogo.dismiss()

    private fun cabecalho(): View = LinearLayout(activity).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setBackgroundColor(paleta.fundoDaBarra)
        setPadding(dp(8), dp(8), dp(8), dp(8))
        addView(
            ImageButton(activity).apply {
                setImageResource(R.drawable.icone_de_fechar_o_player_de_video)
                imageTintList = ColorStateList.valueOf(paleta.icone)
                background = null
                contentDescription = "Fechar"
                setPadding(dp(10), dp(10), dp(10), dp(10))
                setOnClickListener { dialogo.dismiss() }
            },
        )
        addView(
            TextView(activity).apply {
                text = "Configurações"
                textSize = 20f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(paleta.texto)
                setPadding(dp(8), 0, 0, 0)
            },
        )
    }

    private fun fundoTocavel(vista: View) {
        val fundo = android.util.TypedValue()
        activity.theme.resolveAttribute(android.R.attr.selectableItemBackground, fundo, true)
        vista.setBackgroundResource(fundo.resourceId)
    }

    private fun textos(titulo: String, embaixo: TextView?): LinearLayout = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        addView(
            TextView(activity).apply {
                text = titulo
                textSize = 16f
                setTextColor(paleta.texto)
            },
        )
        embaixo?.let {
            it.textSize = 13f
            it.setTextColor(paleta.textoSuave)
            it.setPadding(0, dp(2), 0, 0)
            addView(it)
        }
    }

    private fun linha(item: ItemDasConfiguracoes): View = when (item) {
        is ItemDasConfiguracoes.Secao -> TextView(activity).apply {
            text = item.titulo
            textSize = 13f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(paleta.destaque)
            setPadding(dp(24), dp(24), dp(24), dp(6))
        }

        is ItemDasConfiguracoes.Interruptor -> LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(64)
            setPadding(dp(24), dp(8), dp(16), dp(8))
            fundoTocavel(this)
            val descricao = item.descricao?.let { TextView(activity).apply { text = it } }
            addView(textos(item.titulo, descricao), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            val chave = SwitchCompat(activity).apply {
                isClickable = false
                isFocusable = false
                thumbTintList = ColorStateList(
                    arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
                    intArrayOf(paleta.destaque, paleta.textoSuave),
                )
            }
            addView(chave)
            val reler = { chave.isChecked = item.ligado() }
            reler()
            releituras += reler
            setOnClickListener {
                item.alternar()
                reler()
            }
        }

        is ItemDasConfiguracoes.Acao -> LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(60)
            setPadding(dp(24), dp(8), dp(24), dp(8))
            fundoTocavel(this)
            val valor = TextView(activity)
            addView(textos(item.titulo, valor), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            val reler = {
                val texto = item.valor()
                valor.text = texto
                valor.visibility = if (texto.isNullOrBlank()) View.GONE else View.VISIBLE
            }
            reler()
            releituras += reler
            setOnClickListener { item.abrir() }
        }
    }
}
