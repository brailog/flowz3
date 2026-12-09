/*
  apps.js: o topo da página. Abas de grupo (Apps de teste | DroidBench), os apps de cada grupo e o
  aparelho conectado. Escolher um app carrega /api/app e redesenha código, grafo e fluxos.
*/
import { $, esc, fmt, obterJson, avisar, SITUACAO } from "./util.js";
import { estado } from "./estado.js";
import { desenharCodigo } from "./codigo.js";
import { desenharAnalise } from "./fluxos.js";
import { carregarMetrica, mostrarVista, mostrarMetrica, categoriasEmFoco } from "./metrica.js";

/** Busca a lista de apps e o aparelho; redesenha o topo. */
export async function carregarApps() {
  try {
    const r = await obterJson("/api/apps");
    estado.apps = r.apps;
    estado.temDroidbench = !!r.tem_droidbench;
    if (r.aparelho !== estado.aparelho) mostrarAparelho(r.aparelho);
    desenharApps();
  } catch (e) {
    $("apps").innerHTML = `<span class="vazio">✗ Erro ao listar apps: ${esc(e.message)}</span>`;
  }
}

function mostrarAparelho(serial) {
  estado.aparelho = serial;
  const el = $("estado-aparelho");
  el.textContent = serial ? `● ${serial}` : "✗ nenhum aparelho";
  el.className = "estado-aparelho " + (serial ? "ok" : "sem");
  atualizarBotoesDoApp();
}

let ultimaLista = "";
/**
 * Desenha o topo. A lista é pedida a cada 5 s; só redesenhamos se algo mudou (senão um <select>
 * aberto fecharia sozinho).
 */
export function desenharApps() {
  const assinatura = JSON.stringify([estado.grupo, estado.app, estado.vista, estado.temDroidbench, estado.mostrarTodas,
    !!estado.metrica, estado.apps.map((a) => [a.nome, a.resumo])]);
  if (assinatura === ultimaLista) return;
  ultimaLista = assinatura;
  const nav = $("apps");
  const abas = estado.temDroidbench
    ? `<span class="grupos" role="tablist">${[["apps", "Apps de teste"], ["droidbench", "DroidBench"]].map(([g, rotulo]) =>
        `<button class="botao grupo ${estado.grupo === g ? "ativo" : ""}" role="tab" aria-selected="${estado.grupo === g}" data-grupo="${g}">${rotulo}</button>`).join("")}</span>`
    : "";
  nav.innerHTML = abas + (estado.grupo === "droidbench" ? htmlListaDroidBench() : htmlAppsDeTeste());
  nav.querySelectorAll("[data-grupo]").forEach((b) => b.addEventListener("click", () => trocarGrupo(b.dataset.grupo)));
  nav.querySelectorAll("[data-app]").forEach((b) => b.addEventListener("click", () => escolherApp(b.dataset.app)));
  $("ver-metrica")?.addEventListener("click", mostrarMetrica);
  $("escolha-db")?.addEventListener("change", (ev) => {
    if (ev.target.value === "*todas") { estado.mostrarTodas = true; desenharApps(); return; }
    if (ev.target.value) escolherApp(ev.target.value);
  });
}

/** Um botão por APK de teste, com a contagem de vereditos em glifos (✗ SAT, ✓ UNSAT, ● UNKNOWN). */
function htmlAppsDeTeste() {
  const apps = estado.apps.filter((a) => a.grupo !== "droidbench");
  if (apps.length === 0) return `<span class="vazio">Nenhum APK na pasta de APKs.</span>`;
  return apps.map((a) => {
    const r = a.resumo;
    const contagem = r
      ? [["sat", "✗"], ["unsat", "✓"], ["unknown", "●"]].map(([v, g]) => (r[v] ? `<span class="${v}" title="${r[v]} ${v.toUpperCase()}">${g.repeat(r[v])}</span>` : "")).join("")
      : `<span title="sem análise (rode ./flowz3.sh)">○</span>`;
    const ativo = a.nome === estado.app && estado.vista === "app";
    return `<button class="botao app-chip ${ativo ? "ativo" : ""}" data-app="${esc(a.nome)}">
              ${esc(a.nome)} <span class="contagem">${contagem}</span></button>`;
  }).join("");
}

/**
 * DroidBench: botão da métrica, caixa com os apps por categoria e o resumo da métrica. Por padrão a
 * caixa só lista as categorias em que o Z3 mudou algo (categoriasEmFoco); o app aberto sempre aparece.
 */
function htmlListaDroidBench() {
  const porCategoria = new Map();
  const foco = categoriasEmFoco(estado.metrica);
  const filtrar = !estado.mostrarTodas && foco.size > 0;
  let ocultas = 0;
  for (const a of estado.apps.filter((x) => x.grupo === "droidbench")) {
    const [categoria, nome] = a.nome.split("/");
    if (filtrar && !foco.has(categoria) && a.nome !== estado.app) { ocultas++; continue; }
    if (!porCategoria.has(categoria)) porCategoria.set(categoria, []);
    porCategoria.get(categoria).push([a.nome, nome]);
  }
  const opcoes = [...porCategoria].map(([categoria, apps]) => `<optgroup label="${esc(categoria)}">${apps.map(([completo, nome]) => {
    const r = estado.metrica?.apps?.[completo];
    const marca = r ? ` ${SITUACAO[r.flowz3]?.glifo || ""}${r.unsat ? " ✕" : ""}` : "";
    const sel = completo === estado.app && estado.vista === "app" ? "selected" : "";
    return `<option value="${esc(completo)}" ${sel}>${esc(nome)}${marca}</option>`;
  }).join("")}</optgroup>`).join("");
  const t = estado.metrica?.totais?.no_alcance;
  const resumo = t ? `<span class="resumo-db" title="Categorias ao alcance do FlowDroid">no alcance · FlowDroid F-measure ${fmt(t.fd.f1)} · <b>flowz3 F-measure ${fmt(t.fz.f1)}</b></span>` : "";
  return `<button id="ver-metrica" class="botao app-chip ${estado.vista === "metrica" ? "ativo" : ""}">▤ Métrica</button>
    <select id="escolha-db" class="escolha-db" title="✓ acerto · ● alarme a mais · ✗ vazamento perdido · ✕ alarme descartado pelo Z3">
      <option value="">Escolha um app (${porCategoria.size} categoria${porCategoria.size === 1 ? "" : "s"})…</option>${opcoes}
      ${ocultas ? `<option value="*todas">▸ mostrar todas as categorias (+${ocultas} apps)…</option>` : ""}</select>${resumo}`;
}

async function trocarGrupo(grupo) {
  estado.grupo = grupo;
  if (grupo === "droidbench") {
    await mostrarMetrica();
    return;
  }
  const primeiro = estado.apps.find((a) => a.grupo !== "droidbench");
  if (primeiro) escolherApp(primeiro.nome); else desenharApps();
}

/** Abre um app: carrega o painel e escolhe o fluxo e o arquivo iniciais (o primeiro SAT, se houver). */
export async function escolherApp(nome) {
  estado.app = nome;
  estado.grupo = estado.apps.find((a) => a.nome === nome)?.grupo === "droidbench" ? "droidbench" : "apps";
  mostrarVista("app");
  history.replaceState(null, "", "#" + encodeURIComponent(nome));
  if (estado.grupo === "droidbench" && !estado.metrica) await carregarMetrica();
  desenharApps();
  try {
    estado.painel = await obterJson("/api/app?nome=" + encodeURIComponent(nome));
  } catch (e) {
    avisar(e.message, true);
    return;
  }
  const fluxos = estado.painel.fluxos;
  const primeiroSat = fluxos.find((f) => f.veredito === "SAT");
  estado.fluxo = (primeiroSat || fluxos[0] || {}).id ?? null;
  const arqs = estado.painel.arquivos;
  const doSink = fluxos.find((f) => f.id === estado.fluxo)?.sink?.classe;
  estado.arquivo = arqs.some((a) => a.classe === doSink) ? doSink : arqs[0]?.classe ?? null;
  atualizarBotoesDoApp();
  desenharCodigo(true);
  desenharAnalise();
}

/** Abrir/Instalar só fazem sentido com aparelho conectado e pacote conhecido. */
export function atualizarBotoesDoApp() {
  const p = estado.painel;
  const pode = !!(estado.aparelho && p && p.pacote);
  $("abrir-app").disabled = !pode || p.instalado === false;
  $("instalar-app").disabled = !pode;
  $("abrir-app").title = p && p.instalado === false ? "App não instalado: use Instalar e abrir" : "";
}
