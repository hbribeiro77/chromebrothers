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
import android.view.KeyEvent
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
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.chromebrothers.navegador.regras.Favorito

/**
 * Tela dos favoritos (menu ⋮ → Favoritos): pastas e páginas, busca em todas as pastas, nova pasta.
 * Tocar abre (página na aba atual, pasta entra nela); toque longo: aba nova, copiar, editar, mover, apagar.
 */
class TelaDosFavoritosDoNavegador(
    private val activity: Activity,
    private val paleta: PaletaDaInterfaceDoNavegadorChromebrothers,
    private val icone: (String) -> Bitmap?,
    private val aoAbrir: (endereco: String, emNovaAba: Boolean) -> Unit,
) {
    private val favoritos = FavoritosDoNavegadorChromebrothers
    private val densidade = activity.resources.displayMetrics.density
    private fun dp(valor: Int) = (valor * densidade).toInt()
    private val dialogo = Dialog(activity, android.R.style.Theme_DeviceDefault_NoActionBar)
    private var pastaAtual: String? = null
    private var busca = ""
    private var linhas: List<Favorito> = emptyList()
    private val adaptador = Adaptador()
    private val titulo = TextView(activity)
    private val botaoVoltar = ImageButton(activity)
    private val vazio = TextView(activity)
    private val aoMudar: () -> Unit = { atualizar() }

    fun mostrar() {
        val raiz = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(paleta.fundoDaBarra)
        }
        raiz.addView(cabecalho())
        raiz.addView(campoDeBusca())
        val corpo = FrameLayout(activity).apply { setBackgroundColor(paleta.fundoDaPagina) }
        corpo.addView(
            RecyclerView(activity).apply {
                layoutManager = LinearLayoutManager(activity)
                adapter = adaptador
                clipToPadding = false
                setPadding(0, dp(8), 0, dp(24))
            },
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
        )
        vazio.apply {
            setTextColor(paleta.textoSuave)
            textSize = 15f
            gravity = Gravity.CENTER
            setPadding(dp(32), 0, dp(32), 0)
        }
        corpo.addView(vazio, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        raiz.addView(corpo, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        ViewCompat.setOnApplyWindowInsetsListener(raiz) { vista, insets ->
            val barras = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            val teclado = insets.getInsets(WindowInsetsCompat.Type.ime()).bottom
            vista.setPadding(barras.left, barras.top, barras.right, maxOf(barras.bottom, teclado))
            WindowInsetsCompat.CONSUMED
        }
        dialogo.setContentView(raiz)
        dialogo.window?.apply {
            setBackgroundDrawable(ColorDrawable(paleta.fundoDaPagina))
            setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT)
            setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        }
        // Voltar dentro de uma pasta sobe para a de cima, em vez de fechar a tela.
        dialogo.setOnKeyListener { _, tecla, evento ->
            if (tecla == KeyEvent.KEYCODE_BACK && evento.action == KeyEvent.ACTION_UP && pastaAtual != null && busca.isBlank()) {
                subir()
                true
            } else {
                false
            }
        }
        favoritos.aoMudar(aoMudar)
        dialogo.setOnDismissListener { favoritos.deixarDeOuvir(aoMudar) }
        atualizar()
        dialogo.show()
    }

    private fun subir() {
        pastaAtual = favoritos.atual().item(pastaAtual)?.pai
        atualizar()
    }

    private fun cabecalho(): View = LinearLayout(activity).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setBackgroundColor(paleta.fundoDaBarra)
        setPadding(dp(8), dp(8), dp(8), dp(8))
        botaoVoltar.apply {
            imageTintList = ColorStateList.valueOf(paleta.icone)
            background = null
            setPadding(dp(10), dp(10), dp(10), dp(10))
            setOnClickListener { if (pastaAtual != null && busca.isBlank()) subir() else dialogo.dismiss() }
        }
        addView(botaoVoltar)
        titulo.apply {
            textSize = 20f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(paleta.texto)
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.START
            setPadding(dp(8), 0, dp(8), 0)
        }
        addView(titulo, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        addView(
            TextView(activity).apply {
                text = "Nova pasta"
                textSize = 15f
                setTextColor(paleta.destaque)
                setPadding(dp(14), dp(10), dp(14), dp(10))
                setOnClickListener { EdicaoDeFavoritoDoNavegador.criarPasta(activity, pastaAtual) }
            },
        )
    }

    private fun campoDeBusca(): View {
        val campo = EditText(activity).apply {
            hint = "Buscar nos favoritos"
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

    private fun atualizar() {
        val colecao = favoritos.atual()
        if (pastaAtual != null && colecao.item(pastaAtual) == null) pastaAtual = null
        val buscando = busca.isNotBlank()
        linhas = if (buscando) colecao.buscar(busca) else colecao.filhos(pastaAtual)
        titulo.text = when {
            buscando -> "Busca nos favoritos"
            pastaAtual == null -> "Favoritos"
            else -> colecao.caminho(pastaAtual).joinToString(" › ") { it.titulo }
        }
        val dentro = pastaAtual != null && !buscando
        botaoVoltar.setImageResource(
            if (dentro) R.drawable.icone_voltar_da_barra_do_navegador_chromebrothers else R.drawable.icone_de_fechar_o_player_de_video,
        )
        botaoVoltar.contentDescription = if (dentro) "Voltar" else "Fechar"
        adaptador.notifyDataSetChanged()
        vazio.text = when {
            buscando -> "Nada encontrado para \"${busca.trim()}\"."
            pastaAtual != null -> "Pasta vazia."
            else -> "Nenhum favorito ainda.\nNo menu ⋮, toque em \"Adicionar aos favoritos\" numa página."
        }
        vazio.visibility = if (linhas.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun opcoes(item: Favorito) {
        val endereco = item.endereco
        val lista = buildList {
            if (endereco != null) {
                add("Abrir em nova aba" to 0)
                add("Copiar endereço" to 1)
            }
            add("Editar" to 2)
            add("Mover para…" to 3)
            add("Apagar" to 4)
        }
        CaixaDeEscolhaDoNavegador.mostrar(activity, item.titulo.take(60), lista) { opcao ->
            when (opcao) {
                0 -> {
                    dialogo.dismiss()
                    aoAbrir(endereco!!, true)
                }
                1 -> {
                    activity.getSystemService(ClipboardManager::class.java)
                        ?.setPrimaryClip(ClipData.newPlainText("link", endereco))
                    Toast.makeText(activity, "Endereço copiado", Toast.LENGTH_SHORT).show()
                }
                2 -> EdicaoDeFavoritoDoNavegador.editar(activity, item.id)
                3 -> EdicaoDeFavoritoDoNavegador.escolherPasta(activity, item.pai, semEstaPasta = item.id.takeIf { item.ehPasta }) { pasta ->
                    favoritos.alterar { it.mover(item.id, pasta) }
                }
                else -> EdicaoDeFavoritoDoNavegador.remover(activity, item.id)
            }
        }
    }

    private inner class Adaptador : RecyclerView.Adapter<Linha>() {
        override fun getItemCount() = linhas.size
        override fun onCreateViewHolder(pai: ViewGroup, tipo: Int) = Linha()
        override fun onBindViewHolder(dono: Linha, posicao: Int) = dono.ligar(linhas[posicao])
    }

    private inner class Linha : RecyclerView.ViewHolder(LinearLayout(activity)) {
        private val imagem = ImageView(activity)
        private val nome = TextView(activity)
        private val detalhe = TextView(activity)

        init {
            (itemView as LinearLayout).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = dp(60)
                setPadding(dp(20), dp(4), dp(20), dp(4))
                layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                val fundo = android.util.TypedValue()
                activity.theme.resolveAttribute(android.R.attr.selectableItemBackground, fundo, true)
                setBackgroundResource(fundo.resourceId)
                addView(imagem, LinearLayout.LayoutParams(dp(22), dp(22)))
                addView(
                    LinearLayout(activity).apply {
                        orientation = LinearLayout.VERTICAL
                        setPadding(dp(16), 0, 0, 0)
                        addView(nome)
                        addView(detalhe)
                    },
                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
                )
            }
            nome.apply {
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

        fun ligar(item: Favorito) {
            nome.text = item.titulo
            val endereco = item.endereco
            if (endereco == null) {
                val quantos = favoritos.atual().quantidadeDentro(item.id)
                detalhe.text = if (quantos == 1) "1 página" else "$quantos páginas"
                imagem.setImageResource(R.drawable.icone_de_pasta_dos_favoritos)
                imagem.imageTintList = ColorStateList.valueOf(paleta.destaque)
                itemView.setOnClickListener {
                    pastaAtual = item.id
                    atualizar()
                }
            } else {
                detalhe.text = endereco.substringAfter("://").removePrefix("www.").removeSuffix("/")
                val bitmap = icone(endereco)
                if (bitmap != null) {
                    imagem.imageTintList = null
                    imagem.setImageBitmap(bitmap)
                } else {
                    imagem.setImageResource(R.drawable.icone_globo_da_aba_sem_favicon)
                    imagem.imageTintList = ColorStateList.valueOf(paleta.textoSuave)
                }
                itemView.setOnClickListener {
                    dialogo.dismiss()
                    aoAbrir(endereco, false)
                }
            }
            itemView.setOnLongClickListener {
                opcoes(item)
                true
            }
        }
    }
}
