package com.chromebrothers.navegador

import android.app.Activity
import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.util.Log
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/**
 * Anota cada volta ao app (tempo fora, se o Android encerrou o app ou as páginas, quantas páginas
 * carregaram em seguida e o maior travamento da tela). Só números: nenhum endereço é gravado.
 * Ler com: adb shell run-as com.chromebrothers.navegador cat files/registro-de-retornos.txt
 */
class RegistroDosRetornosDoNavegador(private val activity: Activity, private val slot: Int) {
    private val prefs = activity.getSharedPreferences("registro_de_retornos", Context.MODE_PRIVATE)
    private val arquivo = File(activity.filesDir, "registro-de-retornos.txt")
    private val principal = Handler(Looper.getMainLooper())
    private var descricao: String? = null
    private var inicio = 0L
    private var ultimaBatida = 0L
    private var maiorTravamento = 0L
    private val abasQueCarregaram = mutableSetOf<Long>()
    private var saiuNestaInstancia = false
    private val partes = linkedMapOf<String, Long>()
    private var inicioDaMensagem = 0L
    private var textoDaMensagem = ""
    private var mensagemMaisLenta = ""
    private var duracaoDaMaisLenta = 0L

    /** Mede cada tarefa da thread da tela enquanto observa a volta (qual travou, e quanto). */
    private val impressora = android.util.Printer { linha ->
        if (linha.startsWith(">>>>> Dispatching")) {
            inicioDaMensagem = SystemClock.uptimeMillis()
            textoDaMensagem = linha
        } else if (linha.startsWith("<<<<< Finished") && inicioDaMensagem > 0L) {
            val duracao = SystemClock.uptimeMillis() - inicioDaMensagem
            if (duracao > duracaoDaMaisLenta) {
                duracaoDaMaisLenta = duracao
                mensagemMaisLenta = resumoDaMensagem(textoDaMensagem)
            }
            inicioDaMensagem = 0L
        }
    }

    /** Tempo de um trecho da volta (só enquanto observa). */
    fun <T> medir(nome: String, bloco: () -> T): T {
        if (descricao == null) return bloco()
        val antes = SystemClock.uptimeMillis()
        try {
            return bloco()
        } finally {
            partes[nome] = (partes[nome] ?: 0L) + (SystemClock.uptimeMillis() - antes)
        }
    }

    private val batida = object : Runnable {
        override fun run() {
            val agora = SystemClock.uptimeMillis()
            maiorTravamento = maxOf(maiorTravamento, agora - ultimaBatida - BATIDA_MS)
            ultimaBatida = agora
            if (agora - inicio < OBSERVACAO_MS) principal.postDelayed(this, BATIDA_MS) else concluir()
        }
    }

    fun aoSair() {
        concluir()
        saiuNestaInstancia = true
        prefs.edit().putLong("saiu_$slot", System.currentTimeMillis()).putInt("pid_$slot", Process.myPid()).apply()
    }

    fun aoVoltar(totalDeAbas: Int, paginasVivas: Int, paginasEncerradas: Int) {
        val saiu = prefs.getLong("saiu_$slot", 0L)
        if (saiu == 0L) return
        val mesmoProcesso = prefs.getInt("pid_$slot", 0) == Process.myPid()
        val tipo = when {
            !mesmoProcesso -> "app encerrado (${motivoDoFim(saiu)})"
            saiuNestaInstancia -> "app vivo"
            else -> "app vivo, tela recriada"
        }
        // Só a primeira volta depois de cada saída conta.
        prefs.edit().remove("saiu_$slot").apply()
        val fora = (System.currentTimeMillis() - saiu) / 1000
        descricao = "fora=${fora}s; $tipo; abas=$totalDeAbas; páginas vivas=$paginasVivas; " +
            "páginas encerradas pelo Android=$paginasEncerradas"
        abasQueCarregaram.clear()
        partes.clear()
        mensagemMaisLenta = ""
        duracaoDaMaisLenta = 0L
        inicioDaMensagem = 0L
        Looper.getMainLooper().setMessageLogging(impressora)
        maiorTravamento = 0L
        inicio = SystemClock.uptimeMillis()
        ultimaBatida = inicio
        principal.removeCallbacks(batida)
        principal.postDelayed(batida, BATIDA_MS)
    }

    fun aoComecarPagina(idDaAba: Long) {
        if (descricao != null) abasQueCarregaram.add(idDaAba)
    }

    private fun concluir() {
        principal.removeCallbacks(batida)
        val texto = descricao ?: return
        descricao = null
        Looper.getMainLooper().setMessageLogging(null)
        val observado = (SystemClock.uptimeMillis() - inicio) / 1000
        val linha = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date()) +
            " janela=$slot; $texto; em ${observado}s: abas que carregaram=${abasQueCarregaram.size}, " +
            "maior travamento da tela=${maiorTravamento}ms" +
            "; tarefa mais lenta=${duracaoDaMaisLenta}ms ($mensagemMaisLenta)" +
            partes.entries.joinToString("") { "; ${it.key}=${it.value}ms" }
        Log.i("ChromeBrothersRetorno", linha)
        gravador.execute {
            runCatching {
                val antigas = if (arquivo.exists()) arquivo.readLines() else emptyList()
                arquivo.writeText((antigas.takeLast(LINHAS - 1) + linha).joinToString("\n", postfix = "\n"))
            }
        }
    }

    /** ">>>>> Dispatching to Handler (android.view.Choreographer$FrameHandler) {…} Classe$Lambda: 0" → classe e alvo. */
    private fun resumoDaMensagem(linha: String): String {
        val handler = linha.substringAfter("Handler (", "").substringBefore(")").substringAfterLast('.')
        val alvo = linha.substringAfter("} ", "").substringBeforeLast(":").trim().substringAfterLast('.')
        return listOf(handler, alvo).filter { it.isNotBlank() }.joinToString(" / ").take(120)
    }

    private fun motivoDoFim(desde: Long): String {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return "motivo desconhecido"
        val fim = runCatching {
            activity.getSystemService(ActivityManager::class.java)
                .getHistoricalProcessExitReasons(activity.packageName, 0, 0)
                .firstOrNull { it.processName == activity.packageName && it.timestamp >= desde - 1_000 }
        }.getOrNull() ?: return "motivo desconhecido"
        val motivo = when (fim.reason) {
            ApplicationExitInfo.REASON_LOW_MEMORY -> "falta de memória"
            ApplicationExitInfo.REASON_CRASH, ApplicationExitInfo.REASON_CRASH_NATIVE -> "quebrou"
            ApplicationExitInfo.REASON_ANR -> "parou de responder"
            ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "uso excessivo em segundo plano"
            ApplicationExitInfo.REASON_USER_REQUESTED -> "fechado pela pessoa"
            ApplicationExitInfo.REASON_FREEZER -> "congelamento"
            else -> "código ${fim.reason}"
        }
        return motivo + (fim.description?.let { ": $it" } ?: "")
    }

    private companion object {
        const val BATIDA_MS = 50L
        const val OBSERVACAO_MS = 10_000L
        const val LINHAS = 200
        val gravador = Executors.newSingleThreadExecutor()
    }
}
