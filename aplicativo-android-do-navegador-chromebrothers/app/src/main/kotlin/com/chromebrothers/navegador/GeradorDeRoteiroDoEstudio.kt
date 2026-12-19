package com.chromebrothers.navegador

import android.app.Activity
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.chromebrothers.navegador.regras.CenaDoRoteiro
import com.chromebrothers.navegador.regras.ElementoParaORoteiro
import com.chromebrothers.navegador.regras.FimDoEnvioDoChat
import com.chromebrothers.navegador.regras.ItemDoElenco
import com.chromebrothers.navegador.regras.MensagemDeChat
import com.chromebrothers.navegador.regras.PlanoSugeridoPeloRoteiro
import com.chromebrothers.navegador.regras.RoteiroDoEstudio
import com.chromebrothers.navegador.regras.RoteiroDoProjetoDeVideo

/**
 * Gerador de roteiro do Estúdio, em três etapas, cada uma aprovada antes da seguinte:
 * 1. Ideia (premissa, duração, estilo, elementos, língua dos prompts);
 * 2. História (a IA escreve; dá para editar, pedir ajuste ou outra versão);
 * 3. Elenco e lugares (a IA lista personagens, cenários e objetos; cada um é ligado a um elemento que já
 *    existe, vira um elemento novo ou fica só descrito; dá para abrir o gerador de imagem com a ficha dele);
 * 4. Planos (a IA divide em cenas e detalha cada cena em planos, uma por vez; "Criar planos" põe tudo
 *    na trilha de planos).
 * Usa a chave e o modelo do chat (OpenRouter).
 */
class GeradorDeRoteiroDoEstudio(
    private val activity: Activity,
    inicial: RoteiroDoProjetoDeVideo?,
    elementosIniciais: List<ElementoParaORoteiro>,
    private val chave: String,
    private val modelo: String,
    /** O roteiro mudou (guardar no projeto). */
    private val aoMudarRoteiro: (RoteiroDoProjetoDeVideo) -> Unit,
    /** "Criar planos": os planos aprovados, na ordem. */
    private val aoCriarPlanos: (List<PlanoSugeridoPeloRoteiro>) -> Unit,
    /** Criar o elemento de geração de um item do elenco (sem imagens); devolve o @token. */
    private val aoCriarElemento: (ItemDoElenco) -> Result<String> = { Result.failure(IllegalStateException()) },
    /** Abrir o gerador de imagem com este prompt (o roteiro fecha antes). */
    private val aoGerarReferencia: (String) -> Unit = {},
    /** Quanto o gerador faz numa geração: acima de 15 s, os planos vêm agrupados em sequências. */
    private val duracaoMaximaS: Int = 15,
) {
    private var elementos: List<ElementoParaORoteiro> = elementosIniciais
    private val d = activity.resources.displayMetrics.density
    private fun dp(v: Int) = (v * d).toInt()
    private val cliente = ClienteDeChatDaOpenRouter()
    private var roteiro = inicial ?: RoteiroDoProjetoDeVideo()
    private var cenas: List<CenaDoRoteiro> = emptyList()
    private var planos: List<PlanoSugeridoPeloRoteiro> = emptyList()
    private var trabalhando = false

    private val modal = ModalEscuroDoNavegador(activity, activity.getString(R.string.estudio_roteiro_titulo), larguraDp = 900)
    private val conteudo = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
    private val rolagem = ScrollView(activity).apply { addView(conteudo) }
    private val acoes = LinearLayout(activity).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.END or Gravity.CENTER_VERTICAL
    }
    private val situacao = TextView(activity).apply {
        setTextColor(Color.parseColor("#8AB4F8"))
        textSize = 14f
        visibility = View.GONE
    }

    fun mostrar() {
        val altura = (activity.resources.displayMetrics.heightPixels * 0.58f).toInt()
        modal.corpo.addView(rolagem, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, altura))
        modal.corpo.addView(situacao, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) })
        modal.corpo.addView(
            HorizontalScrollView(activity).apply {
                isHorizontalScrollBarEnabled = false
                addView(acoes)
            },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(10) },
        )
        modal.botao(activity.getString(R.string.estudio_roteiro_fechar))
        modal.aoFechar { cliente.cancelar() }
        if (chave.isBlank()) {
            limpar()
            texto(activity.getString(R.string.estudio_roteiro_sem_chave))
        } else if (roteiro.historia.isNotBlank() && roteiro.elenco.isNotEmpty()) {
            etapaDoElenco()
        } else if (roteiro.historia.isNotBlank()) {
            etapaDaHistoria()
        } else {
            etapaDaIdeia()
        }
        modal.mostrar(cancelavel = false)
    }

    // ---- etapas ----

    private fun etapaDaIdeia() {
        limpar()
        titulo(R.string.estudio_roteiro_etapa_ideia)
        rotulo(R.string.estudio_roteiro_ideia)
        val ideia = campo(roteiro.ideia, R.string.estudio_roteiro_ideia_dica, linhas = 4)
        rotulo(R.string.estudio_roteiro_duracao)
        var duracao = roteiro.duracaoAlvoS
        escolhas(RoteiroDoEstudio.DURACOES_ALVO_S.map { "${it / 60} min" to it }, duracao) { duracao = it }
        rotulo(R.string.estudio_roteiro_estilo)
        val estilo = campo(roteiro.estilo, R.string.estudio_roteiro_estilo_dica, linhas = 1)
        rotulo(R.string.estudio_roteiro_idioma)
        var idioma = roteiro.idioma
        escolhas(listOf("Português" to "pt", "English" to "en"), idioma) { idioma = it }
        rotulo(R.string.estudio_roteiro_elementos)
        val escolhidos = roteiro.elementos.toMutableSet()
        if (elementos.isEmpty()) {
            texto(activity.getString(R.string.estudio_roteiro_sem_elementos))
        } else {
            val fileira = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
            elementos.forEach { e ->
                val b = botao("@${e.token}") {}
                fun pintar() { b.alpha = if (e.token in escolhidos) 1f else 0.4f }
                b.setOnClickListener {
                    if (!escolhidos.add(e.token)) escolhidos.remove(e.token)
                    pintar()
                }
                pintar()
                fileira.addView(b)
            }
            conteudo.addView(HorizontalScrollView(activity).apply { isHorizontalScrollBarEnabled = false; addView(fileira) })
        }
        fun lerCampos() {
            roteiro = roteiro.copy(
                ideia = ideia.text.toString().trim(),
                duracaoAlvoS = duracao,
                estilo = estilo.text.toString().trim(),
                idioma = idioma,
                elementos = elementos.map { it.token }.filter { it in escolhidos },
            )
            aoMudarRoteiro(roteiro)
        }
        acao(R.string.estudio_roteiro_escrever_historia, principal = true) {
            lerCampos()
            if (roteiro.ideia.isBlank()) {
                avisar(activity.getString(R.string.estudio_roteiro_falta_ideia))
                return@acao
            }
            escreverHistoria(anterior = null, ajuste = null)
        }
        if (roteiro.historia.isNotBlank()) {
            acao(R.string.estudio_roteiro_ir_para_historia) { lerCampos(); etapaDaHistoria() }
        }
    }

    private var campoDaHistoria: EditText? = null

    private fun etapaDaHistoria() {
        limpar()
        titulo(R.string.estudio_roteiro_etapa_historia)
        val historia = campo(roteiro.historia, R.string.estudio_roteiro_historia_dica, linhas = 14)
        campoDaHistoria = historia
        rotulo(R.string.estudio_roteiro_ajuste)
        val ajuste = campo("", R.string.estudio_roteiro_ajuste_dica, linhas = 2)
        fun guardarTexto() {
            roteiro = roteiro.copy(historia = historia.text.toString().trim())
            aoMudarRoteiro(roteiro)
        }
        acao(R.string.estudio_roteiro_voltar_ideia) { guardarTexto(); etapaDaIdeia() }
        acao(R.string.estudio_roteiro_outra_versao) {
            guardarTexto()
            escreverHistoria(anterior = roteiro.historia, ajuste = null)
        }
        acao(R.string.estudio_roteiro_ajustar) {
            guardarTexto()
            val pedido = ajuste.text.toString().trim()
            if (pedido.isBlank()) {
                avisar(activity.getString(R.string.estudio_roteiro_falta_ajuste))
                return@acao
            }
            escreverHistoria(anterior = roteiro.historia, ajuste = pedido)
        }
        acao(R.string.estudio_roteiro_elenco, principal = true) {
            guardarTexto()
            if (roteiro.historia.isBlank()) {
                avisar(activity.getString(R.string.estudio_roteiro_falta_historia))
                return@acao
            }
            if (roteiro.elenco.isEmpty()) levantarElenco() else etapaDoElenco()
        }
    }

    private fun etapaDoElenco() {
        limpar()
        titulo(R.string.estudio_roteiro_etapa_elenco)
        texto(activity.getString(R.string.estudio_roteiro_elenco_explica))
        val ingles = roteiro.idioma == "en"
        roteiro.elenco.forEachIndexed { k, item ->
            val cartao = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(12), dp(10), dp(12), dp(10))
                background = GradientDrawable().apply {
                    cornerRadius = 10f * d
                    setColor(Color.parseColor("#1B1E24"))
                }
            }
            val icone = when (item.tipo) { "cenario" -> "🏞️"; "objeto" -> "📦"; else -> "👤" }
            cartao.addView(TextView(activity).apply {
                text = "$icone ${item.nome}" + if (item.ligado) "  →  @${item.token} ✓" else ""
                setTextColor(Color.parseColor(if (item.ligado) "#81C995" else "#F4F7FB"))
                textSize = 15f
                paint.isFakeBoldText = true
            })
            cartao.addView(TextView(activity).apply {
                text = item.descricao.ifBlank { "—" }
                setTextColor(Color.parseColor("#AEB4BE"))
                textSize = 13f
                setPadding(0, dp(4), 0, dp(6))
                setTextIsSelectable(true)
            })
            val fileira = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
            if (!item.ligado) {
                fileira.addView(botao(activity.getString(R.string.estudio_roteiro_elenco_criar), principal = true) { criarElemento(k) })
            }
            fileira.addView(botao(activity.getString(if (item.ligado) R.string.estudio_roteiro_elenco_trocar else R.string.estudio_roteiro_elenco_usar)) { escolherElemento(k) })
            fileira.addView(botao(activity.getString(R.string.estudio_roteiro_elenco_gerar_imagem)) {
                aoMudarRoteiro(roteiro)
                modal.fechar()
                aoGerarReferencia(RoteiroDoEstudio.promptDaReferencia(item, ingles))
            })
            cartao.addView(HorizontalScrollView(activity).apply { isHorizontalScrollBarEnabled = false; addView(fileira) })
            conteudo.addView(cartao, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) })
        }
        if (roteiro.elenco.isEmpty()) texto(activity.getString(R.string.estudio_roteiro_elenco_vazio))
        acao(R.string.estudio_roteiro_voltar_historia) { etapaDaHistoria() }
        acao(R.string.estudio_roteiro_elenco_refazer) { levantarElenco() }
        acao(R.string.estudio_roteiro_dividir_em_planos, principal = true) { dividirEmPlanos() }
    }

    private fun mudarItemDoElenco(k: Int, novo: ItemDoElenco) {
        roteiro = roteiro.copy(elenco = roteiro.elenco.toMutableList().apply { this[k] = novo })
        aoMudarRoteiro(roteiro)
        etapaDoElenco()
    }

    /** Ligar o item a um elemento que já existe (ou a nenhum). */
    private fun escolherElemento(k: Int) {
        val item = roteiro.elenco.getOrNull(k) ?: return
        val janela = ModalEscuroDoNavegador(activity, activity.getString(R.string.estudio_roteiro_elenco_escolher, item.nome), larguraDp = 900)
        val lista = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        lista.addView(janela.opcao(activity.getString(R.string.estudio_roteiro_elenco_nenhum), marcada = !item.ligado) {
            janela.fechar()
            mudarItemDoElenco(k, item.copy(token = ""))
        })
        elementos.forEach { e ->
            lista.addView(janela.opcao("@${e.token} (${e.tipo})" + if (e.descricao.isNotBlank()) " — ${e.descricao.take(90)}" else "", marcada = e.token == item.token) {
                janela.fechar()
                mudarItemDoElenco(k, item.copy(token = e.token))
            })
        }
        janela.corpo.addView(
            ScrollView(activity).apply { addView(lista) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (activity.resources.displayMetrics.heightPixels * 0.5f).toInt()),
        )
        janela.botao(activity.getString(R.string.estudio_roteiro_fechar))
        janela.mostrar()
    }

    /** Criar um elemento novo para o item: nome e descrição vêm preenchidos e podem ser mudados. */
    private fun criarElemento(k: Int) {
        val item = roteiro.elenco.getOrNull(k) ?: return
        val janela = ModalEscuroDoNavegador(activity, activity.getString(R.string.estudio_roteiro_elenco_criar_titulo), larguraDp = 900)
        janela.mensagem(activity.getString(R.string.estudio_roteiro_elenco_criar_explica))
        fun campoDaJanela(valor: String, linhas: Int) = EditText(activity).apply {
            setText(valor)
            setTextColor(Color.parseColor("#F4F7FB"))
            textSize = 15f
            gravity = Gravity.TOP or Gravity.START
            if (linhas > 1) {
                minLines = linhas
                inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                    android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            } else {
                isSingleLine = true
            }
            background = GradientDrawable().apply {
                cornerRadius = 10f * d
                setColor(Color.parseColor("#1B1E24"))
                setStroke(dp(1), Color.parseColor("#3A3F48"))
            }
            setPadding(dp(12), dp(10), dp(12), dp(10))
            janela.corpo.addView(this, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) })
        }
        val nome = campoDaJanela(item.nome, 1)
        val descricao = campoDaJanela(item.descricao, 4)
        janela.botao(activity.getString(R.string.estudio_roteiro_fechar))
        janela.botao(activity.getString(R.string.estudio_roteiro_elenco_criar_confirmar), ModalEscuroDoNavegador.Botao.PRINCIPAL, fecha = false) {
            val novo = item.copy(nome = nome.text.toString().trim(), descricao = descricao.text.toString().trim())
            aoCriarElemento(novo).onSuccess { token ->
                janela.fechar()
                elementos = elementos + ElementoParaORoteiro(token, novo.tipo, novo.descricao)
                mudarItemDoElenco(k, novo.copy(token = token))
            }.onFailure { e ->
                android.widget.Toast.makeText(activity, e.message ?: activity.getString(R.string.estudio_roteiro_elenco_criar_falhou), android.widget.Toast.LENGTH_LONG).show()
            }
        }
        janela.mostrar()
    }

    private fun etapaDosPlanos() {
        limpar()
        titulo(R.string.estudio_roteiro_etapa_planos)
        val total = planos.sumOf { it.duracaoS }
        texto(activity.getString(R.string.estudio_roteiro_resumo_dos_planos, planos.size, cenas.size, LinhaDoTempoDoEditorDeVideo.tempo(total * 1000L)))
        val manter = planos.indices.toMutableSet()
        // Sequências (vários planos num vídeo): "⛓1", "⛓2"… na frente de cada plano do grupo.
        val grupoDe = mutableMapOf<Int, Int>()
        RoteiroDoEstudio.gruposDeSequencia(planos, duracaoMaximaS).forEachIndexed { g, idx -> idx.forEach { grupoDe[it] = g + 1 } }
        var cenaAtual: String? = null
        planos.forEachIndexed { k, pl ->
            if (pl.cena != cenaAtual) {
                cenaAtual = pl.cena
                conteudo.addView(TextView(activity).apply {
                    text = "🎬 ${pl.cena}"
                    setTextColor(Color.parseColor("#E8C766"))
                    textSize = 15f
                    paint.isFakeBoldText = true
                    setPadding(0, dp(12), 0, dp(4))
                })
            }
            val item = TextView(activity).apply {
                text = (grupoDe[k]?.let { "⛓$it · " } ?: "") + "${pl.duracaoS}s · " +
                    listOfNotNull(pl.ligacao?.let { "${it.emoji} ${it.rotulo}" }, pl.enquadramento?.rotulo)
                        .joinToString(" · ").let { if (it.isEmpty()) "" else "$it · " } +
                    pl.textoDoPlano(roteiro.idioma == "en")
                setTextColor(Color.parseColor("#E8EAED"))
                textSize = 14f
                setPadding(dp(10), dp(8), dp(10), dp(8))
                background = GradientDrawable().apply {
                    cornerRadius = 8f * d
                    setColor(Color.parseColor("#1B1E24"))
                }
            }
            // Tocar tira (ou devolve) o plano da lista que vai ser criada.
            item.setOnClickListener {
                if (!manter.add(k)) manter.remove(k)
                item.alpha = if (k in manter) 1f else 0.35f
            }
            conteudo.addView(item, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(4) })
        }
        texto(activity.getString(R.string.estudio_roteiro_toque_para_tirar))
        acao(R.string.estudio_roteiro_voltar_historia) { etapaDaHistoria() }
        acao(R.string.estudio_roteiro_refazer_planos) { dividirEmPlanos() }
        acao(R.string.estudio_roteiro_criar_planos, principal = true) {
            val escolhidos = planos.filterIndexed { k, _ -> k in manter }
            if (escolhidos.isEmpty()) return@acao
            aoCriarPlanos(escolhidos)
            modal.fechar()
        }
    }

    // ---- IA ----

    private fun escreverHistoria(anterior: String?, ajuste: String?) {
        if (trabalhando) return
        etapaDaHistoria()
        val campo = campoDaHistoria ?: return
        val antes = campo.text.toString()
        campo.setText("")
        ocupado(true, activity.getString(R.string.estudio_roteiro_escrevendo))
        pedir(RoteiroDoEstudio.mensagensDaHistoria(roteiro, elementos, anterior, ajuste), aoParcial = { campo.setText(it) }) { texto, erro ->
            ocupado(false)
            if (erro != null || texto.isBlank()) {
                if (campo.text.isBlank()) campo.setText(antes)
                avisar(erro ?: activity.getString(R.string.estudio_roteiro_resposta_vazia))
                return@pedir
            }
            roteiro = roteiro.copy(historia = texto.trim())
            aoMudarRoteiro(roteiro)
        }
    }

    private fun levantarElenco() {
        if (trabalhando) return
        ocupado(true, activity.getString(R.string.estudio_roteiro_levantando_elenco))
        pedir(RoteiroDoEstudio.mensagensDoElenco(roteiro, elementos)) { texto, erro ->
            ocupado(false)
            val lidos = RoteiroDoEstudio.lerElenco(texto, elementos.map { it.token }.toSet())
            if (erro != null || lidos.isEmpty()) {
                avisar(erro ?: activity.getString(R.string.estudio_roteiro_elenco_vazio))
                if (roteiro.elenco.isNotEmpty()) etapaDoElenco()
                return@pedir
            }
            roteiro = roteiro.copy(elenco = lidos)
            aoMudarRoteiro(roteiro)
            etapaDoElenco()
        }
    }

    private fun dividirEmPlanos() {
        if (trabalhando) return
        ocupado(true, activity.getString(R.string.estudio_roteiro_dividindo_cenas))
        pedir(RoteiroDoEstudio.mensagensDasCenas(roteiro, elementos)) { texto, erro ->
            val lidas = RoteiroDoEstudio.lerCenas(texto)
            if (erro != null || lidas.isEmpty()) {
                ocupado(false)
                avisar(erro ?: activity.getString(R.string.estudio_roteiro_sem_cenas))
                return@pedir
            }
            cenas = lidas
            detalharCena(0, mutableListOf())
        }
    }

    /** Uma cena por pedido (respostas curtas: nada é cortado no meio). */
    private fun detalharCena(k: Int, acumulados: MutableList<PlanoSugeridoPeloRoteiro>) {
        if (k >= cenas.size) {
            ocupado(false)
            planos = acumulados
            if (planos.isEmpty()) avisar(activity.getString(R.string.estudio_roteiro_sem_planos)) else etapaDosPlanos()
            return
        }
        situacao.text = activity.getString(R.string.estudio_roteiro_detalhando_cena, k + 1, cenas.size, cenas[k].titulo)
        val anterior = acumulados.lastOrNull()?.descricao
        pedir(RoteiroDoEstudio.mensagensDosPlanos(roteiro, elementos, cenas, k, anterior, duracaoMaximaS)) { texto, erro ->
            if (erro != null) {
                ocupado(false)
                avisar(erro)
                // O que já veio não se perde.
                if (acumulados.isNotEmpty()) {
                    planos = acumulados
                    etapaDosPlanos()
                }
                return@pedir
            }
            acumulados += RoteiroDoEstudio.lerPlanos(texto, cenas[k].titulo)
            detalharCena(k + 1, acumulados)
        }
    }

    private fun pedir(mensagens: List<MensagemDeChat>, aoParcial: (String) -> Unit = {}, aoTerminar: (String, String?) -> Unit) {
        var ultimo = ""
        cliente.enviar(
            chave = chave,
            modelo = modelo,
            mensagens = mensagens,
            aoTrecho = { parcial ->
                ultimo = parcial
                if (modal.aberto) aoParcial(parcial)
            },
            aoTerminar = { fim: FimDoEnvioDoChat ->
                if (modal.aberto) aoTerminar(ultimo, fim.erro)
            },
        )
    }

    // ---- peças da tela ----

    private fun ocupado(sim: Boolean, mensagem: String = "") {
        trabalhando = sim
        situacao.visibility = if (sim) View.VISIBLE else View.GONE
        situacao.text = mensagem
        for (i in 0 until acoes.childCount) acoes.getChildAt(i).let {
            it.isEnabled = !sim
            it.alpha = if (sim) 0.4f else 1f
        }
    }

    private fun avisar(mensagem: String) {
        situacao.visibility = View.VISIBLE
        situacao.setTextColor(Color.parseColor("#F28B82"))
        situacao.text = mensagem
        situacao.postDelayed({ situacao.setTextColor(Color.parseColor("#8AB4F8")) }, 6000)
    }

    private fun limpar() {
        conteudo.removeAllViews()
        acoes.removeAllViews()
        rolagem.scrollTo(0, 0)
    }

    private fun titulo(id: Int) {
        conteudo.addView(TextView(activity).apply {
            text = activity.getString(id)
            setTextColor(Color.parseColor("#8AB4F8"))
            textSize = 13f
            paint.isFakeBoldText = true
        })
    }

    private fun rotulo(id: Int) {
        conteudo.addView(TextView(activity).apply {
            text = activity.getString(id)
            setTextColor(Color.parseColor("#C5CAD3"))
            textSize = 14f
            setPadding(0, dp(12), 0, dp(4))
        })
    }

    private fun texto(t: String) {
        conteudo.addView(TextView(activity).apply {
            text = t
            setTextColor(Color.parseColor("#AEB4BE"))
            textSize = 14f
            setPadding(0, dp(8), 0, dp(4))
        })
    }

    private fun campo(valor: String, dica: Int, linhas: Int): EditText {
        val e = EditText(activity).apply {
            setText(valor)
            hint = activity.getString(dica)
            setHintTextColor(Color.parseColor("#6B7280"))
            setTextColor(Color.parseColor("#F4F7FB"))
            textSize = 15f
            gravity = Gravity.TOP or Gravity.START
            if (linhas > 1) {
                minLines = linhas
                inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                    android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            } else {
                isSingleLine = true
            }
            background = GradientDrawable().apply {
                cornerRadius = 10f * d
                setColor(Color.parseColor("#1B1E24"))
                setStroke(dp(1), Color.parseColor("#3A3F48"))
            }
            setPadding(dp(12), dp(10), dp(12), dp(10))
        }
        conteudo.addView(e, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        return e
    }

    private fun <T> escolhas(opcoes: List<Pair<String, T>>, atual: T, aoEscolher: (T) -> Unit) {
        val fileira = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
        val botoes = mutableListOf<Pair<Button, T>>()
        var escolhido = atual
        fun pintar() = botoes.forEach { (b, v) -> b.alpha = if (v == escolhido) 1f else 0.4f }
        opcoes.forEach { (rotulo, valor) ->
            val b = botao(rotulo) {
                escolhido = valor
                aoEscolher(valor)
                pintar()
            }
            botoes += b to valor
            fileira.addView(b)
        }
        pintar()
        conteudo.addView(fileira)
    }

    private fun botao(rotulo: String, principal: Boolean = false, aoTocar: () -> Unit): Button = Button(activity).apply {
        text = rotulo
        isAllCaps = false
        textSize = 14f
        minWidth = 0
        minimumWidth = 0
        minHeight = 0
        minimumHeight = 0
        stateListAnimator = null
        setTextColor(Color.parseColor(if (principal) "#121418" else "#E8EAED"))
        background = GradientDrawable().apply {
            cornerRadius = 18f * d
            setColor(Color.parseColor(if (principal) "#8AB4F8" else "#2A2F38"))
        }
        setPadding(dp(14), dp(8), dp(14), dp(8))
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(8) }
        setOnClickListener { aoTocar() }
    }

    private fun acao(id: Int, principal: Boolean = false, aoTocar: () -> Unit) {
        acoes.addView(botao(activity.getString(id), principal, aoTocar))
    }
}
