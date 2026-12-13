package com.chromebrothers.navegador.regras

/**
 * Etiquetas dos elementos (personagem, cenário…) acima do prompt dos geradores de imagem e de vídeo:
 * tocar põe `@nome` no texto; embaixo, uma linha diz quais elementos vão entrar e quais `@` não existem.
 * Usa as variáveis `ta`, `ponte` e `mostrar` dos geradores.
 */
object TrechoDosElementosNosGeradores {
    val CSS: String = """
#blocoElementos[hidden], #semElementos[hidden], #dicaElementos[hidden] { display: none !important; }
#chipsElementos { display: flex; flex-wrap: wrap; gap: 6px; }
#chipsElementos button { min-height: 32px; padding: 3px 10px; font-size: 13px; border-radius: 16px; background: #eef2ff; border-color: #c3cdf5; }
#semElementos { font-size: 12px; color: #4a4f57; }
#previaElementos { font-size: 12px; color: #4a4f57; }
#previaElementos .alerta { color: #b00020; }
"""

    val BLOCO: String = """<div class="bloco-ref" id="blocoElementos">
<div class="titulo">Elementos <span id="dicaElementos" style="font-weight:400;color:#4a4f57">(toque para pôr @nome no prompt)</span></div>
<div id="chipsElementos"></div>
<div id="semElementos" hidden>Nenhum elemento ainda. Crie personagens e cenários em “Elementos de geração”, na coleção.</div>
</div>"""

    val PREVIA: String = """<div id="previaElementos"></div>"""

    val JS: String = """
/* ---- Elementos (@nome no prompt) ---- */
var ELEMENTOS = [];
var ICONES_DOS_ELEMENTOS = { personagem: "👤", cenario: "🏞️", objeto: "📦", estilo: "🎨" };
function tokenDoElemento(s) {
  return String(s || "").trim().toLowerCase().normalize("NFD").replace(/[̀-ͯ]/g, "")
    .replace(/[^a-z0-9]+/g, "_").split("_").filter(Boolean).join("_");
}
function carregarElementos() {
  if (typeof chromebrothers === "undefined" || !chromebrothers.listarElementosGeracao) {
    document.getElementById("blocoElementos").hidden = true;
    return;
  }
  var r = ponte(function () { return chromebrothers.listarElementosGeracao("0"); });
  ELEMENTOS = (r && r.ok && r.itens) || [];
  var chips = document.getElementById("chipsElementos");
  chips.innerHTML = "";
  ELEMENTOS.forEach(function (el) {
    var b = document.createElement("button");
    b.type = "button";
    b.textContent = (ICONES_DOS_ELEMENTOS[el.tipo] || "•") + " " + el.nome;
    b.title = "@" + el.token + (el.descricao ? " — " + el.descricao : "");
    b.addEventListener("click", function () { inserirMencao(el.token); });
    chips.appendChild(b);
  });
  document.getElementById("semElementos").hidden = ELEMENTOS.length > 0;
  document.getElementById("dicaElementos").hidden = ELEMENTOS.length === 0;
  pintarPreviaDosElementos();
}
function inserirMencao(token) {
  var texto = ta.value;
  var ini = typeof ta.selectionStart === "number" ? ta.selectionStart : texto.length;
  var fim = typeof ta.selectionEnd === "number" ? ta.selectionEnd : texto.length;
  var antes = texto.substring(0, ini), depois = texto.substring(fim);
  var trecho = (antes && !/\s/.test(antes.slice(-1)) ? " " : "") + "@" + token + (depois && /^\s/.test(depois) ? "" : " ");
  ta.value = antes + trecho + depois;
  var pos = antes.length + trecho.length;
  try { ta.focus(); ta.setSelectionRange(pos, pos); } catch (e) {}
  pintarPreviaDosElementos();
}
function pintarPreviaDosElementos() {
  var el = document.getElementById("previaElementos");
  if (!el) return;
  var vistos = {}, usados = [], desconhecidos = [];
  var re = /@([\p{L}\p{N}_]+)/gu, m;
  while ((m = re.exec(ta.value)) !== null) {
    var t = tokenDoElemento(m[1]);
    if (!t || vistos[t]) continue;
    vistos[t] = true;
    var achado = null;
    for (var i = 0; i < ELEMENTOS.length; i++) if (ELEMENTOS[i].token === t) { achado = ELEMENTOS[i]; break; }
    if (achado) usados.push(achado); else desconhecidos.push("@" + t);
  }
  el.innerHTML = "";
  if (usados.length) {
    var s = document.createElement("div");
    s.textContent = "Vai usar: " + usados.map(function (u) {
      return u.nome + (u.imagens ? " (" + u.imagens + (u.imagens === 1 ? " imagem" : " imagens") + ")" : "");
    }).join(", ") + ". As imagens entram antes das referências abaixo.";
    el.appendChild(s);
  }
  if (desconhecidos.length) {
    var a = document.createElement("div");
    a.className = "alerta";
    a.textContent = "Não existe elemento: " + desconhecidos.join(", ") + " (fica escrito assim).";
    el.appendChild(a);
  }
}
window.__chromebrothersElementosMudaram = carregarElementos;
ta.addEventListener("input", pintarPreviaDosElementos);
document.addEventListener("visibilitychange", function () { if (!document.hidden) carregarElementos(); });
carregarElementos();
"""
}
