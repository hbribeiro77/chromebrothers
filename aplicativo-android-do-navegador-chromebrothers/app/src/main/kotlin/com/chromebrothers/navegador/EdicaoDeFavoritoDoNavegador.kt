package com.chromebrothers.navegador

import android.app.Activity
import android.graphics.Color
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView

/** Caixas dos favoritos: editar (nome, endereço, pasta, remover), escolher pasta e criar pasta. */
object EdicaoDeFavoritoDoNavegador {
    private val favoritos get() = FavoritosDoNavegadorChromebrothers

    private fun nomeDaPasta(id: String?): String =
        favoritos.atual().item(id)?.titulo ?: "Favoritos"

    /**
     * Lista "Favoritos" (a raiz) e todas as pastas, recuadas pela profundidade, mais "Nova pasta…".
     * [semEstaPasta]: ao mover uma pasta, ela e as subpastas não aparecem.
     */
    fun escolherPasta(activity: Activity, atual: String?, semEstaPasta: String? = null, aoEscolher: (String?) -> Unit) {
        val colecao = favoritos.atual()
        val opcoes = mutableListOf<Pair<String, String?>>("Favoritos" to null)
        fun descer(pai: String?, nivel: Int) {
            colecao.filhos(pai).filter { it.ehPasta && it.id != semEstaPasta }.forEach { pasta ->
                opcoes += ("   ".repeat(nivel) + "▸ " + pasta.titulo) to pasta.id
                descer(pasta.id, nivel + 1)
            }
        }
        descer(null, 1)
        val novaPasta = "nova-pasta"
        val comNova = opcoes.map { it.first to it.second } + ("+ Nova pasta…" to novaPasta)
        CaixaDeEscolhaDoNavegador.mostrar(
            activity,
            "Salvar em",
            comNova,
            indiceSelecionado = opcoes.indexOfFirst { it.second == atual },
        ) { escolhida ->
            if (escolhida == novaPasta) {
                criarPasta(activity, atual) { aoEscolher(it) }
            } else {
                aoEscolher(escolhida)
            }
        }
    }

    fun criarPasta(activity: Activity, dentroDe: String?, depois: (String) -> Unit = {}) {
        CaixaDeConfirmacaoDoNavegador.pedirTexto(
            activity = activity,
            titulo = "Nova pasta",
            mensagem = "Dentro de ${nomeDaPasta(dentroDe)}",
            valorInicial = "",
            textoConfirmar = "Criar",
        ) { nome ->
            val id = favoritos.novoId()
            favoritos.alterar { it.criarPasta(id, nome, dentroDe, System.currentTimeMillis()) }
            depois(id)
        }
    }

    /** Editar um favorito (página ou pasta): nome, endereço, pasta e remover. */
    fun editar(activity: Activity, id: String) {
        val item = favoritos.atual().item(id) ?: return
        val densidade = activity.resources.displayMetrics.density
        fun campo(valor: String, dica: String) = EditText(activity).apply {
            setText(valor)
            hint = dica
            isSingleLine = true
            textSize = 16f
            setTextColor(Color.parseColor("#F4F7FB"))
            setHintTextColor(Color.parseColor("#8A9099"))
            setBackgroundResource(R.drawable.fundo_do_campo_da_caixa_de_dialogo_do_editor_de_imagem)
            setPadding((14 * densidade).toInt(), 0, (14 * densidade).toInt(), 0)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (48 * densidade).toInt())
                .apply { topMargin = (8 * densidade).toInt() }
        }
        val nome = campo(item.titulo, "Nome")
        val endereco = if (item.ehPasta) null else campo(item.endereco.orEmpty(), "Endereço")
        var pastaEscolhida = item.pai
        val pasta = TextView(activity).apply {
            textSize = 15f
            setTextColor(Color.parseColor("#8AB4F8"))
            setPadding(0, (16 * densidade).toInt(), 0, (4 * densidade).toInt())
        }
        fun mostrarPasta() {
            pasta.text = "Pasta: ${nomeDaPasta(pastaEscolhida)}  ›"
        }
        mostrarPasta()
        pasta.setOnClickListener {
            escolherPasta(activity, pastaEscolhida, semEstaPasta = item.id.takeIf { item.ehPasta }) {
                pastaEscolhida = it
                mostrarPasta()
            }
        }
        val conteudo = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            addView(nome)
            endereco?.let { addView(it) }
            addView(pasta)
        }
        CaixaDoPedidoDaPagina(
            activity,
            if (item.ehPasta) "Editar pasta" else "Editar favorito",
            null,
            conteudo,
            textoConfirmar = "Salvar",
            textoExtra = "Remover",
            fecharAoTocarFora = false,
            aoExtra = { remover(activity, id) },
            aoConfirmar = {
                favoritos.alterar {
                    it.editar(id, nome.text.toString(), endereco?.text?.toString()).mover(id, pastaEscolhida)
                }
            },
            aoCancelar = {},
        ).mostrar()
    }

    /** Pasta com conteúdo pede confirmação; página sai direto (com aviso). */
    fun remover(activity: Activity, id: String) {
        val item = favoritos.atual().item(id) ?: return
        val dentro = if (item.ehPasta) favoritos.atual().quantidadeDentro(id) else 0
        if (item.ehPasta && dentro > 0) {
            CaixaDeConfirmacaoDoNavegador.mostrar(
                activity = activity,
                titulo = "Apagar a pasta \"${item.titulo}\"?",
                mensagem = if (dentro == 1) {
                    "A página dentro dela também sai dos favoritos."
                } else {
                    "As $dentro páginas dentro dela também saem dos favoritos."
                },
                textoConfirmar = "Apagar",
            ) { favoritos.alterar { it.apagar(id) } }
        } else {
            favoritos.alterar { it.apagar(id) }
            android.widget.Toast.makeText(activity, "\"${item.titulo}\" saiu dos favoritos", android.widget.Toast.LENGTH_SHORT).show()
        }
    }
}
