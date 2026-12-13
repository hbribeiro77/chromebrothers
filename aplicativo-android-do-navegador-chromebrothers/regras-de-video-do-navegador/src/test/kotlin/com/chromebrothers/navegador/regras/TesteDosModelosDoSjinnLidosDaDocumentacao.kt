package com.chromebrothers.navegador.regras

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TesteDosModelosDoSjinnLidosDaDocumentacao {
    private val s = ModelosDoSjinnLidosDaDocumentacao

    private val indice = """
        <script>self.__next_f.push("<li><a href=\"/docs/api/tool/x\">X</a> — <code>falso-video-api</code></li>")</script>
        <h3 class="a">Video Generation</h3><ul>
        <li><a href="/docs/api/tool/happywan-video">HappyWan Video</a> — <code class="c">happywan-video-api</code> — 70 credits</li>
        <li><a href="/docs/api/tool/happywan-video-edit">HappyWan Edit Video</a> — <code>happywan-video-edit-api</code> — 70</li>
        <li><a href="/docs/api/tool/sora2-image-to-video">Sora2 Image-to-Video</a> — <code>sora2-image-to-video-api</code> — 420</li>
        </ul><h3>Lip-Sync</h3><ul>
        <li><a href="/docs/api/tool/image-lipsync">Image Lipsync</a> — <code>image-lipsync-api</code> — 30</li>
        </ul><h3>Image Generation</h3><ul>
        <li><a href="/docs/api/tool/nano-banana-image-3">Nano Banana 3</a> — <code>nano-banana-image-3-api</code> — 38</li>
        </ul>
    """.trimIndent()

    @Test
    fun indiceSeparaVideoEImagemESemEdicao() {
        val videos = s.ferramentas(indice, s.TIPO_VIDEO)
        assertEquals(listOf("happywan-video-api", "sora2-image-to-video-api"), videos.map { it.toolType })
        assertEquals("HappyWan Video", videos[0].nome)
        assertEquals("/docs/api/tool/happywan-video", videos[0].caminho)
        assertEquals(listOf("nano-banana-image-3-api"), s.ferramentas(indice, s.TIPO_IMAGEM).map { it.toolType })
    }

    private val paginaComH4 = """
        <h3>Required Parameters</h3>
        <h4>prompt</h4><ul><li><strong>Type</strong>: <code>string</code> (required)</li></ul>
        <h4>image</h4><ul><li><strong>Type</strong>: <code>string</code> (required)</li></ul>
        <h3>Optional Parameters</h3>
        <h4>aspect_ratio</h4><ul><li>Default: <code>&quot;16:9&quot;</code></li><li>Available Values: <code>&quot;16:9&quot;</code>, <code>&quot;9:16&quot;</code></li></ul>
        <h4>duration</h4><ul><li>Default: <code>10</code></li><li>Available Values: <code>10</code>, <code>15</code></li><li>Note: invalid value uses the default</li></ul>
        <h4>Prompt Only</h4><pre>curl ... 480P</pre>
        <h2>Pricing</h2><table><thead><tr><th>Resolution</th></tr></thead><tbody><tr><td>480P</td></tr></tbody></table>
    """.trimIndent()

    @Test
    fun paginaComH4LeCamposValoresEObrigatorios() {
        val c = s.campos(paginaComH4)
        assertEquals(listOf("prompt", "image", "aspect_ratio", "duration"), c.keys.toList())
        assertTrue(c.getValue("image").obrigatorio)
        assertEquals(listOf("16:9", "9:16"), c.getValue("aspect_ratio").valores)
        assertEquals(listOf("10", "15"), c.getValue("duration").valores)
        assertNull(c.getValue("duration").minimo)
    }

    private val paginaComTabela = """
        <h3>Parameters</h3>
        <table><thead><tr><th>Parameter</th><th>Type</th><th>Required</th><th>Default</th><th>Supported values</th></tr></thead><tbody>
        <tr><td><code>prompt</code></td><td>string</td><td>Yes</td><td>—</td><td>Non-empty</td></tr>
        <tr><td><code>duration</code></td><td>integer</td><td>No</td><td>5</td><td>Every whole second from <code>4</code> to <code>30</code></td></tr>
        <tr><td><code>ratio</code></td><td>string</td><td>No</td><td>&quot;16:9&quot;</td><td><code>&quot;adaptive&quot;</code>, <code>&quot;16:9&quot;</code>, <code>&quot;9:16&quot;</code></td></tr>
        <tr><td><code>resolution</code></td><td>string</td><td>No</td><td>&quot;720p&quot;</td><td><code>&quot;480p&quot;</code>, <code>&quot;720p&quot;</code></td></tr>
        <tr><td><code>image_urls</code></td><td>string[]</td><td>No</td><td>[]</td><td>Up to 10</td></tr>
        <tr><td><code>video_urls</code></td><td>string[]</td><td>No</td><td>[]</td><td>Up to 5</td></tr>
        </tbody></table>
    """.trimIndent()

    @Test
    fun paginaComTabelaLeFaixaDeDuracao() {
        val c = s.campos(paginaComTabela)
        assertTrue(c.getValue("prompt").obrigatorio)
        assertEquals(4, c.getValue("duration").minimo)
        assertEquals(30, c.getValue("duration").maximo)
        assertEquals(listOf("adaptive", "16:9", "9:16"), c.getValue("ratio").valores)
        assertEquals(listOf("480p", "720p"), c.getValue("resolution").valores)
    }

    @Test
    fun montaComOsNomesDeCampoDoModelo() {
        val tabela = ModelosDoSjinnLidosDaDocumentacao.Modelo("seedance25-flash-video-api", "Seedance 2.5 Flash", s.campos(paginaComTabela))
        val pedido = s.montar(tabela, "um gato", "16:9", "1080P", 40, listOf("i1"), listOf("v1"))
        assertEquals("16:9", pedido["ratio"])
        assertEquals("720p", pedido["resolution"])
        assertEquals(30, pedido["duration"])
        assertEquals(listOf("i1"), pedido["image_urls"])
        assertEquals(listOf("v1"), pedido["video_urls"])

        val sora = ModelosDoSjinnLidosDaDocumentacao.Modelo("sora2-image-to-video-api", "Sora2 Image-to-Video", s.campos(paginaComH4))
        val doSora = s.montar(sora, "p", "1:1", "480P", 12, listOf("i1"), emptyList())
        assertEquals("i1", doSora["image"])
        assertEquals(10, doSora["duration"])
        assertNull(doSora["aspect_ratio"])
        assertNull(doSora["resolution"])
    }

    @Test
    fun validaAntesDeEnviar() {
        val sora = ModelosDoSjinnLidosDaDocumentacao.Modelo("sora2-image-to-video-api", "Sora2", s.campos(paginaComH4))
        assertNotNull(s.validar(sora, imagens = 0, videos = 0))
        assertNull(s.validar(sora, imagens = 1, videos = 0))
        assertNotNull(s.validar(sora, imagens = 2, videos = 0))
        assertNotNull(s.validar(sora, imagens = 1, videos = 1))
    }

    @Test
    fun catalogoGuardadoVoltaComOsCampos() {
        val m = ModelosDoSjinnLidosDaDocumentacao.Modelo("happywan-video-api", "Happy \"Wan\"", s.campos(paginaComTabela))
        val json = s.jsonParaPonte(listOf("wan3" to "Wan 3.0"), listOf(m))
        assertTrue(ValidadeDosCatalogosDeModelosDosMcps.valeGuardar(json))
        val lido = s.lerDoJson(json).single()
        assertEquals(m.toolType, lido.toolType)
        assertEquals(m.nome, lido.nome)
        assertEquals(m.campos, lido.campos)
        s.registrar(json)
        assertEquals("Happy \"Wan\"", s.modelo("happywan-video-api")?.nome)
        assertNull(s.modelo("wan3"))
    }

    @Test
    fun proporcaoEResolucaoForaDaLista() {
        assertEquals("auto", s.escolherProporcao(listOf("auto", "1:1"), "adaptive"))
        assertNull(s.escolherProporcao(listOf("16:9", "9:16"), "1:1"))
        assertEquals("2K", s.escolherResolucao(listOf("1K", "2K", "4K"), "2k"))
        assertEquals("480P", s.escolherResolucao(listOf("480P", "1080P"), "720p"))
    }
}
