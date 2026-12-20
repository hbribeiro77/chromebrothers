package com.chromebrothers.navegador.regras

/**
 * Aba "Ângulos" do gerador de imagem: a imagem de referência vista de outros ângulos de câmera, com zoom.
 * Marca os ângulos (chips) e o zoom; sai uma imagem por ângulo em cada MCP marcado. O prompt do gerador vira
 * "detalhes extras" (opcional). Usa `qtdRefs`, `mcpsMarcados`, `selModelo`, `selProp`, `selRes`, `ta`, `btn`,
 * `ponte`, `mostrar`, `pintarCard`, `projetoDoPedido` do gerador e `abaDoGerador`/`pintarAba` das abas.
 */
object TrechoDosAngulosNoGeradorDeImagem {
    val CSS: String = """
#angRef { font-size: 13px; font-weight: 600; }
#angRef.ok { color: #1b7f3a; }
#angRef.nao { color: #b00020; }
#angChips { display: grid; grid-template-columns: repeat(auto-fill, minmax(120px, 1fr)); gap: 6px; }
#angChips button { min-height: 38px; padding: 4px 8px; font-size: 13px; text-align: center; }
#angChips button.marcado { background: #1a1a1a; color: #fff; border-color: #1a1a1a; font-weight: 600; }
#angZoom { display: flex; border: 1px solid #c9ced6; border-radius: 8px; overflow: hidden; }
#angZoom button { flex: 1; border: 0; border-radius: 0; min-height: 36px; font-size: 13px; }
#angZoom button + button { border-left: 1px solid #c9ced6; }
#angZoom button.marcado { background: #2F6FED; color: #fff; font-weight: 600; }
.ang-titulo { font-weight: 600; font-size: 12px; }
#angDica { font-size: 12px; color: #8a6d00; }
#angDica:empty { display: none; }
"""

    val PAINEL: String = """<div class="sb-info">Gera a imagem de referência (adicione em Referências, acima) vista de outros ângulos: uma imagem por ângulo marcado, em cada MCP. O prompt acima é opcional: detalhes extras para todas.</div>
<div id="angRef"></div>
<div class="ang-titulo">Ângulos <span id="angConta" class="sb-info"></span></div>
<div id="angChips"></div>
<div class="sb-botoes"><button type="button" id="angTodos">Marcar os 4 lados</button><button type="button" id="angNenhum">Desmarcar todos</button></div>
<div class="ang-titulo">Distância da câmera</div>
<div id="angZoom">
<button type="button" data-zoom="longe">Zoom out (mais longe)</button>
<button type="button" data-zoom="igual">Igual</button>
<button type="button" data-zoom="perto">Zoom in (mais perto)</button>
</div>
<div id="angDica"></div>"""

    /** Ids e rótulos dos ângulos (da regra), para os chips. */
    private val LISTA: String = AngulosNaGeracaoDeImagem.ANGULOS.joinToString(",") { "[\"" + it.id + "\",\"" + it.rotulo + "\"]" }

    val JS: String = """
/* ---- Aba Ângulos ---- */
var ANG_LISTA = [""" + LISTA + """];
var ANG_MAXIMO = """ + AngulosNaGeracaoDeImagem.MAXIMO + """;
var angMarcados = {};
var angZoom = "igual";
function angEscolhidos() { return ANG_LISTA.filter(function (a) { return angMarcados[a[0]]; }).map(function (a) { return a[0]; }); }
function angGuardar() {
  if (typeof chromebrothers === "undefined" || !chromebrothers.guardarFormularioDoGerador) return;
  try { chromebrothers.guardarFormularioDoGerador("angulos", JSON.stringify({ lista: angEscolhidos(), zoom: angZoom })); } catch (e) {}
}
function angRestaurar() {
  if (typeof chromebrothers === "undefined" || !chromebrothers.formularioDoGerador) return;
  var f = ponte(function () { return chromebrothers.formularioDoGerador("angulos"); });
  if (!f || !Array.isArray(f.lista)) return;
  angMarcados = {};
  f.lista.forEach(function (id) { angMarcados[id] = true; });
  if (f.zoom === "longe" || f.zoom === "igual" || f.zoom === "perto") angZoom = f.zoom;
}
/** Pode gerar? (referência e ao menos um ângulo) — usado por pintarAba. */
function angPronto() { return qtdRefs > 0 && angEscolhidos().length > 0 && angEscolhidos().length <= ANG_MAXIMO; }
function angRotuloDoBotao() {
  var n = angEscolhidos().length * Math.max(1, mcpsMarcados().length);
  return n ? "Gerar ângulos (" + n + (n === 1 ? " imagem)" : " imagens)") : "Gerar ângulos";
}
function angPintar() {
  var ref = document.getElementById("angRef");
  if (qtdRefs > 0) { ref.textContent = "✓ " + qtdRefs + (qtdRefs === 1 ? " imagem de referência." : " imagens de referência (vão todas em cada ângulo)."); ref.className = "ok"; }
  else { ref.textContent = "⚠ Adicione a imagem de referência em Referências, acima."; ref.className = "nao"; }
  var chips = document.getElementById("angChips");
  chips.innerHTML = "";
  ANG_LISTA.forEach(function (a) {
    var b = document.createElement("button");
    b.type = "button";
    b.textContent = a[1];
    b.className = angMarcados[a[0]] ? "marcado" : "";
    b.addEventListener("click", function () {
      if (angMarcados[a[0]]) delete angMarcados[a[0]];
      else if (angEscolhidos().length < ANG_MAXIMO) angMarcados[a[0]] = true;
      angGuardar();
      pintarAba();
    });
    chips.appendChild(b);
  });
  var n = angEscolhidos().length, m = Math.max(1, mcpsMarcados().length);
  document.getElementById("angConta").textContent = n
    ? "(" + n + " marcado" + (n === 1 ? "" : "s") + (m > 1 ? " × " + m + " MCPs" : "") + (n >= ANG_MAXIMO ? " · máximo" : "") + ")"
    : "(toque para marcar)";
  Array.prototype.slice.call(document.querySelectorAll("#angZoom button")).forEach(function (b) {
    b.className = b.getAttribute("data-zoom") === angZoom ? "marcado" : "";
  });
  var dica = "";
  if (mcpsMarcados().indexOf("higgsfield") >= 0 && String(selModelo.value).indexOf("angles") < 0) {
    dica = "Dica: no Higgsfield, o modelo 3D Jutsu Angles é feito para mudar o ângulo da câmera.";
  }
  document.getElementById("angDica").textContent = dica;
}
function gerarAngulos() {
  var mcps = mcpsMarcados();
  if (!qtdRefs) { mostrar("Adicione a imagem de referência antes.", true); return; }
  var lista = angEscolhidos();
  if (!lista.length) { mostrar("Marque pelo menos um ângulo.", true); return; }
  if (!mcps.length) { mostrar("Marque pelo menos um MCP.", true); return; }
  if (!selModelo.value) { mostrar("Escolha um modelo.", true); return; }
  var pedido = JSON.stringify({
    projeto: projetoDoPedido(),
    mcps: mcps,
    mcp: mcps[0],
    prompt: ta.value,
    modelo: selModelo.value,
    quantidade: 1,
    temReferencia: true,
    proporcao: selProp.value || "1:1",
    resolucao: selRes.value || "1k",
    angulos: { lista: lista, zoom: angZoom }
  });
  var r = ponte(function () { return chromebrothers.gerarImagensMcp(pedido); });
  if (!r.ok) { mostrar(r.erro || "Não foi possível pedir os ângulos.", true); return; }
  var novos = r.cards || [];
  novos.forEach(pintarCard);
  mostrar((novos.length === 1 ? "1 ângulo pedido." : novos.length + " imagens de ângulos pedidas.") + (r.aviso ? " " + r.aviso : ""), !!r.aviso);
}
document.getElementById("angTodos").addEventListener("click", function () {
  ["frente", "perfil_esquerdo", "costas", "perfil_direito"].forEach(function (id) { angMarcados[id] = true; });
  angGuardar();
  pintarAba();
});
document.getElementById("angNenhum").addEventListener("click", function () { angMarcados = {}; angGuardar(); pintarAba(); });
Array.prototype.slice.call(document.querySelectorAll("#angZoom button")).forEach(function (b) {
  b.addEventListener("click", function () { angZoom = b.getAttribute("data-zoom"); angGuardar(); pintarAba(); });
});
angRestaurar();
"""
}
