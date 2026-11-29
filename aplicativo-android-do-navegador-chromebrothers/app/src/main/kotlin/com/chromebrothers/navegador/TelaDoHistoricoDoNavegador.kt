package com.chromebrothers.navegador

import android.app.Activity
import android.app.Dialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.chromebrothers.navegador.regras.LinhaDaTelaDoHistorico
import com.chromebrothers.navegador.regras.ListaDaTelaDoHistoricoDoNavegador
import com.chromebrothers.navegador.regras.PeriodoParaApagarDoHistorico

/**
 * Tela do histórico (menu ⋮ → Histórico): páginas por dia, busca, apagar uma página ou um período.
 * Tocar abre na aba atual; toque longo oferece aba nova, copiar endereço e apagar.
 */
class TelaDoHistoricoDoNavegador(
    private val activity: Activity,
    private val paleta: PaletaDaInterfaceDoNavegadorChromebrothers,
    private val icone: (String) -> Bitmap?,
    private val aoAbrir: (endereco: String, emNovaAba: Boolean) -> Unit,
) {
    private val densidade = activity.resources.displayMetrics.density
    private fun dp(valor: Int) = (valor * densidade).toInt()
    private val dialogo = Dialog(activity, android.R.style.Theme_DeviceDefault_NoActionBar)
    private var linhas: List<LinhaDaTelaDoHistorico> = emptyList()
    private var busca = ""
    private val adaptador = Adaptador()
    private val vazio = TextView(activity)

    fun mostrar() {
        val raiz = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(paleta.fundoDaBarra)
        }
        raiz.addView(cabecalho())
        raiz.addView(campoDeBusca())
        val corpo = FrameLayout(activity).apply { setBackgroundColor(paleta.fundoDaPagina) }
        val lista = RecyclerView(activity).apply {
            layoutManager = LinearLayoutManager(activity)
            adapter = adaptador
            clipToPadding = false
            setPadding(0, dp(4), 0, dp(24))
        }
        corpo.addView(lista, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        vazio.apply {
            setTextColor(paleta.textoSuave)
            textSize = 15f
            gravity = Gravity.CENTER
        }
        corpo.addView(vazio, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        raiz.addView(corpo, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        // A janela ocupa a tela toda (inclusive atrás das barras do sistema): o conteúdo desvia delas
        // e do teclado.
        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(raiz) { vista, insets ->
            val barras = insets.getInsets(
                androidx.core.view.WindowInsetsCompat.Type.systemBars() or
                    androidx.core.view.WindowInsetsCompat.Type.displayCutout(),
            )
            val teclado = insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.ime()).bottom
            vista.setPadding(barras.left, barras.top, barras.right, maxOf(barras.bottom, teclado))
            androidx.core.view.WindowInsetsCompat.CONSUMED
        }
        dialogo.setContentView(raiz)
        dialogo.window?.apply {
            setBackgroundDrawable(ColorDrawable(paleta.fundoDaPagina))
            setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT)
            setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        }
        atualizar()
        dialogo.show()
    }

    private fun cabecalho(): View {
        val linha = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(paleta.fundoDaBarra)
            setPadding(dp(8), dp(8), dp(8), dp(8))
        }
        linha.addView(botaoIcone(R.drawable.icone_de_fechar_o_player_de_video, "Fechar") { dialogo.dismiss() })
        linha.addView(
            TextView(activity).apply {
                text = "Histórico"
                textSize = 20f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(paleta.texto)
                setPadding(dp(8), 0, 0, 0)
            },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
        )
        linha.addView(
            TextView(activity).apply {
                text = "Apagar…"
                textSize = 15f
                setTextColor(CaixaDeConfirmacaoDoNavegador.COR_DE_EXCLUIR)
                setPadding(dp(14), dp(10), dp(14), dp(10))
                setOnClickListener { escolherPeriodoParaApagar() }
            },
        )
        return linha
    }

    private fun campoDeBusca(): View {
        val campo = EditText(activity).apply {
            hint = "Buscar no histórico"
            isSingleLine = true
            textSize = 16f
            setTextColor(paleta.texto)
            setHintTextColor(paleta.textoSuave)
            background = GradientDrawable().apply {
                setColor(paleta.fundoDoCampo)
                cornerRadius = dp(22).toFloat()
            }
            setPadding(dp(18), 0, dp(18), 0)
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
                override fun afterTextChanged(s: Editable?) {
                    busca = s?.toString().orEmpty()
                    atualizar()
                }
            })
        }
        return FrameLayout(activity).apply {
            setBackgroundColor(paleta.fundoDaBarra)
            setPadding(dp(16), 0, dp(16), dp(12))
            addView(campo, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(44)))
        }
    }

    private fun botaoIcone(recurso: Int, descricao: String, aoTocar: () -> Unit) = ImageButton(activity).apply {
        setImageResource(recurso)
        imageTintList = ColorStateList.valueOf(paleta.icone)
        background = null
        contentDescription = descricao
        setPadding(dp(10), dp(10), dp(10), dp(10))
        setOnClickListener { aoTocar() }
    }

    private fun atualizar() {
        linhas = ListaDaTelaDoHistoricoDoNavegador.montar(
            HistoricoDoNavegadorChromebrothers.entradas(),
            busca,
            System.currentTimeMillis(),
        )
        adaptador.notifyDataSetChanged()
        vazio.text = if (busca.isBlank()) "Nenhuma página no histórico." else "Nada encontrado para \"${busca.trim()}\"."
        vazio.visibility = if (linhas.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun apagar(endereco: String) {
        HistoricoDoNavegadorChromebrothers.esquecer(endereco)
        atualizar()
    }

    private fun escolherPeriodoParaApagar() {
        val opcoes = listOf(
            "Última hora" to PeriodoParaApagarDoHistorico.ULTIMA_HORA,
            "Hoje" to PeriodoParaApagarDoHistorico.HOJE,
            "Últimos 7 dias" to PeriodoParaApagarDoHistorico.SETE_DIAS,
            "Todo o histórico" to PeriodoParaApagarDoHistorico.TUDO,
        )
        CaixaDeEscolhaDoNavegador.mostrar(activity, "Apagar o histórico de…", opcoes) { periodo ->
            val nome = opcoes.first { it.second == periodo }.first.lowercase()
            CaixaDeConfirmacaoDoNavegador.mostrar(
                activity = activity,
                titulo = "Apagar o histórico?",
                mensagem = "As páginas visitadas ($nome) saem do histórico e das sugestões da barra. " +
                    "Abas, favoritos e logins não mudam.",
                textoConfirmar = "Apagar",
            ) {
                HistoricoDoNavegadorChromebrothers.esquecerDesde(
                    ListaDaTelaDoHistoricoDoNavegador.inicioDoPeriodo(periodo, System.currentTimeMillis()),
                )
                atualizar()
            }
        }
    }

    private fun opcoesDaPagina(endereco: String) {
        CaixaDeEscolhaDoNavegador.mostrar(
            activity,
            endereco.substringAfter("://").take(60),
            listOf("Abrir em nova aba" to 0, "Copiar endereço" to 1, "Apagar do histórico" to 2),
        ) { opcao ->
            when (opcao) {
                0 -> {
                    dialogo.dismiss()
                    aoAbrir(endereco, true)
                }
                1 -> {
                    activity.getSystemService(ClipboardManager::class.java)
                        ?.setPrimaryClip(ClipData.newPlainText("link", endereco))
                    Toast.makeText(activity, "Endereço copiado", Toast.LENGTH_SHORT).show()
                }
                else -> apagar(endereco)
            }
        }
    }

    private inner class Adaptador : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        override fun getItemCount() = linhas.size
        override fun getItemViewType(posicao: Int) = if (linhas[posicao] is LinhaDaTelaDoHistorico.Dia) 0 else 1

        override fun onCreateViewHolder(pai: ViewGroup, tipo: Int): RecyclerView.ViewHolder =
            if (tipo == 0) {
                object : RecyclerView.ViewHolder(
                    TextView(activity).apply {
                        textSize = 13f
                        setTypeface(typeface, Typeface.BOLD)
                        setTextColor(paleta.destaque)
                        setPadding(dp(20), dp(18), dp(20), dp(6))
                        layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                    },
                ) {}
            } else {
                Pagina(pai)
            }

        override fun onBindViewHolder(dono: RecyclerView.ViewHolder, posicao: Int) {
            when (val linha = linhas[posicao]) {
                is LinhaDaTelaDoHistorico.Dia -> (dono.itemView as TextView).text = linha.rotulo
                is LinhaDaTelaDoHistorico.Pagina -> (dono as Pagina).ligar(linha)
            }
        }
    }

    private inner class Pagina(pai: ViewGroup) : RecyclerView.ViewHolder(LinearLayout(pai.context)) {
        private val favicon = ImageView(activity)
        private val titulo = TextView(activity)
        private val detalhe = TextView(activity)
        private val apagar = botaoIcone(R.drawable.icone_de_fechar_o_player_de_video, "Apagar do histórico") {}

        init {
            (itemView as LinearLayout).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = dp(60)
                setPadding(dp(20), dp(4), dp(8), dp(4))
                layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                isClickable = true
                val fundo = android.util.TypedValue()
                activity.theme.resolveAttribute(android.R.attr.selectableItemBackground, fundo, true)
                setBackgroundResource(fundo.resourceId)
                addView(favicon, LinearLayout.LayoutParams(dp(20), dp(20)))
                val textos = LinearLayout(activity).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(dp(16), 0, dp(8), 0)
                    addView(titulo)
                    addView(detalhe)
                }
                addView(textos, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                addView(apagar, LinearLayout.LayoutParams(dp(44), dp(44)))
            }
            titulo.apply {
                textSize = 15f
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
                setTextColor(paleta.texto)
            }
            detalhe.apply {
                textSize = 12.5f
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
                setTextColor(paleta.textoSuave)
            }
        }

        fun ligar(linha: LinhaDaTelaDoHistorico.Pagina) {
            val endereco = linha.entrada.endereco
            val host = runCatching { android.net.Uri.parse(endereco).host }.getOrNull().orEmpty().removePrefix("www.")
            titulo.text = linha.entrada.titulo.ifBlank { host.ifBlank { endereco } }
            detalhe.text = "${linha.hora} · ${host.ifBlank { endereco }}"
            val bitmap = icone(endereco)
            if (bitmap != null) {
                favicon.imageTintList = null
                favicon.setImageBitmap(bitmap)
            } else {
                favicon.setImageResource(R.drawable.icone_globo_da_aba_sem_favicon)
                favicon.imageTintList = ColorStateList.valueOf(paleta.textoSuave)
            }
            itemView.setOnClickListener {
                dialogo.dismiss()
                aoAbrir(endereco, false)
            }
            itemView.setOnLongClickListener {
                opcoesDaPagina(endereco)
                true
            }
            apagar.setOnClickListener { apagar(endereco) }
        }
    }
}
