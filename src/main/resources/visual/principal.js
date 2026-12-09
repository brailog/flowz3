/*
  principal.js: o ponto de entrada da página (o "if __name__ == '__main__'"). Liga as janelas,
  o tema, o endereço (#nome-do-app ou #metrica) e a atualização periódica da lista de apps.

  Módulos:
    util.js     escape de HTML, avisos, chamadas à API, glifos de status
    estado.js   o estado da página
    apps.js     topo: grupos, apps, aparelho
    tela.js     janela do aparelho: vídeo (scrcpy + WebCodecs) ou capturas, e a entrada
    codigo.js   janela de código: realce e marcações
    grafo.js    janela do grafo (SVG)
    fluxos.js   janela dos fluxos (cartões)
    metrica.js  janela da métrica do DroidBench
    janelas.js  tamanho de fonte de cada janela (A− / A+)
*/
import { $, avisar } from "./util.js";
import { estado } from "./estado.js";
import { carregarApps, escolherApp } from "./apps.js";
import { mostrarMetrica } from "./metrica.js";
import { iniciarTela } from "./tela.js";
import { desenharGrafo } from "./grafo.js";
import { prepararEscalas, aoMudarEscala } from "./janelas.js";

/** Alterna entre o tema "terminal" (escuro) e "dia" (claro) e guarda a escolha no navegador. */
function prepararTema() {
  $("trocar-tema").addEventListener("click", () => {
    const novo = document.documentElement.dataset.theme === "dia" ? "terminal" : "dia";
    document.documentElement.dataset.theme = novo;
    localStorage.setItem("flowz3-tema", novo);
    desenharGrafo(); // o grafo mede o texto com a fonte do tema
  });
  $("ampliar-grafo").addEventListener("click", () => document.querySelector(".coluna-flowz3").classList.toggle("grafo-grande"));
}

async function iniciar() {
  prepararTema();
  prepararEscalas();
  aoMudarEscala((nome) => { if (nome === "grafo") desenharGrafo(); }); // o SVG tem tamanho em pixels
  iniciarTela();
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
  // A cada 5 s confere se o aparelho apareceu/sumiu e se há análises novas.
  setInterval(carregarApps, 5000);
}

// Erro de JavaScript não tratado: mostra no aviso (senão a página só "não faz nada").
window.addEventListener("error", (ev) => avisar(`Erro na página: ${ev.message}`, true));
window.addEventListener("unhandledrejection", (ev) => avisar(`Erro na página: ${ev.reason?.message || ev.reason}`, true));

iniciar();
