#!/bin/sh
# Ponto de entrada da imagem Docker do flowz3 (instalado como /usr/local/bin/flowz3).
#
#   flowz3 visualizar [opções extras]   visualizador em modo demonstração (padrão)
#   flowz3 analisar --apk X.apk ...      analisa um APK; precisa do Android SDK montado em /sdk
#   flowz3 ajuda
set -eu

ajuda() {
  cat <<'TEXTO'
flowz3 (imagem de demonstração)

  visualizar   Sobe o visualizador em http://localhost:8765/ com os resultados da release
               (código, grafo, fluxos e a métrica do DroidBench). Sem aparelho Android.
  analisar     Roda a análise num APK seu. Precisa do Android SDK montado (android.jar):
                 docker run --rm -v "$HOME/Android/Sdk:/sdk:ro" -v "$PWD:/trabalho" IMAGEM \
                   analisar --apk /trabalho/app.apk --out /trabalho/app.json
               A pasta de plataformas vem de $FLOWZ3_PLATFORMS (padrão: /sdk/platforms).
  ajuda        Este texto.

Detalhes: docs/DEPLOY.md
TEXTO
}

comando="${1:-visualizar}"
[ $# -gt 0 ] && shift

case "$comando" in
  visualizar)
    # 0.0.0.0: dentro do contêiner, o 127.0.0.1 é só dele; a porta publicada chega pela rede do
    # contêiner. Publique só para o seu computador: -p 127.0.0.1:8765:8765.
    exec java -cp /app/flowz3.jar br.ufpe.cin.flowz3.cli.VisualizarMain \
      --sem-aparelho --escutar 0.0.0.0 \
      --apks /app/apks --fontes /app/apps-teste --analises /app/resultados \
      --droidbench /app/resultados/droidbench --analises-droidbench /app/resultados/droidbench \
      "$@"
    ;;
  analisar)
    plataformas="${FLOWZ3_PLATFORMS:-/sdk/platforms}"
    if [ ! -d "$plataformas" ]; then
      echo "erro: $plataformas não existe. Monte o Android SDK: -v \"\$HOME/Android/Sdk:/sdk:ro\"" >&2
      echo "      (ou aponte FLOWZ3_PLATFORMS para uma pasta com android-NN/android.jar)" >&2
      exit 2
    fi
    exec java -jar /app/flowz3.jar --platforms "$plataformas" "$@"
    ;;
  ajuda|-h|--help)
    ajuda
    ;;
  *)
    echo "comando desconhecido: $comando" >&2
    ajuda >&2
    exit 2
    ;;
esac
