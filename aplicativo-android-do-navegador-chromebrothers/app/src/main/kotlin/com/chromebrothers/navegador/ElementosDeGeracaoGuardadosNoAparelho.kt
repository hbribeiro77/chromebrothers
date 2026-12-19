package com.chromebrothers.navegador

import com.chromebrothers.navegador.regras.ElementosDeGeracaoNoPrompt
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Personagens, cenários, objetos e estilos dos geradores: `files/elementos-de-geracao/elementos.json`
 * e as mídias (imagens e vídeos) em `files/elementos-de-geracao/imagens/`.
 */
class ElementosDeGeracaoGuardadosNoAparelho(filesDir: File) {
    /** Uma mídia do elemento. Vídeo: [arquivo] é o vídeo e [quadro] um JPEG dele (capa e referência para quem não aceita vídeo). */
    data class Imagem(
        val arquivo: String,
        val nome: String,
        val mime: String,
        val quadro: String = "",
        val duracaoMs: Long = 0L,
    ) {
        val ehVideo: Boolean get() = mime.startsWith("video/")
    }

    /** Mídia para gravar: imagem ([bytes]) ou vídeo ([video], com [bytes] = um quadro em JPEG). */
    class MidiaParaSalvar(
        val bytes: ByteArray,
        val nome: String,
        val mime: String,
        val video: File? = null,
        val duracaoMs: Long = 0L,
    )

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

    /** A imagem que representa a mídia: ela mesma, ou o quadro do vídeo. */
    fun arquivoDoQuadro(imagem: Imagem): File =
        if (imagem.ehVideo && imagem.quadro.isNotBlank()) File(pastaDasImagens, imagem.quadro) else arquivoDa(imagem)

    /**
     * Cria ([id] null) ou substitui um elemento. As imagens antigas que não estão em [imagens] são apagadas.
     * Devolve o elemento ou a mensagem de erro (nome vazio/repetido).
     */
    fun salvar(
        id: String?,
        tipo: String,
        nome: String,
        descricao: String,
        imagens: List<MidiaParaSalvar>,
    ): Result<Elemento> = synchronized(trava) {
        val todos = ler()
        val anterior = id?.let { i -> todos.firstOrNull { it.id == i } }
        val outros = todos.filter { it.id != anterior?.id }
        ElementosDeGeracaoNoPrompt.erroDoNome(nome, outros.map { it.token })?.let { return Result.failure(IllegalArgumentException(it)) }
        val novoId = anterior?.id ?: "el-${System.currentTimeMillis().toString(36)}-${(1000..9999).random()}"
        pastaDasImagens.mkdirs()
        val soImagens = imagens.filter { it.video == null }.take(ElementosDeGeracaoNoPrompt.LIMITE_DE_IMAGENS).toSet()
        val soVideos = imagens.filter { it.video?.isFile == true }.take(ElementosDeGeracaoNoPrompt.LIMITE_DE_VIDEOS).toSet()
        val gravadas = imagens.filter { it in soImagens || it in soVideos }.mapIndexed { n, m ->
            val base = "$novoId-${System.nanoTime().toString(36)}-$n"
            val video = m.video
            if (video != null) {
                val ext = video.extension.lowercase().takeIf { it in setOf("mp4", "mov", "webm", "m4v") } ?: "mp4"
                video.copyTo(File(pastaDasImagens, "$base.$ext"), overwrite = true)
                File(pastaDasImagens, "$base-quadro.jpg").writeBytes(m.bytes)
                Imagem("$base.$ext", m.nome, m.mime.takeIf { it.startsWith("video/") } ?: "video/mp4", "$base-quadro.jpg", m.duracaoMs)
            } else {
                val ext = when {
                    m.mime.contains("png") -> "png"
                    m.mime.contains("webp") -> "webp"
                    else -> "jpg"
                }
                File(pastaDasImagens, "$base.$ext").writeBytes(m.bytes)
                Imagem("$base.$ext", m.nome, m.mime.ifBlank { "image/jpeg" })
            }
        }
        anterior?.imagens?.forEach { apagar(it) }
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
        alvo.imagens.forEach { apagar(it) }
        gravar(todos - alvo)
        true
    }

    private fun apagar(im: Imagem) {
        runCatching { arquivoDa(im).delete() }
        if (im.quadro.isNotBlank()) runCatching { File(pastaDasImagens, im.quadro).delete() }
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
                    Imagem(
                        im.optString("arquivo"), im.optString("nome"), im.optString("mime", "image/jpeg"),
                        im.optString("quadro"), im.optLong("duracaoMs"),
                    )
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
            e.imagens.forEach {
                val o = JSONObject().put("arquivo", it.arquivo).put("nome", it.nome).put("mime", it.mime)
                if (it.ehVideo) o.put("quadro", it.quadro).put("duracaoMs", it.duracaoMs)
                imgs.put(o)
            }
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
