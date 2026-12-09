/*
  tela.js: a janela do aparelho. Mostra a tela de dois jeitos:
    - vídeo (V5): /api/video manda o H.264 do scrcpy; o VideoDecoder do navegador (WebCodecs)
      decodifica e desenhamos cada quadro num <canvas>. Fluido (até 60 quadros/s).
    - capturas: /api/tela devolve um PNG por pedido (~7 quadros/s). É a reserva: entra sozinha se
      não houver scrcpy, WebCodecs ou se o vídeo falhar.
  E manda a entrada para o aparelho: clique = toque, arrastar, segurar = toque longo, roda = rolar,
  teclado (com o foco na tela) = texto e teclas. Tudo pelo adb (rotas POST do servidor).
*/
import { $, dormir, avisar, enviarComAviso } from "./util.js";
import { estado } from "./estado.js";
import { atualizarBotoesDoApp } from "./apps.js";

const tela = {
  largura: 1080, altura: 2340,  // pixels do APARELHO (para converter o clique); o vídeo pode vir menor
  numero: 0,                    // último quadro de captura recebido
  urlAtual: null,
  quadrosNoSegundo: 0, fps: 0,
  modo: "conectando",           // "video" | "capturas" | "conectando"
  usarVideo: "VideoDecoder" in window, // WebCodecs existe neste navegador?
  motivoSemVideo: "",
  proximaTentativa: 0,          // em modo capturas, quando tentar o vídeo de novo (0 = nunca)
};

/* ---------------------------------------------------------------- laço principal */

/** Roda para sempre: vídeo enquanto der; capturas quando não der. */
export async function lacoDaTela() {
  if (!tela.usarVideo) tela.motivoSemVideo = "este navegador não tem WebCodecs (VideoDecoder)";
  let falhasSeguidas = 0;
  while (true) {
    if (tela.usarVideo) {
      const r = await sessaoDeVideo();
      if (r.mostrouQuadro) { falhasSeguidas = 0; await dormir(300); continue; } // caiu depois de funcionar: reconecta
      falhasSeguidas++;
      tela.motivoSemVideo = r.motivo;
      if (!r.permanente && falhasSeguidas < 2) { await dormir(500); continue; }
      // Falha que não passa sozinha (sem scrcpy) não tenta mais; as outras, de novo em 15 s.
      tela.usarVideo = false;
      tela.proximaTentativa = r.permanente ? 0 : Date.now() + 15000;
      falhasSeguidas = 0;
    }
    await lacoDeCapturas();
  }
}

/** Capturas PNG até chegar a hora de tentar o vídeo de novo (ou o clique no selo do modo). */
async function lacoDeCapturas() {
  mostrarModo("capturas");
  while (!tela.usarVideo) {
    if (tela.proximaTentativa && Date.now() > tela.proximaTentativa) { tela.usarVideo = true; break; }
    try {
      const r = await fetch(`/api/tela?depois=${tela.numero}`, { cache: "no-store" });
      tela.numero = Number(r.headers.get("X-Quadro")) || tela.numero;
      if (r.ok) {
        mostrarCaptura(await r.blob(), Number(r.headers.get("X-Largura")), Number(r.headers.get("X-Altura")));
      } else {
        const corpo = await r.json().catch(() => ({}));
        mostrarErroDeTela(corpo.erro || r.statusText);
        await dormir(1000);
      }
    } catch (e) {
      mostrarErroDeTela("✗ Sem conexão com o servidor do visualizador (ele foi encerrado?)");
      await dormir(2000);
    }
  }
}

/* ---------------------------------------------------------------- vídeo (WebCodecs) */

/**
 * Uma transmissão de /api/video. O corpo chega em pedaços (stream); cada pacote é
 * [1 byte tipo][4 bytes tamanho][dados] (PacoteDeVideo.java): 1 = sessão (largura, altura do vídeo),
 * 2 = config (SPS/PPS), 3 = quadro-chave, 4 = quadro-delta.
 * Devolve {mostrouQuadro, motivo, permanente} quando a transmissão acaba.
 */
async function sessaoDeVideo() {
  const controle = new AbortController();
  const s = { mostrouQuadro: false, erro: null };
  const canvas = $("tela-video");
  const ctx = canvas.getContext("2d");
  let decodificador = null, config = null, temChave = false, instante = 0;
  // Se o primeiro quadro não aparecer em 5 s, desistimos desta tentativa.
  const vigia = setTimeout(() => { if (!s.mostrouQuadro) controle.abort(); }, 5000);
  try {
    const r = await fetch("/api/video", { signal: controle.signal, cache: "no-store" });
    if (!r.ok) {
      const c = await r.json().catch(() => ({}));
      const motivo = c.erro || r.statusText;
      return { ...s, motivo, permanente: /desligado|não encontrado/.test(motivo) };
    }
    ajustarAparelho(Number(r.headers.get("X-Largura")), Number(r.headers.get("X-Altura")));
    const leitor = r.body.getReader(); // lê o corpo aos pedaços, conforme chega (como iterar um socket)
    let pendente = new Uint8Array(0);
    while (true) {
      const { value, done } = await leitor.read();
      if (done) break;
      pendente = juntar(pendente, value);
      let pos = 0;
      while (pendente.length - pos >= 5) {
        const tipo = pendente[pos];
        const n = new DataView(pendente.buffer, pendente.byteOffset + pos + 1, 4).getUint32(0); // big-endian
        if (pendente.length - pos - 5 < n) break; // pacote ainda incompleto: espera o próximo pedaço
        const dados = pendente.slice(pos + 5, pos + 5 + n);
        pos += 5 + n;
        if (tipo === 1) {
          const dv = new DataView(dados.buffer);
          canvas.width = dv.getUint32(0);
          canvas.height = dv.getUint32(4);
        } else if (tipo === 2) {
          config = dados;
          if (decodificador && decodificador.state !== "closed") decodificador.close();
          decodificador = novoDecodificador(config, canvas, ctx, s, controle);
          temChave = false;
        } else if (decodificador && (tipo === 3 || (tipo === 4 && temChave))) {
          const chave = tipo === 3;
          temChave = temChave || chave;
          instante += 16667; // µs; o valor só precisa crescer
          // No formato Annex-B, o quadro-chave leva SPS/PPS na frente para o decodificador.
          decodificador.decode(new EncodedVideoChunk({ type: chave ? "key" : "delta", timestamp: instante,
            data: chave ? juntar(config, dados) : dados }));
        }
      }
      pendente = pendente.slice(pos);
    }
    return { ...s, motivo: s.erro || "o vídeo terminou" };
  } catch (e) {
    const motivo = s.erro || (controle.signal.aborted && !s.mostrouQuadro ? "o primeiro quadro não chegou em 5 s" : e.message);
    return { ...s, motivo };
  } finally {
    clearTimeout(vigia);
    controle.abort(); // fecha a conexão: o servidor para o scrcpy no aparelho
    if (decodificador && decodificador.state !== "closed") decodificador.close();
  }
}

function novoDecodificador(config, canvas, ctx, s, controle) {
  const decodificador = new VideoDecoder({
    output: (quadro) => {
      ctx.drawImage(quadro, 0, 0, canvas.width, canvas.height);
      quadro.close(); // libera a memória de vídeo já
      if (!s.mostrouQuadro) { s.mostrouQuadro = true; mostrarModo("video"); }
      tela.quadrosNoSegundo++;
    },
    error: (e) => { s.erro = `decodificador: ${e.message}`; controle.abort(); },
  });
  decodificador.configure({ codec: codecDoSps(config), optimizeForLatency: true });
  return decodificador;
}

/**
 * O nome do codec que a WebCodecs pede ("avc1.PPCCNN"), tirado do SPS: os 3 bytes depois do
 * cabeçalho do NAL 7 são o perfil, as restrições e o nível do H.264.
 */
export function codecDoSps(bytes) {
  for (let i = 0; i + 6 < bytes.length; i++) {
    if (bytes[i] === 0 && bytes[i + 1] === 0 && bytes[i + 2] === 1 && (bytes[i + 3] & 0x1f) === 7) {
      const hex = (b) => b.toString(16).padStart(2, "0");
      return `avc1.${hex(bytes[i + 4])}${hex(bytes[i + 5])}${hex(bytes[i + 6])}`;
    }
  }
  return "avc1.42e01f"; // sem SPS: perfil baseline, nível 3.1
}

function juntar(a, b) {
  const c = new Uint8Array(a.length + b.length);
  c.set(a);
  c.set(b, a.length);
  return c;
}

/* ---------------------------------------------------------------- exibição */

function ajustarAparelho(largura, altura) {
  if (largura && altura && (largura !== tela.largura || altura !== tela.altura)) {
    tela.largura = largura;
    tela.altura = altura;
    $("tela-area").style.aspectRatio = `${largura} / ${altura}`;
  }
}

function mostrarCaptura(blob, largura, altura) {
  const img = $("tela-img");
  const url = URL.createObjectURL(blob);
  img.src = url;
  if (tela.urlAtual) URL.revokeObjectURL(tela.urlAtual); // libera a memória do quadro anterior
  tela.urlAtual = url;
  ajustarAparelho(largura, altura);
  $("tela-erro").hidden = true;
  tela.quadrosNoSegundo++;
}

function mostrarErroDeTela(msg) {
  const el = $("tela-erro");
  el.textContent = msg;
  el.hidden = false;
}

/** Troca o elemento visível (canvas ou img) e o selo do modo na barra da janela. */
function mostrarModo(modo) {
  tela.modo = modo;
  $("tela-video").hidden = modo !== "video";
  $("tela-img").hidden = modo !== "capturas";
  if (modo === "video") $("tela-erro").hidden = true;
  const selo = $("modo-tela");
  selo.className = "selo-modo " + modo;
  if (modo === "video") {
    selo.textContent = "▶ vídeo h264";
    selo.title = "Vídeo do scrcpy decodificado no navegador (WebCodecs)";
  } else if (modo === "capturas") {
    selo.textContent = "● capturas";
    selo.title = `Capturas PNG do adb. Sem vídeo: ${tela.motivoSemVideo || "?"}. Clique para tentar o vídeo de novo.`;
  } else {
    selo.textContent = "● conectando";
  }
}

/** Atualiza "N quadros/s · aparelho LxA" uma vez por segundo. */
function medirQuadros() {
  setInterval(() => {
    tela.fps = tela.quadrosNoSegundo;
    tela.quadrosNoSegundo = 0;
    const video = tela.modo === "video" ? ` · vídeo ${$("tela-video").width}×${$("tela-video").height}` : "";
    $("status-tela").textContent = $("tela-erro").hidden ? `${tela.fps} quadros/s · aparelho ${tela.largura}×${tela.altura}${video}` : "";
  }, 1000);
}

/* ---------------------------------------------------------------- entrada */

/** Converte a posição do mouse na página para pixels do aparelho. */
function pontoNoAparelho(ev) {
  const el = tela.modo === "video" ? $("tela-video") : $("tela-img");
  const r = (el.hidden ? $("tela-area") : el).getBoundingClientRect();
  const x = Math.round(((ev.clientX - r.left) / r.width) * tela.largura);
  const y = Math.round(((ev.clientY - r.top) / r.height) * tela.altura);
  return { x: Math.max(0, Math.min(tela.largura - 1, x)), y: Math.max(0, Math.min(tela.altura - 1, y)) };
}

/** Círculo que aparece onde a pessoa tocou (só efeito visual). */
function marcarToque(ev) {
  const area = $("tela-area");
  const r = area.getBoundingClientRect();
  const ponto = document.createElement("div");
  ponto.className = "toque";
  ponto.style.left = `${ev.clientX - r.left}px`;
  ponto.style.top = `${ev.clientY - r.top}px`;
  area.appendChild(ponto);
  setTimeout(() => ponto.remove(), 500);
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

/** Botões da janela do aparelho (teclas do sistema, texto, abrir/instalar) e o selo do modo. */
function prepararControles() {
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
  $("modo-tela").addEventListener("click", () => {
    if (tela.modo === "capturas" && "VideoDecoder" in window) {
      avisar("Tentando o vídeo de novo…");
      tela.usarVideo = true;
    }
  });
}

/** Liga a janela do aparelho: entrada, controles, medidor e o laço da tela. */
export function iniciarTela() {
  prepararEntradaDaTela();
  prepararControles();
  medirQuadros();
  mostrarModo("conectando");
  lacoDaTela();
}
