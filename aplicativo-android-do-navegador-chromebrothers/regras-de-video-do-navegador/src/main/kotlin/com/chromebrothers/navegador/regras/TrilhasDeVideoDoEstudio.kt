package com.chromebrothers.navegador.regras

import kotlin.math.roundToLong

/** Uma trilha de vídeo. A de cima cobre as de baixo; escondida, não aparece; muda, os clipes dela não soam. */
data class TrilhaDeVideo(
    val id: String,
    val nome: String,
    val visivel: Boolean = true,
    val mudo: Boolean = false,
    val volume: Float = 1f,
)

/** As trilhas de vídeo (todas iguais) e o que o vídeo final mostra e toca a partir delas. */
object TrilhasDeVideoDoEstudio {
    private val E = EdicaoDoProjetoDeVideoDoEstudio

    private fun novoId(usados: Collection<String>): String {
        var n = 1
        while ("v$n" in usados) n++
        return "v$n"
    }

    /** "Vídeo N" com o menor N livre (a partir de [preferido]). */
    fun nomeLivre(trilhas: List<TrilhaDeVideo>, preferido: Int = 1): String {
        val usados = trilhas.map { it.nome }.toSet()
        var n = preferido
        while ("Vídeo $n" in usados) n++
        return "Vídeo $n"
    }

    /**
     * Deixa o projeto consistente: ao menos uma trilha; clipe sem trilha conhecida vai para a de baixo; e,
     * em cada trilha, ninguém por cima de ninguém (quem bate anda para a frente).
     */
    fun organizar(p: ProjetoDeVideoDoEstudio): ProjetoDeVideoDoEstudio {
        var trilhas = p.trilhasDeVideo.distinctBy { it.id }
        if (trilhas.isEmpty()) trilhas = listOf(TrilhaDeVideo(novoId(emptyList()), nomeLivre(emptyList())))
        val ids = trilhas.map { it.id }.toSet()
        val baixo = trilhas.last().id
        var r = p.copy(
            trilhasDeVideo = trilhas,
            clipes = p.clipes.map { if (it.trilha in ids) it else it.copy(trilha = baixo) },
        )
        trilhas.forEach { r = E.assentar(r, it.id) }
        return if (r == p) p else r
    }

    fun trilha(p: ProjetoDeVideoDoEstudio, id: String) = p.trilhasDeVideo.firstOrNull { it.id == id }

    /** A de baixo (onde os clipes entram por padrão). */
    fun daBase(p: ProjetoDeVideoDoEstudio): String = p.trilhasDeVideo.lastOrNull()?.id ?: novoId(emptyList())

    private fun sobrepoe(a: ClipeDoProjetoDeVideo, b: ClipeDoProjetoDeVideo) =
        a.posicaoMs < b.fimNaLinhaMs && b.posicaoMs < a.fimNaLinhaMs

    /** [c] cabe na trilha [id] sem bater em outro clipe dela ([semOId] = ele mesmo, que está saindo)? */
    fun cabe(p: ProjetoDeVideoDoEstudio, id: String, c: ClipeDoProjetoDeVideo, semOId: String = c.id): Boolean =
        p.clipes.none { it.id != semOId && it.trilha == id && sobrepoe(it, c) }

    /** Trilha nova e vazia logo acima de [acimaDe] (null: no topo). Devolve o projeto e o id. */
    fun criarTrilha(p: ProjetoDeVideoDoEstudio, acimaDe: String? = null): Pair<ProjetoDeVideoDoEstudio, String> {
        val o = organizar(p)
        val nova = TrilhaDeVideo(novoId(o.trilhasDeVideo.map { it.id }), nomeLivre(o.trilhasDeVideo))
        val lugar = o.trilhasDeVideo.indexOfFirst { it.id == acimaDe }.coerceAtLeast(0)
        return o.copy(trilhasDeVideo = o.trilhasDeVideo.toMutableList().apply { add(lugar, nova) }) to nova.id
    }

    /**
     * Onde [c] entra se for solto na trilha [id]: nela, se couber; senão numa nova logo acima dela (null
     * [id]: nova no topo). Devolve o projeto (com a trilha nova, se for o caso) e o id.
     */
    fun lugarPara(p: ProjetoDeVideoDoEstudio, id: String?, c: ClipeDoProjetoDeVideo, semOId: String = c.id): Pair<ProjetoDeVideoDoEstudio, String> =
        if (id != null && trilha(p, id) != null && cabe(p, id, c, semOId)) p to id else criarTrilha(p, acimaDe = id)

    /** Tira a trilha e os clipes dela. */
    fun excluirTrilha(p: ProjetoDeVideoDoEstudio, id: String): ProjetoDeVideoDoEstudio =
        organizar(p.copy(trilhasDeVideo = p.trilhasDeVideo.filter { it.id != id }, clipes = p.clipes.filter { it.trilha != id }))

    private fun mudar(p: ProjetoDeVideoDoEstudio, id: String, f: (TrilhaDeVideo) -> TrilhaDeVideo) =
        p.copy(trilhasDeVideo = p.trilhasDeVideo.map { if (it.id == id) f(it) else it })

    fun alternarVisivel(p: ProjetoDeVideoDoEstudio, id: String) = mudar(p, id) { it.copy(visivel = !it.visivel) }
    fun alternarMudo(p: ProjetoDeVideoDoEstudio, id: String) = mudar(p, id) { it.copy(mudo = !it.mudo) }
    fun definirVolume(p: ProjetoDeVideoDoEstudio, id: String, v: Float) = mudar(p, id) {
        it.copy(volume = v.coerceIn(EdicaoDosAudiosDoProjetoDeVideo.VOLUMES.first(), EdicaoDosAudiosDoProjetoDeVideo.VOLUMES.last()))
    }
    fun renomear(p: ProjetoDeVideoDoEstudio, id: String, nome: String) =
        if (nome.isBlank()) p else mudar(p, id) { it.copy(nome = nome.trim()) }

    fun blocosNaTrilha(p: ProjetoDeVideoDoEstudio, id: String) = p.clipes.count { it.trilha == id }

    /** Linha (índice em trilhasDeVideo, 0 = a de cima) de cada clipe. */
    fun linhaDosClipes(p: ProjetoDeVideoDoEstudio): List<Int> {
        val ordem = p.trilhasDeVideo.map { it.id }
        return p.clipes.map { c -> ordem.indexOf(c.trilha).let { if (it < 0) ordem.lastIndex else it } }
    }

    /** [clipe] já recortado no trecho que aparece; null: nada visível em nenhuma trilha (tela preta). */
    data class Segmento(val clipe: ClipeDoProjetoDeVideo?, val inicioNaLinhaMs: Long, val fimNaLinhaMs: Long)

    /**
     * O vídeo final como uma sequência só, do 0 ao fim: em cada trecho, o clipe da trilha visível mais
     * alta que tem algo ali (tela cheia); onde não há nada, preto. Pedaços seguidos do mesmo clipe se juntam.
     */
    fun achatar(p0: ProjetoDeVideoDoEstudio): List<Segmento> {
        val p = organizar(p0)
        val total = E.duracaoTotalMs(p)
        if (total <= 0) return emptyList()
        val ordem = p.trilhasDeVideo.filter { it.visivel }.map { it.id }
        val visiveis = p.clipes.filter { it.trilha in ordem }.sortedBy { ordem.indexOf(it.trilha) }
        val bordas = sortedSetOf(0L, total)
        visiveis.forEach { bordas += it.posicaoMs; bordas += it.fimNaLinhaMs }
        val lista = bordas.filter { it in 0..total }
        val segmentos = mutableListOf<Segmento>()
        for (k in 0 until lista.size - 1) {
            val a = lista[k]
            val b = lista[k + 1]
            if (b <= a) continue
            val c = visiveis.firstOrNull { a >= it.posicaoMs && a < it.fimNaLinhaMs }
            val seg = if (c == null) Segmento(null, a, b) else {
                val ini = c.inicioMs + ((a - c.posicaoMs) * c.velocidade.toDouble()).roundToLong()
                val fim = c.inicioMs + ((b - c.posicaoMs) * c.velocidade.toDouble()).roundToLong()
                Segmento(c.copy(inicioMs = ini, fimMs = fim.coerceAtMost(c.fimMs)), a, b)
            }
            val ultimo = segmentos.lastOrNull()
            val juntar = ultimo != null && when {
                ultimo.clipe == null -> seg.clipe == null
                seg.clipe == null -> false
                else -> ultimo.clipe.id == seg.clipe.id && ultimo.clipe.fimMs == seg.clipe.inicioMs
            }
            if (juntar && ultimo != null) {
                segmentos[segmentos.lastIndex] = ultimo.copy(
                    clipe = ultimo.clipe?.copy(fimMs = seg.clipe!!.fimMs),
                    fimNaLinhaMs = b,
                )
            } else {
                segmentos += seg
            }
        }
        return segmentos
    }

    sealed class PedacoDeSom {
        data class Silencio(val duracaoMs: Long) : PedacoDeSom()
        data class Trecho(val clipe: ClipeDoProjetoDeVideo) : PedacoDeSom()
    }

    /**
     * O som de cada trilha de vídeo que não está muda e tem clipe com som: silêncio até cada clipe e o
     * trecho dele. (Esconder a trilha não tira o som: para isso há o mudo.)
     */
    fun sons(p0: ProjetoDeVideoDoEstudio): List<Pair<TrilhaDeVideo, List<PedacoDeSom>>> {
        val p = organizar(p0)
        return p.trilhasDeVideo.filter { !it.mudo && it.volume > 0f }.mapNotNull { t ->
            val comSom = p.clipes.filter { it.trilha == t.id && !it.semAudio && !it.ehImagem }.sortedBy { it.posicaoMs }
            if (comSom.isEmpty()) return@mapNotNull null
            val pedacos = mutableListOf<PedacoDeSom>()
            var cursor = 0L
            comSom.forEach { c ->
                if (c.posicaoMs > cursor) pedacos += PedacoDeSom.Silencio(c.posicaoMs - cursor)
                pedacos += PedacoDeSom.Trecho(c)
                cursor = maxOf(cursor, c.fimNaLinhaMs)
            }
            t to pedacos
        }
    }
}
