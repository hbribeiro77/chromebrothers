package com.chromebrothers.navegador.regras

/**
 * Elementos (personagem, cenário…) nos geradores de imagem e de vídeo:
 * - "Neste pedido": só os elementos que já estão no prompt (`@nome`), com miniatura e ✕ para tirar;
 * - "＋ Elemento" abre um seletor com miniaturas, busca, filtro por tipo e seleção de vários
 *   (toque longo amplia: todas as imagens e a descrição);
 * - digitar `@` no prompt abre uma lista que filtra enquanto se digita;
 * - "⚙" abre a tela "Elementos de geração" para criar e editar.
 * Usa as variáveis `ta`, `ponte` e `mostrar` dos geradores (e, se houver, `qtdRefs`, `MAX_IMAGENS`, `MAX_VIDEOS`).
 */
object TrechoDosElementosNosGeradores {
    val CSS: String = """
#blocoElementos[hidden], #semElementos[hidden], #dicaElementos[hidden], #seletorElementos[hidden],
#listaArroba[hidden], #detalheElemento[hidden], #gradeElementos[hidden], #filtrosElementos[hidden] { display: none !important; }
.acoes-el { display: flex; gap: 6px; }
.acoes-el button { min-height: 30px; padding: 2px 10px; font-size: 13px; font-weight: 500; }
#usadosElementos { display: flex; flex-wrap: wrap; gap: 6px; }
.usado-el { display: inline-flex; align-items: center; gap: 6px; min-height: 34px; padding: 2px 4px 2px 2px; border: 1px solid #c3cdf5; background: #eef2ff; border-radius: 18px; font-size: 13px; }
.usado-el img, .usado-el .sem-foto { width: 30px; height: 30px; border-radius: 15px; object-fit: cover; background: #dfe5fb; display: inline-flex; align-items: center; justify-content: center; font-size: 15px; }
.usado-el button { min-height: 26px; min-width: 26px; padding: 0 6px; border: none; background: transparent; font-size: 14px; color: #4a4f57; }
#semElementos, #dicaElementos { font-size: 12px; color: #4a4f57; }
#previaElementos { font-size: 12px; color: #4a4f57; }
#previaElementos .alerta { color: #b00020; }
#listaArroba { position: fixed; z-index: 40; border: 1px solid #c3cdf5; border-radius: 10px; background: #fff; box-shadow: 0 4px 14px rgba(0,0,0,.18); display: flex; overflow: hidden; }
#itensArroba { flex: 1; min-width: 0; max-height: 240px; overflow-y: auto; overscroll-behavior: contain; scrollbar-width: none; }
#itensArroba::-webkit-scrollbar { display: none; }
#trilhoArroba { flex: 0 0 26px; position: relative; background: #f1f4fd; border-left: 1px solid #dfe5fb; touch-action: none; }
#trilhoArroba[hidden] { display: none !important; }
#polegarArroba { position: absolute; left: 5px; right: 5px; min-height: 32px; border-radius: 8px; background: #8f9fd6; }
#listaArroba button { display: flex; align-items: center; gap: 8px; width: 100%; min-height: 40px; border: none; border-radius: 0; background: transparent; text-align: left; font-size: 14px; padding: 4px 10px; }
#listaArroba button.ativo, #listaArroba button:active { background: #eef2ff; }
#listaArroba img, #listaArroba .sem-foto { width: 32px; height: 32px; border-radius: 6px; object-fit: cover; background: #dfe5fb; display: inline-flex; align-items: center; justify-content: center; }
#listaArroba .token { color: #6a707a; font-size: 12px; margin-left: auto; }
#seletorElementos { position: fixed; inset: 0; z-index: 50; background: rgba(0,0,0,.45); display: flex; align-items: stretch; justify-content: center; padding: 12px; }
#seletorElementos .caixa { background: #fff; border-radius: 14px; width: 100%; max-width: 1100px; display: flex; flex-direction: column; overflow: hidden; }
#seletorElementos .topo { display: flex; align-items: center; gap: 8px; padding: 12px 14px 8px; }
#seletorElementos .topo h2 { margin: 0; font-size: 17px; flex: 0 0 auto; }
#buscaElementos { flex: 1; min-width: 80px; min-height: 36px; font-size: 14px; padding: 4px 10px; border: 1px solid #c9ced6; border-radius: 8px; }
#seletorElementos .topo button { min-height: 36px; padding: 2px 12px; white-space: nowrap; }
@media (max-width: 600px) {
  #seletorElementos { padding: 6px; }
  #seletorElementos .topo { flex-wrap: wrap; }
  #seletorElementos .topo h2 { flex: 1; }
  #buscaElementos { order: 10; flex: 1 1 100%; }
}
#filtrosElementos { display: flex; gap: 6px; padding: 0 14px 8px; overflow-x: auto; }
#filtrosElementos button { min-height: 32px; padding: 2px 12px; font-size: 13px; border-radius: 16px; white-space: nowrap; }
#filtrosElementos button.ativo { background: #2F6FED; color: #fff; border-color: #2F6FED; }
#gradeElementos { flex: 1; overflow-y: auto; padding: 4px 14px 14px; display: grid; grid-template-columns: repeat(auto-fill, minmax(132px, 1fr)); grid-auto-rows: max-content; gap: 10px; align-content: start; min-height: 0; }
.cartao-el { cursor: pointer; position: relative; border: 2px solid #e2e6ee; border-radius: 12px; overflow: hidden; background: #f7f8fb; padding: 0; text-align: left; min-height: 0; display: flex; flex-direction: column; user-select: none; -webkit-user-select: none; -webkit-touch-callout: none; }
.cartao-el.marcado { border-color: #2F6FED; background: #eef2ff; }
.cartao-el .foto { flex: 0 0 auto; width: 100%; aspect-ratio: 1 / 1; object-fit: cover; background: #dfe5fb; display: flex; align-items: center; justify-content: center; font-size: 34px; pointer-events: none; }
.cartao-el .nome { font-size: 13px; font-weight: 600; padding: 6px 8px 0; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.cartao-el .info { font-size: 11px; color: #6a707a; padding: 0 8px 7px; }
.cartao-el .marca { position: absolute; top: 6px; right: 6px; width: 24px; height: 24px; border-radius: 12px; background: rgba(255,255,255,.9); border: 2px solid #9aa3b2; display: flex; align-items: center; justify-content: center; font-size: 14px; font-weight: 700; color: #fff; pointer-events: none; }
.cartao-el.marcado .marca { background: #2F6FED; border-color: #2F6FED; }
.cartao-el .ja { position: absolute; top: 6px; left: 6px; background: rgba(0,0,0,.65); color: #fff; font-size: 10px; padding: 1px 6px; border-radius: 8px; pointer-events: none; }
#vazioDoSeletor { grid-column: 1 / -1; color: #4a4f57; font-size: 13px; padding: 20px 0; text-align: center; }
#detalheElemento { flex: 1; overflow-y: auto; padding: 4px 14px 14px; }
#detalheElemento .fotos { display: flex; gap: 8px; overflow-x: auto; padding-bottom: 6px; }
#detalheElemento .fotos img { height: 260px; max-width: 80%; border-radius: 10px; object-fit: contain; background: #111; }
#detalheElemento .desc { font-size: 14px; color: #2b2f36; white-space: pre-wrap; margin: 8px 0; }
#detalheElemento .token { font-size: 12px; color: #6a707a; }
#seletorElementos .rodape { display: flex; align-items: center; gap: 8px; padding: 10px 14px; border-top: 1px solid #e2e6ee; }
#avisoDoSeletor { flex: 1; min-width: 0; font-size: 12px; color: #4a4f57; }
#avisoDoSeletor.alerta { color: #b00020; }
#seletorElementos .rodape button { min-height: 40px; padding: 4px 18px; width: auto; flex: 0 0 auto; }
"""

    val BLOCO: String = """<div class="bloco-ref" id="blocoElementos">
<div class="titulo titulo-com-acao">Elementos <span class="acoes-el"><button type="button" id="btnEscolherElementos">＋ Elemento</button><button type="button" id="btnGerenciarElementos" title="Criar e editar elementos">⚙ Gerenciar</button></span></div>
<div id="usadosElementos"></div>
<div id="dicaElementos" hidden>Nenhum elemento neste pedido. Toque em ＋ Elemento ou digite @ no prompt.</div>
<div id="semElementos" hidden>Nenhum elemento ainda. Toque em ⚙ Gerenciar para criar personagens, cenários e objetos.</div>
</div>
<div id="listaArroba" hidden><div id="itensArroba"></div><div id="trilhoArroba" hidden title="Arraste para rolar"><div id="polegarArroba"></div></div></div>
<div id="seletorElementos" hidden role="dialog" aria-label="Escolher elementos"><div class="caixa">
<div class="topo"><h2 id="tituloDoSeletor">Elementos</h2><input id="buscaElementos" type="search" placeholder="Buscar por nome" autocomplete="off"><button type="button" id="btnGerenciarNoSeletor" title="Criar e editar elementos">⚙ Gerenciar</button><button type="button" id="btnFecharSeletor" title="Fechar">✕</button></div>
<div id="filtrosElementos"></div>
<div id="gradeElementos"></div>
<div id="detalheElemento" hidden></div>
<div class="rodape"><div id="avisoDoSeletor"></div><button type="button" id="btnCancelarSeletor">Cancelar</button><button type="button" id="btnConfirmarSeletor" class="principal">Pronto</button></div>
</div></div>"""

    // A lista do @ flutua junto do prompt, onde estiver visível (o teclado na tela cobria a lista fixa).
    val PREVIA: String = """<div id="previaElementos"></div>"""

    val JS: String = """
/* ---- Elementos (@nome no prompt) ---- */
var ELEMENTOS = [];
var MINIATURAS_DOS_ELEMENTOS = {};
var ICONES_DOS_ELEMENTOS = { personagem: "👤", cenario: "🏞️", objeto: "📦", estilo: "🎨" };
var TIPOS_DOS_ELEMENTOS = [];
var LIMITE_DE_IMAGENS_DO_ELEMENTO = 10, LIMITE_DE_VIDEOS_DO_ELEMENTO = 3;
function tokenDoElemento(s) {
  return String(s || "").trim().toLowerCase().normalize("NFD").replace(/[̀-ͯ]/g, "")
    .replace(/[^a-z0-9]+/g, "_").split("_").filter(Boolean).join("_");
}
function elementoPorToken(t) {
  for (var i = 0; i < ELEMENTOS.length; i++) if (ELEMENTOS[i].token === t) return ELEMENTOS[i];
  return null;
}
function iconeDoElemento(el) { return ICONES_DOS_ELEMENTOS[el.tipo] || "•"; }
/** Miniatura (img) ou o ícone do tipo; [classe] vale para os dois (sem ela, o ícone usa "sem-foto"). */
function fotoDoElemento(el, classe) {
  var src = MINIATURAS_DOS_ELEMENTOS[el.id];
  var f;
  if (src) { f = document.createElement("img"); f.src = src; f.alt = ""; }
  else { f = document.createElement("span"); f.textContent = iconeDoElemento(el); }
  f.className = classe || (src ? "" : "sem-foto");
  return f;
}
function carregarElementos() {
  if (typeof chromebrothers === "undefined" || !chromebrothers.listarElementosGeracao) {
    document.getElementById("blocoElementos").hidden = true;
    return;
  }
  var r = ponte(function () { return chromebrothers.listarElementosGeracao("0"); });
  ELEMENTOS = (r && r.ok && r.itens) || [];
  TIPOS_DOS_ELEMENTOS = (r && r.tipos) || TIPOS_DOS_ELEMENTOS;
  if (r && typeof r.limiteDeImagens === "number") LIMITE_DE_IMAGENS_DO_ELEMENTO = r.limiteDeImagens;
  if (r && typeof r.limiteDeVideos === "number") LIMITE_DE_VIDEOS_DO_ELEMENTO = r.limiteDeVideos;
  pintarPreviaDosElementos();
  // As miniaturas vêm depois, para a tela não esperar por elas.
  setTimeout(carregarMiniaturasDosElementos, 0);
}
function carregarMiniaturasDosElementos() {
  var r = ponte(function () { return chromebrothers.listarElementosGeracao("1"); });
  var novas = {};
  ((r && r.ok && r.itens) || []).forEach(function (el) { if (el.miniatura) novas[el.id] = el.miniatura; });
  MINIATURAS_DOS_ELEMENTOS = novas;
  pintarPreviaDosElementos();
  if (!document.getElementById("seletorElementos").hidden) pintarSeletor();
}
/** Tokens dos elementos que existem e estão no prompt, na ordem em que aparecem. */
function tokensNoPrompt() {
  var vistos = {}, usados = [], desconhecidos = [];
  var emDigitacao = document.activeElement === ta ? arrobaNoCursor() : null;
  var re = /@([\p{L}\p{N}_]+)/gu, m;
  while ((m = re.exec(ta.value)) !== null) {
    var t = tokenDoElemento(m[1]);
    if (!t || vistos[t]) continue;
    vistos[t] = true;
    var el = elementoPorToken(t);
    if (el) usados.push(el);
    else if (!(emDigitacao && m.index === emDigitacao.inicio)) desconhecidos.push("@" + t);
  }
  return { usados: usados, desconhecidos: desconhecidos };
}
function inserirMencao(token) {
  var texto = ta.value;
  var ini = typeof ta.selectionStart === "number" ? ta.selectionStart : texto.length;
  var fim = typeof ta.selectionEnd === "number" ? ta.selectionEnd : texto.length;
  var antes = texto.substring(0, ini), depois = texto.substring(fim);
  var trecho = (antes && !/\s/.test(antes.slice(-1)) ? " " : "") + "@" + token + (depois && /^\s/.test(depois) ? "" : " ");
  ta.value = antes + trecho + depois;
  var pos = antes.length + trecho.length;
  try { ta.setSelectionRange(pos, pos); } catch (e) {}
  avisarMudancaNoPrompt();
}
/** Tira todas as menções de [token] do prompt (com o espaço que vinha depois). */
function tirarMencao(token) {
  ta.value = ta.value.replace(/(^|\s)@([\p{L}\p{N}_]+)[ \t]?/gu, function (m, antes, t) {
    return tokenDoElemento(t) === token ? antes : m;
  });
  avisarMudancaNoPrompt();
}
/** O prompt mudou por código: avisa os geradores (rascunho, contadores) como se fosse digitado. */
function avisarMudancaNoPrompt() {
  try { ta.dispatchEvent(new Event("input", { bubbles: true })); } catch (e) { pintarPreviaDosElementos(); }
}
function imagensQueVao(el) {
  return Math.min(el.imagens || 0, LIMITE_DE_IMAGENS_DO_ELEMENTO) + Math.min(el.videos || 0, LIMITE_DE_VIDEOS_DO_ELEMENTO);
}
function textoDasImagens(el) {
  var partes = [];
  if (el.imagens) partes.push(el.imagens + (el.imagens === 1 ? " imagem" : " imagens"));
  if (el.videos) partes.push(el.videos + (el.videos === 1 ? " vídeo" : " vídeos"));
  return partes.join(" + ") || "sem imagem";
}
function pintarPreviaDosElementos() {
  var r = tokensNoPrompt();
  var caixa = document.getElementById("usadosElementos");
  caixa.innerHTML = "";
  r.usados.forEach(function (el) {
    var c = document.createElement("span");
    c.className = "usado-el";
    c.title = "@" + el.token + (el.descricao ? " — " + el.descricao : "");
    c.appendChild(fotoDoElemento(el));
    var n = document.createElement("span");
    n.textContent = el.nome;
    c.appendChild(n);
    var x = document.createElement("button");
    x.type = "button";
    x.textContent = "✕";
    x.title = "Tirar do prompt";
    x.addEventListener("click", function () { tirarMencao(el.token); });
    c.appendChild(x);
    caixa.appendChild(c);
  });
  document.getElementById("semElementos").hidden = ELEMENTOS.length > 0;
  document.getElementById("dicaElementos").hidden = ELEMENTOS.length === 0 || r.usados.length > 0;
  var el = document.getElementById("previaElementos");
  if (!el) return;
  el.innerHTML = "";
  if (r.usados.length) {
    var s = document.createElement("div");
    s.textContent = "Vai usar: " + r.usados.map(function (u) {
      return u.nome + (u.imagens ? " (" + u.imagens + (u.imagens === 1 ? " imagem" : " imagens") + ")" : "");
    }).join(", ") + ". As imagens entram antes das referências abaixo.";
    el.appendChild(s);
  }
  if (r.desconhecidos.length) {
    var a = document.createElement("div");
    a.className = "alerta";
    a.textContent = "Não existe elemento: " + r.desconhecidos.join(", ") + " (fica escrito assim).";
    el.appendChild(a);
  }
}

/* ---- Seletor com miniaturas ---- */
var selecaoDoSeletor = {};   // token -> true
var filtroDoSeletor = "";    // tipo ("" = todos)
var detalheAberto = null;
function abrirSeletorDeElementos() {
  selecaoDoSeletor = {};
  tokensNoPrompt().usados.forEach(function (el) { selecaoDoSeletor[el.token] = true; });
  filtroDoSeletor = "";
  detalheAberto = null;
  document.getElementById("buscaElementos").value = "";
  document.getElementById("seletorElementos").hidden = false;
  pintarSeletor();
}
function fecharSeletorDeElementos() {
  document.getElementById("seletorElementos").hidden = true;
  detalheAberto = null;
}
function elementosFiltrados() {
  var busca = tokenDoElemento(document.getElementById("buscaElementos").value);
  return ELEMENTOS.filter(function (el) {
    if (filtroDoSeletor && el.tipo !== filtroDoSeletor) return false;
    if (!busca) return true;
    return el.token.indexOf(busca) >= 0 || tokenDoElemento(el.descricao).indexOf(busca) >= 0;
  });
}
function pintarSeletor() {
  var filtros = document.getElementById("filtrosElementos");
  filtros.innerHTML = "";
  var contagem = {};
  ELEMENTOS.forEach(function (el) { contagem[el.tipo] = (contagem[el.tipo] || 0) + 1; });
  var opcoes = [{ id: "", rotulo: "Todos", n: ELEMENTOS.length }];
  TIPOS_DOS_ELEMENTOS.forEach(function (t) { if (contagem[t.id]) opcoes.push({ id: t.id, rotulo: (ICONES_DOS_ELEMENTOS[t.id] || "") + " " + t.rotulo, n: contagem[t.id] }); });
  opcoes.forEach(function (o) {
    var b = document.createElement("button");
    b.type = "button";
    b.textContent = o.rotulo + " (" + o.n + ")";
    if (o.id === filtroDoSeletor) b.className = "ativo";
    b.addEventListener("click", function () { filtroDoSeletor = o.id; detalheAberto = null; pintarSeletor(); });
    filtros.appendChild(b);
  });
  var grade = document.getElementById("gradeElementos");
  var detalhe = document.getElementById("detalheElemento");
  grade.hidden = !!detalheAberto;
  detalhe.hidden = !detalheAberto;
  document.getElementById("filtrosElementos").hidden = !!detalheAberto;
  if (detalheAberto) pintarDetalhe(detalheAberto);
  else {
    grade.innerHTML = "";
    var noPrompt = {};
    tokensNoPrompt().usados.forEach(function (el) { noPrompt[el.token] = true; });
    var lista = elementosFiltrados();
    lista.forEach(function (el) { grade.appendChild(cartaoDoElemento(el, noPrompt[el.token])); });
    if (!lista.length) {
      var v = document.createElement("div");
      v.id = "vazioDoSeletor";
      v.textContent = ELEMENTOS.length ? "Nenhum elemento com esse nome." : "Nenhum elemento ainda. Toque em ⚙ Gerenciar para criar.";
      grade.appendChild(v);
    }
  }
  pintarRodapeDoSeletor();
}
function cartaoDoElemento(el, jaNoPrompt) {
  // div (e não button): o estilo geral de botão dos geradores espremia o nome.
  var c = document.createElement("div");
  c.setAttribute("role", "button");
  c.tabIndex = 0;
  c.className = "cartao-el" + (selecaoDoSeletor[el.token] ? " marcado" : "");
  c.title = "@" + el.token + (el.descricao ? " — " + el.descricao : "");
  c.appendChild(fotoDoElemento(el, "foto"));
  var n = document.createElement("div"); n.className = "nome"; n.textContent = el.nome; c.appendChild(n);
  var i = document.createElement("div"); i.className = "info"; i.textContent = iconeDoElemento(el) + " " + (el.rotulo || el.tipo) + " · " + textoDasImagens(el); c.appendChild(i);
  var m = document.createElement("span"); m.className = "marca"; m.textContent = selecaoDoSeletor[el.token] ? "✓" : ""; c.appendChild(m);
  if (jaNoPrompt) { var j = document.createElement("span"); j.className = "ja"; j.textContent = "no prompt"; c.appendChild(j); }
  // Toque marca/desmarca; toque longo (ou botão direito) amplia.
  var timer = null, longo = false;
  function cancelar() { if (timer) { clearTimeout(timer); timer = null; } }
  c.addEventListener("pointerdown", function () {
    longo = false; cancelar();
    timer = setTimeout(function () { timer = null; longo = true; detalheAberto = el; pintarSeletor(); }, 500);
  });
  c.addEventListener("pointerup", cancelar);
  c.addEventListener("pointercancel", cancelar);
  c.addEventListener("pointerleave", cancelar);
  c.addEventListener("contextmenu", function (e) { e.preventDefault(); });
  c.addEventListener("click", function () {
    if (longo) { longo = false; return; }
    if (selecaoDoSeletor[el.token]) delete selecaoDoSeletor[el.token]; else selecaoDoSeletor[el.token] = true;
    c.classList.toggle("marcado", !!selecaoDoSeletor[el.token]);
    m.textContent = selecaoDoSeletor[el.token] ? "✓" : "";
    pintarRodapeDoSeletor();
  });
  return c;
}
function pintarDetalhe(el) {
  var d = document.getElementById("detalheElemento");
  d.innerHTML = "";
  var voltar = document.createElement("button");
  voltar.type = "button";
  voltar.textContent = "‹ Voltar";
  voltar.addEventListener("click", function () { detalheAberto = null; pintarSeletor(); });
  d.appendChild(voltar);
  var t = document.createElement("h3");
  t.style.margin = "10px 0 6px";
  t.textContent = iconeDoElemento(el) + " " + el.nome;
  d.appendChild(t);
  var fotos = document.createElement("div");
  fotos.className = "fotos";
  d.appendChild(fotos);
  var r = ponte(function () { return chromebrothers.imagensDoElementoGeracao ? chromebrothers.imagensDoElementoGeracao(el.id) : "{}"; });
  var imgs = (r && r.ok && r.imagens) || [];
  if (!imgs.length && MINIATURAS_DOS_ELEMENTOS[el.id]) imgs = [{ src: MINIATURAS_DOS_ELEMENTOS[el.id] }];
  imgs.forEach(function (im) { var i = document.createElement("img"); i.src = im.src; i.alt = im.video ? "vídeo" : ""; i.title = im.video ? "Quadro do vídeo" : ""; fotos.appendChild(i); });
  if (!imgs.length) { var s = document.createElement("div"); s.className = "token"; s.textContent = "Sem imagens."; fotos.appendChild(s); }
  var desc = document.createElement("div");
  desc.className = "desc";
  desc.textContent = el.descricao || "Sem descrição.";
  d.appendChild(desc);
  var tok = document.createElement("div");
  tok.className = "token";
  tok.textContent = "@" + el.token + " · " + (el.rotulo || el.tipo) + " · " + textoDasImagens(el);
  d.appendChild(tok);
  var marcar = document.createElement("button");
  marcar.type = "button";
  marcar.className = "principal";
  marcar.style.marginTop = "10px";
  marcar.textContent = selecaoDoSeletor[el.token] ? "✓ Escolhido (toque para tirar)" : "Escolher este";
  marcar.addEventListener("click", function () {
    if (selecaoDoSeletor[el.token]) delete selecaoDoSeletor[el.token]; else selecaoDoSeletor[el.token] = true;
    detalheAberto = null;
    pintarSeletor();
  });
  d.appendChild(marcar);
}
function pintarRodapeDoSeletor() {
  var escolhidos = ELEMENTOS.filter(function (el) { return selecaoDoSeletor[el.token]; });
  var aviso = document.getElementById("avisoDoSeletor");
  var imagens = 0;
  escolhidos.forEach(function (el) { imagens += imagensQueVao(el); });
  var refs = (typeof qtdRefs === "number" ? qtdRefs : 0) - (typeof qtdAudios === "number" ? qtdAudios : 0);
  var maximo = typeof MAX_IMAGENS === "number" ? MAX_IMAGENS + (typeof MAX_VIDEOS === "number" ? MAX_VIDEOS : 0) : -1;
  var texto = escolhidos.length
    ? escolhidos.length + (escolhidos.length === 1 ? " escolhido" : " escolhidos") + " · " + imagens + (imagens === 1 ? " imagem" : " imagens") + (refs ? " + " + refs + " na lista de referências" : "")
    : "Toque para escolher; toque longo para ver as imagens.";
  var passa = maximo >= 0 && escolhidos.length && imagens + refs > maximo;
  if (passa) texto += " — o modelo escolhido aceita até " + maximo + ": algumas não vão entrar.";
  aviso.textContent = texto;
  aviso.className = passa ? "alerta" : "";
}
/** Aplica a seleção: põe no prompt os novos e tira os desmarcados. */
function confirmarSeletor() {
  var antes = {};
  tokensNoPrompt().usados.forEach(function (el) { antes[el.token] = true; });
  Object.keys(antes).forEach(function (t) { if (!selecaoDoSeletor[t]) tirarMencao(t); });
  ELEMENTOS.forEach(function (el) { if (selecaoDoSeletor[el.token] && !antes[el.token]) inserirMencao(el.token); });
  fecharSeletorDeElementos();
}
function abrirGerenciadorDeElementos() {
  var r = ponte(function () { return chromebrothers.abrirElementosGeracao ? chromebrothers.abrirElementosGeracao() : "{}"; });
  if (!r || !r.ok) mostrar((r && r.erro) || "Abra “Elementos de geração” pelo menu.", true);
}
document.getElementById("btnEscolherElementos").addEventListener("click", abrirSeletorDeElementos);
document.getElementById("btnGerenciarElementos").addEventListener("click", abrirGerenciadorDeElementos);
document.getElementById("btnGerenciarNoSeletor").addEventListener("click", function () { fecharSeletorDeElementos(); abrirGerenciadorDeElementos(); });
document.getElementById("btnFecharSeletor").addEventListener("click", fecharSeletorDeElementos);
document.getElementById("btnCancelarSeletor").addEventListener("click", fecharSeletorDeElementos);
document.getElementById("btnConfirmarSeletor").addEventListener("click", confirmarSeletor);
document.getElementById("buscaElementos").addEventListener("input", function () { detalheAberto = null; pintarSeletor(); });
document.getElementById("seletorElementos").addEventListener("click", function (e) { if (e.target === this) fecharSeletorDeElementos(); });

/* ---- Lista do @ enquanto se digita ---- */
var opcoesDoArroba = [], indiceDoArroba = 0;
/** O "@parcial" logo antes do cursor: {inicio, texto} ou null. */
function arrobaNoCursor() {
  if (typeof ta.selectionStart !== "number" || ta.selectionStart !== ta.selectionEnd) return null;
  var antes = ta.value.substring(0, ta.selectionStart);
  var i = antes.lastIndexOf("@");
  if (i < 0) return null;
  if (i > 0 && !/\s/.test(antes.charAt(i - 1))) return null;
  var parcial = antes.substring(i + 1);
  if (/[^\p{L}\p{N}_]/u.test(parcial)) return null;
  return { inicio: i, texto: parcial };
}
function pintarListaDoArroba() {
  var lista = document.getElementById("listaArroba");
  var itens = document.getElementById("itensArroba");
  var a = ELEMENTOS.length ? arrobaNoCursor() : null;
  if (!a) { lista.hidden = true; opcoesDoArroba = []; return; }
  var busca = tokenDoElemento(a.texto);
  opcoesDoArroba = ELEMENTOS.filter(function (el) { return !busca || el.token.indexOf(busca) >= 0; }).slice(0, 60);
  if (!opcoesDoArroba.length) { lista.hidden = true; return; }
  if (indiceDoArroba >= opcoesDoArroba.length) indiceDoArroba = 0;
  itens.innerHTML = "";
  opcoesDoArroba.forEach(function (el, k) {
    var b = document.createElement("button");
    b.type = "button";
    if (k === indiceDoArroba) b.className = "ativo";
    b.appendChild(fotoDoElemento(el));
    var n = document.createElement("span"); n.textContent = el.nome; b.appendChild(n);
    var t = document.createElement("span"); t.className = "token"; t.textContent = "@" + el.token; b.appendChild(t);
    // Escolhe só num toque parado: arrastar rola a lista sem escolher nada.
    var inicio = null;
    b.addEventListener("pointerdown", function (e) { inicio = { y: e.clientY, x: e.clientX, rolagem: itens.scrollTop }; });
    b.addEventListener("pointercancel", function () { inicio = null; });
    b.addEventListener("pointerup", function (e) {
      if (!inicio) return;
      var parado = Math.abs(e.clientY - inicio.y) < 10 && Math.abs(e.clientX - inicio.x) < 10 && Math.abs(itens.scrollTop - inicio.rolagem) < 4;
      inicio = null;
      if (parado) { e.preventDefault(); completarArroba(el); }
    });
    itens.appendChild(b);
  });
  lista.hidden = false;
  posicionarListaDoArroba();
  var ativo = itens.querySelector("button.ativo");
  if (ativo && ativo.scrollIntoView) ativo.scrollIntoView({ block: "nearest" });
  atualizarTrilhoDoArroba();
}
/** Barra de rolagem da lista do @: aparece só quando há mais itens do que cabem. */
function atualizarTrilhoDoArroba() {
  var itens = document.getElementById("itensArroba");
  var trilho = document.getElementById("trilhoArroba");
  var polegar = document.getElementById("polegarArroba");
  var sobra = itens.scrollHeight - itens.clientHeight;
  trilho.hidden = sobra <= 1;
  if (trilho.hidden) return;
  var altura = trilho.clientHeight;
  var alturaDoPolegar = Math.max(32, altura * itens.clientHeight / itens.scrollHeight);
  polegar.style.height = alturaDoPolegar + "px";
  polegar.style.top = ((altura - alturaDoPolegar) * itens.scrollTop / sobra) + "px";
}
(function () {
  var itens = document.getElementById("itensArroba");
  var trilho = document.getElementById("trilhoArroba");
  var polegar = document.getElementById("polegarArroba");
  var arraste = null;
  function rolarPara(y) {
    var altura = trilho.clientHeight, alturaDoPolegar = polegar.offsetHeight;
    var r = trilho.getBoundingClientRect();
    var topo = Math.min(Math.max(0, y - r.top - arraste), Math.max(1, altura - alturaDoPolegar));
    itens.scrollTop = topo / Math.max(1, altura - alturaDoPolegar) * (itens.scrollHeight - itens.clientHeight);
  }
  itens.addEventListener("scroll", atualizarTrilhoDoArroba);
  trilho.addEventListener("pointerdown", function (e) {
    e.preventDefault();
    var p = polegar.getBoundingClientRect();
    // No polegar: arrasta de onde pegou; fora dele: pula com o polegar centrado no dedo.
    arraste = (e.clientY >= p.top && e.clientY <= p.bottom) ? e.clientY - p.top : polegar.offsetHeight / 2;
    try { trilho.setPointerCapture(e.pointerId); } catch (x) {}
    rolarPara(e.clientY);
  });
  trilho.addEventListener("pointermove", function (e) { if (arraste !== null) { e.preventDefault(); rolarPara(e.clientY); } });
  function soltar() { arraste = null; }
  trilho.addEventListener("pointerup", soltar);
  trilho.addEventListener("pointercancel", soltar);
  // Tocar na lista não tira o foco do prompt (o teclado continua aberto).
  document.getElementById("listaArroba").addEventListener("mousedown", function (e) { e.preventDefault(); });
})();
/** Põe a lista colada no prompt, embaixo ou em cima, onde houver mais espaço visível (teclado aberto incluso). */
function posicionarListaDoArroba() {
  var lista = document.getElementById("listaArroba");
  if (lista.hidden) return;
  var vv = window.visualViewport;
  var topoVisivel = vv ? vv.offsetTop : 0;
  var alturaVisivel = vv ? vv.height : window.innerHeight;
  var r = ta.getBoundingClientRect();
  var acima = r.top - topoVisivel - 8;
  var abaixo = topoVisivel + alturaVisivel - r.bottom - 8;
  lista.style.left = Math.max(4, r.left) + "px";
  lista.style.width = Math.max(160, r.width) + "px";
  var itens = document.getElementById("itensArroba");
  if (abaixo >= 140 || abaixo >= acima) {
    itens.style.maxHeight = Math.max(80, Math.min(240, abaixo)) + "px";
    lista.style.top = (r.bottom + 4) + "px";
  } else {
    itens.style.maxHeight = Math.max(80, Math.min(240, acima)) + "px";
    lista.style.top = Math.max(topoVisivel + 4, r.top - 4 - lista.offsetHeight) + "px";
  }
  atualizarTrilhoDoArroba();
}
window.addEventListener("scroll", function (e) {
  if (e.target === document.getElementById("itensArroba")) return;
  posicionarListaDoArroba();
}, true);
window.addEventListener("resize", posicionarListaDoArroba);
if (window.visualViewport) {
  window.visualViewport.addEventListener("resize", posicionarListaDoArroba);
  window.visualViewport.addEventListener("scroll", posicionarListaDoArroba);
}
function completarArroba(el) {
  var a = arrobaNoCursor();
  if (!a) return;
  var fim = ta.selectionStart;
  var depois = ta.value.substring(fim);
  var trecho = "@" + el.token + (/^\s/.test(depois) ? "" : " ");
  ta.value = ta.value.substring(0, a.inicio) + trecho + depois;
  var pos = a.inicio + trecho.length;
  try { ta.focus(); ta.setSelectionRange(pos, pos); } catch (e) {}
  document.getElementById("listaArroba").hidden = true;
  avisarMudancaNoPrompt();
}
ta.addEventListener("keydown", function (e) {
  var lista = document.getElementById("listaArroba");
  if (lista.hidden || !opcoesDoArroba.length) return;
  if (e.key === "ArrowDown") { indiceDoArroba = (indiceDoArroba + 1) % opcoesDoArroba.length; pintarListaDoArroba(); e.preventDefault(); }
  else if (e.key === "ArrowUp") { indiceDoArroba = (indiceDoArroba + opcoesDoArroba.length - 1) % opcoesDoArroba.length; pintarListaDoArroba(); e.preventDefault(); }
  else if (e.key === "Enter" || e.key === "Tab") { completarArroba(opcoesDoArroba[indiceDoArroba]); e.preventDefault(); }
  else if (e.key === "Escape") { lista.hidden = true; e.preventDefault(); }
});
ta.addEventListener("blur", function () { setTimeout(function () { document.getElementById("listaArroba").hidden = true; }, 150); });
ta.addEventListener("click", pintarListaDoArroba);

window.__chromebrothersElementosMudaram = carregarElementos;
ta.addEventListener("input", function () { pintarPreviaDosElementos(); indiceDoArroba = 0; pintarListaDoArroba(); });
document.addEventListener("visibilitychange", function () { if (!document.hidden) carregarElementos(); });
carregarElementos();
"""
}
