# flowz3 — triagem de alarmes do FlowDroid com Z3

## Objetivo

O FlowDroid encontra fluxos de dados sensíveis (*source → sink*) em apps Android, mas
**ignora as condições dos `if`**. Por isso ele aponta vazamentos em caminhos que nunca
executam, e quando o vazamento é real ele não diz **qual entrada** o reproduz.

O projeto resolve isso em duas etapas:

1. **Etapa 1: FlowDroid + Z3 → relatório de análise.**
   Para cada fluxo que o FlowDroid encontra, o flowz3 reconstrói o caminho em Jimple,
   extrai as condições (`if`, `switch`) que precisam valer para o caminho acontecer,
   pergunta ao Z3 se elas são satisfazíveis e grava tudo num JSON:
   - `UNSAT` → o caminho é impossível: o alarme é **falso** e é descartado;
   - `SAT` → o caminho é possível, e o **modelo do Z3** dá valores de entrada que o percorrem;
   - `UNKNOWN` → o Z3 não decidiu (timeout) ou alguma condição não foi traduzida com exatidão;
     o alarme é mantido.

2. **Etapa 2 (planejada): ARTEMIS.**
   Cada fluxo `SAT` vira um caso de teste (passos + meta em linguagem natural, como "digite 11
   no campo nivel e toque em Enviar"); o agente ARTEMIS o executa no emulador e um oráculo
   confirma se o dado da fonte chegou ao sink. Análise em `docs/INTEGRACAO-ARTEMIS.md`.

A etapa 1 é um produto completo por si só. A etapa 2 apenas **consome** o JSON da etapa 1.

## Pipeline

```
APK ──► FlowDroid ──► caminhos source→sink (Jimple)
                          │
                          ▼
                 Extrator de condições  (execução simbólica do caminho → fórmulas)
                          │
                          ▼
                         Z3  ──► SAT + modelo | UNSAT + condições em conflito | UNKNOWN
                          │
                          ▼
                 saida/<app>.json  ──►  visualizador · avaliação · (Etapa 2) casos de teste
```

## Decisões de projeto

| Tema | Decisão | Por quê |
|---|---|---|
| Linguagem | Java 17 | FlowDroid, Soot e a API Java do Z3 rodam no mesmo processo |
| Build | Maven | `pom.xml` declarativo, fácil de ler |
| Taint | FlowDroid 2.15.1 como biblioteca (`soot-infoflow-android`) | dá acesso aos caminhos e ao Jimple |
| Caminhos | `PathReconstructionMode.Precise` | precisa do caminho completo para extrair condições |
| Condições | Extrator **próprio** sobre Soot/Jimple | COVA não é usado (código parado desde 2019) |
| Solver | Z3 via `tools.aqua:z3-turnkey` | traz as bibliotecas nativas, sem instalar Z3 à parte |
| Saída | JSON com Gson | um jar só, serializa `record`; fácil de ler em Python |
| CLI | picocli | gera o `--help` e valida as opções |
| Soundiness | condição não traduzida vira variável livre; laços cortados em *k* voltas; timeout → `UNKNOWN` | o Z3 nunca descarta um alarme real por limitação do extrator |

## Formato da saída (`saida/<app>.json`)

Um JSON por APK, com um item por fluxo do FlowDroid. Exemplo real (`app01-inteiros`, fluxo 2,
resumido):

```json
{
  "id": 2,
  "source": { "metodo": "<...MainActivity: void onClick(android.view.View)>",
              "stmt": "id = virtualinvoke tm#4.<android.telephony.TelephonyManager: java.lang.String getDeviceId()>()",
              "linha": 43 },
  "sink":   { "stmt": "virtualinvoke ...<android.telephony.SmsManager: void sendTextMessage(...)>(\"5554\", null, id, null, null)",
              "linha": 49 },
  "caminho": ["..."],
  "condicoes": [
    { "jimple": "if nivel <= 10", "ramo": "false", "smt": "(not (<= nivel 10))", "situacao": "EXATA", "linha": 45 },
    { "jimple": "if nivel >= 5",  "ramo": "true",  "smt": "(>= nivel 5)",        "situacao": "EXATA", "linha": 46 }
  ],
  "variaveis": { "nivel": "Integer.parseInt(texto do campo campoNivel)" },
  "veredito": "SAT",
  "modelo": { "nivel": "11" },
  "condicoes_em_conflito": [],
  "tempo_ms": { "z3": 1 },
  "caminhos_analisados": 2,
  "analise_completa": true
}
```

O arquivo também traz `ferramentas` (versões), `configuracao` (*k*, timeout, lista de
sources/sinks) e `resumo` (total de SAT, UNSAT e UNKNOWN). Todos os campos estão descritos em
`docs/GUIA-DO-CODIGO.md` (seção 5). Os campos `veredito`, `modelo` e `variaveis` são o contrato
com a etapa 2.

## Como rodar

**Só para ver os resultados**, sem instalar nada além de Docker ou Podman:

```bash
docker run --rm -p 127.0.0.1:8765:8765 docker.io/USUARIO/flowz3:latest   # abra http://localhost:8765/
```

A imagem traz o visualizador com os resultados da release, sem aparelho Android. Os detalhes de cada
sistema e a release com um botão estão em `docs/DEPLOY.md`.

**Para rodar a análise de verdade.** Requisitos: JDK 17, Maven e o Android SDK (para compilar os apps de teste e para a pasta
`platforms`, exigida pelo FlowDroid).

```bash
# 1. compilar os apps de teste
(cd apps-teste && ./gradlew assembleDebug && ./copiar-apks.sh)

# 2. compilar e rodar a ferramenta
mvn -q package
java -jar target/flowz3.jar \
  --apk apks/app01-inteiros.apk \
  --platforms ~/Android/Sdk/platforms \
  --sources-sinks config/SourcesAndSinks.txt \
  --out saida/app01-inteiros.json
```

`--k` (padrão 1) limita as voltas de cada laço; `--timeout` (padrão 5000 ms) limita cada consulta
ao Z3.

O script `flowz3.sh` reúne os usos comuns:

```bash
./flowz3.sh -d 01 05              # app01 e app05, com condições e modelo
./flowz3.sh -v                    # visualizador no navegador (http://localhost:8765/)
./flowz3.sh -v -b ../DroidBench   # visualizador com os apps e a métrica do DroidBench
./flowz3.sh -b ../DroidBench      # mede o DroidBench (continua de onde parou; --do-zero recomeça)
./flowz3.sh --ajuda
```

- **Apps de teste no emulador:** `apps-teste/rodar-apps.sh --ajuda`; roteiro para provocar cada
  vazamento à mão em `apps-teste/COMO-TESTAR.md`.
- **Visualizador** (tela do Android, código e fluxos lado a lado): `docs/VISUALIZADOR.md`.
- **Avaliação nos apps de teste:** `python3 avaliacao/avaliar.py --platforms ~/Android/Sdk/platforms`
  (gera `saida/avaliacao/tabela.md` e `tabela.csv`).
- **Avaliação no DroidBench:** `python3 avaliacao/droidbench.py --droidbench ../DroidBench --platforms ...`
  (gera `saida/droidbench/tabela.md`, `tabela.csv` e `metricas.json`; leva ~10 min do zero).
  Os dois scripts saem com código 1 se algum vazamento real for descartado.

## Avaliação

- **Apps de teste próprios** (`apps-teste/`): 8 apps pequenos em Java, cada um isolando um tipo de
  condição (inteiros, strings, booleanos, interprocedural, laço, condição não traduzível, dois
  caminhos, sem vazamento), com `gabarito.json` escrito à mão. Lista em `FEATURES.md`.
- **DroidBench** (180 apps): FlowDroid sozinho contra flowz3, com precisão, cobertura e F-measure
  por categoria. Nas categorias ao alcance do FlowDroid (124 apps), o flowz3 descartou 4 alarmes
  falsos (categoria UnreachableCode) e nenhum vazamento real: precisão 0,85 → 0,88, cobertura 0,86
  (igual), F-measure 0,85 → 0,87. As categorias fora do alcance do FlowDroid (comunicação entre
  componentes, reflexão, código nativo, carga dinâmica, fluxo implícito) aparecem à parte.
- **Perguntas:** quantos alarmes falsos o Z3 descarta; quantos reais descarta por engano (meta: 0);
  tempo por etapa.
- **Soundiness:** o FlowDroid é incompleto (reflexão, código nativo, fluxo implícito). O flowz3 só
  marca `UNSAT` se a fórmula do caminho for insatisfazível e nada tiver sido cortado.
- A ferramenta é genérica: nada no código depende dos apps de teste.

## Estrutura

```
.
├── README.md, REGRAS.md, FEATURES.md   objetivo, regras de código e roadmap
├── pom.xml, flowz3.sh                  build e atalhos de uso
├── Dockerfile, compose.yaml, docker/   imagem de demonstração (docs/DEPLOY.md)
├── .github/workflows/release.yml       release com um botão (imagem no Docker Hub + Release)
├── config/                SourcesAndSinks.txt do FlowDroid
├── src/main/java/...      cli, flowdroid, condicoes, z3, relatorio e visual (visualizador)
├── src/main/resources/visual/   página do visualizador (HTML, CSS e módulos JS)
├── src/test/java/...      testes (JUnit 5)
├── apps-teste/            apps Android próprios (Gradle, Java), com gabarito.json cada
├── apks/                  APKs compilados (não versionados, ver apks/README.md)
├── avaliacao/             avaliar.py (apps de teste) e droidbench.py (DroidBench)
├── demo/resultados/       cópia versionada dos resultados, mostrada pela imagem (demo/atualizar.sh)
├── docs/                  GUIA-DO-CODIGO.md, VISUALIZADOR.md, INTEGRACAO-ARTEMIS.md, DEPLOY.md
└── saida/                 JSONs e tabelas gerados (não versionados)
```

## Como contribuir

1. Leia `README.md`, `REGRAS.md` e `FEATURES.md`; o funcionamento do código está em
   `docs/GUIA-DO-CODIGO.md`.
2. Escolha a próxima feature não marcada no `FEATURES.md` e trabalhe só nela.
3. Rode `mvn -q test` antes de abrir o PR.
4. Revise o diff e faça você mesmo o `git add`, `commit` e `push`.

## Uso de IA no desenvolvimento

Parte do código, dos testes e da documentação foi escrita com apoio de assistentes de IA
(Claude Code). Esta seção registra como esse apoio foi usado e controlado.

**Papel do assistente.** Implementar features do `FEATURES.md` a partir de um plano aprovado por
uma pessoa, escrever testes e documentação, e explicar as APIs do Soot, do FlowDroid e do Z3. As
decisões de projeto (escopo, regras de soundiness, desenho da avaliação) são das pessoas do projeto.

**Regras.** O assistente segue o mesmo `REGRAS.md` que qualquer pessoa: código didático em
português, Javadoc e comentários nas chamadas do Soot, do FlowDroid e do Z3, dependências só da
lista aprovada, e nenhum resultado inventado (o que não compilou ou não rodou é relatado como tal).

**Controle de versão.** Só pessoas fazem `git add`, `commit`, `push`, branch, tag e merge, depois de
revisar o diff. O `.claude/settings.json` (versionado de propósito) bloqueia esses comandos e o `gh`
no Claude Code; ao fim de cada tarefa o assistente apenas sugere os comandos.

**Verificação.** Toda mudança passa por `mvn -q test` (testes unitários, de integração com os APKs e
snapshot do JSON), pela comparação com os gabaritos dos apps de teste e, nas mudanças de análise,
pela medição no DroidBench com a meta de nenhum vazamento real descartado.

**Configuração para quem contribui.** As regras ficam no arquivo neutro `REGRAS.md`. Cada pessoa
cria localmente o arquivo que o seu assistente lê, apontando para ele; esses arquivos estão no
`.gitignore` e não são versionados.