package com.chromebrothers.navegador.regras

import com.chromebrothers.navegador.regras.EdicaoDoProjetoDeVideoDoEstudio as E

/**
 * Um plano do roteiro: o que deve acontecer naquele trecho do filme. Mora na trilha de planos (acima das
 * de vídeo) e continua lá depois de gerar: o vídeo gerado fica numa trilha de vídeo, vinculado a ele
 * ([idDoVideo]), e o plano passa a acompanhar o lugar e o tamanho desse vídeo.
 */
data class PlanoDoProjetoDeVideo(
    val id: String,
    val descricao: String,
    val posicaoMs: Long,
    val duracaoMs: Long,
    /** [ClipeDoProjetoDeVideo.id] do vídeo do plano na linha do tempo; "" = ainda sem vídeo. */
    val idDoVideo: String = "",
    /** Todos os vídeos gerados (ou trazidos) para o plano, do mais antigo ao mais novo. */
    val takes: List<TakeDoPlano> = emptyList(),
    /** Referências do plano (personagem, cenário, clima…), usadas toda vez que ele for gerado. */
    val referencias: List<ReferenciaDoPlano> = emptyList(),
    /** Como emenda no plano anterior; null = o padrão (outro ângulo). */
    val ligacao: LigacaoComOAnterior? = null,
    /** Enquadramento pedido; null = livre. */
    val enquadramento: EnquadramentoDoPlano? = null,
    /** Sequência: planos seguidos com o mesmo id saem de um só vídeo ("" = gerado sozinho). */
    val sequencia: String = "",
) {
    val takesNovos get() = takes.count { !it.visto }
    val fimMs get() = posicaoMs + duracaoMs
    val temVideo get() = idDoVideo.isNotBlank()
    val titulo get() = descricao.lineSequence().firstOrNull().orEmpty().trim().take(80)
}

/** Um vídeo do plano (um "take"): o arquivo e de onde veio. */
data class TakeDoPlano(
    val id: String,
    val uri: String,
    val titulo: String,
    val duracaoMs: Long,
    val largura: Int = 0,
    val altura: Int = 0,
    val criadoEmMs: Long = 0L,
    /** MCP/serviço que gerou ("" se veio da biblioteca). */
    val origem: String = "",
    val modelo: String = "",
    val prompt: String = "",
    /** Receita da geração (prompt, parâmetros e referências), para mostrar e "gerar de novo assim". */
    val idDaReceita: String = "",
    /** false: chegou e ainda não foi visto na janela de takes. */
    val visto: Boolean = true,
    /** Onde o take começa a valer na linha do tempo (continua e corta: logo depois do corte). */
    val inicioMs: Long = 0L,
    /** Onde o take para de valer (sequência: o pedaço deste plano no vídeo longo); 0 = até o fim. */
    val fimMs: Long = 0L,
)

/**
 * Edição da trilha de planos. Os planos ficam livres no tempo (podem até se sobrepor, quando os vídeos
 * deles se sobrepõem em trilhas diferentes). Plano com vídeo anda junto com o vídeo, nos dois sentidos:
 * mover o plano move o vídeo; mover, aparar ou mudar a velocidade do vídeo leva o plano junto.
 */
object EdicaoDosPlanosDoProjetoDeVideo {
    const val DURACAO_MAXIMA_MS = 60_000L

    fun novo(id: String, descricao: String, duracaoMs: Long, posicaoMs: Long) = PlanoDoProjetoDeVideo(
        id = id,
        descricao = descricao,
        posicaoMs = posicaoMs.coerceAtLeast(0L),
        duracaoMs = duracaoMs.coerceIn(E.DURACAO_MINIMA_MS, DURACAO_MAXIMA_MS),
    )

    fun plano(p: ProjetoDeVideoDoEstudio, id: String) = p.planos.firstOrNull { it.id == id }

    /** O plano que gerou o clipe [idDoClipe], se houver. */
    fun doClipe(p: ProjetoDeVideoDoEstudio, idDoClipe: String) = p.planos.firstOrNull { it.idDoVideo == idDoClipe }

    /** Onde termina o último plano (0 sem planos). */
    fun fimDosPlanos(p: ProjetoDeVideoDoEstudio): Long = p.planos.maxOfOrNull { it.fimMs } ?: 0L

    /** Põe [plano] na trilha; [depoisDe] (id): logo depois dele; senão no fim da trilha de planos. */
    fun adicionar(p: ProjetoDeVideoDoEstudio, plano: PlanoDoProjetoDeVideo, depoisDe: String? = null): ProjetoDeVideoDoEstudio {
        val inicio = depoisDe?.let { plano(p, it) }?.fimMs ?: fimDosPlanos(p)
        return p.copy(planos = p.planos + plano.copy(posicaoMs = inicio))
    }

    /** Vários planos seguidos, a partir do fim da trilha (o gerador de roteiro usa). */
    fun adicionarEmSequencia(p: ProjetoDeVideoDoEstudio, novos: List<PlanoDoProjetoDeVideo>): ProjetoDeVideoDoEstudio {
        var r = p
        novos.forEach { r = adicionar(r, it) }
        return r
    }

    fun descrever(p: ProjetoDeVideoDoEstudio, id: String, descricao: String): ProjetoDeVideoDoEstudio =
        trocar(p, id) { it.copy(descricao = descricao) }

    fun remover(p: ProjetoDeVideoDoEstudio, id: String): ProjetoDeVideoDoEstudio =
        p.copy(planos = p.planos.filter { it.id != id })

    fun alternarVisivel(p: ProjetoDeVideoDoEstudio): ProjetoDeVideoDoEstudio = p.copy(planosVisiveis = !p.planosVisiveis)

    /** Leva o plano para [posicaoMs]; o vídeo dele (se tiver) anda junto, na trilha dele. */
    fun mover(p: ProjetoDeVideoDoEstudio, id: String, posicaoMs: Long): ProjetoDeVideoDoEstudio {
        val pl = plano(p, id) ?: return p
        val alvo = posicaoMs.coerceAtLeast(0L)
        val i = p.clipes.indexOfFirst { it.id == pl.idDoVideo }
        if (i < 0) return trocar(p, id) { it.copy(posicaoMs = alvo) }
        val c = p.clipes[i]
        val movido = p.copy(clipes = p.clipes.toMutableList().apply { this[i] = c.copy(posicaoMs = alvo) })
        return acompanharVideos(E.assentar(movido, c.trilha, primeiro = c.id))
    }

    /** Alças do plano sem vídeo: começo e/ou fim novos (o fim fica onde estava ao mexer no começo). */
    fun aparar(p: ProjetoDeVideoDoEstudio, id: String, inicioMs: Long?, fimMs: Long?): ProjetoDeVideoDoEstudio {
        val pl = plano(p, id)?.takeIf { !it.temVideo } ?: return p
        val fim = (fimMs ?: pl.fimMs).coerceAtLeast(E.DURACAO_MINIMA_MS)
        val inicio = (inicioMs ?: pl.posicaoMs).coerceIn(maxOf(0L, fim - DURACAO_MAXIMA_MS), fim - E.DURACAO_MINIMA_MS)
        val duracao = (fim - inicio).coerceIn(E.DURACAO_MINIMA_MS, DURACAO_MAXIMA_MS)
        return trocar(p, id) { it.copy(posicaoMs = inicio, duracaoMs = duracao) }
    }

    /**
     * Planos com vídeo copiam o lugar e o tamanho dele. Vídeo que sumiu (excluído): o plano fica onde
     * estava, de novo sem vídeo.
     */
    fun acompanharVideos(p: ProjetoDeVideoDoEstudio): ProjetoDeVideoDoEstudio {
        if (p.planos.none { it.temVideo }) return p
        val porId = p.clipes.associateBy { it.id }
        val novos = p.planos.map { pl ->
            if (!pl.temVideo) return@map pl
            val c = porId[pl.idDoVideo] ?: return@map pl.copy(idDoVideo = "")
            // O vídeo do plano é sempre um dos takes (planos de antes dos takes ganham o seu aqui).
            val comTake = if (pl.takes.any { it.uri == c.uri }) pl else pl.copy(
                takes = pl.takes + TakeDoPlano(
                    id = "t-" + c.id,
                    uri = c.uri,
                    titulo = c.titulo,
                    duracaoMs = c.duracaoDaFonteMs,
                    largura = c.largura,
                    altura = c.altura,
                ),
            )
            if (c.posicaoMs == comTake.posicaoMs && c.duracaoNaLinhaMs == comTake.duracaoMs) comTake
            else comTake.copy(posicaoMs = c.posicaoMs, duracaoMs = c.duracaoNaLinhaMs)
        }
        return if (novos == p.planos) p else p.copy(planos = novos)
    }

    /**
     * O vídeo [video] entra numa trilha de vídeo, no começo do plano [id]: na trilha mais de baixo que
     * estiver livre ali; se nenhuma estiver, numa trilha nova no topo (nada é empurrado). O plano fica
     * vinculado e passa a ter o tamanho do vídeo. null se o plano não existe mais ou já tem vídeo.
     */
    fun preencher(p: ProjetoDeVideoDoEstudio, id: String, video: ClipeDoProjetoDeVideo): ProjetoDeVideoDoEstudio? {
        val pl = plano(p, id)?.takeIf { !it.temVideo } ?: return null
        if (video.uri.isBlank() || video.id.isBlank()) return null
        val o = TrilhasDeVideoDoEstudio.organizar(p)
        val clipe = video.copy(posicaoMs = pl.posicaoMs)
        val livre = o.trilhasDeVideo.asReversed().firstOrNull { TrilhasDeVideoDoEstudio.cabe(o, it.id, clipe) }?.id
        val (comTrilha, trilha) = if (livre != null) o to livre else TrilhasDeVideoDoEstudio.criarTrilha(o)
        val novo = comTrilha.copy(clipes = comTrilha.clipes + clipe.copy(trilha = trilha))
        return acompanharVideos(trocar(novo, id) { it.copy(idDoVideo = clipe.id) })
    }

    fun clipeDoTake(t: TakeDoPlano, idDoClipe: String) = ClipeDoProjetoDeVideo(
        id = idDoClipe,
        uri = t.uri,
        titulo = t.titulo,
        duracaoDaFonteMs = t.duracaoMs,
        inicioMs = t.inicioMs.coerceIn(0L, (t.duracaoMs - E.DURACAO_MINIMA_MS).coerceAtLeast(0L)),
        fimMs = if (t.fimMs > t.inicioMs + E.DURACAO_MINIMA_MS) t.fimMs.coerceAtMost(t.duracaoMs) else t.duracaoMs,
        largura = t.largura,
        altura = t.altura,
    )

    /**
     * Take novo no plano [id] (o mesmo arquivo não entra duas vezes). Plano sem vídeo: o take já entra
     * na linha do tempo (clipe [idDoClipe]) e fica visto. Plano com vídeo: só entra na lista, como novo.
     * null se o plano não existe mais.
     */
    fun adicionarTake(p: ProjetoDeVideoDoEstudio, id: String, take: TakeDoPlano, idDoClipe: String): ProjetoDeVideoDoEstudio? {
        val pl = plano(p, id) ?: return null
        if (pl.takes.any { it.uri == take.uri }) return p
        if (!pl.temVideo) {
            val comTake = trocar(p, id) { it.copy(takes = it.takes + take.copy(visto = true)) }
            return preencher(comTake, id, clipeDoTake(take, idDoClipe)) ?: comTake
        }
        return trocar(p, id) { it.copy(takes = it.takes + take.copy(visto = false)) }
    }

    /**
     * Sequência pronta: um take por plano, na ordem. Plano vazio entra colado no fim do vídeo do anterior
     * da sequência (os pedaços ficam seguidos, como no vídeo longo).
     */
    fun adicionarTakesDaSequencia(
        p: ProjetoDeVideoDoEstudio,
        takes: List<Pair<String, TakeDoPlano>>,
        novoIdDeClipe: () -> String,
    ): ProjetoDeVideoDoEstudio {
        var atual = p
        var anterior: String? = null
        takes.forEach { (id, take) ->
            val pl = plano(atual, id)
            val ant = anterior?.let { plano(atual, it) }
            if (pl != null && !pl.temVideo && ant != null && ant.temVideo) atual = mover(atual, id, ant.fimMs)
            atual = adicionarTake(atual, id, take, novoIdDeClipe()) ?: atual
            anterior = id
        }
        return atual
    }

    /** O take [idDoTake] passa a ser o vídeo do plano na linha do tempo (mesmo clipe, lugar e trilha). */
    fun usarTake(p: ProjetoDeVideoDoEstudio, id: String, idDoTake: String, idDoClipeNovo: String): ProjetoDeVideoDoEstudio {
        val pl = plano(p, id) ?: return p
        val t = pl.takes.firstOrNull { it.id == idDoTake } ?: return p
        val visto = trocar(p, id) { it.copy(takes = it.takes.map { k -> if (k.id == idDoTake) k.copy(visto = true) else k }) }
        val i = visto.clipes.indexOfFirst { it.id == pl.idDoVideo }
        if (i < 0) {
            val semVideo = trocar(visto, id) { it.copy(idDoVideo = "") }
            return preencher(semVideo, id, clipeDoTake(t, idDoClipeNovo)) ?: semVideo
        }
        val atual = visto.clipes[i]
        if (atual.uri == t.uri) return visto
        val novo = clipeDoTake(t, atual.id).copy(posicaoMs = atual.posicaoMs, trilha = atual.trilha)
        val trocado = visto.copy(clipes = visto.clipes.toMutableList().apply { this[i] = novo })
        return acompanharVideos(E.assentar(trocado, atual.trilha, primeiro = atual.id))
    }

    /** O take que está na linha do tempo (pelo arquivo do clipe do plano). */
    fun takeEmUso(p: ProjetoDeVideoDoEstudio, pl: PlanoDoProjetoDeVideo): TakeDoPlano? {
        val uri = p.clipes.firstOrNull { it.id == pl.idDoVideo }?.uri ?: return null
        return pl.takes.firstOrNull { it.uri == uri }
    }

    fun marcarVistos(p: ProjetoDeVideoDoEstudio, id: String): ProjetoDeVideoDoEstudio =
        trocar(p, id) { pl -> if (pl.takes.all { it.visto }) pl else pl.copy(takes = pl.takes.map { it.copy(visto = true) }) }

    /** Tira o take da lista do plano (o arquivo fica na biblioteca). O que está em uso não sai. */
    fun removerTake(p: ProjetoDeVideoDoEstudio, id: String, idDoTake: String): ProjetoDeVideoDoEstudio {
        val pl = plano(p, id) ?: return p
        if (takeEmUso(p, pl)?.id == idDoTake) return p
        return trocar(p, id) { it.copy(takes = it.takes.filter { k -> k.id != idDoTake }) }
    }

    /**
     * Desfazer/refazer volta o projeto inteiro, mas os takes que chegaram nesse meio tempo (gerações que
     * custaram créditos) não podem sumir: os takes de [atual] voltam para os mesmos planos em [restaurado].
     */
    fun manterTakes(atual: ProjetoDeVideoDoEstudio, restaurado: ProjetoDeVideoDoEstudio): ProjetoDeVideoDoEstudio {
        val porPlano = atual.planos.associate { it.id to it.takes }
        val novos = restaurado.planos.map { pl ->
            val deAgora = porPlano[pl.id] ?: return@map pl
            val uris = pl.takes.map { it.uri }.toSet()
            val faltam = deAgora.filter { it.uri !in uris }
            if (faltam.isEmpty()) pl else pl.copy(takes = (pl.takes + faltam).sortedBy { it.criadoEmMs })
        }
        return if (novos == restaurado.planos) restaurado else restaurado.copy(planos = novos)
    }

    fun definirLigacao(
        p: ProjetoDeVideoDoEstudio,
        id: String,
        ligacao: LigacaoComOAnterior?,
        enquadramento: EnquadramentoDoPlano?,
    ): ProjetoDeVideoDoEstudio = trocar(p, id) { it.copy(ligacao = ligacao, enquadramento = enquadramento) }

    // ---- referências do plano ----

    /** Acrescenta a referência; elemento repetido (mesmo token) ou arquivo repetido não entra de novo. */
    fun adicionarReferencia(p: ProjetoDeVideoDoEstudio, id: String, ref: ReferenciaDoPlano): ProjetoDeVideoDoEstudio =
        trocar(p, id) { pl ->
            val repetida = pl.referencias.any {
                (ref.ehElemento && it.token == ref.token) || (!ref.ehElemento && it.arquivo == ref.arquivo)
            }
            if (repetida) pl else pl.copy(referencias = pl.referencias + ref)
        }

    fun removerReferencia(p: ProjetoDeVideoDoEstudio, id: String, idDaRef: String): ProjetoDeVideoDoEstudio =
        trocar(p, id) { it.copy(referencias = it.referencias.filter { r -> r.id != idDaRef }) }

    /** Só um quadro inicial por plano: escolher outro tira o papel do anterior (vira clima). */
    fun mudarPapel(p: ProjetoDeVideoDoEstudio, id: String, idDaRef: String, papel: PapelDaReferencia): ProjetoDeVideoDoEstudio =
        trocar(p, id) { pl ->
            pl.copy(
                referencias = pl.referencias.map { r ->
                    when {
                        r.id == idDaRef -> r.copy(papel = papel)
                        papel == PapelDaReferencia.QUADRO_INICIAL && r.papel == PapelDaReferencia.QUADRO_INICIAL ->
                            r.copy(papel = PapelDaReferencia.CLIMA)
                        else -> r
                    }
                },
            )
        }

    /**
     * Quadro-chave gerado para o plano: entra como quadro inicial; o quadro inicial que havia vira clima
     * (com vários quadros-chave, o usuário escolhe qual começa o vídeo trocando o papel).
     */
    fun adicionarQuadroChave(p: ProjetoDeVideoDoEstudio, id: String, ref: ReferenciaDoPlano): ProjetoDeVideoDoEstudio {
        val com = adicionarReferencia(p, id, ref.copy(papel = PapelDaReferencia.CLIMA))
        if (com === p) return p
        return mudarPapel(com, id, ref.id, PapelDaReferencia.QUADRO_INICIAL)
    }

    /** Arquivos de referência que algum plano usa (o resto da pasta pode ser limpo). */
    fun arquivosDeReferenciaEmUso(p: ProjetoDeVideoDoEstudio): Set<String> =
        p.planos.flatMap { pl -> pl.referencias.mapNotNull { it.arquivo.takeIf { a -> a.isNotBlank() } } }.toSet()

    private fun trocar(p: ProjetoDeVideoDoEstudio, id: String, f: (PlanoDoProjetoDeVideo) -> PlanoDoProjetoDeVideo): ProjetoDeVideoDoEstudio {
        val novos = p.planos.map { if (it.id == id) f(it) else it }
        return if (novos == p.planos) p else p.copy(planos = novos)
    }
}
