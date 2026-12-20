package com.chromebrothers.navegador.regras

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TesteDosLimitesDeReferenciaDosModelos {
    private val l = LimitesDeReferenciaDosModelos

    @Test
    fun higgsfieldLeOMaximoDaDescricaoDasMedias() {
        val nanoBanana3 = """{\"id\":\"nano_banana_3\",\"medias\":[{\"name\":\"medias\",\"type\":\"image\",""" +
            """\"roles\":[\"image_references\",\"video_references\",\"mask\"],\"description\":\"Media roles: """ +
            """image_references — Up to 14 reference images. With a mask, the first is the image to edit. (array, max 14) | """ +
            """video_references — Up to 10 reference videos. Cannot be combined with a mask. (array, max 10) | mask — Mask.\"}]}"""
        assertEquals(LimitesDeReferenciaDosModelos.Limite(14, 10), l.doHiggsfield(nanoBanana3))
        val soQuadroInicial = """{"id":"x","medias":[{"roles":["start_image","end_image"],"description":"start_image — First frame"}]}"""
        assertEquals(LimitesDeReferenciaDosModelos.Limite(1, null), l.doHiggsfield(soQuadroInicial))
    }

    @Test
    fun magnificLeOLimitePorTipo() {
        val bloco = "happy-wan\n    references[2]:\n      - type: video\n        allowed: true\n        limit: 10\n" +
            "      - type: image\n        allowed: true\n        limit: 50\n"
        assertEquals(50, l.doMagnific(bloco, "image"))
        assertEquals(10, l.doMagnific(bloco, "video"))
        assertNull(l.doMagnific(bloco, "audio"))
        val modelo = CatalogoDeModelosDoMagnific.ler("models[1]:\n  - slug: happy-wan\n    name: HappyWan\n    durations[1]: 5\n" +
            "    references[2]:\n      - type: video\n        allowed: true\n        limit: 10\n      - type: image\n        allowed: true\n        limit: 50\n").single()
        assertTrue(CatalogoDeModelosDoMagnific.jsonParaPonte(listOf(modelo)).contains("\"maxImagens\":50,\"maxVideos\":10"))
    }

    @Test
    fun sjinnLeUpToDosCamposDeLista() {
        val pagina = """<h3>Optional Parameters</h3><h4>image_urls</h4><ul><li>Limit: Up to 50 complete HTTP/HTTPS URLs</li></ul>
            <h4>video_urls</h4><ul><li>Limit: Up to 10 complete URLs</li></ul>"""
        val m = ModelosDoSjinnLidosDaDocumentacao.Modelo("happywan-video-api", "HappyWan", ModelosDoSjinnLidosDaDocumentacao.campos(pagina))
        assertEquals(50, m.limiteDeImagens)
        assertEquals(10, m.limiteDeVideos)
        assertTrue(ModelosDoSjinnLidosDaDocumentacao.validar(m, 51, 0)!!.contains("50"))
    }

    @Test
    fun comVariosMcpsValeOMenorESemInformacaoOPadrao() {
        l.registrar("video:a", """{"ok":true,"itens":[{"id":"m","nome":"M","maxImagens":30,"maxVideos":10}]}""")
        l.registrar("video:b", """{"ok":true,"itens":[{"id":"m","nome":"M","maxImagens":9,"maxVideos":3}]}""")
        val ambos = l.efetivo(listOf("video:a", "video:b"), "m", { _, m -> m }, aceitaVideo = true)
        assertEquals(LimitesDeReferenciaDosModelos.Efetivo(9, 3), ambos)
        val semInfo = l.efetivo(listOf("video:a"), "outro", { _, m -> m }, aceitaVideo = false)
        assertEquals(LimitesDeReferenciaDosModelos.Efetivo(l.PADRAO_DE_IMAGENS, 0), semInfo)
    }

    @Test
    fun avisaQuantoTirar() {
        val limite = LimitesDeReferenciaDosModelos.Efetivo(3, 0)
        assertEquals("Este modelo aceita até 3 imagens: tire 2.", l.excesso(limite, 5, 0))
        assertNull(l.excesso(limite, 3, 0))
    }

    @Test
    fun sjinnLeAudioEDuracoesDaDocumentacao() {
        val pagina = """<h3>Optional Parameters</h3>
            <h4>image_urls</h4><ul><li>Limit : Up to 50 complete HTTP/HTTPS URLs without embedded credentials</li></ul>
            <h4>video_urls</h4><ul><li>Limit : Up to 10 complete HTTP/HTTPS URLs without embedded credentials. Each video must be 2&#8211;45 seconds long, and combined reference video duration must not exceed 45 seconds.</li></ul>
            <h4>audio_urls</h4><ul><li>Limit : Up to 10 complete HTTP/HTTPS URLs without embedded credentials. Each audio clip must be 2–45 seconds long, and combined reference audio duration must not exceed 45 seconds.</li></ul>"""
        val s = ModelosDoSjinnLidosDaDocumentacao
        val m = ModelosDoSjinnLidosDaDocumentacao.Modelo("happywan-video-api", "HappyWan", s.campos(pagina.replace("&#8211;", "–")))
        assertEquals(10, m.limiteDeAudios)
        assertEquals(LimitesDeReferenciaDosModelos.Duracoes(2, 45, 45), m.duracaoDosVideos)
        assertEquals(LimitesDeReferenciaDosModelos.Duracoes(2, 45, 45), m.duracaoDosAudios)
        assertTrue(s.validar(m, 0, 0, audios = 11)!!.contains("10"))
        // Guardado e lido de volta (catálogo no aparelho).
        val volta = s.decodificar(s.codificar(m.campos))
        assertEquals(m.campos, volta)
        val json = s.jsonParaPonte(emptyList(), listOf(m))
        val lido = l.ler(json).getValue("happywan-video-api")
        assertEquals(LimitesDeReferenciaDosModelos.Limite(50, 10, 10, LimitesDeReferenciaDosModelos.Duracoes(2, 45, 45), LimitesDeReferenciaDosModelos.Duracoes(2, 45, 45)), lido)
        // Montagem manda os áudios no campo do modelo.
        val input = s.montar(m, "p", "16:9", "480p", 5, listOf("i"), listOf("v"), listOf("a"))
        assertEquals(listOf("a"), input["audio_urls"])
    }

    @Test
    fun sjinnMediaUrlsTemLimitePorTipo() {
        val pagina = """<h3>Required Parameters</h3><h4>media_urls</h4><ul><li>Description : Reference media URLs (images, videos, or audio)</li>
            <li>Limits :<ul><li>Images: up to 6</li><li>Videos: up to 3 (total duration must not exceed 15 seconds, each video must be at least 2 seconds)</li><li>Audio: up to 2</li></ul></li></ul>"""
        val s = ModelosDoSjinnLidosDaDocumentacao
        val m = ModelosDoSjinnLidosDaDocumentacao.Modelo("seedance20-video-api", "Seedance 2.0", s.campos(pagina))
        assertEquals(6, m.limiteDeImagens)
        assertEquals(3, m.limiteDeVideos)
        assertEquals(2, m.limiteDeAudios)
        assertEquals(LimitesDeReferenciaDosModelos.Duracoes(2, null, 15), m.duracaoDosVideos)
        val input = s.montar(m, "p", "16:9", "480p", 5, listOf("i"), listOf("v"), listOf("a"))
        assertEquals(listOf("i", "v", "a"), input["media_urls"])
    }

    @Test
    fun sjinnCamposReferenceDoMinimax() {
        val pagina = """<h3>Optional Parameters</h3><h4>reference_image_urls</h4><ul><li>Limit : Up to 9 public HTTP/HTTPS URLs</li></ul>
            <h4>reference_video_urls</h4><ul><li>Limit : Up to 3 public HTTP/HTTPS URLs</li><li>Duration : Each video must be 2–15 seconds; combined duration cannot exceed 15 seconds</li></ul>
            <h4>reference_audio_urls</h4><ul><li>Limit : Up to 3 public HTTP/HTTPS URLs</li><li>Duration : Each audio clip must be 2–15 seconds; combined duration cannot exceed 15 seconds</li></ul>"""
        val s = ModelosDoSjinnLidosDaDocumentacao
        val m = ModelosDoSjinnLidosDaDocumentacao.Modelo("minimax-h3-video-api", "MiniMax H3", s.campos(pagina))
        assertEquals(9, m.limiteDeImagens)
        assertEquals(3, m.limiteDeVideos)
        assertEquals(3, m.limiteDeAudios)
        assertEquals(LimitesDeReferenciaDosModelos.Duracoes(2, 15, 15), m.duracaoDosAudios)
        val input = s.montar(m, "p", "16:9", "768p", 5, listOf("i"), listOf("v"), listOf("a"))
        assertEquals(listOf("i"), input["reference_image_urls"])
        assertEquals(listOf("v"), input["reference_video_urls"])
        assertEquals(listOf("a"), input["reference_audio_urls"])
    }

    @Test
    fun semCampoDeAudioNaoAceitaAudio() {
        val s = ModelosDoSjinnLidosDaDocumentacao
        val m = ModelosDoSjinnLidosDaDocumentacao.Modelo("kling4-omni-video-api", "Kling 4", s.campos("<h3>Optional Parameters</h3><h4>video_urls</h4><p>Up to 4 URLs</p>"))
        assertEquals(0, m.limiteDeAudios)
        assertTrue(s.validar(m, 0, 0, audios = 1)!!.contains("não aceita áudio"))
    }

    @Test
    fun efetivoCombinaAudioEDuracoesComAFaixaPadrao() {
        l.registrar("video:x", """{"ok":true,"itens":[{"id":"hw","nome":"HW","maxImagens":50,"maxVideos":10,"maxAudios":10,"videoCadaMin":2,"videoCadaMax":45,"videoSomaMax":45}]}""")
        l.registrar("video:y", """{"ok":true,"itens":[{"id":"hw","nome":"HW","maxImagens":30,"maxVideos":10,"maxAudios":4}]}""")
        val padrao = LimitesDeReferenciaDosModelos.Faixa(2_000, 15_000, 15_000)
        val so = l.efetivo(listOf("video:x"), "hw", { _, m -> m }, aceitaVideo = true, faixaPadrao = { _, _ -> padrao }, mandaAudio = { true })
        assertEquals(LimitesDeReferenciaDosModelos.Efetivo(50, 10, 10, LimitesDeReferenciaDosModelos.Faixa(2_000, 45_000, 45_000), padrao), so)
        val ambos = l.efetivo(listOf("video:x", "video:y"), "hw", { _, m -> m }, aceitaVideo = true, faixaPadrao = { _, _ -> padrao }, mandaAudio = { true })
        assertEquals(LimitesDeReferenciaDosModelos.Efetivo(30, 10, 4, padrao, padrao), ambos)
        // MCP para o qual o app não sabe mandar áudio: 0.
        val semEnvio = l.efetivo(listOf("video:x"), "hw", { _, m -> m }, aceitaVideo = true, mandaAudio = { false })
        assertEquals(0, semEnvio.audios)
    }

    @Test
    fun resumoEErrosDeDuracao() {
        val e = LimitesDeReferenciaDosModelos.Efetivo(50, 10, 10, LimitesDeReferenciaDosModelos.Faixa(2_000, 45_000, 45_000), LimitesDeReferenciaDosModelos.Faixa(2_000, 15_000, 15_000))
        assertEquals("Aceita até 50 imagens · 10 vídeos (cada ≥ 2 s, soma ≤ 45 s) · 10 áudios (cada ≥ 2 s, soma ≤ 15 s)", l.resumo(e, true))
        assertEquals("Aceita até 4 imagens · 3 vídeos (cada ≥ 2 s, soma ≤ 15 s) · sem áudio", l.resumo(LimitesDeReferenciaDosModelos.Efetivo(4, 3, 0, LimitesDeReferenciaDosModelos.Faixa(2_000, 15_000, 15_000)), true))
        assertEquals("Aceita até 14 imagens", l.resumo(LimitesDeReferenciaDosModelos.Efetivo(14, 0), false))
        assertEquals("Aceita até 3 vídeos (cada ≤ 15 s, soma ≤ 20 s) · sem imagem nem áudio", l.resumo(LimitesDeReferenciaDosModelos.Efetivo(0, 3, 0, LimitesDeReferenciaDosModelos.Faixa(0, 15_000, 20_000)), true))
        assertEquals("Cada áudio de referência precisa ter pelo menos 2 s.", l.erroDeDuracao(listOf(1_000), e.faixaDosAudios, "áudio"))
        assertEquals("Os áudios de referência somam 16 s; o limite deste modelo é 15 s.", l.erroDeDuracao(listOf(8_000, 8_000), e.faixaDosAudios, "áudio"))
        assertNull(l.erroDeDuracao(listOf(20_000, 20_000), e.faixaDosVideos, "vídeo"))
        assertEquals("Este modelo aceita até 10 áudios: tire 1.", l.excesso(e, 0, 0, 11))
    }

    @Test
    fun duracoesEmTextoLivre() {
        assertEquals(LimitesDeReferenciaDosModelos.Duracoes(3, 30, 30), l.duracoesNoTexto("The server verifies each reference video's duration before charging: each must be 3–30 seconds and their combined duration must be at most 30 seconds.", "video"))
        assertEquals(LimitesDeReferenciaDosModelos.Duracoes(null, null, 15), l.duracoesNoTexto("Duration : Combined reference-audio duration must not exceed 15 seconds", "audio"))
        assertNull(l.duracoesNoTexto("Combined reference-audio duration must not exceed 15 seconds", "video"))
        assertNull(l.duracoesNoTexto("Generates videos up to 15 seconds long.", "video", exigir = "referenc"))
    }

    @Test
    fun higgsfieldHappyWanComDuracoesNaDescricao() {
        val obj = """{"id":"happy_wan","medias":[{"name":"medias","type":"image","roles":["start_image","image_references","video_references","audio_references"],""" +
            """"description":"Media roles: start_image — First frame; cannot be combined with reference media. | image_references — Reference images (max 50). (array, max 50) | """ +
            """video_references — Up to 10 videos, 45 seconds in total. Editing requires exactly one. (array, max 10) | """ +
            """audio_references — Up to 10 reference audio clips, each from 2 to 45 seconds inclusive. (array, max 10)"}]}"""
        val lido = l.doHiggsfield(obj)
        assertEquals(LimitesDeReferenciaDosModelos.Limite(50, 10, 10, LimitesDeReferenciaDosModelos.Duracoes(null, null, 45), LimitesDeReferenciaDosModelos.Duracoes(2, 45, null)), lido)
        val padrao = LimitesDeReferenciaDosModelos.Faixa(2_000, 15_000, 15_000)
        assertEquals(LimitesDeReferenciaDosModelos.Faixa(2_000, 45_000, 45_000), padrao.com(lido.duracaoDosVideos))
        assertEquals(LimitesDeReferenciaDosModelos.Faixa(2_000, 45_000, 45_000), padrao.com(lido.duracaoDosAudios))
    }

    @Test
    fun magnificLeAudioEDuracoesDaLista() {
        val texto = "models[1]:\n  - slug: happy-wan\n    name: Happy Wan\n    durations[2]: 5,10\n" +
            "    audioReferences:\n      allowed: true\n      field: \"references[]\"\n      itemType: audio\n      limit: 10\n" +
            "      constraints:\n        minAllowedSeconds: 2\n        maxRecommendedSeconds: 45\n        maxAllowedSeconds: 45\n        formats[2]: mp3,wav\n" +
            "    soundEffects:\n      allowed: true\n" +
            "    references[2]:\n      - type: image\n        allowed: true\n        limit: 50\n      - type: video\n        allowed: true\n        limit: 10\n" +
            "    videoConstraints:\n      maxSize: 100000000\n      minDuration: 2000\n      maxDuration: 45000\n" +
            "    keyframes:\n      start:\n        assetType: image\n"
        val m = CatalogoDeModelosDoMagnific.ler(texto).single()
        assertEquals(10, m.maxAudios)
        assertEquals(LimitesDeReferenciaDosModelos.Duracoes(2, 45, null), m.duracaoDosVideos)
        assertEquals(LimitesDeReferenciaDosModelos.Duracoes(2, 45, null), m.duracaoDosAudios)
        val lido = l.ler(CatalogoDeModelosDoMagnific.jsonParaPonte(listOf(m))).getValue("happy-wan")
        assertEquals(LimitesDeReferenciaDosModelos.Limite(50, 10, 10, m.duracaoDosVideos, m.duracaoDosAudios), lido)
    }
}
