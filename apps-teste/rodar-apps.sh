#!/usr/bin/env bash
# Instala e abre os apps de teste num aparelho Android: o emulador do projeto (Android 9) ou um
# celular conectado via adb. Serve para VER os apps e o vazamento acontecendo (log "FLOWZ3").
#
# Uso (de qualquer pasta):
#   apps-teste/rodar-apps.sh --criar-emulador            # só na primeira vez (~1,5 GB de download)
#   apps-teste/rodar-apps.sh --emulador app01            # inicia o emulador (sem janela), instala, abre
#                                                        # o app01 e mostra a tela com o scrcpy
#   apps-teste/rodar-apps.sh --emulador --logcat 02      # instala/abre o app02 e mostra o log FLOWZ3
#   apps-teste/rodar-apps.sh --monitorar                 # mostra ao vivo os vazamentos (Log.i e SMS)
#   apps-teste/rodar-apps.sh                             # usa o celular conectado; instala todos
#   apps-teste/rodar-apps.sh --ajuda
#
# Por que Android 9 (API 28) no emulador: a partir do Android 10, getDeviceId() (a "fonte" dos
# apps) lança SecurityException para apps comuns, e o app fecha ao tocar em "Enviar".
set -euo pipefail

PASTA="$(cd "$(dirname "$0")" && pwd)"
RAIZ="$(dirname "$PASTA")"
AVD="flowz3-api28"
IMAGEM="system-images;android-28;default;x86_64"
PACOTE_BASE="br.ufpe.cin.flowz3.teste"

usar_emulador=false
criar_emulador=false
janela=false
espelhar=false
gpu="swangle_indirect"
compilar=true
logcat=false
parar=false
listar=false
mostrar_sms=false
monitorar=false
serial=""
apps=()

ajuda() {
    sed -n '2,15p' "$0" | sed 's/^# \{0,1\}//'
    cat <<'EOF'

Opções:
  app ...             apps a instalar (app01-inteiros, app01 ou só 01). Padrão: todos.
  --emulador          usa o emulador flowz3-api28 (inicia sem janela, se estiver desligado)
                      e mostra a tela com o scrcpy
  --janela            com --emulador: usa a janela do próprio emulador em vez do scrcpy
  --espelhar          mostra a tela do aparelho com o scrcpy (automático com --emulador)
  --gpu MODO          renderização do emulador: swangle_indirect (padrão), host, auto...
  --criar-emulador    baixa a imagem do Android 9 e cria o emulador (uma vez só)
  --serial SERIAL     escolhe o aparelho quando há mais de um (veja: adb devices)
  --sem-compilar      não roda ./gradlew assembleDebug (usa os APKs de apks/)
  --logcat            no fim, mostra o log com a tag FLOWZ3 (Ctrl+C para sair)
  --parar-emulador    desliga o emulador e sai
  --listar            lista os aparelhos conectados e sai
  --monitorar         mostra AO VIVO o que os apps fazem com o dado sensível: cada Log.i (tag
                      FLOWZ3), cada SMS enviado (com o app de origem) e cada SMS recebido; marca VAZAMENTO quando
                      o texto contém o IMEI do aparelho (Ctrl+C para sair)
  --sms               mostra os SMS enviados pelos apps no emulador e sai (o "vazamento" do
                      sendTextMessage; o destino 5554 é o próprio emulador, então o SMS também
                      chega na caixa de entrada e aparece como notificação do app Mensagens)
  -h, --ajuda         esta ajuda
EOF
}

erro() { echo "ERRO: $*" >&2; exit 1; }
aviso() { echo "AVISO: $*" >&2; }

# ---------- ambiente (SDK, adb, Java) ----------
SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Android/Sdk}}"
[[ -d "$SDK" ]] || erro "Android SDK não encontrado em $SDK (defina ANDROID_HOME)"
ADB="$SDK/platform-tools/adb"
[[ -x "$ADB" ]] || ADB="$(command -v adb || true)"
[[ -n "$ADB" ]] || erro "adb não encontrado (instale platform-tools com o sdkmanager)"
SDKMANAGER="$SDK/cmdline-tools/latest/bin/sdkmanager"
AVDMANAGER="$SDK/cmdline-tools/latest/bin/avdmanager"
EMULADOR_BIN="$SDK/emulator/emulator"

# sdkmanager e gradle precisam de Java 17: usa JAVA_HOME, o java do PATH, ou o do Homebrew.
if [[ -z "${JAVA_HOME:-}" ]] && ! command -v java >/dev/null; then
    for candidato in /home/linuxbrew/.linuxbrew/opt/openjdk@17 /usr/lib/jvm/java-17-openjdk; do
        [[ -x "$candidato/bin/java" ]] && export JAVA_HOME="$candidato" && break
    done
fi
[[ -n "${JAVA_HOME:-}" ]] && export PATH="$JAVA_HOME/bin:$PATH"

# ---------- argumentos ----------
while [[ $# -gt 0 ]]; do
    case "$1" in
        --emulador) usar_emulador=true ;;
        --janela) janela=true ;;
        --espelhar) espelhar=true ;;
        --gpu) gpu="${2:?--gpu precisa de um modo}"; shift ;;
        --criar-emulador) criar_emulador=true ;;
        --serial) serial="${2:?--serial precisa de um valor}"; shift ;;
        --sem-compilar) compilar=false ;;
        --logcat) logcat=true ;;
        --parar-emulador) parar=true ;;
        --listar) listar=true ;;
        --sms) mostrar_sms=true ;;
        --monitorar) monitorar=true ;;
        -h|--ajuda) ajuda; exit 0 ;;
        -*) erro "opção desconhecida: $1 (veja --ajuda)" ;;
        *) apps+=("$1") ;;
    esac
    shift
done

# ---------- funções ----------

# "01", "app01" ou "app01-inteiros" → "app01-inteiros"
resolver_app() {
    local nome="$1" achado
    [[ "$nome" =~ ^[0-9]+$ ]] && nome="app$(printf '%02d' "$((10#$nome))")"
    achado="$(cd "$PASTA" && ls -d ${nome}* 2>/dev/null | grep -E '^app[0-9]+' | head -n 1 || true)"
    [[ -n "$achado" && -f "$PASTA/$achado/build.gradle" ]] || erro "app não encontrado: $1"
    echo "$achado"
}

# app01-inteiros → br.ufpe.cin.flowz3.teste.app01
pacote_de() { echo "$PACOTE_BASE.$(echo "$1" | grep -oE '^app[0-9]+')"; }

serial_do_emulador() { "$ADB" devices | awk '/^emulator-[0-9]+\tdevice/ {print $1; exit}'; }

criar_avd() {
    [[ -x "$SDKMANAGER" ]] || erro "sdkmanager não encontrado em $SDKMANAGER"
    echo "Baixando o emulador e a imagem do Android 9 (pode levar alguns minutos)..."
    yes | "$SDKMANAGER" --licenses >/dev/null 2>&1 || true
    "$SDKMANAGER" "emulator" "$IMAGEM" | grep -vE '^\[=*' || true
    if "$AVDMANAGER" list avd -c 2>/dev/null | grep -qx "$AVD"; then
        echo "Emulador $AVD já existe."
    else
        echo "no" | "$AVDMANAGER" create avd -n "$AVD" -k "$IMAGEM" -d pixel_5 >/dev/null
        echo "Emulador $AVD criado."
    fi
}

iniciar_emulador() {
    local s
    s="$(serial_do_emulador)"
    if [[ -n "$s" ]]; then
        echo "Emulador já está ligado ($s)." >&2
        echo "$s"
        return
    fi
    [[ -x "$EMULADOR_BIN" ]] || erro "emulador não instalado; rode com --criar-emulador"
    "$AVDMANAGER" list avd -c 2>/dev/null | grep -qx "$AVD" || erro "emulador $AVD não existe; rode com --criar-emulador"
    mkdir -p "$PASTA/build"
    # Sem janela e com renderização por software via ANGLE (swangle_indirect): nesta máquina (GPU
    # híbrida NVIDIA + AMD, Wayland), a janela nativa travava e "-gpu host" quebrava depois de um
    # tempo de uso (erros "null ctx" no OpenGL e falha de segmentação). Em teste de estresse,
    # swangle_indirect aguentou 6 min de uso contínuo. "-gpu swiftshader_indirect" sem janela dá
    # falha de segmentação logo no boot no emulador 37.x.
    # setsid: o emulador não morre quando este terminal fecha.
    local opcoes=(-avd "$AVD" -no-snapshot-save -no-boot-anim -no-audio -gpu "$gpu")
    if $janela; then
        echo "Iniciando o emulador $AVD com janela (log em apps-teste/build/emulador.log)..." >&2
    else
        opcoes+=(-no-window)
        echo "Iniciando o emulador $AVD sem janela (log em apps-teste/build/emulador.log)..." >&2
    fi
    setsid nohup "$EMULADOR_BIN" "${opcoes[@]}" >"$PASTA/build/emulador.log" 2>&1 < /dev/null &
    for _ in $(seq 1 90); do
        s="$(serial_do_emulador)"
        if [[ -n "$s" && "$("$ADB" -s "$s" shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" == "1" ]]; then
            # Root do adb já no boot (só no emulador): o --sms e o --monitorar precisam ler o banco
            # de SMS, e ligar o root depois reiniciaria a conexão e fecharia o scrcpy.
            "$ADB" -s "$s" root >/dev/null 2>&1 || true
            sleep 2
            "$ADB" -s "$s" wait-for-device
            echo "Emulador pronto ($s)." >&2
            echo "$s"
            return
        fi
        sleep 2
    done
    erro "o emulador não terminou de iniciar em 3 minutos; veja apps-teste/build/emulador.log"
}

# Escolhe o aparelho: --serial, o emulador, ou o único aparelho conectado.
escolher_aparelho() {
    if [[ -n "$serial" ]]; then echo "$serial"; return; fi
    if $usar_emulador; then iniciar_emulador; return; fi
    local lista
    lista="$("$ADB" devices | awk 'NR > 1 && $2 == "device" {print $1}')"
    case "$(echo "$lista" | grep -c . || true)" in
        0) erro "nenhum aparelho conectado. Conecte um celular (depuração USB ligada) ou use --emulador" ;;
        1) echo "$lista" ;;
        *) erro "mais de um aparelho conectado; escolha com --serial:"$'\n'"$lista" ;;
    esac
}

instalar_e_abrir() {
    local aparelho="$1"; shift
    local eh_emulador=false
    [[ "$aparelho" == emulator-* ]] && eh_emulador=true
    if ! $eh_emulador; then
        aviso "aparelho físico: os apps tentam ENVIAR SMS DE VERDADE para 5554 em alguns caminhos."
        aviso "Por isso a permissão SEND_SMS não é concedida aqui (o app fecha nesse ponto)."
        aviso "No Android 10 ou mais novo, getDeviceId() também faz o app fechar ao tocar em Enviar."
    fi
    local primeiro=""
    for app in "$@"; do
        local apk="$RAIZ/apks/$app.apk" pacote
        pacote="$(pacote_de "$app")"
        [[ -f "$apk" ]] || erro "APK não encontrado: $apk (rode sem --sem-compilar)"
        if $eh_emulador; then
            "$ADB" -s "$aparelho" install -r -g "$apk" >/dev/null   # -g: concede as permissões
        else
            "$ADB" -s "$aparelho" install -r "$apk" >/dev/null
            "$ADB" -s "$aparelho" shell pm grant "$pacote" android.permission.READ_PHONE_STATE 2>/dev/null || true
        fi
        echo "  instalado: $app ($pacote)"
        [[ -z "$primeiro" ]] && primeiro="$app"
    done
    echo "Abrindo $primeiro..."
    "$ADB" -s "$aparelho" shell am start -n "$(pacote_de "$primeiro")/.MainActivity" >/dev/null
    if [[ $# -gt 1 ]]; then
        echo "Para abrir outro app:"
        for app in "${@:2}"; do
            echo "  $ADB -s $aparelho shell am start -n $(pacote_de "$app")/.MainActivity"
        done
    fi
}

# Abre o scrcpy (espelho da tela, com mouse e teclado) para o aparelho, em segundo plano.
espelhar_tela() {
    local aparelho="$1" titulo="$2" scrcpy_bin
    scrcpy_bin="$(command -v scrcpy || true)"
    [[ -z "$scrcpy_bin" && -x "$HOME/.local/bin/scrcpy" ]] && scrcpy_bin="$HOME/.local/bin/scrcpy"
    if [[ -z "$scrcpy_bin" ]]; then
        aviso "scrcpy não encontrado: instale (https://github.com/Genymobile/scrcpy) ou use --janela"
        return
    fi
    if pgrep -f "scrcpy -s $aparelho" >/dev/null; then
        echo "O scrcpy já está mostrando $aparelho."
        return
    fi
    mkdir -p "$PASTA/build"
    # ADB=...: o scrcpy usa o mesmo adb do SDK (dois adb de versões diferentes derrubam um ao outro).
    ADB="$ADB" setsid nohup "$scrcpy_bin" -s "$aparelho" --window-title "flowz3: $titulo" --stay-awake \
        >"$PASTA/build/scrcpy.log" 2>&1 < /dev/null &
    echo "Tela do aparelho aberta com o scrcpy (log em apps-teste/build/scrcpy.log)."
}

# Lista os SMS guardados no emulador. Ler o banco de SMS exige root (só no emulador). Ligar o root
# reinicia a conexão adb, o que fecha o scrcpy: reabra com --espelhar se precisar.
mostrar_sms_enviados() {
    local s
    s="$(serial_do_emulador)"
    [[ -n "$s" ]] || erro "--sms funciona só com o emulador ligado"
    if [[ "$("$ADB" -s "$s" shell id -u | tr -d '\r')" != "0" ]]; then
        aviso "ligando o root do adb no emulador (o scrcpy, se aberto, vai fechar; reabra com --espelhar)"
        "$ADB" -s "$s" root >/dev/null
        sleep 2
        "$ADB" -s "$s" wait-for-device
    fi
    echo "SMS no emulador (type 2 = enviada, 1 = recebida); body = dado enviado pelo app:"
    # O comando vai como uma string só: o "adb shell" separaria "date DESC" em duas palavras.
    "$ADB" -s "$s" shell "content query --uri content://sms --projection address:type:body --sort 'date DESC'" \
        | sed 's/^Row: [0-9]* /  /'
}

# IMEI do aparelho, o "dado sensível" que getDeviceId() devolve. O serviço responde com um
# "Parcel" (texto como '3.5.8.2.'); tirando os pontos sobram os dígitos.
imei_do_aparelho() {
    "$ADB" -s "$1" shell service call iphonesubinfo 1 | grep -o "'[^']*'" | tr -d "'. \n"
}

# Garante root do adb no emulador (para ler o banco de SMS); reabre o scrcpy se ele cair.
garantir_root() {
    local s="$1" tinha_scrcpy=false
    [[ "$("$ADB" -s "$s" shell id -u | tr -d '\r')" == "0" ]] && return
    pgrep -f "scrcpy -s $s" >/dev/null && tinha_scrcpy=true
    "$ADB" -s "$s" root >/dev/null
    sleep 2
    "$ADB" -s "$s" wait-for-device
    sleep 2
    if $tinha_scrcpy && ! pgrep -f "scrcpy -s $s" >/dev/null; then espelhar_tela "$s" "emulador"; fi
}

# Mostra ao vivo os Log.i com tag FLOWZ3 e os SMS novos, marcando os que contêm o IMEI.
monitorar_vazamentos() {
    local s="$1" imei sms=false
    imei="$(imei_do_aparelho "$s")"
    echo "Dado sensível deste aparelho (IMEI, devolvido por getDeviceId): ${imei:-desconhecido}"
    if [[ "$s" == emulator-* ]]; then
        garantir_root "$s"
        sms=true
    else
        aviso "aparelho físico: só o Log.i é monitorado (ler os SMS exige root)"
    fi
    # Cabeçalho com os comandos que o monitor roda: dá para copiar e rodar à mão num terminal.
    echo "Comandos em execução:"
    echo "  Log.i: $ADB -s $s logcat -v brief -s FLOWZ3"
    if $sms; then
        echo "  SMS:   $ADB -s $s shell \"content query --uri content://sms --projection _id:type:address:body:creator --where '_id>N' --sort '_id ASC'\"   (a cada 2 s; N = último SMS visto)"
    fi
    echo
    echo "Monitorando (Ctrl+C para sair). Use os apps na tela do scrcpy."
    echo
    if $sms; then
        # Em segundo plano: a cada 2 s, mostra os SMS com _id maior que o último visto.
        (
            ultimo="$("$ADB" -s "$s" shell "content query --uri content://sms --projection _id --sort '_id DESC'" \
                | grep -o '_id=[0-9]*' | head -n 1 | cut -d= -f2 || true)"
            ultimo="${ultimo:-0}"
            while sleep 2; do
                # type 2 = enviada (pelo app), type 1 = recebida (o destino 5554 é o próprio emulador).
                "$ADB" -s "$s" shell "content query --uri content://sms --projection _id:type:address:body:creator --where '_id>$ultimo' --sort '_id ASC'" 2>/dev/null \
                    | grep '^Row' | while IFS= read -r linha; do
                        local_id="$(echo "$linha" | grep -o '_id=[0-9]*' | cut -d= -f2)"
                        corpo="$(echo "$linha" | sed -n 's/.*body=\(.*\), creator=.*/\1/p')"
                        app="$(echo "$linha" | sed -n 's/.*creator=br\.ufpe\.cin\.flowz3\.teste\.\(app[0-9]*\).*/\1/p')"
                        destino="$(echo "$linha" | sed -n 's/.*address=\([^,]*\),.*/\1/p')"
                        tipo="$(echo "$linha" | grep -o 'type=[0-9]*' | cut -d= -f2)"
                        marca=""
                        [[ -n "$imei" && "$corpo" == *"$imei"* ]] && marca="   <== VAZAMENTO (IMEI)"
                        if [[ "$tipo" == 1 ]]; then
                            echo "[$(date +%H:%M:%S)] (aparelho) SMS recebido de $destino: \"$corpo\" (notificação no app Mensagens)"
                        else
                            echo "[$(date +%H:%M:%S)] ${app:-?}  SMS para $destino: \"$corpo\"$marca"
                        fi
                        echo "$local_id" > "$PASTA/build/.ultimo_sms"
                    done || true  # sem SMS novo, o grep "falha"; com set -e isso encerraria a busca
                [[ -f "$PASTA/build/.ultimo_sms" ]] && ultimo="$(cat "$PASTA/build/.ultimo_sms")"
            done
        ) &
        trap 'kill $! 2>/dev/null; rm -f "$PASTA/build/.ultimo_sms"' EXIT
    fi
    "$ADB" -s "$s" logcat -c
    # -v brief: "I/FLOWZ3  ( 1234): texto"; o PID (1234) diz qual app escreveu.
    "$ADB" -s "$s" logcat -v brief -s FLOWZ3 | while IFS= read -r linha; do
        [[ "$linha" == */FLOWZ3* ]] || continue
        pid="$(echo "$linha" | sed -n 's/^[^(]*( *\([0-9]*\)).*/\1/p')"
        texto="${linha#*): }"
        app="$("$ADB" -s "$s" shell ps -A -o PID,NAME < /dev/null | awk -v p="$pid" '$1 == p {print $2}' | tr -d '\r' \
            | sed -n 's/.*\.\(app[0-9]*\)$/\1/p')"
        marca=""
        [[ -n "$imei" && "$texto" == *"$imei"* ]] && marca="   <== VAZAMENTO (IMEI)"
        echo "[$(date +%H:%M:%S)] ${app:-?}  Log.i FLOWZ3: \"${texto%$'\r'}\"$marca"
    done
}

# ---------- ações ----------
if $listar; then "$ADB" devices -l; exit 0; fi
if $mostrar_sms; then mostrar_sms_enviados; exit 0; fi
if $monitorar; then
    alvo="$serial"
    [[ -z "$alvo" ]] && alvo="$(serial_do_emulador)"
    [[ -z "$alvo" ]] && alvo="$("$ADB" devices | awk 'NR > 1 && $2 == "device" {print $1; exit}')"
    [[ -n "$alvo" ]] || erro "nenhum aparelho ligado (use --emulador antes)"
    monitorar_vazamentos "$alvo"
    exit 0
fi
if $parar; then
    s="$(serial_do_emulador)"
    [[ -n "$s" ]] && "$ADB" -s "$s" emu kill && echo "Emulador desligado." || echo "Nenhum emulador ligado."
    exit 0
fi
if $criar_emulador; then
    criar_avd
    [[ ${#apps[@]} -eq 0 ]] && ! $usar_emulador && exit 0
fi

if [[ ${#apps[@]} -eq 0 ]]; then
    mapfile -t apps < <(cd "$PASTA" && ls -d app[0-9]*/ | tr -d '/')
else
    for i in "${!apps[@]}"; do apps[$i]="$(resolver_app "${apps[$i]}")"; done
fi

if $compilar; then
    echo "Compilando os apps (./gradlew assembleDebug)..."
    (cd "$PASTA" && ./gradlew -q assembleDebug 2>&1 | grep -v 'setVisible' || true)
    "$PASTA/copiar-apks.sh" | tail -n 1
fi

aparelho="$(escolher_aparelho)"
echo "Aparelho: $aparelho"
instalar_e_abrir "$aparelho" "${apps[@]}"
if $espelhar || { $usar_emulador && ! $janela; }; then
    espelhar_tela "$aparelho" "${apps[0]}"
fi

cat <<EOF

Pronto. No app: digite um valor e toque em "Enviar".
Para ver o dado sensível chegando ao Log.i (o "vazamento"):
  $ADB -s $aparelho logcat -s FLOWZ3
EOF
if $logcat; then
    echo "(mostrando o log FLOWZ3; Ctrl+C para sair)"
    "$ADB" -s "$aparelho" logcat -c
    exec "$ADB" -s "$aparelho" logcat -s FLOWZ3
fi
