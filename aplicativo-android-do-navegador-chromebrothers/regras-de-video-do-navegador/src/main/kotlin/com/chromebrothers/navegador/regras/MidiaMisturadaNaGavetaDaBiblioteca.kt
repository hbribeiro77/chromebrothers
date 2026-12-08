package com.chromebrothers.navegador.regras

/**
 * Aba "Mídia" da gaveta: vídeos e imagens numa lista só, do mais novo pro mais antigo,
 * com filtro por tipo (Tudo · Vídeos · Imagens) e por origem.
 */
object MidiaMisturadaNaGavetaDaBiblioteca {
    enum class Tipo { TUDO, VIDEOS, IMAGENS }

    sealed class Item {
        abstract val instante: Long

        data class Video(val item: ItemDaBibliotecaDeVideos) : Item() {
            override val instante get() = item.instante
        }

        data class Imagem(val item: ItemDaBibliotecaDeImagensCapturadas) : Item() {
            override val instante get() = item.instante
        }
    }

    /**
     * Intercala as duas listas pelo instante, sem reordenar cada uma por dentro
     * (a ordem que cada biblioteca já dá é respeitada). Empate: vídeo antes.
     */
    fun misturar(
        videos: List<ItemDaBibliotecaDeVideos>,
        imagens: List<ItemDaBibliotecaDeImagensCapturadas>,
        tipo: Tipo,
        origem: String,
    ): List<Item> {
        val v = if (tipo == Tipo.IMAGENS) emptyList() else FiltroPorOrigemNaBibliotecaDeMidia.filtrarVideos(videos, origem)
        val i = if (tipo == Tipo.VIDEOS) emptyList() else FiltroPorOrigemNaBibliotecaDeMidia.filtrarImagens(imagens, origem)
        val saida = ArrayList<Item>(v.size + i.size)
        var a = 0
        var b = 0
        while (a < v.size || b < i.size) {
            val pegaVideo = b >= i.size || (a < v.size && v[a].instante >= i[b].instante)
            if (pegaVideo) saida += Item.Video(v[a++]) else saida += Item.Imagem(i[b++])
        }
        return saida
    }

    /** Origens presentes (brutas) nos itens que o tipo escolhido mostra, para os chips de origem. */
    fun origens(
        videos: List<ItemDaBibliotecaDeVideos>,
        imagens: List<ItemDaBibliotecaDeImagensCapturadas>,
        tipo: Tipo,
    ): List<String> =
        (if (tipo == Tipo.IMAGENS) emptyList() else videos.map { it.origem }) +
            (if (tipo == Tipo.VIDEOS) emptyList() else imagens.map { it.origem })
}
