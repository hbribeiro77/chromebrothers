package com.chromebrothers.navegador

import android.app.Activity
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import kotlin.math.hypot

/**
 * Bolinha com X que aparece no alto, ao centro, durante qualquer arraste fantasma: levar o
 * fantasma até ela e soltar cancela. Perto dela, cresce, fica vermelha e vibra.
 */
class BolinhaDeCancelarDoArrasteFantasma(
    private val activity: Activity,
    private val raiz: () -> ViewGroup?,
    /** Y (tela) do topo da área das páginas: a bolinha fica logo abaixo das barras. */
    private val topoDaAreaNaTela: () -> Int,
) {
    private val d = activity.resources.displayMetrics.density
    private val lado = (56 * d).toInt()
    private val raioDeAcerto = 60 * d

    private var vista: TextView? = null
    private var sobre = false

    fun mostrar() {
        val pai = raiz() ?: return
        val bolinha = vista ?: TextView(activity).apply {
            text = "✕"
            setTextColor(Color.WHITE)
            textSize = 22f
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(COR_NORMAL)
                setStroke((1.5f * d).toInt(), Color.parseColor("#66FFFFFF"))
            }
            // Acima do fantasma (64 dp): com o dedo sobre ela, o X vermelho aparece por cima da foto.
            elevation = 72 * d
            contentDescription = activity.getString(R.string.cancelar_arraste_fantasma)
        }.also { vista = it }
        (bolinha.parent as? ViewGroup)?.removeView(bolinha)
        pai.addView(bolinha, FrameLayout.LayoutParams(lado, lado))
        posicionar(bolinha, pai)
        bolinha.post { posicionar(bolinha, pai) }
        sobre = false
        pintar(bolinha, false)
        bolinha.animate().cancel()
        bolinha.alpha = 0f
        bolinha.scaleX = 0.6f
        bolinha.scaleY = 0.6f
        bolinha.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(140L).start()
        bolinha.bringToFront()
    }

    /** Atualiza o destaque; devolve se o dedo está sobre a bolinha. */
    fun atualizar(xNaTela: Float, yNaTela: Float): Boolean {
        val bolinha = vista?.takeIf { it.parent != null } ?: return false
        val agora = estaSobre(xNaTela, yNaTela)
        if (agora != sobre) {
            sobre = agora
            pintar(bolinha, agora)
            bolinha.animate().cancel()
            val escala = if (agora) 1.3f else 1f
            bolinha.animate().scaleX(escala).scaleY(escala).setDuration(110L).start()
            if (agora) {
                bolinha.bringToFront()
                bolinha.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            }
        }
        return agora
    }

    fun estaSobre(xNaTela: Float, yNaTela: Float): Boolean {
        val bolinha = vista?.takeIf { it.parent != null && it.isShown } ?: return false
        val loc = IntArray(2)
        bolinha.getLocationOnScreen(loc)
        val cx = loc[0] + bolinha.width / 2f
        val cy = loc[1] + bolinha.height / 2f
        return hypot(xNaTela - cx, yNaTela - cy) <= raioDeAcerto
    }

    fun esconder() {
        val bolinha = vista ?: return
        sobre = false
        bolinha.animate().cancel()
        (bolinha.parent as? ViewGroup)?.removeView(bolinha)
    }

    private fun posicionar(bolinha: View, pai: ViewGroup) {
        val loc = IntArray(2)
        pai.getLocationOnScreen(loc)
        bolinha.x = (pai.width - lado) / 2f
        bolinha.y = (topoDaAreaNaTela() - loc[1]).coerceAtLeast(0) + 16 * d
    }

    private fun pintar(bolinha: TextView, ativo: Boolean) {
        (bolinha.background as? GradientDrawable)?.setColor(if (ativo) COR_ATIVA else COR_NORMAL)
    }

    private companion object {
        val COR_NORMAL = Color.parseColor("#D91B1D24")
        val COR_ATIVA = Color.parseColor("#E5E53935")
    }
}
