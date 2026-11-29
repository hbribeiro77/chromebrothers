package com.chromebrothers.navegador.regras

/** Um favorito: página (com [endereco]) ou pasta (sem). [pai] null = raiz. */
data class Favorito(
    val id: String,
    val titulo: String,
    val endereco: String?,
    val pai: String?,
    val criadoEmMs: Long,
) {
    val ehPasta: Boolean get() = endereco == null
}

/**
 * Favoritos com pastas (imutável: cada mudança devolve uma coleção nova). Separado dos atalhos
 * fixados da página inicial, que seguem como estão.
 */
class FavoritosDoNavegador(val itens: List<Favorito> = emptyList()) {
    private val porId = itens.associateBy { it.id }

    fun item(id: String?): Favorito? = id?.let { porId[it] }

    /** Pastas primeiro (por nome), depois páginas (as mais novas primeiro). */
    fun filhos(pai: String?): List<Favorito> {
        val daqui = itens.filter { it.pai == pai }
        return daqui.filter { it.ehPasta }.sortedBy { it.titulo.lowercase() } +
            daqui.filterNot { it.ehPasta }.sortedByDescending { it.criadoEmMs }
    }

    fun pastas(): List<Favorito> = itens.filter { it.ehPasta }

    /** Páginas dentro da pasta, contando as subpastas. */
    fun quantidadeDentro(pasta: String): Int =
        itens.count { !it.ehPasta && descendeDe(it.id, pasta) }

    fun doEndereco(endereco: String): Favorito? {
        val chave = normalizar(endereco)
        return itens.firstOrNull { !it.ehPasta && normalizar(it.endereco.orEmpty()) == chave }
    }

    /** Da raiz até a pasta (sem incluir a raiz): para o caminho no topo da tela. */
    fun caminho(pasta: String?): List<Favorito> {
        val saida = mutableListOf<Favorito>()
        var atual = item(pasta)
        val vistos = mutableSetOf<String>()
        while (atual != null && vistos.add(atual.id)) {
            saida.add(0, atual)
            atual = item(atual.pai)
        }
        return saida
    }

    /** Páginas cujo título ou endereço contém todos os termos (sem diferenciar maiúsculas). */
    fun buscar(termo: String): List<Favorito> {
        val termos = termo.trim().lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (termos.isEmpty()) return emptyList()
        return itens
            .filter { !it.ehPasta && termos.all { t -> (it.titulo + " " + it.endereco).lowercase().contains(t) } }
            .sortedByDescending { it.criadoEmMs }
    }

    /** Página já salva: devolve a coleção como está. */
    fun adicionarPagina(id: String, titulo: String, endereco: String, pai: String?, agoraMs: Long): FavoritosDoNavegador {
        if (doEndereco(endereco) != null) return this
        val nome = titulo.trim().ifBlank { endereco }
        return FavoritosDoNavegador(itens + Favorito(id, nome, endereco.trim(), pastaValida(pai), agoraMs))
    }

    fun criarPasta(id: String, titulo: String, pai: String?, agoraMs: Long): FavoritosDoNavegador {
        val nome = titulo.trim().ifBlank { "Nova pasta" }
        return FavoritosDoNavegador(itens + Favorito(id, nome, null, pastaValida(pai), agoraMs))
    }

    /** [endereco] é ignorado em pastas; vazio mantém o atual. */
    fun editar(id: String, titulo: String, endereco: String? = null): FavoritosDoNavegador =
        FavoritosDoNavegador(
            itens.map { item ->
                if (item.id != id) return@map item
                item.copy(
                    titulo = titulo.trim().ifBlank { item.titulo },
                    endereco = if (item.ehPasta) null else endereco?.trim()?.ifBlank { null } ?: item.endereco,
                )
            },
        )

    /** Pasta não vai para dentro de si mesma nem de uma subpasta sua. */
    fun mover(id: String, novoPai: String?): FavoritosDoNavegador {
        val destino = pastaValida(novoPai)
        if (destino == id || (destino != null && descendeDe(destino, id))) return this
        return FavoritosDoNavegador(itens.map { if (it.id == id) it.copy(pai = destino) else it })
    }

    /** Apaga o item e, se for pasta, tudo o que está dentro. */
    fun apagar(id: String): FavoritosDoNavegador =
        FavoritosDoNavegador(itens.filterNot { it.id == id || descendeDe(it.id, id) })

    private fun pastaValida(pai: String?): String? = item(pai)?.takeIf { it.ehPasta }?.id

    private fun descendeDe(id: String, ancestral: String): Boolean {
        var atual = item(id)?.pai
        val vistos = mutableSetOf<String>()
        while (atual != null && vistos.add(atual)) {
            if (atual == ancestral) return true
            atual = item(atual)?.pai
        }
        return false
    }

    companion object {
        /** "https://www.Exemplo.com/a/" e "exemplo.com/a" são o mesmo favorito. */
        fun normalizar(endereco: String): String {
            val baixo = endereco.trim().lowercase().substringBefore('#')
            return baixo.substringAfter("://", baixo).removePrefix("www.").removeSuffix("/")
        }
    }
}
