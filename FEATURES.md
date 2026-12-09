# Features e roadmap

Marque `[x]` quando a feature estiver pronta e testada. Uma feature por vez, na ordem.

**Alvo da avaliação:** apps Android **do próprio projeto** (pasta `apps-teste/`), cada um com um
gabarito escrito à mão. Cada app isola um tipo de condição, para que cada feature do extrator
tenha um app que a prova. O DroidBench fica como validação externa opcional (F1.9).

A ferramenta é **genérica**: recebe qualquer APK e não tem nada específico dos apps de teste
(nenhum nome de classe, campo ou valor hardcoded).

## Apps de teste (`apps-teste/`)

Cada app é um projeto Android mínimo, em **Java** (não Kotlin, para o Jimple ficar parecido com o
código-fonte), uma única `MainActivity`, campos `EditText` e um botão. Fonte padrão: `getDeviceId()`
ou `getLine1Number()`. Sinks padrão: `Log.i`, `SmsManager.sendTextMessage` ou `HttpURLConnection`.

| App | O que testa | Fluxos e veredito esperado | Usado em |
|---|---|---|---|
| `app01-inteiros` | `if` com `int` vindo de `Integer.parseInt(campo)` | A: `nivel > 10 ∧ nivel < 5` → **UNSAT**; B: `nivel > 10` → **SAT** (`nivel = 11`) | F1.3, F1.4 |
| `app02-strings` | `length`, `startsWith`, `equals` em texto da UI | `cupom.length()==6 ∧ cupom.startsWith("VIP")` → **SAT** (`VIP000`); `cupom.equals("A") ∧ cupom.length()==3` → **UNSAT** | F1.5 |
| `app03-booleanos` | `CheckBox.isChecked()`, flags locais, `&&`, `\|\|`, `!` | um SAT e um UNSAT por contradição de flag | F1.5 |
| `app04-interprocedural` | condição no método chamador, sink em método auxiliar | A: chamador com `x > 0` e auxiliar com `x < 0` → **UNSAT**; B → **SAT** | F1.7 |
| `app05-laco` | contador em laço antes do sink | **SAT** com *k* suficiente; documenta o efeito de *k* | F1.7 |
| `app06-nao-traduzivel` | condição sobre `hashCode()`, `Math.random()` ou API desconhecida | **UNKNOWN** ou **SAT**, **nunca UNSAT** (teste de soundiness) | F1.3 |
| `app07-dois-caminhos` | mesmo source→sink por dois caminhos, um impossível e um possível | fluxo **SAT** (basta um caminho possível) | F1.7 |
| `app08-sem-vazamento` | dado sensível nunca chega ao sink | **nenhum fluxo** (controle negativo) | F1.1 |

O `app01` é o exemplo nivel/cupom do `ideia.md` dividido em dois apps (`app01` e `app02`).

Estrutura:

```
apps-teste/
├── README.md                  como compilar e onde o APK fica
├── settings.gradle            um módulo Gradle por app
├── build.gradle
├── app01-inteiros/
│   ├── build.gradle           minSdk 21, sem R8/minify (Jimple legível)
│   ├── gabarito.json          fluxos esperados com veredito e modelo de exemplo
│   └── src/main/java/.../MainActivity.java
├── app02-strings/
└── ...
```

`gabarito.json` de cada app:

```json
{
  "app": "app01-inteiros",
  "fluxos": [
    { "nome": "A", "source": "getDeviceId", "sink": "Log.i",
      "linha_sink": 31, "veredito": "UNSAT",
      "motivo": "nivel > 10 e nivel < 5 nunca valem juntos" },
    { "nome": "B", "source": "getDeviceId", "sink": "sendTextMessage",
      "linha_sink": 35, "veredito": "SAT", "modelo_exemplo": { "nivel": 11 } }
  ]
}
```

Compilação: `cd apps-teste && ./gradlew assembleDebug` (precisa do Android SDK, via Android Studio
ou `cmdline-tools`). Um script `apps-teste/copiar-apks.sh` copia cada
`*/build/outputs/apk/debug/*.apk` para `apks/<app>.apk`, que é onde a ferramenta e os testes procuram.

## Etapa 1 — FlowDroid + Z3 → `analise.json` (obrigatória)

### F1.0 Esqueleto
- [x] `pom.xml` com Java 17, FlowDroid (`soot-infoflow-android`), `tools.aqua:z3-turnkey`, Jackson ou Gson, JUnit 5
- [x] `.gitignore` (target/, saida/, apks/*.apk, apps-teste/**/build/, .gradle/, .idea/, local.properties
      e os arquivos pessoais de assistente: `CLAUDE.md`, `CLAUDE.local.md`, `AGENTS.md`, `GEMINI.md`,
      `.cursorrules`, `.cursor/`)
- [x] `REGRAS.md` e `.claude/settings.json` versionados
- [x] CLI mínima (`Main`, picocli opcional) com `--apk`, `--platforms`, `--sources-sinks`, `--out`, `--k`, `--timeout`
- [x] Teste "Z3 vivo": `x > 10 ∧ x < 5` → UNSAT e `x > 10` → SAT com modelo
- [x] `config/SourcesAndSinks.txt` (lista padrão do FlowDroid)

### F1.0b Primeiro app de teste
- [x] `apps-teste/` com Gradle, `app01-inteiros` e seu `gabarito.json`
- [x] `apps-teste/README.md` e `copiar-apks.sh`
- [x] `apks/README.md` explicando a pasta `android-platforms` e de onde vêm os APKs

### F1.1 FlowDroid como biblioteca
- [x] Classe que configura `SetupApplication` com `PathReconstructionMode.Precise`
- [x] Roda num APK e devolve a lista de fluxos com o caminho em Jimple
- [x] Teste de integração: `app01` dá 2 fluxos, `app08` dá 0

### F1.2 Caminho → condições de controle
- [x] Para cada `Unit` do caminho, encontrar os `IfStmt` dos quais ele depende (dominadores / dependência de controle no `UnitGraph`) e o ramo tomado
- [x] Começar **intraprocedural** (só o método do sink)

### F1.3 Extrator de condições — inteiros
- [x] `IfStmt` com `==, !=, <, <=, >, >=` sobre `int`/`long` → Z3 `IntExpr`
- [x] Seguir definições locais para trás até parâmetro, campo ou chamada desconhecida (variável livre com nome legível)
- [x] `Integer.parseInt(<texto de EditText>)` → variável inteira livre com o nome do campo, quando der para descobrir
- [x] Condição não traduzível → variável booleana livre + `condicoes_nao_traduzidas`
- [x] Teste: `app06` nunca dá UNSAT

### F1.4 Z3
- [x] Conjunção das condições + solver com timeout
- [x] `SAT/UNSAT/UNKNOWN` e modelo com nomes legíveis
- [x] Teste: `app01` A → UNSAT, B → SAT

### F1.5 Strings e booleanos
- [x] `equals`, `length`, `startsWith`, `contains`, `isEmpty` → teoria de strings do Z3
- [x] `boolean`, `isChecked()`, `&&`, `||`, `!` (que no Jimple viram vários `if`)
- [x] Teste: `app02` e `app03` batem com o gabarito

### F1.6 Saída JSON
- [x] `record`s do relatório e serialização no formato do `README.md`
- [x] `resumo` e tempos por etapa
- [x] Teste de snapshot do JSON do `app01`

### F1.7 Interprocedural, laços e todos os caminhos
- [x] Condições nos métodos chamadores ao longo do caminho do FlowDroid
- [x] Laços cortados em *k*
- [x] Fluxo só é UNSAT se **todos** os caminhos forem UNSAT
- [x] Teste: `app04`, `app05`, `app07` batem com o gabarito

### F1.8 Avaliação
- [x] Script (pode ser Python) que compila `apps-teste/`, roda o JAR em todo `apks/*.apk` e compara com cada `gabarito.json`
- [x] Tabela: app, fluxos, SAT, UNSAT, UNKNOWN, acertos, **alarmes reais descartados (meta 0)**, tempo

### F1.9 Validação externa (opcional)
- [x] Rodar o DroidBench inteiro (180 APKs) com métrica contra o gabarito do código-fonte (`avaliacao/droidbench.py`, `./flowz3.sh -b`): por app (`@number_of_leaks`) e por sink (comentário `//sink, leak`)
- [x] `if` do main sintético do FlowDroid vira escolha livre (antes: 2 vazamentos reais davam UNSAT)
- [x] Taint wrapper padrão do FlowDroid (`EasyTaintWrapper`): cobertura no alcance de 0,41 para 0,86
- [x] Descartar alarmes falsos de código inalcançável: retorno de métodos do app (`ResumidorDeMetodos`) e `Random.nextInt(n)` com faixa; UnreachableCode 4/4 descartados, precisão no alcance 0,85 → 0,88, 0 vazamentos reais descartados
- [x] Métrica do DroidBench no visualizador (`./flowz3.sh -v -b PASTA`): FlowDroid × flowz3 por categoria, apps por categoria com a situação de cada ferramenta, gabarito (`//sink`) marcado no código, instalar e abrir os APKs do DroidBench
- [ ] Rodar em 1 app pequeno do F-Droid só para medir tempo e quantos UNKNOWN aparecem

## Extra — Visualizador (`docs/VISUALIZADOR.md`)

Página web local (`./flowz3.sh -v`) com a tela do aparelho, o código do app e o trabalho do flowz3
lado a lado. Servidor em Java (JDK `httpserver`, sem dependência nova), página em HTML/JS puro.

### V1 Tela do aparelho no navegador
- [x] Servidor HTTP local (`ServidorVisual`, só 127.0.0.1) e comando `VisualizarMain` / `./flowz3.sh -v`
- [x] Tela por capturas do adb (`screencap -p`, ~6–8 quadros/s, *long polling*), emulador ou celular
- [x] Toque, arrastar, toque longo, rolar, texto, teclas (Voltar/Início/Recentes/Enter/Apagar), abrir e instalar o app

### V2 Painéis de código e do flowz3
- [x] Código do app com realce e linhas marcadas (source, condições, sinks pela cor do veredito)
- [x] Cartões dos fluxos: condições em notação Java (`SmtLegivel`), variáveis, modelo, caminho Jimple, avisos
- [x] Próxima ação a partir do modelo do Z3 (`SugestorDeAcoes`), com botão que digita o valor no aparelho
- [x] Grafo dos fluxos (`GrafoDosFluxos` + SVG): contaminação, condições concorrentes e variáveis
- [x] Grafo corta o caminho impossível (✕ e trecho inalcançável), a partir do núcleo do conflito do Z3 (`condicoes_em_conflito`)
- [x] Campo `metodo` nas condições do `analise.json` (em qual arquivo está a linha)

### V3 Execução ao vivo
- [ ] Depurador JDI pelo adb: linha atual, valores reais das variáveis, IMEI em vermelho
- [ ] Linha do tempo com os eventos de `Log.i` e de SMS (como o `rodar-apps.sh --monitorar`)

### V4 Rastro simbólico × execução real
- [ ] `--rastro` no JSON: passos da execução simbólica (Jimple, atribuições, condições)
- [ ] Z3 avalia cada condição com os valores reais (✓/✗) e compara com o veredito

### V5 Vídeo fluido
- [x] Servidor do scrcpy (h264) decodificado no navegador com WebCodecs, no lugar das capturas
- [x] Capturas PNG como reserva automática (sem scrcpy, sem WebCodecs ou se o vídeo falhar)
- [x] Interface nova: janelas com barra de título, tema escuro/claro (tokens Monokai), página em módulos ES

## Etapa 2 — ARTEMIS (plus, só se a etapa 1 estiver pronta)

Os mesmos apps de `apps-teste/` servem aqui, porque têm UI simples e gabarito.

Análise de como integrar (formato dos casos de teste, oráculo, lacunas e experimento):
[`docs/INTEGRACAO-ARTEMIS.md`](docs/INTEGRACAO-ARTEMIS.md).

### F2.1 Gerador de metas (Python, pasta `artemis/`)
- [ ] Lê `analise.json`, pega fluxos SAT e gera meta em linguagem natural com os valores do modelo
- [ ] Mapeia variável do modelo → campo da UI (id do `EditText`)

### F2.2 Oráculo
- [ ] O IMEI real do emulador é procurado no logcat e nos SMS enviados (como o `rodar-apps.sh --monitorar`)
- [ ] Veredito final: `CONFIRMADO` / `NAO_CONFIRMADO` / `FALSO_PELO_Z3`

### F2.3 Execução e comparação
- [ ] Meta gerada × meta genérica × meta sem valores do Z3, 3 vezes cada
- [ ] Tabela de passos, tempo e custo
