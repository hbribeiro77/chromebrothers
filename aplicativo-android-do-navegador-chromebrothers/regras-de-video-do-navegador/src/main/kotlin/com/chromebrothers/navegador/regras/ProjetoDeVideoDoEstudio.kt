package com.chromebrothers.navegador.regras

import java.net.URLDecoder
import java.net.URLEncoder
import kotlin.math.roundToLong

/** Um trecho de um vídeo da biblioteca na linha do tempo do editor de vídeo do Estúdio. */
data class ClipeDoProjetoDeVideo(
    val id: String,
    val uri: String,
    val titulo: String,
    /** Duração do arquivo de origem inteiro. */
    val duracaoDaFonteMs: Long,
    /** Trecho usado do arquivo (início incluso, fim exclusivo), em ms do arquivo. */
    val inicioMs: Long,
    val fimMs: Long,
    val velocidade: Float = 1f,
    val semAudio: Boolean = false,
    /** Tamanho exibido (já com a rotação aplicada); 0 se desconhecido. */
    val largura: Int = 0,
    val altura: Int = 0,
    /** Imagem parada: dura o trecho [inicioMs, fimMs) (sem velocidade nem áudio). */
    val ehImagem: Boolean = false,
) {
    val duracaoDoTrechoMs get() = (fimMs - inicioMs).coerceAtLeast(0L)

    /** Quanto o clipe ocupa no vídeo final (a velocidade encurta ou alonga). */
    val duracaoNaLinhaMs get() = (duracaoDoTrechoMs / velocidade.toDouble()).roundToLong()
}

enum class ProporcaoDoVideoDoEstudio(val rotulo: String, val razao: Float?) {
    ORIGINAL("Original", null),
    PAISAGEM("16:9", 16f / 9f),
    RETRATO("9:16", 9f / 16f),
    QUADRADO("1:1", 1f),
    VERTICAL("4:5", 4f / 5f),
}

data class ProjetoDeVideoDoEstudio(
    val clipes: List<ClipeDoProjetoDeVideo> = emptyList(),
    val proporcao: ProporcaoDoVideoDoEstudio = ProporcaoDoVideoDoEstudio.ORIGINAL,
    /** Faixa de áudio: blocos independentes dos clipes (ver [EdicaoDosAudiosDoProjetoDeVideo]). */
    val audios: List<AudioDoProjetoDeVideo> = emptyList(),
    /** Trilhas de áudio, de cima para baixo (ver [TrilhasDoProjetoDeVideoDoEstudio]). */
    val trilhasDeAudio: List<TrilhaDeAudio> = emptyList(),
    val grupos: List<GrupoDeTrilhas> = emptyList(),
    val trilhaDeVideo: TrilhaDeVideo = TrilhaDeVideo(),
)

object EdicaoDoProjetoDeVideoDoEstudio {
    /** Nenhum clipe fica mais curto que isso (aparar e dividir respeitam). */
    const val DURACAO_MINIMA_MS = 200L

    val VELOCIDADES = listOf(0.25f, 0.5f, 1f, 1.5f, 2f, 3f)

    /** Imagem entra com esta duração e pode ser esticada até o máximo pelas alças. */
    const val DURACAO_PADRAO_DA_IMAGEM_MS = 3_000L
    const val DURACAO_MAXIMA_DA_IMAGEM_MS = 60_000L

    fun clipeDeImagem(id: String, uri: String, titulo: String, largura: Int, altura: Int) = ClipeDoProjetoDeVideo(
        id = id,
        uri = uri,
        titulo = titulo,
        duracaoDaFonteMs = DURACAO_MAXIMA_DA_IMAGEM_MS,
        inicioMs = 0,
        fimMs = DURACAO_PADRAO_DA_IMAGEM_MS,
        largura = largura,
        altura = altura,
        ehImagem = true,
    )

    /**
     * Onde entra um clipe solto em [msGlobal] na linha do tempo: antes do clipe sob o ponto se caiu
     * na metade da esquerda dele, depois se caiu na da direita; além do fim, no fim.
     */
    fun indiceDeInsercao(p: ProjetoDeVideoDoEstudio, msGlobal: Long): Int {
        var inicio = 0L
        p.clipes.forEachIndexed { i, c ->
            val fim = inicio + c.duracaoNaLinhaMs
            if (msGlobal < fim) return if (msGlobal - inicio < c.duracaoNaLinhaMs / 2) i else i + 1
            inicio = fim
        }
        return p.clipes.size
    }

    fun inserir(p: ProjetoDeVideoDoEstudio, clipe: ClipeDoProjetoDeVideo, indice: Int): ProjetoDeVideoDoEstudio =
        p.copy(clipes = p.clipes.toMutableList().apply { add(indice.coerceIn(0, size), clipe) })

    data class Posicao(val indice: Int, val msNaLinhaDoClipe: Long, val msNaFonte: Long)

    fun duracaoTotalMs(p: ProjetoDeVideoDoEstudio): Long = p.clipes.sumOf { it.duracaoNaLinhaMs }

    fun inicioNaLinhaMs(p: ProjetoDeVideoDoEstudio, indice: Int): Long =
        p.clipes.take(indice.coerceIn(0, p.clipes.size)).sumOf { it.duracaoNaLinhaMs }

    /** Clipe sob [msGlobal] (o fim do último conta como dentro dele). */
    fun localizar(p: ProjetoDeVideoDoEstudio, msGlobal: Long): Posicao? {
        if (p.clipes.isEmpty()) return null
        var inicio = 0L
        p.clipes.forEachIndexed { i, c ->
            val fim = inicio + c.duracaoNaLinhaMs
            if (msGlobal < fim || i == p.clipes.lastIndex) {
                val naLinha = (msGlobal - inicio).coerceIn(0L, c.duracaoNaLinhaMs)
                val naFonte = c.inicioMs + (naLinha * c.velocidade.toDouble()).roundToLong()
                return Posicao(i, naLinha, naFonte.coerceIn(c.inicioMs, c.fimMs))
            }
            inicio = fim
        }
        return null
    }

    /** Divide o clipe sob [msGlobal]; null se o corte deixaria um pedaço curto demais. */
    fun dividir(p: ProjetoDeVideoDoEstudio, msGlobal: Long, novoId: String): ProjetoDeVideoDoEstudio? {
        val pos = localizar(p, msGlobal) ?: return null
        val c = p.clipes[pos.indice]
        if (pos.msNaFonte - c.inicioMs < DURACAO_MINIMA_MS || c.fimMs - pos.msNaFonte < DURACAO_MINIMA_MS) return null
        val primeiro = c.copy(fimMs = pos.msNaFonte)
        val segundo = c.copy(id = novoId, inicioMs = pos.msNaFonte)
        return p.copy(clipes = p.clipes.toMutableList().apply { this[pos.indice] = primeiro; add(pos.indice + 1, segundo) })
    }

    /** Novo início/fim (ms do arquivo) com limites: dentro do arquivo e com a duração mínima. */
    fun aparar(p: ProjetoDeVideoDoEstudio, indice: Int, inicioMs: Long? = null, fimMs: Long? = null): ProjetoDeVideoDoEstudio {
        val c = p.clipes.getOrNull(indice) ?: return p
        var inicio = inicioMs ?: c.inicioMs
        var fim = fimMs ?: c.fimMs
        if (inicioMs != null) inicio = inicio.coerceIn(0L, (fim - DURACAO_MINIMA_MS).coerceAtLeast(0L))
        if (fimMs != null) fim = fim.coerceIn((inicio + DURACAO_MINIMA_MS).coerceAtMost(c.duracaoDaFonteMs), c.duracaoDaFonteMs)
        return trocar(p, indice, c.copy(inicioMs = inicio, fimMs = fim))
    }

    fun adicionar(p: ProjetoDeVideoDoEstudio, clipe: ClipeDoProjetoDeVideo, depoisDe: Int? = null): ProjetoDeVideoDoEstudio {
        val lugar = if (depoisDe == null) p.clipes.size else (depoisDe + 1).coerceIn(0, p.clipes.size)
        return p.copy(clipes = p.clipes.toMutableList().apply { add(lugar, clipe) })
    }

    fun remover(p: ProjetoDeVideoDoEstudio, indice: Int): ProjetoDeVideoDoEstudio =
        if (indice !in p.clipes.indices) p else p.copy(clipes = p.clipes.toMutableList().apply { removeAt(indice) })

    fun duplicar(p: ProjetoDeVideoDoEstudio, indice: Int, novoId: String): ProjetoDeVideoDoEstudio {
        val c = p.clipes.getOrNull(indice) ?: return p
        return p.copy(clipes = p.clipes.toMutableList().apply { add(indice + 1, c.copy(id = novoId)) })
    }

    fun mover(p: ProjetoDeVideoDoEstudio, de: Int, para: Int): ProjetoDeVideoDoEstudio {
        if (de !in p.clipes.indices || para !in p.clipes.indices || de == para) return p
        return p.copy(clipes = p.clipes.toMutableList().apply { add(para, removeAt(de)) })
    }

    fun definirVelocidade(p: ProjetoDeVideoDoEstudio, indice: Int, velocidade: Float): ProjetoDeVideoDoEstudio {
        val c = p.clipes.getOrNull(indice)?.takeIf { !it.ehImagem } ?: return p
        return trocar(p, indice, c.copy(velocidade = velocidade.coerceIn(VELOCIDADES.first(), VELOCIDADES.last())))
    }

    fun alternarAudio(p: ProjetoDeVideoDoEstudio, indice: Int): ProjetoDeVideoDoEstudio {
        val c = p.clipes.getOrNull(indice)?.takeIf { !it.ehImagem } ?: return p
        return trocar(p, indice, c.copy(semAudio = !c.semAudio))
    }

    /** Razão largura/altura do vídeo final (null: sem como saber ainda). */
    fun razaoDeSaida(p: ProjetoDeVideoDoEstudio): Float? {
        p.proporcao.razao?.let { return it }
        val primeiro = p.clipes.firstOrNull { it.largura > 0 && it.altura > 0 } ?: return null
        return primeiro.largura.toFloat() / primeiro.altura
    }

    private fun trocar(p: ProjetoDeVideoDoEstudio, indice: Int, c: ClipeDoProjetoDeVideo) =
        p.copy(clipes = p.clipes.toMutableList().apply { this[indice] = c })

    // ---- Gravação em texto (uma linha por clipe; campos codificados, separados por tab) ----

    private const val VERSAO = "projeto-de-video-do-estudio 1"

    fun serializar(p: ProjetoDeVideoDoEstudio): String = buildString {
        appendLine(VERSAO)
        appendLine("proporcao\t${p.proporcao.name}")
        p.clipes.forEach { c ->
            appendLine(
                listOf(
                    "clipe", c.id, c.uri, c.titulo, c.duracaoDaFonteMs, c.inicioMs, c.fimMs,
                    c.velocidade, c.semAudio, c.largura, c.altura, c.ehImagem,
                ).joinToString("\t") { cod(it.toString()) },
            )
        }
        p.audios.forEach { a ->
            appendLine(
                listOf(
                    "audio", a.id, a.uri, a.titulo, a.duracaoDaFonteMs, a.inicioMs, a.fimMs,
                    a.posicaoMs, a.velocidade, a.volume, a.idDoClipe, a.trilha, a.clipeVinculado,
                ).joinToString("\t") { cod(it.toString()) },
            )
        }
        p.trilhasDeAudio.forEach { t ->
            appendLine(listOf("trilha", t.id, t.nome, t.mudo, t.volume, t.grupo).joinToString("\t") { cod(it.toString()) })
        }
        p.grupos.forEach { g ->
            appendLine(listOf("grupo", g.id, g.nome, g.mudo, g.volume, g.expandido).joinToString("\t") { cod(it.toString()) })
        }
        if (p.trilhaDeVideo != TrilhaDeVideo()) {
            val v = p.trilhaDeVideo
            appendLine(listOf("video", v.visivel, v.mudo, v.volume).joinToString("\t") { cod(it.toString()) })
        }
    }

    fun desserializar(texto: String): ProjetoDeVideoDoEstudio? {
        val linhas = texto.lines().filter { it.isNotBlank() }
        if (linhas.firstOrNull() != VERSAO) return null
        var proporcao = ProporcaoDoVideoDoEstudio.ORIGINAL
        val clipes = mutableListOf<ClipeDoProjetoDeVideo>()
        val audios = mutableListOf<AudioDoProjetoDeVideo>()
        val trilhas = mutableListOf<TrilhaDeAudio>()
        val grupos = mutableListOf<GrupoDeTrilhas>()
        var video = TrilhaDeVideo()
        // Projeto de antes das trilhas: o campo 11 era um número de faixa.
        val dicasAntigas = mutableListOf<Int>()
        linhas.drop(1).forEach { linha ->
            val campos = linha.split('\t').map { dec(it) }
            when (campos.firstOrNull()) {
                "proporcao" -> proporcao = ProporcaoDoVideoDoEstudio.entries.find { it.name == campos.getOrNull(1) } ?: proporcao
                "clipe" -> {
                    if (campos.size < 11) return@forEach
                    val clipe = runCatching {
                        ClipeDoProjetoDeVideo(
                            id = campos[1],
                            uri = campos[2],
                            titulo = campos[3],
                            duracaoDaFonteMs = campos[4].toLong(),
                            inicioMs = campos[5].toLong(),
                            fimMs = campos[6].toLong(),
                            velocidade = campos[7].toFloat(),
                            semAudio = campos[8].toBoolean(),
                            largura = campos[9].toInt(),
                            altura = campos[10].toInt(),
                            // Projetos antigos (sem o campo) só tinham vídeo.
                            ehImagem = campos.getOrNull(11)?.toBoolean() ?: false,
                        )
                    }.getOrNull()
                    if (clipe != null) clipes += clipe
                }
                "audio" -> {
                    if (campos.size < 11) return@forEach
                    runCatching {
                        AudioDoProjetoDeVideo(
                            id = campos[1],
                            uri = campos[2],
                            titulo = campos[3],
                            duracaoDaFonteMs = campos[4].toLong(),
                            inicioMs = campos[5].toLong(),
                            fimMs = campos[6].toLong(),
                            posicaoMs = campos[7].toLong(),
                            velocidade = campos[8].toFloat(),
                            volume = campos[9].toFloat(),
                            idDoClipe = campos[10],
                            trilha = campos.getOrNull(11)?.takeIf { it.toIntOrNull() == null }.orEmpty(),
                            // Projeto de antes do vínculo: o áudio separado de um clipe fica vinculado a ele.
                            clipeVinculado = campos.getOrNull(12) ?: campos[10],
                        )
                    }.getOrNull()?.let {
                        audios += it
                        dicasAntigas += campos.getOrNull(11)?.toIntOrNull() ?: -1
                    }
                }
                "trilha" -> runCatching {
                    trilhas += TrilhaDeAudio(campos[1], campos[2], campos[3].toBoolean(), campos[4].toFloat(), campos.getOrNull(5).orEmpty())
                }
                "grupo" -> runCatching {
                    grupos += GrupoDeTrilhas(campos[1], campos[2], campos[3].toBoolean(), campos[4].toFloat(), campos[5].toBoolean())
                }
                "video" -> runCatching { video = TrilhaDeVideo(campos[1].toBoolean(), campos[2].toBoolean(), campos[3].toFloat()) }
            }
        }
        val p = ProjetoDeVideoDoEstudio(clipes, proporcao, audios, trilhas, grupos, video)
        val antigo = trilhas.isEmpty() && audios.isNotEmpty() && audios.all { it.trilha.isEmpty() } &&
            linhas.any { it.startsWith("audio\t") && it.split('\t').getOrNull(11)?.toIntOrNull() != null }
        return if (antigo) TrilhasDoProjetoDeVideoDoEstudio.migrarDasFaixasAntigas(p, dicasAntigas) else p
    }

    private fun cod(s: String) = URLEncoder.encode(s, "UTF-8")
    private fun dec(s: String) = URLDecoder.decode(s, "UTF-8")
}
