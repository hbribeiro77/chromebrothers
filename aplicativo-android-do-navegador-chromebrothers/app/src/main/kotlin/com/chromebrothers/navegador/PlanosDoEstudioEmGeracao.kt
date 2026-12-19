package com.chromebrothers.navegador

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import com.chromebrothers.navegador.regras.EdicaoDoProjetoDeVideoDoEstudio
import com.chromebrothers.navegador.regras.EdicaoDosPlanosDoProjetoDeVideo
import com.chromebrothers.navegador.regras.PapelDaReferencia
import com.chromebrothers.navegador.regras.ReferenciaDoPlano
import com.chromebrothers.navegador.regras.TakeDoPlano
import org.json.JSONObject
import java.io.File

/**
 * Pedidos do gerador de vídeo que nasceram de um plano do Estúdio: card → (projeto, plano), guardado em
 * `files/planos-do-estudio-em-geracao.json` (sobrevive a fechar o app). Quando o card fica pronto, o vídeo
 * entra no lugar do plano: pelo editor, se o projeto está aberto nele; senão direto no arquivo do projeto.
 */
object PlanosDoEstudioEmGeracao {
    /**
     * [quadro]: o pedido é a imagem do quadro-chave do plano (não um take de vídeo).
     * [cortar]: continua e corta: o take chega aparado logo depois do corte.
     */
    data class Destino(
        val projeto: String,
        val plano: String,
        val quadro: Boolean = false,
        val cortar: Boolean = false,
        /** Sequência: os planos (id, duração planejada) que saem deste vídeo, na ordem; vazio = só [plano]. */
        val planos: List<Pair<String, Long>> = emptyList(),
    )

    private fun planosDoJson(o: JSONObject): List<Pair<String, Long>> {
        val a = o.optJSONArray("planos") ?: return emptyList()
        return (0 until a.length()).mapNotNull { i ->
            val j = a.optJSONObject(i) ?: return@mapNotNull null
            j.optString("id").takeIf { it.isNotBlank() }?.let { it to j.optLong("ms") }
        }.takeIf { it.size > 1 }.orEmpty()
    }


    interface Ouvinte {
        /** Algum plano mudou de estado (começou ou parou de gerar). Thread qualquer. */
        fun aoMudarPlanos()

        /** Take pronto para o [destino]; true se o editor cuidou (o projeto está aberto nele). Thread principal. */
        fun aoTakePronto(destino: Destino, take: TakeDoPlano): Boolean

        /** Quadro-chave pronto (o arquivo já está na pasta de referências do projeto); true se o editor cuidou. */
        fun aoQuadroChavePronto(destino: Destino, ref: ReferenciaDoPlano): Boolean

        /** Sequência pronta: um take (pedaço do mesmo vídeo) por plano; true se o editor cuidou. */
        fun aoSequenciaPronta(destino: Destino, takes: List<Pair<String, TakeDoPlano>>): Boolean
    }

    private const val ARQUIVO = "planos-do-estudio-em-geracao.json"
    private val trava = Any()
    private val porCard = mutableMapOf<String, Destino>()
    private var arquivo: File? = null
    private var gravacao: GravacaoDosProjetosDeVideoDoEstudio? = null
    @Volatile var ouvinte: Ouvinte? = null
    private val gravacaoEmFila = java.util.concurrent.Executors.newSingleThreadExecutor()

    fun iniciar(context: Context): Unit = synchronized(trava) {
        if (arquivo != null) return
        val a = File(context.filesDir, ARQUIVO)
        arquivo = a
        gravacao = GravacaoDosProjetosDeVideoDoEstudio(context)
        runCatching {
            if (!a.isFile) return@runCatching
            val o = JSONObject(a.readText())
            o.keys().forEach { card ->
                val d = o.optJSONObject(card) ?: return@forEach
                porCard[card] = Destino(d.optString("projeto"), d.optString("plano"), d.optBoolean("quadro"), d.optBoolean("cortar"), planosDoJson(d))
            }
        }
    }

    /** Planos do [projeto] com pedido em andamento. */
    fun gerando(projeto: String): Set<String> = synchronized(trava) {
        porCard.values.filter { it.projeto == projeto }.flatMapTo(mutableSetOf()) { d -> listOf(d.plano) + d.planos.map { it.first } }
    }

    /** Resposta do "gerar" ({"cards":[{id…}]}) + o `estudio` do pedido ({projeto, plano}). */
    fun lembrar(respostaJson: String, pedidoJson: String) {
        val estudio = runCatching { JSONObject(pedidoJson).optJSONObject("estudio") }.getOrNull() ?: return
        val destino = Destino(
            estudio.optString("projeto"), estudio.optString("plano"), estudio.optBoolean("quadro"), estudio.optBoolean("cortar"),
            planosDoJson(estudio),
        )
        if (!GravacaoDosProjetosDeVideoDoEstudio.aceito(destino.projeto) || destino.plano.isBlank()) return
        val ids = idsDosCards(respostaJson).ifEmpty { return }
        synchronized(trava) { ids.forEach { porCard[it] = destino } }
        gravar()
        ouvinte?.aoMudarPlanos()
    }

    /** "Tentar de novo": os cards novos herdam o plano do card substituído. */
    fun herdar(respostaJson: String) {
        val o = runCatching { JSONObject(respostaJson) }.getOrNull() ?: return
        val destino = synchronized(trava) { porCard.remove(o.optString("removido")) } ?: return
        synchronized(trava) { idsDosCards(respostaJson).forEach { porCard[it] = destino } }
        gravar()
        ouvinte?.aoMudarPlanos()
    }

    /** Cada atualização de card ({"card":{…}}): pronto → o vídeo vai para o plano; falhou → o plano fica livre. */
    fun aoAtualizarCard(context: Context, json: String) {
        iniciar(context)
        val card = runCatching { JSONObject(json).optJSONObject("card") }.getOrNull() ?: return
        val id = card.optString("id")
        val status = card.optString("status")
        val destino = synchronized(trava) { porCard[id] } ?: return
        when {
            status == "falhou" -> {
                synchronized(trava) { porCard.remove(id) }
                gravar()
                ouvinte?.aoMudarPlanos()
            }
            status == "pronto" && card.optString("fileUrl").isNotBlank() && destino.quadro -> {
                synchronized(trava) { porCard.remove(id) }
                gravar()
                val origem = uriDoArquivo(card.optString("fileUrl"))
                val app = context.applicationContext
                gravacaoEmFila.execute { entregarQuadro(app, destino, origem) }
            }
            status == "pronto" && card.optString("fileUrl").isNotBlank() -> {
                // Cada vídeo pronto vira um take do plano (vários pedidos do mesmo plano: vários takes).
                synchronized(trava) { porCard.remove(id) }
                gravar()
                val uri = uriDoArquivo(card.optString("fileUrl"))
                val prompt = card.optString("prompt")
                val base = TakeDoPlano(
                    id = "t-" + id,
                    uri = uri,
                    titulo = prompt.lineSequence().firstOrNull().orEmpty().take(80).ifBlank { "Vídeo gerado" },
                    duracaoMs = 0,
                    criadoEmMs = System.currentTimeMillis(),
                    origem = card.optString("mcp"),
                    modelo = card.optString("modelo"),
                    prompt = prompt,
                    idDaReceita = card.optString("idDaReceita"),
                )
                Thread { entregar(context.applicationContext, destino, base) }.start()
            }
        }
    }

    private fun entregar(context: Context, destino: Destino, base: TakeDoPlano) {
        if (destino.planos.size > 1) {
            entregarSequencia(context, destino, base)
            return
        }
        val medido = medir(context, base)
        // Continua e corta: o começo (a continuação do anterior) fica fora; o take vale do corte em diante.
        val take = if (medido == null || !destino.cortar) medido else {
            val corte = DeteccaoDoCorteNoComecoDoVideo.achar(context, medido.uri)
            medido.copy(inicioMs = com.chromebrothers.navegador.regras.CorteNoComecoDoTake.inicio(corte, medido.duracaoMs))
        }
        android.os.Handler(android.os.Looper.getMainLooper()).post {
            ouvinte?.aoMudarPlanos()
            if (take == null) return@post
            if (ouvinte?.aoTakePronto(destino, take) == true) return@post
            // Projeto fechado: grava direto no arquivo dele. Uma gravação por vez: dois takes prontos juntos
            // (planos gerando em paralelo) não podem ler o mesmo arquivo e um apagar o take do outro.
            gravacaoEmFila.execute {
                val g = gravacao ?: return@execute
                val p = g.carregar(destino.projeto) ?: return@execute
                val idDoClipe = java.util.UUID.randomUUID().toString().take(8)
                val novo = EdicaoDosPlanosDoProjetoDeVideo.adicionarTake(p, destino.plano, take, idDoClipe) ?: return@execute
                g.guardar(destino.projeto, novo, null)
            }
        }
    }

    /**
     * Sequência: o vídeo longo é dividido perto das fronteiras planejadas (onde a imagem salta) e cada plano
     * ganha um take com o seu pedaço. Onde não se acha o corte, vale o tempo planejado.
     */
    private fun entregarSequencia(context: Context, destino: Destino, base: TakeDoPlano) {
        val medido = medir(context, base)
        val takes = medido?.let { m ->
            val comeco = if (!destino.cortar) 0L else
                com.chromebrothers.navegador.regras.CorteNoComecoDoTake.inicio(DeteccaoDoCorteNoComecoDoVideo.achar(context, m.uri), m.duracaoMs)
            val planejadas = com.chromebrothers.navegador.regras.SequenciasDePlanosDoEstudio
                .fronteirasPlanejadas(destino.planos.map { it.second }, comeco, m.duracaoMs)
            val achadas = DeteccaoDoCorteNoComecoDoVideo.acharPerto(context, m.uri, planejadas)
            val fronteiras = planejadas.mapIndexed { i, t -> achadas.getOrNull(i) ?: t }
            val pedacos = com.chromebrothers.navegador.regras.SequenciasDePlanosDoEstudio.pedacos(comeco, fronteiras, m.duracaoMs)
            destino.planos.mapIndexedNotNull { k, (plano, _) ->
                val (de, ate) = pedacos.getOrNull(k) ?: return@mapIndexedNotNull null
                plano to m.copy(id = "${m.id}-${k + 1}", inicioMs = de, fimMs = if (k == destino.planos.lastIndex) 0L else ate)
            }
        }
        android.os.Handler(android.os.Looper.getMainLooper()).post {
            ouvinte?.aoMudarPlanos()
            if (takes.isNullOrEmpty()) return@post
            if (ouvinte?.aoSequenciaPronta(destino, takes) == true) return@post
            gravacaoEmFila.execute {
                val g = gravacao ?: return@execute
                val p = g.carregar(destino.projeto) ?: return@execute
                val novo = EdicaoDosPlanosDoProjetoDeVideo.adicionarTakesDaSequencia(p, takes) {
                    java.util.UUID.randomUUID().toString().take(8)
                }
                g.guardar(destino.projeto, novo, null)
            }
        }
    }

    /** Copia a imagem para a pasta de referências do projeto e põe no plano como quadro inicial. Na fila. */
    private fun entregarQuadro(context: Context, destino: Destino, origem: String) {
        val g = gravacao ?: return
        val nome = runCatching {
            val pasta = g.pastaDasReferencias(destino.projeto)?.apply { mkdirs() } ?: return@runCatching null
            val u = Uri.parse(origem)
            val ext = (u.lastPathSegment ?: "").substringAfterLast('.', "").lowercase()
                .takeIf { it in setOf("jpg", "jpeg", "png", "webp") } ?: "jpg"
            val n = "ref-" + java.util.UUID.randomUUID().toString().take(12) + "." + ext
            val entrada = if (u.scheme == "file") File(u.path ?: "").inputStream() else context.contentResolver.openInputStream(u)
            entrada?.use { i -> File(pasta, n).outputStream().use { i.copyTo(it) } } ?: return@runCatching null
            n
        }.getOrNull()
        val ref = nome?.let {
            ReferenciaDoPlano(
                id = "r-" + java.util.UUID.randomUUID().toString().take(8),
                papel = PapelDaReferencia.QUADRO_INICIAL,
                arquivo = it,
                nome = context.getString(R.string.estudio_quadro_chave_nome),
            )
        }
        android.os.Handler(android.os.Looper.getMainLooper()).post {
            ouvinte?.aoMudarPlanos()
            if (ref == null) return@post
            if (ouvinte?.aoQuadroChavePronto(destino, ref) == true) return@post
            gravacaoEmFila.execute {
                val p = g.carregar(destino.projeto) ?: return@execute
                val novo = EdicaoDosPlanosDoProjetoDeVideo.adicionarQuadroChave(p, destino.plano, ref)
                if (novo !== p) g.guardar(destino.projeto, novo, null)
            }
        }
    }

    /** Duração e tamanho do arquivo (null se não deu para ler). */
    fun medir(context: Context, base: TakeDoPlano): TakeDoPlano? = runCatching {
        val r = MediaMetadataRetriever()
        try {
            val u = Uri.parse(base.uri)
            if (u.scheme == "file") r.setDataSource(u.path) else r.setDataSource(context, u)
            val duracao = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            val l = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            val a = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
            val rot = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
            if (duracao <= EdicaoDoProjetoDeVideoDoEstudio.DURACAO_MINIMA_MS) return@runCatching null
            base.copy(duracaoMs = duracao, largura = if (rot % 180 != 0) a else l, altura = if (rot % 180 != 0) l else a)
        } finally {
            runCatching { r.release() }
        }
    }.getOrNull()

    /** fileUrl do card: `file://…` ou caminho absoluto. */
    private fun uriDoArquivo(fileUrl: String): String = runCatching {
        val arquivo = if (fileUrl.startsWith("/")) File(fileUrl) else File(java.net.URI(fileUrl))
        Uri.fromFile(arquivo).toString()
    }.getOrDefault(fileUrl)

    private fun idsDosCards(respostaJson: String): List<String> {
        val arr = runCatching { JSONObject(respostaJson).optJSONArray("cards") }.getOrNull() ?: return emptyList()
        return (0 until arr.length()).mapNotNull { arr.optJSONObject(it)?.optString("id")?.takeIf { id -> id.isNotBlank() } }
    }

    private fun gravar() {
        val (a, texto) = synchronized(trava) {
            val o = JSONObject()
            porCard.forEach { (card, d) ->
                val j = JSONObject().put("projeto", d.projeto).put("plano", d.plano)
                if (d.quadro) j.put("quadro", true)
                if (d.cortar) j.put("cortar", true)
                if (d.planos.isNotEmpty()) {
                    j.put("planos", org.json.JSONArray().apply { d.planos.forEach { (id, ms) -> put(JSONObject().put("id", id).put("ms", ms)) } })
                }
                o.put(card, j)
            }
            arquivo to o.toString()
        }
        a ?: return
        runCatching {
            val tmp = File(a.parentFile, "$ARQUIVO.tmp")
            tmp.writeText(texto)
            tmp.renameTo(a)
        }
    }
}
