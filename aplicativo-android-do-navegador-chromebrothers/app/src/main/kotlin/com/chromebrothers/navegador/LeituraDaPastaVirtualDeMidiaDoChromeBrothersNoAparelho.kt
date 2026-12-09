package com.chromebrothers.navegador

import android.content.ContentResolver
import android.content.ContentUris
import android.net.Uri
import android.provider.MediaStore
import com.chromebrothers.navegador.regras.ArquivoDeMidiaSalvoNaGaveta
import com.chromebrothers.navegador.regras.ItemDaPastaEscolhidaPeloComponente
import com.chromebrothers.navegador.regras.LimiteDeItensExibidosNoVisualizadorDeMidiaNaColecao
import com.chromebrothers.navegador.regras.OrigemDaMidiaNoVisualizadorDeMidia
import com.chromebrothers.navegador.regras.PastaVirtualDeMidiaDoChromeBrothersParaOComponenteDaColecao
import com.chromebrothers.navegador.regras.RegrasDaGradeNativaDoVisualizadorDeMidiaNaColecao

/**
 * Tudo de imagem e vídeo que o Visualizador mostra, cada item com a sua origem (filtro da barra):
 * Download/ChromeBrothers (Baixados), Pictures|Movies/ChromeBrothers (Galeria), as pastas internas
 * do app (Gerados, Estúdio, Capturas — lidas do disco, não só os recentes da biblioteca) e, se o
 * usuário deu permissão, o resto da galeria do aparelho (Aparelho).
 */
class LeituraDaPastaVirtualDeMidiaDoChromeBrothersNoAparelho(
    private val resolvedor: ContentResolver,
    private val listarInternos: () -> List<ArquivoDeMidiaSalvoNaGaveta> = { emptyList() },
) {
    fun descrever(): String =
        PastaVirtualDeMidiaDoChromeBrothersParaOComponenteDaColecao.montarListagem(listarTodos())

    /** Os itens que a grade do Visualizador mostra (mais recentes, até o limite). */
    fun listarExibidos(): List<ItemDaPastaEscolhidaPeloComponente> =
        listarTodos().take(LimiteDeItensExibidosNoVisualizadorDeMidiaNaColecao.LIMITE_TOTAL)

    private fun listarTodos(): List<ItemDaPastaEscolhidaPeloComponente> {
        val baixados = runCatching { LeituraDosArquivosDeMidiaBaixadosNaPastaDoChromeBrothers.listar(resolvedor) }
            .getOrDefault(emptyList())
            .map { it.copy(categoria = OrigemDaMidiaNoVisualizadorDeMidia.BAIXADOS.chave) }
        val doMediaStore = runCatching { listarDoMediaStore(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, "image/*") }
            .getOrDefault(emptyList()) +
            runCatching { listarDoMediaStore(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, "video/mp4") }
                .getOrDefault(emptyList())
        val aparelho = OrigemDaMidiaNoVisualizadorDeMidia.APARELHO.chave
        val galeria = doMediaStore.filter { it.categoria != aparelho }
        val resto = doMediaStore.filter { it.categoria == aparelho }
            .sortedByDescending { it.instante }
            .take(LimiteDeItensExibidosNoVisualizadorDeMidiaNaColecao.LIMITE_DO_APARELHO)
        val internos = runCatching { listarInternos() }.getOrDefault(emptyList())
        val doChromeBrothers = (baixados + galeria + internos)
            .sortedByDescending { it.instante }
            .distinctBy { it.uri }
            .take(LimiteDeItensExibidosNoVisualizadorDeMidiaNaColecao.LIMITE)
        return (doChromeBrothers + resto)
            .sortedByDescending { it.instante }
            .distinctBy { it.uri }
            .map(PastaVirtualDeMidiaDoChromeBrothersParaOComponenteDaColecao::itemDaPasta)
            .filter(RegrasDaGradeNativaDoVisualizadorDeMidiaNaColecao::ehMidia)
    }

    /**
     * Imagens ou vídeos do MediaStore, classificados pelo caminho. Download/ChromeBrothers fica de fora
     * (já vem pela coleção de Downloads, com outro `content://`). Sem permissão de mídia, o Android só
     * devolve o que o próprio app gravou — então "Aparelho" fica vazio até o usuário permitir.
     */
    private fun listarDoMediaStore(colecao: Uri, mimePadrao: String): List<ArquivoDeMidiaSalvoNaGaveta> {
        val resultado = mutableListOf<ArquivoDeMidiaSalvoNaGaveta>()
        val projecao = arrayOf(
            MediaStore.MediaColumns._ID,
            MediaStore.MediaColumns.DISPLAY_NAME,
            MediaStore.MediaColumns.DATE_MODIFIED,
            MediaStore.MediaColumns.DATE_TAKEN,
            MediaStore.MediaColumns.RELATIVE_PATH,
            MediaStore.MediaColumns.IS_PENDING,
            MediaStore.MediaColumns.SIZE,
            MediaStore.MediaColumns.MIME_TYPE,
        )
        resolvedor.query(colecao, projecao, null, null, "${MediaStore.MediaColumns.DATE_MODIFIED} DESC")?.use { cursor ->
            val colunaId = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
            val colunaNome = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME)
            val colunaData = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DATE_MODIFIED)
            val colunaTirada = cursor.getColumnIndex(MediaStore.MediaColumns.DATE_TAKEN)
            val colunaCaminho = cursor.getColumnIndex(MediaStore.MediaColumns.RELATIVE_PATH)
            val colunaPendente = cursor.getColumnIndex(MediaStore.MediaColumns.IS_PENDING)
            val colunaTamanho = cursor.getColumnIndex(MediaStore.MediaColumns.SIZE)
            val colunaMime = cursor.getColumnIndex(MediaStore.MediaColumns.MIME_TYPE)
            while (cursor.moveToNext()) {
                if (colunaPendente >= 0 && cursor.getInt(colunaPendente) == 1) continue
                val caminho = if (colunaCaminho >= 0) cursor.getString(colunaCaminho).orEmpty() else ""
                val origem = OrigemDaMidiaNoVisualizadorDeMidia.doCaminhoNoAparelho(caminho) ?: continue
                if (origem == OrigemDaMidiaNoVisualizadorDeMidia.BAIXADOS) continue
                val tirada = if (colunaTirada >= 0) cursor.getLong(colunaTirada) else 0L
                resultado += ArquivoDeMidiaSalvoNaGaveta(
                    uri = ContentUris.withAppendedId(colecao, cursor.getLong(colunaId)).toString(),
                    nomeDoArquivo = cursor.getString(colunaNome).orEmpty(),
                    // Mídia movida para a Galeria guarda a data da geração em DATE_TAKEN.
                    instante = if (tirada > 0) tirada else cursor.getLong(colunaData) * 1000,
                    tamanho = if (colunaTamanho >= 0) cursor.getLong(colunaTamanho) else -1,
                    mime = (if (colunaMime >= 0) cursor.getString(colunaMime).orEmpty() else "").ifBlank { mimePadrao },
                    categoria = origem.chave,
                )
            }
        }
        return resultado
    }
}
