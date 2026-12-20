package com.chromebrothers.navegador.regras

/**
 * Storyboard 3×3 do gerador de imagem: uma imagem em 4K com 9 quadros (3 colunas × 3 linhas).
 *
 * - O prompt pede a grade com bordas finas e **sem texto** (texto gerado por IA sai errado):
 *   as legendas são do app, desenhadas por cima/embaixo de cada quadro.
 * - O recorte é feito no aparelho: [cortes] acha as bordas perto de 1/3 e 2/3 pelo "perfil"
 *   de cada coluna/linha (bordas são faixas claras/escuras e lisas); sem borda clara, corta em terços.
 */
object StoryboardNaGeracaoDeImagem {
    const val QUADROS = 9
    const val LADO = 3
    const val RESOLUCAO = "4k"
    const val LIMITE_DO_TEXTO_DO_QUADRO = 600

    /** O que o usuário escreveu: ideia geral e o texto de cada quadro (pode ficar vazio). */
    data class Pedido(val geral: String, val quadros: List<String>) {
        val quadrosCompletos: List<String> get() = (quadros + List(QUADROS) { "" }).take(QUADROS).map { it.trim() }
    }

    private val POSICOES = listOf(
        "top-left", "top-center", "top-right",
        "middle-left", "center", "middle-right",
        "bottom-left", "bottom-center", "bottom-right",
    )

    /**
     * Prompt para o modelo de imagem. [proporcao] é a da imagem inteira (cada quadro sai com a mesma
     * proporção, já que a grade é 3×3).
     */
    fun prompt(pedido: Pedido, proporcao: String): String {
        val quadros = pedido.quadrosCompletos
        val geral = pedido.geral.trim()
        val p = proporcao.trim().ifBlank { "16:9" }
        return buildString {
            append("A single storyboard sheet: one image divided into a 3x3 grid of 9 equal panels ")
            append("(3 columns, 3 rows), each panel with the same $p aspect ratio as the whole image. ")
            append("Separate the panels with thin, straight, uniform white gutters; no outer frame. ")
            append("Read order: left to right, top to bottom. Keep the same characters, costumes, lighting and visual style in every panel; ")
            append("vary the camera framing like a film storyboard. ")
            append("Do not write any text, captions, numbers, speech bubbles or watermarks inside the image.")
            if (geral.isNotEmpty()) append("\n\nStory and style: ").append(geral)
            val descritos = quadros.withIndex().filter { it.value.isNotEmpty() }
            if (descritos.isNotEmpty()) {
                append("\n\nPanels:")
                for ((i, texto) in descritos) {
                    append("\nPanel ").append(i + 1).append(" (").append(POSICOES[i]).append("): ").append(texto)
                }
            }
        }
    }

    /** Erro antes de gastar crédito (null se dá para gerar). */
    fun validar(pedido: Pedido): String? {
        val quadros = pedido.quadrosCompletos
        if (pedido.geral.isBlank() && quadros.all { it.isBlank() }) return "Escreva a ideia geral ou o texto de algum quadro."
        if (quadros.any { it.length > LIMITE_DO_TEXTO_DO_QUADRO }) return "O texto de um quadro passou de $LIMITE_DO_TEXTO_DO_QUADRO caracteres."
        return null
    }

    /** O modelo aceita 4K? null = a lista do MCP não diz. */
    fun aceita4k(resolucoes: List<String>?): Boolean? =
        resolucoes?.any { it.trim().lowercase() in setOf("4k", "8k") }

    // ---------- recorte ----------

    /** Um quadro, em frações da imagem (0..1). */
    data class Celula(val x: Double, val y: Double, val w: Double, val h: Double)

    /**
     * As duas bordas internas de um eixo. [perfil] tem um valor por coluna (ou linha): quanto maior,
     * mais aquela coluna parece borda (clara e lisa). Procura perto de 1/3 e 2/3 (±[janela] do tamanho).
     * Devolve (início, fim) de cada borda em pixels; sem borda nítida, uma borda de largura 0 no terço.
     */
    fun bordas(perfil: DoubleArray, janela: Double = 0.06): List<IntRange> {
        val n = perfil.size
        if (n < 9) return listOf(n / 3 until n / 3, 2 * n / 3 until 2 * n / 3)
        val media = perfil.average()
        val maximo = perfil.maxOrNull() ?: 0.0
        return listOf(1.0 / 3, 2.0 / 3).map { alvo ->
            val centro = (n * alvo).toInt()
            val raio = (n * janela).toInt().coerceAtLeast(2)
            val de = (centro - raio).coerceAtLeast(1)
            val ate = (centro + raio).coerceAtMost(n - 2)
            var melhor = centro
            for (i in de..ate) if (perfil[i] > perfil[melhor]) melhor = i
            // Borda nítida: bem acima da média do eixo.
            val limiar = media + (maximo - media) * 0.6
            if (perfil[melhor] < limiar || maximo - media < 0.05) return@map centro until centro
            var ini = melhor
            var fim = melhor
            while (ini - 1 >= de && perfil[ini - 1] >= limiar) ini--
            while (fim + 1 <= ate && perfil[fim + 1] >= limiar) fim++
            ini..fim
        }
    }

    /** Os 9 quadros, sem as bordas, a partir das bordas de cada eixo. */
    fun celulas(largura: Int, altura: Int, bordasX: List<IntRange>, bordasY: List<IntRange>): List<Celula> {
        fun faixas(n: Int, b: List<IntRange>): List<Pair<Int, Int>> {
            fun fim(r: IntRange) = if (r.isEmpty()) r.first else r.last + 1
            return listOf(0 to b[0].first, fim(b[0]) to b[1].first, fim(b[1]) to n)
        }
        val xs = faixas(largura, bordasX)
        val ys = faixas(altura, bordasY)
        return ys.flatMap { (y0, y1) ->
            xs.map { (x0, x1) ->
                Celula(
                    x0.toDouble() / largura, y0.toDouble() / altura,
                    (x1 - x0).coerceAtLeast(1).toDouble() / largura, (y1 - y0).coerceAtLeast(1).toDouble() / altura,
                )
            }
        }
    }

    /**
     * Quanto cada coluna/linha parece borda: brilho alto (ou muito escuro) e pouca variação.
     * [brilhos] e [desvios] por posição, de 0 a 1.
     */
    fun perfil(brilhos: DoubleArray, desvios: DoubleArray): DoubleArray =
        DoubleArray(brilhos.size) { i ->
            val extremo = maxOf(brilhos[i], 1.0 - brilhos[i])
            (extremo * (1.0 - (desvios[i] * 4).coerceAtMost(1.0))).coerceIn(0.0, 1.0)
        }

    // ---------- dados guardados (por receita) ----------

    /** Texto do quadro e legenda editada (vazia = usa o texto do quadro). */
    data class Guardado(val geral: String, val quadros: List<String>, val legendas: List<String>, val proporcao: String) {
        fun legenda(i: Int): String = legendas.getOrNull(i)?.takeIf { it.isNotBlank() } ?: quadros.getOrNull(i).orEmpty()
    }

    fun paraJson(g: Guardado): String {
        fun lista(v: List<String>) = (v + List(QUADROS) { "" }).take(QUADROS).joinToString(",") { "\"${TextoJsonDoChat.escapar(it)}\"" }
        return """{"geral":"${TextoJsonDoChat.escapar(g.geral)}","proporcao":"${TextoJsonDoChat.escapar(g.proporcao)}","quadros":[${lista(g.quadros)}],"legendas":[${lista(g.legendas)}]}"""
    }

    // ---------- dividir a ideia em 9 quadros (IA do chat) ----------

    /** Mensagens (sistema, usuário) para a IA escrever o que acontece em cada um dos 9 quadros. */
    fun mensagensParaDividir(ideia: String, proporcao: String): Pair<String, String> {
        val sistema = "You are a storyboard artist. Split the user's idea into exactly 9 consecutive storyboard panels, " +
            "read left to right, top to bottom (3x3 grid). For each panel describe in one or two short sentences what the " +
            "camera shows: shot type (wide, medium, close-up...), who is in it, the action and the setting. Keep the same " +
            "characters, clothes and places across panels so the sequence tells the story with continuity. " +
            "Copy every @token from the idea exactly as written (they are references to characters and places). " +
            "Write the panels in the same language as the idea. " +
            "Answer ONLY with a JSON array of 9 strings, no comments and no markdown."
        val usuario = "Idea (the frames will be $proporcao):\n" + ideia.trim()
        return sistema to usuario
    }

    /** Os 9 textos da resposta da IA (o primeiro array JSON de textos); null se não achar nenhum. */
    fun lerDivisao(resposta: String): List<String>? {
        var inicio = resposta.indexOf('[')
        while (inicio >= 0) {
            val lidos = arrayDeTextos(resposta, inicio)
            if (lidos != null && lidos.any { it.isNotBlank() }) {
                return (lidos.map { it.trim().take(LIMITE_DO_TEXTO_DO_QUADRO) } + List(QUADROS) { "" }).take(QUADROS)
            }
            inicio = resposta.indexOf('[', inicio + 1)
        }
        return null
    }

    /** Lê `["a", "b", ...]` a partir de [inicio]; null se não for um array só de textos. */
    private fun arrayDeTextos(t: String, inicio: Int): List<String>? {
        val itens = mutableListOf<String>()
        var i = inicio + 1
        fun pular() { while (i < t.length && t[i].isWhitespace()) i++ }
        pular()
        if (i < t.length && t[i] == ']') return itens
        while (i < t.length) {
            pular()
            if (i >= t.length || t[i] != '"') return null
            i++
            val sb = StringBuilder()
            while (i < t.length && t[i] != '"') {
                if (t[i] == '\\' && i + 1 < t.length) {
                    i++
                    when (val c = t[i]) {
                        'n' -> sb.append('\n')
                        't' -> sb.append('\t')
                        'r' -> {}
                        'u' -> {
                            val hex = t.substring(i + 1, minOf(i + 5, t.length))
                            hex.toIntOrNull(16)?.let { sb.append(it.toChar()) }
                            i += 4
                        }
                        else -> sb.append(c)
                    }
                } else {
                    sb.append(t[i])
                }
                i++
            }
            if (i >= t.length) return null
            i++
            itens += sb.toString()
            pular()
            if (i < t.length && t[i] == ',') { i++; continue }
            if (i < t.length && t[i] == ']') return itens
            return null
        }
        return null
    }
}
