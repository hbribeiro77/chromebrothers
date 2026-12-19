package com.chromebrothers.navegador.regras

import java.net.URLDecoder
import java.net.URLEncoder
import kotlin.math.roundToLong

/** Um trecho de um vídeo (ou imagem) da biblioteca numa trilha de vídeo do editor do Estúdio. */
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
    /** Onde começa na linha do tempo (ms do vídeo final). */
    val posicaoMs: Long = 0,
    /** [TrilhaDeVideo.id]; "" = a de baixo (ver [TrilhasDeVideoDoEstudio.organizar]). */
    val trilha: String = "",
) {

    val duracaoDoTrechoMs get() = (fimMs - inicioMs).coerceAtLeast(0L)

    /** Quanto o clipe ocupa no vídeo final (a velocidade encurta ou alonga). */
    val duracaoNaLinhaMs get() = (duracaoDoTrechoMs / velocidade.toDouble()).roundToLong()
    val fimNaLinhaMs get() = posicaoMs + duracaoNaLinhaMs
}

enum class ProporcaoDoVideoDoEstudio(val rotulo: String, val razao: Float?) {
    ORIGINAL("Original", null),
    PAISAGEM("16:9", 16f / 9f),
    RETRATO("9:16", 9f / 16f),
    QUADRADO("1:1", 1f),
    VERTICAL("4:5", 4f / 5f),
}

data class ProjetoDeVideoDoEstudio(
    /** Todos os clipes de vídeo, de todas as trilhas (a ordem da lista não importa). */
    val clipes: List<ClipeDoProjetoDeVideo> = emptyList(),
    val proporcao: ProporcaoDoVideoDoEstudio = ProporcaoDoVideoDoEstudio.ORIGINAL,
    /** Faixa de áudio: blocos independentes dos clipes (ver [EdicaoDosAudiosDoProjetoDeVideo]). */
    val audios: List<AudioDoProjetoDeVideo> = emptyList(),
    /** Trilhas de áudio, de cima para baixo (ver [TrilhasDoProjetoDeVideoDoEstudio]). */
    val trilhasDeAudio: List<TrilhaDeAudio> = emptyList(),
    val grupos: List<GrupoDeTrilhas> = emptyList(),
    /** Trilhas de vídeo, de cima para baixo: a de cima cobre as de baixo (ver [TrilhasDeVideoDoEstudio]). */
    val trilhasDeVideo: List<TrilhaDeVideo> = emptyList(),
    /** Trilha de planos (o roteiro): fica acima das de vídeo, ver [EdicaoDosPlanosDoProjetoDeVideo]. */
    val planos: List<PlanoDoProjetoDeVideo> = emptyList(),
    /** A trilha de planos aparece na prévia (cartão onde ainda não há vídeo)? */
    val planosVisiveis: Boolean = true,
    /** Roteiro do gerador de história (null: nunca usado neste projeto). */
    val roteiro: RoteiroDoProjetoDeVideo? = null,
    /** Idioma do filme ("pt" ou "en"): falas, narração e tudo o que o app escreve no prompt dos geradores. */
    val idioma: String = "pt",
    /** Pedir aos geradores de vídeo que não ponham música de fundo (só som ambiente, efeitos e falas). */
    val semMusica: Boolean = true,
    /** Quanto o gerador de vídeo usado faz numa geração (limite das sequências de planos). */
    val duracaoMaximaS: Int = 15,
)

/**
 * Edição dos clipes de vídeo. Todas as trilhas são iguais e livres: cada clipe fica onde foi posto, com
 * vão (preto) se sobrar espaço. Numa mesma trilha um clipe nunca passa por cima de outro: quem não cabe
 * empurra os seguintes. Com o ímã ([ima]) ligado, excluir, encurtar ou mudar a velocidade também puxa
 * os seguintes da trilha (os clipes ficam grudados, sem abrir vão).
 */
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

    data class Posicao(val indice: Int, val msNaLinhaDoClipe: Long, val msNaFonte: Long)

    /**
     * O vídeo final vai até o fim do clipe que acaba por último, em qualquer trilha (ou do último plano,
     * se algum passa do fim: na prévia ele aparece como cartão; a exportação não leva planos).
     */
    fun duracaoTotalMs(p: ProjetoDeVideoDoEstudio): Long =
        maxOf(p.clipes.maxOfOrNull { it.fimNaLinhaMs } ?: 0L, p.planos.maxOfOrNull { it.fimMs } ?: 0L)

    /** Onde o clipe [indice] começa na linha do tempo. */
    fun inicioNaLinhaMs(p: ProjetoDeVideoDoEstudio, indice: Int): Long = p.clipes.getOrNull(indice)?.posicaoMs ?: 0L

    /** Clipes da trilha [trilha] (índices em p.clipes), na ordem do tempo. */
    fun naTrilha(p: ProjetoDeVideoDoEstudio, trilha: String): List<Int> =
        p.clipes.indices.filter { p.clipes[it].trilha == trilha }.sortedBy { p.clipes[it].posicaoMs }

    /**
     * O clipe que aparece em [msGlobal]: o da trilha visível mais alta que tem clipe ali (o fim do último
     * clipe do vídeo conta como dentro dele). Sem trilha visível com clipe ali: o de qualquer trilha.
     */
    fun localizar(p: ProjetoDeVideoDoEstudio, msGlobal: Long): Posicao? {
        if (p.clipes.isEmpty()) return null
        val total = duracaoTotalMs(p)
        val ordem = p.trilhasDeVideo.map { it.id }
        val visiveis = p.trilhasDeVideo.filter { it.visivel }.map { it.id }.toSet()
        val sob = p.clipes.indices.filter { i ->
            val c = p.clipes[i]
            msGlobal >= c.posicaoMs && (msGlobal < c.fimNaLinhaMs || (msGlobal == total && c.fimNaLinhaMs == total))
        }.sortedBy { ordem.indexOf(p.clipes[it].trilha).let { k -> if (k < 0) Int.MAX_VALUE else k } }
        val i = sob.firstOrNull { p.clipes[it].trilha in visiveis } ?: sob.firstOrNull() ?: return null
        val c = p.clipes[i]
        val naLinha = (msGlobal - c.posicaoMs).coerceIn(0L, c.duracaoNaLinhaMs)
        val naFonte = c.inicioMs + (naLinha * c.velocidade.toDouble()).roundToLong()
        return Posicao(i, naLinha, naFonte.coerceIn(c.inicioMs, c.fimMs))
    }

    /** Onde um clipe solto em [msGlobal] na [trilha] entra: no meio de um clipe, antes ou depois dele. */
    fun posicaoParaSoltar(p: ProjetoDeVideoDoEstudio, trilha: String, msGlobal: Long): Long {
        val ms = msGlobal.coerceAtLeast(0L)
        val c = p.clipes.firstOrNull { it.trilha == trilha && ms >= it.posicaoMs && ms < it.fimNaLinhaMs } ?: return ms
        return if (ms - c.posicaoMs < c.duracaoNaLinhaMs / 2) c.posicaoMs else c.fimNaLinhaMs
    }

    /** Fim do último clipe da [trilha] (0 se vazia). */
    fun fimDaTrilha(p: ProjetoDeVideoDoEstudio, trilha: String): Long =
        p.clipes.filter { it.trilha == trilha }.maxOfOrNull { it.fimNaLinhaMs } ?: 0L

    /** Põe [clipe] na [trilha] a partir de [posicaoMs]; os que estiverem no caminho andam para a frente. */
    fun inserir(p: ProjetoDeVideoDoEstudio, clipe: ClipeDoProjetoDeVideo, trilha: String, posicaoMs: Long): ProjetoDeVideoDoEstudio {
        val novo = clipe.copy(trilha = trilha, posicaoMs = posicaoMs.coerceAtLeast(0L))
        return assentar(p.copy(clipes = p.clipes + novo), trilha, primeiro = novo.id)
    }

    /**
     * Desfaz sobreposições na [trilha]: em ordem de tempo, quem começa antes do fim do anterior anda para
     * a frente. [primeiro]: em empate de começo, ele fica antes (o recém-posto tem a vez).
     */
    fun assentar(p: ProjetoDeVideoDoEstudio, trilha: String, primeiro: String? = null): ProjetoDeVideoDoEstudio {
        val ordem = p.clipes.indices.filter { p.clipes[it].trilha == trilha }
            .sortedWith(compareBy({ p.clipes[it].posicaoMs }, { if (p.clipes[it].id == primeiro) 0 else 1 }))
        if (ordem.size < 2) return p
        val lista = p.clipes.toMutableList()
        var fim = Long.MIN_VALUE
        var mudou = false
        ordem.forEach { i ->
            val c = lista[i]
            if (c.posicaoMs < fim) {
                lista[i] = c.copy(posicaoMs = fim)
                mudou = true
            }
            fim = lista[i].fimNaLinhaMs
        }
        return if (mudou) p.copy(clipes = lista) else p
    }

    /** Os clipes da [trilha] que começam em [desdeMs] ou depois (menos [sem]) andam [deltaMs]. */
    private fun puxar(p: ProjetoDeVideoDoEstudio, trilha: String, desdeMs: Long, deltaMs: Long, sem: String): ProjetoDeVideoDoEstudio {
        if (deltaMs == 0L) return p
        return p.copy(clipes = p.clipes.map {
            if (it.trilha == trilha && it.id != sem && it.posicaoMs >= desdeMs) it.copy(posicaoMs = (it.posicaoMs + deltaMs).coerceAtLeast(0L)) else it
        })
    }

    /**
     * O clipe [indice] mudou de tamanho (de [antes] para o atual): com [ima], os seguintes da trilha andam
     * junto com o fim dele; sem, só saem da frente se ele cresceu.
     */
    private fun acompanharTamanho(p: ProjetoDeVideoDoEstudio, antes: ClipeDoProjetoDeVideo, indice: Int, ima: Boolean): ProjetoDeVideoDoEstudio {
        val c = p.clipes[indice]
        val r = if (ima) puxar(p, c.trilha, antes.fimNaLinhaMs, c.fimNaLinhaMs - antes.fimNaLinhaMs, c.id) else p
        return assentar(r, c.trilha, primeiro = c.id)
    }

    /** Divide o clipe [indice] (ou o que aparece em [msGlobal]) em [msGlobal]; null se cair fora ou ficar curto. */
    fun dividir(p: ProjetoDeVideoDoEstudio, msGlobal: Long, novoId: String, indice: Int? = null): ProjetoDeVideoDoEstudio? {
        val i = indice ?: localizar(p, msGlobal)?.indice ?: return null
        val c = p.clipes.getOrNull(i) ?: return null
        if (msGlobal <= c.posicaoMs || msGlobal >= c.fimNaLinhaMs) return null
        val naFonte = c.inicioMs + ((msGlobal - c.posicaoMs) * c.velocidade.toDouble()).roundToLong()
        if (naFonte - c.inicioMs < DURACAO_MINIMA_MS || c.fimMs - naFonte < DURACAO_MINIMA_MS) return null
        val primeiro = c.copy(fimMs = naFonte)
        val segundo = c.copy(id = novoId, inicioMs = naFonte, posicaoMs = primeiro.fimNaLinhaMs)
        return p.copy(clipes = p.clipes.toMutableList().apply { this[i] = primeiro; add(i + 1, segundo) })
    }

    /**
     * Novo início/fim (ms do arquivo), dentro do arquivo e com a duração mínima. A borda da esquerda anda
     * junto com o dedo (o fim fica parado) e não entra no clipe de antes; se o dedo passar dele, o clipe
     * cresce para a direita. Com [ima], ao encolher pela esquerda o vão aberto se fecha: o clipe e os
     * seguintes da trilha andam para trás; [arrastando]: ainda no meio do gesto, o vão fica à mostra para a
     * borda acompanhar o dedo (fecha quando soltar). Pela direita, com ímã os seguintes acompanham o fim.
     */
    fun aparar(
        p: ProjetoDeVideoDoEstudio,
        indice: Int,
        inicioMs: Long? = null,
        fimMs: Long? = null,
        ima: Boolean = true,
        arrastando: Boolean = false,
    ): ProjetoDeVideoDoEstudio {
        val c = p.clipes.getOrNull(indice) ?: return p
        val v = c.velocidade.toDouble()
        val maximo = if (c.ehImagem) DURACAO_MAXIMA_DA_IMAGEM_MS else c.duracaoDaFonteMs
        var inicio = c.inicioMs
        var fim = c.fimMs
        var posicao = c.posicaoMs
        if (inicioMs != null) {
            // Não passa do começo da linha do tempo nem do fim do clipe de antes na trilha.
            val antes = p.clipes.filter { it.trilha == c.trilha && it.id != c.id && it.fimNaLinhaMs <= c.posicaoMs }.maxOfOrNull { it.fimNaLinhaMs } ?: 0L
            val menor = if (ima) 0L else maxOf(0L, c.inicioMs - ((c.posicaoMs - antes) * v).roundToLong())
            inicio = inicioMs.coerceIn(menor, (fim - DURACAO_MINIMA_MS).coerceAtLeast(menor))
            val alvo = c.posicaoMs + ((inicio - c.inicioMs) / v).roundToLong()
            posicao = when {
                inicio > c.inicioMs && ima && !arrastando -> c.posicaoMs
                else -> alvo.coerceAtLeast(antes)
            }
        }
        if (fimMs != null) fim = fimMs.coerceIn((inicio + DURACAO_MINIMA_MS).coerceAtMost(maximo), maximo)
        val r = trocar(p, indice, c.copy(inicioMs = inicio, fimMs = fim, posicaoMs = posicao))
        // Durante o gesto, encolher pela esquerda não puxa ninguém (o fim fica parado).
        return acompanharTamanho(r, c, indice, ima)
    }

    fun remover(p: ProjetoDeVideoDoEstudio, indice: Int, ima: Boolean = true): ProjetoDeVideoDoEstudio {
        val c = p.clipes.getOrNull(indice) ?: return p
        val sem = p.copy(clipes = p.clipes.toMutableList().apply { removeAt(indice) })
        return if (ima) puxar(sem, c.trilha, c.fimNaLinhaMs, -c.duracaoNaLinhaMs, c.id) else sem
    }

    /** A cópia entra logo depois do original, na mesma trilha (os seguintes saem da frente). */
    fun duplicar(p: ProjetoDeVideoDoEstudio, indice: Int, novoId: String): ProjetoDeVideoDoEstudio {
        val c = p.clipes.getOrNull(indice) ?: return p
        val copia = c.copy(id = novoId, posicaoMs = c.fimNaLinhaMs)
        val lista = p.clipes.toMutableList().apply { add(indice + 1, copia) }
        return assentar(p.copy(clipes = lista), c.trilha, primeiro = novoId)
    }

    /**
     * Troca o clipe [indice] de lugar com o vizinho da trilha ([direcao] -1: o de antes; +1: o de depois),
     * mantendo o vão entre eles. null: não há vizinho.
     */
    fun trocarComVizinho(p: ProjetoDeVideoDoEstudio, indice: Int, direcao: Int): ProjetoDeVideoDoEstudio? {
        val c = p.clipes.getOrNull(indice) ?: return null
        val trilha = naTrilha(p, c.trilha)
        val k = trilha.indexOf(indice)
        val j = trilha.getOrNull(k + direcao) ?: return null
        val (a, b) = if (direcao < 0) j to indice else indice to j
        val ca = p.clipes[a]
        val cb = p.clipes[b]
        val vao = cb.posicaoMs - ca.fimNaLinhaMs
        val lista = p.clipes.toMutableList()
        lista[b] = cb.copy(posicaoMs = ca.posicaoMs)
        lista[a] = ca.copy(posicaoMs = ca.posicaoMs + cb.duracaoNaLinhaMs + vao)
        return p.copy(clipes = lista)
    }

    fun definirVelocidade(p: ProjetoDeVideoDoEstudio, indice: Int, velocidade: Float, ima: Boolean = true): ProjetoDeVideoDoEstudio {
        val c = p.clipes.getOrNull(indice)?.takeIf { !it.ehImagem } ?: return p
        val r = trocar(p, indice, c.copy(velocidade = velocidade.coerceIn(VELOCIDADES.first(), VELOCIDADES.last())))
        return acompanharTamanho(r, c, indice, ima)
    }

    fun alternarAudio(p: ProjetoDeVideoDoEstudio, indice: Int): ProjetoDeVideoDoEstudio {
        val c = p.clipes.getOrNull(indice)?.takeIf { !it.ehImagem } ?: return p
        return trocar(p, indice, c.copy(semAudio = !c.semAudio))
    }

    /**
     * Leva o clipe [indice] para [posicaoMs] na trilha [trilha] (null: uma nova no topo). Se lá já houver
     * clipe nesse trecho, ele vai para uma trilha nova logo acima dela.
     */
    fun moverClipe(p: ProjetoDeVideoDoEstudio, indice: Int, posicaoMs: Long, trilha: String?): ProjetoDeVideoDoEstudio {
        val c = p.clipes.getOrNull(indice) ?: return p
        val movido = c.copy(posicaoMs = posicaoMs.coerceAtLeast(0L))
        val (base, alvo) = TrilhasDeVideoDoEstudio.lugarPara(p, trilha, movido, semOId = c.id)
        return trocar(base, indice, movido.copy(trilha = alvo))
    }

    /** Quadros por segundo quando não se sabe (vão preto, imagem parada, arquivo sem a informação). */
    const val QPS_PADRAO = 30f

    /**
     * Instante (ms na linha) do quadro vizinho ao que aparece em [msGlobal]: [direcao] +1 o seguinte,
     * -1 o anterior. Os quadros são os do arquivo do clipe que aparece ali ([qps] dele); o instante é o
     * começo do quadro arredondado para cima, para o seek cair nele e não no de antes.
     */
    fun quadroVizinho(p: ProjetoDeVideoDoEstudio, msGlobal: Long, direcao: Int, qps: (ClipeDoProjetoDeVideo) -> Float?): Long {
        val total = duracaoTotalMs(p)
        val pos = localizar(p, msGlobal)
        val c = pos?.let { p.clipes[it.indice] }?.takeIf { !it.ehImagem }
        val q = c?.let { qps(it) }?.takeIf { it > 0f } ?: QPS_PADRAO
        val v = (c?.velocidade ?: 1f).toDouble()
        val passo = { kotlin.math.ceil(1000.0 / q / v).toLong() }
        if (c == null || pos == null) return (msGlobal + direcao * passo()).coerceIn(0L, total)
        val quadro = kotlin.math.floor(pos.msNaFonte * q / 1000.0 + 1e-6).toLong() + direcao
        val naFonte = kotlin.math.ceil(quadro * 1000.0 / q).toLong()
        if (naFonte < c.inicioMs || naFonte >= c.fimMs) return (msGlobal + direcao * passo()).coerceIn(0L, total)
        val alvo = c.posicaoMs + kotlin.math.ceil((naFonte - c.inicioMs) / v).toLong()
        // Arredondar pode deixar no mesmo lugar: anda pelo menos 1 ms no sentido pedido.
        val andou = if (direcao > 0) maxOf(alvo, msGlobal + 1) else minOf(alvo, msGlobal - 1)
        return andou.coerceIn(0L, total)
    }

    /** Número do quadro (dentro do segundo da linha) em [msGlobal], para mostrar junto do tempo. */
    fun quadroNoSegundo(p: ProjetoDeVideoDoEstudio, msGlobal: Long, qps: (ClipeDoProjetoDeVideo) -> Float?): Int {
        val c = localizar(p, msGlobal)?.let { p.clipes[it.indice] }?.takeIf { !it.ehImagem }
        val q = c?.let { qps(it) }?.takeIf { it > 0f } ?: QPS_PADRAO
        return kotlin.math.floor((msGlobal % 1000) * q / 1000.0 + 1e-6).toInt()
    }

    /** Razão largura/altura do vídeo final (null: sem como saber ainda). */
    fun razaoDeSaida(p: ProjetoDeVideoDoEstudio): Float? {
        p.proporcao.razao?.let { return it }
        val primeiro = p.clipes.filter { it.largura > 0 && it.altura > 0 }.minByOrNull { it.posicaoMs } ?: return null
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
                    c.velocidade, c.semAudio, c.largura, c.altura, c.ehImagem, c.posicaoMs, c.trilha,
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
        p.trilhasDeVideo.forEach { t ->
            appendLine(listOf("trilhav", t.id, t.nome, t.visivel, t.mudo, t.volume).joinToString("\t") { cod(it.toString()) })
        }
        if (!p.planosVisiveis) appendLine("planos\tfalse")
        appendLine(listOf("filme", p.idioma, p.semMusica, p.duracaoMaximaS).joinToString("\t") { cod(it.toString()) })
        p.roteiro?.let { r ->
            appendLine(
                listOf("roteiro", r.ideia, r.duracaoAlvoS, r.estilo, r.idioma, r.elementos.joinToString(","), r.historia)
                    .joinToString("\t") { cod(it.toString()) },
            )
            r.elenco.forEach { e ->
                appendLine(listOf("elenco", e.nome, e.tipo, e.descricao, e.token).joinToString("\t") { cod(it.toString()) })
            }
        }
        p.planos.forEach { pl ->
            appendLine(
                listOf(
                    "plano", pl.id, pl.descricao, pl.posicaoMs, pl.duracaoMs, pl.idDoVideo,
                    pl.ligacao?.id.orEmpty(), pl.enquadramento?.id.orEmpty(), pl.sequencia,
                ).joinToString("\t") { cod(it.toString()) },
            )
            pl.takes.forEach { t ->
                appendLine(
                    listOf(
                        "take", pl.id, t.id, t.uri, t.titulo, t.duracaoMs, t.largura, t.altura, t.criadoEmMs,
                        t.origem, t.modelo, t.prompt, t.idDaReceita, t.visto, t.inicioMs, t.fimMs,
                    ).joinToString("\t") { cod(it.toString()) },
                )
            }
            pl.referencias.forEach { r ->
                appendLine(listOf("refplano", pl.id, r.id, r.papel.id, r.token, r.arquivo, r.nome).joinToString("\t") { cod(it.toString()) })
            }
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
        val trilhasDeVideo = mutableListOf<TrilhaDeVideo>()
        val planos = mutableListOf<PlanoDoProjetoDeVideo>()
        var planosVisiveis = true
        var roteiro: RoteiroDoProjetoDeVideo? = null
        var idioma: String? = null
        var semMusica = true
        var duracaoMaximaS = 15
        val elenco = mutableListOf<ItemDoElenco>()
        // Projeto de antes das trilhas de vídeo iguais: clipes em sequência na "principal", com o estado
        // dela numa linha "video"; e (por pouco tempo) clipes por cima em linhas "cobertura".
        var principalAntiga: TrilhaDeVideo? = null
        val trilhasDeCimaAntigas = mutableListOf<TrilhaDeVideo>()
        var emSequencia = 0L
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
                    }.getOrNull() ?: return@forEach
                    val posicao = campos.getOrNull(12)?.toLongOrNull()
                    // Versão de testes em que o plano era um clipe (sem arquivo) e a descrição ia no campo 14.
                    val descricaoAntiga = campos.getOrNull(14).orEmpty()
                    if (posicao != null && (clipe.uri.isBlank() || descricaoAntiga.isNotBlank())) {
                        planos += PlanoDoProjetoDeVideo(
                            id = "p-" + clipe.id,
                            descricao = descricaoAntiga,
                            posicaoMs = posicao,
                            duracaoMs = clipe.duracaoNaLinhaMs,
                            idDoVideo = if (clipe.uri.isBlank()) "" else clipe.id,
                        )
                        if (clipe.uri.isBlank()) return@forEach
                    }
                    clipes += if (posicao != null) {
                        clipe.copy(posicaoMs = posicao, trilha = campos.getOrNull(13).orEmpty())
                    } else {
                        // Da principal antiga: um depois do outro.
                        clipe.copy(posicaoMs = emSequencia, trilha = PRINCIPAL_ANTIGA).also { emSequencia += clipe.duracaoNaLinhaMs }
                    }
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
                "trilhav" -> runCatching {
                    trilhasDeVideo += TrilhaDeVideo(campos[1], campos[2], campos[3].toBoolean(), campos[4].toBoolean(), campos[5].toFloat())
                }
                "video" -> runCatching {
                    principalAntiga = TrilhaDeVideo(PRINCIPAL_ANTIGA, "", campos[1].toBoolean(), campos[2].toBoolean(), campos[3].toFloat())
                }
                "cobertura" -> runCatching {
                    clipes += ClipeDoProjetoDeVideo(
                        id = campos[1],
                        uri = campos[2],
                        titulo = campos[3],
                        duracaoDaFonteMs = campos[4].toLong(),
                        inicioMs = campos[5].toLong(),
                        fimMs = campos[6].toLong(),
                        velocidade = campos[7].toFloat(),
                        semAudio = campos.getOrNull(13)?.toBooleanStrictOrNull() ?: true,
                        largura = campos[8].toInt(),
                        altura = campos[9].toInt(),
                        ehImagem = campos[10].toBoolean(),
                        posicaoMs = campos[11].toLong(),
                        trilha = campos.getOrNull(12).orEmpty(),
                    )
                }
                "trilhadevideo" -> runCatching { trilhasDeCimaAntigas += TrilhaDeVideo(campos[1], campos[2], campos[3].toBoolean()) }
                "roteiro" -> runCatching {
                    roteiro = RoteiroDoProjetoDeVideo(
                        ideia = campos[1],
                        duracaoAlvoS = campos[2].toInt(),
                        estilo = campos[3],
                        idioma = campos[4],
                        elementos = campos[5].split(',').filter { it.isNotBlank() },
                        historia = campos[6],
                    )
                }
                "planos" -> planosVisiveis = campos.getOrNull(1)?.toBooleanStrictOrNull() ?: true
                "elenco" -> runCatching { elenco += ItemDoElenco(campos[1], campos[2], campos[3], campos.getOrNull(4).orEmpty()) }
                "filme" -> {
                    idioma = campos.getOrNull(1)?.takeIf { it == "pt" || it == "en" }
                    semMusica = campos.getOrNull(2)?.toBooleanStrictOrNull() ?: true
                    duracaoMaximaS = campos.getOrNull(3)?.toIntOrNull()?.coerceIn(5, 120) ?: 15
                }
                "plano" -> runCatching {
                    planos += PlanoDoProjetoDeVideo(
                        campos[1], campos[2], campos[3].toLong(), campos[4].toLong(), campos.getOrNull(5).orEmpty(),
                        ligacao = campos.getOrNull(6)?.let { LigacaoComOAnterior.de(it) },
                        enquadramento = campos.getOrNull(7)?.let { EnquadramentoDoPlano.de(it) },
                        sequencia = campos.getOrNull(8).orEmpty(),
                    )
                }
                "take" -> runCatching {
                    val t = TakeDoPlano(
                        id = campos[2],
                        uri = campos[3],
                        titulo = campos[4],
                        duracaoMs = campos[5].toLong(),
                        largura = campos[6].toInt(),
                        altura = campos[7].toInt(),
                        criadoEmMs = campos[8].toLong(),
                        origem = campos[9],
                        modelo = campos[10],
                        prompt = campos[11],
                        idDaReceita = campos[12],
                        visto = campos[13].toBoolean(),
                        inicioMs = campos.getOrNull(14)?.toLongOrNull() ?: 0L,
                        fimMs = campos.getOrNull(15)?.toLongOrNull() ?: 0L,
                    )
                    val k = planos.indexOfLast { it.id == campos[1] }
                    if (k >= 0) planos[k] = planos[k].copy(takes = planos[k].takes + t)
                }
                "refplano" -> runCatching {
                    val papel = PapelDaReferencia.de(campos[3]) ?: return@runCatching
                    val r = ReferenciaDoPlano(campos[2], papel, campos[4], campos[5], campos.getOrNull(6).orEmpty())
                    if (!r.ehElemento && r.arquivo.isBlank()) return@runCatching
                    val k = planos.indexOfLast { it.id == campos[1] }
                    if (k >= 0) planos[k] = planos[k].copy(referencias = planos[k].referencias + r)
                }
            }
        }
        if (trilhasDeVideo.isEmpty() && (clipes.isNotEmpty() || principalAntiga != null || trilhasDeCimaAntigas.isNotEmpty())) {
            // A principal antiga vira a trilha de baixo, com o nome livre seguinte às de cima.
            val baixo = (principalAntiga ?: TrilhaDeVideo(PRINCIPAL_ANTIGA, "")).copy(id = PRINCIPAL_ANTIGA)
            trilhasDeVideo += trilhasDeCimaAntigas
            trilhasDeVideo += baixo.copy(nome = TrilhasDeVideoDoEstudio.nomeLivre(trilhasDeCimaAntigas, preferido = 1))
        }
        val p = TrilhasDeVideoDoEstudio.organizar(
            ProjetoDeVideoDoEstudio(
                clipes, proporcao, audios, trilhas, grupos, trilhasDeVideo, planos, planosVisiveis,
                roteiro?.let { if (elenco.isEmpty()) it else it.copy(elenco = elenco) },
                // Projetos de antes: o idioma era só do roteiro.
                idioma = idioma ?: roteiro?.idioma?.takeIf { it == "en" } ?: "pt",
                semMusica = semMusica,
                duracaoMaximaS = duracaoMaximaS,
            ),
        )
        val antigo = trilhas.isEmpty() && audios.isNotEmpty() && audios.all { it.trilha.isEmpty() } &&
            linhas.any { it.startsWith("audio\t") && it.split('\t').getOrNull(11)?.toIntOrNull() != null }
        return if (antigo) TrilhasDoProjetoDeVideoDoEstudio.migrarDasFaixasAntigas(p, dicasAntigas) else p
    }

    /** Id que a principal antiga ganha ao virar a trilha de baixo. */
    private const val PRINCIPAL_ANTIGA = "v0"

    private fun cod(s: String) = URLEncoder.encode(s, "UTF-8")
    private fun dec(s: String) = URLDecoder.decode(s, "UTF-8")
}
