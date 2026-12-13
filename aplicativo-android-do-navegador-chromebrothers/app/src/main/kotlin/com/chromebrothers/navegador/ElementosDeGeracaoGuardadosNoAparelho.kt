package com.chromebrothers.navegador

import com.chromebrothers.navegador.regras.ElementosDeGeracaoNoPrompt
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Personagens, cenários, objetos e estilos dos geradores: `files/elementos-de-geracao/elementos.json`
 * e as imagens em `files/elementos-de-geracao/imagens/`.
 */
class ElementosDeGeracaoGuardadosNoAparelho(filesDir: File) {
    data class Imagem(val arquivo: String, val nome: String, val mime: String)

    data class Elemento(
        val id: String,
        val tipo: String,
        val nome: String,
        val descricao: String,
        val imagens: List<Imagem>,
        val criadoEm: Long,
    ) {
        val token: String get() = ElementosDeGeracaoNoPrompt.token(nome)
    }

    private val pasta = File(filesDir, "elementos-de-geracao")
    private val pastaDasImagens = File(pasta, "imagens")
    private val arquivo = File(pasta, "elementos.json")
    private val trava = Any()

    fun listar(): List<Elemento> = synchronized(trava) { ler() }

    fun obter(id: String): Elemento? = listar().firstOrNull { it.id == id }

    fun arquivoDa(imagem: Imagem): File = File(pastaDasImagens, imagem.arquivo)

    /**
     * Cria ([id] null) ou substitui um elemento. As imagens antigas que não estão em [imagens] são apagadas.
     * Devolve o elemento ou a mensagem de erro (nome vazio/repetido).
     */
    fun salvar(
        id: String?,
        tipo: String,
        nome: String,
        descricao: String,
        imagens: List<Triple<ByteArray, String, String>>,
    ): Result<Elemento> = synchronized(trava) {
        val todos = ler()
        val anterior = id?.let { i -> todos.firstOrNull { it.id == i } }
        val outros = todos.filter { it.id != anterior?.id }
        ElementosDeGeracaoNoPrompt.erroDoNome(nome, outros.map { it.token })?.let { return Result.failure(IllegalArgumentException(it)) }
        val novoId = anterior?.id ?: "el-${System.currentTimeMillis().toString(36)}-${(1000..9999).random()}"
        pastaDasImagens.mkdirs()
        val gravadas = imagens.take(ElementosDeGeracaoNoPrompt.LIMITE_DE_IMAGENS).mapIndexed { n, (bytes, nomeDaImagem, mime) ->
            val ext = when {
                mime.contains("png") -> "png"
                mime.contains("webp") -> "webp"
                else -> "jpg"
            }
            val nomeDoArquivo = "$novoId-${System.nanoTime().toString(36)}-$n.$ext"
            File(pastaDasImagens, nomeDoArquivo).writeBytes(bytes)
            Imagem(nomeDoArquivo, nomeDaImagem, mime.ifBlank { "image/jpeg" })
        }
        anterior?.imagens?.forEach { runCatching { arquivoDa(it).delete() } }
        val elemento = Elemento(
            id = novoId,
            tipo = ElementosDeGeracaoNoPrompt.tipoValido(tipo),
            nome = nome.trim(),
            descricao = descricao.trim(),
            imagens = gravadas,
            criadoEm = anterior?.criadoEm ?: System.currentTimeMillis(),
        )
        gravar(outros + elemento)
        Result.success(elemento)
    }

    fun excluir(id: String): Boolean = synchronized(trava) {
        val todos = ler()
        val alvo = todos.firstOrNull { it.id == id } ?: return false
        alvo.imagens.forEach { runCatching { arquivoDa(it).delete() } }
        gravar(todos - alvo)
        true
    }

    private fun ler(): List<Elemento> {
        if (!arquivo.isFile) return emptyList()
        val lista = runCatching { JSONObject(arquivo.readText()).optJSONArray("elementos") }.getOrNull() ?: return emptyList()
        return (0 until lista.length()).mapNotNull { i ->
            val o = lista.optJSONObject(i) ?: return@mapNotNull null
            val imgs = o.optJSONArray("imagens") ?: JSONArray()
            Elemento(
                id = o.optString("id").ifBlank { return@mapNotNull null },
                tipo = o.optString("tipo"),
                nome = o.optString("nome"),
                descricao = o.optString("descricao"),
                imagens = (0 until imgs.length()).mapNotNull { j ->
                    val im = imgs.optJSONObject(j) ?: return@mapNotNull null
                    Imagem(im.optString("arquivo"), im.optString("nome"), im.optString("mime", "image/jpeg"))
                }.filter { it.arquivo.isNotBlank() },
                criadoEm = o.optLong("criadoEm"),
            )
        }.sortedBy { it.nome.lowercase() }
    }

    private fun gravar(elementos: List<Elemento>) {
        pasta.mkdirs()
        val lista = JSONArray()
        elementos.forEach { e ->
            val imgs = JSONArray()
            e.imagens.forEach { imgs.put(JSONObject().put("arquivo", it.arquivo).put("nome", it.nome).put("mime", it.mime)) }
            lista.put(
                JSONObject().put("id", e.id).put("tipo", e.tipo).put("nome", e.nome)
                    .put("descricao", e.descricao).put("imagens", imgs).put("criadoEm", e.criadoEm),
            )
        }
        val temporario = File(pasta, "elementos.json.tmp")
        temporario.writeText(JSONObject().put("elementos", lista).toString())
        if (!temporario.renameTo(arquivo)) {
            arquivo.writeText(temporario.readText())
            temporario.delete()
        }
    }
}
