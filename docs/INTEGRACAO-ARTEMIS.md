# Integração com o ARTEMIS (Etapa 2): análise

Estado: **análise e proposta**, nada implementado. Base: leitura do código e da documentação do
ARTEMIS (`google/artemis`, Apache-2.0) numa cópia local em `../artemis`, sem instalar nem rodar.
Os passos previstos estão em `FEATURES.md` (Etapa 2); este documento detalha como fazê-los.

**Resumo.** O flowz3 e o ARTEMIS se completam. O flowz3 sabe **o que** digitar para o dado vazar
(o modelo do Z3), mas não sabe andar pela tela. O ARTEMIS anda pela tela como uma pessoa, mas não
sabe o que digitar. A integração é: transformar o JSON do flowz3 em **casos de teste** (passos +
uma meta em texto), deixar o ARTEMIS executar e decidir com um **oráculo nosso** se o dado vazou.

---

## 1. O que é o ARTEMIS

| Ponto | Como é |
|---|---|
| O que faz | Agente de LLM que usa o Android a partir de uma **meta em linguagem natural**: lê a tela (árvore de acessibilidade + captura) e toca, digita, rola. Diz ter 99%+ no benchmark AndroidWorld. |
| Requisito | **Chave de API** de um modelo (Gemini, OpenAI ou Anthropic, no `.env` dele). Cada execução custa tokens e **não é determinística**. Python 3.12+ com `uv`. |
| Entradas | CLI `artemis run "<meta>"`; SDK Python `artemis-client` (`await client.run(meta)` → `TaskResult` com `status`, `output`, `error`, `turns`, `trace_id`); servidor MCP (para IDEs); console web (porta 8000). |
| Opções úteis da CLI | `--app-path X.apk` (instala antes), `--locked-app <pacote>` (prende o agente ao app), `--device-serial emulator-5554`, `--profile flash\|pro`, `--verification-level`, `--standalone` (sem o daemon). |
| Perfis | **Flash**: um modelo só, observa e age, ~3 a 5 s por passo. **Pro**: planejador + operador + verificador; o plano tem itens `verify`/`assert`, e o `run_outcome.json` conta testes `passed`/`failed`/`inconclusive`; o rastro termina em `_PASS`, `_TESTFAIL` ou `_FAIL`. |
| No aparelho | Instala um "Accessibility Helper" (minSdk 24: funciona no nosso emulador API 28) e usa adb e scrcpy, como o visualizador. Trava o aparelho por tarefa (uma tarefa por vez). |

---

## 2. O contrato: o que o flowz3 já entrega

Não existe um JSON separado do FlowDroid nem um arquivo separado do Z3: o flowz3 grava **um JSON
por APK** em `saida/<app>.json` (no DroidBench, `saida/droidbench/<Categoria>__<App>.json`), e cada
fluxo junta as três partes. Exemplo real, `saida/app01-inteiros.json`, fluxo 1:

```text
{
  "id": 1,
  "source":  { "metodo": "<...MainActivity: void onClick(android.view.View)>",      ┐
               "stmt": "id = virtualinvoke tm#4.<...TelephonyManager: ... getDeviceId()>()",  │ FlowDroid
               "linha": 43 },                                                               │ (AnalisadorFlowDroid)
  "sink":    { "stmt": "staticinvoke <android.util.Log: int i(...)>(\"FLOWZ3\", id)", "linha": 47 },
  "caminho": [ "...comandos Jimple por onde o dado passou..." ],                      ┘

  "condicoes": [                                                                    ┐
    { "jimple": "if nivel <= 10", "ramo": "false", "smt": "(not (<= nivel 10))",     │ Extrator de condições
      "situacao": "EXATA", "linha": 45, "metodo": "..." },                           │ (ExecutorDeCaminho):
    { "jimple": "if nivel >= 5",  "ramo": "false", "smt": "(not (>= nivel 5))", ... }│ o que vai para o Z3
  ],                                                                                 │
  "condicoes_nao_traduzidas": [], "lacunas": [],                                     │
  "variaveis": { "nivel": "Integer.parseInt(texto do campo campoNivel)" },           ┘

  "veredito": "UNSAT",                 ┐
  "modelo": {},                        │ Z3 (VerificadorZ3 / AvaliadorDeCaminho):
  "condicoes_em_conflito": [0, 1],     │ resposta, exemplo de entrada (só no SAT),
  "motivo": "",                        │ núcleo insatisfazível (só no UNSAT) e tempo
  "tempo_ms": { "z3": 4 },             ┘

  "caminhos_de_dados": 1, "caminhos_analisados": 1, "analise_completa": true
}
```

Para a Etapa 2 o que importa é: `veredito` e `modelo` (o que digitar), `variaveis` (de onde vem
cada valor: qual campo da tela), `sink` (onde olhar se vazou) e `source` (o que é o dado).

**O que não é gravado hoje:** a consulta completa ao Z3 no formato SMT-LIB (as condições **mais**
as restrições de tipo, como `-2147483648 <= nivel <= 2147483647`). O `smt` de cada condição está
no JSON, mas não dá para rodar `z3 arquivo.smt2` e reproduzir a consulta exata. Veja a seção 8.

---

## 3. Como encaixa

```
saida/<app>.json ──► gerador de casos (Python) ──► casos/<app>.json ──┬─► "meta" em texto ──► ARTEMIS executa na tela
 (flowz3)             fluxos SAT + modelo            (case steps)      │
                                                                       └─► oráculo nosso ──► CONFIRMADO / NAO_CONFIRMADO /
                                                                            (logcat, SMS ou JDI)  AGENTE_FALHOU
```

O ARTEMIS só **dirige o app**. Quem decide se o dado vazou é o oráculo, fora do LLM: `Log.i` e
SMS não aparecem na tela, e um oráculo que depende do próprio LLM é fraco para um artigo.

---

## 4. Formato dos casos de teste ("case steps")

Um caso por fluxo SAT. Exemplo com os dados reais do app01, fluxo 2:

```json
{
  "caso": "app01-inteiros#2",
  "apk": "apks/app01-inteiros.apk",
  "pacote": "br.ufpe.cin.flowz3.teste.app01",
  "veredito_flowz3": "SAT",
  "sink": { "metodo": "sendTextMessage", "linha": 49 },
  "passos": [
    { "acao": "abrir_app" },
    { "acao": "digitar", "alvo": { "campo": "campoNivel", "dica_na_tela": "nivel" },
      "valor": "11", "de_onde": "modelo do Z3 (nivel)" },
    { "acao": "tocar", "alvo": { "texto": "Enviar" } }
  ],
  "oraculo": { "tipo": "sms", "canario": "IMEI do aparelho" },
  "meta": "Abra o app app01. No campo de texto 'nivel', digite exatamente 11. Toque no botão Enviar. Não digite nenhum outro valor e não toque em mais nada."
}
```

- `passos` é a forma estruturada: serve ao oráculo e a um **executor determinístico por adb** (sem
  LLM), que é a linha de base do experimento.
- `meta` é a mesma coisa em texto, para o ARTEMIS.
- Os passos saem das origens em `variaveis`, com as mesmas regras do `SugestorDeAcoes` do
  visualizador: `X.parseY(texto do campo C)` → digitar número em C; `texto do campo C` → digitar
  texto; `isChecked() do campo C` → marcar ou desmarcar.

---

## 5. Lacunas encontradas nos dados reais

1. **O nome do campo não é o texto da tela.** O JSON diz `campoNivel`, `campoValor`, `caixaVip`; na
   tela aparecem "nivel", "valor", "VIP" (`setHint`/`setText`). Saídas: (a) deixar o LLM casar os
   nomes (funciona nos nossos apps, frágil em geral); (b) o extrator Java registrar a dica/texto
   constante e o id de cada campo (mudança pequena, mas mexe no Java, e o README diz que a etapa 2
   não muda o Java). **Decisão pendente.**
2. **O botão que dispara o sink não está no JSON.** O sink está num `onClick`, mas não se sabe de
   qual botão (nos nossos apps é sempre "Enviar"). Dá para tirar do `setOnClickListener(this)` +
   `setText`; mesma decisão do item 1.
3. **UNKNOWN** (ex.: app06) não tem modelo: não há valor para digitar. Fica fora, ou vira meta
   exploratória (fraca).
4. **No DroidBench o ganho é pequeno:** a maioria dos fluxos acontece ao **abrir** o app
   (`onCreate`), e 152 das 183 telas são "Hello world". O ARTEMIS rende nos `apps-teste/`, que têm
   entrada de dados.

---

## 6. Oráculo

| Opção | Como | Cobre |
|---|---|---|
| **logcat + SMS** | o que o `rodar-apps.sh --monitorar` já faz (tag FLOWZ3 e o banco de SMS do emulador); canário = IMEI lido do próprio aparelho | os apps de teste; o mais simples |
| **JDI (V3 do visualizador)** | breakpoint na linha do sink e conferir se o argumento contém o canário | **qualquer sink** em app depurável, sem ferramenta nova |
| Frida | troca o valor do source por um canário e intercepta o sink | qualquer app; ferramenta pesada a mais |

A V3 (`RastreadorJdi`, ver `VISUALIZADOR.md`) serve aos dois: ao visualizador e a este oráculo.

Vereditos finais (proposta; separa "não vazou" de "o agente se perdeu"):

| Veredito | Quando |
|---|---|
| `CONFIRMADO` | o canário chegou ao sink |
| `NAO_CONFIRMADO` | o agente cumpriu os passos e nada vazou: indica erro do flowz3 |
| `AGENTE_FALHOU` | o ARTEMIS não completou a meta: ruído do LLM, não diz nada do flowz3 |

---

## 7. Experimento (F2.3), útil para o artigo

Para cada fluxo SAT dos apps de teste, **3 metas × 3 repetições**:

1. meta com os valores do Z3 ("digite 11");
2. meta genérica ("faça o app vazar o IMEI");
3. meta sem valores ("preencha os campos e envie").

Métricas: taxa de `CONFIRMADO`, passos (`turns`), tempo e custo em tokens; o executor
determinístico por adb entra como linha de base. Hipótese: **o modelo do Z3 torna a reprodução
automática mais barata e mais confiável.**

---

## 8. Cuidados práticos

- **Nome da pasta:** o `FEATURES.md` previa `artemis/` no nosso repositório; isso esconderia o
  pacote `artemis` verdadeiro num `import`. Proposta: `etapa2/`.
- **Dependência nova** (`artemis-client`, lado Python) precisa de justificativa (`REGRAS.md`). A CLI
  por subprocesso (`--standalone`) não acrescenta dependência: começar por ela.
- **Privacidade e custo:** as capturas de tela vão para a API do modelo. Sem problema com os apps de
  teste, mas registrar no artigo. A chave fica no `.env` do ARTEMIS.
- **Um dono por aparelho:** o ARTEMIS trava o aparelho por tarefa; rodar o visualizador junto
  (outra sessão do scrcpy) precisa ser testado.
- **Reprodutibilidade do Z3:** uma opção `--smt2 PASTA` no `Main` poderia gravar a consulta completa
  de cada fluxo (`solver.toString()` dá o SMT-LIB), para rodar com `z3 arquivo.smt2` ou com o
  pacote `z3-solver` do Python. Não existe hoje.

---

## 9. Entregas propostas

| Entrega | O quê |
|---|---|
| F2.0 (opcional, Java) | registrar no JSON a dica/texto e o id de cada campo e o botão de cada callback (resolve as lacunas 1 e 2 sem depender do LLM) |
| F2.1 | `etapa2/gerar_casos.py`: lê `saida/*.json` e grava `casos/<app>.json` (passos + meta), com doctests |
| F2.2 | oráculo (logcat/SMS primeiro, JDI quando a V3 existir) e executor determinístico por adb |
| F2.3 | `etapa2/experimento.py`: chama o ARTEMIS pela CLI, repete, junta numa tabela para o artigo |

Ordem sugerida: V3 do visualizador (o JDI vira oráculo) → F2.1 → F2.2 → F2.3; a V4 depois.

Decisões em aberto:

1. a ordem acima;
2. F2.0 em Java, ou a etapa 2 só em Python, confiando no LLM para casar nomes;
3. qual chave de API (Gemini, OpenAI ou Anthropic) usar no ARTEMIS; sem chave, dá para fazer
   F2.0, F2.1, F2.2 e o executor determinístico.
