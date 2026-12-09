# flowz3 — triagem de alarmes do FlowDroid com Z3

> Ferramenta open source, criada na disciplina **Tópicos Avançados em Programação 3
> (Análise de Programas)** do mestrado, e aberta para alunos de semestres futuros evoluírem.
> Nome do repositório é provisório.

> [!WARNING]
> **Cuidado com assistentes de IA rodando git neste repositório.** Agentes como Claude Code,
> Cursor ou Codex conseguem executar `git commit` e `git push` sozinhos, principalmente em
> modo automático. A regra do projeto (ver `REGRAS.md`) é que **só pessoas fazem commit e push**,
> depois de revisar o código. O arquivo `.claude/settings.json` já bloqueia esses comandos no
> Claude Code; se você usa outra ferramenta, configure o bloqueio equivalente nela.

## Objetivo final

O FlowDroid encontra fluxos de dados sensíveis (*source → sink*) em apps Android, mas
**ignora as condições dos `if`**. Por isso ele aponta vazamentos em caminhos que nunca
executam, e quando o vazamento é real ele não diz **qual entrada** o reproduz.

Este repositório resolve isso em duas etapas:

1. **Etapa 1 (obrigatória): FlowDroid + Z3 → lista de análise.**
   Para cada fluxo que o FlowDroid encontra, o programa reconstrói o caminho em Jimple,
   extrai as condições (`if`) que precisam ser verdadeiras para o caminho acontecer,
   pergunta ao Z3 se essas condições são satisfazíveis e grava tudo num JSON:
   - `UNSAT` → o caminho é impossível, o alarme é **provavelmente falso**;
   - `SAT` → o caminho é possível, e o **modelo do Z3** dá valores de entrada que o percorrem;
   - `UNKNOWN` → o Z3 não decidiu (timeout, teoria não suportada) ou o extrator não conseguiu
     traduzir alguma condição.

2. **Etapa 2 (plus, se der tempo): ARTEMIS.**
   Um gerador lê o JSON da etapa 1 e transforma cada fluxo `SAT` numa meta em linguagem
   natural ("abra a tela X, digite `VIP000` no campo cupom, toque em Enviar"). O agente
   ARTEMIS executa a meta no emulador e um oráculo por valor-canário (Frida/logcat)
   confirma se o dado da fonte chegou ao sorvedouro.

A etapa 1 é um produto completo por si só. A etapa 2 apenas **consome** o JSON da etapa 1,
sem mudar o código Java.

## Pipeline

```
APK ──► FlowDroid ──► caminhos source→sink (Jimple)
                          │
                          ▼
                 Extrator de condições  (IfStmt no caminho → fórmula)
                          │
                          ▼
                         Z3  ──► SAT + modelo | UNSAT | UNKNOWN
                          │
                          ▼
                    analise.json  ──►  (Etapa 2) gerador de metas ──► ARTEMIS + oráculo
```

## Decisões de projeto

| Tema | Decisão | Por quê |
|---|---|---|
| Linguagem | Java 17 | FlowDroid, Soot e a API Java do Z3 rodam no mesmo processo |
| Build | Maven | `pom.xml` declarativo, fácil de ler |
| Taint | FlowDroid como biblioteca (`soot-infoflow-android`) | dá acesso aos caminhos e ao Jimple |
| Caminhos | `PathReconstructionMode.Precise` | precisa do caminho completo para extrair condições |
| Condições | Extrator **próprio** sobre Soot/Jimple | COVA não é usado (código parado desde 2019) |
| Solver | Z3 via `tools.aqua:z3-turnkey` | traz as bibliotecas nativas, sem instalar Z3 à parte |
| Saída | JSON (Jackson ou Gson) | fácil de ler em Python na etapa 2 |

## Formato da saída (`analise.json`)

Um item por fluxo encontrado pelo FlowDroid:

```json
{
  "apk": "app01-inteiros.apk",
  "ferramentas": { "flowdroid": "2.x", "z3": "4.x" },
  "fluxos": [
    {
      "id": 1,
      "source": { "metodo": "<...MainActivity: void onCreate(android.os.Bundle)>",
                  "stmt": "$r3 = virtualinvoke $r2.<android.telephony.TelephonyManager: java.lang.String getDeviceId()>()" },
      "sink":   { "metodo": "<...MainActivity: void onCreate(android.os.Bundle)>",
                  "stmt": "virtualinvoke $r5.<android.telephony.SmsManager: void sendTextMessage(...)>(...)" },
      "caminho": ["stmt 1", "stmt 2", "..."],
      "condicoes": [
        { "jimple": "if $i0 > 10 goto label1", "ramo": "true", "smt": "(> nivel 10)",
          "metodo": "<...MainActivity: void onCreate(android.os.Bundle)>" }
      ],
      "condicoes_nao_traduzidas": [],
      "veredito": "SAT",
      "modelo": { "nivel": "11" },
      "condicoes_em_conflito": [],
      "tempo_ms": { "z3": 4 }
    }
  ],
  "resumo": { "total": 1, "sat": 1, "unsat": 0, "unknown": 0 }
}
```

O formato exato é definido em `FEATURES.md` (F1.6) e pode evoluir; o campo `veredito` e o
campo `modelo` são o contrato com a etapa 2.

## Como rodar (previsto)

```bash
# 1. compilar os apps de teste (precisa do Android SDK)
(cd apps-teste && ./gradlew assembleDebug && ./copiar-apks.sh)

# 2. compilar e rodar a ferramenta
mvn -q package
java -jar target/flowz3.jar \
  --apk apks/app01-inteiros.apk \
  --platforms /caminho/android-platforms \
  --sources-sinks config/SourcesAndSinks.txt \
  --out saida/app01-inteiros.json
```

`--platforms` aponta para a pasta `android-platforms` (os `android.jar` de cada API),
exigida pelo FlowDroid. `--k` (padrão 1) limita quantas voltas cada laço dá na análise.

Atalho com parâmetros (resumo por app, `-d` para condições e modelo, `-g` para comparar com os
gabaritos, `-c` para recompilar tudo antes):

```bash
./flowz3.sh -d 01 05     # app01 e app05 com detalhes
./flowz3.sh --ajuda
```

Para ver os apps de teste rodando num emulador ou celular: `apps-teste/rodar-apps.sh --ajuda`; para
provocar (ou não) cada vazamento à mão e vê-lo no monitor: `apps-teste/COMO-TESTAR.md`.

Para ver tudo junto no navegador (tela do Android, código do app e fluxos do flowz3 lado a lado, com
as condições em notação Java e a próxima ação que reproduz cada vazamento SAT):

```bash
apps-teste/rodar-apps.sh --emulador   # num terminal
./flowz3.sh -v                        # noutro: abre http://localhost:8765/
./flowz3.sh -v -b ../DroidBench       # também os apps e a métrica do DroidBench
```

Detalhes em `docs/VISUALIZADOR.md`.

Para avaliar a ferramenta em todos os apps de teste de uma vez (F1.8):

```bash
python3 avaliacao/avaliar.py --platforms ~/Android/Sdk/platforms
# gera saida/avaliacao/tabela.md e tabela.csv; código de saída 1 se algum alarme real for descartado
```

Para medir no DroidBench (F1.9), com precisão e cobertura por categoria, FlowDroid contra flowz3:

```bash
./flowz3.sh -b ../DroidBench        # continua de onde parou (reaproveita os JSONs mais novos que o JAR)
./flowz3.sh -b ../DroidBench --do-zero   # apaga os resultados antigos e roda os 180 de novo
# ou: python3 avaliacao/droidbench.py --droidbench ../DroidBench --platforms ... [--reaproveitar | --limpar]
# leva ~10 min do zero; o Callbacks/Button2 sozinho leva ~4 min (explosão de caminhos)
# gera saida/droidbench/tabela.md, tabela.csv e metricas.json (lido pelo visualizador);
# código de saída 1 se algum vazamento real for descartado
```

A explicação detalhada de como o código funciona está em `docs/GUIA-DO-CODIGO.md` (e a do
visualizador em `docs/VISUALIZADOR.md`).

## Avaliação

- **Alvo principal: apps de teste do próprio projeto** (`apps-teste/`). Cada app é pequeno, em Java, isola um
  tipo de condição (inteiros, strings, booleanos, interprocedural, laço, condição não traduzível,
  dois caminhos, sem vazamento) e traz um `gabarito.json` escrito à mão. Assim cada feature do
  extrator tem um app que prova que ela funciona. Lista completa em `FEATURES.md`.
- **Validação externa (opcional):** 2 ou 3 APKs do DroidBench e 1 app pequeno do F-Droid.
- **Perguntas:** quantos alarmes falsos o Z3 descarta; quantos reais ele descarta por engano (meta: 0);
  tempo por etapa.
- **Soundiness:** o FlowDroid é incompleto (reflexão, código nativo, fluxo implícito). O Z3 só marca
  `UNSAT` se a fórmula do caminho for insatisfazível; laços são cortados em *k* iterações e qualquer
  condição não traduzida vira variável livre (nunca vira `false`), para não descartar alarme real.
- A ferramenta é genérica: nada nela depende dos apps de teste.

## Estrutura (prevista)

```
.
├── REGRAS.md            regras de código (valem para pessoas e qualquer assistente de IA)
├── FEATURES.md          roadmap por etapa
├── .claude/settings.json  bloqueia comandos git no Claude Code
├── README.md
├── pom.xml
├── config/              SourcesAndSinks.txt e configurações do FlowDroid
├── apps-teste/          apps Android próprios (Gradle, Java) com gabarito.json cada
├── apks/                APKs compilados (não versionados, ver apks/README.md)
├── src/main/java/...    código (o visualizador fica no pacote visual; a página em src/main/resources/visual)
├── docs/                GUIA-DO-CODIGO.md e VISUALIZADOR.md
├── src/test/java/...    testes (JUnit 5)
└── saida/               JSONs gerados (não versionados)
```

## Como usar / contribuir

1. Leia `README.md` (este arquivo), `REGRAS.md` e `FEATURES.md`.
2. Escolha a próxima feature não marcada no `FEATURES.md` e trabalhe só nela.
3. Rode `mvn -q test` antes de abrir o PR.
4. Faça você mesmo o `git add`, `commit` e `push`, depois de revisar o diff.

### Usando um assistente de IA

As regras ficam num arquivo neutro, `REGRAS.md`, para não prender o projeto a nenhuma
ferramenta. Cada pessoa cria **localmente** o arquivo que o seu assistente lê e faz ele apontar
para `REGRAS.md`. Esses arquivos estão no `.gitignore` e não devem ser versionados.

| Assistente | Arquivo local | Conteúdo mínimo |
|---|---|---|
| Claude Code | `CLAUDE.md` | `@REGRAS.md` (o Claude Code importa o arquivo) |
| Codex e outros que leem `AGENTS.md` | `AGENTS.md` | `Siga as regras de REGRAS.md.` |
| Cursor | `.cursor/rules/regras.mdc` ou `.cursorrules` | `Siga as regras de REGRAS.md.` |
| Gemini CLI | `GEMINI.md` | `Siga as regras de REGRAS.md.` |

Abaixo dessa linha, cada um põe as próprias preferências (idioma das respostas, nível de
explicação etc.).

Exemplo de `CLAUDE.md` local:

```markdown
@REGRAS.md

## Minhas preferências
- Respostas em português.
- Explique as APIs do Soot e do Z3 comparando com Python.
```

O `.claude/settings.json` é versionado de propósito: ele bloqueia `git init/add/commit/push`,
branch, tag, merge, rebase e `gh` no Claude Code, para que nenhum agente publique código sem
revisão. Não remova essas linhas.
