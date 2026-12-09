#!/usr/bin/env bash
# Roda a ferramenta (FlowDroid + Z3) em um ou mais APKs e mostra os resultados da etapa 1:
# um resumo por app e, com --detalhes, as condições, as variáveis e o modelo de cada fluxo.
#
# Uso (da raiz do repositório):
#   ./flowz3.sh                         # analisa todos os apks/*.apk
#   ./flowz3.sh app01 app05             # só esses (app01, 01 ou app01-inteiros)
#   ./flowz3.sh -d 02                   # com detalhes de cada fluxo
#   ./flowz3.sh -k 3 app05              # laços com até 3 voltas
#   ./flowz3.sh caminho/qualquer.apk    # qualquer APK (sem gabarito)
#   ./flowz3.sh -g                      # todos, comparando com os gabaritos (avaliacao/avaliar.py)
#   ./flowz3.sh -c -d                   # recompila apps e ferramenta antes
#   ./flowz3.sh -v                      # visualizador: tela do Android + código + flowz3 no navegador
#   ./flowz3.sh -b ../DroidBench        # métricas no DroidBench (continua de onde parou)
#   ./flowz3.sh -b ../DroidBench --do-zero   # apaga os resultados antigos e roda tudo de novo
#   ./flowz3.sh -v -b ../DroidBench     # visualizador com os apps e a métrica do DroidBench
set -euo pipefail

RAIZ="$(cd "$(dirname "$0")" && pwd)"
JAR="$RAIZ/target/flowz3.jar"

k=""
timeout=5000
plataformas="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Android/Sdk}}/platforms"
saida="$RAIZ/saida"
compilar=false
detalhes=false
gabarito=false
visualizar=false
droidbench=""
do_zero=false
porta=8765
alvos=()

ajuda() {
    sed -n '2,16p' "$0" | sed 's/^# \{0,1\}//'
    cat <<EOF

Opções:
  -k N             voltas máximas em cada laço (padrão: o "k" do gabarito do app, ou 1)
  -t MS            timeout de cada consulta ao Z3, em ms (padrão: $timeout)
  -p PASTA         pasta android-platforms (padrão: $plataformas)
  -o PASTA         onde gravar os JSONs (padrão: saida/)
  -c, --compilar   recompila os apps de teste (gradle) e a ferramenta (mvn) antes
  -d, --detalhes   mostra condições, variáveis, modelo e motivo de cada fluxo
  -g, --gabarito   compara com os gabaritos e mostra a tabela de avaliação (F1.8)
  -v, --visualizar abre o visualizador em http://localhost:PORTA/ (analisa antes os APKs sem JSON)
  --porta N        porta do visualizador (padrão: $porta)
  -b, --droidbench PASTA
                   roda o DroidBench inteiro e mostra precisão/cobertura do FlowDroid e do
                   flowz3 por categoria (F1.9); JSONs e tabela em saida/droidbench/.
                   Reaproveita os JSONs mais novos que o JAR (continua uma rodada interrompida).
                   Com -v, mostra no visualizador os apps e a métrica do DroidBench
  --do-zero        com -b: apaga os resultados antigos do DroidBench antes de rodar
  -h, --ajuda      esta ajuda
EOF
}

erro() { echo "ERRO: $*" >&2; exit 1; }

while [[ $# -gt 0 ]]; do
    case "$1" in
        -k) k="${2:?-k precisa de um número}"; shift ;;
        -t) timeout="${2:?-t precisa de um número}"; shift ;;
        -p) plataformas="${2:?-p precisa de uma pasta}"; shift ;;
        -o) saida="${2:?-o precisa de uma pasta}"; shift ;;
        -c|--compilar) compilar=true ;;
        -d|--detalhes) detalhes=true ;;
        -g|--gabarito) gabarito=true ;;
        -v|--visualizar) visualizar=true ;;
        --porta) porta="${2:?--porta precisa de um número}"; shift ;;
        -b|--droidbench) droidbench="${2:?-b precisa da pasta do DroidBench}"; shift ;;
        --do-zero) do_zero=true ;;
        -h|--ajuda) ajuda; exit 0 ;;
        -*) erro "opção desconhecida: $1 (veja --ajuda)" ;;
        *) alvos+=("$1") ;;
    esac
    shift
done

# ---------- Java 17: JAVA_HOME, o java do PATH, ou o do Homebrew ----------
if [[ -z "${JAVA_HOME:-}" ]] && ! command -v java >/dev/null; then
    for candidato in /home/linuxbrew/.linuxbrew/opt/openjdk@17 /usr/lib/jvm/java-17-openjdk; do
        [[ -x "$candidato/bin/java" ]] && export JAVA_HOME="$candidato" && break
    done
fi
[[ -n "${JAVA_HOME:-}" ]] && export PATH="$JAVA_HOME/bin:$PATH"
command -v java >/dev/null || erro "java não encontrado: instale o JDK 17 ou defina JAVA_HOME"
[[ -d "$plataformas" ]] || erro "pasta de plataformas não encontrada: $plataformas (use -p)"

# ---------- compilação ----------
if $compilar; then
    echo "Compilando os apps de teste..."
    (cd "$RAIZ/apps-teste" && ./gradlew -q assembleDebug 2>&1 | grep -v 'setVisible' || true)
    "$RAIZ/apps-teste/copiar-apks.sh" | tail -n 1
    echo "Compilando a ferramenta (mvn package)..."
    (cd "$RAIZ" && mvn -q package -DskipTests)
fi
[[ -f "$JAR" ]] || erro "$JAR não existe: rode 'mvn -q package' ou use -c"

# ---------- visualizador: analisa o que falta e sobe o servidor ----------
if $visualizar; then
    faltam=()
    for a in "$RAIZ"/apks/*.apk; do
        [[ -f "$a" && ! -f "$saida/$(basename "$a" .apk).json" ]] && faltam+=("$a")
    done
    if [[ ${#faltam[@]} -gt 0 ]]; then
        echo "Analisando antes os APKs que ainda não têm JSON em ${saida#"$RAIZ"/}/..."
        "$0" -t "$timeout" -p "$plataformas" -o "$saida" "${faltam[@]}"
    fi
    adb="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Android/Sdk}}/platform-tools/adb"
    if [[ -x "$adb" ]] && ! "$adb" devices | grep -q $'\tdevice$'; then
        echo "Aviso: nenhum aparelho conectado. Ligue o emulador em outro terminal:"
        echo "  apps-teste/rodar-apps.sh --emulador"
    fi
    extras=()
    if [[ -n "$droidbench" ]]; then
        [[ -d "$droidbench/apk" ]] || erro "não achei $droidbench/apk (a pasta do DroidBench tem apk/ e projects/)"
        if [[ ! -f "$saida/droidbench/metricas.json" ]]; then
            echo "Aviso: sem métrica do DroidBench ainda; gere com: ./flowz3.sh -b $droidbench"
        fi
        extras=(--droidbench "$droidbench" --analises-droidbench "$saida/droidbench")
    fi
    (sleep 2; xdg-open "http://localhost:$porta/" >/dev/null 2>&1 || true) &
    exec java -cp "$JAR" br.ufpe.cin.flowz3.cli.VisualizarMain --apks "$RAIZ/apks" \
        --fontes "$RAIZ/apps-teste" --analises "$saida" --porta "$porta" "${extras[@]}"
fi

# ---------- DroidBench: delega ao script da F1.9 ----------
if [[ -n "$droidbench" ]]; then
    [[ -d "$droidbench/apk" ]] || erro "não achei $droidbench/apk (a pasta do DroidBench tem apk/ e projects/)"
    modo=(--reaproveitar)
    $do_zero && modo=(--limpar)
    exec python3 "$RAIZ/avaliacao/droidbench.py" --droidbench "$droidbench" --platforms "$plataformas" \
        --saida "$saida/droidbench" "${modo[@]}"
fi

# ---------- comparação com gabaritos: delega ao script da F1.8 ----------
if $gabarito; then
    exec python3 "$RAIZ/avaliacao/avaliar.py" --platforms "$plataformas" --sem-compilar --saida "$saida/avaliacao"
fi

# ---------- quais APKs ----------
apks=()
if [[ ${#alvos[@]} -eq 0 ]]; then
    for a in "$RAIZ"/apks/*.apk; do [[ -f "$a" ]] && apks+=("$a"); done
    [[ ${#apks[@]} -gt 0 ]] || erro "nenhum APK em apks/ (rode com -c para compilar os apps de teste)"
else
    for alvo in "${alvos[@]}"; do
        if [[ -f "$alvo" ]]; then
            apks+=("$(cd "$(dirname "$alvo")" && pwd)/$(basename "$alvo")")
            continue
        fi
        nome="$alvo"
        [[ "$nome" =~ ^[0-9]+$ ]] && nome="app$(printf '%02d' "$((10#$nome))")"
        achado="$(ls "$RAIZ"/apks/"$nome"*.apk 2>/dev/null | head -n 1 || true)"
        [[ -n "$achado" ]] || erro "APK não encontrado para '$alvo' em apks/"
        apks+=("$achado")
    done
fi

# k do gabarito do app (campo "k" no topo), se não foi dado -k
k_do_gabarito() {
    local g="$RAIZ/apps-teste/$1/gabarito.json"
    [[ -f "$g" ]] && python3 -I -c 'import json,sys; print(json.load(open(sys.argv[1])).get("k", 1))' "$g" || echo 1
}

# Imprime condições, variáveis, modelo e motivo de cada fluxo do JSON.
mostrar_detalhes() {
    python3 -I - "$1" <<'EOF'
import json, sys
r = json.load(open(sys.argv[1], encoding="utf-8"))
for f in r["fluxos"]:
    print(f"    fluxo {f['id']} (sink na linha {f['sink']['linha']}): {f['veredito']}"
          f"  [caminhos de dados: {f['caminhos_de_dados']}, analisados: {f['caminhos_analisados']}"
          f"{'' if f['analise_completa'] else ', alguns caminhos cortados pelo limite k'}]")
    for c in f["condicoes"]:
        print(f"      linha {c['linha']:>3}  {c['jimple']:<28} ramo {c['ramo']:<8} {c['smt']}  [{c['situacao']}]")
    for nome, origem in f["variaveis"].items():
        print(f"      variável {nome}: {origem}")
    if f["modelo"]:
        print(f"      modelo: {f['modelo']}")
    if f["motivo"]:
        print(f"      motivo: {f['motivo']}")
    for l in f["lacunas"]:
        print(f"      lacuna: {l}")
EOF
}

# ---------- análise ----------
mkdir -p "$saida"
log="$saida/flowz3.log"
: > "$log"
resumo=()
for apk in "${apks[@]}"; do
    app="$(basename "$apk" .apk)"
    k_app="${k:-$(k_do_gabarito "$app")}"
    json="$saida/$app.json"
    echo "== $app (k = $k_app)"
    if ! java -jar "$JAR" --apk "$apk" --platforms "$plataformas" --k "$k_app" --timeout "$timeout" \
            --out "$json" 2>>"$log" | grep -E '^  fluxo|^Resumo'; then
        echo "   falhou (veja $log)"
        resumo+=("$app|erro|||||")
        continue
    fi
    $detalhes && mostrar_detalhes "$json"
    resumo+=("$(python3 -I -c 'import json,sys; r=json.load(open(sys.argv[1])); s=r["resumo"]
print("|".join(str(x) for x in [sys.argv[2], s["total"], s["sat"], s["unsat"], s["unknown"], r["tempos_ms"]["total"], sys.argv[1]]))' "$json" "$app")")
done

echo
printf '%-24s %6s %4s %6s %8s %10s  %s\n' app fluxos SAT UNSAT UNKNOWN "tempo(ms)" JSON
for linha in "${resumo[@]}"; do
    IFS='|' read -r a t s u n tempo arq <<<"$linha"
    printf '%-24s %6s %4s %6s %8s %10s  %s\n' "$a" "$t" "$s" "$u" "$n" "$tempo" "${arq#"$RAIZ"/}"
done
echo "(logs da ferramenta em ${log#"$RAIZ"/})"
