package com.chromebrothers.navegador

import android.content.Context
import android.util.AtomicFile
import com.chromebrothers.navegador.regras.ArquivoSemPrompt
import com.chromebrothers.navegador.regras.ItemDaBibliotecaDeImagensCapturadas
import com.chromebrothers.navegador.regras.ItemDaBibliotecaDeVideos
import com.chromebrothers.navegador.regras.PeriodoAtivoDoProjeto
import com.chromebrothers.navegador.regras.ProjetoDeMidia
import com.chromebrothers.navegador.regras.ReceitaDeGeracaoMcp
import com.chromebrothers.navegador.regras.ReceitaParaRecuperarPrompt
import com.chromebrothers.navegador.regras.RegistroDaMidiaNoCatalogo
import com.chromebrothers.navegador.regras.RegrasDoCatalogoDaMidia
import com.chromebrothers.navegador.regras.RespostaJsonDaPonteDeGeracaoMcp
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID
import java.util.concurrent.Executors

/**
 * Catálogo permanente da mídia (prompt, modelo, serviço, favorito) e os projetos. Fica na memória;
 * cada mudança grava em segundo plano em `files/catalogo-de-midia/`. As bibliotecas da gaveta
 * aparam em 40 itens — antes de gravar, elas passam o que sabem para cá ([absorverVideos]/[absorverImagens]).
 */
object CatalogoDaMidiaNoAparelho {
    private val trava = Any()
    private var pasta: File? = null
    private val registros = LinkedHashMap<String, RegistroDaMidiaNoCatalogo>()
    private val projetos = LinkedHashMap<String, ProjetoDeMidia>()
    /** Card de geração MCP → projeto escolhido no pedido ("" = nenhum). Vale quando o arquivo ficar pronto. */
    private val destinosDosCards = LinkedHashMap<String, String>()
    private var receitasJaCasadas = false
    private val gravador = Executors.newSingleThreadExecutor()

    /** Avisados (em qualquer thread) quando favoritos ou projetos mudam. */
    val ouvintes = java.util.concurrent.CopyOnWriteArrayList<() -> Unit>()

    fun iniciar(context: Context) = iniciar(context.applicationContext.filesDir)

    /** [filesDir] do app (as gravações das bibliotecas só conhecem a própria pasta, filha dele). */
    fun iniciar(filesDir: File) {
        synchronized(trava) {
            if (pasta != null) return
            val p = File(filesDir, "catalogo-de-midia").apply { mkdirs() }
            pasta = p
            runCatching { lerRegistros(File(p, ARQUIVO_DOS_REGISTROS)) }
            runCatching { lerProjetos(File(p, ARQUIVO_DOS_PROJETOS)) }
            runCatching { lerDestinos(File(p, ARQUIVO_DOS_DESTINOS)) }
        }
    }

    // ---------- registros ----------

    fun registro(uri: String): RegistroDaMidiaNoCatalogo? = synchronized(trava) { registros[uri] }

    fun favoritos(): Set<String> = synchronized(trava) { registros.values.filter { it.favorito }.map { it.uri }.toSet() }

    fun alternarFavorito(uri: String): Boolean {
        val agora = synchronized(trava) {
            val atual = registros[uri] ?: RegistroDaMidiaNoCatalogo(uri)
            val novo = atual.copy(favorito = !atual.favorito)
            registros[uri] = novo
            novo.favorito
        }
        gravarRegistros()
        avisar()
        return agora
    }

    fun definirFavorito(uris: Collection<String>, valor: Boolean) {
        synchronized(trava) {
            uris.forEach { uri ->
                val atual = registros[uri] ?: RegistroDaMidiaNoCatalogo(uri)
                registros[uri] = atual.copy(favorito = valor)
            }
        }
        gravarRegistros()
        avisar()
    }

    /** Preenche só o que está em branco (não apaga o que o catálogo já sabia); favorito só liga. */
    private fun anotar(
        uriBruta: String,
        prompt: String,
        modelo: String,
        servico: String,
        favorito: Boolean,
        receita: String = "",
        refs: List<String> = emptyList(),
    ): Boolean {
        if (uriBruta.isBlank()) return false
        val uri = RegrasDoCatalogoDaMidia.uriComoNoVisualizador(uriBruta)
        val atual = registros[uri] ?: RegistroDaMidiaNoCatalogo(uri)
        val novo = atual.copy(
            prompt = atual.prompt.ifBlank { prompt.trim() },
            modelo = atual.modelo.ifBlank { modelo.trim() },
            servico = atual.servico.ifBlank { servico.trim() },
            favorito = atual.favorito || favorito,
            receita = atual.receita.ifBlank { receita.trim() },
            refs = atual.refs.ifEmpty { refs.filter { it.isNotBlank() } },
        )
        if (novo == atual && registros.containsKey(uri)) return false
        if (novo == RegistroDaMidiaNoCatalogo(uri)) return false
        registros[uri] = novo
        return true
    }

    fun absorverVideos(filesDir: File, itens: List<ItemDaBibliotecaDeVideos>) {
        iniciar(filesDir)
        val mudou = synchronized(trava) {
            itens.filter { it.caminhoLocal.isNotBlank() }.map { item ->
                anotar(uriDe(item.caminhoLocal), item.prompt, item.modelo, item.origem, item.favorito, item.idDaReceita, item.refs)
            }.any { it }
        }
        if (mudou) gravarRegistros()
    }

    fun absorverImagens(pastaDasImagens: File, itens: List<ItemDaBibliotecaDeImagensCapturadas>) {
        pastaDasImagens.parentFile?.let { iniciar(it) }
        val mudou = synchronized(trava) {
            itens.map { item ->
                val caminho = item.caminhoLocal.ifBlank { File(pastaDasImagens, item.nomeDoArquivo).absolutePath }
                val aqui = anotar(uriDe(caminho), item.prompt, item.modelo, item.origem, item.favorito, item.idDaReceita, item.refs)
                // Já movida para a Galeria: o Visualizador mostra a cópia pública, não o arquivo interno.
                val naGaleria = item.uriDaGaleria?.let {
                    anotar(it, item.prompt, item.modelo, item.origem, item.favorito, item.idDaReceita, item.refs)
                } ?: false
                aqui || naGaleria
            }.any { it }
        }
        if (mudou) gravarRegistros()
    }

    /**
     * Uma vez por execução: casa as receitas guardadas com os arquivos que perderam o prompt
     * (gerações antigas que já tinham saído da biblioteca quando o catálogo nasceu).
     */
    fun recuperarPeloHistoricoDeReceitas(context: Context, arquivos: List<ArquivoSemPrompt>) {
        iniciar(context)
        synchronized(trava) {
            if (receitasJaCasadas) return
            receitasJaCasadas = true
        }
        val pastaDasReceitas = File(context.filesDir, "receitas-de-geracao")
        val receitas = pastaDasReceitas.listFiles().orEmpty().mapNotNull { f ->
            val r = runCatching { ReceitaDeGeracaoMcp.deJson(f.readText()) }.getOrNull() ?: return@mapNotNull null
            val pedido = runCatching { JSONObject(r.pedidoJson) }.getOrNull() ?: return@mapNotNull null
            ReceitaParaRecuperarPrompt(
                criadoEm = r.criadoEmMs,
                servico = pedido.optString("mcp"),
                ehVideo = r.tipo == ReceitaDeGeracaoMcp.TIPO_VIDEO,
                quantidade = pedido.optInt("quantidade", 1),
                prompt = pedido.optString("prompt"),
                modelo = pedido.optString("modelo"),
                id = r.id,
            )
        }
        if (receitas.isEmpty()) return
        val semPrompt = synchronized(trava) { arquivos.filter { registros[it.uri]?.prompt.isNullOrBlank() } }
        val semReceita = synchronized(trava) { arquivos.filter { registros[it.uri]?.receita.isNullOrBlank() } }
        val achados = RegrasDoCatalogoDaMidia.recuperarPrompts(receitas, semPrompt)
        val casados = RegrasDoCatalogoDaMidia.casarReceitasSemAmbiguidade(receitas, semReceita)
        if (achados.isEmpty() && casados.isEmpty()) return
        synchronized(trava) {
            achados.forEach { (uri, r) -> anotar(uri, r.prompt, r.modelo, r.servico, false) }
            casados.forEach { (uri, r) -> anotar(uri, r.prompt, r.modelo, r.servico, false, receita = r.id) }
        }
        gravarRegistros()
    }

    /**
     * Os cards dos geradores guardam arquivo + receita de cada geração pronta (também depois de ir
     * para a Galeria): a ligação exata, sem adivinhar por horário.
     */
    fun absorverCards(filesDir: File) {
        iniciar(filesDir)
        val mudou = listOf(ARQUIVO_DOS_CARDS_DE_IMAGEM, ARQUIVO_DOS_CARDS_DE_VIDEO).map { nome ->
            val arquivo = File(filesDir, nome)
            if (!arquivo.isFile) return@map false
            val cards = runCatching { JSONObject(arquivo.readText()).optJSONArray("cards") }.getOrNull() ?: return@map false
            synchronized(trava) {
                (0 until cards.length()).map { i -> cards.optJSONObject(i)?.let { anotarCard(it) } ?: false }.any { it }
            }
        }.any { it }
        if (mudou) gravarRegistros()
    }

    private fun anotarCard(card: JSONObject): Boolean {
        val arquivo = card.optString("fileUrl")
        if (arquivo.isBlank()) return false
        return anotar(
            arquivo,
            card.optString("prompt"),
            card.optString("modelo"),
            card.optString("mcp"),
            false,
            receita = card.optString("idDaReceita"),
        )
    }

    /** Mídia que mudou de lugar (ex.: foi para a Galeria): prompt, receita, favorito e projetos vão junto. */
    fun mudouDeLugar(novos: Map<String, String>) {
        if (novos.isEmpty()) return
        val pares = novos.map { (antigo, novo) -> antigo to RegrasDoCatalogoDaMidia.uriComoNoVisualizador(novo) }
        synchronized(trava) {
            pares.forEach { (antigo, novo) ->
                val r = registros.remove(antigo) ?: return@forEach
                val jaNoNovo = registros[novo]
                registros[novo] = if (jaNoNovo == null) r.copy(uri = novo) else jaNoNovo.copy(
                    prompt = jaNoNovo.prompt.ifBlank { r.prompt },
                    modelo = jaNoNovo.modelo.ifBlank { r.modelo },
                    servico = jaNoNovo.servico.ifBlank { r.servico },
                    favorito = jaNoNovo.favorito || r.favorito,
                    receita = jaNoNovo.receita.ifBlank { r.receita },
                    refs = jaNoNovo.refs.ifEmpty { r.refs },
                )
            }
        }
        gravarRegistros()
        mudarProjetos { m ->
            m.values.toList().forEach { p ->
                var novo = p
                pares.forEach { (antigo, n) ->
                    if (antigo in novo.itens) novo = novo.semItens(listOf(antigo)).comItens(listOf(n))
                }
                if (novo != p) m[p.id] = novo.copy(removidos = novo.removidos - pares.map { it.first }.toSet())
            }
        }
    }

    // ---------- projetos ----------

    fun projetos(): List<ProjetoDeMidia> = synchronized(trava) { projetos.values.sortedByDescending { it.criadoEm } }

    fun projeto(id: String?): ProjetoDeMidia? = id?.let { synchronized(trava) { projetos[it] } }

    fun projetoAtivo(): ProjetoDeMidia? = synchronized(trava) { projetos.values.firstOrNull { it.ativo } }

    fun criarProjeto(nome: String): ProjetoDeMidia {
        val p = ProjetoDeMidia(UUID.randomUUID().toString().take(12), nome.trim().ifBlank { "Projeto" }, System.currentTimeMillis())
        mudarProjetos { it[p.id] = p }
        return p
    }

    fun renomearProjeto(id: String, nome: String) = mudarProjetos { m ->
        m[id]?.let { m[id] = it.copy(nome = nome.trim().ifBlank { it.nome }) }
    }

    /** Apaga só o projeto; os arquivos ficam. */
    fun apagarProjeto(id: String) = mudarProjetos { it.remove(id) }

    fun adicionar(id: String, uris: Collection<String>) = mudarProjetos { m -> m[id]?.let { m[id] = it.comItens(uris) } }

    fun remover(id: String, uris: Collection<String>) = mudarProjetos { m -> m[id]?.let { m[id] = it.semItens(uris) } }

    /** Só um ativo por vez: ativar um encerra o período do anterior. null = nenhum ativo. */
    fun ativar(id: String?) {
        val agora = System.currentTimeMillis()
        mudarProjetos { m ->
            m.keys.toList().forEach { k ->
                val p = m.getValue(k)
                m[k] = if (k == id) p.ativar(agora) else p.desativar(agora)
            }
        }
    }

    /**
     * O arquivo vai para [projetoId] (null = nenhum). Se havia um projeto ativo diferente, o arquivo
     * sai dele — senão entraria lá também só por ter nascido no período ativo.
     */
    fun destinar(uri: String, projetoId: String?) {
        if (uri.isBlank()) return
        mudarProjetos { m ->
            val alvo = projetoId?.let { m[it] }
            if (alvo != null) m[alvo.id] = alvo.comItens(listOf(uri))
            m.values.filter { it.ativo && it.id != alvo?.id }.forEach { ativo -> m[ativo.id] = ativo.semItens(listOf(uri)) }
        }
    }

    // ---------- geração MCP: projeto escolhido no pedido ----------

    /** Resposta do "gerar" ({"cards":[{id…}]}) + o projeto do pedido ("" = nenhum; null = não escolheu). */
    fun lembrarDestinoDosCards(respostaJson: String, projetoId: String?) {
        if (projetoId == null) return
        val ids = idsDosCards(respostaJson)
        if (ids.isEmpty()) return
        synchronized(trava) { ids.forEach { destinosDosCards[it] = projetoId } }
        gravarDestinos()
    }

    /** "Tentar de novo": os cards novos herdam o projeto do card substituído. */
    fun herdarDestino(respostaJson: String) {
        val o = runCatching { JSONObject(respostaJson) }.getOrNull() ?: return
        val antigo = o.optString("removido")
        val projeto = synchronized(trava) { destinosDosCards.remove(antigo) } ?: return
        synchronized(trava) { idsDosCards(respostaJson).forEach { destinosDosCards[it] = projeto } }
        gravarDestinos()
    }

    /** Cada atualização de card ({"card":{…}}): pronto com arquivo → aplica o projeto lembrado. */
    fun aoAtualizarCard(json: String) {
        val card = runCatching { JSONObject(json).optJSONObject("card") }.getOrNull() ?: return
        val id = card.optString("id")
        val arquivo = card.optString("fileUrl")
        if (card.optString("status") != "pronto" || arquivo.isBlank()) return
        if (synchronized(trava) { anotarCard(card) }) gravarRegistros()
        val projeto = synchronized(trava) { destinosDosCards.remove(id) } ?: return
        gravarDestinos()
        destinar(arquivo, projeto.ifBlank { null })
    }

    private fun idsDosCards(respostaJson: String): List<String> {
        val arr = runCatching { JSONObject(respostaJson).optJSONArray("cards") }.getOrNull() ?: return emptyList()
        return (0 until arr.length()).mapNotNull { arr.optJSONObject(it)?.optString("id")?.takeIf { id -> id.isNotBlank() } }
    }

    private fun mudarProjetos(mudanca: (MutableMap<String, ProjetoDeMidia>) -> Unit) {
        synchronized(trava) { mudanca(projetos) }
        gravarProjetos()
        avisar()
    }

    private fun avisar() = ouvintes.forEach { runCatching { it() } }

    // ---------- disco ----------

    private fun uriDe(caminho: String): String = RespostaJsonDaPonteDeGeracaoMcp.fileUrlDeCaminho(caminho)

    private fun lerRegistros(arquivo: File) {
        if (!arquivo.isFile) return
        val arr = JSONArray(AtomicFile(arquivo).readFully().toString(Charsets.UTF_8))
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val uri = o.optString("uri")
            if (uri.isBlank()) continue
            registros[uri] = RegistroDaMidiaNoCatalogo(
                uri = uri,
                prompt = o.optString("prompt"),
                modelo = o.optString("modelo"),
                servico = o.optString("servico"),
                favorito = o.optBoolean("favorito"),
                receita = o.optString("receita"),
                refs = textos(o.optJSONArray("refs")).toList(),
            )
        }
    }

    private fun lerProjetos(arquivo: File) {
        if (!arquivo.isFile) return
        val arr = JSONArray(AtomicFile(arquivo).readFully().toString(Charsets.UTF_8))
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val id = o.optString("id")
            if (id.isBlank()) continue
            val periodos = o.optJSONArray("periodos") ?: JSONArray()
            projetos[id] = ProjetoDeMidia(
                id = id,
                nome = o.optString("nome"),
                criadoEm = o.optLong("criadoEm"),
                itens = textos(o.optJSONArray("itens")),
                removidos = textos(o.optJSONArray("removidos")),
                periodos = (0 until periodos.length()).mapNotNull { j ->
                    val p = periodos.optJSONObject(j) ?: return@mapNotNull null
                    PeriodoAtivoDoProjeto(p.optLong("desde"), if (p.has("ate")) p.optLong("ate") else null)
                },
            )
        }
    }

    private fun lerDestinos(arquivo: File) {
        if (!arquivo.isFile) return
        val o = JSONObject(AtomicFile(arquivo).readFully().toString(Charsets.UTF_8))
        o.keys().forEach { k -> destinosDosCards[k] = o.optString(k) }
    }

    private fun gravarDestinos() {
        val p = pasta ?: return
        val copia = synchronized(trava) { destinosDosCards.toMap() }
        gravador.execute { escrever(File(p, ARQUIVO_DOS_DESTINOS), JSONObject(copia).toString()) }
    }

    private fun textos(arr: JSONArray?): Set<String> =
        if (arr == null) emptySet() else (0 until arr.length()).map { arr.optString(it) }.filter { it.isNotBlank() }.toSet()

    private fun gravarRegistros() {
        val p = pasta ?: return
        val copia = synchronized(trava) { registros.values.toList() }
        gravador.execute {
            val arr = JSONArray()
            copia.forEach { r ->
                arr.put(JSONObject().apply {
                    put("uri", r.uri)
                    if (r.prompt.isNotBlank()) put("prompt", r.prompt)
                    if (r.modelo.isNotBlank()) put("modelo", r.modelo)
                    if (r.servico.isNotBlank()) put("servico", r.servico)
                    if (r.favorito) put("favorito", true)
                    if (r.receita.isNotBlank()) put("receita", r.receita)
                    if (r.refs.isNotEmpty()) put("refs", JSONArray(r.refs))
                })
            }
            escrever(File(p, ARQUIVO_DOS_REGISTROS), arr.toString())
        }
    }

    private fun gravarProjetos() {
        val p = pasta ?: return
        val copia = synchronized(trava) { projetos.values.toList() }
        gravador.execute {
            val arr = JSONArray()
            copia.forEach { pr ->
                arr.put(JSONObject().apply {
                    put("id", pr.id)
                    put("nome", pr.nome)
                    put("criadoEm", pr.criadoEm)
                    put("itens", JSONArray(pr.itens.toList()))
                    put("removidos", JSONArray(pr.removidos.toList()))
                    put("periodos", JSONArray().apply {
                        pr.periodos.forEach { pe ->
                            put(JSONObject().apply {
                                put("desde", pe.desde)
                                pe.ate?.let { put("ate", it) }
                            })
                        }
                    })
                })
            }
            escrever(File(p, ARQUIVO_DOS_PROJETOS), arr.toString())
        }
    }

    private fun escrever(arquivo: File, texto: String) {
        val atomico = AtomicFile(arquivo)
        val saida = atomico.startWrite()
        try {
            saida.write(texto.toByteArray(Charsets.UTF_8))
            atomico.finishWrite(saida)
        } catch (e: Exception) {
            atomico.failWrite(saida)
        }
    }

    private const val ARQUIVO_DOS_REGISTROS = "registros.json"
    private const val ARQUIVO_DOS_PROJETOS = "projetos.json"
    private const val ARQUIVO_DOS_DESTINOS = "destinos-dos-cards.json"
    private const val ARQUIVO_DOS_CARDS_DE_IMAGEM = "cards-dos-pedidos-de-imagem-via-mcp.json"
    private const val ARQUIVO_DOS_CARDS_DE_VIDEO = "cards-dos-pedidos-de-video-via-mcp.json"
}
