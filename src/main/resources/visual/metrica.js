/*
  metrica.js: a janela da métrica do DroidBench (FlowDroid sozinho × flowz3), lida de
  /api/droidbench (o metricas.json do avaliacao/droidbench.py). Ocupa o lugar de Código e Fluxos.
*/
import { $, esc, fmt, obterJson, prompt, tagSituacao } from "./util.js";
import { estado } from "./estado.js";
import { desenharApps, escolherApp } from "./apps.js";
import { prepararEscalas } from "./janelas.js";

export async function carregarMetrica() {
  try {
    estado.metrica = await obterJson("/api/droidbench");
    estado.erroMetrica = null;
  } catch (e) {
    estado.metrica = null;
    estado.erroMetrica = e.message;
  }
}

/**
 * Categorias "em foco": onde o Z3 mudou o resultado (descartou algum alarme, certo ou errado, ou a
 * situação de algum app ficou diferente da do FlowDroid sozinho). As outras ficam ocultas por padrão:
 * nelas o flowz3 dá exatamente o mesmo que o FlowDroid, seja porque o FlowDroid não alcança os
 * vazamentos, seja porque nenhum caminho tem if que o Z3 consiga provar impossível.
 * Decidido pelos números do metricas.json, nunca por nome de categoria.
 */
export function categoriasEmFoco(m) {
  const foco = new Set();
  if (!m) return foco;
  for (const c of m.categorias) {
    if (c.descartes_certos + c.descartes_errados > 0) foco.add(c.nome);
  }
  for (const a of Object.values(m.apps)) {
    if (a.flowz3 !== a.flowdroid || a.descartes.length) foco.add(a.categoria);
  }
  return foco;
}

/** Troca o miolo da página: código + fluxos ("app") ou a janela da métrica ("metrica"). */
export function mostrarVista(vista) {
  estado.vista = vista;
  document.querySelector(".area").classList.toggle("vista-metrica", vista === "metrica");
  $("painel-metrica").hidden = vista !== "metrica";
}

export async function mostrarMetrica() {
  estado.grupo = "droidbench";
  mostrarVista("metrica");
  history.replaceState(null, "", "#metrica");
  await carregarMetrica(); // sempre de novo: a métrica pode ter sido regerada (./flowz3.sh -b)
  if (estado.categoriaAberta === undefined) {
    estado.categoriaAberta = [...categoriasEmFoco(estado.metrica)][0] ?? null; // já abre a do foco
  }
  desenharApps();
  desenharMetrica();
}

function desenharMetrica() {
  const el = $("painel-metrica");
  const m = estado.metrica;
  if (!m) {
    el.innerHTML = `<header class="barra"><h2>DroidBench</h2></header><div class="corpo">
      <p>✗ ${esc(estado.erroMetrica || "Sem métrica.")}</p>
      ${prompt("./flowz3.sh -b ../DroidBench", "gera saida/droidbench/metricas.json")}
      <p class="cru">Depois clique em ▤ Métrica de novo.</p></div>`;
    return;
  }
  const destaques = Object.entries(m.apps).filter(([, a]) => a.descartes.length || a.flowz3 !== a.flowdroid);
  const foco = categoriasEmFoco(m);
  const visiveis = m.categorias.filter((c) => estado.mostrarTodas || foco.has(c.nome));
  const ocultas = m.categorias.length - visiveis.length;
  const fora = m.categorias.filter((c) => !foco.has(c.nome) && c.fora_do_alcance).length;
  const botaoOcultas = estado.mostrarTodas
    ? `<button class="botao fantasma" id="alternar-categorias">▾ ocultar as categorias em que o Z3 não mudou nada</button>`
    : `<button class="botao fantasma" id="alternar-categorias" title="${fora} fora do alcance do FlowDroid; nas outras ${ocultas - fora} o flowz3 dá o mesmo resultado que o FlowDroid">▸ mostrar as outras ${ocultas} categorias
        <span class="cru">(${fora} fora do alcance do FlowDroid, ${ocultas - fora} em que o Z3 não mudou nada)</span></button>`;
  el.innerHTML = `
    <header class="barra"><h2>DroidBench</h2><span class="sub">FlowDroid sozinho × flowz3 (FlowDroid + Z3) · gerado em ${esc(m.gerado_em)}</span></header>
    <div class="corpo">
      <div class="metrica-totais">
        ${cartaoTotal(m.totais.no_alcance, "No alcance do FlowDroid", "Sem as categorias que o FlowDroid não cobre sem extensões")}
        ${cartaoTotal(m.totais.geral, "Todas as categorias", "Inclui comunicação entre componentes, reflexão, código nativo...")}
      </div>
      <div class="cartao">
        <h3>Onde o Z3 mudou o resultado <span class="cru">${destaques.length} app${destaques.length === 1 ? "" : "s"}</span></h3>
        ${destaques.length ? `<div class="destaques">${destaques.map(([nome, a]) => `<button class="botao" data-abrir="${esc(nome)}"
            title="FlowDroid: ${esc(a.flowdroid)} → flowz3: ${esc(a.flowz3)}">${esc(nome)} ${tagSituacao(a.flowdroid)} → ${tagSituacao(a.flowz3)}</button>`).join("")}</div>`
          : `<p class="vazio">Nenhum: o flowz3 manteve todos os alarmes do FlowDroid.</p>`}
      </div>
      <p class="legenda-metrica">${esc(m.legenda)} Clique numa categoria para ver os apps; clique num app para abrir o código, o grafo e o aparelho.</p>
      <label class="filtro"><input type="checkbox" id="so-diferencas" ${estado.soDiferencas ? "checked" : ""}>
        nos apps das categorias, mostrar só os que não acertaram ou em que as duas ferramentas diferem</label>
      <table class="tabela-metrica">
        <thead><tr><th>categoria</th><th>apps</th><th title="@number_of_leaks somado">esperados</th><th>fluxos</th>
          <th>vereditos</th><th>precisão</th><th>cobertura</th><th title="média harmônica da precisão e da cobertura (também chamada F1)">F-measure</th><th title="certos / errados (meta: 0 errados)">descartes</th></tr></thead>
        <tbody>${visiveis.map((x) => linhaDaCategoria(x, false, foco.has(x.nome))).join("")}
          ${foco.size || estado.mostrarTodas ? "" : `<tr><td colspan="9" class="vazio">Em nenhuma categoria o Z3 mudou o resultado.</td></tr>`}
          ${ocultas || estado.mostrarTodas ? `<tr><td colspan="9">${botaoOcultas}</td></tr>` : ""}</tbody>
        <tfoot>${[m.totais.no_alcance, m.totais.geral].map((t) => linhaDaCategoria(t, true)).join("")}</tfoot>
      </table>
      ${m.avisos.length ? `<details class="cartao"><summary>Avisos (${m.avisos.length})</summary><ul>${m.avisos.map((a) => `<li class="mono">${esc(a)}</li>`).join("")}</ul></details>` : ""}
    </div>`;
  prepararEscalas(el); // a barra foi redesenhada: põe A− / A+ de novo
  el.querySelectorAll("[data-categoria]").forEach((tr) => tr.addEventListener("click", () => {
    estado.categoriaAberta = estado.categoriaAberta === tr.dataset.categoria ? null : tr.dataset.categoria;
    desenharMetrica();
  }));
  el.querySelectorAll("[data-abrir]").forEach((b) => b.addEventListener("click", (ev) => {
    ev.stopPropagation();
    escolherApp(b.dataset.abrir);
  }));
  $("alternar-categorias")?.addEventListener("click", () => {
    estado.mostrarTodas = !estado.mostrarTodas;
    desenharApps(); // a caixa de escolha dos apps segue o mesmo filtro
    desenharMetrica();
  });
  $("so-diferencas").addEventListener("change", (ev) => { estado.soDiferencas = ev.target.checked; desenharMetrica(); });
}

/** Cartão com precisão, cobertura e F-measure (o campo f1 do JSON) das duas ferramentas, em barras. */
function cartaoTotal(t, titulo, dica) {
  const linha = (rotulo, chave) => `<div class="par-barras"><span class="rot">${rotulo}</span>
      <span class="barras">${barra(t.fd[chave], "fd", "FlowDroid")}${barra(t.fz[chave], "fz", "flowz3")}</span></div>`;
  return `<div class="cartao" title="${esc(dica)}"><h3>${esc(titulo)}</h3>
    ${linha("Precisão", "precisao")}${linha("Cobertura", "cobertura")}${linha("F-measure", "f1")}
    <div class="numeros">${t.apps} apps · ${t.esperados} vazamentos esperados · ${t.fluxos} fluxos do FlowDroid:
      <span class="t-sat">✗ ${t.sat} SAT</span> · <span class="t-unsat">✓ ${t.unsat} UNSAT</span> · <span class="t-unknown">● ${t.unknown} UNKNOWN</span></div>
    <div class="numeros">Alarmes descartados pelo Z3: ✓ ${t.descartes_certos} certos ·
      <span class="${t.descartes_errados ? "t-sat" : ""}">✗ ${t.descartes_errados} vazamentos reais</span> (meta: 0)</div></div>`;
}

function barra(valor, classe, quem) {
  return `<span class="barra-linha"><span class="quem">${quem}</span><span class="trilho">
    <span class="enchimento ${classe}" style="width:${Math.round((valor || 0) * 100)}%"></span></span>
    <span class="valor">${fmt(valor)}</span></span>`;
}

/** "0,85 → 0,88": FlowDroid → flowz3, com destaque se mudou; "–" quando a conta é 0/0. */
function antesDepois(fd, fz) {
  if (fd == null || fz == null) return fd === fz ? `<span class="vazio" title="indefinido (0/0)">–</span>` : `${fmt(fd)} → ${fmt(fz)}`;
  const classe = fz > fd + 1e-9 ? "melhor" : fz < fd - 1e-9 ? "pior" : "";
  return fd === fz ? fmt(fz) : `${fmt(fd)} → <b class="${classe}">${fmt(fz)}</b>`;
}

/** Barrinha empilhada com a proporção SAT / UNSAT / UNKNOWN. */
function vereditos(x) {
  const total = x.sat + x.unsat + x.unknown;
  if (!total) return `<span class="vazio">–</span>`;
  const pedaco = (n, c) => (n ? `<span class="${c}" style="flex:${n}" title="${n} ${c.toUpperCase()}"></span>` : "");
  return `<span class="empilhada">${pedaco(x.sat, "sat")}${pedaco(x.unsat, "unsat")}${pedaco(x.unknown, "unknown")}</span>
    <span class="mini-num">${x.sat}/${x.unsat}/${x.unknown}</span>`;
}

function linhaDaCategoria(x, total = false, emFoco = false) {
  const fora = x.fora_do_alcance ? ` <span class="tag" title="${esc(x.motivo_fora)}">fora do alcance</span>` : "";
  const aberta = !total && estado.categoriaAberta === x.nome;
  const linha = `<tr class="${total ? "total" : "categoria"} ${aberta ? "aberta" : ""}" ${total ? "" : `data-categoria="${esc(x.nome)}"`}>
    <td>${total ? "" : (aberta ? "▾ " : "▸ ")}${esc(x.nome)}${fora}${emFoco ? ` <span class="tag foco" title="O Z3 mudou o resultado nesta categoria">✕ Z3 atuou</span>` : ""}</td><td class="num">${x.apps}</td><td class="num">${x.esperados}</td><td class="num">${x.fluxos}</td>
    <td>${vereditos(x)}</td><td class="fig">${antesDepois(x.fd.precisao, x.fz.precisao)}</td>
    <td class="fig">${antesDepois(x.fd.cobertura, x.fz.cobertura)}</td><td class="fig">${antesDepois(x.fd.f1, x.fz.f1)}</td>
    <td class="fig">✓ ${x.descartes_certos} / <span class="${x.descartes_errados ? "t-sat" : ""}">✗ ${x.descartes_errados}</span></td></tr>`;
  return aberta ? linha + linhaDosApps(x.nome) : linha;
}

/** Os apps de uma categoria (linha expandida da tabela). */
function linhaDosApps(categoria) {
  const apps = Object.entries(estado.metrica.apps).filter(([, a]) => a.categoria === categoria)
    .filter(([, a]) => !estado.soDiferencas || a.flowz3 !== "acerto" || a.flowdroid !== a.flowz3);
  const linhas = apps.map(([nome, a]) => `<tr class="app" data-abrir="${esc(nome)}" title="Abrir ${esc(nome)}">
      <td class="mono">${esc(a.nome)}${a.erro ? ` <span class="tag erro" title="${esc(a.erro)}">erro</span>` : ""}</td>
      <td class="mono">${a.esperados ?? "?"} esp.</td><td class="mono">${a.fluxos} fl.</td><td>${vereditos(a)}</td>
      <td>FlowDroid ${tagSituacao(a.flowdroid)} · flowz3 ${tagSituacao(a.flowz3)}</td>
      <td class="cru">${a.descartes.map((d) => `linha ${d.linha}: ${esc(d.rotulo)}`).join("; ")}</td></tr>`).join("");
  return `<tr class="apps-da-categoria"><td colspan="9"><table class="tabela-apps"><tbody>
    ${linhas || `<tr><td class="vazio">Nenhum app com diferença nesta categoria.</td></tr>`}</tbody></table></td></tr>`;
}
