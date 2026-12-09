# Guia do código do flowz3

Documento para quem vai **manter ou estender** a ferramenta. Explica, peça por peça, o que o
código faz, por que foi feito assim e onde mexer. Leia antes o `README.md` (objetivo),
o `REGRAS.md` (regras) e o `FEATURES.md` (roadmap).

Estado descrito: etapa 1 completa até a **F1.8** (a F1.9, validação externa, é opcional e não foi
feita). 106 testes JUnit (58 deles do visualizador); avaliação nos 8 apps de teste com 13/13
acertos e 0 alarmes reais descartados. Extra: o **visualizador** (fases V1 e V2), descrito em
[`VISUALIZADOR.md`](VISUALIZADOR.md).

---

## Sumário

1. [Visão geral em uma página](#1-visão-geral-em-uma-página)
2. [Exemplo completo: o app01 do começo ao fim](#2-exemplo-completo-o-app01-do-começo-ao-fim)
3. [Fichas das peças](#3-fichas-das-peças) (uma ficha por classe, sempre com os mesmos campos)
4. [Regras de soundiness e como o código as garante](#4-regras-de-soundiness-e-como-o-código-as-garante)
5. [Formato do `analise.json`](#5-formato-do-analisejson)
6. [Testes: o que cada um protege](#6-testes-o-que-cada-um-protege)
7. [Apps de teste e gabaritos](#7-apps-de-teste-e-gabaritos)
8. [Problemas encontrados e como foram resolvidos](#8-problemas-encontrados-e-como-foram-resolvidos)
9. [Limitações conhecidas](#9-limitações-conhecidas)
10. [Como estender (receitas)](#10-como-estender-receitas)
11. [Formulário de entrega de uma feature](#11-formulário-de-entrega-de-uma-feature)
12. [Glossário](#12-glossário)

---

## 1. Visão geral em uma página

```
                 ┌──────────────────────┐
 APK ──────────► │ AnalisadorFlowDroid  │  FlowDroid como biblioteca
                 │ (pacote flowdroid)   │  → fluxos source→sink, cada um com 1+ caminhos de DADOS
                 └──────────┬───────────┘
                            │ List<FluxoTaint>
                            ▼
                 ┌──────────────────────┐
                 │ GeradorDeRelatorio   │  para cada fluxo:
                 │ (pacote relatorio)   │
                 └──────────┬───────────┘
                            ▼
                 ┌──────────────────────────────────────────────────────────────┐
                 │ AnalisadorDeFluxo (pacote condicoes)                          │
                 │  1. divide o caminho de dados em QUADROS (um por método)       │
                 │  2. EnumeradorDeCaminhos: caminhos de EXECUÇÃO em cada quadro  │
                 │     (laços até k voltas)                                       │
                 │  3. ExecutorDeCaminho: execução simbólica de cada combinação   │
                 │     → condições (fórmulas do Z3)                               │
                 │  4. AvaliadorDeCaminho + VerificadorZ3 (pacote z3): veredito   │
                 │  5. agrega: SAT se algum caminho SAT; UNSAT só se todos UNSAT  │
                 │     e nada foi cortado; senão UNKNOWN                          │
                 └──────────┬───────────────────────────────────────────────────┘
                            ▼
                 Relatorio ──► EscritorJson ──► analise.json  ──► (etapa 2: ARTEMIS)
```

| Pacote | Papel | Classes principais |
|---|---|---|
| `cli` | linha de comando (`java -jar target/flowz3.jar`) e o visualizador | `Main`, `VisualizarMain` |
| `flowdroid` | roda o FlowDroid e devolve os fluxos com os caminhos de dados | `AnalisadorFlowDroid`, `FluxoTaint`, `PontoNoCodigo` |
| `condicoes` | execução simbólica: caminhos de execução → condições → veredito por fluxo | `AnalisadorDeFluxo`, `EnumeradorDeCaminhos`, `ExecutorDeCaminho`, `AvaliadorDeExpressoes`, `ChamadasConhecidas` |
| `z3` | conversa com o solver Z3 e aplica as regras do veredito | `VerificadorZ3`, `AvaliadorDeCaminho` |
| `relatorio` | monta e grava o `analise.json` | `GeradorDeRelatorio`, `Relatorio`, `FluxoRelatorio`, `EscritorJson` |
| `visual` | visualizador: página com a tela do aparelho, o código e o trabalho do flowz3 ([VISUALIZADOR.md](VISUALIZADOR.md)) | `ServidorVisual`, `AparelhoAdb`, `TelaAndroid`, `PainelDoApp`, `GrafoDosFluxos`, `SmtLegivel`, `SugestorDeAcoes` |
| `avaliacao/` (Python) | roda tudo nos apps de teste e compara com os gabaritos; mede o DroidBench | `avaliar.py`, `droidbench.py` |

**A ideia central em uma frase:** o FlowDroid diz *por onde o dado passa*; o flowz3 descobre
*quais `if` precisam ser verdadeiros para a execução passar por ali* e pergunta ao Z3 se isso é
possível.

---

## 2. Exemplo completo: o app01 do começo ao fim

Código-fonte (`apps-teste/app01-inteiros/.../MainActivity.java`):

```java
public void onClick(View v) {
    TelephonyManager tm = (TelephonyManager) getSystemService(TELEPHONY_SERVICE);
    String id = tm.getDeviceId();                                   // linha 43: SOURCE
    int nivel = Integer.parseInt(campoNivel.getText().toString());
    if (nivel > 10) {                                               // linha 45
        if (nivel < 5) {                                            // linha 46
            Log.i("FLOWZ3", id);                                    // linha 47: FLUXO A
        }
        SmsManager.getDefault().sendTextMessage("5554", null, id, null, null); // linha 49: FLUXO B
    }
}
```

### Passo 1: FlowDroid (`AnalisadorFlowDroid`)

O FlowDroid encontra 2 fluxos. Para o fluxo A, o **caminho de dados** tem só os comandos que
carregam o dado:

```
[linha 43] id = virtualinvoke tm#4.<TelephonyManager: String getDeviceId()>()
[linha 47] staticinvoke <android.util.Log: int i(String,String)>("FLOWZ3", id)
```

Repare: os `if` **não** aparecem. É por isso que o FlowDroid sozinho não sabe que o fluxo A é
impossível.

### Passo 2: quadros e caminhos de execução (`AnalisadorDeFluxo`, `EnumeradorDeCaminhos`)

Os dois comandos estão em `onClick`, então há um quadro só, com alvos `[linha 43, linha 47]`.
O enumerador faz uma busca em profundidade no grafo de controle de `onClick` e acha os caminhos
que passam pela linha 43 e depois pela 47. Em Jimple (simplificado):

```
id = tm.getDeviceId()
... nivel = parseInt(campoNivel.getText().toString())
if nivel <= 10 goto FIM        ← ramo false (continua)
if nivel >= 5 goto L49         ← ramo false (continua)
Log.i("FLOWZ3", id)            ← alvo atingido
```

Só existe 1 caminho assim.

### Passo 3: execução simbólica (`ExecutorDeCaminho`)

O executor percorre o caminho e mantém um "dicionário" de valores simbólicos:

| comando | efeito |
|---|---|
| `id = tm.getDeviceId()` | `id ↦ variável livre "id"` (retorno de método desconhecido, aproximada) |
| `$r = this.campoNivel` | `$r ↦ Objeto(campo "campoNivel")` |
| `$e = $r.getText()` | `$e ↦ Objeto(texto do campo campoNivel, daTela)` |
| `$s = $e.toString()` | `$s ↦ variável de texto "campoNivel"` (exata: o usuário digita) |
| `nivel = parseInt($s)` | `nivel ↦ variável inteira "nivel"`, origem `Integer.parseInt(texto do campo campoNivel)` |
| `if nivel <= 10` (ramo false) | condição `(not (<= nivel 10))` |
| `if nivel >= 5` (ramo false) | condição `(not (>= nivel 5))` |

### Passo 4: Z3 (`AvaliadorDeCaminho`, `VerificadorZ3`)

O Z3 recebe `¬(nivel ≤ 10) ∧ ¬(nivel ≥ 5) ∧ -2147483648 ≤ nivel ≤ 2147483647` e responde
**UNSAT**. Como esse era o único caminho e nada foi cortado, o fluxo A é **UNSAT**: alarme
provavelmente falso.

Para o fluxo B (linha 49) há 2 caminhos de execução: passando pela linha 47 (exige
`nivel < 5`, **UNSAT**) ou pulando-a (exige `nivel >= 5`). O segundo dá **SAT** com o modelo
`{nivel = 11}`, e a análise para ali: basta um caminho possível. No relatório,
`caminhos_analisados` é 2 e `condicoes` traz as condições do caminho SAT, inclusive a do `if` da
linha 46 (`(>= nivel 5)`), que não importa para o sink mas faz parte desse caminho.

### Passo 5: relatório

```json
{ "id": 1, "veredito": "UNSAT",
  "condicoes": [ { "jimple": "if nivel <= 10", "ramo": "false", "smt": "(not (<= nivel 10))", "situacao": "EXATA", ... },
                 { "jimple": "if nivel >= 5",  "ramo": "false", "smt": "(not (>= nivel 5))",  "situacao": "EXATA", ... } ],
  "variaveis": { "nivel": "Integer.parseInt(texto do campo campoNivel)" }, ... }
```

---

## 3. Fichas das peças

Cada ficha tem os mesmos campos: **Responsabilidade · Entrada · Saída · Como funciona ·
Decisões · Testes**.

### 3.1 `cli/Main`

| Campo | Conteúdo |
|---|---|
| Responsabilidade | Ponto de entrada. Lê as opções, roda o FlowDroid, gera e grava o relatório, imprime um resumo. |
| Entrada | `--apk`, `--platforms` (obrigatórias), `--sources-sinks` (padrão `config/SourcesAndSinks.txt`), `--out` (padrão `saida/analise.json`), `--k` (padrão 1), `--timeout` em ms (padrão 5000). |
| Saída | O JSON em `--out`; na tela, uma linha por fluxo (`fluxo 1  linha 47  UNSAT`) e os tempos. Código de saída: 0 ok, 2 argumentos inválidos, 3 erro de análise ou de gravação. |
| Como funciona | picocli (equivalente ao `argparse`) preenche os campos `@Option`; `call()` valida, mede o tempo do FlowDroid, chama `GeradorDeRelatorio` e `EscritorJson`. |
| Decisões | Único lugar com `System.out` (via `spec.commandLine().getOut()`, para os testes capturarem). `linhaDeComando()` separado do `main` para testar sem `System.exit`. |
| Testes | `MainTest`: `--help` lista as 6 opções; falta de `--apk` falha; APK inexistente dá código 2. |

### 3.2 `flowdroid/AnalisadorFlowDroid`

| Campo | Conteúdo |
|---|---|
| Responsabilidade | Rodar o FlowDroid como biblioteca num APK qualquer e devolver os fluxos. |
| Entrada | APK, pasta de plataformas (`android-NN/android.jar`), arquivo de sources/sinks. |
| Saída | `List<FluxoTaint>`: cada fluxo tem source, sink e **todos** os caminhos de dados entre eles. |
| Como funciona | Monta `InfoflowAndroidConfiguration`, cria `SetupApplication`, registra um `ResultsAvailableHandler` (callback) que converte os resultados usando o ICFG para saber o método de cada comando. Junta caminhos com o mesmo par (source, sink), remove duplicados, ordena e numera. |
| Decisões | `PathReconstructionMode.Precise` (sem isso não há caminho). `CodeEliminationMode.NoCodeElimination` (o FlowDroid apagaria `if`s que ele acha mortos; queremos que o Z3 decida). `setPathAgnosticResults(false)` (senão o FlowDroid guarda só **um** caminho por par e um caminho impossível esconderia um possível, ver app07). Opções do Soot: `keep_line_number` (linhas para o gabarito) e fase `jb` com `use-original-names:true` (nomes do código-fonte: `nivel` em vez de `$i0`). |
| Testes | `AnalisadorFlowDroidTest` (entradas ausentes dão erro claro) e o teste de integração. |

`FluxoTaint(id, source, sink, caminhos)` e `PontoNoCodigo(metodo, stmt)` são `record`s; guardam os
objetos do Soot (não só texto) porque a execução simbólica precisa deles.

### 3.3 `condicoes/AnalisadorDeFluxo` (o orquestrador)

| Campo | Conteúdo |
|---|---|
| Responsabilidade | Decidir o veredito de **um** fluxo considerando todos os caminhos. |
| Entrada | `FluxoTaint`; `VerificadorZ3`; `k`. |
| Saída | `ResultadoDaAnalise(resultado, formula, caminhoDeDados, caminhosAnalisados, completo)`. |
| Como funciona | Para cada caminho de dados: (1) `dividirEmQuadros`: trechos seguidos no mesmo método; um quadro é "chamado pelo anterior" se o último comando do anterior chama o método dele (mesmo nome e tipos de parâmetro). (2) Enumera os caminhos de execução de cada quadro. (3) Percorre todas as combinações (um caminho por quadro) como um odômetro; executa cada combinação com uma `TabelaDeVariaveis` nova; os argumentos da chamada viram os parâmetros do quadro seguinte. (4) O `Agregador` junta os vereditos. |
| Decisões | Regra do veredito: SAT se alguma combinação é SAT (para no primeiro); UNSAT só se todas forem UNSAT **e** nada foi cortado; senão UNKNOWN. Limite de 1000 caminhos por método e 1000 combinações (proteção contra explosão; ultrapassar = incompleto). Quadros sem ligação de chamada (ex.: o dado volta de um método por `return`) são analisados com parâmetros livres e geram uma **lacuna**. Só as variáveis que aparecem nas condições vão para o Z3 e para o relatório. |
| Testes | `AnalisadorDeFluxoTest` (17 cenários: retorno de método do app, recursão, sorteio, if do main sintético do FlowDroid, if aninhado, `||`, laço com k, overflow, multiplicação, dois caminhos de dados, interprocedural, switch, strings, flag, double). |

### 3.4 `condicoes/EnumeradorDeCaminhos`

| Campo | Conteúdo |
|---|---|
| Responsabilidade | Listar os caminhos do grafo de controle de um método que passam pelos alvos, em ordem. |
| Entrada | `UnitGraph`, lista de alvos (comandos do caminho de dados naquele método), `k`, máximo de caminhos. |
| Saída | `Caminhos(lista, completo)`. |
| Como funciona | DFS recursiva com backtracking (em Python: `caminho.append(u)` na ida, `caminho.pop()` na volta) a partir do primeiro comando do método. **Poda**: só segue por comandos de onde ainda dá para chegar ao próximo alvo (calculado com uma busca para trás a partir do alvo). Cada comando pode aparecer no máximo `k + 1` vezes por caminho. |
| Decisões | `k + 1` visitas por comando = no máximo `k` voltas em cada laço. Um caminho cortado por esse limite marca o resultado como incompleto: o enumerador não sabe se havia um caminho possível com mais voltas. |
| Testes | `EnumeradorDeCaminhosTest`: 4 caminhos em dois ifs seguidos; só caminhos que passam pelos alvos; laço com k = 0..3 dá k + 1 caminhos e é sempre incompleto. |

### 3.5 `condicoes/ExecutorDeCaminho`

| Campo | Conteúdo |
|---|---|
| Responsabilidade | Executar simbolicamente um caminho num método. |
| Entrada | método, grafo, lista de comandos, argumentos do chamador (ou `null`). |
| Saída | `Resultado(condicoes, lacunas, argumentos)`; `argumentos` são os valores passados na chamada que termina o caminho (para o quadro seguinte). |
| Como funciona | Para cada comando (menos o último): `IdentityStmt` (`x := @parameter0`) recebe o argumento do chamador ou vira variável livre; `AssignStmt` avalia o lado direito e guarda no `EstadoSimbolico`; `InvokeStmt` só aplica efeitos (apaga o cache de campos se o método é desconhecido); `IfStmt` registra a condição do ramo tomado (o próximo comando do caminho diz qual); `SwitchStmt` registra `chave == case` ou, no default, `chave ≠ todos os cases`. |
| Decisões | Comparação de `boolean` só com `==`/`!=` (no bytecode boolean é 0/1). `cmp a, b` seguido de `if $b <op> 0` vira `a <op> b` (padrão do Jimple para `long`). `cmpl`/`cmpg` (float/double) e comparações de objetos viram **variável booleana livre** (`NAO_TRADUZIDA`), nunca `false`. Um passo que só existe por exceção (aresta para um `catch`) gera lacuna. `if c goto <próximo comando>` não gera condição. |
| Testes | Indiretamente em `AnalisadorDeFluxoTest`. |

### 3.6 `condicoes/AvaliadorDeExpressoes` e `ChamadasConhecidas`

| Campo | Conteúdo |
|---|---|
| Responsabilidade | O "interpretador": dado o estado, o `Valor` simbólico de cada expressão Jimple. |
| Entrada | `Value` do Soot, `EstadoSimbolico`, nome sugerido (nome original do local que recebe o valor). |
| Saída | `Valor`: `Inteiro`, `Booleano`, `Texto`, `Objeto`, `Comparacao` ou `Desconhecido`, sempre com o conjunto de **aproximações**. |
| Como funciona | Constantes viram constantes do Z3. `+`, `-` e `*` por constante são **exatos**, com o overflow do Java: `ajustar` aplica `((v + 2^31) mod 2^32) - 2^31` (ou 64/16/8 bits conforme o tipo; `char` é sem sinal) e o `simplify` do Z3 reduz contas só com números. Conversões entre inteiros são exatas (com corte de bits). Campos: variável livre exata com o nome do campo, repetida enquanto não houver escrita/chamada desconhecida. Chamadas: ver abaixo. |
| `ChamadasConhecidas` | `String`: `length`, `isEmpty`, `equals`/`contentEquals`, `startsWith`, `endsWith`, `contains`, `toString` → teoria de strings (exato). Tela: `campo.getText()` → objeto "da tela"; `.toString()` dele → **texto livre exato com o nome do campo** (ex.: `campoCupom`); `isChecked()`, `getProgress()` etc. sobre um campo → variável livre exata. `Integer.parseInt`/`Long.parseLong`... → inteiro livre exato com a origem do texto. `Random.nextInt(n)` → inteiro livre **exato** com o fato `0 <= r < n` (via `TabelaDeVariaveis.restringir`); `nextInt()`, `nextLong()`, `nextBoolean()` → livre exato. **Método do próprio app** com um único alvo possível → o retorno calculado pelo `ResumidorDeMetodos` (ficha 3.6b). Qualquer outro método → variável livre **aproximada** e apaga o cache de campos. |
| Decisões | Multiplicação entre variáveis, divisão, resto, bits e deslocamentos ficam **aproximados** (não lineares ou com semântica diferente da do Z3). Texto da tela leva o nome do **campo**: é o que a etapa 2 precisa ("digite X em campoCupom") e evita conflito com o número lido do mesmo texto (o dex costuma dar o mesmo nome aos dois registradores). |
| Testes | `AnalisadorDeFluxoTest` (overflow exato, multiplicação aproximada, strings, booleanos, double, sorteio). |

### 3.6b `condicoes/ResumidorDeMetodos` (retorno de métodos do app)

| Campo | Conteúdo |
|---|---|
| Responsabilidade | Calcular o valor que um método **do app** devolve, para `x = 80 + foo()` não virar "x qualquer". |
| Como funciona | 1) Acha o único alvo da chamada: `staticinvoke`/`specialinvoke` → o próprio método; `virtualinvoke`/`interfaceinvoke` → `FastHierarchy.resolveAbstractDispatch` do Soot (implementações possíveis para o tipo da variável); mais de uma → desiste. 2) Enumera **todos** os caminhos do início do método até cada `return` (k voltas por laço, no máximo 32 caminhos). 3) Executa cada caminho com o `ExecutorDeCaminho`, com os argumentos nos parâmetros e os campos já conhecidos de quem chamou. 4) Junta num `ite` do Z3: `ite(cond1, ret1, ite(cond2, ret2, ret3))`. |
| Soundness | Caminho cortado pelo k, caminhos demais, recursão, mais de 3 chamadas aninhadas, método sem código ou valor não representável (double, objeto) → `null`, e vale a variável livre aproximada de antes. Condições aproximadas ou lacunas dentro do método entram nas aproximações do resultado. Depois da chamada o cache de campos é apagado (o método pode tê-los mudado). |
| Testes | `AnalisadorDeFluxoTest`: retorno constante (`80 + foo()` com `foo() = 42`), retorno com `if` dentro do método, recursão (fica UNKNOWN). |

### 3.7 `condicoes/Valor`, `EstadoSimbolico`, `TabelaDeVariaveis`

| Peça | Resumo |
|---|---|
| `Valor` | `sealed interface` com os records de valores simbólicos. Cada um carrega `aproximacoes()`: se uma condição usa um valor com aproximações, ela é `APROXIMADA`. |
| `EstadoSimbolico` | Mapa local → valor e cache de campos. Uma escrita em `x.f` apaga todos os `f` guardados (aliasing); uma chamada desconhecida apaga todos os campos. Assim o estado nunca afirma uma igualdade que pode ser falsa. |
| `TabelaDeVariaveis` | Cria as variáveis livres do Z3 de uma combinação: nome legível e único (`nivel`, `nivel_2`), origem (vai para o relatório) e faixa do tipo Java (`int` entre -2³¹ e 2³¹-1). `restringir` acrescenta fatos (ex.: `0 <= sorteio < 10`). |

### 3.8 `condicoes/CondicaoDeControle`, `CondicaoTraduzida`, `FormulaDoCaminho`, `Situacao`

| Peça | Resumo |
|---|---|
| `CondicaoDeControle(metodo, desvio, ramo)` | Um `if`/`switch` e o ramo tomado (`"true"`, `"false"`, `"case 1,2"`, `"default"`). Lembre: o compilador inverte as condições (`if (nivel > 10)` vira `if nivel <= 10 goto fim`, e o bloco roda no ramo `false`). |
| `CondicaoTraduzida(origem, formula, situacao, motivo)` | A fórmula do Z3 da condição; `smt()` dá o texto SMT-LIB. |
| `Situacao` | `EXATA`, `APROXIMADA` (algum valor virou variável livre e perdeu relação com outros) ou `NAO_TRADUZIDA` (a condição inteira virou booleano livre). |
| `FormulaDoCaminho(condicoes, restricoesDeTipo, variaveis, lacunas)` | Tudo o que vai para o Z3 sobre uma combinação; `paraOZ3()` junta condições e faixas. |

### 3.9 `z3/VerificadorZ3` e `z3/AvaliadorDeCaminho`

| Campo | Conteúdo |
|---|---|
| Responsabilidade | `VerificadorZ3`: dono do `Context` do Z3; verifica uma conjunção com timeout e lê o modelo. `AvaliadorDeCaminho`: transforma a resposta do Z3 no veredito de uma combinação. |
| Regras do `AvaliadorDeCaminho` | Z3 UNSAT → **UNSAT** (variáveis livres nunca criam contradição). Z3 UNKNOWN (timeout) → **UNKNOWN**. Z3 SAT com alguma condição não exata **ou** alguma lacuna → **UNKNOWN** (o SAT da versão aproximada não prova nada: `q = n*n; if (q == -1)` daria SAT com `q` livre e é impossível em Java). Z3 SAT, tudo exato e sem lacunas → **SAT** com o modelo. |
| Núcleo do conflito | As condições do caminho vão com `assertAndTrack` (cada uma com um "crachá" `rastro!i`) e as faixas de tipo vão fixas. No UNSAT, `getUnsatCore()` devolve os crachás das condições que se contradizem (com `core.minimize`), e o relatório grava as posições em `condicoes_em_conflito`. Em Python: `s.assert_and_track(c, 'rastro!0')` e `s.unsat_core()`. |
| Decisões | `VerificadorZ3` é `AutoCloseable` (o `Context` usa memória nativa; o `try (...)` é o `with` do Python). Textos do modelo saem sem aspas (`getString()`). |
| Testes | `Z3VivoTest` (Z3 carrega; UNSAT/SAT; timeout de 1 ms vira UNKNOWN; núcleo do conflito; crachás fora do modelo), `AvaliadorDeCaminhoTest` (as 4 regras, lacunas). |

### 3.9b Dicionário: do Jimple para o Z3 (onde o código "ensina" o Z3)

Cada linha diz o que aparece no Jimple, qual chamada da API Java do Z3 o flowz3 faz e o
equivalente no pacote `z3-solver` do Python. A coluna "Onde" dá a classe e o método (as linhas
mudam com o tempo; procure pelo nome). `ctx` é o `Context` do Z3, criado no `VerificadorZ3`.

**Variáveis livres** (valores que vêm de fora: texto digitado, sorteio, retorno desconhecido)

| Jimple / Java | API Java do Z3 | Python | Onde |
|---|---|---|---|
| `nivel = parseInt(...)` (inteiro) | `ctx.mkIntConst("nivel")` | `Int('nivel')` | `TabelaDeVariaveis` |
| `campoCupom.getText().toString()` | `ctx.mkConst("campoCupom", ctx.getStringSort())` | `String('campoCupom')` | `TabelaDeVariaveis` |
| `caixaVip.isChecked()`, condição não traduzida | `ctx.mkBoolConst("vip")` | `Bool('vip')` | `TabelaDeVariaveis` |
| faixa do tipo `int` | `ctx.mkLe(ctx.mkInt(-2147483648), x)` ∧ `ctx.mkLe(x, ctx.mkInt(2147483647))` | `And(-2**31 <= x, x <= 2**31 - 1)` | `TabelaDeVariaveis` |
| `r.nextInt(30)` | variável nova + fato `0 <= r < 30` (`restringir`) | `r = Int('sorteio'); s.add(0 <= r, r < 30)` | `ChamadasConhecidas.sorteio` |

**Valores e operações** (`AvaliadorDeExpressoes`)

| Jimple / Java | API Java do Z3 | Python |
|---|---|---|
| constante `10`, `"VIP"` | `ctx.mkInt(10)`, `ctx.mkString("VIP")` | `IntVal(10)`, `StringVal("VIP")` |
| `a + b`, `a - b`, `a * b` | `ctx.mkAdd`, `ctx.mkSub`, `ctx.mkMul` | `a + b`, `a - b`, `a * b` |
| overflow do `int` (método `ajustar`) | `mkSub(mkMod(mkAdd(v, 2^31), 2^32), 2^31)` | `(v + 2**31) % 2**32 - 2**31` |
| `-a` | `ctx.mkUnaryMinus(a)` | `-a` |
| `p & q`, `p \| q`, `p ^ q` (booleanos) | `ctx.mkAnd`, `ctx.mkOr`, `ctx.mkXor` | `And(p, q)`, `Or(p, q)`, `Xor(p, q)` |
| `boolean` usado como `int` (0/1) | `ctx.mkITE(b, ctx.mkInt(1), ctx.mkInt(0))` | `If(b, 1, 0)` |
| método do app (`foo()` com `if` dentro) | `ctx.mkITE(cond, ret1, ret2)` | `If(cond, ret1, ret2)` (`ResumidorDeMetodos`) |

**Chamadas conhecidas de `String`** (`ChamadasConhecidas.metodoDeString`)

| Java | API Java do Z3 | Python |
|---|---|---|
| `s.length()` | `ctx.mkLength(s)` | `Length(s)` |
| `s.isEmpty()` | `ctx.mkEq(ctx.mkLength(s), ctx.mkInt(0))` | `Length(s) == 0` |
| `s.equals(t)` | `ctx.mkEq(s, t)` | `s == t` |
| `s.startsWith(t)` | `ctx.mkPrefixOf(t, s)` (t é prefixo de s) | `PrefixOf(t, s)` |
| `s.endsWith(t)` | `ctx.mkSuffixOf(t, s)` | `SuffixOf(t, s)` |
| `s.contains(t)` | `ctx.mkContains(s, t)` | `Contains(s, t)` |

**Condições** (`ExecutorDeCaminho.condicaoDoIf` e `operador`)

| Jimple | API Java do Z3 | Python |
|---|---|---|
| `if a == b` / `if a != b` | `ctx.mkEq(a, b)` / `ctx.mkNot(ctx.mkEq(a, b))` | `a == b` / `a != b` |
| `if a < b`, `<=`, `>`, `>=` | `ctx.mkLt`, `ctx.mkLe`, `ctx.mkGt`, `ctx.mkGe` | `a < b`, `a <= b`, ... |
| caminho segue o ramo **falso** do `if` | `ctx.mkNot(comparacao)` | `Not(c)` |
| `switch(x)` no `case 1, 2` | `ctx.mkOr(mkEq(x, 1), mkEq(x, 2))` | `Or(x == 1, x == 2)` |
| `switch(x)` no `default` | `ctx.mkAnd(mkNot(mkEq(x, 1)), ...)` | `And(x != 1, ...)` |
| `cmpl`/`cmpg` (float/double), objetos | `ctx.mkBoolConst(...)` livre, situação `NAO_TRADUZIDA` | `Bool('nao_traduzida_linhaN')` |

Lembre que o compilador inverte o `if`: `if (nivel > 10) {...}` vira `if nivel <= 10 goto fim`, e o
bloco roda no ramo **falso**. Por isso o JSON do app01 mostra `(not (<= nivel 10))`.

**A pergunta ao Z3** (`VerificadorZ3.verificar`)

| Passo | API Java do Z3 | Python |
|---|---|---|
| criar o solver com timeout | `Solver s = ctx.mkSolver(); Params p = ctx.mkParams(); p.add("timeout", 5000); s.setParameters(p)` | `s = Solver(); s.set("timeout", 5000)` |
| condição com "crachá" (para o núcleo) | `s.assertAndTrack(c, ctx.mkBoolConst("rastro!0"))` | `s.assert_and_track(c, 'rastro!0')` |
| faixas de tipo (sem crachá) | `s.add(faixa)` | `s.add(faixa)` |
| perguntar | `Status st = s.check()` → `SATISFIABLE` / `UNSATISFIABLE` / `UNKNOWN` | `s.check()` → `sat` / `unsat` / `unknown` |
| exemplo de entrada (SAT) | `s.getModel().eval(x, true)` | `s.model()[x]` |
| quais condições brigam (UNSAT) | `s.getUnsatCore()` | `s.unsat_core()` |
| por que desistiu (UNKNOWN) | `s.getReasonUnknown()` (ex.: `"timeout"`) | `s.reason_unknown()` |

Para ver a consulta do app01 em Python (mesmas fórmulas do JSON):

```python
from z3 import Int, Solver, Not, And
nivel = Int('nivel')
s = Solver()
s.add(And(-2**31 <= nivel, nivel <= 2**31 - 1))        # faixa do int
s.assert_and_track(Not(nivel <= 10), 'rastro!0')       # linha 45, ramo false
s.assert_and_track(Not(nivel >= 5), 'rastro!1')        # linha 46, ramo false
print(s.check(), s.unsat_core())                       # unsat [rastro!0, rastro!1]
```

### 3.10 `relatorio/*`

| Peça | Resumo |
|---|---|
| `GeradorDeRelatorio` | Para cada fluxo chama o `AnalisadorDeFluxo`, monta o `FluxoRelatorio`, soma os tempos (`flowdroid`, `caminhos`, `z3`, `total`) e o `resumo`. |
| `Relatorio`, `FluxoRelatorio` | Records que espelham o JSON; componentes em `camelCase` viram chaves `snake_case`. |
| `EscritorJson` | Gson com `LOWER_CASE_WITH_UNDERSCORES`, `prettyPrinting` e sem escapar `<`, `>`, `=` (Jimple legível). Cria as pastas que faltarem. |
| `Versoes` | `flowz3` e `flowdroid` vêm de `flowz3.properties`, preenchido pelo Maven (*resource filtering*); `z3` vem da biblioteca em tempo de execução. |

### 3.11 Scripts de uso: `flowz3.sh` e `apps-teste/rodar-apps.sh`

| Script | Para quê | Exemplos |
|---|---|---|
| `flowz3.sh` (raiz) | Roda o JAR em um ou mais APKs com parâmetros e mostra o resultado. Usa o `k` do gabarito de cada app se `-k` não for dado. `-d` imprime condições, variáveis, modelo e motivo a partir do JSON; `-g` chama o `avaliar.py`; `-c` recompila apps e ferramenta; `-v` sobe o visualizador (analisa antes os APKs sem JSON); `-b PASTA` chama o `droidbench.py`; `-v -b PASTA` sobe o visualizador com os apps e a métrica do DroidBench. | `./flowz3.sh -d 01`, `./flowz3.sh -k 3 app05`, `./flowz3.sh -g`, `./flowz3.sh -v`, `./flowz3.sh -b ../DroidBench` |
| `apps-teste/rodar-apps.sh` | Cria/inicia o emulador `flowz3-api28` (Android 9) **sem janela** (`-no-window -gpu swangle_indirect`, via `setsid`; o `host` derrubava o emulador nesta máquina) ou usa o celular conectado; compila, instala (`adb install -r`, com `-g` no emulador) e abre os apps; mostra a tela com o **scrcpy**; `--logcat` mostra o log `FLOWZ3`; `--sms` lista os SMS enviados (lê o banco com `adb root`, só no emulador); `--monitorar` mostra ao vivo cada `Log.i FLOWZ3` e cada SMS, marcando VAZAMENTO quando contém o IMEI. Passo a passo por app em `apps-teste/COMO-TESTAR.md`. | `--criar-emulador`, `--emulador 01`, `--monitorar`, `--sms`, `--espelhar`, `--janela`, `--parar-emulador` |

### 3.12 `avaliacao/avaliar.py`

| Campo | Conteúdo |
|---|---|
| Responsabilidade | Avaliação de ponta a ponta (F1.8). |
| Como funciona | Compila `apps-teste/` (`gradlew assembleDebug` + `copiar-apks.sh`), gera o JAR se faltar, roda o JAR em cada `apks/*.apk` com o `k` do gabarito, compara por `linha_sink`. |
| Saída | Tabela na tela, `saida/avaliacao/tabela.md`, `tabela.csv` e um JSON por app. Código de saída 0 (tudo certo), 1 (**alarme real descartado**), 2 (outra divergência). |
| Opções | `--platforms` (obrigatória), `--sem-compilar`, `--saida`. |

### 3.12b `avaliacao/droidbench.py`

| Campo | Conteúdo |
|---|---|
| Responsabilidade | Métrica no DroidBench (F1.9): FlowDroid sozinho contra flowz3. |
| Gabarito | Do próprio DroidBench: `@number_of_leaks N` no Javadoc (por app) e o comentário em cada sink (`//sink, leak`, `//sink, no leak`, `// unreachable sink`). Num app com N = 0, **todos** os sinks contam como "não vaza", mesmo os comentados `//sink, leak` (em Aliasing/FlowSensitivity1, Callbacks/MultiHandlers1, Callbacks/Unregister1 e GeneralJava/Exceptions3, a descrição e o código mostram que nada vaza; o comentário marca o sink que uma análise imprecisa acusaria). Um sink marcado só com `// sink` num app sem outros rótulos e com exatamente N sinks conta como "vaza"; senão fica "sem gabarito". |
| Métrica por app | FlowDroid = todos os fluxos; flowz3 = fluxos SAT ou UNKNOWN. TP = min(achados, N), FP = sobra, FN = falta; daí precisão, cobertura e F1 por categoria. |
| Métrica por sink | Cada sink em que **todos** os fluxos deram UNSAT é um descarte. O descarte é certo se o comentário diz "não vaza" e errado se diz "vaza" (vazamento real descartado: meta 0). O alarme casa com o comentário pela classe → arquivo e pela linha (até 2 linhas de distância); se não achar, pelo nome do método chamado (alguns APKs do DroidBench foram compilados de uma versão do fonte com as linhas deslocadas). |
| Fora do alcance | ICC, entre apps, reflexão, nativo, carga dinâmica e fluxos implícitos aparecem na tabela, mas fora do "total no alcance". |
| Saída | `saida/droidbench/` com um JSON por APK, `tabela.md` (com a lista de avisos), `tabela.csv` e `metricas.json` (a mesma tabela com P/C/F1 já calculados, `null` quando a conta é 0/0, mais o resultado de cada app: gabarito dos sinks, situação de cada ferramenta e descartes), que o visualizador mostra (`./flowz3.sh -v -b PASTA`). Código de saída 1 se algum vazamento real foi descartado. |
| Opções | `--droidbench` e `--platforms` (obrigatórias), `--categoria` (repetível), `--reaproveitar` (pula o APK cujo JSON é mais novo que o JAR: continua uma rodada interrompida; o `./flowz3.sh -b` usa por padrão), `--limpar` (apaga só os arquivos que o script gera, antes de rodar; `./flowz3.sh -b PASTA --do-zero`), `--k`, `--limite` (s por APK, padrão 300), `--saida`. No terminal, enquanto cada APK roda, uma linha animada mostra a barra de progresso geral, um spinner, o tempo do APK e o tempo total (classe `Carregando`: uma thread redesenha a linha com `\r`); no fim fica uma linha fixa com ✓/✗ e o tempo. Num log ou pipe não há animação: o nome sai antes de rodar. Ctrl+C sai sem traceback e mantém os JSONs prontos. |

### 3.13 Visualizador (`cli/VisualizarMain` e pacote `visual`)

Página web local (`./flowz3.sh -v` → `http://localhost:8765/`) com três colunas: a tela do aparelho
(capturas via adb, com toque, arrastar, texto e teclas), o código do app com as linhas coloridas pelo
veredito, e o grafo dos fluxos com os cartões do flowz3 (condições em notação Java, variáveis, modelo e próxima ação). Não
usa dependência nova: o servidor é o `com.sun.net.httpserver` do JDK, e a página é HTML/JS/CSS puro
em `src/main/resources/visual/` (módulos ES; a tela vem como vídeo h264 do scrcpy, com capturas PNG de
reserva). As fichas de cada classe, a API e as próximas fases (V3 e V4) estão
em [`VISUALIZADOR.md`](VISUALIZADOR.md).

---

## 4. Regras de soundiness e como o código as garante

"Sound" aqui quer dizer: **a ferramenta nunca marca como impossível (UNSAT) um vazamento que
pode acontecer**. Errar para o lado de SAT/UNKNOWN é aceitável; errar para UNSAT não.

| Regra (REGRAS.md) | Onde está no código |
|---|---|
| Condição não traduzível vira variável **livre**, nunca `false` | `ExecutorDeCaminho.condicaoDoIf` / `condicaoDoSwitch` criam `nao_traduzida_linhaN` |
| Valor que não sabemos calcular vira variável livre | `AvaliadorDeExpressoes.novo`, `ChamadasConhecidas.desconhecido` |
| `int` do Java tem overflow; `Int` do Z3 não | `AvaliadorDeExpressoes.ajustar` (mod 2^bits); multiplicação entre variáveis fica aproximada |
| Laços desenrolados até k; corte não pode virar UNSAT | `EnumeradorDeCaminhos` (`completo = false`) + `Agregador.resultado` |
| UNSAT só se **todos** os caminhos forem UNSAT | `AnalisadorDeFluxo.Agregador`; `setPathAgnosticResults(false)` no FlowDroid |
| Timeout do Z3 → UNKNOWN | `VerificadorZ3` (parâmetro `timeout`) |
| Erro não some em silêncio | motivos em `motivo`, `lacunas`, `condicoes_nao_traduzidas`; avisos no log |

E no sentido oposto, para que um **SAT** seja confiável para a etapa 2: SAT exige todas as
condições exatas e nenhuma lacuna (`AvaliadorDeCaminho.depoisDeSat`).

---

## 5. Formato do `analise.json`

```json
{
  "apk": "app01-inteiros.apk",
  "ferramentas": { "flowz3": "0.1.0-SNAPSHOT", "flowdroid": "2.15.1", "z3": "5.3.3.0" },
  "configuracao": { "k": 1, "timeout_ms": 5000, "sources_sinks": "config/SourcesAndSinks.txt",
                    "taint_wrapper": "EasyTaintWrapper (lista padrão do FlowDroid)" },
  "fluxos": [
    {
      "id": 2,
      "source": { "metodo": "<...: void onClick(android.view.View)>", "stmt": "id = ...getDeviceId()", "linha": 43 },
      "sink":   { "metodo": "<...: void onClick(android.view.View)>", "stmt": "...sendTextMessage(...)", "linha": 49 },
      "caminho": [ "id = ...", "...sendTextMessage(...)" ],
      "condicoes": [ { "jimple": "if nivel <= 10", "ramo": "false", "smt": "(not (<= nivel 10))",
                       "situacao": "EXATA", "linha": 45, "motivo": "", "metodo": "<...: void onClick(android.view.View)>" },
                     { "jimple": "if nivel >= 5", "ramo": "true", "smt": "(>= nivel 5)",
                       "situacao": "EXATA", "linha": 46, "motivo": "", "metodo": "<...: void onClick(android.view.View)>" } ],
      "condicoes_nao_traduzidas": [],
      "lacunas": [],
      "variaveis": { "nivel": "Integer.parseInt(texto do campo campoNivel)" },
      "veredito": "SAT",
      "modelo": { "nivel": "11" },
      "condicoes_em_conflito": [],
      "motivo": "",
      "tempo_ms": { "z3": 5 },
      "caminhos_de_dados": 1,
      "caminhos_analisados": 2,
      "analise_completa": true
    }
  ],
  "resumo": { "total": 2, "sat": 1, "unsat": 1, "unknown": 0 },
  "tempos_ms": { "flowdroid": 880, "caminhos": 142, "z3": 11, "total": 1033 }
}
```

| Campo | Significado |
|---|---|
| `condicoes` | Condições do caminho que **decidiu** o veredito (o SAT, ou o primeiro UNKNOWN, ou o primeiro UNSAT). Lista todos os desvios do caminho, inclusive os que não importam para o sink. |
| `condicoes[].metodo` | Método (assinatura Soot) que contém o `if`: diz em qual classe/arquivo está a `linha`. Usado pelo visualizador. |
| `variaveis` | Variável do Z3 → origem. Para a etapa 2, "texto do campo X" diz onde digitar. |
| `modelo` | Só em SAT. Valores como texto (`"11"`, `"VIPACB"`, `"true"`). |
| `condicoes_em_conflito` | Só em UNSAT: posições em `condicoes` das condições que se contradizem (núcleo do Z3). No fluxo A do app01, `[0, 1]` (`nivel > 10` e `nivel < 5`). O visualizador usa isso para cortar o grafo no ponto impossível. |
| `motivo` | Em UNKNOWN, por quê (condição aproximada, lacuna, corte por k, timeout). |
| `analise_completa` | `false` se algo foi cortado (laço > k voltas, caminhos demais). |

**Contrato com a etapa 2:** `veredito` e `modelo` (e `variaveis`, para mapear valor → campo).

---

## 6. Testes: o que cada um protege

| Teste | Protege |
|---|---|
| `Z3VivoTest` (6) | Z3 e bibliotecas nativas carregam; SAT/UNSAT básicos; timeout vira UNKNOWN; núcleo do conflito. |
| `AvaliadorDeCaminhoTest` (7) | As regras SAT/UNSAT/UNKNOWN com aproximação, não tradução e lacunas. |
| `EnumeradorDeCaminhosTest` (3) | Contagem de caminhos, ordem dos alvos, corte por k. |
| `AnalisadorDeFluxoTest` (17) | A execução simbólica inteira com Jimple montado à mão (sem APK). |
| `AnalisadorFlowDroidTest` (2) | Erros claros para entradas ausentes. |
| `FlowDroidIntegracaoTest` (8, um por app) | Ferramenta inteira contra cada `gabarito.json`: mesmos fluxos, veredito aceito, variáveis do modelo, `vereditos_por_k`, e mensagem própria para "vazamento real perdido". **Pulado** se faltar APK ou SDK. |
| `RelatorioSnapshotTest` (2) | O JSON do app01 não muda sem querer (tempos ignorados). |
| `MainTest` (3) | CLI. |
| `SmtLegivelTest` (22) | SMT → notação Java, com todos os formatos que aparecem nos JSONs dos apps (let, booleanos do Jimple, strings, `ite` → `c ? a : b`). |
| `SugestorDeAcoesTest` (6) | Modelo do Z3 → "Digite/Marque/Ajuste" a partir da origem das variáveis. |
| `PainelECatalogoTest` (5) | Junção APK + código + JSON pelo nome; classe de cada linha; explicação do veredito. |
| `GrafoDosFluxosTest` (7) | Grafo dos fluxos (nós fundidos entre fluxos, arestas de dado/controle/uso, corte no ponto impossível) e rótulos curtos de Jimple. |
| `ServidorVisualTest` (6) | API HTTP de verdade com aparelho falso: página, quadros PNG, ações, pedidos ruins (400/404/415) e Host estranho (403). |
| `ComandoExternoTest` (5) | Chamada de programas externos (adb): saída, entrada fechada, código de erro, tempo esgotado. |
| `UtilitariosVisuaisTest` (7) | Texto para o `input text`, cabeçalho PNG, escolha do aparelho no `adb devices`, versões do build-tools. |

`MetodoDeTeste` (só em testes) monta métodos Jimple à mão: `add`, `local`, `atribuir`, `se`,
`irPara`, `lerCampo`, `chamarString`, `chamar`, `escolher`, `nop` (marcador), `retornar`.

**Atualizar o snapshot** depois de mudar o JSON de propósito:

```bash
mvn -q test -Dtest=RelatorioSnapshotTest -Dflowz3.atualizarSnapshots=true
```

**Testes de mutação feitos à mão** durante o desenvolvimento (o bug foi inserido de propósito,
o teste falhou, o código foi restaurado): condição não traduzida → `false`; avaliador ignorando
condições; `equals` sem tradução; UNSAT mesmo com caminho cortado; só o primeiro caminho do
FlowDroid. Este último só é pego pelo teste unitário `doisCaminhosDeDadosBastaUmPossivel` (no
app07 o primeiro caminho devolvido já é o possível).

---

## 7. Apps de teste e gabaritos

| App | Testa | Esperado |
|---|---|---|
| `app01-inteiros` | `int` de `parseInt` | A UNSAT, B SAT (`nivel > 10`) |
| `app02-strings` | `length`, `startsWith`, `equals` | A SAT (`campoCupom = "VIP..."`), B UNSAT |
| `app03-booleanos` | `isChecked`, flag, `&&`, `!`, `\|\|` | A SAT, B UNSAT, C SAT |
| `app04-interprocedural` | condição no chamador, sink no auxiliar | A UNSAT, B SAT (`x > 100`) |
| `app05-laco` | contador em laço | UNKNOWN com k < 3; SAT com k = 3 (`limite = 3`) |
| `app06-nao-traduzivel` | double, overflow com `*` | UNKNOWN (nunca UNSAT) |
| `app07-dois-caminhos` | dois caminhos de dados | SAT |
| `app08-sem-vazamento` | controle negativo | nenhum fluxo |

Campos do `gabarito.json`: `nome`, `source`, `sink`, `linha_sink`, `veredito`; opcionais
`vereditos_aceitos`, `modelo_exemplo` (compara só os **nomes** das variáveis), `condicoes`
(documentação, não comparado), `motivo`, `k` (no topo) e `vereditos_por_k`.

---

## 8. Problemas encontrados e como foram resolvidos

| Problema | Sintoma | Solução |
|---|---|---|
| Linhas `-1` | Soot descarta linhas do dex | `keep_line_number` |
| Nomes `$i0` | Soot descarta nomes | fase `jb`: `use-original-names:true` |
| FlowDroid guardava só 1 caminho por par | um caminho impossível podia esconder um possível (app07) | `setPathAgnosticResults(false)` |
| `app08` "passava" sem fonte | o compilador apagou a variável sobrescrita; FlowDroid: "No sources found" | app08 refeito: a fonte é lida e usada só numa condição |
| Locais fora da lista do corpo (`$u-1#10`) | `ArrayIndexOutOfBounds` no `SimpleLocalDefs` (ou definições erradas em silêncio) | contornado na F1.5; a execução simbólica atual não usa `SimpleLocalDefs`, então o problema deixou de existir |
| Concatenação `"x" + id` perdia o fluxo | FlowDroid sem *taint wrapper* (resumos de biblioteca) | F1.9: `EasyTaintWrapper.getDefault()` (lista que vem no jar do FlowDroid, sem dependência nova) |
| Alarmes falsos de código inalcançável ficavam UNKNOWN (DroidBench UnreachableCode) | `foo()` (sempre 42) e `Random.nextInt(10)` viravam variáveis livres | `ResumidorDeMetodos` (retorno de métodos do app) e faixa `0 <= r < n` no sorteio: os 4 viram UNSAT |
| Vazamento real entre callbacks dava UNSAT (DroidBench `ActivityEventSequence1`, `ActivityLifecycle2`) | o main sintético do FlowDroid escreve `$i0 = 0; if $i0 == 0 ...` só para ter ramos; levar o `0` ao pé da letra tornava o outro ramo "impossível" | `if` da classe `dummyMainClass` vira booleana livre `escolha_do_android` (EXATA) |
| `nivel_2` no modelo | texto e número com o mesmo nome no dex | texto da tela leva o nome do campo |
| Variáveis inúteis no modelo (`i` de `Log.i`) | toda variável criada ia para o Z3 | só variáveis usadas nas condições vão para o Z3; `foo(x);` não cria variável |

**Histórico de projeto:** as F1.2–F1.5 usavam dominadores + definições que alcançam (cada `if`
que "guarda" o sink). Isso não comportava "laços em k" nem "todos os caminhos", e perdia o `||`.
Na F1.7 o motor foi trocado por **execução simbólica limitada**; as classes antigas
(`DependenciaDeControle`, `TradutorDeCondicoes`, `Resolvedor*`...) foram removidas e o
conhecimento delas (strings, booleanos, tela, `parseInt`) foi para `AvaliadorDeExpressoes` e
`ChamadasConhecidas`.

---

## 9. Limitações conhecidas

1. ***Taint wrapper* simples.** Usamos o `EasyTaintWrapper` (lista de regras "o retorno fica
   contaminado se o objeto estiver"). Os resumos completos (`soot-infoflow-summaries`) são mais
   precisos, mas são uma dependência nova (precisaria de justificativa).
2. **Ligação de retorno não modelada no caminho de dados.** Se o *dado* volta de um método por
   `return` (quadro "não chamado pelo anterior"), os parâmetros ficam livres e o SAT vira UNKNOWN
   (lacuna). O *valor* de retorno de métodos do app usado em condições já é calculado
   (`ResumidorDeMetodos`), mas só com um alvo possível, até 32 caminhos e sem recursão.
3. **Explosão de caminhos.** Métodos grandes com muitos `if` podem passar de 1000 caminhos →
   UNKNOWN. A busca já poda o que não alcança o alvo.
4. **Campos e objetos.** O cache de campos é conservador (qualquer chamada desconhecida o apaga).
   Objetos (exceto `null` com `null`) não são comparados.
5. **`parseInt` não liga o número ao texto.** `s.length() == 1 && parseInt(s) > 100` dá SAT,
   embora seja impossível. Não é unsound (não perde vazamento), só impreciso.
6. **Texto do modelo** pode ter caracteres não digitáveis (o Z3 escolhe qualquer string válida).
7. **Callbacks e ciclo de vida.** O primeiro quadro (ex.: `onClick`) começa do início do método,
   com parâmetros e campos livres; não se modela o que aconteceu antes (ex.: `onCreate`).
8. **Precisa de APK com informação de depuração** para nomes legíveis e linhas; sem ela, a
   análise funciona, mas com nomes `$i0` e linhas `-1` (o gabarito por linha não serve).

---

## 10. Como estender (receitas)

**Novo método de `String` (ex.: `indexOf`):** em `ChamadasConhecidas.metodoDeString`, adicione um
`case` usando a API de sequências do Z3 (`ctx.mkIndexOf(...)`); devolva `Inteiro`/`Booleano`
com `Valor.juntar(...)` das aproximações. Teste em `AnalisadorDeFluxoTest` com `chamarString`.

**Nova leitura de tela (ex.: `getSelectedItem`):** acrescente o nome em
`EntradasDaInterface.GETTERS`. Só vale para getters sem argumentos chamados sobre um campo.

**Nova operação aritmética exata:** em `AvaliadorDeExpressoes.aritmetica`. Cuidado com a
semântica do Java (divisão trunca para zero; o `div` do Z3 não). Sempre passe o resultado por
`ajustar(...)` para reproduzir o overflow.

**Novo app de teste:** copie um app de `apps-teste/`, troque `namespace`/pacote, adicione o
`include` em `settings.gradle`, escreva a `MainActivity` com o comentário `// FLUXO X: esperado ...`
na linha do sink, escreva o `gabarito.json` com as linhas reais. O teste de integração e o
`avaliar.py` o encontram sozinhos.

**Mudar o JSON:** mude os records em `relatorio/`, o `GeradorDeRelatorio`, e atualize o snapshot
(seção 6). Avise quem mantém a etapa 2: é o contrato. Confira também o `PainelDoApp` do
visualizador, que lê o JSON.

**Nova origem de variável de tela (para a "próxima ação" do visualizador):** se o extrator passar a
escrever uma origem nova em `variaveis`, acrescente a regra em `SugestorDeAcoes` e um caso em
`SugestorDeAcoesTest`. Nova função SMT a mostrar em Java: um `case` em `SmtLegivel.escrever`.

---

## 11. Formulário de entrega de uma feature

Copie e preencha na descrição do PR:

```markdown
### Feature: F1.__ — <nome>

- [ ] Li README.md, REGRAS.md e FEATURES.md
- [ ] Trabalhei só nesta feature
- [ ] Código e comentários em português; métodos públicos com Javadoc
- [ ] Trechos com API do Soot/FlowDroid/Z3 comentados (com comparação com Python quando ajuda)
- [ ] Nada em src/main menciona os apps de teste
- [ ] Soundiness: o que não sei traduzir vira variável livre (nunca false); corte → UNKNOWN
- [ ] Testes unitários das classes novas
- [ ] App de teste novo (se a feature pedir) com gabarito.json
- [ ] `mvn -q test` passou: __ testes, 0 falhas
- [ ] `python3 avaliacao/avaliar.py --platforms ...`: __/__ acertos, 0 alarmes reais descartados
- [ ] Snapshot atualizado (só se o JSON mudou de propósito)
- [ ] Caixas marcadas no FEATURES.md

Decisões e limitações:
- ...
```

---

## 12. Glossário

| Termo | Significado |
|---|---|
| **Source / Sink** | Onde o dado sensível nasce (ex.: `getDeviceId`) / onde ele vaza (ex.: `Log.i`). |
| **Taint** | "Marca" que o FlowDroid põe no dado sensível e segue pelo programa. |
| **Jimple** | Representação intermediária do Soot: código de três endereços, tipado, parecido com "assembly legível" de Java. |
| **Unit / Stmt** | Um comando Jimple. |
| **CFG / UnitGraph** | Grafo de fluxo de controle: comandos e quem pode vir depois de quem. `ExceptionalUnitGraph` inclui os desvios para `catch`. |
| **Caminho de dados** | Comandos por onde o dado passa (o que o FlowDroid entrega). |
| **Caminho de execução** | Sequência de comandos que a execução percorre (inclui os `if`). |
| **Quadro** | Trecho do caminho de dados dentro de um método. |
| **Execução simbólica** | Executar o programa com valores simbólicos (fórmulas) em vez de concretos, acumulando as condições dos desvios. |
| **SAT / UNSAT / UNKNOWN** | O Z3 achou valores que satisfazem / provou que não existem / não decidiu. |
| **Modelo** | Os valores que o Z3 encontrou num SAT. |
| **Variável livre** | Variável do Z3 sem restrição: o Z3 pode escolher qualquer valor. |
| **k** | Número máximo de voltas de cada laço na análise. |
| **Lacuna** | Motivo pelo qual podem faltar condições (ex.: retorno de método não modelado); impede SAT, não afeta UNSAT. |
| **Soundiness** | Aqui: nunca descartar (UNSAT) um vazamento real. |
