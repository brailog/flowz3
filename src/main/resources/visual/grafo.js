/*
  grafo.js: o grafo dos fluxos em SVG. O servidor manda o grafo pronto (nós e arestas,
  GrafoDosFluxos.java); aqui só calculamos onde cada nó fica e desenhamos.

  Layout "em camadas" (estilo Sugiyama, bem simplificado):
    1. camada de cada nó = maior distância a partir de uma raiz (source no topo, sink embaixo);
    2. dentro da camada, cada nó tenta ficar embaixo da média dos seus antecessores (baricentro);
    3. arestas viram curvas de Bézier de baixo de um nó até o topo do outro.
  Caminho impossível (UNSAT): a aresta onde o Z3 corta ganha um ✕, e o que vem depois fica cinza.
*/
import { $, cortar } from "./util.js";
import { estado } from "./estado.js";
import { desenharCodigo, piscarLinha } from "./codigo.js";
import { selecionarFluxo } from "./fluxos.js";
import { escalaDe } from "./janelas.js";

const GRAFO = { altura: 40, espacoV: 46, espacoH: 18, margem: 14, larguraMax: 250, larguraMin: 96 };
const SVG_NS = "http://www.w3.org/2000/svg";

let medidor = null;
/** Largura do texto em pixels, medida num canvas com a mesma fonte do SVG (a do tema). */
function larguraDoTexto(texto, mono = true) {
  medidor = medidor || document.createElement("canvas").getContext("2d");
  const css = getComputedStyle(document.documentElement);
  medidor.font = mono ? `11.5px ${css.getPropertyValue("--font-mono")}` : `10px ${css.getPropertyValue("--font-sans")}`;
  return medidor.measureText(texto).width;
}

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
    const w = Math.max(larguraDoTexto(n.rotuloCurto), larguraDoTexto(n.det, false)) + 22;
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

export function desenharGrafo() {
  const area = $("grafo-area");
  const grafo = estado.painel?.grafo;
  if (!grafo || !grafo.nos.length) {
    area.innerHTML = `<p class="vazio" style="padding:12px 16px">○ ${estado.painel?.analise ? "Nenhum fluxo source → sink neste app." : "Sem análise para este app."}</p>`;
    return;
  }
  const { nos, largura, altura } = layoutDoGrafo(grafo);
  const escala = escalaDe("grafo"); // A− / A+: aumenta o desenho todo, sem refazer o layout
  const svg = elementoSvg("svg", { width: largura * escala, height: altura * escala, viewBox: `0 0 ${largura} ${altura}`, role: "img",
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
    // "inalcancavel" (vem depois do ponto impossível). Os dois últimos ficam cinza e tracejados.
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
  // Cantos: variável = mais arredondada, condição = média, o resto = quase reto (como o design system).
  const raio = n.tipo === "variavel" ? 12 : n.tipo === "condicao" ? 8 : 4;
  elementoSvg("rect", { width: n.w, height: n.h, rx: raio }, g);
  elementoSvg("text", { x: n.w / 2, y: 16, "text-anchor": "middle" }, g).textContent = n.rotuloCurto;
  elementoSvg("text", { x: n.w / 2, y: 31, "text-anchor": "middle", class: "det" }, g).textContent = n.det;
  const conflito = n.conflito ? `\nConflito (Z3): ${n.conflito}` : "";
  elementoSvg("title", {}, g).textContent = `${n.rotulo}\n${n.tipo === "variavel" ? "origem: " + n.detalhe : n.det}${conflito}`;
  g.addEventListener("click", () => clicarNoNo(n));
}

/** Clique num nó: seleciona um fluxo que passa por ele e pisca a linha no código. */
function clicarNoNo(n) {
  if (n.fluxos.length && !n.fluxos.includes(estado.fluxo)) selecionarFluxo(n.fluxos[0]);
  if (n.linha > 0 && n.classe) {
    if (n.classe !== estado.arquivo && estado.painel.arquivos.some((a) => a.classe === n.classe)) {
      estado.arquivo = n.classe;
      desenharCodigo(false);
    }
    piscarLinha(n.linha);
  }
}
