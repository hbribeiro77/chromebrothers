package com.chromebrothers.navegador.regras

/**
 * Abas do gerador de imagem (Imagem | Storyboard | Ângulos) antes do botão Gerar. Na aba Storyboard o prompt
 * vira a ideia geral e aparece a grade 3×3 dos quadros (cada um com seu texto, escrito à mão ou pela IA do
 * chat em "Dividir em 9 quadros"); sai uma imagem 4K por MCP. O card pronto ganha o visor do storyboard
 * (legendas, usar como referência, salvar, upscale e exportar com textos). Tudo em camadas da própria
 * página (sem diálogo do sistema). Usa `ponte`, `mostrar`, `mcpsMarcados`, `selModelo`, `selProp`, `ta`,
 * `btn`, `qtdRefs`, `projetoDoPedido`, `pintarCard`, `pintarRefs` e `NOMES_DOS_MCPS` do gerador.
 */
object TrechoDoStoryboardNoGeradorDeImagem {
    val CSS: String = """
#abasDoGerador { display: flex; gap: 0; border: 1px solid #c9ced6; border-radius: 8px; overflow: hidden; background: #fff; }
#abasDoGerador button { flex: 1; border: 0; border-radius: 0; min-height: 38px; background: #fff; font-weight: 500; }
#abasDoGerador button + button { border-left: 1px solid #c9ced6; }
#abasDoGerador button.ativa { background: #1a1a1a; color: #fff; font-weight: 600; }
.painel-da-aba { display: flex; flex-direction: column; gap: 8px; border: 1px solid #c9ced6; background: #fff; border-radius: 8px; padding: 10px; }
.painel-da-aba[hidden], .grade-opcoes label[hidden] { display: none; }
.sb-info { font-size: 12px; color: #4a4f57; }
#sb4k { font-size: 13px; font-weight: 600; }
#sb4k.ok { color: #1b7f3a; }
#sb4k.nao { color: #b00020; }
#sb4k.talvez { color: #8a6d00; }
#sbGrade { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 4px; }
#sbGrade button { position: relative; min-height: 0; padding: 18px 5px 4px; border-radius: 4px; background: #f1f3f6; border: 1px solid #c9ced6; text-align: left; font-size: 11px; line-height: 1.25; color: #1a1a1a; overflow: hidden; display: block; }
#sbGrade button .num { position: absolute; left: 4px; top: 3px; font-size: 10px; font-weight: 700; color: #4a4f57; }
#sbGrade button .vazio { display: flex; height: 100%; align-items: center; justify-content: center; font-size: 20px; color: #9aa1ab; }
#sbGrade button .txt { display: -webkit-box; -webkit-line-clamp: 4; -webkit-box-orient: vertical; overflow: hidden; }
#sbGrade button.com-texto { background: #fff8dc; border-color: #e0b400; }
#sbGrade button.escolhido { outline: 2px solid #2F6FED; outline-offset: 1px; }
#sbEdicao { display: flex; flex-direction: column; gap: 6px; }
#sbEdicao[hidden], #sbConfirmar[hidden] { display: none; }
#sbEdicao .titulo { font-weight: 600; font-size: 12px; }
#sbTextoDoQuadro { min-height: 70px; }
.sb-botoes { display: flex; gap: 6px; flex-wrap: wrap; }
.sb-botoes button { flex: 1; min-height: 36px; padding: 4px 8px; font-size: 13px; }
#sbDividir { font-weight: 600; }
#sbStatus, #sbvStatus { font-size: 13px; color: #4a4f57; min-height: 0; }
#sbStatus.erro, #sbvStatus.erro { color: #b00020; }
.sb-confirmar { border: 1px solid #e7b3bb; background: #fff7f8; border-radius: 8px; padding: 10px; font-size: 13px; display: flex; gap: 8px; align-items: center; flex-wrap: wrap; }
.sb-confirmar span { flex: 1; min-width: 200px; }
.sb-confirmar .perigo { background: #b00020; color: #fff; border-color: #b00020; font-weight: 600; }
.sb-camada { position: fixed; inset: 0; z-index: 50; background: rgba(10, 12, 16, 0.78); display: flex; align-items: flex-start; justify-content: center; overflow-y: auto; padding: 12px; }
.sb-camada[hidden] { display: none; }
.sb-painel { background: #f6f7f9; border-radius: 10px; width: 100%; max-width: 900px; padding: 12px; display: flex; flex-direction: column; gap: 10px; }
.sb-topo { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; }
.sb-topo h2 { flex: 1; font-size: 16px; margin: 0; min-width: 160px; }
.sb-topo button { min-height: 34px; padding: 4px 12px; }
#sbvConfirmar[hidden] { display: none; }
.sbv-caixa { position: relative; width: 100%; }
.sbv-caixa img { width: 100%; display: block; border-radius: 6px; background: #222; }
.sbv-quadro { position: absolute; border: 2px solid transparent; border-radius: 3px; cursor: pointer; overflow: hidden; }
.sbv-quadro.escolhido { border-color: #f5c518; box-shadow: 0 0 0 2px rgba(0, 0, 0, 0.5); }
.sbv-quadro .num { position: absolute; left: 4px; top: 4px; background: rgba(0, 0, 0, 0.72); color: #fff; font-size: 11px; font-weight: 700; padding: 1px 7px; border-radius: 9px; }
.sbv-quadro .leg { position: absolute; left: 0; right: 0; bottom: 0; background: rgba(0, 0, 0, 0.66); color: #fff; font-size: 11px; line-height: 1.25; padding: 3px 5px; max-height: 45%; overflow: hidden; display: none; }
.sbv-caixa.com-textos .sbv-quadro .leg:not(:empty) { display: block; }
#sbvDetalhe { display: flex; flex-direction: column; gap: 6px; border: 1px solid #c9ced6; background: #fff; border-radius: 8px; padding: 10px; }
#sbvDetalhe[hidden] { display: none; }
#sbvDetalhe .titulo { font-weight: 600; font-size: 13px; }
#sbvLegenda { min-height: 60px; }
#sbvDetalhe .linha button { flex: 1; min-height: 36px; font-size: 13px; }
"""

    val ABAS: String = """<div id="abasDoGerador" role="tablist">
<button type="button" data-aba="imagem" class="ativa">Imagem</button>
<button type="button" data-aba="storyboard">Storyboard</button>
<button type="button" data-aba="angulos">Ângulos</button>
</div>
<div id="painelStoryboard" class="painel-da-aba" hidden>
<div class="sb-info">O prompt acima é a ideia geral (história, personagens, estilo). Sai uma imagem 4K por MCP, dividida em 9 quadros na proporção escolhida, sem texto escrito. Os textos dos quadros são opcionais: toque num quadro para escrever, ou peça para a IA dividir.</div>
<div id="sb4k"></div>
<div id="sbGrade"></div>
<div id="sbEdicao" hidden>
<div class="titulo" id="sbTituloDoQuadro"></div>
<textarea id="sbTextoDoQuadro" maxlength="600" placeholder="O que aparece neste quadro (plano, quem, ação, lugar)"></textarea>
<div class="sb-botoes"><button type="button" id="sbAnterior">‹ Anterior</button><button type="button" id="sbProximo">Próximo ›</button><button type="button" id="sbPronto">Pronto</button></div>
</div>
<div class="sb-botoes"><button type="button" id="sbDividir" title="A IA do chat (OpenRouter) escreve o que acontece em cada quadro a partir do prompt">✨ Dividir em 9 quadros</button><button type="button" id="sbLimpar">Limpar quadros</button></div>
<div id="sbConfirmar" class="sb-confirmar" hidden><span id="sbConfirmarTexto"></span><button type="button" id="sbConfirmarNao">Cancelar</button><button type="button" id="sbConfirmarSim" class="perigo"></button></div>
<div id="sbStatus" role="status"></div>
</div>
<div id="painelAngulos" class="painel-da-aba" hidden>
${TrechoDosAngulosNoGeradorDeImagem.PAINEL}
</div>"""

    val BLOCO: String = """<div id="sbVisor" class="sb-camada" hidden>
<div class="sb-painel">
<div class="sb-topo"><h2 id="sbvTitulo">Storyboard</h2><button type="button" id="sbvTextos">Mostrar textos</button><button type="button" id="sbvExportar" title="Salva na biblioteca uma cópia com a legenda de cada quadro">Exportar com textos</button><button type="button" id="sbvFechar">Fechar</button></div>
<div class="sb-info" id="sbvGeral"></div>
<div class="sbv-caixa" id="sbvCaixa"><img id="sbvImagem" alt="Storyboard"></div>
<div class="sb-info">Toque num quadro para ver o texto e as ações. As ações recortam a imagem original exatamente nos quadros marcados aqui.</div>
<div id="sbvDetalhe" hidden>
<div class="titulo" id="sbvQuadroTitulo"></div>
<textarea id="sbvLegenda" maxlength="600" placeholder="Legenda deste quadro"></textarea>
<div class="linha">
<button type="button" id="sbvReferencia" title="Põe este quadro nas referências do gerador de imagem">Usar como referência</button>
<button type="button" id="sbvBiblioteca">Salvar na biblioteca</button>
<button type="button" id="sbvUpscale" title="Bytedance Image Upscale do Higgsfield, em 4K">Upscale 4K</button>
</div>
<div id="sbvConfirmar" class="sb-confirmar" hidden><span id="sbvConfirmarTexto"></span><button type="button" id="sbvConfirmarNao">Cancelar</button><button type="button" id="sbvConfirmarSim" class="perigo">Fazer o upscale</button></div>
</div>
<div id="sbvStatus" role="status"></div>
</div>
</div>"""

    val JS: String = """
/* ---- Abas do gerador e storyboard 3×3 ---- */
var SB_QUADROS = 9, SB_LIMITE_PROMPT = 4000;
var SB_ROTULOS = ["em cima à esquerda", "em cima no meio", "em cima à direita", "no meio à esquerda", "no centro", "no meio à direita", "embaixo à esquerda", "embaixo no meio", "embaixo à direita"];
var abaDoGerador = "imagem";
/** Resoluções que o modelo escolhido aceita em todos os MCPs marcados (null = algum não informa). */
var sbResolucoes = null;
var sbQuadros = ["", "", "", "", "", "", "", "", ""];
var sbEditando = -1;
var sbDividindo = false;
var sbAcaoConfirmada = null;
var sbCardsDeStoryboard = {};
var sbAberto = null;
var sbEscolhido = -1;
var sbLegendasMudaram = false;
var PLACEHOLDER_DA_IMAGEM = ta.placeholder;
function sbMostrar(msg, erro) {
  var el = document.getElementById("sbStatus");
  el.textContent = msg || "";
  el.className = erro ? "erro" : "";
}
function sbAceita4k() {
  if (!sbResolucoes) return null;
  return sbResolucoes.some(function (r) { r = String(r).toLowerCase(); return r === "4k" || r === "8k"; });
}
/** Chamado por aplicarLimites quando o app informa o modelo escolhido. */
function storyboardAplicarLimites(r) {
  sbResolucoes = r && Array.isArray(r.resolucoes) ? r.resolucoes : null;
  pintarAba();
}
function escolherAba(aba) {
  abaDoGerador = aba;
  pintarAba();
}
function pintarAba() {
  Array.prototype.slice.call(document.querySelectorAll("#abasDoGerador button")).forEach(function (b) {
    b.className = b.getAttribute("data-aba") === abaDoGerador ? "ativa" : "";
  });
  var sb = abaDoGerador === "storyboard", ang = abaDoGerador === "angulos";
  document.getElementById("painelStoryboard").hidden = !sb;
  document.getElementById("painelAngulos").hidden = !ang;
  document.getElementById("campoResolucao").hidden = sb;
  document.getElementById("campoQtd").hidden = sb || ang;
  ta.placeholder = sb ? "Ideia geral do storyboard: história, personagens, época, estilo visual, luz…"
    : (ang ? "Opcional: detalhes extras para todos os ângulos (ex.: manter o fundo desfocado)" : PLACEHOLDER_DA_IMAGEM);
  if (sb) { sbPintar4k(); sbPintarGrade(); }
  if (ang) angPintar();
  btn.textContent = sb ? "Gerar storyboard" : (ang ? angRotuloDoBotao() : "Gerar imagem");
  btn.disabled = (ang && !angPronto()) || (sb && sbAceita4k() === false);
}
function sbPintar4k() {
  var el = document.getElementById("sb4k");
  var aceita = sbAceita4k();
  if (aceita === true) { el.textContent = "✓ Este modelo aceita 4K."; el.className = "ok"; }
  else if (aceita === false) { el.textContent = "⚠ Este modelo não aceita 4K: escolha outro (ex.: Nano Banana Pro, GPT Image 2)."; el.className = "nao"; }
  else { el.textContent = "? A lista do MCP não informa se este modelo aceita 4K (toque em Atualizar modelos). Dá para tentar mesmo assim."; el.className = "talvez"; }
}
function sbProporcaoCss() {
  var p = String(selProp.value || "1:1").split(":");
  return (parseFloat(p[0]) || 1) + " / " + (parseFloat(p[1]) || 1);
}
function sbPintarGrade() {
  var grade = document.getElementById("sbGrade");
  grade.innerHTML = "";
  for (var i = 0; i < SB_QUADROS; i++) {
    (function (i) {
      var b = document.createElement("button");
      b.type = "button";
      var texto = (sbQuadros[i] || "").trim();
      b.className = (texto ? "com-texto" : "") + (i === sbEditando ? " escolhido" : "");
      b.style.aspectRatio = sbProporcaoCss();
      b.title = "Quadro " + (i + 1) + " (" + SB_ROTULOS[i] + ")";
      var num = document.createElement("span");
      num.className = "num";
      num.textContent = String(i + 1);
      b.appendChild(num);
      var corpo = document.createElement("span");
      corpo.className = texto ? "txt" : "vazio";
      corpo.textContent = texto || "+";
      b.appendChild(corpo);
      b.addEventListener("click", function () { sbEditar(i); });
      grade.appendChild(b);
    })(i);
  }
  var cheios = sbQuadros.filter(function (q) { return q.trim(); }).length;
  document.getElementById("sbLimpar").disabled = cheios === 0 || sbDividindo;
  document.getElementById("sbDividir").disabled = sbDividindo;
  document.getElementById("sbDividir").textContent = sbDividindo ? "A IA está dividindo…" : "✨ Dividir em 9 quadros";
}
function sbEditar(i) {
  sbEditando = i;
  document.getElementById("sbEdicao").hidden = i < 0;
  if (i >= 0) {
    document.getElementById("sbTituloDoQuadro").textContent = "Quadro " + (i + 1) + " (" + SB_ROTULOS[i] + ")";
    var t = document.getElementById("sbTextoDoQuadro");
    t.value = sbQuadros[i] || "";
    t.focus();
  }
  sbPintarGrade();
}
function sbGuardar() {
  if (typeof chromebrothers === "undefined" || !chromebrothers.guardarFormularioDoGerador) return;
  try { chromebrothers.guardarFormularioDoGerador("storyboard", JSON.stringify({ quadros: sbQuadros })); } catch (e) {}
}
function sbRestaurar() {
  if (typeof chromebrothers === "undefined" || !chromebrothers.formularioDoGerador) return;
  var f = ponte(function () { return chromebrothers.formularioDoGerador("storyboard"); });
  if (!f || !Array.isArray(f.quadros)) return;
  for (var i = 0; i < SB_QUADROS; i++) sbQuadros[i] = String(f.quadros[i] || "");
}
function sbConfirmar(texto, rotulo, acao) {
  document.getElementById("sbConfirmarTexto").textContent = texto;
  document.getElementById("sbConfirmarSim").textContent = rotulo;
  sbAcaoConfirmada = acao;
  document.getElementById("sbConfirmar").hidden = false;
}
function sbDividir() {
  if (!ta.value.trim()) { sbMostrar("Escreva a ideia no prompt antes de dividir.", true); ta.focus(); return; }
  if (sbQuadros.some(function (q) { return q.trim(); })) {
    sbConfirmar("Trocar os textos dos quadros pelo que a IA escrever?", "Dividir de novo", sbPedirDivisao);
    return;
  }
  sbPedirDivisao();
}
function sbPedirDivisao() {
  var r = ponte(function () { return chromebrothers.dividirStoryboardGeracao(ta.value, selProp.value || "16:9"); });
  if (!r.ok) { sbMostrar(r.erro || "Não consegui chamar a IA.", true); return; }
  sbDividindo = true;
  sbMostrar("A IA" + (r.modelo ? " (" + r.modelo + ")" : "") + " está escrevendo os 9 quadros…");
  sbPintarGrade();
}
window.__chromebrothersStoryboardDividido = function (json) {
  sbDividindo = false;
  var r;
  try { r = JSON.parse(json); } catch (e) { r = { ok: false, erro: "Resposta inválida." }; }
  if (r.ok && Array.isArray(r.quadros)) {
    for (var i = 0; i < SB_QUADROS; i++) sbQuadros[i] = String(r.quadros[i] || "");
    sbGuardar();
    if (sbEditando >= 0) document.getElementById("sbTextoDoQuadro").value = sbQuadros[sbEditando];
    sbMostrar("Pronto: revise os quadros (toque para editar) e gere.");
  } else {
    sbMostrar(r.erro || "A IA não conseguiu dividir.", true);
  }
  sbPintarGrade();
};
function gerarStoryboard() {
  var mcps = mcpsMarcados();
  var cheios = sbQuadros.filter(function (q) { return q.trim(); }).length;
  if (!ta.value.trim() && !cheios) { mostrar("Escreva a ideia no prompt ou o texto de algum quadro.", true); return; }
  if (!mcps.length) { mostrar("Marque pelo menos um MCP.", true); return; }
  if (!selModelo.value) { mostrar("Escolha um modelo.", true); return; }
  if (sbAceita4k() === false) { mostrar("Este modelo não aceita 4K.", true); return; }
  var soma = ta.value.trim().length + sbQuadros.reduce(function (s, q) { return s + q.trim().length + 40; }, 0) + 700;
  if (soma > SB_LIMITE_PROMPT) { mostrar("O prompt e os quadros somados estão longos demais: encurte alguns.", true); return; }
  var pedido = JSON.stringify({
    projeto: projetoDoPedido(),
    mcps: mcps,
    mcp: mcps[0],
    prompt: ta.value.trim() || "storyboard",
    modelo: selModelo.value,
    quantidade: 1,
    temReferencia: qtdRefs > 0,
    proporcao: selProp.value || "1:1",
    resolucao: "4k",
    storyboard: { geral: ta.value, quadros: sbQuadros.slice() }
  });
  var r = ponte(function () { return chromebrothers.gerarImagensMcp(pedido); });
  if (!r.ok) { mostrar(r.erro || "Não foi possível gerar o storyboard.", true); return; }
  (r.cards || []).forEach(function (c) { if (c.idDaReceita) sbCardsDeStoryboard[c.idDaReceita] = true; pintarCard(c); });
  var n = (r.cards || []).length;
  mostrar(n === 1 ? "Storyboard pedido (1 imagem 4K)." : "Storyboard pedido (" + n + " imagens 4K, uma por MCP).");
}
/** O card pronto é um storyboard? (pergunta ao app uma vez por receita) */
function ehCardDeStoryboard(c) {
  if (!c || !c.idDaReceita) return false;
  if (c.idDaReceita in sbCardsDeStoryboard) return sbCardsDeStoryboard[c.idDaReceita];
  var r = ponte(function () { return chromebrothers.ehStoryboardGeracao ? chromebrothers.ehStoryboardGeracao(c.idDaReceita) : '{"ok":false}'; });
  sbCardsDeStoryboard[c.idDaReceita] = !!(r && r.ok && r.storyboard);
  return sbCardsDeStoryboard[c.idDaReceita];
}
function sbvMostrar(msg, erro) {
  var el = document.getElementById("sbvStatus");
  el.textContent = msg || "";
  el.className = erro ? "erro" : "";
}
function abrirVisorDoStoryboard(c) {
  var r = ponte(function () { return chromebrothers.abrirStoryboardGeracao(c.id); });
  if (!r.ok) { mostrar(r.erro || "Não consegui abrir o storyboard.", true); return; }
  sbAberto = { card: c, dados: r, legendas: (r.legendas || []).slice() };
  sbEscolhido = -1;
  sbLegendasMudaram = false;
  document.getElementById("sbvTitulo").textContent = "Storyboard #" + c.numero + (r.proporcao ? " · " + r.proporcao : "") +
    (r.largura ? " · " + r.largura + "×" + r.altura : "");
  document.getElementById("sbvGeral").textContent = r.geral || "";
  document.getElementById("sbvImagem").src = r.imagem;
  var caixa = document.getElementById("sbvCaixa");
  Array.prototype.slice.call(caixa.querySelectorAll(".sbv-quadro")).forEach(function (q) { q.parentNode.removeChild(q); });
  (r.celulas || []).forEach(function (cel, i) {
    var q = document.createElement("div");
    q.className = "sbv-quadro";
    q.style.left = (cel.x * 100) + "%";
    q.style.top = (cel.y * 100) + "%";
    q.style.width = (cel.w * 100) + "%";
    q.style.height = (cel.h * 100) + "%";
    var num = document.createElement("span");
    num.className = "num";
    num.textContent = String(i + 1);
    var leg = document.createElement("div");
    leg.className = "leg";
    leg.textContent = sbAberto.legendas[i] || "";
    q.appendChild(num);
    q.appendChild(leg);
    q.addEventListener("click", function () { sbvEscolher(i); });
    caixa.appendChild(q);
  });
  document.getElementById("sbvUpscale").disabled = !r.upscaleNoHiggsfield;
  document.getElementById("sbvUpscale").title = r.upscaleNoHiggsfield ? "Bytedance Image Upscale do Higgsfield, em 4K (gasta crédito)" : "Entre no Higgsfield para fazer o upscale";
  document.getElementById("sbvDetalhe").hidden = true;
  document.getElementById("sbvConfirmar").hidden = true;
  sbvMostrar("");
  document.getElementById("sbVisor").hidden = false;
}
function sbvEscolher(i) {
  sbEscolhido = i;
  Array.prototype.slice.call(document.querySelectorAll("#sbvCaixa .sbv-quadro")).forEach(function (q, k) {
    q.className = "sbv-quadro" + (k === i ? " escolhido" : "");
  });
  document.getElementById("sbvQuadroTitulo").textContent = "Quadro " + (i + 1) + " (" + SB_ROTULOS[i] + ")";
  document.getElementById("sbvLegenda").value = sbAberto.legendas[i] || "";
  document.getElementById("sbvConfirmar").hidden = true;
  document.getElementById("sbvDetalhe").hidden = false;
}
function sbvSalvarLegendas() {
  if (!sbAberto || !sbLegendasMudaram) return true;
  var r = ponte(function () { return chromebrothers.salvarLegendasStoryboard(sbAberto.card.id, JSON.stringify(sbAberto.legendas)); });
  if (!r.ok) { sbvMostrar(r.erro || "Não consegui salvar as legendas.", true); return false; }
  sbLegendasMudaram = false;
  return true;
}
function sbvAcao(acao) {
  if (!sbAberto || sbEscolhido < 0) return;
  if (!sbvSalvarLegendas()) return;
  sbvMostrar("Recortando o quadro " + (sbEscolhido + 1) + "…");
  // Deixa a mensagem aparecer antes do recorte (a ponte bloqueia enquanto decodifica a imagem 4K).
  setTimeout(function () { sbvFazerAcao(acao); }, 30);
}
function sbvFazerAcao(acao) {
  if (!sbAberto || sbEscolhido < 0) return;
  var r = ponte(function () { return chromebrothers.acaoNoQuadroStoryboard(sbAberto.card.id, String(sbEscolhido), acao); });
  if (!r.ok) { sbvMostrar(r.erro || "Não deu certo.", true); return; }
  if (acao === "referencia") {
    pintarRefs(r);
    sbvMostrar("Quadro " + (sbEscolhido + 1) + " nas referências do gerador.");
  } else if (acao === "upscale") {
    (r.cards || []).forEach(pintarCard);
    sbvMostrar("Upscale do quadro " + (sbEscolhido + 1) + " pedido: o resultado aparece nos cards do gerador.");
  } else {
    sbvMostrar(r.mensagem || "Feito.");
  }
}
Array.prototype.slice.call(document.querySelectorAll("#abasDoGerador button")).forEach(function (b) {
  b.addEventListener("click", function () { escolherAba(b.getAttribute("data-aba")); });
});
selProp.addEventListener("change", function () { if (abaDoGerador === "storyboard") sbPintarGrade(); });
// MCPs e modelo mudam a contagem e a dica dos ângulos.
mcpsEl.addEventListener("change", function () { if (abaDoGerador !== "imagem") pintarAba(); });
selModelo.addEventListener("change", function () { if (abaDoGerador === "angulos") pintarAba(); });
document.getElementById("sbTextoDoQuadro").addEventListener("input", function () {
  if (sbEditando < 0) return;
  sbQuadros[sbEditando] = this.value;
  sbGuardar();
  document.getElementById("sbLimpar").disabled = sbDividindo || !sbQuadros.some(function (q) { return q.trim(); });
  var b = document.querySelectorAll("#sbGrade button")[sbEditando];
  if (b) {
    var t = this.value.trim();
    b.className = (t ? "com-texto" : "") + " escolhido";
    var corpo = b.querySelector(".txt, .vazio");
    corpo.className = t ? "txt" : "vazio";
    corpo.textContent = t || "+";
  }
});
document.getElementById("sbAnterior").addEventListener("click", function () { sbEditar((sbEditando + SB_QUADROS - 1) % SB_QUADROS); });
document.getElementById("sbProximo").addEventListener("click", function () { sbEditar((sbEditando + 1) % SB_QUADROS); });
document.getElementById("sbPronto").addEventListener("click", function () { sbEditar(-1); });
document.getElementById("sbDividir").addEventListener("click", sbDividir);
document.getElementById("sbLimpar").addEventListener("click", function () {
  sbConfirmar("Apagar o texto dos 9 quadros? (O prompt não muda.)", "Apagar", function () {
    for (var i = 0; i < SB_QUADROS; i++) sbQuadros[i] = "";
    sbGuardar();
    sbEditar(-1);
  });
});
document.getElementById("sbConfirmarNao").addEventListener("click", function () { document.getElementById("sbConfirmar").hidden = true; sbAcaoConfirmada = null; });
document.getElementById("sbConfirmarSim").addEventListener("click", function () {
  document.getElementById("sbConfirmar").hidden = true;
  var acao = sbAcaoConfirmada;
  sbAcaoConfirmada = null;
  if (acao) acao();
});
sbRestaurar();
document.getElementById("sbvFechar").addEventListener("click", function () {
  sbvSalvarLegendas();
  document.getElementById("sbVisor").hidden = true;
  sbAberto = null;
});
document.getElementById("sbvTextos").addEventListener("click", function () {
  var caixa = document.getElementById("sbvCaixa");
  var com = caixa.className.indexOf("com-textos") < 0;
  caixa.className = "sbv-caixa" + (com ? " com-textos" : "");
  this.textContent = com ? "Esconder textos" : "Mostrar textos";
});
document.getElementById("sbvLegenda").addEventListener("input", function () {
  if (!sbAberto || sbEscolhido < 0) return;
  sbAberto.legendas[sbEscolhido] = this.value;
  sbLegendasMudaram = true;
  var q = document.querySelectorAll("#sbvCaixa .sbv-quadro")[sbEscolhido];
  if (q) q.querySelector(".leg").textContent = this.value;
});
document.getElementById("sbvLegenda").addEventListener("change", sbvSalvarLegendas);
document.getElementById("sbvReferencia").addEventListener("click", function () { sbvAcao("referencia"); });
document.getElementById("sbvBiblioteca").addEventListener("click", function () { sbvAcao("biblioteca"); });
document.getElementById("sbvUpscale").addEventListener("click", function () {
  if (sbEscolhido < 0) return;
  document.getElementById("sbvConfirmarTexto").textContent = "Fazer o upscale do quadro " + (sbEscolhido + 1) +
    " para 4K no Higgsfield (Bytedance Image Upscale)? Isso gasta crédito do Higgsfield.";
  document.getElementById("sbvConfirmar").hidden = false;
});
document.getElementById("sbvConfirmarNao").addEventListener("click", function () { document.getElementById("sbvConfirmar").hidden = true; });
document.getElementById("sbvConfirmarSim").addEventListener("click", function () {
  document.getElementById("sbvConfirmar").hidden = true;
  sbvAcao("upscale");
});
document.getElementById("sbvExportar").addEventListener("click", function () {
  if (!sbAberto || !sbvSalvarLegendas()) return;
  sbvMostrar("Montando a imagem com os textos…");
  var id = sbAberto.card.id;
  setTimeout(function () {
    var r = ponte(function () { return chromebrothers.exportarStoryboardComTextos(id); });
    sbvMostrar(r.ok ? (r.mensagem || "Salvo na biblioteca.") : (r.erro || "Não consegui exportar."), !r.ok);
  }, 30);
});
"""
}
