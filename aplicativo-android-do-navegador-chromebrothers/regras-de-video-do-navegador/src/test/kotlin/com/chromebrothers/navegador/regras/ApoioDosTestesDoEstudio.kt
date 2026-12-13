package com.chromebrothers.navegador.regras

/** Projeto com [clipes] um depois do outro na trilha de baixo (como a antiga trilha principal). */
fun projetoEmSequencia(vararg clipes: ClipeDoProjetoDeVideo): ProjetoDeVideoDoEstudio {
    var t = 0L
    val emFila = clipes.map { c -> c.copy(posicaoMs = t, trilha = "v1").also { t += c.duracaoNaLinhaMs } }
    return TrilhasDeVideoDoEstudio.organizar(ProjetoDeVideoDoEstudio(emFila))
}
