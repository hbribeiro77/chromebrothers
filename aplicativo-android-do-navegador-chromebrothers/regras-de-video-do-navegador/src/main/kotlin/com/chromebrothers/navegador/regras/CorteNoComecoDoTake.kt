package com.chromebrothers.navegador.regras

/**
 * "Continua e corta": o take começa continuando o plano anterior e depois corta. Aqui se acha o corte
 * pela diferença entre quadros seguidos do começo do vídeo: o maior salto, se ele se destaca do resto.
 */
object CorteNoComecoDoTake {
    /** Até onde procurar o corte. */
    const val PROCURAR_ATE_MS = 3_000L

    /** Intervalo entre os quadros comparados. */
    const val PASSO_MS = 100L

    /** Diferença mínima (0–255, média por pixel em tons de cinza) para contar como corte. */
    const val DIFERENCA_MINIMA = 22.0

    /** Quantas vezes maior que a diferença típica (a mediana) o salto precisa ser. */
    const val DESTAQUE = 3.0

    /**
     * [tempos]: o tempo de cada quadro; [diferencas][i]: diferença entre o quadro i e o i+1.
     * Devolve o tempo do primeiro quadro depois do corte, ou null se nenhum salto se destaca.
     */
    fun escolher(tempos: List<Long>, diferencas: List<Double>): Long? {
        if (diferencas.isEmpty() || tempos.size < diferencas.size + 1) return null
        val i = diferencas.indices.maxByOrNull { diferencas[it] } ?: return null
        val maior = diferencas[i]
        val outras = diferencas.filterIndexed { k, _ -> k != i }.sorted()
        val mediana = if (outras.isEmpty()) 0.0 else outras[outras.size / 2]
        if (maior < DIFERENCA_MINIMA || maior < mediana * DESTAQUE) return null
        return tempos[i + 1]
    }

    /** Onde o take passa a valer: o corte achado, ou o tempo pedido de continuação; nunca deixa o take curto demais. */
    fun inicio(corteMs: Long?, duracaoMs: Long): Long {
        val pedido = corteMs ?: LigacaoEntreOsPlanos.CONTINUACAO_ANTES_DO_CORTE_MS
        return pedido.coerceIn(0L, (duracaoMs - 1_000L).coerceAtLeast(0L))
    }
}
