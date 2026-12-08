package com.chromebrothers.navegador.regras

/**
 * Arrasto da camada do editor: o PNG sai só com a área que tem pixel (sem a sobra transparente),
 * como referência limpa para chat/MCP. Lê linha por linha (ARGB), sem copiar a imagem inteira.
 */
object RecorteDaAreaPintadaDaCamada {
    data class Limites(val esquerda: Int, val topo: Int, val direita: Int, val base: Int) {
        val largura get() = direita - esquerda
        val altura get() = base - topo
    }

    /** Alfa abaixo disso conta como vazio (restos de antisserrilhado quase invisíveis). */
    const val ALFA_MINIMO = 8

    /**
     * Caixa (direita/base exclusivas) dos pixels com alfa ≥ [ALFA_MINIMO]; null se a camada está vazia.
     * [lerLinha] preenche o vetor com os [largura] pixels ARGB da linha y.
     */
    fun limites(largura: Int, altura: Int, lerLinha: (y: Int, linha: IntArray) -> Unit): Limites? {
        if (largura <= 0 || altura <= 0) return null
        val linha = IntArray(largura)
        var esquerda = largura
        var direita = -1
        var topo = -1
        var base = -1
        for (y in 0 until altura) {
            lerLinha(y, linha)
            var primeiro = -1
            var ultimo = -1
            for (x in 0 until largura) {
                if ((linha[x] ushr 24) >= ALFA_MINIMO) {
                    if (primeiro < 0) primeiro = x
                    ultimo = x
                }
            }
            if (primeiro < 0) continue
            if (topo < 0) topo = y
            base = y
            if (primeiro < esquerda) esquerda = primeiro
            if (ultimo > direita) direita = ultimo
        }
        if (topo < 0) return null
        return Limites(esquerda, topo, direita + 1, base + 1)
    }
}
