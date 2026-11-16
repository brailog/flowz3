# Regras de código

Estas regras valem para **qualquer pessoa ou ferramenta** que contribua com o projeto: você
escrevendo à mão, ou um assistente de IA (Claude Code, Cursor, Copilot, Codex, Gemini, ...).
Elas não dependem de nenhuma ferramenta específica. Veja em `README.md`, seção
"Como usar / contribuir", como apontar o seu assistente para este arquivo.

Leia também `README.md` (objetivo) e `FEATURES.md` (roadmap). Trabalhe uma feature por vez,
na ordem do `FEATURES.md`.

## Git

- Quem faz `git add`, `commit`, `push`, branch, tag e merge é **sempre uma pessoa**, à mão.
- Assistentes de IA **não** rodam comandos git nem `gh`. Eles só criam e editam arquivos e, ao
  terminar uma tarefa, escrevem um bloco "Comandos git sugeridos" com os comandos exatos
  para a pessoa revisar e rodar.
- Mensagens de commit em português, no imperativo, curtas
  (ex.: `Adiciona extrator de condições inteiras`).
- Nunca versione arquivos pessoais de assistente (`CLAUDE.md`, `AGENTS.md`, `.cursorrules`,
  `GEMINI.md` etc.); eles estão no `.gitignore`.

## Público do código

- O projeto é usado em disciplina e mantido por alunos de semestres diferentes, muitos vindos de
  Python. O código é **didático**: prefira clareza a esperteza.
- Documentação, comentários e mensagens em **português**. Nomes de classes, métodos e variáveis
  podem ficar em inglês quando forem termos técnicos (`Source`, `Sink`, `IfStmt`), mas seja
  consistente dentro de cada arquivo.

## Java

- Java 17, Maven. Sem Lombok, sem frameworks de injeção de dependência, sem Spring.
- Use `record` para dados imutáveis (ex.: `Condicao`, `Fluxo`, `Veredito`).
- Classes pequenas, uma responsabilidade cada. Métodos com até ~40 linhas.
- Todo método público tem Javadoc curto dizendo **o que** faz e, quando não for óbvio, **por quê**.
- Comente todo trecho que usa API do Soot, FlowDroid ou Z3, explicando a API para quem nunca a
  viu. Quando ajudar, compare com o equivalente em Python numa linha.
- Sem `catch (Exception e) {}` vazio. Erro que impede a análise de um fluxo vira `UNKNOWN`
  com o motivo registrado no JSON, nunca some em silêncio.
- Logs com `java.util.logging` ou SLF4J simples; nada de `System.out.println` fora da CLI.
- Dependências: só as listadas no `README.md` (FlowDroid, Z3 turnkey, Jackson/Gson, JUnit 5,
  picocli opcional). Dependência nova precisa de justificativa no PR.
- Versões das dependências: confira a versão atual no Maven Central em vez de chutar.

## Regras de análise (soundiness)

- Condição que o extrator não sabe traduzir vira **variável livre** no Z3, nunca `false`.
  Registre-a em `condicoes_nao_traduzidas`. Assim o Z3 nunca descarta um alarme real por
  limitação do extrator.
- Laços: desenrole no máximo *k* vezes (padrão `k = 1`, configurável). Documente o *k* no JSON.
- Timeout do Z3 configurável (padrão 5 s). Timeout → `UNKNOWN`.
- Não use COVA nem copie código dele.

## Apps de teste (`apps-teste/`)

- Alvo principal da avaliação. Um módulo Gradle por app, em **Java** (não Kotlin), uma
  `MainActivity`, sem R8/minify, para o Jimple ficar parecido com o fonte.
- Cada app isola **um** tipo de condição e tem um `gabarito.json` com os fluxos esperados.
  Comentário `// FLUXO A: esperado UNSAT porque ...` na linha do sink.
- A ferramenta em `src/` nunca menciona nada específico desses apps (classe, campo, valor).
  Se um teste só passa com algo hardcoded, o extrator está errado.
- Se o Android SDK não estiver instalado, crie os fontes do app mesmo assim e avise que o APK
  não foi gerado.

## Testes

- JUnit 5. Toda classe do extrator e da tradução para Z3 tem teste unitário.
- Testes de integração rodam os APKs de `apks/` e comparam o veredito com o
  `apps-teste/<app>/gabarito.json` correspondente.
  Se o APK não existir localmente, o teste é pulado (`Assumptions`), não falha.
- Rode `mvn -q test` antes de dar uma tarefa por concluída e registre o resultado.

## Forma de trabalho

- Antes de mudança grande, escreva um plano curto (arquivos que vai criar ou mudar) e peça revisão.
- Mudanças pequenas e incrementais. Depois de cada feature, marque a caixa dela no `FEATURES.md`.
- Não invente resultado: se algo não compilou ou não rodou, diga.
