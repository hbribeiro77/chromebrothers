package com.chromebrothers.navegador.regras

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TesteDaZonaDeReferenciaNoArrasteDeDentroDoGerador {
    private val zona = ZonaDeReferenciaNoArrasteDeDentroDoGerador

    @Test
    fun sobreAGradeCancelaENoFormularioAceita() {
        assertFalse(zona.aceita(y = 700f, baseDaZona = 500f, yInicio = 800f))
        assertTrue(zona.aceita(y = 300f, baseDaZona = 500f, yInicio = 800f))
    }

    @Test
    fun semMedidaAindaNaoAceita() {
        assertFalse(zona.aceita(y = 10f, baseDaZona = null, yInicio = 800f))
    }

    @Test
    fun miniaturaQueJaSaiuDoFormularioNaoDuplica() {
        assertFalse(zona.aceita(y = 300f, baseDaZona = 500f, yInicio = 400f))
        assertTrue(zona.aceita(y = 300f, baseDaZona = 500f, yInicio = null))
    }

    @Test
    fun formularioRoladoParaForaUsaAFaixa() {
        assertTrue(zona.precisaDaFaixa(baseDoFormulario = -300f, alturaMinima = 100f))
        assertEquals(120f, zona.baseDaZona(baseDoFormulario = -300f, alturaDaFaixa = 120f, alturaMinima = 100f))
        assertEquals(500f, zona.baseDaZona(baseDoFormulario = 500f, alturaDaFaixa = 120f, alturaMinima = 100f))
    }

    @Test
    fun leAMedidaDaPagina() {
        assertEquals(412.5f, zona.lerMedida("412.5"))
        assertNull(zona.lerMedida("null"))
        assertNull(zona.lerMedida(null))
    }

    @Test
    fun zonaDeOrigemCancelaMesmoComCampoDaPaginaPorBaixo() {
        assertEquals(
            DestinoDoSoltarDoArrasteDoComponenteDaColecao.CANCELAR,
            DestinoDoArrasteDoComponenteDaColecaoParaMcpEditorOuPagina.decidir(
                tipoGeradorMcp = "",
                soltouSobreLinhaDeCamada = true,
                soltouSobreMoldura = true,
                soltouSobreJanelaDaColecaoNaoMcp = false,
                editavelProximoNaPagina = true,
                sobreAGradeDeOrigem = true,
            ),
        )
    }
}
