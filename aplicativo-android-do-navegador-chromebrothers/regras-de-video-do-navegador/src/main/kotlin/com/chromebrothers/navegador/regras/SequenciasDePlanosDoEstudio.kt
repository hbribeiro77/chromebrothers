package com.chromebrothers.navegador.regras

/**
 * Sequência: planos seguidos da trilha que saem de um só vídeo (geradores que fazem vídeos longos, como o
 * Happy Wan, até 45 s). O prompt pede os planos com tempo marcado e cortes secos entre eles; quando o
 * vídeo chega, ele é dividido nos cortes e cada plano fica com o seu pedaço (e pode ser refeito sozinho).
 */
object SequenciasDePlanosDoEstudio {
    val DURACOES_MAXIMAS_S = listOf(15, 30, 45, 60)

    /** Os planos da sequência de [pl], na ordem da trilha (só ele, se não está numa sequência). */
    fun daSequencia(p: ProjetoDeVideoDoEstudio, pl: PlanoDoProjetoDeVideo): List<PlanoDoProjetoDeVideo> {
        if (pl.sequencia.isBlank()) return listOf(pl)
        return emOrdem(p).filter { it.sequencia == pl.sequencia }.ifEmpty { listOf(pl) }
    }

    fun emSequencia(p: ProjetoDeVideoDoEstudio, pl: PlanoDoProjetoDeVideo) = daSequencia(p, pl).size > 1

    fun duracaoMs(planos: List<PlanoDoProjetoDeVideo>) = planos.sumOf { it.duracaoMs }

    /** O plano logo depois do último da sequência de [pl] (null = é o último da trilha). */
    fun proximo(p: ProjetoDeVideoDoEstudio, pl: PlanoDoProjetoDeVideo): PlanoDoProjetoDeVideo? {
        val ultimo = daSequencia(p, pl).last()
        return p.planos.firstOrNull { LigacaoEntreOsPlanos.anterior(p, it.id)?.id == ultimo.id && it.id != ultimo.id }
    }

    /** Planos na ordem da trilha (a mesma de [LigacaoEntreOsPlanos.anterior]). */
    private fun emOrdem(p: ProjetoDeVideoDoEstudio) =
        p.planos.withIndex().sortedWith(compareBy({ it.value.posicaoMs }, { it.index })).map { it.value }

    /**
     * Junta a sequência de [id] com a do plano seguinte (que pode já ser outra sequência).
     * null se não há próximo ou se a soma passa de [maximoMs].
     */
    fun juntarComOProximo(p: ProjetoDeVideoDoEstudio, id: String, maximoMs: Long, novoId: String): ProjetoDeVideoDoEstudio? {
        val pl = p.planos.firstOrNull { it.id == id } ?: return null
        val prox = proximo(p, pl) ?: return null
        val juntos = daSequencia(p, pl) + daSequencia(p, prox)
        // Conta o vídeo inteiro, com o segundo de continuação do continua e corta.
        if (duracaoDoVideoMs(p, juntos) > maximoMs) return null
        val sid = pl.sequencia.ifBlank { prox.sequencia.ifBlank { novoId } }
        val ids = juntos.map { it.id }.toSet()
        return p.copy(planos = p.planos.map { if (it.id in ids) it.copy(sequencia = sid) else it })
    }

    /**
     * Tira [id] da sequência. Os planos que vinham depois dele formam outra sequência ([novoId]); quem
     * ficar sozinho deixa de ser sequência.
     */
    fun separar(p: ProjetoDeVideoDoEstudio, id: String, novoId: String): ProjetoDeVideoDoEstudio {
        val pl = p.planos.firstOrNull { it.id == id } ?: return p
        val seq = daSequencia(p, pl)
        if (seq.size < 2) return p
        val k = seq.indexOfFirst { it.id == id }
        val antes = seq.take(k).map { it.id }
        val depois = seq.drop(k + 1).map { it.id }
        return p.copy(
            planos = p.planos.map {
                when (it.id) {
                    id -> it.copy(sequencia = "")
                    in antes -> it.copy(sequencia = if (antes.size > 1) it.sequencia else "")
                    in depois -> it.copy(sequencia = if (depois.size > 1) novoId else "")
                    else -> it
                }
            },
        )
    }

    /** Agrupa os planos [ids] (seguidos) numa sequência nova (roteiro). */
    fun agrupar(p: ProjetoDeVideoDoEstudio, ids: List<String>, novoId: String): ProjetoDeVideoDoEstudio {
        if (ids.size < 2) return p
        val set = ids.toSet()
        return p.copy(planos = p.planos.map { if (it.id in set) it.copy(sequencia = novoId) else it })
    }

    /** Segundos para o prompt ("6", "6,5" / "6.5"). */
    private fun seg(ms: Long, ingles: Boolean): String {
        val s = ms / 1000.0
        return if (ms % 1000 == 0L) (ms / 1000).toString() else String.format(java.util.Locale.US, "%.1f", s).let { if (ingles) it else it.replace('.', ',') }
    }

    /** Uma linha por plano: a descrição sem quebras (a fala vem junto). */
    private fun descricaoEmLinha(pl: PlanoDoProjetoDeVideo, ingles: Boolean) =
        PapeisDasReferencias.promptDoPlano(LigacaoEntreOsPlanos.descricaoNoIdioma(pl.descricao, ingles), pl.referencias, ingles)
            .lines().map { it.trim() }.filter { it.isNotEmpty() }
            .reduceOrNull { a, b -> if (a.last() in ".!?:;,\"'…") "$a $b" else "$a. $b" }.orEmpty()

    /** Como o plano [k] da sequência emenda no anterior, dentro do mesmo vídeo. */
    private fun corteInterno(l: LigacaoComOAnterior?, ingles: Boolean): String = if (ingles) when (l) {
        LigacaoComOAnterior.CORTE_NA_ACAO -> "match cut on action"
        LigacaoComOAnterior.DETALHE -> "cut to a detail"
        LigacaoComOAnterior.NOVA_CENA -> "cut to a new scene"
        LigacaoComOAnterior.CONTINUACAO -> "no cut, the action goes on"
        else -> "hard cut to another angle"
    } else when (l) {
        LigacaoComOAnterior.CORTE_NA_ACAO -> "corte na ação"
        LigacaoComOAnterior.DETALHE -> "corte para um detalhe"
        LigacaoComOAnterior.NOVA_CENA -> "corte para uma cena nova"
        LigacaoComOAnterior.CONTINUACAO -> "sem corte, a ação segue"
        else -> "corte seco para outro ângulo"
    }

    /** Início de cada plano no vídeo (ms), com o tempo de continuação do "continua e corta" na frente. */
    fun inicios(planos: List<PlanoDoProjetoDeVideo>, comContinuacao: Boolean): List<Long> {
        var t = if (comContinuacao) LigacaoEntreOsPlanos.CONTINUACAO_ANTES_DO_CORTE_MS else 0L
        return planos.map { pl -> t.also { t += pl.duracaoMs } }
    }

    /** Duração do vídeo pedido (ms): os planos e, no continua e corta, a continuação. */
    fun duracaoDoVideoMs(p: ProjetoDeVideoDoEstudio, planos: List<PlanoDoProjetoDeVideo>): Long =
        duracaoMs(planos) + if (comContinuacao(p, planos)) LigacaoEntreOsPlanos.CONTINUACAO_ANTES_DO_CORTE_MS else 0L

    /**
     * Duração de cada plano dentro do vídeo pedido: o gerador só tem durações fixas, então a sobra
     * ([duracaoPedidaMs] além do planejado) fica com o último plano.
     */
    fun duracoesNoVideo(p: ProjetoDeVideoDoEstudio, planos: List<PlanoDoProjetoDeVideo>, duracaoPedidaMs: Long?): List<Long> {
        val sobra = ((duracaoPedidaMs ?: 0L) - duracaoDoVideoMs(p, planos)).coerceAtLeast(0L)
        return planos.mapIndexed { k, pl -> pl.duracaoMs + if (k == planos.lastIndex) sobra else 0L }
    }

    fun comContinuacao(p: ProjetoDeVideoDoEstudio, planos: List<PlanoDoProjetoDeVideo>) =
        planos.firstOrNull()?.let { LigacaoEntreOsPlanos.efetiva(p, it) } == LigacaoComOAnterior.CONTINUA_E_CORTA

    /**
     * Prompt de uma sequência: os planos com tempo marcado e o corte entre eles; antes, como o vídeo emenda
     * no plano anterior à sequência; no fim, som e língua.
     */
    fun prompt(
        p: ProjetoDeVideoDoEstudio,
        planos: List<PlanoDoProjetoDeVideo>,
        comVideoDoAnterior: Boolean = false,
        duracaoPedidaMs: Long? = null,
    ): String {
        if (planos.size < 2) return planos.firstOrNull()?.let { LigacaoEntreOsPlanos.promptParaGerar(p, it, comVideoDoAnterior) }.orEmpty()
        val ingles = LigacaoEntreOsPlanos.ingles(p)
        val continua = comContinuacao(p, planos)
        val inicios = inicios(planos, continua)
        val duracoes = duracoesNoVideo(p, planos, duracaoPedidaMs)
        val total = maxOf(duracaoDoVideoMs(p, planos), duracaoPedidaMs ?: 0L)
        val cabeca = if (ingles) {
            "A single ${seg(total, true)}-second video with ${planos.size} shots, in this order and at these times " +
                "(each shot starts exactly at the time given, with a clean cut between shots):"
        } else {
            "Um só vídeo de ${seg(total, false)} segundos com ${planos.size} planos, nesta ordem e nestes tempos " +
                "(cada plano começa exatamente no tempo indicado, com um corte limpo entre eles):"
        }
        val linhas = planos.mapIndexed { k, pl ->
            val de = seg(inicios[k], ingles)
            val ate = seg(inicios[k] + duracoes[k], ingles)
            val detalhes = listOfNotNull(
                pl.enquadramento?.noPrompt(ingles),
                if (k > 0) corteInterno(LigacaoEntreOsPlanos.efetiva(p, pl), ingles) else null,
            ).joinToString("; ")
            val nome = if (ingles) "Shot ${k + 1}" else "Plano ${k + 1}"
            "$nome ($de–$ate s" + (if (detalhes.isEmpty()) "" else ", $detalhes") + "): " + descricaoEmLinha(pl, ingles)
        }
        val primeiro = planos.first()
        val ligacao = LigacaoEntreOsPlanos.texto(
            LigacaoEntreOsPlanos.efetiva(p, primeiro), null,
            LigacaoEntreOsPlanos.anterior(p, primeiro.id)?.titulo, ingles, comVideoDoAnterior,
        ).let {
            // No continua e corta, "o plano descrito acima" é o primeiro da lista.
            if (ingles) it.replace("the rest of the video is the shot described above", "then the shots below follow")
            else it.replace("o resto do vídeo é o plano descrito acima", "depois vêm os planos abaixo")
        }
        return listOf(
            ligacao.takeIf { it.isNotEmpty() }?.let { (if (ingles) "Opening: " else "Abertura: ") + it },
            cabeca + "\n" + linhas.joinToString("\n"),
            LigacaoEntreOsPlanos.somDoVideo(p),
        ).filterNotNull().filter { it.isNotEmpty() }.joinToString("\n\n")
    }

    /**
     * Onde o vídeo longo muda de plano: os inícios planejados, esticados para a duração real ([duracaoRealMs]),
     * a partir de [comecoMs] (o corte depois da continuação, ou 0).
     */
    fun fronteirasPlanejadas(duracoesMs: List<Long>, comecoMs: Long, duracaoRealMs: Long): List<Long> {
        val soma = duracoesMs.sum().coerceAtLeast(1L)
        val fator = ((duracaoRealMs - comecoMs).toDouble() / soma).coerceIn(0.5, 2.0)
        var t = 0L
        return duracoesMs.dropLast(1).map { d -> t += d; comecoMs + (t * fator).toLong() }
    }

    /** Os pedaços (início, fim) de cada plano no vídeo, a partir das fronteiras achadas. */
    fun pedacos(comecoMs: Long, fronteiras: List<Long>, duracaoRealMs: Long): List<Pair<Long, Long>> {
        val pontos = listOf(comecoMs) + fronteiras.sorted() + duracaoRealMs
        return pontos.zipWithNext()
    }

    /** Recomenda a duração máxima pelo nome do modelo (null = não sei: fica a do projeto). */
    fun duracaoMaximaDoModelo(modelo: String): Int? {
        val n = modelo.lowercase().replace(Regex("[^a-z0-9]"), "")
        return when {
            Regex("hap+y*wan").containsMatchIn(n) -> 45
            else -> null
        }
    }
}
