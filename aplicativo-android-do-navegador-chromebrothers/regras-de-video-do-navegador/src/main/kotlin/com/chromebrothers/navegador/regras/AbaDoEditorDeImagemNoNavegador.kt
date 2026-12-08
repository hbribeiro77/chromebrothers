package com.chromebrothers.navegador.regras

/**
 * Aba "Estúdio": a tela inicial do Estúdio e o editor de imagem aberto dentro do navegador (na área da página), como uma aba de verdade.
 * Maximizar leva o editor para a tela cheia (como sempre foi) e a aba some; restaurar faz o caminho inverso.
 * Uma só edição por vez. Como a Visor, a página dela é vazia e ela não é salva entre sessões (o rascunho é).
 */
object AbaDoEditorDeImagemNoNavegador {
    const val ENDERECO = AbaDoVisorDeMidiaDoNavegador.ENDERECO
    const val TITULO = "Estúdio"

    /** A edição começa na aba só onde há área da página e quem usa desmarcou "abrir maximizado". */
    fun abreNaAba(temAreaDaPagina: Boolean, abrirMaximizado: Boolean): Boolean =
        temAreaDaPagina && !abrirMaximizado

    fun deOndeVeio(idAtiva: Long, idDoEditor: Long?, anterior: Long?): Long? =
        AbaDoVisorDeMidiaDoNavegador.deOndeVeio(idAtiva, idDoEditor, anterior)

    fun abaParaVoltar(idDeOndeVeio: Long?, idDoEditor: Long, idsAbertos: List<Long>): Long? =
        AbaDoVisorDeMidiaDoNavegador.abaParaVoltar(idDeOndeVeio, idDoEditor, idsAbertos)

    /** Endereço de verdade digitado na aba Editor: a edição vai para os rascunhos e a aba vira comum. */
    fun navegacaoTiraDoEditor(url: String?): Boolean = AbaDoVisorDeMidiaDoNavegador.navegacaoTiraDoVisor(url)

    /**
     * Abas a gravar sem as especiais (Visor, Editor) e o índice da ativa nessa lista.
     * Especial ativa → a aba de onde ela veio (seguindo a cadeia, se veio de outra especial).
     */
    fun paraGravar(
        ids: List<Long>,
        idAtiva: Long,
        deOndeVeioCadaEspecial: Map<Long, Long?>,
    ): Pair<List<Long>, Int> {
        val salvas = ids.filter { it !in deOndeVeioCadaEspecial }
        var alvo: Long? = idAtiva
        var passos = 0
        while (alvo != null && alvo in deOndeVeioCadaEspecial && passos <= deOndeVeioCadaEspecial.size) {
            alvo = deOndeVeioCadaEspecial[alvo]
            passos++
        }
        return salvas to salvas.indexOf(alvo).coerceAtLeast(0)
    }
}
