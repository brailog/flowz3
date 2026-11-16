#!/usr/bin/env bash
# Copia o APK debug de cada app de teste para ../apks/<app>.apk,
# que é onde a ferramenta e os testes de integração procuram.
# Uso (de dentro de apps-teste/):  ./gradlew assembleDebug && ./copiar-apks.sh
set -euo pipefail

cd "$(dirname "$0")"
destino="../apks"
mkdir -p "$destino"

copiados=0
for pasta in app*/; do
    app="${pasta%/}"
    # Em Python: next(glob.glob(f"{app}/build/outputs/apk/debug/*.apk"), None)
    apk=$(ls "$app"/build/outputs/apk/debug/*.apk 2>/dev/null | head -n 1 || true)
    if [[ -z "$apk" ]]; then
        echo "AVISO: $app sem APK (rode ./gradlew assembleDebug antes)" >&2
        continue
    fi
    cp "$apk" "$destino/$app.apk"
    echo "$apk -> $destino/$app.apk"
    copiados=$((copiados + 1))
done

echo "$copiados APK(s) copiado(s)."
