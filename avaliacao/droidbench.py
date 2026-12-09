#!/usr/bin/env python3
"""Avaliação do flowz3 no DroidBench (F1.9): FlowDroid sozinho contra FlowDroid + Z3.

Roda a ferramenta em cada ``apk/<Categoria>/<Nome>.apk`` do DroidBench e compara com o que o
próprio DroidBench diz que deveria acontecer. São duas comparações:

1. **Por app (contagem)**, a usada na literatura: o Javadoc da activity traz
   ``@number_of_leaks N``. Comparamos N com o número de fluxos de cada ferramenta:
   - FlowDroid: todos os fluxos do JSON (é o que ele alarmaria sozinho);
   - flowz3: só os fluxos SAT ou UNKNOWN (os UNSAT ele descarta).
   Por app: TP = min(achados, N), FP = achados - N (se sobrar), FN = N - achados (se faltar).
   Daí saem precisão, cobertura (recall) e F-measure (a média harmônica das duas, também chamada F1;
   é o nome usado por Pauck et al., FSE 2018, que comparam ferramentas no DroidBench).

2. **Por sink (linha do código)**: os fontes marcam cada sink com um comentário
   (``//sink, leak``, ``//sink, no leak``, ``// unreachable sink``...). Isso permite saber,
   para cada alarme que o flowz3 **descartou** (todos os fluxos daquele sink deram UNSAT), se o
   descarte foi certo (sink sem vazamento) ou errado (vazamento real descartado = violação de
   soundness; a meta é zero).

As categorias que o FlowDroid não cobre sem extensões (comunicação entre componentes, reflexão,
código nativo...) aparecem na tabela, mas ficam fora do total "no alcance", para não distorcer a
média com vazamentos que nenhuma das duas ferramentas tem como ver.

Uso (da raiz do repositório):

    python3 avaliacao/droidbench.py --droidbench ../DroidBench --platforms ~/Android/Sdk/platforms
    python3 avaliacao/droidbench.py ... --reaproveitar          # não roda de novo o que já tem JSON
    python3 avaliacao/droidbench.py ... --categoria Lifecycle   # só uma categoria (pode repetir)

Saída: ``saida/droidbench/`` com um JSON por APK, ``tabela.md``, ``tabela.csv`` e ``metricas.json``
(tudo isso por categoria e por app, lido pelo visualizador: ``./flowz3.sh -v --droidbench PASTA``).
Código de saída: 0 se nenhum vazamento real foi descartado; 1 caso contrário.

Só usa a biblioteca padrão do Python.
"""

from __future__ import annotations

import argparse
import csv
import json
import re
import shutil
import subprocess
import sys
import threading
import time
from dataclasses import dataclass, field
from pathlib import Path

# avaliar.py está na mesma pasta: reaproveitamos como achar o java e gerar o JAR.
from avaliar import JAR, RAIZ, garantir_jar, java

# Categoria → por que o FlowDroid (como o configuramos) não acha esses vazamentos.
FORA_DO_ALCANCE = {
    "InterComponentCommunication": "dado passa entre activities/serviços por Intent (precisa do IccTA)",
    "InterAppCommunication": "dado passa entre apps diferentes",
    "Reflection": "chamadas por reflexão (Class.forName, Method.invoke)",
    "Reflection_ICC": "reflexão + comunicação entre componentes",
    "Native": "source ou sink em código C (JNI)",
    "DynamicLoading": "código carregado em tempo de execução",
    "ImplicitFlows": "fluxo implícito (if sobre o dado); o FlowDroid só segue dados",
}

VAZA = "vaza"            # sink marcado como vazamento
NAO_VAZA = "não vaza"    # sink marcado como sem vazamento (ou inalcançável)
INCERTO = "?"            # comentário só diz "sink"
SEM_MARCA = "sem marca"  # o alarme caiu numa linha sem comentário de sink


@dataclass
class Sink:
    """Um sink marcado no código-fonte do DroidBench."""

    arquivo: str   # caminho relativo à pasta java, ex.: de/ecspride/MainActivity.java
    linha: int
    rotulo: str    # VAZA, NAO_VAZA ou INCERTO
    comentario: str
    codigo: str    # a linha inteira, para casar pelo nome do método chamado


@dataclass
class Caso:
    """Um app do DroidBench: APK, fontes e o que se espera dele."""

    categoria: str
    nome: str
    apk: Path
    vazamentos: int | None = None          # @number_of_leaks (soma, se houver mais de um)
    sinks: list[Sink] = field(default_factory=list)


@dataclass
class Linha:
    """Contadores de uma linha da tabela (uma categoria ou um total)."""

    nome: str
    apps: int = 0
    erros: int = 0
    esperados: int = 0
    fluxos: int = 0
    sat: int = 0
    unsat: int = 0
    unknown: int = 0
    fd_tp: int = 0
    fd_fp: int = 0
    fd_fn: int = 0
    fz_tp: int = 0
    fz_fp: int = 0
    fz_fn: int = 0
    descartes_certos: int = 0
    descartes_errados: int = 0
    descartes_incertos: int = 0
    tempo_ms: int = 0

    def somar(self, outra: Linha) -> None:
        """Acumula os contadores de outra linha (para os totais)."""
        for nome, valor in vars(outra).items():
            if isinstance(valor, int):
                setattr(self, nome, getattr(self, nome) + valor)


# ---------- gabarito: o que o DroidBench diz ----------

def classificar(comentario: str) -> str | None:
    """Rótulo de um comentário de sink, ou None se o comentário não marca um sink.

    >>> classificar("//sink, leak")
    'vaza'
    >>> classificar("//sink, potential leak")
    'vaza'
    >>> classificar("// sink, no leak")
    'não vaza'
    >>> classificar("// unreachable sink")
    'não vaza'
    >>> classificar("// sink")
    '?'
    >>> classificar("// guarda o valor") is None
    True
    """
    texto = comentario.lower()
    if "sink" not in texto:
        return None
    if "no leak" in texto or "no data leak" in texto or "unreachable" in texto:
        return NAO_VAZA
    return VAZA if "leak" in texto else INCERTO


def pastas_java(projeto: Path) -> list[Path]:
    """As pastas ``src/main/java`` do projeto (fora de build/)."""
    return [p for p in projeto.rglob("src/main/java") if p.is_dir() and "build" not in p.parts]


def ler_caso(droidbench: Path, apk: Path) -> Caso:
    """Lê @number_of_leaks e os comentários de sink dos fontes do app."""
    caso = Caso(apk.parent.name, apk.stem, apk)
    projeto = droidbench / "projects" / caso.categoria / caso.nome
    for raiz in pastas_java(projeto):
        for fonte in sorted(raiz.rglob("*.java")):
            texto = fonte.read_text(encoding="utf-8", errors="ignore")
            for n in re.findall(r"@number_of_leaks\s+(\d+)", texto):
                caso.vazamentos = (caso.vazamentos or 0) + int(n)
            for numero, linha in enumerate(texto.splitlines(), start=1):
                if "//" not in linha:
                    continue
                comentario = linha[linha.index("//"):]
                rotulo = classificar(comentario)
                if rotulo:
                    caso.sinks.append(Sink(str(fonte.relative_to(raiz)), numero, rotulo,
                                           comentario.strip(), linha))
    resolver_incertos(caso)
    return caso


def resolver_incertos(caso: Caso) -> None:
    """Decide os rótulos dos sinks com a ajuda do @number_of_leaks.

    App sem vazamento (N = 0): **todos** os sinks são "não vaza", mesmo os comentados como
    ``//sink, leak``. Em apps como Aliasing/FlowSensitivity1 e GeneralJava/Exceptions3, a descrição
    e o código dizem que nada vaza; o comentário marca o sink que uma análise imprecisa acusaria.
    Sem esta regra, um descarte certo do Z3 nesses sinks seria contado como vazamento real descartado.
    App sem nenhum rótulo explícito e com exatamente N sinks: todos vazam. Nos outros casos, o sink
    continua incerto.

    >>> sink = Sink("a/M.java", 9, VAZA, "//sink, leak", 'sms.sendTextMessage(n, null, x, null, null);')
    >>> caso = Caso("C", "A", Path("A.apk"), 0, [sink])
    >>> resolver_incertos(caso); caso.sinks[0].rotulo
    'não vaza'
    """
    if caso.vazamentos == 0:
        for s in caso.sinks:
            s.rotulo = NAO_VAZA
        return
    incertos = [s for s in caso.sinks if s.rotulo == INCERTO]
    explicitos = [s for s in caso.sinks if s.rotulo != INCERTO]
    if not explicitos and len(incertos) == caso.vazamentos:
        for s in incertos:
            s.rotulo = VAZA


# ---------- resultado: o que a ferramenta disse ----------

def arquivo_da_classe(metodo: str) -> str:
    """``<de.ecspride.Main$1: void run()>`` → ``de/ecspride/Main.java``."""
    classe = metodo.strip("<").split(":")[0].split("$")[0]
    return classe.replace(".", "/") + ".java"


def metodo_chamado(stmt: str) -> str:
    """Nome do método chamado num comando Jimple.

    >>> metodo_chamado("virtualinvoke sm.<android.telephony.SmsManager: void sendTextMessage(java.lang.String)>(n)")
    'sendTextMessage'
    """
    achou = re.search(r": [^ ]+ ([\w$<>]+)\(", stmt)
    return achou.group(1) if achou else ""


def rotulo_do_alarme(caso: Caso, metodo: str, linha: int, stmt: str = "") -> str:
    """Rótulo do sink marcado que corresponde a um alarme (sink do JSON).

    1. Sink marcado no arquivo da classe a até 2 linhas (chamadas quebradas em várias linhas).
    2. Senão, sink marcado cuja linha chama o mesmo método (ex.: ``sendTextMessage``), o mais
       próximo. Isso cobre APKs do DroidBench compilados de uma versão do fonte com a numeração
       deslocada (ex.: um cabeçalho de licença acrescentado depois).
    Se a classe estiver num arquivo com outro nome (classe não pública), procura no app todo.
    """
    arquivo = arquivo_da_classe(metodo)
    candidatos = [s for s in caso.sinks if s.arquivo == arquivo] or caso.sinks
    perto = [s for s in candidatos if abs(s.linha - linha) <= 2]
    if not perto:
        nome = metodo_chamado(stmt)
        perto = [s for s in candidatos if nome and nome + "(" in s.codigo]
    if not perto:
        return NAO_VAZA if caso.vazamentos == 0 else SEM_MARCA
    return min(perto, key=lambda s: abs(s.linha - linha)).rotulo


def rodar(apk: Path, plataformas: Path, saida: Path, k: int, limite_s: int) -> tuple[dict | None, int, str]:
    """Roda o JAR num APK, com limite de tempo. Devolve (relatório, tempo em ms, erro)."""
    inicio = time.monotonic()
    comando = [java(), "-jar", str(JAR), "--apk", str(apk), "--platforms", str(plataformas),
               "--k", str(k), "--out", str(saida)]
    try:
        r = subprocess.run(comando, cwd=RAIZ, capture_output=True, text=True, timeout=limite_s)
    except subprocess.TimeoutExpired:
        return None, limite_s * 1000, f"passou de {limite_s} s"
    tempo_ms = int((time.monotonic() - inicio) * 1000)
    if r.returncode != 0 or not saida.exists():
        return None, tempo_ms, (r.stderr.strip().splitlines() or ["erro desconhecido"])[-1]
    return json.loads(saida.read_text(encoding="utf-8")), tempo_ms, ""


# ---------- "carregando..." no terminal ----------

QUADROS_DO_SPINNER = "⠋⠙⠹⠸⠼⠴⠦⠧⠇⠏"


def barra_de_progresso(feitos: int, total: int, largura: int = 20) -> str:
    """Barra de texto com a fração pronta.

    >>> barra_de_progresso(5, 20, largura=10)
    '██▌░░░░░░░  25%'
    >>> barra_de_progresso(20, 20, largura=4)
    '████ 100%'
    """
    fracao = feitos / total if total else 1.0
    oitavos = int(fracao * largura * 2)  # meio bloco de precisão: "▌"
    cheios, meio = divmod(oitavos, 2)
    barra = "█" * cheios + ("▌" if meio else "")
    return barra.ljust(largura, "░") + f" {fracao * 100:3.0f}%"


class Carregando:
    """Animação "carregando..." na linha atual do terminal enquanto um APK roda.

    Uma thread redesenha a linha 10 vezes por segundo (``\r`` volta ao começo da linha sem pular,
    ``\033[K`` apaga o resto). Em Python, ``with Carregando(...):`` liga a animação e a desliga no
    fim, mesmo com erro ou Ctrl+C. Fora de um terminal (log, pipe) não desenha nada.
    """

    def __init__(self, feitos: int, total: int, nome: str, inicio_geral: float):
        self.feitos, self.total, self.nome, self.inicio_geral = feitos, total, nome, inicio_geral
        self.ativo = sys.stdout.isatty()
        self.parar = threading.Event()
        self.thread = threading.Thread(target=self._animar, daemon=True)

    def __enter__(self) -> "Carregando":
        if self.ativo:
            self.thread.start()
        return self

    def __exit__(self, *erro) -> None:
        if self.ativo:
            self.parar.set()
            self.thread.join()
            sys.stdout.write("\r\033[K")  # apaga a linha animada; quem chamou escreve a definitiva
            sys.stdout.flush()

    def _animar(self) -> None:
        inicio = time.monotonic()
        quadro = 0
        while not self.parar.is_set():
            agora = time.monotonic()
            texto = (f"{barra_de_progresso(self.feitos, self.total)} {QUADROS_DO_SPINNER[quadro % len(QUADROS_DO_SPINNER)]} "
                     f"[{self.feitos + 1}/{self.total}] {self.nome} · {agora - inicio:5.1f} s "
                     f"(total {formatar_duracao(agora - self.inicio_geral)})")
            largura = shutil.get_terminal_size().columns - 1  # sem quebrar a linha, senão o \r não volta
            sys.stdout.write("\r\033[K" + texto[:largura])
            sys.stdout.flush()
            quadro += 1
            self.parar.wait(0.1)


def formatar_duracao(segundos: float) -> str:
    """``75`` → ``'1:15'``; ``3725`` → ``'1:02:05'``.

    >>> formatar_duracao(75), formatar_duracao(3725)
    ('1:15', '1:02:05')
    """
    minutos, seg = divmod(int(segundos), 60)
    horas, minutos = divmod(minutos, 60)
    return f"{horas}:{minutos:02d}:{seg:02d}" if horas else f"{minutos}:{seg:02d}"


def colorir(texto: str, cor: str) -> str:
    """Cor ANSI (verde/vermelho/cinza) só se a saída for um terminal."""
    codigos = {"verde": "32", "vermelho": "31", "cinza": "90"}
    return f"\033[{codigos[cor]}m{texto}\033[0m" if sys.stdout.isatty() else texto


# ---------- comparação ----------

def contar_por_app(linha: Linha, esperados: int, fluxos: int, mantidos: int) -> None:
    """Métrica por contagem (comparação 1 da docstring do módulo)."""
    for prefixo, achados in (("fd", fluxos), ("fz", mantidos)):
        setattr(linha, prefixo + "_tp", getattr(linha, prefixo + "_tp") + min(achados, esperados))
        setattr(linha, prefixo + "_fp", getattr(linha, prefixo + "_fp") + max(0, achados - esperados))
        setattr(linha, prefixo + "_fn", getattr(linha, prefixo + "_fn") + max(0, esperados - achados))


def descartes(caso: Caso, relatorio: dict) -> list[tuple[str, dict]]:
    """Sinks que o FlowDroid alarmou e o flowz3 descartou (todos os fluxos UNSAT), com o rótulo."""
    por_sink: dict[tuple[str, int], list[dict]] = {}
    for f in relatorio["fluxos"]:
        por_sink.setdefault((f["sink"]["metodo"], f["sink"]["linha"]), []).append(f)
    resultado = []
    for (metodo, linha), fluxos in por_sink.items():
        if all(f["veredito"] == "UNSAT" for f in fluxos):
            resultado.append((rotulo_do_alarme(caso, metodo, linha, fluxos[0]["sink"]["stmt"]), fluxos[0]))
    return resultado


def situacao(achados: int, esperados: int | None) -> str:
    """Resultado de um app na contagem (comparação 1).

    >>> situacao(1, 1), situacao(2, 1), situacao(0, 1), situacao(1, None)
    ('acerto', 'alarme a mais', 'vazamento perdido', 'sem gabarito')
    """
    if esperados is None:
        return "sem gabarito"
    if achados == esperados:
        return "acerto"
    return "alarme a mais" if achados > esperados else "vazamento perdido"


def comparar(caso: Caso, relatorio: dict, linha: Linha, avisos: list[str]) -> list[dict]:
    """Soma na linha da categoria o resultado de um app; devolve os descartes do app."""
    r = relatorio["resumo"]
    linha.fluxos += r["total"]
    linha.sat += r["sat"]
    linha.unsat += r["unsat"]
    linha.unknown += r["unknown"]
    if caso.vazamentos is None:
        avisos.append(f"{caso.categoria}/{caso.nome}: sem @number_of_leaks (fora da contagem)")
        return []
    linha.esperados += caso.vazamentos
    contar_por_app(linha, caso.vazamentos, r["total"], r["sat"] + r["unknown"])
    lista = []
    for rotulo, fluxo in descartes(caso, relatorio):
        lista.append({"fluxo": fluxo["id"], "linha": fluxo["sink"]["linha"], "rotulo": rotulo})
        onde = f"{caso.categoria}/{caso.nome} linha {fluxo['sink']['linha']}"
        if rotulo == NAO_VAZA:
            linha.descartes_certos += 1
        elif rotulo == VAZA:
            linha.descartes_errados += 1
            avisos.append(f"VAZAMENTO REAL DESCARTADO: {onde} ({fluxo['sink']['stmt'][:90]})")
        else:
            linha.descartes_incertos += 1
            avisos.append(f"descarte sem gabarito por sink: {onde} (rótulo: {rotulo})")
    return lista


def resumo_do_app(caso: Caso, relatorio: dict | None, erro: str, tempo_ms: int, descartes_do_app: list[dict]) -> dict:
    """O que a página mostra de um app: gabarito, contagens e situação das duas ferramentas."""
    r = relatorio["resumo"] if relatorio else {"total": 0, "sat": 0, "unsat": 0, "unknown": 0}
    return {
        "categoria": caso.categoria,
        "nome": caso.nome,
        "fora_do_alcance": caso.categoria in FORA_DO_ALCANCE,
        "esperados": caso.vazamentos,
        "fluxos": r["total"], "sat": r["sat"], "unsat": r["unsat"], "unknown": r["unknown"],
        "flowdroid": situacao(r["total"], caso.vazamentos),
        "flowz3": situacao(r["sat"] + r["unknown"], caso.vazamentos),
        "descartes": descartes_do_app,
        "sinks": [{"arquivo": s.arquivo, "linha": s.linha, "rotulo": s.rotulo, "comentario": s.comentario}
                  for s in caso.sinks],
        "erro": erro,
        "tempo_ms": tempo_ms,
    }


# ---------- tabela ----------

def prf(tp: int, fp: int, fn: int) -> tuple[float, float, float]:
    """Precisão, cobertura e F-measure (0 quando não há base para a conta)."""
    p = tp / (tp + fp) if tp + fp else 0.0
    c = tp / (tp + fn) if tp + fn else 0.0
    return p, c, (2 * p * c / (p + c) if p + c else 0.0)


def celulas(x: Linha) -> list[str]:
    """Valores de uma linha da tabela, já formatados."""
    fd = "%.2f / %.2f / %.2f" % prf(x.fd_tp, x.fd_fp, x.fd_fn)
    fz = "%.2f / %.2f / %.2f" % prf(x.fz_tp, x.fz_fp, x.fz_fn)
    descartes_txt = f"{x.descartes_certos} / {x.descartes_errados} / {x.descartes_incertos}"
    return [x.nome, str(x.apps), str(x.erros), str(x.esperados), str(x.fluxos), str(x.sat),
            str(x.unsat), str(x.unknown), fd, fz, descartes_txt, str(x.tempo_ms // 1000)]


CABECALHO = ["categoria", "apps", "erros", "vazamentos esperados", "fluxos FlowDroid", "SAT", "UNSAT",
             "UNKNOWN", "FlowDroid P / C / F", "flowz3 P / C / F",
             "descartes certos / errados / sem gabarito", "tempo (s)"]


def tabela_markdown(linhas: list[Linha], no_alcance: Linha, geral: Linha) -> str:
    """Tabela por categoria, com as categorias fora do alcance marcadas e dois totais."""
    saida = ["| " + " | ".join(CABECALHO) + " |", "|" + "---|" * len(CABECALHO)]
    for x in linhas:
        c = celulas(x)
        if x.nome in FORA_DO_ALCANCE:
            c[0] = f"{x.nome} (fora do alcance)"
        saida.append("| " + " | ".join(c) + " |")
    for total in (no_alcance, geral):
        saida.append("| " + " | ".join(f"**{v}**" for v in celulas(total)) + " |")
    return "\n".join(saida)


def gravar_csv(linhas: list[Linha], arquivo: Path) -> None:
    """Mesmos números em CSV, com uma coluna por contador (para planilhas)."""
    with arquivo.open("w", newline="", encoding="utf-8") as f:
        w = csv.writer(f)
        campos = list(vars(linhas[0]).keys())
        w.writerow(campos + ["fora_do_alcance"])
        for x in linhas:
            w.writerow([getattr(x, c) for c in campos] + [x.nome in FORA_DO_ALCANCE])


# ---------- programa ----------

def avaliar(args: argparse.Namespace) -> tuple[list[Linha], list[str], dict[str, dict]]:
    """Roda (ou reaproveita) cada APK e monta uma linha por categoria e um resumo por app."""
    apks = sorted((args.droidbench / "apk").glob("*/*.apk"))
    if args.categoria:
        apks = [a for a in apks if a.parent.name in args.categoria]
    if not apks:
        sys.exit(f"nenhum APK em {args.droidbench / 'apk'}/<Categoria>/")
    por_categoria: dict[str, Linha] = {}
    por_app: dict[str, dict] = {}
    avisos: list[str] = []
    inicio_geral = time.monotonic()
    for i, apk in enumerate(apks, start=1):
        caso = ler_caso(args.droidbench, apk)
        linha = por_categoria.setdefault(caso.categoria, Linha(caso.categoria))
        linha.apps += 1
        destino = args.saida / f"{caso.categoria}__{caso.nome}.json"
        nome = f"{caso.categoria}/{caso.nome}"
        if args.reaproveitar and destino.exists() and destino.stat().st_mtime > JAR.stat().st_mtime:
            relatorio, erro = json.loads(destino.read_text(encoding="utf-8")), ""
            tempo_ms = relatorio.get("tempos_ms", {}).get("total", 0)
            nota = colorir("reaproveitado", "cinza")
        else:
            # No terminal, a linha anima (barra, spinner e tempo) enquanto o APK roda; num log,
            # o nome sai antes, para um app lento (ex.: minutos) não parecer travado.
            if not sys.stdout.isatty():
                print(f"[{i}/{len(apks)}] {nome}: ", end="", flush=True)
            with Carregando(i - 1, len(apks), nome, inicio_geral):
                relatorio, tempo_ms, erro = rodar(apk, args.platforms, destino, args.k, args.limite)
            nota = f"{tempo_ms / 1000:.1f} s"
        if sys.stdout.isatty():
            print(f"{colorir('✗', 'vermelho') if erro else colorir('✓', 'verde')} [{i}/{len(apks)}] {nome}: ", end="")
        print(colorir(f"ERRO {erro}", "vermelho") if erro else f"{relatorio['resumo']['total']} fluxo(s) ({nota})",
              flush=True)
        linha.tempo_ms += tempo_ms
        if erro:
            linha.erros += 1
            avisos.append(f"{caso.categoria}/{caso.nome}: erro ({erro})")
            # Sem resultado, os vazamentos esperados contam como não encontrados pelas duas.
            if caso.vazamentos:
                linha.esperados += caso.vazamentos
                contar_por_app(linha, caso.vazamentos, 0, 0)
            por_app[f"{caso.categoria}/{caso.nome}"] = resumo_do_app(caso, None, erro, tempo_ms, [])
            continue
        descartes_do_app = comparar(caso, relatorio, linha, avisos)
        por_app[f"{caso.categoria}/{caso.nome}"] = resumo_do_app(caso, relatorio, "", tempo_ms, descartes_do_app)
    return [por_categoria[c] for c in sorted(por_categoria)], avisos, por_app


def medidas(tp: int, fp: int, fn: int) -> dict:
    """Precisão, cobertura e F-measure (campo f1); ``None`` quando a conta é 0/0 (ex.: categoria sem vazamento esperado).

    >>> medidas(3, 1, 0)
    {'precisao': 0.75, 'cobertura': 1.0, 'f1': 0.8571}
    >>> medidas(0, 0, 0)
    {'precisao': None, 'cobertura': None, 'f1': None}
    >>> medidas(0, 4, 0)["precisao"], medidas(0, 4, 0)["cobertura"]
    (0.0, None)
    """
    p, c, f1 = prf(tp, fp, fn)
    return {"precisao": round(p, 4) if tp + fp else None,
            "cobertura": round(c, 4) if tp + fn else None,
            "f1": round(f1, 4) if tp + fp and tp + fn else None}


def linha_para_json(x: Linha) -> dict:
    """Uma linha da tabela com precisão, cobertura e F-measure já calculados (``None`` = indefinido, 0/0)."""
    d = dict(vars(x))
    for prefixo in ("fd", "fz"):
        d[prefixo] = medidas(d[prefixo + "_tp"], d[prefixo + "_fp"], d[prefixo + "_fn"])
    d["fora_do_alcance"] = x.nome in FORA_DO_ALCANCE
    d["motivo_fora"] = FORA_DO_ALCANCE.get(x.nome, "")
    return d


def gravar_metricas(arquivo: Path, linhas: list[Linha], no_alcance: Linha, geral: Linha,
                    por_app: dict[str, dict], avisos: list[str], legenda: str) -> None:
    """``metricas.json``: a mesma tabela, mais o resultado de cada app (para o visualizador)."""
    dados = {
        "gerado_em": time.strftime("%Y-%m-%d %H:%M:%S"),
        "legenda": legenda,
        "categorias": [linha_para_json(x) for x in linhas],
        "totais": {"no_alcance": linha_para_json(no_alcance), "geral": linha_para_json(geral)},
        "apps": por_app,
        "avisos": avisos,
    }
    arquivo.write_text(json.dumps(dados, ensure_ascii=False, indent=1), encoding="utf-8")


def limpar(saida: Path) -> int:
    """Apaga os resultados de uma rodada anterior (JSONs por APK, tabelas e métrica); devolve quantos.

    Só apaga o que este script gera: ``Categoria__App.json``, ``tabela.md``, ``tabela.csv`` e
    ``metricas.json``. Qualquer outro arquivo da pasta fica.
    """
    alvos = [*saida.glob("*__*.json"), *(saida / n for n in ("tabela.md", "tabela.csv", "metricas.json"))]
    apagados = 0
    for arquivo in alvos:
        if arquivo.is_file():
            arquivo.unlink()
            apagados += 1
    return apagados


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__.split("\n\n")[0])
    parser.add_argument("--droidbench", type=Path, required=True,
                        help="pasta do DroidBench (com apk/ e projects/)")
    parser.add_argument("--platforms", type=Path, required=True,
                        help="pasta com android-NN/android.jar (ex.: ~/Android/Sdk/platforms)")
    parser.add_argument("--saida", type=Path, default=RAIZ / "saida" / "droidbench",
                        help="pasta para os JSONs e a tabela (padrão: saida/droidbench)")
    parser.add_argument("--categoria", action="append", help="só esta categoria (pode repetir)")
    parser.add_argument("--reaproveitar", action="store_true",
                        help="não roda de novo um APK cujo JSON é mais novo que o JAR (continua uma rodada interrompida)")
    parser.add_argument("--limpar", action="store_true",
                        help="apaga os resultados anteriores da pasta de saída antes de rodar (começa do zero)")
    parser.add_argument("--k", type=int, default=1, help="desenrolamento de laços (padrão 1)")
    parser.add_argument("--limite", type=int, default=300, help="tempo máximo por APK, em s (padrão 300)")
    args = parser.parse_args()

    garantir_jar()
    args.saida.mkdir(parents=True, exist_ok=True)
    if args.limpar:
        print(f"Do zero: {limpar(args.saida)} arquivo(s) antigos apagados de {args.saida}")
    try:
        linhas, avisos, por_app = avaliar(args)
    except KeyboardInterrupt:
        # O subprocess.run já matou o java do APK em andamento; os JSONs prontos ficam na pasta.
        print(f"\n\nInterrompido. Os APKs já analisados estão em {args.saida}; rode de novo para continuar "
              "de onde parou (os prontos são reaproveitados) ou com --limpar para começar do zero.")
        return 130

    no_alcance, geral = Linha("total no alcance"), Linha("total geral")
    for x in linhas:
        geral.somar(x)
        if x.nome not in FORA_DO_ALCANCE:
            no_alcance.somar(x)
    tabela = tabela_markdown(linhas, no_alcance, geral)
    legenda = ("P / C / F = precisão / cobertura / F-measure, contando vazamentos por app (@number_of_leaks). "
               "flowz3 = só fluxos SAT ou UNKNOWN. Descartes = sinks em que todos os fluxos deram UNSAT, "
               "conferidos com o comentário do sink no código.")
    print("\n" + tabela + "\n\n" + legenda + "\n")
    for aviso in avisos:
        print("  " + aviso)
    (args.saida / "tabela.md").write_text(tabela + "\n\n" + legenda + "\n\n"
                                          + "\n".join("- " + a for a in avisos) + "\n", encoding="utf-8")
    gravar_csv(linhas, args.saida / "tabela.csv")
    gravar_metricas(args.saida / "metricas.json", linhas, no_alcance, geral, por_app, avisos, legenda)
    print(f"\nTabela gravada em {args.saida / 'tabela.md'}, {args.saida / 'tabela.csv'} e {args.saida / 'metricas.json'}")
    return 1 if geral.descartes_errados else 0


if __name__ == "__main__":
    sys.exit(main())
