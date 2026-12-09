#!/usr/bin/env python3
"""Avaliação do flowz3 no DroidBench (F1.9): FlowDroid sozinho contra FlowDroid + Z3.

Roda a ferramenta em cada ``apk/<Categoria>/<Nome>.apk`` do DroidBench e compara com o que o
próprio DroidBench diz que deveria acontecer. São duas comparações:

1. **Por app (contagem)**, a usada na literatura: o Javadoc da activity traz
   ``@number_of_leaks N``. Comparamos N com o número de fluxos de cada ferramenta:
   - FlowDroid: todos os fluxos do JSON (é o que ele alarmaria sozinho);
   - flowz3: só os fluxos SAT ou UNKNOWN (os UNSAT ele descarta).
   Por app: TP = min(achados, N), FP = achados - N (se sobrar), FN = N - achados (se faltar).
   Daí saem precisão, cobertura (recall) e F1.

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

Saída: ``saida/droidbench/`` com um JSON por APK, ``tabela.md`` e ``tabela.csv``.
Código de saída: 0 se nenhum vazamento real foi descartado; 1 caso contrário.

Só usa a biblioteca padrão do Python.
"""

from __future__ import annotations

import argparse
import csv
import json
import re
import subprocess
import sys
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
    """Decide os sinks marcados só com "// sink" quando o @number_of_leaks permite.

    App sem vazamento (N = 0): todos os sinks são "não vaza". App sem nenhum rótulo explícito e
    com exatamente N sinks: todos vazam. Nos outros casos o sink continua incerto.
    """
    incertos = [s for s in caso.sinks if s.rotulo == INCERTO]
    explicitos = [s for s in caso.sinks if s.rotulo != INCERTO]
    if caso.vazamentos == 0:
        novo = NAO_VAZA
    elif not explicitos and len(incertos) == caso.vazamentos:
        novo = VAZA
    else:
        return
    for s in incertos:
        s.rotulo = novo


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


def comparar(caso: Caso, relatorio: dict, linha: Linha, avisos: list[str]) -> None:
    """Soma na linha da categoria o resultado de um app."""
    r = relatorio["resumo"]
    linha.fluxos += r["total"]
    linha.sat += r["sat"]
    linha.unsat += r["unsat"]
    linha.unknown += r["unknown"]
    if caso.vazamentos is None:
        avisos.append(f"{caso.categoria}/{caso.nome}: sem @number_of_leaks (fora da contagem)")
        return
    linha.esperados += caso.vazamentos
    contar_por_app(linha, caso.vazamentos, r["total"], r["sat"] + r["unknown"])
    for rotulo, fluxo in descartes(caso, relatorio):
        onde = f"{caso.categoria}/{caso.nome} linha {fluxo['sink']['linha']}"
        if rotulo == NAO_VAZA:
            linha.descartes_certos += 1
        elif rotulo == VAZA:
            linha.descartes_errados += 1
            avisos.append(f"VAZAMENTO REAL DESCARTADO: {onde} ({fluxo['sink']['stmt'][:90]})")
        else:
            linha.descartes_incertos += 1
            avisos.append(f"descarte sem gabarito por sink: {onde} (rótulo: {rotulo})")


# ---------- tabela ----------

def prf(tp: int, fp: int, fn: int) -> tuple[float, float, float]:
    """Precisão, cobertura e F1 (0 quando não há base para a conta)."""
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
             "UNKNOWN", "FlowDroid P / C / F1", "flowz3 P / C / F1",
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

def avaliar(args: argparse.Namespace) -> tuple[list[Linha], list[str]]:
    """Roda (ou reaproveita) cada APK e monta uma linha por categoria."""
    apks = sorted((args.droidbench / "apk").glob("*/*.apk"))
    if args.categoria:
        apks = [a for a in apks if a.parent.name in args.categoria]
    if not apks:
        sys.exit(f"nenhum APK em {args.droidbench / 'apk'}/<Categoria>/")
    por_categoria: dict[str, Linha] = {}
    avisos: list[str] = []
    for i, apk in enumerate(apks, start=1):
        caso = ler_caso(args.droidbench, apk)
        linha = por_categoria.setdefault(caso.categoria, Linha(caso.categoria))
        linha.apps += 1
        destino = args.saida / f"{caso.categoria}__{caso.nome}.json"
        if args.reaproveitar and destino.exists() and destino.stat().st_mtime > JAR.stat().st_mtime:
            relatorio, tempo_ms, erro = json.loads(destino.read_text(encoding="utf-8")), 0, ""
            tempo_ms = sum(relatorio.get("tempos_ms", {}).values())
        else:
            relatorio, tempo_ms, erro = rodar(apk, args.platforms, destino, args.k, args.limite)
        print(f"[{i}/{len(apks)}] {caso.categoria}/{caso.nome}: "
              + (f"ERRO {erro}" if erro else f"{relatorio['resumo']['total']} fluxo(s)"), flush=True)
        linha.tempo_ms += tempo_ms
        if erro:
            linha.erros += 1
            avisos.append(f"{caso.categoria}/{caso.nome}: erro ({erro})")
            # Sem resultado, os vazamentos esperados contam como não encontrados pelas duas.
            if caso.vazamentos:
                linha.esperados += caso.vazamentos
                contar_por_app(linha, caso.vazamentos, 0, 0)
            continue
        comparar(caso, relatorio, linha, avisos)
    return [por_categoria[c] for c in sorted(por_categoria)], avisos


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
                        help="não roda de novo um APK cujo JSON é mais novo que o JAR")
    parser.add_argument("--k", type=int, default=1, help="desenrolamento de laços (padrão 1)")
    parser.add_argument("--limite", type=int, default=300, help="tempo máximo por APK, em s (padrão 300)")
    args = parser.parse_args()

    garantir_jar()
    args.saida.mkdir(parents=True, exist_ok=True)
    linhas, avisos = avaliar(args)

    no_alcance, geral = Linha("total no alcance"), Linha("total geral")
    for x in linhas:
        geral.somar(x)
        if x.nome not in FORA_DO_ALCANCE:
            no_alcance.somar(x)
    tabela = tabela_markdown(linhas, no_alcance, geral)
    legenda = ("P / C / F1 = precisão / cobertura / F1, contando vazamentos por app (@number_of_leaks). "
               "flowz3 = só fluxos SAT ou UNKNOWN. Descartes = sinks em que todos os fluxos deram UNSAT, "
               "conferidos com o comentário do sink no código.")
    print("\n" + tabela + "\n\n" + legenda + "\n")
    for aviso in avisos:
        print("  " + aviso)
    (args.saida / "tabela.md").write_text(tabela + "\n\n" + legenda + "\n\n"
                                          + "\n".join("- " + a for a in avisos) + "\n", encoding="utf-8")
    gravar_csv(linhas, args.saida / "tabela.csv")
    print(f"\nTabela gravada em {args.saida / 'tabela.md'} e {args.saida / 'tabela.csv'}")
    return 1 if geral.descartes_errados else 0


if __name__ == "__main__":
    sys.exit(main())
