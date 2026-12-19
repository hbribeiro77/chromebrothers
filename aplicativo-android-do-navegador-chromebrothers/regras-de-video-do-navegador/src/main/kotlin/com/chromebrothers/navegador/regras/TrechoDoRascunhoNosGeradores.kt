package com.chromebrothers.navegador.regras

/**
 * Rascunho do formulário dos geradores (prompt, MCPs, modelo, proporção…) guardado no app a cada mudança:
 * volta ao reabrir o app. E o aviso flutuante do "Usar de novo" (o status fica no topo, longe do card).
 * Usa `ponte`, `ta`, `selModelo`, `selProp`, `selRes`, `mcpsEl`, `TIPO_DO_GERADOR`, `planoDoEstudio`.
 */
object TrechoDoRascunhoNosGeradores {
    val JS: String = """
/* ---- Rascunho do formulário (sobrevive a fechar o app) ---- */
var restaurandoFormulario = false;
var temporizadorDoFormulario = null;
function guardarFormulario() {
  if (restaurandoFormulario || typeof chromebrothers === "undefined" || !chromebrothers.guardarFormularioDoGerador) return;
  if (temporizadorDoFormulario) clearTimeout(temporizadorDoFormulario);
  temporizadorDoFormulario = setTimeout(function () {
    temporizadorDoFormulario = null;
    var qtdEl = document.getElementById("qtd");
    var durEl = document.getElementById("duracao");
    var pedido = {
      prompt: ta.value,
      mcps: mcpsMarcados(),
      modelo: selModelo.value || "",
      proporcao: selProp.value || "",
      resolucao: selRes.value || "",
      quantidade: qtdEl ? qtdEl.value : ""
    };
    if (durEl) pedido.duracao = durEl.value;
    try {
      chromebrothers.guardarFormularioDoGerador(TIPO_DO_GERADOR, JSON.stringify({ pedido: pedido, planoDoEstudio: planoDoEstudio || null }));
    } catch (e) {}
  }, 400);
}
function restaurarFormulario() {
  if (typeof chromebrothers === "undefined" || !chromebrothers.formularioDoGerador) return;
  var f = ponte(function () { return chromebrothers.formularioDoGerador(TIPO_DO_GERADOR); });
  if (!f || !f.pedido) return;
  var p = f.pedido;
  restaurandoFormulario = true;
  try {
    if (p.prompt) ta.value = p.prompt;
    if (typeof pintarPreviaDosElementos === "function") pintarPreviaDosElementos();
    if (p.mcps && p.mcps.length) {
      var inputs = mcpsEl.querySelectorAll('input[type="checkbox"][data-mcp]');
      var algum = false;
      for (var i = 0; i < inputs.length; i++) {
        if (p.mcps.indexOf(String(inputs[i].getAttribute("data-mcp") || "").toLowerCase()) >= 0) algum = true;
      }
      if (algum) {
        for (var j = 0; j < inputs.length; j++) {
          inputs[j].checked = p.mcps.indexOf(String(inputs[j].getAttribute("data-mcp") || "").toLowerCase()) >= 0;
        }
        carregarModelos();
      }
    }
    if (p.modelo) escolherOpcao(selModelo, p.modelo);
    garantirOpcao(selProp, p.proporcao);
    garantirOpcao(selRes, p.resolucao);
    var durEl = document.getElementById("duracao");
    if (durEl && p.duracao) garantirOpcao(durEl, p.duracao);
    var qtdEl = document.getElementById("qtd");
    if (qtdEl && p.quantidade) escolherOpcao(qtdEl, p.quantidade);
    if (typeof informarModelo === "function") informarModelo();
    if (f.planoDoEstudio && typeof mostrarPlanoDoEstudio === "function") {
      planoDoEstudio = f.planoDoEstudio;
      mostrarPlanoDoEstudio();
    }
  } catch (e) {
  } finally {
    restaurandoFormulario = false;
  }
}
document.addEventListener("input", guardarFormulario, true);
document.addEventListener("change", guardarFormulario, true);

/* ---- Aviso flutuante (perto de onde a pessoa está olhando) ---- */
function avisoFlutuante(msg, erro) {
  var el = document.getElementById("avisoFlutuante");
  if (!el) {
    el = document.createElement("div");
    el.id = "avisoFlutuante";
    el.style.cssText = "position:fixed;left:50%;bottom:16px;transform:translateX(-50%);max-width:92%;z-index:50;" +
      "padding:10px 14px;border-radius:10px;font-size:13px;line-height:1.35;box-shadow:0 4px 16px rgba(0,0,0,.25);" +
      "transition:opacity .25s;pointer-events:none;";
    document.body.appendChild(el);
  }
  el.textContent = msg;
  el.style.background = erro ? "#b00020" : "#1a1a1a";
  el.style.color = "#fff";
  el.style.opacity = "1";
  if (el._t) clearTimeout(el._t);
  el._t = setTimeout(function () { el.style.opacity = "0"; }, erro ? 6000 : 3500);
}
/** Depois do "Usar de novo": leva o prompt para a vista e pisca a borda, para ficar claro que mudou. */
function destacarFormulario() {
  try { ta.scrollIntoView({ block: "center", behavior: "smooth" }); } catch (e) {}
  ta.style.transition = "box-shadow .3s";
  ta.style.boxShadow = "0 0 0 3px #f5c518";
  setTimeout(function () { ta.style.boxShadow = ""; }, 1400);
}
"""
}
