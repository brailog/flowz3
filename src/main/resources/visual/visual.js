/*
  visual.js: comportamento da página do visualizador do flowz3 (JavaScript puro, sem bibliotecas).

  Seções:
    1. utilidades e chamadas à API (fetch)
    2. lista de apps (topo): apps de teste e DroidBench
    2b. métrica do DroidBench (painel no lugar do código e do flowz3)
    3. tela do aparelho: laço de quadros e entrada (toque, arrastar, roda, teclado)
    4. painel de código (realce de sintaxe Java + marcações do flowz3)
    5. painel do flowz3 (fluxos, condições, modelo, próxima ação)
    6. grafo dos fluxos (layout em camadas + SVG)

  Para quem vem de Python: "async function" + "await" funcionam como em asyncio; fetch() é o
  requests.get/post do navegador. O estado da página fica no objeto `estado`.
*/
"use strict";

const estado = {
  apps: [],           // [{nome, pacote, tem_fontes, tem_analise, resumo}]
  app: null,          // nome do app escolhido
  painel: null,       // resposta de /api/app (arquivos + fluxos)
  arquivo: null,      // classe do arquivo aberto no painel de código
  fluxo: null,        // id do fluxo selecionado
  aparelho: null,     // serial do aparelho, ou null
  grupo: "apps",      // lista no topo: "apps" (apps de teste) ou "droidbench"
  temDroidbench: false,
  metrica: null,      // resposta de /api/droidbench (metricas.json), ou null
  vista: "app",       // "app" (código + flowz3) ou "metrica" (painel do DroidBench)
  categoriaAberta: null, // categoria expandida na tabela da métrica
  soDiferencas: false,   // filtro da tabela da métrica
};

const $ = (id) => document.getElementById(id);

/* ================================================================ 1. utilidades */

/** Escapa texto para pôr dentro de HTML (como html.escape do Python). */
function esc(texto) {
  return String(texto ?? "").replace(/[&<>"']/g, (c) =>
    ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" })[c]);
}

const dormir = (ms) => new Promise((ok) => setTimeout(ok, ms));

let temporizadorAviso = null;
/** Mostra uma mensagem curta no canto da tela. */
function avisar(mensagem, erro = false) {
  const el = $("aviso");
  el.textContent = mensagem;
  el.className = "aviso" + (erro ? " erro" : "");
  el.hidden = false;
  clearTimeout(temporizadorAviso);
  temporizadorAviso = setTimeout(() => { el.hidden = true; }, erro ? 6000 : 2500);
}

async function obterJson(url) {
  const r = await fetch(url);
  const corpo = await r.json();
  if (!r.ok) throw new Error(corpo.erro || r.statusText);
  return corpo;
}

/** POST com corpo JSON; o servidor exige Content-Type: application/json. */
async function enviar(rota, corpo) {
  const r = await fetch(rota, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify(corpo),
  });
  const resposta = await r.json().catch(() => ({}));
  if (!r.ok) throw new Error(resposta.erro || r.statusText);
  return resposta;
}

/** Igual a enviar(), mas mostra o erro no aviso em vez de lançar. */
async function enviarComAviso(rota, corpo, sucesso) {
  try {
    await enviar(rota, corpo);
    if (sucesso) avisar(sucesso);
    return true;
  } catch (e) {
    avisar(e.message, true);
    return false;
  }
}

/* ================================================================ 2. apps */

async function carregarApps() {
  try {
    const r = await obterJson("/api/apps");
    estado.apps = r.apps;
    estado.temDroidbench = !!r.tem_droidbench;
    mostrarAparelho(r.aparelho);
    desenharApps();
  } catch (e) {
    $("apps").innerHTML = `<span class="vazio">Erro ao listar apps: ${esc(e.message)}</span>`;
  }
}

function mostrarAparelho(serial) {
  estado.aparelho = serial;
  const el = $("estado-aparelho");
  el.textContent = serial ? serial : "nenhum aparelho";
  el.className = "estado-aparelho " + (serial ? "ok" : "sem");
  atualizarBotoesDoApp();
}

let ultimaLista = "";
/**
 * Desenha o topo: as abas de grupo (se houver DroidBench) e a lista do grupo. A lista é pedida a
 * cada 5 s; só redesenhamos se algo mudou (senão um <select> aberto fecharia sozinho).
 */
function desenharApps() {
  const assinatura = JSON.stringify([estado.grupo, estado.app, estado.vista, estado.temDroidbench,
    !!estado.metrica, estado.apps.map((a) => [a.nome, a.resumo])]);
  if (assinatura === ultimaLista) return;
  ultimaLista = assinatura;
  const nav = $("apps");
  const abas = estado.temDroidbench
    ? `<span class="grupos">${[["apps", "Apps de teste"], ["droidbench", "DroidBench"]].map(([g, rotulo]) =>
        `<button class="grupo ${estado.grupo === g ? "ativo" : ""}" data-grupo="${g}">${rotulo}</button>`).join("")}</span>`
    : "";
  nav.innerHTML = abas + (estado.grupo === "droidbench" ? htmlListaDroidBench() : htmlAppsDeTeste());
  nav.querySelectorAll("[data-grupo]").forEach((b) => b.addEventListener("click", () => trocarGrupo(b.dataset.grupo)));
  nav.querySelectorAll("[data-app]").forEach((b) => b.addEventListener("click", () => escolherApp(b.dataset.app)));
  $("ver-metrica")?.addEventListener("click", mostrarMetrica);
  $("escolha-db")?.addEventListener("change", (ev) => { if (ev.target.value) escolherApp(ev.target.value); });
}

/** Botões dos apps de teste (um por APK), com bolinhas SAT/UNSAT/UNKNOWN. */
function htmlAppsDeTeste() {
  const apps = estado.apps.filter((a) => a.grupo !== "droidbench");
  if (apps.length === 0) return `<span class="vazio">Nenhum APK na pasta de APKs.</span>`;
  return apps.map((a) => {
    const r = a.resumo;
    const pontos = r
      ? ["sat", "unsat", "unknown"].map((v) => (r[v] ? `<span class="ponto ${v}" title="${r[v]} ${v.toUpperCase()}"></span>`.repeat(r[v]) : "")).join("")
      : `<span title="sem análise (rode ./flowz3.sh)">·</span>`;
    return `<button class="app-chip ${a.nome === estado.app && estado.vista === "app" ? "ativo" : ""}" data-app="${esc(a.nome)}">
              ${esc(a.nome)} <span class="contagem">${pontos}</span></button>`;
  }).join("");
}

/** Símbolo da situação de um app na métrica: ✓ acerto, + alarme a mais, − vazamento perdido. */
const SIMBOLO = { "acerto": "✓", "alarme a mais": "+", "vazamento perdido": "−", "sem gabarito": "?" };

/** DroidBench: botão da métrica, lista de 180 apps agrupada por categoria e o resumo da métrica. */
function htmlListaDroidBench() {
  const porCategoria = new Map();
  for (const a of estado.apps.filter((x) => x.grupo === "droidbench")) {
    const [categoria, nome] = a.nome.split("/");
    if (!porCategoria.has(categoria)) porCategoria.set(categoria, []);
    porCategoria.get(categoria).push([a.nome, nome]);
  }
  const resultado = (nome) => estado.metrica?.apps?.[nome];
  const opcoes = [...porCategoria].map(([categoria, apps]) => `<optgroup label="${esc(categoria)}">${apps.map(([completo, nome]) => {
    const r = resultado(completo);
    const marca = r ? ` ${SIMBOLO[r.flowz3] || ""}${r.unsat ? " ✕" : ""}` : "";
    return `<option value="${esc(completo)}" ${completo === estado.app && estado.vista === "app" ? "selected" : ""}>${esc(nome)}${marca}</option>`;
  }).join("")}</optgroup>`).join("");
  const t = estado.metrica?.totais?.no_alcance;
  const resumo = t ? `<span class="resumo-db" title="Categorias ao alcance do FlowDroid; precisão / cobertura / F1">
      no alcance · FlowDroid F1 ${fmt(t.fd.f1)} · <b>flowz3 F1 ${fmt(t.fz.f1)}</b></span>` : "";
  return `<button id="ver-metrica" class="app-chip ${estado.vista === "metrica" ? "ativo" : ""}">📊 Métrica</button>
    <select id="escolha-db" class="escolha-db" title="✓ acerto · + alarme a mais · − vazamento perdido · ✕ alarme descartado pelo Z3">
      <option value="">Escolha um app (${porCategoria.size} categorias)…</option>${opcoes}</select>${resumo}`;
}

/** Número com 2 casas e vírgula (0.8796 → "0,88"). */
function fmt(v) {
  return v == null ? "–" : Number(v).toFixed(2).replace(".", ",");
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

async function escolherApp(nome) {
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

function atualizarBotoesDoApp() {
  const p = estado.painel;
  const pode = !!(estado.aparelho && p && p.pacote);
  $("abrir-app").disabled = !pode || p.instalado === false;
  $("instalar-app").disabled = !pode;
  $("abrir-app").title = p && p.instalado === false ? "App não instalado: use Instalar e abrir" : "";
}

/* ================================================================ 2b. métrica do DroidBench */

async function carregarMetrica() {
  try {
    estado.metrica = await obterJson("/api/droidbench");
  } catch (e) {
    estado.metrica = null;
    estado.erroMetrica = e.message;
  }
}

/** Troca o miolo da página: código + flowz3 ("app") ou o painel da métrica ("metrica"). */
function mostrarVista(vista) {
  estado.vista = vista;
  document.querySelector(".colunas").classList.toggle("vista-metrica", vista === "metrica");
  $("painel-metrica").hidden = vista !== "metrica";
}

async function mostrarMetrica() {
  estado.grupo = "droidbench";
  mostrarVista("metrica");
  history.replaceState(null, "", "#metrica");
  await carregarMetrica(); // sempre de novo: a métrica pode ter sido regerada (./flowz3.sh -b)
  desenharApps();
  desenharMetrica();
}

function desenharMetrica() {
  const el = $("painel-metrica");
  const m = estado.metrica;
  if (!m) {
    el.innerHTML = `<h2>DroidBench</h2><div class="cartao"><p>${esc(estado.erroMetrica || "Sem métrica.")}</p>
      <p class="cru">Gere com <code>./flowz3.sh -b PASTA_DO_DROIDBENCH</code> e clique em 📊 Métrica de novo.</p></div>`;
    return;
  }
  const destaques = Object.entries(m.apps).filter(([, a]) => a.descartes.length || a.flowz3 !== a.flowdroid);
  el.innerHTML = `
    <h2>DroidBench <span class="sub">· FlowDroid sozinho × flowz3 (FlowDroid + Z3) · gerado em ${esc(m.gerado_em)}</span></h2>
    <div class="metrica-totais">
      ${cartaoTotal(m.totais.no_alcance, "No alcance do FlowDroid", "Sem as categorias que o FlowDroid não cobre sem extensões")}
      ${cartaoTotal(m.totais.geral, "Todas as categorias", "Inclui comunicação entre componentes, reflexão, código nativo...")}
    </div>
    <div class="cartao">
      <h3>Onde o Z3 mudou o resultado <span class="sub">(${destaques.length} app${destaques.length === 1 ? "" : "s"})</span></h3>
      ${destaques.length ? destaques.map(([nome, a]) => `<button class="app-chip" data-abrir="${esc(nome)}"
          title="FlowDroid: ${esc(a.flowdroid)} → flowz3: ${esc(a.flowz3)}">${esc(nome)}
          <span class="situacao ${classeSituacao(a.flowdroid)}">${esc(a.flowdroid)}</span> →
          <span class="situacao ${classeSituacao(a.flowz3)}">${esc(a.flowz3)}</span></button>`).join(" ")
        : `<p class="vazio">Nenhum: o flowz3 manteve todos os alarmes do FlowDroid.</p>`}
    </div>
    <p class="legenda-metrica">${esc(m.legenda)} Clique numa categoria para ver os apps; clique num app para abrir o código, o grafo e o aparelho.</p>
    <label class="filtro"><input type="checkbox" id="so-diferencas" ${estado.soDiferencas ? "checked" : ""}>
      nos apps das categorias, mostrar só os que não acertaram ou em que as duas ferramentas diferem</label>
    <table class="tabela-metrica">
      <thead><tr><th>categoria</th><th>apps</th><th title="@number_of_leaks somado">esperados</th><th>fluxos</th>
        <th>vereditos</th><th>precisão</th><th>cobertura</th><th>F1</th><th title="certos / errados (meta 0)">descartes</th></tr></thead>
      <tbody>${m.categorias.map((x) => linhaDaCategoria(x)).join("")}</tbody>
      <tfoot>${[m.totais.no_alcance, m.totais.geral].map((t) => linhaDaCategoria(t, true)).join("")}</tfoot>
    </table>
    ${m.avisos.length ? `<details class="cartao"><summary>Avisos (${m.avisos.length})</summary><ul>${m.avisos.map((a) => `<li>${esc(a)}</li>`).join("")}</ul></details>` : ""}`;
  el.querySelectorAll("[data-categoria]").forEach((tr) => tr.addEventListener("click", () => {
    estado.categoriaAberta = estado.categoriaAberta === tr.dataset.categoria ? null : tr.dataset.categoria;
    desenharMetrica();
  }));
  el.querySelectorAll("[data-abrir]").forEach((b) => b.addEventListener("click", (ev) => {
    ev.stopPropagation();
    escolherApp(b.dataset.abrir);
  }));
  $("so-diferencas").addEventListener("change", (ev) => { estado.soDiferencas = ev.target.checked; desenharMetrica(); });
}

/** Cartão com precisão, cobertura e F1 das duas ferramentas, em barras. */
function cartaoTotal(t, titulo, dica) {
  const linha = (rotulo, chave) => `<div class="par-barras"><span class="rot">${rotulo}</span>
      <span class="barras">${barra(t.fd[chave], "fd", "FlowDroid")}${barra(t.fz[chave], "fz", "flowz3")}</span></div>`;
  return `<div class="cartao total" title="${esc(dica)}"><h3>${esc(titulo)}</h3>
    ${linha("Precisão", "precisao")}${linha("Cobertura", "cobertura")}${linha("F1", "f1")}
    <div class="numeros">${t.apps} apps · ${t.esperados} vazamentos esperados · ${t.fluxos} fluxos do FlowDroid:
      <b class="t-sat">${t.sat} SAT</b>, <b class="t-unsat">${t.unsat} UNSAT</b>, <b class="t-unknown">${t.unknown} UNKNOWN</b></div>
    <div class="numeros">Alarmes descartados pelo Z3: <b>${t.descartes_certos}</b> certos ·
      <b class="${t.descartes_errados ? "t-sat" : ""}">${t.descartes_errados}</b> vazamentos reais (meta 0)</div></div>`;
}

function barra(valor, classe, quem) {
  return `<span class="barra-linha"><span class="quem">${quem}</span><span class="barra">
    <span class="enchimento ${classe}" style="width:${Math.round((valor || 0) * 100)}%"></span></span>
    <span class="valor">${fmt(valor)}</span></span>`;
}

/** "0,85 → 0,88": FlowDroid → flowz3, com destaque se mudou. */
function antesDepois(fd, fz) {
  if (fd == null || fz == null) return fd === fz ? `<span class="vazio" title="indefinido (0/0)">–</span>` : `${fmt(fd)} → ${fmt(fz)}`;
  const classe = fz > fd + 1e-9 ? "melhor" : fz < fd - 1e-9 ? "pior" : "";
  return fd === fz ? fmt(fz) : `${fmt(fd)} → <b class="${classe}">${fmt(fz)}</b>`;
}

/** Barrinha empilhada com a proporção SAT / UNSAT / UNKNOWN. */
function vereditos(x) {
  const total = x.sat + x.unsat + x.unknown;
  if (!total) return `<span class="vazio">–</span>`;
  const pedaco = (n, c) => n ? `<span class="${c}" style="flex:${n}" title="${n} ${c.toUpperCase()}"></span>` : "";
  return `<span class="empilhada">${pedaco(x.sat, "sat")}${pedaco(x.unsat, "unsat")}${pedaco(x.unknown, "unknown")}</span>
    <span class="mini">${x.sat}/${x.unsat}/${x.unknown}</span>`;
}

function linhaDaCategoria(x, total = false) {
  const fora = x.fora_do_alcance ? ` <span class="tag" title="${esc(x.motivo_fora)}">fora do alcance</span>` : "";
  const aberta = !total && estado.categoriaAberta === x.nome;
  const linha = `<tr class="${total ? "total" : "categoria"} ${aberta ? "aberta" : ""}" ${total ? "" : `data-categoria="${esc(x.nome)}"`}>
    <td>${total ? "" : (aberta ? "▾ " : "▸ ")}${esc(x.nome)}${fora}</td><td>${x.apps}</td><td>${x.esperados}</td><td>${x.fluxos}</td>
    <td>${vereditos(x)}</td><td>${antesDepois(x.fd.precisao, x.fz.precisao)}</td>
    <td>${antesDepois(x.fd.cobertura, x.fz.cobertura)}</td><td>${antesDepois(x.fd.f1, x.fz.f1)}</td>
    <td>${x.descartes_certos} ✓ / <span class="${x.descartes_errados ? "t-sat" : ""}">${x.descartes_errados} ✗</span></td></tr>`;
  return aberta ? linha + linhaDosApps(x.nome) : linha;
}

function classeSituacao(s) {
  return { "acerto": "ok", "alarme a mais": "fp", "vazamento perdido": "fn" }[s] || "";
}

/** Os apps de uma categoria (linha expandida da tabela). */
function linhaDosApps(categoria) {
  const apps = Object.entries(estado.metrica.apps).filter(([, a]) => a.categoria === categoria)
    .filter(([, a]) => !estado.soDiferencas || a.flowz3 !== "acerto" || a.flowdroid !== a.flowz3);
  const linhas = apps.map(([nome, a]) => `<tr class="app" data-abrir="${esc(nome)}" title="Abrir ${esc(nome)}">
      <td>${esc(a.nome)}${a.erro ? ` <span class="tag erro" title="${esc(a.erro)}">erro</span>` : ""}</td>
      <td></td><td>${a.esperados ?? "?"}</td><td>${a.fluxos}</td><td>${vereditos(a)}</td>
      <td colspan="3">FlowDroid <span class="situacao ${classeSituacao(a.flowdroid)}">${esc(a.flowdroid)}</span>
        · flowz3 <span class="situacao ${classeSituacao(a.flowz3)}">${esc(a.flowz3)}</span></td>
      <td>${a.descartes.map((d) => `linha ${d.linha}: ${esc(d.rotulo)}`).join("; ") || ""}</td></tr>`).join("");
  return `<tr class="apps-da-categoria"><td colspan="9"><table class="tabela-apps"><tbody>
    ${linhas || `<tr><td class="vazio">Nenhum app com diferença nesta categoria.</td></tr>`}</tbody></table></td></tr>`;
}

/* ================================================================ 3. tela do aparelho */

const tela = {
  numero: 0,        // último quadro recebido
  largura: 1080,    // pixels do aparelho (vêm nos cabeçalhos X-Largura/X-Altura)
  altura: 2340,
  urlAtual: null,   // object URL do PNG atual (precisa ser liberado ao trocar)
  quadrosNoSegundo: 0,
  fps: 0,
};

/**
 * Laço de quadros: pede "o próximo depois do N" e espera (o servidor segura o pedido até ter um
 * quadro novo). Com a aba escondida, pausa para não gastar CPU nem adb.
 */
async function lacoDaTela() {
  for (;;) {
    if (document.hidden) { await dormir(500); continue; }
    try {
      const r = await fetch(`/api/tela?depois=${tela.numero}`, { cache: "no-store" });
      tela.numero = Number(r.headers.get("X-Quadro")) || tela.numero;
      if (r.ok) {
        mostrarQuadro(await r.blob(), Number(r.headers.get("X-Largura")), Number(r.headers.get("X-Altura")));
      } else {
        const corpo = await r.json().catch(() => ({}));
        mostrarErroDeTela(corpo.erro || r.statusText);
        await dormir(1000);
      }
    } catch (e) {
      mostrarErroDeTela("Sem conexão com o servidor do visualizador (ele foi encerrado?)");
      await dormir(2000);
    }
  }
}

function mostrarQuadro(blob, largura, altura) {
  const img = $("tela");
  const url = URL.createObjectURL(blob);
  img.src = url;
  if (tela.urlAtual) URL.revokeObjectURL(tela.urlAtual); // libera a memória do quadro anterior
  tela.urlAtual = url;
  if (largura && altura && (largura !== tela.largura || altura !== tela.altura)) {
    tela.largura = largura;
    tela.altura = altura;
    $("tela-area").style.aspectRatio = `${largura} / ${altura}`;
  }
  $("tela-erro").hidden = true;
  tela.quadrosNoSegundo++;
}

function mostrarErroDeTela(msg) {
  const el = $("tela-erro");
  el.textContent = msg;
  el.hidden = false;
}

setInterval(() => {
  tela.fps = tela.quadrosNoSegundo;
  tela.quadrosNoSegundo = 0;
  $("status-tela").textContent = $("tela-erro").hidden ? `${tela.fps} quadros/s · ${tela.largura}×${tela.altura}` : "";
}, 1000);

/** Converte a posição do mouse na página para pixels do aparelho. */
function pontoNoAparelho(ev) {
  const r = $("tela").getBoundingClientRect();
  const x = Math.round(((ev.clientX - r.left) / r.width) * tela.largura);
  const y = Math.round(((ev.clientY - r.top) / r.height) * tela.altura);
  return { x: Math.max(0, Math.min(tela.largura - 1, x)), y: Math.max(0, Math.min(tela.altura - 1, y)) };
}

/** Círculo que aparece onde a pessoa tocou (só efeito visual). */
function marcarToque(ev) {
  const area = $("tela-area");
  const r = area.getBoundingClientRect();
  const dot = document.createElement("div");
  dot.className = "toque";
  dot.style.left = `${ev.clientX - r.left}px`;
  dot.style.top = `${ev.clientY - r.top}px`;
  area.appendChild(dot);
  setTimeout(() => dot.remove(), 500);
}

function prepararEntradaDaTela() {
  const area = $("tela-area");
  let inicio = null; // {x, y, cx, cy, t}: onde e quando o dedo (mouse) desceu

  area.addEventListener("pointerdown", (ev) => {
    if (ev.button !== 0) return;
    area.focus();
    area.setPointerCapture(ev.pointerId);
    inicio = { ...pontoNoAparelho(ev), cx: ev.clientX, cy: ev.clientY, t: performance.now() };
  });
  area.addEventListener("pointerup", (ev) => {
    if (!inicio) return;
    const fim = pontoNoAparelho(ev);
    const andou = Math.hypot(ev.clientX - inicio.cx, ev.clientY - inicio.cy);
    const durou = Math.round(performance.now() - inicio.t);
    marcarToque(ev);
    if (andou < 8 && durou < 450) {
      enviarComAviso("/api/toque", { x: inicio.x, y: inicio.y });
    } else {
      // Arrastar; parado e segurando vira toque longo (swipe sem sair do lugar).
      enviarComAviso("/api/arrastar", { x1: inicio.x, y1: inicio.y, x2: fim.x, y2: fim.y, ms: Math.max(100, durou) });
    }
    inicio = null;
  });

  // Roda do mouse: acumula e manda um "arrastar" vertical a partir do centro.
  let rolagem = 0, temporizador = null;
  area.addEventListener("wheel", (ev) => {
    ev.preventDefault();
    rolagem += ev.deltaY;
    clearTimeout(temporizador);
    temporizador = setTimeout(() => {
      const cx = Math.round(tela.largura / 2), cy = Math.round(tela.altura / 2);
      const dy = Math.max(-tela.altura * 0.4, Math.min(tela.altura * 0.4, -rolagem * 2));
      rolagem = 0;
      enviarComAviso("/api/arrastar", { x1: cx, y1: cy, x2: cx, y2: Math.round(cy + dy), ms: 250 });
    }, 120);
  }, { passive: false });

  prepararTeclado(area);
}

/** Com o foco na tela, o teclado do computador digita no aparelho. */
function prepararTeclado(area) {
  const TECLAS = { Backspace: 67, Enter: 66, Escape: 4, Tab: 61, ArrowUp: 19, ArrowDown: 20, ArrowLeft: 21, ArrowRight: 22, Delete: 112 };
  let buffer = "", temporizador = null;
  const despejar = () => {
    if (buffer) enviarComAviso("/api/texto", { texto: buffer });
    buffer = "";
  };
  area.addEventListener("keydown", (ev) => {
    if (ev.ctrlKey || ev.metaKey || ev.altKey) return;
    if (TECLAS[ev.key] !== undefined) {
      ev.preventDefault();
      despejar(); // manda o texto pendente antes, para manter a ordem
      enviarComAviso("/api/tecla", { codigo: TECLAS[ev.key] });
    } else if (ev.key.length === 1) {
      ev.preventDefault();
      buffer += ev.key; // junta as teclas por um instante: cada "input text" custa ~0,1 s
      clearTimeout(temporizador);
      temporizador = setTimeout(despejar, 250);
    }
  });
}

function prepararControles() {
  $("ampliar-grafo").addEventListener("click", () => document.querySelector(".flowz3").classList.toggle("grafo-grande"));
  document.querySelectorAll("[data-tecla]").forEach((b) =>
    b.addEventListener("click", () => enviarComAviso("/api/tecla", { codigo: Number(b.dataset.tecla) })));
  $("form-texto").addEventListener("submit", async (ev) => {
    ev.preventDefault();
    const texto = $("texto").value;
    if (texto && (await enviarComAviso("/api/texto", { texto }, `Digitado: ${texto}`))) $("texto").value = "";
  });
  $("abrir-app").addEventListener("click", () =>
    enviarComAviso("/api/abrir", { nome: estado.app }, `Abrindo ${estado.app}…`));
  $("instalar-app").addEventListener("click", async () => {
    avisar(`Instalando ${estado.app}…`);
    if (await enviarComAviso("/api/instalar", { nome: estado.app }, `${estado.app} instalado e aberto`)) {
      if (estado.painel) estado.painel.instalado = true;
      atualizarBotoesDoApp();
    }
  });
}

/* ================================================================ 4. código */

const PALAVRAS_JAVA = new Set(("abstract assert boolean break byte case catch char class const continue default do double else enum " +
  "extends final finally float for goto if implements import instanceof int interface long native new package private " +
  "protected public return short static strictfp super switch synchronized this throw throws transient try void volatile " +
  "while var record true false null").split(" "));

/**
 * Realce de sintaxe Java bem simples, linha a linha. `dentroDeComentario` diz se a linha começa
 * dentro de um comentário de bloco; devolve o HTML e o novo valor desse estado.
 */
function realcar(linha, dentroDeComentario) {
  let html = "", i = 0;
  while (i < linha.length) {
    if (dentroDeComentario) {
      const fim = linha.indexOf("*/", i);
      const ate = fim < 0 ? linha.length : fim + 2;
      html += `<span class="com">${esc(linha.slice(i, ate))}</span>`;
      i = ate;
      dentroDeComentario = fim < 0;
      continue;
    }
    const resto = linha.slice(i);
    let m;
    if (resto.startsWith("//")) { html += `<span class="com">${esc(resto)}</span>`; break; }
    if (resto.startsWith("/*")) { dentroDeComentario = true; html += `<span class="com">/*</span>`; i += 2; continue; }
    if ((m = resto.match(/^"(?:[^"\\]|\\.)*"?|^'(?:[^'\\]|\\.)*'?/))) { html += `<span class="str">${esc(m[0])}</span>`; i += m[0].length; continue; }
    if ((m = resto.match(/^\d[\d_]*[lLfFdD]?/))) { html += `<span class="numl">${esc(m[0])}</span>`; i += m[0].length; continue; }
    if ((m = resto.match(/^[A-Za-z_$][\w$]*/))) {
      html += PALAVRAS_JAVA.has(m[0]) ? `<span class="kw">${m[0]}</span>` : esc(m[0]);
      i += m[0].length;
      continue;
    }
    html += esc(linha[i]);
    i++;
  }
  return { html, dentroDeComentario };
}

/**
 * Reúne as marcações de um arquivo: linha → lista de notas {tipo, fluxo, texto}.
 * Tipos: "source", "cond" e o veredito do sink ("sat", "unsat", "unknown").
 */
function marcacoesDoArquivo(classe) {
  const porLinha = new Map();
  const add = (linha, nota) => {
    if (!linha || linha < 0) return;
    if (!porLinha.has(linha)) porLinha.set(linha, []);
    const lista = porLinha.get(linha);
    // A mesma condição/source aparece em vários fluxos: uma nota só, com os fluxos juntos.
    const igual = lista.find((n) => n.tipo === nota.tipo && n.texto === nota.texto);
    if (igual) igual.fluxos.push(nota.fluxo); else lista.push({ ...nota, fluxos: [nota.fluxo] });
  };
  for (const f of estado.painel.fluxos) {
    if (f.source.classe === classe) add(f.source.linha, { tipo: "source", fluxo: f.id, texto: "source" });
    for (const c of f.condicoes) {
      if (c.classe === classe) add(c.linha, { tipo: "cond", fluxo: f.id, texto: c.legivel || c.smt });
    }
    if (f.sink.classe === classe) add(f.sink.linha, { tipo: f.veredito.toLowerCase(), fluxo: f.id, texto: `sink ${f.veredito}` });
  }
  // DroidBench: os sinks marcados no código-fonte (//sink, leak ...) são o gabarito.
  for (const s of estado.painel.gabarito?.sinks || []) {
    if (s.arquivo.replace(/\.java$/, "").replaceAll("/", ".") !== classe) continue;
    if (!porLinha.has(s.linha)) porLinha.set(s.linha, []);
    porLinha.get(s.linha).push({ tipo: "gabarito", rotulo: s.rotulo, texto: `gabarito: ${s.rotulo}`, comentario: s.comentario, fluxos: [] });
  }
  return porLinha;
}

function desenharCodigo(rolar) {
  const p = estado.painel;
  $("titulo-codigo").textContent = p ? `· ${p.nome}` : "";
  desenharAbas();
  const arq = p?.arquivos.find((a) => a.classe === estado.arquivo);
  if (!arq) {
    $("codigo").innerHTML = `<p class="vazio" style="padding:8px">Código-fonte não encontrado para ${esc(p?.nome)} ` +
      `(esperado em &lt;fontes&gt;/${esc(p?.nome)}/src/main/java).</p>`;
    return;
  }
  const marcas = marcacoesDoArquivo(arq.classe);
  const doFluxo = linhasDoFluxo(arq.classe);
  let comentario = false;
  const html = arq.linhas.map((texto, i) => {
    const n = i + 1;
    const r = realcar(texto, comentario);
    comentario = r.dentroDeComentario;
    const notas = marcas.get(n) || [];
    const doFlowz3 = notas.filter((nota) => nota.tipo !== "gabarito");
    const classes = ["linha"];
    for (const nota of doFlowz3) classes.push(nota.tipo === "source" || nota.tipo === "cond" ? nota.tipo : "sink-" + nota.tipo);
    if (doFluxo.has(n)) classes.push("no-fluxo"); else if (doFlowz3.length) classes.push("fora-do-fluxo");
    // As notas ficam numa coluna "grudada" à direita (CSS sticky), visível mesmo em linhas longas.
    const htmlNotas = `<span class="notas">${notas.map(htmlDaNota).join("")}</span>`;
    return `<div class="${classes.join(" ")}" id="linha-${n}"><span class="num">${n}</span><span class="faixa"></span>` +
      `<span class="txt">${r.html}</span>${htmlNotas}</div>`;
  }).join("");
  // Um invólucro com a largura da linha mais longa: assim todas as linhas têm a mesma largura e a
  // coluna de notas (sticky) gruda na borda direita visível.
  $("codigo").innerHTML = `<div class="linhas">${html}</div>`;
  $("codigo").querySelectorAll("[data-fluxo]").forEach((el) =>
    el.addEventListener("click", () => selecionarFluxo(Number(el.dataset.fluxo))));
  if (rolar) rolarParaLinha(linhaPrincipalDoFluxo(arq.classe));
}

function htmlDaNota(nota) {
  if (nota.tipo === "gabarito") {
    const classe = { "vaza": "vaza", "não vaza": "nao-vaza" }[nota.rotulo] || "incerto";
    return `<span class="nota gabarito ${classe}" title="Gabarito do DroidBench: ${esc(nota.comentario)}">${esc(nota.texto)}</span>`;
  }
  const fluxos = nota.fluxos.map((id) => "fluxo " + id).join(", ");
  const alvo = nota.fluxos.includes(estado.fluxo) ? estado.fluxo : nota.fluxos[0];
  return `<span class="nota ${nota.tipo}" data-fluxo="${alvo}" title="${esc(fluxos)}">${esc(nota.texto)} · ${esc(nota.fluxos.join(","))}</span>`;
}

/** Linhas (deste arquivo) que fazem parte do fluxo selecionado: source, condições e sink. */
function linhasDoFluxo(classe) {
  const f = fluxoSelecionado();
  const linhas = new Set();
  if (!f) return linhas;
  if (f.source.classe === classe) linhas.add(f.source.linha);
  if (f.sink.classe === classe) linhas.add(f.sink.linha);
  for (const c of f.condicoes) if (c.classe === classe) linhas.add(c.linha);
  return linhas;
}

function linhaPrincipalDoFluxo(classe) {
  const f = fluxoSelecionado();
  if (!f) return null;
  if (f.source.classe === classe) return f.source.linha;
  return f.sink.classe === classe ? f.sink.linha : null;
}

function rolarParaLinha(n) {
  const el = n && document.getElementById("linha-" + n);
  if (el) el.scrollIntoView({ block: "center", behavior: "smooth" });
}

function desenharAbas() {
  const arqs = estado.painel?.arquivos || [];
  $("abas-arquivos").innerHTML = arqs.length > 1
    ? arqs.map((a) => `<button data-classe="${esc(a.classe)}" class="${a.classe === estado.arquivo ? "ativo" : ""}">${esc(a.caminho.split("/").pop())}</button>`).join("")
    : "";
  $("abas-arquivos").querySelectorAll("[data-classe]").forEach((b) => b.addEventListener("click", () => {
    estado.arquivo = b.dataset.classe;
    desenharCodigo(true);
  }));
}

/* ================================================================ 5. flowz3 */

const fluxoSelecionado = () => estado.painel?.fluxos.find((f) => f.id === estado.fluxo) || null;

function selecionarFluxo(id) {
  estado.fluxo = id;
  const f = fluxoSelecionado();
  // Se o fluxo está em outro arquivo, abre esse arquivo.
  if (f && f.source.classe !== estado.arquivo && f.sink.classe !== estado.arquivo) {
    const alvo = estado.painel.arquivos.find((a) => a.classe === f.sink.classe || a.classe === f.source.classe);
    if (alvo) estado.arquivo = alvo.classe;
  }
  desenharCodigo(true);
  desenharAnalise();
}

function desenharAnalise() {
  const p = estado.painel;
  const el = $("analise");
  if (!p) return;
  desenharGrafo();
  const gabarito = cartaoGabarito(p);
  if (!p.analise) {
    const comando = p.grupo === "droidbench" ? "./flowz3.sh -b PASTA_DO_DROIDBENCH" : `./flowz3.sh ${esc(p.nome)}`;
    el.innerHTML = gabarito + `<div class="cartao"><p>Este APK ainda não foi analisado.</p>
      <p class="cru">Rode <code>${comando}</code> no terminal e escolha o app de novo.</p></div>`;
    return;
  }
  const a = p.analise;
  const r = a.resumo || {};
  const cfg = a.configuracao || {};
  const ferr = a.ferramentas || {};
  const resumo = `<div class="cartao resumo-analise">
      <div><b>${esc(a.apk)}</b> · ${r.total ?? 0} fluxo(s): <b>${r.sat ?? 0}</b> SAT, <b>${r.unsat ?? 0}</b> UNSAT, <b>${r.unknown ?? 0}</b> UNKNOWN</div>
      <div>k = ${esc(cfg.k)} · timeout do Z3 = ${esc(cfg.timeout_ms)} ms · tempo total ${esc(a.tempos_ms?.total)} ms</div>
      <div>flowz3 ${esc(ferr.flowz3)} · FlowDroid ${esc(ferr.flowdroid)} · Z3 ${esc(ferr.z3)}</div>
    </div>`;
  const fluxos = p.fluxos.length
    ? p.fluxos.map(htmlDoFluxo).join("")
    : `<div class="cartao"><p>O FlowDroid não encontrou nenhum fluxo source → sink neste app.</p></div>`;
  el.innerHTML = gabarito + resumo + fluxos;
  el.querySelectorAll(".fluxo").forEach((c) => c.addEventListener("click", (ev) => {
    if (ev.target.closest("button, summary, details")) return; // botões e detalhes não trocam a seleção
    selecionarFluxo(Number(c.dataset.id));
  }));
  el.querySelectorAll("[data-digitar]").forEach((b) => b.addEventListener("click", () =>
    enviarComAviso("/api/texto", { texto: b.dataset.digitar }, `Digitado: ${b.dataset.digitar}`)));
  $("voltar-metrica")?.addEventListener("click", mostrarMetrica);
  el.querySelector(".fluxo.selecionado")?.scrollIntoView({ block: "nearest" });
}

/** DroidBench: o que o gabarito espera e como cada ferramenta se saiu neste app. */
function cartaoGabarito(p) {
  const g = p.gabarito;
  if (p.grupo !== "droidbench") return "";
  if (!g) return `<div class="cartao gabarito-db"><p class="vazio">Sem gabarito: gere a métrica com ./flowz3.sh -b.</p></div>`;
  const conta = (r) => g.sinks.filter((s) => s.rotulo === r).length;
  return `<div class="cartao gabarito-db"><h3>Gabarito do DroidBench <button class="mini" id="voltar-metrica">📊 métrica</button></h3>
    <div>Vazamentos esperados (<code>@number_of_leaks</code>): <b>${g.esperados ?? "?"}</b> ·
      sinks marcados no código: ${conta("vaza")} vaza, ${conta("não vaza")} não vaza${conta("?") ? `, ${conta("?")} sem rótulo` : ""}</div>
    <div>FlowDroid sozinho (${g.fluxos} alarme${g.fluxos === 1 ? "" : "s"}): <span class="situacao ${classeSituacao(g.flowdroid)}">${esc(g.flowdroid)}</span>
      · flowz3 (${g.sat + g.unknown} mantido${g.sat + g.unknown === 1 ? "" : "s"}): <span class="situacao ${classeSituacao(g.flowz3)}">${esc(g.flowz3)}</span></div>
    ${g.sinks.some((s) => s.rotulo === "não vaza" && /\bleak\b/i.test(s.comentario) && !/no leak/i.test(s.comentario))
      ? `<div class="aviso-gabarito" title="A métrica por app usa o @number_of_leaks.">
      Atenção: há sink comentado como <i>leak</i>, mas a descrição e o código deste app dizem que nada vaza
      (<code>@number_of_leaks 0</code>). O comentário marca o sink que uma análise imprecisa acusaria; aqui ele conta como "não vaza".</div>` : ""}
    ${g.descartes.length ? `<div>Descartados pelo Z3: ${g.descartes.map((d) => `sink da linha ${d.linha} (gabarito: <b>${esc(d.rotulo)}</b>)`).join("; ")}</div>` : ""}
  </div>`;
}

function htmlDoFluxo(f) {
  const sel = f.id === estado.fluxo;
  const cabecalho = `<h3><span class="selo ${esc(f.veredito)}">${esc(f.veredito)}</span>
      Fluxo ${f.id} <span class="cru">linha ${f.source.linha} → ${f.sink.linha}</span></h3>
      <div class="cru">${esc(nomeCurto(f.source.stmt))} ⟶ ${esc(nomeCurto(f.sink.stmt))}</div>
      <p class="explicacao">${esc(f.explicacao)}</p>`;
  if (!sel) return `<div class="cartao fluxo" data-id="${f.id}">${cabecalho}</div>`;
  return `<div class="cartao fluxo selecionado" data-id="${f.id}">${cabecalho}
      ${secaoCondicoes(f)}${secaoVariaveis(f)}${secaoModelo(f)}${secaoAcoes(f)}${secaoCaminho(f)}${secaoAvisos(f)}
    </div>`;
}

/** Do Jimple de uma chamada, só "Classe.metodo": "...<android.util.Log: int i(...)>..." → "Log.i". */
function nomeCurto(stmt) {
  const m = /<([\w.$]+): [^ ]+ ([\w$<>]+)\(/.exec(stmt || "");
  return m ? `${m[1].split(".").pop()}.${m[2]}` : stmt;
}

function secaoCondicoes(f) {
  if (!f.condicoes.length) {
    return `<div class="secao"><h4>Condições do caminho</h4><p class="cru">Nenhuma: o caminho não depende de if.</p></div>`;
  }
  const linhas = f.condicoes.map((c) => `<tr>
      <td class="l">${c.linha > 0 ? c.linha : "?"}</td>
      <td><code>${esc(c.legivel || c.smt)}</code>
        <div class="cru mono">${esc(c.jimple)} · ramo ${esc(c.ramo)} · SMT ${esc(c.smt)}</div>
        ${c.motivo ? `<div class="alerta">${esc(c.motivo)}</div>` : ""}</td>
      <td class="s"><span class="sit ${esc(c.situacao)}">${esc(c.situacao)}</span></td></tr>`).join("");
  return `<div class="secao"><h4>Condições do caminho (todas precisam valer: ∧)</h4>
      <table class="conds">${linhas}</table></div>`;
}

function secaoVariaveis(f) {
  const v = Object.entries(f.variaveis || {});
  if (!v.length) return "";
  return `<div class="secao"><h4>Variáveis do Z3 e de onde vêm</h4><div class="pares">
      ${v.map(([k, o]) => `<span class="k mono">${esc(k)}</span><span>${esc(o)}</span>`).join("")}</div></div>`;
}

function secaoModelo(f) {
  const m = Object.entries(f.modelo || {});
  if (f.veredito !== "SAT" || !m.length) return "";
  return `<div class="secao"><h4>Modelo do Z3 (um exemplo de entrada)</h4><div class="pares">
      ${m.map(([k, v]) => `<span class="k mono">${esc(k)}</span><span class="mono">= ${esc(v)}</span>`).join("")}</div></div>`;
}

function secaoAcoes(f) {
  let corpo;
  if (f.veredito === "UNSAT") {
    corpo = `<p class="cru">Nenhuma: não existe entrada que leve o dado até este sink.</p>`;
  } else if (!f.acoes.length) {
    corpo = `<p class="cru">O Z3 não deu um modelo para este fluxo${f.veredito === "UNKNOWN" ? " (UNKNOWN)" : ""}.</p>`;
  } else {
    corpo = f.acoes.map((a) => {
      const botao = a.tipo === "DIGITAR" && /^[\x20-\x7e]+$/.test(a.valor)
        ? `<button data-digitar="${esc(a.valor)}" title="Toque antes no campo ${esc(a.campo)} na tela do aparelho">Digitar ${esc(a.valor)}</button>`
        : "";
      return `<div class="acao">→ ${esc(a.texto)} ${botao}</div>`;
    }).join("") + `<div class="acao">→ Toque no botão que dispara a ação (ex.: Enviar)</div>`;
  }
  return `<div class="secao"><h4>Próxima ação no aparelho</h4>${corpo}</div>`;
}

function secaoCaminho(f) {
  const passos = (f.caminho || []).map((s) => `<li class="mono">${esc(s)}</li>`).join("");
  return `<div class="secao"><details><summary>Caminho do dado no Jimple (FlowDroid), ${(f.caminho || []).length} passo(s)
      · caminhos de dados ${f.caminhos_de_dados}, analisados ${f.caminhos_analisados}</summary>
      <ol class="passos">${passos}</ol></details></div>`;
}

function secaoAvisos(f) {
  const avisos = [];
  if (!f.analise_completa) avisos.push("Alguns caminhos foram cortados pelo limite k de laços: o veredito não pode ser UNSAT.");
  for (const l of f.lacunas || []) avisos.push("Lacuna: " + l);
  for (const c of f.condicoes_nao_traduzidas || []) avisos.push(`Condição não traduzida na linha ${c.linha} (vira variável livre): ${c.jimple}`);
  return avisos.length ? `<div class="secao">${avisos.map((a) => `<div class="alerta">⚠ ${esc(a)}</div>`).join("")}</div>` : "";
}

/* ================================================================ 6. grafo dos fluxos */

/*
  O servidor manda o grafo pronto (nós e arestas, GrafoDosFluxos.java); aqui só calculamos onde
  cada nó fica e desenhamos em SVG. O layout é "em camadas" (estilo Sugiyama, bem simplificado):
    1. camada de cada nó = maior distância a partir de uma raiz (o source fica no topo, o sink embaixo);
    2. dentro da camada, cada nó tenta ficar embaixo da média dos seus antecessores (baricentro);
    3. arestas viram curvas de Bézier de baixo de um nó até o topo do outro.
*/
const GRAFO = { altura: 40, espacoV: 46, espacoH: 18, margem: 14, larguraMax: 250, larguraMin: 96 };
const SVG_NS = "http://www.w3.org/2000/svg";

let medidor = null;
/** Largura do texto em pixels, medida num canvas com a mesma fonte do SVG. */
function larguraDoTexto(texto, fonte = "11.5px ui-monospace, Menlo, Consolas, monospace") {
  medidor = medidor || document.createElement("canvas").getContext("2d");
  medidor.font = fonte;
  return medidor.measureText(texto).width;
}

const cortar = (t, n) => (t.length > n ? t.slice(0, n - 1) + "…" : t);

function detalheDoNo(n) {
  const fl = `fluxo${n.fluxos.length > 1 ? "s" : ""} ${n.fluxos.join(",")}`;
  switch (n.tipo) {
    case "source": return `SOURCE · linha ${n.linha} · ${fl}`;
    case "sink": return `SINK ${n.veredito}${n.estado === "inalcancavel" ? " · nunca alcançado" : ""} · linha ${n.linha} · ${fl}`;
    case "condicao": {
      if (n.estado === "impossivel") return `✕ impossível · linha ${n.linha} · ${fl}`;
      if (n.estado === "inalcancavel") return `nunca alcançado · linha ${n.linha} · ${fl}`;
      return `if · linha ${n.linha}${n.detalhe && n.detalhe !== "EXATA" ? " · " + n.detalhe : ""}${n.conflito ? " · conflito" : ""} · ${fl}`;
    }
    case "variavel": return cortar(n.detalhe || "variável do Z3", 40);
    default: return `passo do dado · ${fl}`;
  }
}

/** Calcula camada e posição (x, y) de cada nó. Devolve {nos: Map, largura, altura}. */
function layoutDoGrafo(grafo) {
  const nos = new Map(grafo.nos.map((n) => [n.id, { ...n, entram: [], saem: [] }]));
  for (const a of grafo.arestas) {
    nos.get(a.de)?.saem.push(a.para);
    nos.get(a.para)?.entram.push(a.de);
  }
  // 1. camadas: caminho mais longo vindo das raízes (ignorando ciclos, se houver).
  const camada = new Map(), visitando = new Set();
  const calcular = (id) => {
    if (camada.has(id)) return camada.get(id);
    visitando.add(id);
    let c = 0;
    for (const p of nos.get(id).entram) if (!visitando.has(p)) c = Math.max(c, calcular(p) + 1);
    visitando.delete(id);
    camada.set(id, c);
    return c;
  };
  for (const id of nos.keys()) calcular(id);
  // Variáveis ficam logo acima da primeira condição que as usa, e não todas no topo.
  for (const n of nos.values()) {
    if (n.tipo === "variavel" && n.saem.length) camada.set(n.id, Math.max(0, Math.min(...n.saem.map((s) => camada.get(s))) - 1));
  }
  const camadas = [];
  for (const [id, c] of camada) (camadas[c] = camadas[c] || []).push(nos.get(id));
  // 2. largura de cada nó (texto medido) e posição dentro da camada.
  for (const n of nos.values()) {
    n.rotuloCurto = cortar(n.rotulo, 34);
    n.det = detalheDoNo(n);
    const w = Math.max(larguraDoTexto(n.rotuloCurto), larguraDoTexto(n.det, "10px system-ui, sans-serif")) + 22;
    n.w = Math.max(GRAFO.larguraMin, Math.min(GRAFO.larguraMax, w));
    n.h = GRAFO.altura;
  }
  let larguraTotal = 0;
  camadas.forEach((lista = [], c) => {
    for (const n of lista) {
      const pais = n.entram.map((p) => nos.get(p)).filter((p) => p.x !== undefined);
      n.desejado = pais.length ? pais.reduce((s, p) => s + p.x + p.w / 2, 0) / pais.length : null;
    }
    lista.sort((a, b) => (a.desejado ?? -1) - (b.desejado ?? -1));
    let direita = GRAFO.margem;
    for (const n of lista) {
      const alvo = n.desejado === null ? direita : n.desejado - n.w / 2;
      n.x = Math.max(direita, alvo);
      n.y = GRAFO.margem + c * (GRAFO.altura + GRAFO.espacoV);
      direita = n.x + n.w + GRAFO.espacoH;
    }
    larguraTotal = Math.max(larguraTotal, direita);
  });
  const altura = GRAFO.margem * 2 + camadas.length * (GRAFO.altura + GRAFO.espacoV) - GRAFO.espacoV;
  return { nos, largura: larguraTotal + GRAFO.margem, altura };
}

function elementoSvg(tag, atributos = {}, pai = null) {
  const el = document.createElementNS(SVG_NS, tag);
  for (const [k, v] of Object.entries(atributos)) el.setAttribute(k, v);
  if (pai) pai.appendChild(el);
  return el;
}

/** Curva de uma aresta. Dado sai um pouco à esquerda e controle à direita, para não se sobreporem. */
function caminhoDaAresta(a, de, para) {
  const desloc = a.tipo === "dado" ? -10 : a.tipo === "controle" ? 10 : 0;
  const x1 = de.x + de.w / 2 + desloc, y1 = de.y + de.h;
  const x2 = para.x + para.w / 2 + desloc, y2 = para.y;
  if (y2 > y1) {
    const dy = Math.max(24, (y2 - y1) / 2);
    return { d: `M${x1},${y1} C${x1},${y1 + dy} ${x2},${y2 - dy} ${x2},${y2 - 2}`, meio: [(x1 + x2) / 2, (y1 + y2) / 2] };
  }
  // Aresta "para trás" (laço): contorna pela direita.
  const xr = Math.max(de.x + de.w, para.x + para.w) + 30;
  const ya = de.y + de.h / 2, yb = para.y + para.h / 2;
  return { d: `M${de.x + de.w},${ya} C${xr},${ya} ${xr},${yb} ${para.x + para.w + 2},${yb}`, meio: [xr - 8, (ya + yb) / 2] };
}

function desenharGrafo() {
  const area = $("grafo-area");
  const grafo = estado.painel?.grafo;
  if (!grafo || !grafo.nos.length) {
    area.innerHTML = `<p class="vazio" style="padding:8px">${estado.painel?.analise ? "Nenhum fluxo source → sink neste app." : "Sem análise para este app."}</p>`;
    return;
  }
  const { nos, largura, altura } = layoutDoGrafo(grafo);
  const svg = elementoSvg("svg", { width: largura, height: altura, viewBox: `0 0 ${largura} ${altura}`, role: "img",
    "aria-label": "Grafo dos fluxos de contaminação" });
  const defs = elementoSvg("defs", {}, svg);
  for (const tipo of ["dado", "controle", "uso", "bloqueada"]) {
    const m = elementoSvg("marker", { id: `seta-${tipo}`, viewBox: "0 0 10 10", refX: 9, refY: 5, markerWidth: 7, markerHeight: 7, orient: "auto-start-reverse" }, defs);
    elementoSvg("path", { d: "M0,0 L10,5 L0,10 z", class: `seta-${tipo}` }, m);
  }
  const noFluxo = (lista) => estado.fluxo === null || lista.includes(estado.fluxo);
  for (const a of grafo.arestas) {
    const de = nos.get(a.de), para = nos.get(a.para);
    if (!de || !para) continue;
    const { d, meio } = caminhoDaAresta(a, de, para);
    const apagado = noFluxo(a.fluxos) ? "" : " apagado";
    // estado: "normal", "impossivel" (o Z3 provou que a execução não passa aqui) ou
    // "inalcancavel" (vem depois do ponto impossível). Os dois últimos são desenhados cinza e tracejados.
    const bloqueada = a.estado && a.estado !== "normal";
    const seta = bloqueada ? "bloqueada" : a.tipo;
    const p = elementoSvg("path", { d, class: `ga ${a.tipo}${bloqueada ? " " + a.estado : ""}${apagado}`, "marker-end": `url(#seta-${seta})` }, svg);
    elementoSvg("title", {}, p).textContent = tituloDaAresta(a, nos.get(a.para));
    if (a.rotulo && a.tipo === "dado") {
      elementoSvg("text", { x: meio[0] - 14, y: meio[1], class: `ga-rotulo${bloqueada ? " bloqueada" : ""}${apagado}`, "text-anchor": "end" }, svg).textContent = a.rotulo;
    }
    if (a.estado === "impossivel") desenharCorte(svg, meio, apagado, p.querySelector("title").textContent);
  }
  for (const n of nos.values()) desenharNo(svg, n, noFluxo(n.fluxos));
  area.replaceChildren(svg);
}

/** Texto ao passar o mouse sobre uma aresta. */
function tituloDaAresta(a, para) {
  const base = `${a.tipo} · fluxo(s) ${a.fluxos.join(",")}`;
  if (a.estado === "impossivel") return `${base}\nCaminho impossível (Z3): ${para?.conflito || "as condições se contradizem"}`;
  if (a.estado === "inalcancavel") return `${base}\nNunca acontece: vem depois de um ponto impossível do caminho`;
  return base;
}

/** O "✕" no meio da aresta onde o caminho morre. */
function desenharCorte(svg, [x, y], apagado, titulo) {
  const g = elementoSvg("g", { class: `ga-corte${apagado}`, transform: `translate(${x},${y})` }, svg);
  elementoSvg("circle", { r: 8 }, g);
  elementoSvg("path", { d: "M-3.5,-3.5 L3.5,3.5 M3.5,-3.5 L-3.5,3.5" }, g);
  elementoSvg("title", {}, g).textContent = titulo;
}

function desenharNo(svg, n, ativo) {
  const estadoDoNo = n.estado && n.estado !== "normal" ? n.estado : "";
  const extra = [n.tipo, n.veredito || "", n.tipo === "condicao" ? n.detalhe : "", estadoDoNo,
    n.conflito ? "conflito" : "", ativo ? "" : "apagado"].join(" ");
  const g = elementoSvg("g", { class: `gn ${extra}`, transform: `translate(${n.x},${n.y})` }, svg);
  // Cantos: variável = pílula, condição = bem arredondado, o resto = quase reto.
  const raio = n.tipo === "variavel" ? n.h / 2 : n.tipo === "condicao" ? 12 : 5;
  elementoSvg("rect", { width: n.w, height: n.h, rx: raio }, g);
  elementoSvg("text", { x: n.w / 2, y: 16, "text-anchor": "middle" }, g).textContent = n.rotuloCurto;
  elementoSvg("text", { x: n.w / 2, y: 31, "text-anchor": "middle", class: "det" }, g).textContent = n.det;
  const conflito = n.conflito ? `\nConflito (Z3): ${n.conflito}` : "";
  elementoSvg("title", {}, g).textContent = `${n.rotulo}\n${n.tipo === "variavel" ? "origem: " + n.detalhe : n.det}${conflito}`;
  g.addEventListener("click", () => clicarNoNo(n));
}

/** Clique num nó: seleciona um fluxo que passa por ele e mostra a linha no código. */
function clicarNoNo(n) {
  if (n.fluxos.length && !n.fluxos.includes(estado.fluxo)) selecionarFluxo(n.fluxos[0]);
  if (n.linha > 0 && n.classe) {
    if (n.classe !== estado.arquivo && estado.painel.arquivos.some((a) => a.classe === n.classe)) {
      estado.arquivo = n.classe;
      desenharCodigo(false);
    }
    rolarParaLinha(n.linha);
    const el = document.getElementById("linha-" + n.linha);
    if (el) { el.classList.remove("piscar"); void el.offsetWidth; el.classList.add("piscar"); }
  }
}

/* ================================================================ início */

async function iniciar() {
  prepararEntradaDaTela();
  prepararControles();
  await carregarApps();
  const doEndereco = decodeURIComponent(location.hash.slice(1));
  if (doEndereco === "metrica" && estado.temDroidbench) {
    mostrarMetrica();
  } else {
    const inicial = estado.apps.find((a) => a.nome === doEndereco) || estado.apps.find((a) => a.grupo !== "droidbench") || estado.apps[0];
    if (inicial) escolherApp(inicial.nome);
  }
  // Endereço com #nome-do-app ou #metrica (ex.: colado de outra aba) também troca a vista.
  window.addEventListener("hashchange", () => {
    const nome = decodeURIComponent(location.hash.slice(1));
    if (nome === "metrica" && estado.temDroidbench && estado.vista !== "metrica") mostrarMetrica();
    else if (nome !== estado.app && estado.apps.some((a) => a.nome === nome)) escolherApp(nome);
  });
  lacoDaTela();
  // A cada 5 s confere se o aparelho apareceu/sumiu e se há análises novas.
  setInterval(async () => {
    try {
      const r = await obterJson("/api/apps");
      estado.apps = r.apps;
      estado.temDroidbench = !!r.tem_droidbench;
      if (r.aparelho !== estado.aparelho) mostrarAparelho(r.aparelho);
      desenharApps();
    } catch (e) { /* servidor fora: o laço da tela já mostra o aviso */ }
  }, 5000);
}

// Erro de JavaScript não tratado: mostra no aviso (senão a página só "não faz nada").
window.addEventListener("error", (ev) => avisar(`Erro na página: ${ev.message}`, true));
window.addEventListener("unhandledrejection", (ev) => avisar(`Erro na página: ${ev.reason?.message || ev.reason}`, true));

iniciar();
