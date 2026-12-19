package com.chromebrothers.navegador.regras

import java.text.Normalizer

/**
 * Elementos reutilizáveis dos geradores (personagem, cenário, objeto, estilo): cada um tem nome,
 * descrição e imagens. No prompt são chamados por `@nome`; na hora de gerar, cada menção vira a
 * descrição e as imagens do elemento entram nas referências (antes das que estão no gerador).
 */
object ElementosDeGeracaoNoPrompt {
    /** Lista de referências do serviço usada pela tela de edição de elementos. */
    const val TIPO_ELEMENTO = "elemento"

    /** Quantas imagens um elemento guarda. */
    const val LIMITE_DE_IMAGENS = 10

    /** Vídeos por elemento (além das imagens). */
    const val LIMITE_DE_VIDEOS = 3

    val TIPOS: List<Pair<String, String>> = listOf(
        "personagem" to "Personagem",
        "cenario" to "Cenário",
        "objeto" to "Objeto",
        "estilo" to "Estilo",
    )

    fun rotuloDoTipo(tipo: String): String = TIPOS.firstOrNull { it.first == tipo }?.second ?: "Elemento"

    fun tipoValido(tipo: String): String = TIPOS.firstOrNull { it.first == tipo.trim().lowercase() }?.first ?: "personagem"

    /** O que se digita depois do `@`: minúsculas, sem acento, espaços viram `_`. */
    fun token(nome: String): String =
        Normalizer.normalize(nome.trim().lowercase(), Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
            .replace(Regex("[^a-z0-9]+"), "_")
            .trim('_')

    /** Recusa nome vazio ou repetido (o `@` tem que apontar para um só). */
    fun erroDoNome(nome: String, tokensDosOutros: Collection<String>): String? {
        val t = token(nome)
        return when {
            t.isEmpty() -> "Dê um nome ao elemento (letras ou números)."
            t in tokensDosOutros -> "Já existe um elemento chamado @$t."
            else -> null
        }
    }

    data class Resumo(val token: String, val nome: String, val descricao: String, val imagens: Int)

    data class Expansao(
        val prompt: String,
        /** Elementos citados, na ordem da primeira menção: as imagens deles entram nessa ordem. */
        val usados: List<String>,
        /** `@algo` que não é elemento (fica como está no texto). */
        val desconhecidos: List<String>,
        /** Quantas imagens de cada elemento usado vão para as referências (as primeiras dele). */
        val imagensPorElemento: Map<String, Int> = emptyMap(),
    )

    private val MENCAO = Regex("@([\\p{L}\\p{N}_]+)")

    /** Tokens citados no [prompt], na ordem, sem repetir. */
    fun mencoes(prompt: String): List<String> =
        MENCAO.findAll(prompt).map { token(it.groupValues[1]) }.filter { it.isNotEmpty() }.distinct().toList()

    /**
     * Troca cada `@nome` pelo elemento. A primeira menção leva a descrição (e, se o modelo aceita imagem,
     * quais imagens de referência são dele); as seguintes, só o nome.
     * [vagas]: quantas imagens dos elementos cabem no modelo; são repartidas uma de cada elemento por vez.
     */
    fun expandir(
        prompt: String,
        elementos: List<Resumo>,
        aceitaImagem: Boolean,
        vagas: Int = Int.MAX_VALUE,
        ingles: Boolean = false,
    ): Expansao {
        val porToken = elementos.associateBy { it.token }
        val usados = mencoes(prompt).filter { it in porToken }
        val desconhecidos = mencoes(prompt).filterNot { it in porToken }
        val quantas = repartir(usados.map { if (aceitaImagem) porToken.getValue(it).imagens else 0 }, vagas)
        val imagensPorElemento = linkedMapOf<String, Int>()
        val indices = linkedMapOf<String, IntRange>()
        var proxima = 1
        usados.forEachIndexed { i, t ->
            val n = quantas[i]
            if (n > 0) {
                indices[t] = proxima until proxima + n
                imagensPorElemento[t] = n
            }
            proxima += n
        }
        val jaDescritos = mutableSetOf<String>()
        val texto = MENCAO.replace(prompt) { m ->
            val t = token(m.groupValues[1])
            val e = porToken[t] ?: return@replace m.value
            if (!jaDescritos.add(t)) return@replace e.nome
            val partes = listOfNotNull(
                e.descricao.trim().takeIf { it.isNotEmpty() },
                indices[t]?.let { descreverImagens(it, ingles) },
            )
            if (partes.isEmpty()) e.nome else "${e.nome} (${partes.joinToString("; ")})"
        }
        return Expansao(texto, usados, desconhecidos, imagensPorElemento)
    }

    /** Uma imagem de cada elemento por rodada até acabar [vagas] (ninguém fica sem imagem se couber). */
    fun repartir(disponiveis: List<Int>, vagas: Int): List<Int> {
        val dados = IntArray(disponiveis.size)
        var restam = vagas.coerceAtLeast(0)
        while (restam > 0) {
            var deu = false
            for (i in disponiveis.indices) {
                if (restam == 0) break
                if (dados[i] < disponiveis[i]) {
                    dados[i]++
                    restam--
                    deu = true
                }
            }
            if (!deu) break
        }
        return dados.toList()
    }

    private fun descreverImagens(faixa: IntRange, ingles: Boolean): String {
        val numeros = faixa.toList()
        return if (ingles) when (numeros.size) {
            1 -> "as in reference image ${numeros[0]}"
            else -> "as in reference images ${numeros.dropLast(1).joinToString(", ")} and ${numeros.last()}"
        } else when (numeros.size) {
            1 -> "como na imagem de referência ${numeros[0]}"
            else -> "como nas imagens de referência ${numeros.dropLast(1).joinToString(", ")} e ${numeros.last()}"
        }
    }
}
