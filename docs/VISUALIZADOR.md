# Visualizador do flowz3

Página web que mostra, lado a lado:

1. a **tela do aparelho Android** (emulador ou celular via adb), que dá para usar com o mouse e o
   teclado;
2. o **código-fonte do app**, com as linhas do source, das condições (`if`) e dos sinks coloridas
   pelo veredito;
3. o **trabalho do flowz3**: um **grafo** de todos os fluxos (contaminação, condições concorrentes
   e variáveis) e, embaixo, um cartão por fluxo com as condições em notação Java, de onde vem cada
   variável, o veredito do Z3, o modelo e a **próxima ação** que reproduz o vazamento.

Serve para ensinar e para conferir à mão que o veredito bate com o que o app faz de verdade.

| Fase | O que entrega | Situação |
|---|---|---|
| V1 | servidor + tela do aparelho com toque, arrastar, texto e teclas | pronta |
| V2 | painéis de código e do flowz3 (a partir do JSON) + próxima ação + grafo dos fluxos | pronta |
| V3 | execução ao vivo (depurador JDI: linha atual, valores reais, taint em vermelho, linha do tempo) | a fazer |
| V4 | rastro da execução simbólica (`--rastro`) animado lado a lado com a execução real | a fazer |
| V5 | vídeo fluido (servidor do scrcpy + h264 no navegador), capturas como reserva; interface nova em janelas, tema escuro/claro | feito |

---

## 1. Como usar

```bash
# terminal 1: liga o emulador e instala os 8 apps (veja apps-teste/COMO-TESTAR.md)
apps-teste/rodar-apps.sh --emulador

# terminal 2: sobe o visualizador e abre o navegador em http://localhost:8765/
./flowz3.sh -v                 # analisa antes os APKs que ainda não têm JSON em saida/
./flowz3.sh -v --porta 9000    # outra porta
./flowz3.sh -v -b ../DroidBench   # também os 180 apps e a métrica do DroidBench (seção 1.1)
```

Sem o `flowz3.sh`:

```bash
java -cp target/flowz3.jar br.ufpe.cin.flowz3.cli.VisualizarMain \
     --apks apks --fontes apps-teste --analises saida [--porta 8765] [--serial emulator-5554] [--fps 8] \
     [--sem-video] [--scrcpy-server CAMINHO] [--droidbench ../DroidBench --analises-droidbench saida/droidbench]
```

Para encerrar, use **Ctrl+C**. Se você mudou um app, gere o JSON de novo (`./flowz3.sh 01`) e clique
no app no topo da página: o painel é relido a cada clique, sem reiniciar o servidor.

### Na página

A página é feita de **janelas** (Aparelho, Código, Grafo, Fluxos e, no DroidBench, a métrica), cada uma
com uma barra de título. O botão **◐ tema** no topo alterna entre o tema escuro ("terminal", padrão) e o
claro ("dia"); a escolha fica guardada no navegador. Os status sempre têm glifo e palavra, não só cor:
**✗ SAT · vaza**, **✓ UNSAT · descartado**, **● UNKNOWN · incerto**.

**Vídeo ou capturas.** Se o `scrcpy` estiver instalado (o visualizador procura o `scrcpy-server` ao
lado do binário no PATH, em `SCRCPY_SERVER_PATH` ou em `--scrcpy-server`), a tela vem como **vídeo
h264** (até 60 quadros/s), decodificado no navegador pela WebCodecs. O selo na barra da janela
Aparelho diz o modo: **▶ vídeo h264** ou **● capturas**. Sem scrcpy, sem WebCodecs, com `--sem-video`
ou se o primeiro quadro não chegar em 5 s, a página volta sozinha às capturas PNG (6 a 8 quadros/s) e
tenta o vídeo de novo a cada 15 s (ou ao clicar no selo). O vídeo só manda quadro quando a tela muda,
então "0 quadros/s" com a tela parada é normal.

| Onde | O que fazer |
|---|---|
| Topo | Escolha o app. Os glifos são os vereditos: ✗ = SAT, ✓ = UNSAT, ● = UNKNOWN, ○ = sem análise. O endereço `#nome-do-app` abre direto nele. À direita aparece o aparelho conectado. |
| Tela do aparelho | **Clique** = toque; **arraste** = deslizar; **segure parado** = toque longo; **roda do mouse** = rolar. Com o foco na tela (depois de clicar nela), o **teclado** digita no aparelho: letras e números viram texto; Backspace, Enter, setas e Tab viram teclas; **Esc = Voltar**. |
| Ações abaixo da tela | Uma barra de ícones compacta: ◀ Voltar, ● Início, ▢ Recentes, ⌫ Apagar, ⏎ Enter (passe o mouse para ver o nome). Uma caixa para digitar um texto inteiro (↵ envia). A lista de ações do app escolhido no topo: **▸ Abrir app** e **⤓ Instalar e abrir**. |
| Fonte de cada janela | **A− 100% A+** na barra de título muda o tamanho do texto só daquela janela (de 80% a 160%; no grafo, o desenho todo). Clique no número para voltar a 100%. A escolha fica guardada no navegador. |
| Código | Faixa colorida à esquerda da linha: laranja = source, azul = condição, vermelho/verde/âmbar = sink SAT/UNSAT/UNKNOWN. Na direita, as etiquetas dizem a condição em Java e quais fluxos usam a linha (`nivel > 10 · 1,2`). Clicar numa etiqueta seleciona o fluxo. As linhas do fluxo selecionado ficam com fundo amarelo. |
| Grafo (direita, em cima) | Todos os fluxos do app num grafo só. **Nós:** laranja = source; azul = condição (`if`, em notação Java), tracejada em âmbar quando aproximada ou não traduzida; borda grossa = sink na cor do veredito; tracejado vermelho = passo intermediário do dado; pílula roxa = variável do Z3 com a origem. **Arestas:** vermelha = **dado** (o caminho de contaminação, rotulado com a variável que carrega o valor); azul = **controle** (a ordem dos `if` que a execução precisa satisfazer até o sink); roxa pontilhada = **uso** (a variável aparece na condição). Fluxos que dividem um `if` e depois se separam aparecem como caminhos concorrentes saindo do mesmo nó. **Caminho impossível (UNSAT):** o Z3 diz quais condições se contradizem (`condicoes_em_conflito`); a aresta que entra na última delas ganha um **✕** (a execução morre ali), e tudo depois, inclusive o dado chegando ao sink, fica **cinza tracejado** ("nunca alcançado"). Passe o mouse no ✕ para ler o conflito (ex.: "nivel > 10 e nivel < 5 não podem valer ao mesmo tempo (linhas 45 e 46)"). O fluxo selecionado fica forte e o resto fica apagado. Clicar num nó seleciona o fluxo e pisca a linha no código. O botão **⤢ grafo** aumenta ou diminui a área. |
| flowz3 | Um cartão por fluxo. O fluxo selecionado mostra as condições (em Java e, embaixo, Jimple, ramo e SMT), as variáveis do Z3 e de onde vêm, o modelo, a **próxima ação** e o caminho de dados do FlowDroid. |

**Reproduzir um vazamento SAT, exemplo com o app01:** na página, clique no campo de texto do app;
no cartão do fluxo SAT, clique em **Digitar 11**; clique em **Enviar** na tela do aparelho. Se o
`--monitorar` estiver rodando noutro terminal, ele mostra o SMS com o IMEI marcado como VAZAMENTO.
Esse caminho foi testado de ponta a ponta: a página leva o valor do modelo do Z3 até o app, e o
SMS sai.

### 1.1 DroidBench na página

Com `--droidbench PASTA` (ou `./flowz3.sh -v -b PASTA`), o topo ganha as abas **Apps de teste |
DroidBench**. A métrica vem do `saida/droidbench/metricas.json`, que o `./flowz3.sh -b PASTA` grava
junto com a `tabela.md`. Sem ele, a página avisa como gerar.

| Onde | O que mostra |
|---|---|
| **▤ Métrica** (endereço `#metrica`) | No lugar do código e do flowz3: dois cartões ("no alcance do FlowDroid" e "todas as categorias") com barras de precisão, cobertura e F-measure, **FlowDroid sozinho × flowz3**, os vereditos e os descartes (meta: 0 vazamentos reais descartados); a lista **"Onde o Z3 mudou o resultado"**; a tabela por categoria (`0,85 → 0,88` quando o flowz3 muda o número; `–` quando a conta é 0/0, ex.: categoria sem vazamento esperado). Clicar numa categoria lista os apps com a situação de cada ferramenta (acerto, alarme a mais, vazamento perdido). Clicar num app abre o app. **Foco no que o Z3 muda:** a tabela mostra só as categorias em que o flowz3 deu resultado diferente do FlowDroid (marca **✕ Z3 atuou**; hoje, só a UnreachableCode), já aberta. As outras ficam atrás de **▸ mostrar as outras N categorias**, que diz quantas estão fora do alcance do FlowDroid e em quantas o Z3 não mudou nada. O filtro vem dos números do `metricas.json`, não de nomes fixos: se uma rodada nova mudar outra categoria, ela aparece sozinha. Os totais continuam contando todas. |
| Caixa de escolha | Os apps agrupados por categoria, com o mesmo filtro da tabela (a última opção, **▸ mostrar todas as categorias**, mostra os 180). Marcas: ✓ acerto do flowz3, ● alarme a mais, ✗ vazamento perdido, ✕ alarme descartado pelo Z3. |
| App do DroidBench | Igual a um app de teste (código, grafo, cartões, aparelho), mais o cartão **Gabarito do DroidBench** (vazamentos esperados, situação de cada ferramenta, descartes) e, no código, uma etiqueta tracejada **gabarito: vaza / não vaza** na linha de cada `//sink` comentado. |

Os APKs do DroidBench são antigos (Android 4.x). No emulador do projeto eles instalam e abrem pelo
**Instalar e abrir**. Se o aparelho recusar (ex.: Android 14 recusa `targetSdk` < 23), o erro do
`adb` aparece no aviso do canto, e a página continua funcionando. **Atenção:** vários apps do
DroidBench usam o mesmo pacote (ex.: `edu.wayne.cs`), então instalar um substitui o outro, e o
"instalado" vale para o pacote, não para o app.

### Limitações atuais

- **Taxa de quadros:** com vídeo, até 60 quadros/s (a imagem vem reduzida para 1280 px no lado
  maior; o toque é convertido para os pixels reais do aparelho). Nas capturas, cerca de 6 a 8 por
  segundo, porque cada quadro é um `adb exec-out screencap -p` (~0,15 s no emulador).
- **Vídeos simultâneos:** no máximo 2 abas com vídeo ao mesmo tempo (cada uma é uma sessão do scrcpy
  no aparelho); a terceira cai nas capturas.
- **Texto:** o `adb shell input text` só digita ASCII sem acentos, e um `%s` no texto vira espaço.
- **Celular de verdade:** funciona (tela, toque, abrir), mas "Instalar e abrir" não concede
  `SEND_SMS` fora do emulador, como no `rodar-apps.sh`. No Android 10 ou mais novo,
  `getDeviceId()` faz o app fechar.
- **O grafo não é o grafo de controle inteiro do método:** mostra só o que importa para cada fluxo
  (o caminho de dados do FlowDroid e as condições do caminho que decidiu o veredito). Num laço, cada
  volta desenrolada aparece como um nó (no app05: `limite > 0` → `> 1` → `> 2` → `<= 3`).
- **A página só mostra o que o JSON diz.** Até a V3, nada é medido no aparelho além da tela. O que
  aconteceu de verdade você confere com o `--monitorar`.

---

## 2. Arquitetura

```
 navegador (index.html + módulos .js + tokens.css/estilo.css)
     │  GET /api/apps, /api/app?nome=…        GET /api/video (h264) ou /api/tela?depois=N   POST /api/toque, /api/texto…
     ▼                                         ▼                         ▼
 ServidorVisual (com.sun.net.httpserver, só 127.0.0.1)
     │                 │                            │
     ▼                 ▼                            ▼
 CatalogoDeApps    TelaAndroid (thread que      Aparelho ◄── AparelhoAdb ── ComandoExterno ── adb
  │  APK + código   captura sem parar e guarda      (interface)                 (processo)
  │  + JSON         só o último Quadro)
  ▼
 PainelDoApp ── SmtLegivel (SMT → Java)
             ├─ SugestorDeAcoes (modelo do Z3 → passos na tela)
             └─ GrafoDosFluxos (nós e arestas) ── JimpleLegivel (rótulos curtos)
```

- **Por que Java e não Python?** Tudo fica num jar só (o mesmo `target/flowz3.jar`). O servidor
  HTTP (`com.sun.net.httpserver`) e, na V3, o depurador (JDI) já vêm no JDK. Não entrou nenhuma
  dependência nova.
- **Vídeo e capturas.** As capturas são a opção mais simples, que funciona em qualquer aparelho sem
  instalar nada. O vídeo (V5) usa o `scrcpy-server` que vem com o scrcpy: o visualizador o envia ao
  aparelho a cada sessão (ele apaga o próprio jar ao iniciar), lê o h264 por um `adb forward` e
  repassa os pacotes ao navegador. O servidor HTTP do JDK não tem WebSocket, então o vídeo vai numa
  resposta HTTP longa, em pedaços (*chunked*). A interface `FonteDeVideo` isola o scrcpy (nos testes,
  uma fonte falsa).
- **Nada específico dos apps de teste.** O pacote `visual` recebe as três pastas por parâmetro e
  junta os arquivos pelo **nome do APK** (`apks/X.apk` + `apps-teste/X/src/main/java` +
  `saida/X.json`). Qualquer APK que siga essa convenção aparece.

### O ciclo de um quadro

1. A página chama `GET /api/tela?depois=N`, com N = o último quadro que ela já mostrou.
2. O servidor chama `TelaAndroid.proximoQuadro(N, 2 s)`, que **espera** (`wait`) até a thread de
   captura publicar um quadro com número maior que N. Isso se chama *long polling*: a página não
   precisa ficar perguntando sem parar.
3. A resposta é o PNG, com os cabeçalhos `X-Quadro`, `X-Largura` e `X-Altura`. A página troca a
   imagem e repete o pedido.
4. Sem aparelho, a resposta é `503 {"erro": "..."}` e a página mostra a mensagem sobre a tela.
5. Ninguém pediu quadro por 5 s (aba fechada ou escondida)? A captura pausa.

### O ciclo de um toque

A página converte a posição do mouse para pixels do aparelho:
`x_aparelho = (x_mouse − borda_esquerda) / largura_na_página × largura_do_PNG`. Depois faz
`POST /api/toque {"x":…, "y":…}`, e o servidor chama `adb shell input tap x y`.

---

## 3. Fichas das classes (`br.ufpe.cin.flowz3.visual` e `cli.VisualizarMain`)

Mesmo formato do [GUIA-DO-CODIGO.md](GUIA-DO-CODIGO.md#3-fichas-das-peças).

### `cli/VisualizarMain`

| Campo | Conteúdo |
|---|---|
| Responsabilidade | Ler as opções (picocli), montar as peças e subir o servidor até Ctrl+C. |
| Opções | `--apks` (`apks`), `--fontes` (`apps-teste`), `--analises` (`saida`), `--porta` (8765), `--serial`, `--fps` (8, só das capturas), `--sem-video`, `--scrcpy-server` (caminho do `scrcpy-server`, se não for achado sozinho), `--droidbench`, `--analises-droidbench`, `--sem-aparelho` (modo demonstração: só os resultados, sem adb; os apps vêm dos JSONs mesmo sem APK), `--escutar` (`127.0.0.1`; `0.0.0.0` só dentro de contêiner, ver `docs/DEPLOY.md`). |
| Decisões | Comando separado do `Main`, porque o `Main` exige `--apk`/`--platforms`. O encerramento usa um *shutdown hook* (o equivalente a tratar SIGINT em Python), que fecha o servidor e a thread de captura. |

### `Aparelho` (interface) e `AparelhoAdb`

| Campo | Conteúdo |
|---|---|
| Responsabilidade | Ver e controlar um aparelho: `capturarTelaPng`, `tocar`, `arrastar`, `digitar`, `tecla`, `instalado`, `instalar`, `abrir`, `identificacao`. |
| Como funciona | Cada método vira `adb -s <serial> …`: `exec-out screencap -p`, `shell input tap/swipe/text/keyevent`, `shell pm path`, `install -r [-g]` e `shell monkey -p <pacote> -c android.intent.category.LAUNCHER 1`, que abre o app sem saber o nome da Activity. |
| Decisões | O serial fica guardado, e é esquecido se um comando falha (o emulador pode ter reiniciado). `-g` (conceder permissões) só em `emulator-*`. A interface existe para os testes usarem um aparelho falso. |
| Testes | `UtilitariosVisuaisTest.escolheOAparelhoProntoDoAdbDevices` (ignora `offline`); `ServidorVisualTest` usa o `AparelhoFalso`. |

### `ComandoExterno`

| Campo | Conteúdo |
|---|---|
| Responsabilidade | Rodar um programa e devolver a saída padrão, com limite de tempo. É o `subprocess.run(..., capture_output=True, timeout=…)` do Python. |
| Decisões | Lê a saída e o erro em outras threads (senão o processo trava quando o pipe enche). Fecha a entrada do processo logo no início. Código ≠ 0 vira `IOException` com o que o programa escreveu no erro padrão. |
| Testes | `ComandoExternoTest`: saída, `cat` não trava (entrada fechada), código de erro, tempo esgotado e programa inexistente. |

### `FerramentasDoSdk`

| Campo | Conteúdo |
|---|---|
| Responsabilidade | Achar o `adb` e o `aapt2`, procurando em `$ANDROID_HOME`, `$ANDROID_SDK_ROOT` e `~/Android/Sdk`; se não achar o `adb`, usa o do `PATH`. |
| Decisões | Usa o `aapt2` do build-tools mais novo, com a versão comparada como números (`chaveDeVersao`). Sem `aapt2`, o visualizador funciona, mas não sabe o pacote, então "Abrir app" fica desligado. |

### `FonteDeVideo`, `VideoScrcpy`, `FerramentaScrcpy`, `LeitorDoScrcpy` e `PacoteDeVideo`

| Campo | Conteúdo |
|---|---|
| Responsabilidade | Abrir uma sessão de vídeo h264 do aparelho e entregá-la pacote a pacote. |
| `FerramentaScrcpy` | Acha o `scrcpy` no PATH (seguindo links simbólicos), lê a versão (`scrcpy --version`) e o `scrcpy-server` (opção explícita, `SCRCPY_SERVER_PATH`, pasta do binário, `../share/scrcpy`, `/usr/share/scrcpy`, `/usr/local/share/scrcpy`). O servidor só aceita cliente da **mesma versão**. |
| `VideoScrcpy` | `adb shell wm size` (o tamanho real, para converter o toque) → `adb push` do servidor → `adb forward tcp:0 localabstract:scrcpy_<scid>` → `app_process … com.genymobile.scrcpy.Server <versão> … video_codec=h264 max_size=1280 max_fps=60 audio=false control=false send_stream_meta=true send_frame_meta=true` → conecta no socket (até 50 tentativas de 100 ms). Fechar a sessão fecha o socket, mata o processo e remove o forward. Uma sessão por aba: o codificador do emulador ignora o pedido de quadro-chave periódico, então não dá para dividir uma sessão entre abas. |
| Protocolo (`LeitorDoScrcpy`) | 4 bytes com o nome do codec; um pacote de sessão (bit 63 do cabeçalho de 8 bytes; largura e altura do vídeo); depois pacotes `[pts e flags: 8][tamanho: 4][dados Annex-B]`, com bit 62 = configuração (SPS/PPS) e bit 61 = quadro-chave. Pacote maior que 16 MB é recusado. Em Python seria um `struct.unpack(">QI", ...)` em laço. |
| Para o navegador (`PacoteDeVideo`) | `[tipo: 1 byte][tamanho: 4][dados]`, tipo 1 = sessão, 2 = config, 3 = chave, 4 = delta. Os cabeçalhos `X-Largura`/`X-Altura` dão o tamanho do aparelho. |
| Testes | `VideoTest`: leitura do protocolo, pacote absurdo, formato para o navegador, `wm size` com *Override*, opções do servidor, versão, rota `/api/video` com fonte falsa e 503 sem vídeo. |

### `TelaAndroid` e `Quadro`

| Campo | Conteúdo |
|---|---|
| Responsabilidade | Capturar a tela sem parar numa thread própria e entregar "o próximo quadro depois do N". |
| Como funciona | Produtor/consumidor com `synchronized`, `wait` e `notifyAll` (em Python, um `threading.Condition`). Respeita o máximo de `--fps`. Depois de um erro espera 1 s. Pausa quando ninguém pede quadros há 5 s. Repete um erro só se a mensagem mudar. |
| `Quadro` | Record `(numero, png, largura, altura, erro)`. A largura e a altura são lidas do cabeçalho `IHDR` do PNG (bytes 16 a 23, big-endian), sem decodificar a imagem. |
| Testes | `UtilitariosVisuaisTest` (dimensões do PNG, bytes que não são PNG); `ServidorVisualTest.entregaQuadroPngComDimensoes`. |

### `EntradaDeTexto`

| Campo | Conteúdo |
|---|---|
| Responsabilidade | Preparar o texto para o `adb shell input text`. |
| Como funciona | Espaço vira `%s`, e o texto vai entre aspas simples, com `'` escapado como `'\''`, porque o `adb shell` passa a linha a um shell dentro do aparelho (é o `shlex.quote` do Python). Só aceita ASCII imprimível. |
| Testes | `UtilitariosVisuaisTest.textoParaOAdb*`. |

### `Catalogo`, `CatalogoDeApps`, `CatalogoDroidBench`, `LeitorDePacote` e `AppVisual`

| Campo | Conteúdo |
|---|---|
| Responsabilidade | `Catalogo` é a interface (`listar`, `buscar`); `Catalogo.juntar` mostra vários como um só. `CatalogoDeApps` lista cada `X.apk` da pasta de APKs, com `X/src/main/java` (ou `X/`) e `X.json`. `CatalogoDroidBench` lista `apk/Categoria/App.apk`, com o código em `projects/Categoria/App/app/src/main/java` (ou a primeira `src/main/java` fora de `build/`) e a análise em `Categoria__App.json`; também lê o `metricas.json`. `AppVisual.grupo` diz de onde o app veio (`apps` ou `droidbench`). |
| Decisões | A lista é refeita a cada pedido (um JSON novo aparece sem reiniciar). O pacote vem de `aapt2 dump packagename` (`LeitorDePacote`), guardado por caminho e data de modificação do APK. No DroidBench, o pacote só é lido ao abrir o app: ler os 180 levaria ~10 s a cada atualização da lista. Nome `Categoria/App` porque há apps com o mesmo nome em categorias diferentes. |
| Testes | `PainelECatalogoTest` (pastas temporárias, um app inventado `demo`); `CatalogoDroidBenchTest` (pasta falsa no formato do DroidBench, rota `/api/droidbench` e gabarito no painel). |

### `PainelDoApp`

| Campo | Conteúdo |
|---|---|
| Responsabilidade | Montar o JSON do painel: os arquivos `.java` (classe, caminho, linhas) e os fluxos do relatório, enriquecidos. |
| O que acrescenta a cada fluxo | `classe` no source, no sink e em cada condição (de qual arquivo é a linha); `legivel` em cada condição; `acoes` (lista de `AcaoSugerida`); `explicacao` (uma frase sobre o veredito). |
| De onde vem a classe | De `<a.b.C$1: void run()>` sai `a.b.C`: as classes internas ficam no arquivo da classe de fora. A condição usa o campo novo `metodo` do JSON. JSONs antigos, sem ele, usam a classe do sink. |
| Testes | `PainelECatalogoTest.painelTrazCodigoEFluxosEnriquecidos`, `classeDoMetodoDoSoot`, `unknownExplicaOMotivo`. |

### `SmtLegivel`

| Campo | Conteúdo |
|---|---|
| Responsabilidade | Mostrar a fórmula SMT do Z3 como Java: `(not (<= nivel 10))` vira `nivel > 10`; `(not (= (str.prefixof "VIP" c) (not (= 0 0))))` vira `c.startsWith("VIP")`. |
| Como funciona | São quatro etapas. (1) Lê a s-expressão numa árvore `No`. (2) Expande os `let` que o Z3 cria. (3) Simplifica o que o extrator gera ao traduzir booleanos do Jimple, como `(= 0 0)` → `true`, `(= x false)` → `!x` e `not not x` → `x`. (4) Escreve em infixo: empurra o `not` para dentro das comparações (`not <=` → `>`), põe a variável à esquerda (`3 >= x` → `x <= 3`), usa `equals`, `length()`, `startsWith` e `contains` para strings, e coloca parênteses pela precedência do Java. |
| Decisões | É **só para exibição**: o SMT original continua no cartão, logo abaixo. Se o texto tiver um formato inesperado, devolve o original. |
| Testes | `SmtLegivelTest` (21 casos, entre eles todos os formatos que aparecem nos JSONs dos 8 apps). |

### `GrafoDosFluxos` e `JimpleLegivel`

| Campo | Conteúdo |
|---|---|
| Responsabilidade | `GrafoDosFluxos`: nós e arestas de todos os fluxos de um app, para a página desenhar. `JimpleLegivel`: rótulo curto de uma instrução Jimple (`id = virtualinvoke tm#4.<…TelephonyManager: …getDeviceId()>()` → `id = tm.getDeviceId()`). |
| Como funciona | Num fluxo UNSAT, o corte fica na última condição de `condicoes_em_conflito`: cada nó e aresta recebe `estado` = `normal`, `impossivel` (onde corta) ou `inalcancavel` (depois do corte). Um elemento compartilhado com um fluxo possível continua `normal`. As condições do conflito ganham o texto `conflito`. Para cada fluxo, o grafo ganha: um nó source; os passos do meio do `caminho` como nós `passo`; arestas `dado` source → passos → sink, rotuladas com a variável atribuída; um nó por condição; arestas `controle` source → if → if → sink, na ordem do caminho; e um nó por variável do Z3 que aparece no texto de alguma condição, com arestas `uso`. Nós e arestas iguais (mesmo tipo, classe, linha e rótulo) são **fundidos**, e cada um guarda a lista `fluxos`. Um sink compartilhado mostra o veredito mais grave (SAT > UNKNOWN > UNSAT). |
| Desenho | No navegador (`grafo.js`), um layout em camadas simplificado. A camada é o caminho mais longo a partir das raízes, e cada variável fica uma camada acima da primeira condição que a usa. Dentro da camada, cada nó tenta ficar embaixo da média dos pais. As arestas são curvas de Bézier; dado e controle saem deslocados para não se sobreporem, e aresta "para trás" contorna pela direita. Tudo em SVG, com as cores das variáveis CSS (temas claro e escuro). |
| Testes | `GrafoDosFluxosTest` (7): corte no conflito (✕ e inalcançável), rótulos de chamadas e campos, dois fluxos que dividem o mesmo `if` e se separam, rótulos das arestas de dado, grafo vazio, veredito mais grave. |

### `SugestorDeAcoes` e `AcaoSugerida`

| Campo | Conteúdo |
|---|---|
| Responsabilidade | Transformar o modelo do Z3 em passos para a pessoa fazer na tela. |
| Regras | Usa as origens que o extrator escreve em `variaveis`: `X.parseY(texto do campo C)` → **Digite** valor em C (número, sem aspas); `texto do campo C` → **Digite** "valor"; `isChecked() do campo C` → **Marque** ou **Deixe desmarcado**; `m() do campo C` → **Ajuste**; qualquer outra origem → só descreve `var = valor (origem)`. |
| Testes | `SugestorDeAcoesTest`. |

### `ServidorVisual`

| Campo | Conteúdo |
|---|---|
| Responsabilidade | O servidor HTTP: entrega os arquivos de `src/main/resources/visual/` e a API. |
| API | `GET /api/apps` (com `grupo` em cada app e `tem_droidbench`), `GET /api/app?nome=` (no DroidBench, com `gabarito`), `GET /api/droidbench` (o `metricas.json`; 404 sem DroidBench ou sem métrica), `GET /api/tela?depois=`, `GET /api/video` (h264 em pedaços; 503 com o motivo se não houver vídeo ou já houver 2 abertos), `POST /api/toque`, `/api/arrastar` (`ms` entre 50 e 3000), `/api/texto`, `/api/tecla`, `/api/abrir`, `/api/instalar`. Respostas `{"ok": true}` ou `{"erro": "..."}` com o código HTTP: 400 para pedido inválido, 404 para app ou rota desconhecida, 502 quando o adb falha e 503 quando não há tela. |
| Cache | Os arquivos da página vão com `Cache-Control: no-cache`, então o navegador sempre confere a versão nova. |
| Segurança | O servidor controla um aparelho, então tem três proteções. (1) Só escuta em `127.0.0.1`. (2) Recusa outro cabeçalho `Host` (403, contra *DNS rebinding*). (3) Exige `Content-Type: application/json` nos POST (415): um site de fora não consegue mandar isso sem *preflight* de CORS, que o servidor não responde. Arquivos estáticos só pelo nome, sem `/` nem `..`. |
| Decisões | O resumo (SAT/UNSAT/UNKNOWN) de cada JSON fica guardado pela data de modificação: a lista, com 188 apps, é pedida a cada 5 s. Um pool de 16 threads: cada aba deixa um pedido de quadro esperando até 2 s, e os toques não podem ficar na fila atrás dele. Um erro inesperado vira 500, com o registro no log. |
| Testes | `ServidorVisualTest` (HTTP de verdade numa porta livre, com o `AparelhoFalso`): página, apps, quadro PNG, ações, pedidos inválidos e Host estranho. |

### A página (`src/main/resources/visual/`)

| Arquivo | Conteúdo |
|---|---|
| `index.html` | As janelas e os controles. Sem bibliotecas. Um script curto aplica o tema guardado antes de desenhar (sem piscar). |
| `tokens.css` | As cores (paleta Monokai) dos temas `terminal` (escuro) e `dia` (claro), espaçamentos, raios e fontes. Fontes do sistema: Geist/Cantarell e JetBrains Mono/DejaVu Sans Mono, sem baixar nada. Os apelidos `--source`, `--cond`, `--var`, `--sat`, `--unsat`, `--unknown` dão o significado de cada cor no flowz3. |
| `estilo.css` | Janelas (barra de 44 px + corpo), botões, código, grafo, cartões e métrica, só com os tokens. A regra `[hidden] { display: none !important }` garante que o atributo `hidden` vença o `display` das classes: sem ela, a camada de erro ficava sempre sobre a tela do aparelho e a escurecia. Numeração de linhas e etiquetas ficam fixas (`position: sticky`) ao rolar o código para o lado. |
| Módulos ES (`<script type="module">`, cada arquivo é como um módulo Python com `import`/`export`) | `principal.js` (entrada: tema, endereço, atualização a cada 5 s); `util.js` (escape, avisos, `fetch`, glifos de status); `estado.js` (o estado da página); `apps.js` (topo: grupos, apps, aparelho); `tela.js` (vídeo com `fetch` em stream + `VideoDecoder` desenhando num `<canvas>`, reserva por capturas, entrada: toque, arrastar, roda e teclado, que junta as letras por 250 ms porque cada `input text` custa ~0,1 s); `codigo.js` (realce de sintaxe Java e marcações); `grafo.js` (layout em camadas e SVG); `fluxos.js` (cartões); `metrica.js` (janela do DroidBench); `janelas.js` (A− / A+: a escala vai na variável CSS `--escala` da janela, e o `estilo.css` redeclara os tokens de texto na `.janela` para que cada uma use a sua). Um erro de JavaScript aparece no aviso do canto da tela. |

Atenção: a pasta `visual/` fica **fora** do *resource filtering* do Maven (veja o `pom.xml`).
Senão o Maven trocaria as `${...}` das template strings do JavaScript.

---

## 4. Mudança no `analise.json`

Cada condição ganhou o campo **`metodo`**, a assinatura Soot do método que contém o `if`, por
exemplo `"<pacote.MainActivity: void onClick(android.view.View)>"`. Com ele, o visualizador sabe em
qual arquivo está a `linha` quando o caminho passa por vários métodos ou classes. O campo só foi
acrescentado, então quem lê o JSON e ignora chaves desconhecidas (como o `avaliar.py`) não muda. O
snapshot `src/test/resources/snapshots/app01-inteiros.json` foi atualizado.

---

## 5. Como testar o visualizador

- **Automático:** `mvn -q test` roda os 71 testes do pacote `visual`, com aparelho falso e sem
  emulador.
- **À mão, com o emulador:** `./flowz3.sh -v`, depois escolha o app01 e faça o exemplo da seção 1.
- **Pela linha de comando** (útil para depurar a API):

  ```bash
  curl -s localhost:8765/api/apps | python3 -m json.tool
  curl -s -X POST -H 'Content-Type: application/json' -d '{"x":540,"y":285}' localhost:8765/api/toque
  curl -s -o tela.png "localhost:8765/api/tela?depois=0"
  ```

---

## 6. Próximas fases: onde mexer

- **V3 (execução ao vivo):** nova classe `RastreadorJdi`. Os passos são: `adb forward tcp:P jdwp:<pid>`;
  ligar pela JDI (`com.sun.jdi`, módulo `jdk.jdi` do JDK); pôr breakpoints nos métodos com source ou
  sink; seguir passo a passo (`StepRequest`), lendo `frame.visibleVariables()`. Os eventos vão para a
  página por uma rota nova de *long polling* (como `/api/tela`) ou por *Server-Sent Events*. Na
  página, a linha atual ganha uma marca e as variáveis cujo valor é o IMEI ficam vermelhas. Os
  eventos de `Log.i` e de SMS podem vir da mesma lógica do `rodar-apps.sh --monitorar`.
- **V4 (rastro simbólico):** uma opção `--rastro` no `Main` faz o `ExecutorDeCaminho` gravar cada
  passo (instrução Jimple, linha, atribuição simbólica, condição acrescentada). O `PainelDoApp`
  repassa isso, e o `ComparadorDeValores` usa o Z3 para avaliar cada condição com os valores reais
  vindos da V3.
- **V5 (vídeo):** feita (veja a ficha de `VideoScrcpy`). Próximos passos possíveis: mandar o toque pelo
  canal de controle do scrcpy (`control=true`, mais rápido que o `adb shell input`) e trocar a
  resposta HTTP longa por WebSocket se um dia entrar um servidor que o tenha.
