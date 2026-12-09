package com.chromebrothers.navegador.regras

/**
 * Teto de cartas na grade do Visualizador (imagens + vídeos). As miniaturas carregam conforme a
 * rolagem, então o teto só protege de pastas absurdas. O resto do aparelho tem teto próprio, para
 * a galeria inteira não empurrar o que é do ChromeBrothers para fora da lista.
 */
object LimiteDeItensExibidosNoVisualizadorDeMidiaNaColecao {
    /** Itens do ChromeBrothers (baixados, gerados, Estúdio, capturas, Galeria/ChromeBrothers). */
    const val LIMITE: Int = 5000

    /** Itens do resto do aparelho (filtro "Aparelho"). */
    const val LIMITE_DO_APARELHO: Int = 3000

    const val LIMITE_TOTAL: Int = LIMITE + LIMITE_DO_APARELHO

    /** Miniaturas aquecidas na memória logo ao listar (as demais vêm quando a carta aparece). */
    const val MINIATURAS_PRE_CARREGADAS: Int = 300
}
