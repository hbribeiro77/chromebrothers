package com.chromebrothers.navegador.regras

import com.chromebrothers.navegador.regras.EdicaoDoProjetoDeVideoDoEstudio as E
import com.chromebrothers.navegador.regras.EdicaoDosAudiosDoProjetoDeVideo as EA

/** Vários clipes de vídeo e blocos de áudio marcados de uma vez (pelos ids). */
data class SelecaoDoEstudio(val clipes: Set<String> = emptySet(), val audios: Set<String> = emptySet()) {
    val vazia get() = clipes.isEmpty() && audios.isEmpty()
    val tamanho get() = clipes.size + audios.size

    fun alternarClipe(id: String) = copy(clipes = if (id in clipes) clipes - id else clipes + id)
    fun alternarAudio(id: String) = copy(audios = if (id in audios) audios - id else audios + id)
}

/**
 * Ações em lote sobre uma [SelecaoDoEstudio]. Os áudios vinculados acompanham os seus clipes pelo caminho
 * de sempre ([EA.acompanharClipes], feito por quem aplica a mudança); por isso um bloco vinculado marcado
 * não anda por conta própria.
 */
object SelecaoDoProjetoDeVideoDoEstudio {

    /** Só os ids que ainda existem no projeto. */
    fun limpar(p: ProjetoDeVideoDoEstudio, s: SelecaoDoEstudio) = SelecaoDoEstudio(
        s.clipes.filterTo(mutableSetOf()) { id -> p.clipes.any { it.id == id } },
        s.audios.filterTo(mutableSetOf()) { id -> p.audios.any { it.id == id } },
    )

    /** Os blocos vinculados aos clipes marcados entram marcados também. */
    fun comVinculados(p: ProjetoDeVideoDoEstudio, s: SelecaoDoEstudio) =
        s.copy(audios = s.audios + p.audios.filter { it.vinculado && it.clipeVinculado in s.clipes }.map { it.id })

    /** Marca/desmarca o clipe [id] junto com os blocos vinculados a ele. */
    fun alternarClipe(p: ProjetoDeVideoDoEstudio, s: SelecaoDoEstudio, id: String): SelecaoDoEstudio {
        val vinculados = p.audios.filter { it.clipeVinculado == id }.map { it.id }.toSet()
        return if (id in s.clipes) s.copy(clipes = s.clipes - id, audios = s.audios - vinculados)
        else s.copy(clipes = s.clipes + id, audios = s.audios + vinculados)
    }

    /** Tudo o que começa na agulha ou depois, em todas as trilhas. */
    fun depoisDe(p: ProjetoDeVideoDoEstudio, msGlobal: Long) = SelecaoDoEstudio(
        p.clipes.filter { it.posicaoMs >= msGlobal }.mapTo(mutableSetOf()) { it.id },
        p.audios.filter { it.posicaoMs >= msGlobal }.mapTo(mutableSetOf()) { it.id },
    )

    /** Blocos soltos marcados (os vinculados andam com o clipe). */
    private fun audiosQueAndam(p: ProjetoDeVideoDoEstudio, s: SelecaoDoEstudio) =
        p.audios.filter { it.id in s.audios && !it.vinculado }

    /**
     * Quanto o lote pode andar de verdade, perto de [deltaMs]: ninguém passa do começo da linha do tempo
     * nem entra num clipe/bloco não marcado da mesma trilha (o lote encosta nele e para).
     */
    fun deltaPossivel(p: ProjetoDeVideoDoEstudio, s: SelecaoDoEstudio, deltaMs: Long): Long {
        var menor = Long.MIN_VALUE
        var maior = Long.MAX_VALUE
        p.clipes.filter { it.id in s.clipes }.forEach { c ->
            menor = maxOf(menor, -c.posicaoMs)
            val outros = p.clipes.filter { it.trilha == c.trilha && it.id !in s.clipes }
            outros.filter { it.fimNaLinhaMs <= c.posicaoMs }.maxOfOrNull { it.fimNaLinhaMs }?.let { menor = maxOf(menor, it - c.posicaoMs) }
            outros.filter { it.posicaoMs >= c.fimNaLinhaMs }.minOfOrNull { it.posicaoMs }?.let { maior = minOf(maior, it - c.fimNaLinhaMs) }
        }
        val andam = audiosQueAndam(p, s)
        val idsQueAndam = andam.map { it.id }.toSet()
        andam.forEach { a ->
            menor = maxOf(menor, -a.posicaoMs)
            val outros = p.audios.filter { it.trilha == a.trilha && it.id !in idsQueAndam }
            outros.filter { it.fimNaLinhaMs <= a.posicaoMs }.maxOfOrNull { it.fimNaLinhaMs }?.let { menor = maxOf(menor, it - a.posicaoMs) }
            outros.filter { it.posicaoMs >= a.fimNaLinhaMs }.minOfOrNull { it.posicaoMs }?.let { maior = minOf(maior, it - a.fimNaLinhaMs) }
        }
        if (menor > maior) return 0L
        return deltaMs.coerceIn(minOf(menor, 0L), maxOf(maior, 0L))
    }

    /** Anda o lote todo [deltaMs] no tempo (limitado por [deltaPossivel]), mantendo as distâncias. */
    fun mover(p: ProjetoDeVideoDoEstudio, s: SelecaoDoEstudio, deltaMs: Long): ProjetoDeVideoDoEstudio {
        val d = deltaPossivel(p, s, deltaMs)
        if (d == 0L) return p
        val andam = audiosQueAndam(p, s).map { it.id }.toSet()
        return p.copy(
            clipes = p.clipes.map { if (it.id in s.clipes) it.copy(posicaoMs = it.posicaoMs + d) else it },
            audios = p.audios.map { if (it.id in andam) it.copy(posicaoMs = it.posicaoMs + d) else it },
        )
    }

    /** Exclui o lote; com [ima], cada clipe tirado puxa os seguintes da trilha dele. */
    fun excluir(p: ProjetoDeVideoDoEstudio, s: SelecaoDoEstudio, ima: Boolean): ProjetoDeVideoDoEstudio {
        var r = p
        // Do fim para o começo: puxar um não mexe na posição dos que ainda vão sair antes dele.
        p.clipes.filter { it.id in s.clipes }.sortedByDescending { it.posicaoMs }.forEach { c ->
            val i = r.clipes.indexOfFirst { it.id == c.id }
            if (i >= 0) r = E.remover(r, i, ima)
        }
        return r.copy(audios = r.audios.filter { it.id !in s.audios })
    }

    /** Divide na agulha tudo o que está marcado e passa por ela. [novoId] dá um id novo a cada pedaço. */
    fun dividir(p: ProjetoDeVideoDoEstudio, s: SelecaoDoEstudio, msGlobal: Long, novoId: () -> String): ProjetoDeVideoDoEstudio? {
        var r = p
        var algum = false
        s.clipes.forEach { id ->
            val i = r.clipes.indexOfFirst { it.id == id }
            if (i < 0) return@forEach
            E.dividir(r, msGlobal, novoId(), i)?.let { r = it; algum = true }
        }
        s.audios.forEach { id ->
            val i = r.audios.indexOfFirst { it.id == id }
            val a = r.audios.getOrNull(i) ?: return@forEach
            if (msGlobal <= a.posicaoMs || msGlobal >= a.fimNaLinhaMs) return@forEach
            EA.dividir(r, i, msGlobal, novoId())?.let { r = it; algum = true }
        }
        return if (algum) r else null
    }

    /**
     * Cópia do lote logo depois do último marcado (mesmas trilhas e distâncias); o que estiver no caminho
     * anda para a frente. Os blocos vinculados aos clipes copiados vêm junto, vinculados às cópias. As
     * cópias dos blocos ficam nas trilhas dos originais (se lá estiver ocupado, a organização das trilhas
     * acha outra).
     * Devolve o projeto e a seleção das cópias.
     */
    fun duplicar(p: ProjetoDeVideoDoEstudio, s: SelecaoDoEstudio, novoId: () -> String): Pair<ProjetoDeVideoDoEstudio, SelecaoDoEstudio> {
        val clipes = p.clipes.filter { it.id in s.clipes }
        val soltos = audiosQueAndam(p, s)
        if (clipes.isEmpty() && soltos.isEmpty()) return p to s
        val inicio = (clipes.map { it.posicaoMs } + soltos.map { it.posicaoMs }).min()
        val fim = (clipes.map { it.fimNaLinhaMs } + soltos.map { it.fimNaLinhaMs }).max()
        val salto = fim - inicio
        val novosIds = clipes.associate { it.id to novoId() }
        val copias = clipes.map { it.copy(id = novosIds.getValue(it.id), posicaoMs = it.posicaoMs + salto) }
        val vinculados = p.audios.filter { it.vinculado && it.clipeVinculado in novosIds }
        val audiosCopiados = soltos.map { it.copy(id = novoId(), posicaoMs = it.posicaoMs + salto, idDoClipe = "") } +
            vinculados.map {
                val novo = novosIds.getValue(it.clipeVinculado)
                it.copy(id = novoId(), posicaoMs = it.posicaoMs + salto, clipeVinculado = novo, idDoClipe = novo)
            }
        // Nas trilhas das cópias, o que começa no fim do lote ou depois anda o tamanho dele (abre espaço).
        val trilhas = copias.map { it.trilha }.toSet()
        val empurrados = p.clipes.map { if (it.trilha in trilhas && it.posicaoMs >= fim) it.copy(posicaoMs = it.posicaoMs + salto) else it }
        var r = p.copy(clipes = empurrados + copias, audios = p.audios + audiosCopiados)
        trilhas.forEach { t -> r = E.assentar(r, t) }
        return r to SelecaoDoEstudio(copias.mapTo(mutableSetOf()) { it.id }, audiosCopiados.filter { !it.vinculado }.mapTo(mutableSetOf()) { it.id })
    }

    /** Som dos clipes marcados: se algum tem som, todos ficam sem; senão, todos voltam a ter. */
    fun alternarSom(p: ProjetoDeVideoDoEstudio, s: SelecaoDoEstudio): ProjetoDeVideoDoEstudio {
        val alvo = p.clipes.filter { it.id in s.clipes && !it.ehImagem }
        if (alvo.isEmpty()) return p
        val tirar = alvo.any { !it.semAudio }
        return p.copy(clipes = p.clipes.map { if (it.id in s.clipes && !it.ehImagem) it.copy(semAudio = tirar) else it })
    }
}
