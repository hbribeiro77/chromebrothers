package com.chromebrothers.navegador.regras

/**
 * De onde veio cada item da grade do Visualizador de mídia (o filtro de origem da barra).
 * "Tudo" junta o que passou pelo ChromeBrothers; o resto do aparelho só aparece em [APARELHO].
 */
enum class OrigemDaMidiaNoVisualizadorDeMidia(val chave: String, val rotulo: String) {
    TUDO("tudo", "Todas"),
    BAIXADOS("baixados", "Baixados"),
    GERADOS("gerados", "Gerados"),
    ESTUDIO("estudio", "Estúdio"),
    CAPTURAS("capturas", "Capturas"),
    GALERIA("galeria", "Galeria"),
    APARELHO("aparelho", "Aparelho"),
    ;

    /** Item da categoria [categoria] entra quando este filtro está ativo? */
    fun aceita(categoria: String): Boolean {
        val dele = daChave(categoria)
        return if (this == TUDO) dele != APARELHO else dele == this
    }

    companion object {
        fun daChave(chave: String?): OrigemDaMidiaNoVisualizadorDeMidia =
            entries.firstOrNull { it.chave == chave?.trim()?.lowercase() } ?: TUDO

        /** Vídeo da pasta interna (nome `<origem>-<uuid>.mp4`): exportação do Estúdio ou geração via MCP. */
        fun doVideoInterno(nomeDoArquivo: String): OrigemDaMidiaNoVisualizadorDeMidia =
            if (nomeDoArquivo.lowercase().startsWith(OrigemDaMidiaNaBibliotecaDoNavegador.ESTUDIO + "-")) ESTUDIO else GERADOS

        /**
         * Imagem da pasta interna das capturas (gerações MCP e quadros capturados dividem a pasta).
         * [origemNaBiblioteca] é null quando o item já saiu da biblioteca (passou dos recentes). Aí não há
         * como saber pelo arquivo; na prática quase tudo nessa pasta é geração (a captura costuma ir também
         * para a Galeria), então conta como [GERADOS].
         */
        fun daImagemInterna(origemNaBiblioteca: String?): OrigemDaMidiaNoVisualizadorDeMidia {
            if (origemNaBiblioteca == null) return GERADOS
            val origem = OrigemDaMidiaNaBibliotecaDoNavegador.parse(origemNaBiblioteca)
            return when {
                origem == OrigemDaMidiaNaBibliotecaDoNavegador.ESTUDIO -> ESTUDIO
                origem in ORIGENS_GERADAS -> GERADOS
                else -> CAPTURAS
            }
        }

        /**
         * Arquivo do MediaStore pelo RELATIVE_PATH: Download/ChromeBrothers → [BAIXADOS];
         * Pictures|Movies/ChromeBrothers → [GALERIA]; cópia oculta da área de transferência → null (fica de fora);
         * qualquer outro lugar → [APARELHO].
         */
        fun doCaminhoNoAparelho(caminhoRelativo: String): OrigemDaMidiaNoVisualizadorDeMidia? {
            val c = caminhoRelativo.replace('\\', '/').trim().trimStart('/').lowercase()
            if (c.contains("area-de-transferencia")) return null
            val partes = c.split('/').filter { it.isNotEmpty() }
            val doChromeBrothers = partes.size >= 2 && partes[1] == "chromebrothers"
            if (!doChromeBrothers) return APARELHO
            return when (partes[0]) {
                "download" -> BAIXADOS
                "pictures", "movies", "dcim" -> GALERIA
                else -> APARELHO
            }
        }

        private val ORIGENS_GERADAS = setOf(
            OrigemDaMidiaNaBibliotecaDoNavegador.HIGGSFIELD,
            OrigemDaMidiaNaBibliotecaDoNavegador.SJINN,
            OrigemDaMidiaNaBibliotecaDoNavegador.TOPVIEW,
            OrigemDaMidiaNaBibliotecaDoNavegador.VIVIX,
            OrigemDaMidiaNaBibliotecaDoNavegador.MAGNIFIC,
        )
    }
}
