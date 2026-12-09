#!/usr/bin/env bash
# Copia os resultados atuais de saida/ para demo/resultados/, que É versionada.
#
# A imagem Docker de demonstração mostra exatamente o que está em demo/resultados/: rode este
# script (depois de ./flowz3.sh e ./flowz3.sh -b ../DroidBench) antes de commitar uma release.
# Em Python seria um shutil.copy() num laço.
set -euo pipefail
RAIZ="$(cd "$(dirname "$0")/.." && pwd)"
origem="$RAIZ/saida"
destino="$RAIZ/demo/resultados"

[[ -d "$origem" ]] || { echo "erro: $origem não existe; rode ./flowz3.sh antes" >&2; exit 1; }
rm -rf "$destino"
mkdir -p "$destino/droidbench"
cp "$origem"/*.json "$destino/"
if [[ -d "$origem/droidbench" ]]; then
  cp "$origem"/droidbench/*.json "$destino/droidbench/"
fi
echo "Copiados $(ls "$destino"/*.json | wc -l) JSONs dos apps de teste e" \
     "$(ls "$destino"/droidbench/*.json 2>/dev/null | wc -l) do DroidBench para $destino"
