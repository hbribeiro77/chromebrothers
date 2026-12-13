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
}
