package com.chromebrothers.navegador.regras

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TesteDoVideoDeReferenciaPeloCatalogoDoHiggsfield {
    private val pagina = """
        {"items":[
        {"id":"wan2_7","name":"Wan 2.7","output_type":"video","parameters":[{"name":"duration","type":"number"}],
         "medias":[{"name":"medias","type":"image","roles":["start_image","end_image","audio_references"]}]},
        {"id":"happy_wan","name":"Happy Wan","output_type":"video",
         "medias":[{"name":"medias","type":"image","roles":["start_image","image_references","video_references","audio_references"]}]}
        ]}
    """.trimIndent()

    @Test
    fun leQuemAceitaVideoPelasRolesDoCatalogo() {
        val lido = VideoDeReferenciaNoCatalogoDoHiggsfield.ler(listOf(pagina))
        assertEquals(mapOf("wan2_7" to false, "happy_wan" to true), lido)
    }

    @Test
    fun aceitaAspasEscapadas() {
        val escapada = pagina.replace("\"", "\\\"")
        assertEquals(true, VideoDeReferenciaNoCatalogoDoHiggsfield.ler(listOf(escapada))["happy_wan"])
    }

    @Test
    fun aceitaJsonIndentadoDoStructuredContent() {
        val indentado = """
            {
              "items": [
                {
                  "id": "happy_wan",
                  "name": "Happy Wan",
                  "output_type": "video",
                  "medias": [
                    {
                      "name": "medias",
                      "roles": [
                        "image_references",
                        "video_references"
                      ]
                    }
                  ]
                },
                {
                  "id": "wan2_7",
                  "output_type": "video",
                  "medias": [{"roles": ["start_image"]}]
                }
              ]
            }
        """.trimIndent()
        assertEquals(
            mapOf("happy_wan" to true, "wan2_7" to false),
            VideoDeReferenciaNoCatalogoDoHiggsfield.ler(listOf(indentado)),
        )
    }

    @Test
    fun catalogoRegistradoLiberaModeloNovoEValidacaoPassa() {
        ReferenciaDeVideoNaGeracaoMcp.registrarCatalogoDoHiggsfield(listOf(pagina))
        assertTrue(ReferenciaDeVideoNaGeracaoMcp.aceita("higgsfield", "happy_wan"))
        assertFalse(ReferenciaDeVideoNaGeracaoMcp.aceita("higgsfield", "wan2_7"))
        assertNull(ReferenciaDeVideoNaGeracaoMcp.validar(listOf(3_000L), listOf("higgsfield"), "happy_wan"))
        // A lista fixa continua valendo para quem não está no catálogo lido.
        assertTrue(ReferenciaDeVideoNaGeracaoMcp.aceita("higgsfield", "wan3_0"))
    }
}
