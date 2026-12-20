package com.chromebrothers.navegador.regras

/**
 * "Remover as que falharam" acima da grade dos geradores de imagem e de vídeo: tira de uma vez os cards
 * com falha. Os que "demoraram" (podem ainda terminar) só saem se marcar a opção. Confirmação na própria
 * página (sem diálogo do sistema). Usa `cardsPorId`, `removerCard` e `mostrar` dos geradores.
 */
object TrechoDaLimpezaDasFalhasNosGeradores {
    val CSS: String = """
#limpezaDasFalhas[hidden], #confirmacaoDaLimpeza[hidden], #opcaoDemoraram[hidden] { display: none !important; }
#limpezaDasFalhas { margin: 6px 0 2px; }
#btnLimparFalhas { min-height: 34px; padding: 4px 12px; font-size: 13px; color: #b00020; border-color: #e7b3bb; background: #fff7f8; }
#confirmacaoDaLimpeza { border: 1px solid #e7b3bb; background: #fff7f8; border-radius: 8px; padding: 10px; font-size: 13px; }
#confirmacaoDaLimpeza label { display: flex; flex-direction: row; align-items: center; gap: 8px; margin: 8px 0; font-weight: 400; text-align: left; }
#confirmacaoDaLimpeza input[type=checkbox] { flex: 0 0 auto; width: 20px; height: 20px; margin: 0; }
#confirmacaoDaLimpeza .botoes { display: flex; gap: 8px; justify-content: flex-end; }
#confirmacaoDaLimpeza .botoes button { min-height: 36px; padding: 4px 14px; }
#btnConfirmarLimpeza { background: #b00020; color: #fff; border-color: #b00020; font-weight: 600; }
"""

    val BLOCO: String = """<div id="limpezaDasFalhas" hidden>
<button type="button" id="btnLimparFalhas"></button>
<div id="confirmacaoDaLimpeza" hidden>
<div id="textoDaLimpeza"></div>
<label id="opcaoDemoraram"><input type="checkbox" id="incluirDemoraram"> <span id="textoDemoraram"></span></label>
<div class="botoes"><button type="button" id="btnCancelarLimpeza">Cancelar</button><button type="button" id="btnConfirmarLimpeza">Remover</button></div>
</div>
</div>"""

    val JS: String = """
/* ---- Remover de uma vez as gerações que falharam ---- */
function cardsComProblema() {
  var falharam = [], demoraram = [];
  Object.keys(cardsPorId).forEach(function (id) {
    var c = cardsPorId[id] && cardsPorId[id].dados;
    if (!c) return;
    if (c.status === "falhou") falharam.push(id);
    else if (c.status === "demorou") demoraram.push(id);
  });
  return { falharam: falharam, demoraram: demoraram };
}
function pluralDaLimpeza(n, um, varios) { return n + " " + (n === 1 ? um : varios); }
function atualizarLimpezaDasFalhas() {
  var p = cardsComProblema();
  var total = p.falharam.length + p.demoraram.length;
  document.getElementById("limpezaDasFalhas").hidden = total === 0;
  var partes = [];
  if (p.falharam.length) partes.push(p.falharam.length + (p.falharam.length === 1 ? " falhou" : " falharam"));
  if (p.demoraram.length) partes.push(p.demoraram.length + (p.demoraram.length === 1 ? " demorou" : " demoraram"));
  document.getElementById("btnLimparFalhas").textContent = "🗑 Limpar falhas (" + partes.join(" · ") + ")";
  if (!document.getElementById("confirmacaoDaLimpeza").hidden) pintarConfirmacaoDaLimpeza();
}
function pintarConfirmacaoDaLimpeza() {
  var p = cardsComProblema();
  var incluir = document.getElementById("incluirDemoraram").checked;
  var n = p.falharam.length + (incluir ? p.demoraram.length : 0);
  document.getElementById("textoDaLimpeza").textContent = n
    ? "Tirar " + pluralDaLimpeza(n, "geração", "gerações") + " desta lista? Os arquivos que já ficaram prontos não são tocados."
    : "Nenhuma geração marcada para tirar.";
  document.getElementById("opcaoDemoraram").hidden = p.demoraram.length === 0;
  document.getElementById("textoDemoraram").textContent = (p.demoraram.length === 1 ? "Incluir também a que demorou" : "Incluir também as " + p.demoraram.length + " que demoraram") +
    " (ainda podem terminar: toque em Verificar antes, se quiser)";
  document.getElementById("btnConfirmarLimpeza").disabled = n === 0;
  document.getElementById("btnConfirmarLimpeza").textContent = "Remover " + n;
}
document.getElementById("btnLimparFalhas").addEventListener("click", function () {
  var conf = document.getElementById("confirmacaoDaLimpeza");
  document.getElementById("incluirDemoraram").checked = false;
  conf.hidden = !conf.hidden;
  if (!conf.hidden) pintarConfirmacaoDaLimpeza();
});
document.getElementById("incluirDemoraram").addEventListener("change", pintarConfirmacaoDaLimpeza);
document.getElementById("btnCancelarLimpeza").addEventListener("click", function () {
  document.getElementById("confirmacaoDaLimpeza").hidden = true;
});
document.getElementById("btnConfirmarLimpeza").addEventListener("click", function () {
  var p = cardsComProblema();
  var ids = p.falharam.concat(document.getElementById("incluirDemoraram").checked ? p.demoraram : []);
  ids.forEach(function (id) { removerCard(id); });
  document.getElementById("confirmacaoDaLimpeza").hidden = true;
  atualizarLimpezaDasFalhas();
  if (ids.length) mostrar(pluralDaLimpeza(ids.length, "geração removida", "gerações removidas") + " da lista.");
});
// O botão acompanha a grade: recontar sempre que um card é pintado ou removido.
(function () {
  var pintarOriginal = pintarCard, removerOriginal = removerCard;
  pintarCard = function (c) { var r = pintarOriginal(c); atualizarLimpezaDasFalhas(); return r; };
  removerCard = function (id) { var r = removerOriginal(id); atualizarLimpezaDasFalhas(); return r; };
})();
atualizarLimpezaDasFalhas();
"""
}
