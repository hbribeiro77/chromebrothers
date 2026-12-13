package com.chromebrothers.navegador.regras

/** Uma trilha de áudio da linha do tempo: o lugar fixo dos blocos, com nome, mudo e volume próprios. */
data class TrilhaDeAudio(
    val id: String,
    val nome: String,
    val mudo: Boolean = false,
    val volume: Float = 1f,
    /** Grupo a que pertence ("" = solta). */
    val grupo: String = "",
)

/** Trilhas que andam juntas (ex.: a separação em original, voz, efeitos e música). Recolhido, vira uma linha só. */
data class GrupoDeTrilhas(
    val id: String,
    val nome: String,
    val mudo: Boolean = false,
    val volume: Float = 1f,
    val expandido: Boolean = true,
)

/** A trilha dos clipes. Escondida, a imagem sai preta; muda, os clipes perdem o som. */
data class TrilhaDeVideo(
    val visivel: Boolean = true,
    val mudo: Boolean = false,
    val volume: Float = 1f,
)

object TrilhasDoProjetoDeVideoDoEstudio {
    /** Uma linha abaixo da do vídeo, de cima para baixo. */
    sealed class Linha {
        data class Trilha(val id: String, val noGrupo: Boolean) : Linha()
        data class Grupo(val id: String) : Linha()
    }

    /** Nomes que a separação de sons põe na frente do título ("Voz · …") e viram o nome da trilha. */
    private val NOMES_DA_SEPARACAO = listOf("Original", "Voz", "Efeitos", "Música", "Fundo", "Sem música")

    private fun sobrepoe(a: AudioDoProjetoDeVideo, b: AudioDoProjetoDeVideo) =
        a.posicaoMs < b.fimNaLinhaMs && b.posicaoMs < a.fimNaLinhaMs

    private fun novoId(prefixo: String, usados: Collection<String>): String {
        var n = usados.size + 1
        while ("$prefixo$n" in usados) n++
        return "$prefixo$n"
    }

    /** Nome para a trilha nova de [a]: o tipo da separação, se ele tiver um; senão "Áudio N". */
    fun nomePara(a: AudioDoProjetoDeVideo, trilhas: List<TrilhaDeAudio>): String =
        NOMES_DA_SEPARACAO.firstOrNull { a.titulo.startsWith("$it · ") }
            ?: "Áudio ${trilhas.count { it.grupo.isEmpty() } + 1}"

    /**
     * Deixa o projeto em ordem: cada bloco numa trilha que existe, sem bater em outro bloco dela. Quem
     * não tem trilha (ou bateria) vai para a primeira trilha solta que estiver livre, ou para uma nova.
     * Trilhas vazias e grupos vazios somem; as trilhas de um grupo ficam juntas.
     */
    fun organizar(p: ProjetoDeVideoDoEstudio): ProjetoDeVideoDoEstudio {
        val trilhas = p.trilhasDeAudio.toMutableList()
        val ocupado = LinkedHashMap<String, MutableList<AudioDoProjetoDeVideo>>()
        fun livre(id: String, a: AudioDoProjetoDeVideo) = ocupado[id]?.none { sobrepoe(it, a) } ?: true
        val audios = p.audios.toMutableList()
        val pendentes = mutableListOf<Int>()
        p.audios.forEachIndexed { i, a ->
            if (trilhas.any { it.id == a.trilha } && livre(a.trilha, a)) {
                ocupado.getOrPut(a.trilha) { mutableListOf() } += a
            } else {
                pendentes += i
            }
        }
        pendentes.sortedWith(compareBy({ p.audios[it].posicaoMs }, { it })).forEach { i ->
            val a = p.audios[i]
            val alvo = trilhas.firstOrNull { it.grupo.isEmpty() && livre(it.id, a) }
                ?: TrilhaDeAudio(novoId("t", trilhas.map { it.id }), nomePara(a, trilhas)).also { trilhas += it }
            ocupado.getOrPut(alvo.id) { mutableListOf() } += a
            audios[i] = a.copy(trilha = alvo.id)
        }
        val restantes = trilhas.filter { !ocupado[it.id].isNullOrEmpty() }
        val grupos = p.grupos.filter { g -> restantes.any { it.grupo == g.id } }
        val ordenadas = mutableListOf<TrilhaDeAudio>()
        restantes.forEach { t ->
            if (t in ordenadas) return@forEach
            if (t.grupo.isEmpty() || grupos.none { it.id == t.grupo }) {
                ordenadas += if (t.grupo.isEmpty()) t else t.copy(grupo = "")
            } else {
                ordenadas += restantes.filter { it.grupo == t.grupo }
            }
        }
        val r = p.copy(audios = audios, trilhasDeAudio = ordenadas, grupos = grupos)
        return if (r == p) p else r
    }

    /** As linhas de áudio na tela: trilha solta, grupo (com as trilhas dele embaixo, se expandido). */
    fun linhas(p: ProjetoDeVideoDoEstudio): List<Linha> {
        val o = organizar(p)
        val linhas = mutableListOf<Linha>()
        val vistos = mutableSetOf<String>()
        o.trilhasDeAudio.forEach { t ->
            val g = o.grupos.firstOrNull { it.id == t.grupo }
            when {
                g == null -> linhas += Linha.Trilha(t.id, noGrupo = false)
                vistos.add(g.id) -> {
                    linhas += Linha.Grupo(g.id)
                    if (g.expandido) o.trilhasDeAudio.filter { it.grupo == g.id }.forEach { linhas += Linha.Trilha(it.id, noGrupo = true) }
                }
            }
        }
        return linhas
    }

    /** Em que linha (de [linhas]) cada bloco aparece: a da trilha dele, ou a do grupo recolhido. */
    fun linhaDosBlocos(p: ProjetoDeVideoDoEstudio): List<Int> {
        val o = organizar(p)
        val linhas = linhas(o)
        return o.audios.map { a ->
            val porTrilha = linhas.indexOfFirst { it is Linha.Trilha && it.id == a.trilha }
            if (porTrilha >= 0) return@map porTrilha
            val grupo = o.trilhasDeAudio.firstOrNull { it.id == a.trilha }?.grupo.orEmpty()
            linhas.indexOfFirst { it is Linha.Grupo && it.id == grupo }.coerceAtLeast(0)
        }
    }

    /** Volume com que o bloco toca: o dele × o da trilha × o do grupo; 0 se a trilha ou o grupo está mudo. */
    fun volumeEfetivo(p: ProjetoDeVideoDoEstudio, a: AudioDoProjetoDeVideo): Float {
        val t = p.trilhasDeAudio.firstOrNull { it.id == a.trilha } ?: return a.volume
        val g = p.grupos.firstOrNull { it.id == t.grupo }
        if (t.mudo || g?.mudo == true) return 0f
        return a.volume * t.volume * (g?.volume ?: 1f)
    }

    fun trilha(p: ProjetoDeVideoDoEstudio, id: String) = p.trilhasDeAudio.firstOrNull { it.id == id }
    fun grupo(p: ProjetoDeVideoDoEstudio, id: String) = p.grupos.firstOrNull { it.id == id }

    private fun mudarTrilha(p: ProjetoDeVideoDoEstudio, id: String, f: (TrilhaDeAudio) -> TrilhaDeAudio) =
        p.copy(trilhasDeAudio = p.trilhasDeAudio.map { if (it.id == id) f(it) else it })

    private fun mudarGrupo(p: ProjetoDeVideoDoEstudio, id: String, f: (GrupoDeTrilhas) -> GrupoDeTrilhas) =
        p.copy(grupos = p.grupos.map { if (it.id == id) f(it) else it })

    private fun volumeValido(v: Float) =
        v.coerceIn(EdicaoDosAudiosDoProjetoDeVideo.VOLUMES.first(), EdicaoDosAudiosDoProjetoDeVideo.VOLUMES.last())

    fun alternarMudoDaTrilha(p: ProjetoDeVideoDoEstudio, id: String) = mudarTrilha(p, id) { it.copy(mudo = !it.mudo) }
    fun definirVolumeDaTrilha(p: ProjetoDeVideoDoEstudio, id: String, v: Float) = mudarTrilha(p, id) { it.copy(volume = volumeValido(v)) }
    fun renomearTrilha(p: ProjetoDeVideoDoEstudio, id: String, nome: String) =
        if (nome.isBlank()) p else mudarTrilha(p, id) { it.copy(nome = nome.trim()) }

    fun alternarMudoDoGrupo(p: ProjetoDeVideoDoEstudio, id: String) = mudarGrupo(p, id) { it.copy(mudo = !it.mudo) }
    fun definirVolumeDoGrupo(p: ProjetoDeVideoDoEstudio, id: String, v: Float) = mudarGrupo(p, id) { it.copy(volume = volumeValido(v)) }
    fun alternarGrupoExpandido(p: ProjetoDeVideoDoEstudio, id: String) = mudarGrupo(p, id) { it.copy(expandido = !it.expandido) }
    fun renomearGrupo(p: ProjetoDeVideoDoEstudio, id: String, nome: String) =
        if (nome.isBlank()) p else mudarGrupo(p, id) { it.copy(nome = nome.trim()) }

    fun alternarVideoVisivel(p: ProjetoDeVideoDoEstudio) = p.copy(trilhaDeVideo = p.trilhaDeVideo.copy(visivel = !p.trilhaDeVideo.visivel))
    fun alternarVideoMudo(p: ProjetoDeVideoDoEstudio) = p.copy(trilhaDeVideo = p.trilhaDeVideo.copy(mudo = !p.trilhaDeVideo.mudo))
    fun definirVolumeDoVideo(p: ProjetoDeVideoDoEstudio, v: Float) = p.copy(trilhaDeVideo = p.trilhaDeVideo.copy(volume = volumeValido(v)))

    /**
     * Troca o bloco [indice] pelos [blocos] separados dele, cada um numa trilha nova (nome = primeiro do par),
     * todas num grupo novo ([nomeDoGrupo], expandido), no lugar da trilha do bloco.
     */
    fun agruparSeparacao(
        p: ProjetoDeVideoDoEstudio,
        indice: Int,
        nomeDoGrupo: String,
        blocos: List<Pair<String, AudioDoProjetoDeVideo>>,
    ): ProjetoDeVideoDoEstudio {
        val o = organizar(p)
        if (indice !in o.audios.indices || blocos.isEmpty()) return o
        val lugar = o.trilhasDeAudio.indexOfFirst { it.id == o.audios[indice].trilha }.let { if (it < 0) o.trilhasDeAudio.size else it }
        val idDoGrupo = novoId("g", o.grupos.map { it.id })
        val ids = o.trilhasDeAudio.map { it.id }.toMutableList()
        val novas = blocos.map { (nome, _) ->
            TrilhaDeAudio(novoId("t", ids), nome, grupo = idDoGrupo).also { ids += it.id }
        }
        val novosBlocos = blocos.mapIndexed { i, (_, a) -> a.copy(trilha = novas[i].id) }
        val audios = o.audios.toMutableList().apply { removeAt(indice); addAll(indice, novosBlocos) }
        val trilhas = o.trilhasDeAudio.toMutableList().apply { addAll(lugar, novas) }
        return organizar(
            o.copy(audios = audios, trilhasDeAudio = trilhas, grupos = o.grupos + GrupoDeTrilhas(idDoGrupo, nomeDoGrupo)),
        )
    }

    /**
     * Projeto de antes das trilhas: cada bloco tinha só um número de faixa ([dicas], -1 = nenhuma). Monta
     * as trilhas a partir dele; a separação em original/voz/efeitos/música vira um grupo.
     */
    fun migrarDasFaixasAntigas(p: ProjetoDeVideoDoEstudio, dicas: List<Int>): ProjetoDeVideoDoEstudio {
        if (p.audios.isEmpty()) return p
        val faixaDe = IntArray(p.audios.size) { -1 }
        val ocupadas = mutableListOf<MutableList<AudioDoProjetoDeVideo>>()
        fun livre(f: Int, a: AudioDoProjetoDeVideo) = ocupadas.getOrNull(f)?.none { sobrepoe(it, a) } ?: true
        fun por(i: Int, f: Int) {
            while (ocupadas.size <= f) ocupadas += mutableListOf<AudioDoProjetoDeVideo>()
            ocupadas[f] += p.audios[i]
            faixaDe[i] = f
        }
        p.audios.indices.filter { dicas.getOrElse(it) { -1 } >= 0 }.forEach { i -> if (livre(dicas[i], p.audios[i])) por(i, dicas[i]) }
        p.audios.indices.filter { faixaDe[it] < 0 }.sortedWith(compareBy({ p.audios[it].posicaoMs }, { it })).forEach { i ->
            var f = 0
            while (!livre(f, p.audios[i])) f++
            por(i, f)
        }
        val usadas = faixaDe.toSortedSet().toList()
        val trilhas = mutableListOf<TrilhaDeAudio>()
        usadas.forEach { f ->
            val doBloco = p.audios[faixaDe.indexOfFirst { it == f }]
            trilhas += TrilhaDeAudio("t${trilhas.size + 1}", nomePara(doBloco, trilhas))
        }
        val audios = p.audios.mapIndexed { i, a -> a.copy(trilha = trilhas[usadas.indexOf(faixaDe[i])].id) }
        val separacao = listOf("Original", "Voz", "Efeitos", "Música")
        val doGrupo = trilhas.filter { it.nome in separacao }
        val comGrupo = if (doGrupo.map { it.nome }.toSet() == separacao.toSet()) {
            val g = GrupoDeTrilhas("g1", "Áudio separado")
            p.copy(audios = audios, trilhasDeAudio = trilhas.map { if (it in doGrupo) it.copy(grupo = g.id) else it }, grupos = listOf(g))
        } else {
            p.copy(audios = audios, trilhasDeAudio = trilhas)
        }
        return organizar(comGrupo)
    }
}
