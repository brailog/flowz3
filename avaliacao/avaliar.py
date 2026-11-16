#!/usr/bin/env python3
"""Avaliação do flowz3 nos apps de teste (F1.8).

Compila os apps de ``apps-teste/``, roda a ferramenta em cada ``apks/*.apk`` e compara o
resultado com o ``gabarito.json`` de cada app. No fim imprime (e grava) uma tabela com:

    app | fluxos | SAT | UNSAT | UNKNOWN | acertos | alarmes reais descartados | faltando | sobrando | tempo

"Alarme real descartado" é o erro mais grave: a ferramenta disse UNSAT (caminho impossível)
para um fluxo que o gabarito diz ser possível. A meta é 0.

Uso (da raiz do repositório):

    python3 avaliacao/avaliar.py --platforms ~/Android/Sdk/platforms
    python3 avaliacao/avaliar.py --platforms ... --sem-compilar   # usa os APKs que já estão em apks/

Código de saída: 0 se tudo bate com os gabaritos; 1 se algum alarme real foi descartado;
2 se houve outra divergência (veredito errado, fluxo faltando ou sobrando).

Só usa a biblioteca padrão do Python.
"""

from __future__ import annotations

import argparse
import csv
import json
import os
import shutil
import subprocess
import sys
import time
from dataclasses import dataclass, field
from pathlib import Path

RAIZ = Path(__file__).resolve().parent.parent
APPS_TESTE = RAIZ / "apps-teste"
APKS = RAIZ / "apks"
JAR = RAIZ / "target" / "flowz3.jar"


@dataclass
class LinhaDaTabela:
    """Resultado da avaliação de um APK (uma linha da tabela)."""

    app: str
    fluxos: int = 0
    sat: int = 0
    unsat: int = 0
    unknown: int = 0
    acertos: int = 0
    esperados: int = 0
    reais_descartados: int = 0
    faltando: int = 0
    sobrando: int = 0
    tempo_ms: int = 0
    tem_gabarito: bool = True
    erro: str = ""
    divergencias: list[str] = field(default_factory=list)


def executar(comando: list[str], pasta: Path) -> subprocess.CompletedProcess:
    """Roda um comando e devolve o resultado (sem levantar exceção se falhar)."""
    return subprocess.run(comando, cwd=pasta, capture_output=True, text=True)


def compilar_apps() -> None:
    """``./gradlew assembleDebug`` e ``./copiar-apks.sh`` em apps-teste/."""
    print("Compilando os apps de teste (gradlew assembleDebug)...")
    r = executar(["./gradlew", "-q", "assembleDebug"], APPS_TESTE)
    if r.returncode != 0:
        sys.exit("Falha ao compilar os apps de teste:\n" + r.stdout + r.stderr)
    r = executar(["./copiar-apks.sh"], APPS_TESTE)
    if r.returncode != 0:
        sys.exit("Falha ao copiar os APKs:\n" + r.stdout + r.stderr)
    print(r.stdout.strip().splitlines()[-1])


def garantir_jar() -> None:
    """Gera target/flowz3.jar se ele não existir."""
    if JAR.exists():
        return
    print("target/flowz3.jar não existe; rodando mvn -q package -DskipTests...")
    r = executar(["mvn", "-q", "package", "-DskipTests"], RAIZ)
    if r.returncode != 0 or not JAR.exists():
        sys.exit("Falha ao gerar o JAR:\n" + r.stdout + r.stderr)


def java() -> str:
    """O executável java: $JAVA_HOME/bin/java ou o do PATH."""
    home = os.environ.get("JAVA_HOME")
    if home and (Path(home) / "bin" / "java").exists():
        return str(Path(home) / "bin" / "java")
    encontrado = shutil.which("java")
    if not encontrado:
        sys.exit("java não encontrado: instale o JDK 17 ou defina JAVA_HOME")
    return encontrado


def ler_gabarito(app: str) -> dict | None:
    """O gabarito.json do app, ou None (ex.: um APK do DroidBench sem gabarito)."""
    arquivo = APPS_TESTE / app / "gabarito.json"
    return json.loads(arquivo.read_text(encoding="utf-8")) if arquivo.exists() else None


def rodar_ferramenta(apk: Path, plataformas: Path, k: int, saida: Path) -> tuple[dict | None, int, str]:
    """Roda o JAR num APK. Devolve (relatório, tempo em ms, mensagem de erro)."""
    inicio = time.monotonic()
    r = executar([java(), "-jar", str(JAR), "--apk", str(apk), "--platforms", str(plataformas),
                  "--k", str(k), "--out", str(saida)], RAIZ)
    tempo_ms = int((time.monotonic() - inicio) * 1000)
    if r.returncode != 0 or not saida.exists():
        return None, tempo_ms, (r.stderr.strip().splitlines() or ["erro desconhecido"])[-1]
    return json.loads(saida.read_text(encoding="utf-8")), tempo_ms, ""


def aceitos(fluxo_esperado: dict) -> list[str]:
    """Vereditos aceitos para um fluxo do gabarito."""
    if "vereditos_aceitos" in fluxo_esperado:
        return fluxo_esperado["vereditos_aceitos"]
    return [fluxo_esperado["veredito"]]


def comparar(linha: LinhaDaTabela, relatorio: dict, gabarito: dict | None) -> None:
    """Preenche contagens, acertos e divergências comparando relatório e gabarito."""
    obtidos = {f["sink"]["linha"]: f for f in relatorio["fluxos"]}
    linha.fluxos = len(obtidos)
    for f in obtidos.values():
        if f["veredito"] == "SAT":
            linha.sat += 1
        elif f["veredito"] == "UNSAT":
            linha.unsat += 1
        else:
            linha.unknown += 1
    if gabarito is None:
        linha.tem_gabarito = False
        return

    esperados = {f["linha_sink"]: f for f in gabarito["fluxos"]}
    linha.esperados = len(esperados)
    for linha_sink, esperado in esperados.items():
        nome = esperado.get("nome", str(linha_sink))
        obtido = obtidos.get(linha_sink)
        if obtido is None:
            linha.faltando += 1
            linha.divergencias.append(f"fluxo {nome} (linha {linha_sink}) não encontrado")
            continue
        if obtido["veredito"] in aceitos(esperado):
            linha.acertos += 1
        else:
            linha.divergencias.append(f"fluxo {nome}: esperado {aceitos(esperado)}, obtido {obtido['veredito']}"
                                      f" ({obtido['motivo']})")
        if obtido["veredito"] == "UNSAT" and "UNSAT" not in aceitos(esperado):
            linha.reais_descartados += 1
    for linha_sink in obtidos.keys() - esperados.keys():
        linha.sobrando += 1
        linha.divergencias.append(f"fluxo na linha {linha_sink} não está no gabarito")


def avaliar(plataformas: Path, pasta_saida: Path) -> list[LinhaDaTabela]:
    """Roda a ferramenta em todo apks/*.apk e compara com os gabaritos."""
    linhas = []
    for apk in sorted(APKS.glob("*.apk")):
        app = apk.stem
        gabarito = ler_gabarito(app)
        k = gabarito.get("k", 1) if gabarito else 1
        linha = LinhaDaTabela(app)
        relatorio, linha.tempo_ms, linha.erro = rodar_ferramenta(apk, plataformas, k, pasta_saida / f"{app}.json")
        if relatorio is not None:
            comparar(linha, relatorio, gabarito)
        print(f"  {app}: {'ERRO ' + linha.erro if linha.erro else 'ok'}")
        linhas.append(linha)
    return linhas


def tabela_markdown(linhas: list[LinhaDaTabela]) -> str:
    """A tabela em Markdown, com uma linha de total."""
    cabecalho = ("| app | fluxos | SAT | UNSAT | UNKNOWN | acertos | alarmes reais descartados (meta 0) "
                 "| faltando | sobrando | tempo (ms) |")
    texto = [cabecalho, "|" + "---|" * 10]
    for l in linhas:
        acertos = f"{l.acertos}/{l.esperados}" if l.tem_gabarito else "sem gabarito"
        texto.append(f"| {l.app} | {l.fluxos} | {l.sat} | {l.unsat} | {l.unknown} | {acertos} "
                     f"| {l.reais_descartados} | {l.faltando} | {l.sobrando} | {l.tempo_ms} |")
    total = lambda campo: sum(getattr(l, campo) for l in linhas)  # noqa: E731 (soma de uma coluna)
    texto.append(f"| **total** | {total('fluxos')} | {total('sat')} | {total('unsat')} | {total('unknown')} "
                 f"| {total('acertos')}/{total('esperados')} | {total('reais_descartados')} "
                 f"| {total('faltando')} | {total('sobrando')} | {total('tempo_ms')} |")
    return "\n".join(texto)


def gravar_csv(linhas: list[LinhaDaTabela], arquivo: Path) -> None:
    """Mesma tabela em CSV (para planilhas)."""
    with arquivo.open("w", newline="", encoding="utf-8") as f:
        w = csv.writer(f)
        w.writerow(["app", "fluxos", "sat", "unsat", "unknown", "acertos", "esperados",
                    "alarmes_reais_descartados", "faltando", "sobrando", "tempo_ms", "erro"])
        for l in linhas:
            w.writerow([l.app, l.fluxos, l.sat, l.unsat, l.unknown, l.acertos, l.esperados,
                        l.reais_descartados, l.faltando, l.sobrando, l.tempo_ms, l.erro])


def main() -> int:
    parser = argparse.ArgumentParser(description="Avalia o flowz3 nos apps de teste (F1.8).")
    parser.add_argument("--platforms", type=Path, required=True,
                        help="pasta android-platforms (ex.: ~/Android/Sdk/platforms)")
    parser.add_argument("--sem-compilar", action="store_true", help="não compila apps-teste/ (usa apks/ como está)")
    parser.add_argument("--saida", type=Path, default=RAIZ / "saida" / "avaliacao",
                        help="pasta para os JSONs e a tabela (padrão: saida/avaliacao)")
    args = parser.parse_args()

    if not args.sem_compilar:
        compilar_apps()
    garantir_jar()
    args.saida.mkdir(parents=True, exist_ok=True)

    print("Rodando a ferramenta em apks/*.apk...")
    linhas = avaliar(args.platforms.expanduser(), args.saida)
    tabela = tabela_markdown(linhas)
    print("\n" + tabela + "\n")
    (args.saida / "tabela.md").write_text(tabela + "\n", encoding="utf-8")
    gravar_csv(linhas, args.saida / "tabela.csv")

    divergencias = [f"{l.app}: {d}" for l in linhas for d in l.divergencias]
    erros = [f"{l.app}: {l.erro}" for l in linhas if l.erro]
    for d in erros + divergencias:
        print("DIVERGÊNCIA", d)
    print(f"Tabela gravada em {args.saida / 'tabela.md'} e {args.saida / 'tabela.csv'}")

    if any(l.reais_descartados for l in linhas):
        return 1
    return 2 if divergencias or erros else 0


if __name__ == "__main__":
    sys.exit(main())
