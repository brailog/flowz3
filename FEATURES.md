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
- [ ] Classe que configura `SetupApplication` com `PathReconstructionMode.Precise`
- [ ] Roda num APK e devolve a lista de fluxos com o caminho em Jimple
- [ ] Teste de integração: `app01` dá 2 fluxos, `app08` dá 0

### F1.2 Caminho → condições de controle
- [ ] Para cada `Unit` do caminho, encontrar os `IfStmt` dos quais ele depende (dominadores / dependência de controle no `UnitGraph`) e o ramo tomado
- [ ] Começar **intraprocedural** (só o método do sink)

### F1.3 Extrator de condições — inteiros
- [ ] `IfStmt` com `==, !=, <, <=, >, >=` sobre `int`/`long` → Z3 `IntExpr`
- [ ] Seguir definições locais para trás até parâmetro, campo ou chamada desconhecida (variável livre com nome legível)
- [ ] `Integer.parseInt(<texto de EditText>)` → variável inteira livre com o nome do campo, quando der para descobrir
- [ ] Condição não traduzível → variável booleana livre + `condicoes_nao_traduzidas`
- [ ] Teste: `app06` nunca dá UNSAT

### F1.4 Z3
- [ ] Conjunção das condições + solver com timeout
- [ ] `SAT/UNSAT/UNKNOWN` e modelo com nomes legíveis
- [ ] Teste: `app01` A → UNSAT, B → SAT

### F1.5 Strings e booleanos
- [ ] `equals`, `length`, `startsWith`, `contains`, `isEmpty` → teoria de strings do Z3
- [ ] `boolean`, `isChecked()`, `&&`, `||`, `!` (que no Jimple viram vários `if`)
- [ ] Teste: `app02` e `app03` batem com o gabarito

### F1.6 Saída JSON
- [ ] `record`s do relatório e serialização no formato do `README.md`
- [ ] `resumo` e tempos por etapa
- [ ] Teste de snapshot do JSON do `app01`

### F1.7 Interprocedural, laços e todos os caminhos
- [ ] Condições nos métodos chamadores ao longo do caminho do FlowDroid
- [ ] Laços cortados em *k*
- [ ] Fluxo só é UNSAT se **todos** os caminhos forem UNSAT
- [ ] Teste: `app04`, `app05`, `app07` batem com o gabarito

### F1.8 Avaliação
- [ ] Script (pode ser Python) que compila `apps-teste/`, roda o JAR em todo `apks/*.apk` e compara com cada `gabarito.json`
- [ ] Tabela: app, fluxos, SAT, UNSAT, UNKNOWN, acertos, **alarmes reais descartados (meta 0)**, tempo

### F1.9 Validação externa (opcional)
- [ ] Rodar em 2 ou 3 APKs do DroidBench (ex.: `GeneralJava/SourceCodeSpecific1`, pasta `EmulatorDetection`), conferindo o gabarito no código-fonte do DroidBench
- [ ] Rodar em 1 app pequeno do F-Droid só para medir tempo e quantos UNKNOWN aparecem

## Etapa 2 — ARTEMIS (plus, só se a etapa 1 estiver pronta)

Os mesmos apps de `apps-teste/` servem aqui, porque têm UI simples e gabarito.

### F2.1 Gerador de metas (Python, pasta `artemis/`)
- [ ] Lê `analise.json`, pega fluxos SAT e gera meta em linguagem natural com os valores do modelo
- [ ] Mapeia variável do modelo → campo da UI (id do `EditText`)

### F2.2 Oráculo
- [ ] Fonte devolve valor-canário (Frida) e logcat/Frida verifica se o canário chega ao sink
- [ ] Veredito final: `CONFIRMADO` / `NAO_CONFIRMADO` / `FALSO_PELO_Z3`

### F2.3 Execução e comparação
- [ ] Meta gerada × meta genérica × meta sem valores do Z3, 3 vezes cada
- [ ] Tabela de passos, tempo e custo
