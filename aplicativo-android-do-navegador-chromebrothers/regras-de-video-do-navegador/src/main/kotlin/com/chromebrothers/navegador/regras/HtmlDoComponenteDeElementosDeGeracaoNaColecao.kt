package com.chromebrothers.navegador.regras

/**
 * HTML empacotado do componente "Elementos de geração": cria e edita personagens, cenários, objetos e
 * estilos (nome, descrição, imagens e vídeos) que os geradores chamam por `@nome` no prompt.
 */
object HtmlDoComponenteDeElementosDeGeracaoNaColecao {
    const val ID: String = "geracao-elementos"
    const val NOME: String = "Elementos de geração"
    val TAGS: List<String> = listOf("mcp", "elementos", "personagem", "cenario")

    fun html(): String = HTML

    private val HTML: String = """<!DOCTYPE html>
<html lang="pt-BR">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>Elementos de geração</title>
<style>
* { box-sizing: border-box; }
[hidden] { display: none !important; }
body { margin: 0; padding: 12px; background: #f6f7f9; color: #1a1a1a; font: 14px/1.35 system-ui, sans-serif; }
main { max-width: 560px; margin: 0 auto; display: flex; flex-direction: column; gap: 10px; }
h1 { font-size: 17px; margin: 0; font-weight: 600; }
.explica { font-size: 12px; color: #4a4f57; margin: 0; }
label { display: flex; flex-direction: column; gap: 4px; font-weight: 600; font-size: 12px; }
select, textarea, input[type="text"] { font: inherit; font-weight: 400; color: #1a1a1a; background: #fff; border: 1px solid #c9ced6; border-radius: 6px; padding: 8px 10px; width: 100%; }
textarea { min-height: 96px; resize: vertical; }
.linha { display: flex; gap: 6px; flex-wrap: wrap; align-items: center; }
button { font: inherit; color: #1a1a1a; background: #fff; border: 1px solid #c9ced6; border-radius: 6px; padding: 8px 12px; min-height: 40px; }
button.principal { background: #1a1a1a; color: #fff; border-color: #1a1a1a; font-weight: 600; }
button:disabled { opacity: 0.5; }
#status { min-height: 18px; font-size: 13px; color: #4a4f57; }
#status.erro { color: #b00020; }
.item { display: flex; gap: 10px; align-items: flex-start; background: #fff; border: 1px solid #c9ced6; border-radius: 8px; padding: 8px; }
.item .mini { width: 64px; height: 64px; flex: none; border-radius: 6px; object-fit: cover; background: #e4e7ec; display: flex; align-items: center; justify-content: center; font-size: 26px; border: 1px solid #c9ced6; }
.item .texto { flex: 1; min-width: 0; display: flex; flex-direction: column; gap: 2px; }
.item .nome { font-weight: 600; }
.item .meta { font-size: 12px; color: #4a4f57; }
.item .desc { font-size: 12px; color: #33373d; overflow: hidden; display: -webkit-box; -webkit-line-clamp: 2; -webkit-box-orient: vertical; }
.item .acoes { display: flex; flex-direction: column; gap: 6px; }
.item .acoes button { min-height: 32px; padding: 3px 10px; font-size: 13px; }
#vazio { font-size: 13px; color: #4a4f57; }
.bloco-ref { display: flex; flex-direction: column; gap: 6px; }
.bloco-ref > .titulo { font-weight: 600; font-size: 12px; }
#refs { display: flex; flex-wrap: wrap; gap: 6px; }
.ref { position: relative; width: 64px; }
.ref img { width: 64px; height: 64px; object-fit: cover; border-radius: 6px; border: 1px solid #c9ced6; display: block; background: #fff; }
.ref button { position: absolute; top: 1px; right: 1px; min-height: 22px; padding: 0 6px; font-size: 12px; line-height: 1; }
.ref .ordem { position: absolute; left: 3px; top: 3px; background: rgba(0, 0, 0, 0.72); color: #fff; font-size: 10px; font-weight: 700; padding: 1px 6px; border-radius: 8px; pointer-events: none; }
.ref.arrastando { z-index: 5; opacity: 0.85; }
.ref.arrastando img { outline: 2px solid #2F6FED; outline-offset: 1px; }
.ref .selo-video { position: absolute; left: 3px; bottom: 3px; background: rgba(0, 0, 0, 0.78); color: #fff; font-size: 10px; font-weight: 700; padding: 1px 5px; border-radius: 6px; pointer-events: none; }
#dicaSoltar { font-size: 12px; color: #4a4f57; }
#contRef, #tokenDoNome { font-size: 12px; color: #4a4f57; font-weight: 400; }
</style>
</head>
<body>
<main>
<h1 id="titulo">Elementos de geração</h1>
<section id="telaLista" class="bloco-ref">
<p class="explica">Personagens, cenários, objetos e estilos para reaproveitar. No prompt dos geradores, escreva <b>@nome</b> (ou toque na etiqueta): na hora de gerar, o app troca pela descrição e manda as imagens e vídeos do elemento como referência. Solte aqui uma imagem ou vídeo (arrastando da gaveta, do Visualizador ou de uma página) para começar um elemento novo com ela.</p>
<button type="button" id="btnNovo" class="principal">＋ Novo elemento</button>
<div id="vazio" hidden>Nenhum elemento ainda.</div>
<div id="lista" class="bloco-ref"></div>
</section>
<section id="telaForm" class="bloco-ref" hidden>
<label>Tipo
<select id="selTipo"></select>
</label>
<label>Nome <span id="tokenDoNome"></span>
<input type="text" id="nome" maxlength="60" placeholder="Ex.: Batgirl, Beco escuro">
</label>
<label>Descrição (entra no prompt na primeira menção)
<textarea id="descricao" maxlength="1500" placeholder="Ex.: mulher ruiva de 25 anos, máscara preta, capa amarela"></textarea>
</label>
<div class="bloco-ref">
<div class="titulo">Imagens e vídeos <span id="contRef"></span></div>
<div id="dicaSoltar">Dá para soltar aqui imagens e vídeos arrastados. Vídeo vai inteiro para modelos de vídeo que aceitam vídeo; nos outros vai um quadro dele.</div>
<div id="refs"></div>
<div class="linha">
<button type="button" id="btnGaleria">Galeria</button>
<button type="button" id="btnBiblioteca">Biblioteca</button>
<button type="button" id="btnLimpar">Limpar</button>
</div>
</div>
<div class="linha">
<button type="button" id="btnSalvar" class="principal">Salvar</button>
<button type="button" id="btnCancelar">Cancelar</button>
</div>
</section>
<div id="status" role="status"></div>
</main>
<script>
var LIMITE_REFS = 10;
var LIMITE_VIDEOS = 3;
var qtdVideos = 0;
var ICONES = { personagem: "👤", cenario: "🏞️", objeto: "📦", estilo: "🎨" };
var elStatus = document.getElementById("status");
var refsEl = document.getElementById("refs");
var contRef = document.getElementById("contRef");
var selTipo = document.getElementById("selTipo");
var inNome = document.getElementById("nome");
var taDesc = document.getElementById("descricao");
var qtdRefs = 0;
var editandoId = null;
var tiposCarregados = false;

function ponte(chamada) {
  try {
    if (typeof chromebrothers === "undefined") return { ok: false, erro: "Ponte indisponível." };
    return JSON.parse(chamada());
  } catch (e) {
    return { ok: false, erro: "Resposta inválida da ponte." };
  }
}
function mostrar(msg, erro) {
  elStatus.textContent = msg || "";
  elStatus.className = erro ? "erro" : "";
}
function tokenDe(s) {
  return String(s || "").trim().toLowerCase().normalize("NFD").replace(/[̀-ͯ]/g, "")
    .replace(/[^a-z0-9]+/g, "_").split("_").filter(Boolean).join("_");
}
function botao(texto, aoTocar) {
  var b = document.createElement("button");
  b.type = "button";
  b.textContent = texto;
  b.addEventListener("click", function (e) { e.preventDefault(); aoTocar(b); });
  return b;
}

/* ---- Lista ---- */
function carregarLista() {
  if (typeof chromebrothers === "undefined" || !chromebrothers.listarElementosGeracao) {
    mostrar("Esta versão do app não tem elementos.", true);
    return;
  }
  var r = ponte(function () { return chromebrothers.listarElementosGeracao("1"); });
  if (!r.ok) { mostrar(r.erro || "Não consegui listar os elementos.", true); return; }
  if (!tiposCarregados && r.tipos) {
    selTipo.innerHTML = "";
    r.tipos.forEach(function (t) {
      var o = document.createElement("option");
      o.value = t.id;
      o.textContent = (ICONES[t.id] || "") + " " + t.rotulo;
      selTipo.appendChild(o);
    });
    tiposCarregados = true;
  }
  if (typeof r.limiteDeImagens === "number") LIMITE_REFS = r.limiteDeImagens;
  if (typeof r.limiteDeVideos === "number") LIMITE_VIDEOS = r.limiteDeVideos;
  var lista = document.getElementById("lista");
  lista.innerHTML = "";
  var itens = r.itens || [];
  document.getElementById("vazio").hidden = itens.length > 0;
  itens.forEach(function (el) {
    var item = document.createElement("div");
    item.className = "item";
    var mini;
    if (el.miniatura) {
      mini = document.createElement("img");
      mini.src = el.miniatura;
      mini.alt = el.nome;
    } else {
      mini = document.createElement("div");
      mini.textContent = ICONES[el.tipo] || "•";
    }
    mini.className = "mini";
    item.appendChild(mini);
    var texto = document.createElement("div");
    texto.className = "texto";
    var nome = document.createElement("div");
    nome.className = "nome";
    nome.textContent = el.nome;
    var meta = document.createElement("div");
    meta.className = "meta";
    meta.textContent = el.rotulo + " · @" + el.token + " · " + (el.imagens === 1 ? "1 imagem" : el.imagens + " imagens") +
      (el.videos ? " · " + (el.videos === 1 ? "1 vídeo" : el.videos + " vídeos") : "");
    texto.appendChild(nome);
    texto.appendChild(meta);
    if (el.descricao) {
      var desc = document.createElement("div");
      desc.className = "desc";
      desc.textContent = el.descricao;
      texto.appendChild(desc);
    }
    item.appendChild(texto);
    var acoes = document.createElement("div");
    acoes.className = "acoes";
    acoes.appendChild(botao("Editar", function () { editar(el.id); }));
    acoes.appendChild(botao("Excluir", function () {
      var p = ponte(function () { return chromebrothers.pedirParaExcluirElementoGeracao(el.id); });
      if (!p.ok) mostrar(p.erro || "Não consegui excluir.", true);
    }));
    item.appendChild(acoes);
    lista.appendChild(item);
  });
}
function mostrarTela(form) {
  document.getElementById("telaLista").hidden = form;
  document.getElementById("telaForm").hidden = !form;
  document.getElementById("titulo").textContent = form ? (editandoId ? "Editar elemento" : "Novo elemento") : "Elementos de geração";
  if (window.scrollTo) window.scrollTo(0, 0);
}
function novo() {
  var r = ponte(function () { return chromebrothers.novoElementoGeracao(); });
  if (!r.ok) { mostrar(r.erro || "Não deu para começar.", true); return; }
  editandoId = null;
  inNome.value = "";
  taDesc.value = "";
  if (selTipo.options.length) selTipo.selectedIndex = 0;
  pintarRefs(r);
  pintarToken();
  mostrarTela(true);
  mostrar("");
}
function editar(id) {
  var r = ponte(function () { return chromebrothers.editarElementoGeracao(id); });
  if (!r.ok) { mostrar(r.erro || "Não consegui abrir.", true); carregarLista(); return; }
  var el = r.elemento || {};
  editandoId = el.id;
  inNome.value = el.nome || "";
  taDesc.value = el.descricao || "";
  selTipo.value = el.tipo || "personagem";
  pintarRefs(r.refs || { itens: [] });
  pintarToken();
  mostrarTela(true);
  mostrar("");
}
function salvar() {
  var pedido = JSON.stringify({ tipo: selTipo.value, nome: inNome.value, descricao: taDesc.value });
  var r = ponte(function () { return chromebrothers.salvarElementoGeracao(pedido); });
  if (!r.ok) { mostrar(r.erro || "Não consegui salvar.", true); return; }
  var nome = (r.elemento && r.elemento.nome) || inNome.value;
  voltarParaALista();
  carregarLista();
  mostrar("“" + nome + "” salvo. Use @" + ((r.elemento && r.elemento.token) || tokenDe(nome)) + " no prompt.");
}
/** Volta à lista com a tela de edição vazia: o que for solto na lista começa um elemento novo. */
function voltarParaALista() {
  editandoId = null;
  if (typeof chromebrothers !== "undefined" && chromebrothers.novoElementoGeracao) {
    ponte(function () { return chromebrothers.novoElementoGeracao(); });
  }
  mostrarTela(false);
}
function pintarToken() {
  var t = tokenDe(inNome.value);
  document.getElementById("tokenDoNome").textContent = t ? "(no prompt: @" + t + ")" : "";
}

/* ---- Imagens do elemento (mesma ponte das referências dos geradores) ---- */
function cheio() { return qtdRefs - qtdVideos >= LIMITE_REFS && qtdVideos >= LIMITE_VIDEOS; }
function atualizarContador() {
  var imgs = qtdRefs - qtdVideos;
  contRef.textContent = qtdRefs
    ? "(" + imgs + "/" + LIMITE_REFS + (imgs === 1 ? " imagem" : " imagens") + ", " + qtdVideos + "/" + LIMITE_VIDEOS + (qtdVideos === 1 ? " vídeo" : " vídeos") +
      (qtdRefs > 1 ? " · arraste para mudar a ordem" : "") + ")"
    : "(até " + LIMITE_REFS + " imagens e " + LIMITE_VIDEOS + " vídeos, opcional)";
  document.getElementById("btnGaleria").disabled = cheio();
  document.getElementById("btnBiblioteca").disabled = cheio();
}
function abrirReferencia(indice) {
  if (!chromebrothers.abrirReferenciaNoVisor) return;
  var r = ponte(function () { return chromebrothers.abrirReferenciaNoVisor(String(indice)); });
  if (!r.ok) mostrar(r.erro || "Não consegui abrir a imagem.", true);
}
var ignorarCliqueDaRef = false;
function indiceDaRefMaisPerto(x, y) {
  var melhor = -1, menor = Infinity;
  for (var i = 0; i < refsEl.children.length; i++) {
    var r = refsEl.children[i].getBoundingClientRect();
    var d = Math.pow(x - (r.left + r.width / 2), 2) + Math.pow(y - (r.top + r.height / 2), 2);
    if (d < menor) { menor = d; melhor = i; }
  }
  return melhor;
}
function moverRef(de, para) {
  var r = ponte(function () { return chromebrothers.moverReferenciaGeracao(String(de), String(para)); });
  if (!r.ok) { mostrar(r.erro || "Não consegui mudar a ordem.", true); return; }
  pintarRefs(r);
}
function ligarArrasteDaRef(wrap, img, indice) {
  var inicio = null, arrastando = false;
  img.style.touchAction = "none";
  img.addEventListener("pointerdown", function (e) { inicio = { x: e.clientX, y: e.clientY, id: e.pointerId }; arrastando = false; });
  img.addEventListener("pointermove", function (e) {
    if (!inicio || e.pointerId !== inicio.id) return;
    var dx = e.clientX - inicio.x, dy = e.clientY - inicio.y;
    if (!arrastando && Math.abs(dx) + Math.abs(dy) > 10 && qtdRefs > 1) {
      arrastando = true;
      try { img.setPointerCapture(e.pointerId); } catch (erro) {}
      wrap.classList.add("arrastando");
    }
    if (arrastando) wrap.style.transform = "translate(" + dx + "px," + dy + "px)";
  });
  function soltar(e, vale) {
    if (!inicio) return;
    var era = arrastando;
    inicio = null;
    arrastando = false;
    wrap.classList.remove("arrastando");
    wrap.style.transform = "";
    if (!era) return;
    ignorarCliqueDaRef = true;
    setTimeout(function () { ignorarCliqueDaRef = false; }, 350);
    if (!vale) return;
    var destino = indiceDaRefMaisPerto(e.clientX, e.clientY);
    if (destino >= 0 && destino !== indice) moverRef(indice, destino);
  }
  img.addEventListener("pointerup", function (e) { soltar(e, true); });
  img.addEventListener("pointercancel", function (e) { soltar(e, false); });
}
function pintarRefs(r) {
  refsEl.innerHTML = "";
  var itens = (r && r.itens) || [];
  qtdRefs = itens.length;
  qtdVideos = itens.filter(function (it) { return it.video; }).length;
  itens.forEach(function (it, indice) {
    var wrap = document.createElement("div");
    wrap.className = "ref";
    var img = document.createElement("img");
    img.alt = it.nome || ("Imagem " + (indice + 1));
    img.src = it.previewDataUrl || "";
    img.addEventListener("click", function () { if (!ignorarCliqueDaRef) abrirReferencia(indice); });
    ligarArrasteDaRef(wrap, img, indice);
    var x = document.createElement("button");
    x.type = "button";
    x.textContent = "×";
    x.addEventListener("click", function () {
      var p = ponte(function () { return chromebrothers.pedirParaRemoverReferencia(String(indice)); });
      if (!p.ok) mostrar(p.erro || "Não foi possível remover.", true);
    });
    wrap.appendChild(img);
    if (it.video) {
      var selo = document.createElement("span");
      selo.className = "selo-video";
      selo.textContent = "▶ " + (it.duracao || "");
      wrap.appendChild(selo);
    }
    if (itens.length > 1) {
      var ordem = document.createElement("span");
      ordem.className = "ordem";
      ordem.textContent = String(indice + 1);
      wrap.appendChild(ordem);
    }
    wrap.appendChild(x);
    refsEl.appendChild(wrap);
  });
  atualizarContador();
}
window.__chromebrothersImagemGeracao = function (json) {
  var r;
  try { r = typeof json === "string" ? JSON.parse(json) : json; } catch (e) { mostrar("Imagem inválida.", true); return; }
  if (!r || !r.ok) { if (r && r.erro) mostrar(r.erro, true); return; }
  if (r.aguardando) { mostrar("Aguardando a escolha da imagem…"); return; }
  if (!r.itens) return;
  if (document.getElementById("telaForm").hidden) {
    // Soltou na lista: começa um elemento novo já com a mídia.
    if (!r.itens.length) return;
    editandoId = null;
    inNome.value = "";
    taDesc.value = "";
    if (selTipo.options.length) selTipo.selectedIndex = 0;
    pintarRefs(r);
    pintarToken();
    mostrarTela(true);
    mostrar("Mídia recebida. Dê um nome e escolha o tipo do elemento.");
    inNome.focus();
    return;
  }
  pintarRefs(r);
  mostrar("");
};
function escolher(origem) {
  if (cheio()) { mostrar("No máximo " + LIMITE_REFS + " imagens e " + LIMITE_VIDEOS + " vídeos.", true); return; }
  var r = ponte(function () { return chromebrothers.escolherImagemGeracao(origem); });
  if (!r.ok) { mostrar(r.erro || "Não foi possível escolher a imagem.", true); return; }
  if (r.aguardando) mostrar("Aguardando a escolha da imagem…");
}
function limpar() {
  var p = ponte(function () { return chromebrothers.pedirParaLimparReferencias(); });
  if (!p.ok) mostrar(p.erro || "Não foi possível limpar.", true);
  else if (p.itens) pintarRefs(p);
}
window.__chromebrothersElementosMudaram = function () {
  if (document.getElementById("telaForm").hidden) carregarLista();
};

document.getElementById("btnNovo").addEventListener("click", novo);
document.getElementById("btnSalvar").addEventListener("click", salvar);
document.getElementById("btnCancelar").addEventListener("click", function () { voltarParaALista(); mostrar(""); carregarLista(); });
document.getElementById("btnGaleria").addEventListener("click", function () { escolher("galeria"); });
document.getElementById("btnBiblioteca").addEventListener("click", function () { escolher("biblioteca"); });
document.getElementById("btnLimpar").addEventListener("click", limpar);
inNome.addEventListener("input", pintarToken);
document.addEventListener("visibilitychange", function () {
  if (!document.hidden && document.getElementById("telaForm").hidden) carregarLista();
});
document.addEventListener("DOMContentLoaded", function () {
  // Começa na lista com a tela de edição vazia (soltar aqui começa um elemento novo).
  if (typeof chromebrothers !== "undefined" && chromebrothers.novoElementoGeracao) {
    ponte(function () { return chromebrothers.novoElementoGeracao(); });
  }
  carregarLista();
});
</script>
</body>
</html>
"""
}
