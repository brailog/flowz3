/*
  codigo.js: a janela de código. Realce de sintaxe Java (cores do Monokai) e, em cada linha, as
  marcações do flowz3: faixa colorida (source, condição, sink pelo veredito) e etiquetas à direita.
  No DroidBench, também a etiqueta tracejada do gabarito (//sink, leak / no leak).
*/
import { $, esc, prompt } from "./util.js";
import { estado, fluxoSelecionado } from "./estado.js";
import { selecionarFluxo } from "./fluxos.js";

const PALAVRAS_JAVA = new Set(("abstract assert boolean break byte case catch char class const continue default do double else enum " +
  "extends final finally float for goto if implements import instanceof int interface long native new package private " +
  "protected public return short static strictfp super switch synchronized this throw throws transient try void volatile " +
  "while var record true false null").split(" "));

/**
 * Realce simples, linha a linha. `dentroDeComentario` diz se a linha começa dentro de um comentário
 * de bloco; devolve o HTML e o novo valor desse estado (como um gerador que guarda estado).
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
      const palavra = m[0];
      if (PALAVRAS_JAVA.has(palavra)) html += `<span class="kw">${palavra}</span>`;
      else if (/^[A-Z]/.test(palavra) && /[a-z]/.test(palavra)) html += `<span class="tipo">${palavra}</span>`; // nomes de classe
      else html += esc(palavra);
      i += palavra.length;
      continue;
    }
    html += esc(linha[i]);
    i++;
  }
  return { html, dentroDeComentario };
}

/**
 * Reúne as marcações de um arquivo: linha → lista de notas {tipo, fluxos, texto}.
 * Tipos: "source", "cond", o veredito do sink ("sat", "unsat", "unknown") e "gabarito".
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
  const glifo = { SAT: "✗", UNSAT: "✓", UNKNOWN: "●" };
  for (const f of estado.painel.fluxos) {
    if (f.source.classe === classe) add(f.source.linha, { tipo: "source", fluxo: f.id, texto: "source" });
    for (const c of f.condicoes) {
      if (c.classe === classe) add(c.linha, { tipo: "cond", fluxo: f.id, texto: c.legivel || c.smt });
    }
    if (f.sink.classe === classe) add(f.sink.linha, { tipo: f.veredito.toLowerCase(), fluxo: f.id, texto: `${glifo[f.veredito]} sink ${f.veredito}` });
  }
  for (const s of estado.painel.gabarito?.sinks || []) {
    if (s.arquivo.replace(/\.java$/, "").replaceAll("/", ".") !== classe) continue;
    if (!porLinha.has(s.linha)) porLinha.set(s.linha, []);
    porLinha.get(s.linha).push({ tipo: "gabarito", rotulo: s.rotulo, texto: `gabarito: ${s.rotulo}`, comentario: s.comentario, fluxos: [] });
  }
  return porLinha;
}

/** Redesenha a janela de código; com `rolar`, leva a vista até a linha principal do fluxo. */
export function desenharCodigo(rolar) {
  const p = estado.painel;
  desenharAbas();
  const arq = p?.arquivos.find((a) => a.classe === estado.arquivo);
  $("titulo-codigo").textContent = arq ? arq.caminho.split("/").pop() : p ? p.nome : "";
  if (!arq) {
    const dica = p?.grupo === "droidbench"
      ? prompt("./flowz3.sh -v -b ../DroidBench", "o código do DroidBench vem da pasta dele")
      : prompt(`ls apps-teste/${p?.nome ?? "NOME"}/src/main/java`, "onde o visualizador procura");
    $("codigo").innerHTML = `<div style="padding:12px 16px"><p class="vazio">Código-fonte não encontrado para ${esc(p?.nome)}.
      O grafo e os fluxos ao lado vêm do resultado da análise.</p>${dica}</div>`;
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
    return `<div class="${classes.join(" ")}" id="linha-${n}"><span class="num">${n}</span><span class="faixa"></span>` +
      `<span class="txt">${r.html}</span><span class="notas">${notas.map(htmlDaNota).join("")}</span></div>`;
  }).join("");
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
  const alvo = nota.fluxos.includes(estado.fluxo) ? estado.fluxo : nota.fluxos[0];
  return `<span class="nota ${nota.tipo}" data-fluxo="${alvo}" title="fluxo(s) ${esc(nota.fluxos.join(", "))}">${esc(nota.texto)} · ${esc(nota.fluxos.join(","))}</span>`;
}

/** Linhas (deste arquivo) do fluxo selecionado: source, condições e sink. */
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

export function rolarParaLinha(n) {
  const el = n && document.getElementById("linha-" + n);
  if (el) el.scrollIntoView({ block: "center", behavior: "smooth" });
}

/** Rola até a linha e a faz piscar (usado pelo clique num nó do grafo). */
export function piscarLinha(n) {
  rolarParaLinha(n);
  const el = document.getElementById("linha-" + n);
  if (el) { el.classList.remove("piscar"); void el.offsetWidth; el.classList.add("piscar"); }
}

/** Uma aba por arquivo .java, quando o app tem mais de um. */
function desenharAbas() {
  const arqs = estado.painel?.arquivos || [];
  $("abas-arquivos").innerHTML = arqs.length > 1
    ? arqs.map((a) => `<button class="botao ${a.classe === estado.arquivo ? "ativo" : ""}" data-classe="${esc(a.classe)}">${esc(a.caminho.split("/").pop())}</button>`).join("")
    : "";
  $("abas-arquivos").querySelectorAll("[data-classe]").forEach((b) => b.addEventListener("click", () => {
    estado.arquivo = b.dataset.classe;
    desenharCodigo(true);
  }));
}
