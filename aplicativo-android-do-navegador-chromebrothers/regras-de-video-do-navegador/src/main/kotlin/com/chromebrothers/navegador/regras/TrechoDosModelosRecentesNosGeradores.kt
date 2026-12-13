package com.chromebrothers.navegador.regras

/**
 * Lista de modelos dos geradores com o grupo "Recentes" (últimos usados com os MCPs marcados) no topo
 * e "Todos" embaixo. Usa `ponte` dos geradores.
 */
object TrechoDosModelosRecentesNosGeradores {
    val JS: String = """
/* ---- Modelos recentes no topo da lista ---- */
function modelosRecentes(tipo, mcps) {
  if (typeof chromebrothers === "undefined" || !chromebrothers.modelosRecentesGeracao) return [];
  var r = ponte(function () { return chromebrothers.modelosRecentesGeracao(tipo, mcps.join(",")); });
  return (r && r.ok && r.ids) || [];
}
function opcaoDoModelo(it) {
  var o = document.createElement("option");
  o.value = it.id;
  o.textContent = it.nome || it.id;
  return o;
}
/** Devolve quantos recentes entraram no topo. */
function preencherComRecentes(sel, itens, tipo, mcps) {
  itens = itens || [];
  var porId = {};
  itens.forEach(function (it) { porId[it.id] = it; });
  var recentes = modelosRecentes(tipo, mcps).filter(function (id) { return porId[id]; });
  sel.innerHTML = "";
  if (!recentes.length) {
    itens.forEach(function (it) { sel.appendChild(opcaoDoModelo(it)); });
    return 0;
  }
  var grupoRecentes = document.createElement("optgroup");
  grupoRecentes.label = "Recentes";
  recentes.forEach(function (id) { grupoRecentes.appendChild(opcaoDoModelo(porId[id])); });
  sel.appendChild(grupoRecentes);
  var grupoTodos = document.createElement("optgroup");
  grupoTodos.label = "Todos";
  itens.forEach(function (it) { grupoTodos.appendChild(opcaoDoModelo(it)); });
  sel.appendChild(grupoTodos);
  return recentes.length;
}
"""
}
