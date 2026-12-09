/*
  janelas.js: o tamanho de fonte de cada janela (A− / A+ na barra de título).
  Cada janela tem data-janela="nome"; a escala vai na variável CSS --escala dela (estilo.css) e fica
  guardada no navegador (localStorage, como um pequeno dict persistente) com a chave flowz3-escala-nome.
*/
const MINIMO = 0.8, MAXIMO = 1.6, PASSO = 0.1;
const ouvintes = [];

/** Avisa quando a escala de uma janela muda (o grafo redesenha, por exemplo). */
export function aoMudarEscala(funcao) {
  ouvintes.push(funcao);
}

/** A escala atual de uma janela (1 = 100%). */
export function escalaDe(nome) {
  const salva = Number(localStorage.getItem("flowz3-escala-" + nome));
  return salva >= MINIMO && salva <= MAXIMO ? salva : 1;
}

function aplicar(janela, escala) {
  const nome = janela.dataset.janela;
  escala = Math.round(Math.min(MAXIMO, Math.max(MINIMO, escala)) * 10) / 10;
  janela.style.setProperty("--escala", escala);
  localStorage.setItem("flowz3-escala-" + nome, escala);
  const valor = janela.querySelector(".valor-escala");
  if (valor) valor.textContent = Math.round(escala * 100) + "%";
  ouvintes.forEach((f) => f(nome, escala));
}

/**
 * Põe os controles A− 100% A+ na barra de título de uma janela (ou de todas, sem argumento).
 * Chamado de novo pela métrica, que redesenha a própria barra.
 */
export function prepararEscalas(raiz = document) {
  const janelas = raiz.matches?.("[data-janela]") ? [raiz] : raiz.querySelectorAll("[data-janela]");
  for (const janela of janelas) {
    const barra = janela.querySelector(":scope > .barra");
    if (!barra || barra.querySelector(".escala")) continue;
    const grupo = document.createElement("span");
    grupo.className = "escala";
    grupo.innerHTML = `<button type="button" data-passo="-1" title="Diminuir a fonte desta janela" aria-label="Diminuir fonte">A−</button>
      <span class="valor-escala" title="Clique para voltar a 100%"></span>
      <button type="button" data-passo="1" title="Aumentar a fonte desta janela" aria-label="Aumentar fonte">A+</button>`;
    barra.appendChild(grupo);
    grupo.querySelectorAll("[data-passo]").forEach((b) => b.addEventListener("click", () =>
      aplicar(janela, escalaDe(janela.dataset.janela) + Number(b.dataset.passo) * PASSO)));
    grupo.querySelector(".valor-escala").addEventListener("click", () => aplicar(janela, 1));
    janela.style.setProperty("--escala", escalaDe(janela.dataset.janela));
    grupo.querySelector(".valor-escala").textContent = Math.round(escalaDe(janela.dataset.janela) * 100) + "%";
  }
}
