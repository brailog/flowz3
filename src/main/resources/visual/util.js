/*
  util.js: utilidades usadas por todos os módulos (escape de HTML, avisos, chamadas à API, glifos).

  Para quem vem de Python: cada arquivo .js é um módulo; "export" é o que outros podem importar
  ("import { esc } from './util.js'" é o "from util import esc"). "async"/"await" funcionam como
  no asyncio; fetch() é o requests.get/post do navegador.
*/

/** document.getElementById, curto. */
export const $ = (id) => document.getElementById(id);

/** Escapa texto para pôr dentro de HTML (como html.escape do Python). */
export function esc(texto) {
  return String(texto ?? "").replace(/[&<>"']/g, (c) =>
    ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" })[c]);
}

/** Como o time.sleep, mas sem travar a página: "await dormir(500)". */
export const dormir = (ms) => new Promise((ok) => setTimeout(ok, ms));

/** Corta um texto longo com reticências. */
export const cortar = (t, n) => (t.length > n ? t.slice(0, n - 1) + "…" : t);

/** Número com 2 casas e vírgula (0.8796 → "0,88"); "–" quando não há número. */
export function fmt(v) {
  return v == null ? "–" : Number(v).toFixed(2).replace(".", ",");
}

/** Prompt de terminal para estados vazios: "$ comando  # comentário". */
export function prompt(comando, comentario = "") {
  return `<p class="prompt">${esc(comando)}${comentario ? `  <span class="comentario"># ${esc(comentario)}</span>` : ""}</p>`;
}

/*
  Status = glifo + palavra (nunca só cor). Os mesmos rótulos em toda a página.
*/
export const VEREDITO = {
  SAT: "✗ SAT · vaza",
  UNSAT: "✓ UNSAT · descartado",
  UNKNOWN: "● UNKNOWN · incerto",
};

/** Etiqueta do veredito de um fluxo (SAT / UNSAT / UNKNOWN). */
export function tagVeredito(v) {
  return `<span class="status-tag ${esc(v)}">${esc(VEREDITO[v] || v)}</span>`;
}

/** Situação de um app na métrica do DroidBench: classe CSS e glifo. */
export const SITUACAO = {
  "acerto": { classe: "ok", glifo: "✓" },
  "alarme a mais": { classe: "fp", glifo: "●" },
  "vazamento perdido": { classe: "fn", glifo: "✗" },
  "sem gabarito": { classe: "neutro", glifo: "○" },
};

export function tagSituacao(s) {
  const x = SITUACAO[s] || { classe: "neutro", glifo: "○" };
  return `<span class="status-tag ${x.classe}">${x.glifo} ${esc(s)}</span>`;
}

let temporizadorAviso = null;
/** Mostra uma mensagem curta no canto da tela (✓ normal, ✗ erro). */
export function avisar(mensagem, erro = false) {
  const el = $("aviso");
  el.textContent = mensagem;
  el.className = "aviso" + (erro ? " erro" : "");
  el.hidden = false;
  clearTimeout(temporizadorAviso);
  temporizadorAviso = setTimeout(() => { el.hidden = true; }, erro ? 6000 : 2500);
}

/** GET que devolve o JSON; lança Error com a mensagem do servidor ({"erro": ...}) se falhar. */
export async function obterJson(url) {
  const r = await fetch(url, { cache: "no-store" });
  const corpo = await r.json();
  if (!r.ok) throw new Error(corpo.erro || r.statusText);
  return corpo;
}

/** POST com corpo JSON; o servidor exige Content-Type: application/json. */
export async function enviar(rota, corpo) {
  const r = await fetch(rota, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify(corpo),
  });
  const resposta = await r.json().catch(() => ({}));
  if (!r.ok) throw new Error(resposta.erro || r.statusText);
  return resposta;
}

/** Igual a enviar(), mas mostra o erro no aviso em vez de lançar. Devolve true se deu certo. */
export async function enviarComAviso(rota, corpo, sucesso) {
  try {
    await enviar(rota, corpo);
    if (sucesso) avisar(sucesso);
    return true;
  } catch (e) {
    avisar(e.message, true);
    return false;
  }
}
