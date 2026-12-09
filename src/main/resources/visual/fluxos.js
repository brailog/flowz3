/*
  fluxos.js: a janela "Fluxos". Um cartão por fluxo source → sink; o selecionado mostra as condições
  (em Java e em Jimple/SMT), as variáveis do Z3, o modelo, a próxima ação no aparelho e os avisos.
  No DroidBench, um cartão a mais com o gabarito do app.
*/
import { $, esc, prompt, tagVeredito, tagSituacao, enviarComAviso } from "./util.js";
import { estado, fluxoSelecionado } from "./estado.js";
import { desenharCodigo } from "./codigo.js";
import { desenharGrafo } from "./grafo.js";
import { mostrarMetrica } from "./metrica.js";

/** Seleciona um fluxo: abre o arquivo dele (se for outro) e redesenha código, grafo e cartões. */
export function selecionarFluxo(id) {
  estado.fluxo = id;
  const f = fluxoSelecionado();
  if (f && f.source.classe !== estado.arquivo && f.sink.classe !== estado.arquivo) {
    const alvo = estado.painel.arquivos.find((a) => a.classe === f.sink.classe || a.classe === f.source.classe);
    if (alvo) estado.arquivo = alvo.classe;
  }
  desenharCodigo(true);
  desenharAnalise();
}

export function desenharAnalise() {
  const p = estado.painel;
  const el = $("analise");
  if (!p) return;
  desenharGrafo();
  const gabarito = cartaoGabarito(p);
  if (!p.analise) {
    const comando = p.grupo === "droidbench" ? "./flowz3.sh -b ../DroidBench" : `./flowz3.sh ${p.nome}`;
    el.innerHTML = gabarito + `<div class="cartao"><p>○ Este APK ainda não foi analisado.</p>
      ${prompt(comando, "e escolha o app de novo")}</div>`;
    return;
  }
  const a = p.analise;
  const r = a.resumo || {};
  const cfg = a.configuracao || {};
  const ferr = a.ferramentas || {};
  const resumo = `<div class="cartao resumo-analise">
      <div><b>${esc(a.apk)}</b> · ${r.total ?? 0} fluxo(s): <span class="t-sat">✗ ${r.sat ?? 0} SAT</span> ·
        <span class="t-unsat">✓ ${r.unsat ?? 0} UNSAT</span> · <span class="t-unknown">● ${r.unknown ?? 0} UNKNOWN</span></div>
      <div>k = ${esc(cfg.k)} · timeout do Z3 = ${esc(cfg.timeout_ms)} ms · total ${esc(a.tempos_ms?.total)} ms</div>
      <div>flowz3 ${esc(ferr.flowz3)} · FlowDroid ${esc(ferr.flowdroid)} · Z3 ${esc(ferr.z3)}</div>
    </div>`;
  const fluxos = p.fluxos.length
    ? p.fluxos.map(htmlDoFluxo).join("")
    : `<div class="cartao"><p>○ O FlowDroid não encontrou nenhum fluxo source → sink neste app.</p></div>`;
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
  if (!g) return `<div class="cartao gabarito-db"><p class="vazio">○ Sem gabarito para este app.</p>${prompt("./flowz3.sh -b ../DroidBench")}</div>`;
  const conta = (r) => g.sinks.filter((s) => s.rotulo === r).length;
  const mantidos = g.sat + g.unknown;
  return `<div class="cartao gabarito-db"><h3>Gabarito do DroidBench <button class="botao fantasma mini" id="voltar-metrica">▤ métrica</button></h3>
    <div>Vazamentos esperados (<code>@number_of_leaks</code>): <b class="mono">${g.esperados ?? "?"}</b> ·
      sinks marcados no código: ${conta("vaza")} vaza, ${conta("não vaza")} não vaza${conta("?") ? `, ${conta("?")} sem rótulo` : ""}</div>
    <div>FlowDroid sozinho (${g.fluxos} alarme${g.fluxos === 1 ? "" : "s"}) ${tagSituacao(g.flowdroid)}
      · flowz3 (${mantidos} mantido${mantidos === 1 ? "" : "s"}) ${tagSituacao(g.flowz3)}</div>
    ${g.sinks.some((s) => s.rotulo === "não vaza" && /\bleak\b/i.test(s.comentario) && !/no leak/i.test(s.comentario))
      ? `<div class="aviso-gabarito" title="A métrica por app usa o @number_of_leaks.">
      ● Há sink comentado como <i>leak</i>, mas a descrição e o código deste app dizem que nada vaza
      (<code>@number_of_leaks 0</code>). O comentário marca o sink que uma análise imprecisa acusaria; aqui ele conta como "não vaza".</div>` : ""}
    ${g.descartes.length ? `<div>Descartados pelo Z3: ${g.descartes.map((d) => `sink da linha ${d.linha} (gabarito: <b>${esc(d.rotulo)}</b>)`).join("; ")}</div>` : ""}
  </div>`;
}

function htmlDoFluxo(f) {
  const sel = f.id === estado.fluxo;
  const cabecalho = `<h3>${tagVeredito(f.veredito)} Fluxo ${f.id} <span class="cru mono">linha ${f.source.linha} → ${f.sink.linha}</span></h3>
      <div class="cru mono">${esc(nomeCurto(f.source.stmt))} → ${esc(nomeCurto(f.sink.stmt))}</div>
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
        ${c.motivo ? `<div class="alerta">● ${esc(c.motivo)}</div>` : ""}</td>
      <td class="s"><span class="sit ${esc(c.situacao)}">${esc(c.situacao)}</span></td></tr>`).join("");
  return `<div class="secao"><h4>Condições do caminho (todas precisam valer: ∧)</h4><table class="conds">${linhas}</table></div>`;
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
      ${m.map(([k, v]) => `<span class="k mono">${esc(k)}</span><span class="mono valor">= ${esc(v)}</span>`).join("")}</div></div>`;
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
        ? `<button class="botao primario mini" data-digitar="${esc(a.valor)}" title="Toque antes no campo ${esc(a.campo)} na tela do aparelho">Digitar ${esc(a.valor)}</button>`
        : "";
      return `<div class="acao">→ ${esc(a.texto)} ${botao}</div>`;
    }).join("") + `<div class="acao">→ Toque no botão que dispara a ação (ex.: Enviar)</div>`;
  }
  return `<div class="secao"><h4>Próxima ação no aparelho</h4>${corpo}</div>`;
}

function secaoCaminho(f) {
  const passos = (f.caminho || []).map((s) => `<li>${esc(s)}</li>`).join("");
  return `<div class="secao"><details><summary>▸ Caminho do dado no Jimple (FlowDroid), ${(f.caminho || []).length} passo(s)
      · caminhos de dados ${f.caminhos_de_dados}, analisados ${f.caminhos_analisados}</summary>
      <ol class="passos">${passos}</ol></details></div>`;
}

function secaoAvisos(f) {
  const avisos = [];
  if (!f.analise_completa) avisos.push("Alguns caminhos foram cortados pelo limite k de laços: o veredito não pode ser UNSAT.");
  for (const l of f.lacunas || []) avisos.push("Lacuna: " + l);
  for (const c of f.condicoes_nao_traduzidas || []) avisos.push(`Condição não traduzida na linha ${c.linha} (vira variável livre): ${c.jimple}`);
  return avisos.length ? `<div class="secao">${avisos.map((a) => `<div class="alerta">● ${esc(a)}</div>`).join("")}</div>` : "";
}
