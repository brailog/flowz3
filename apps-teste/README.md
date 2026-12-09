# apps-teste

Apps Android **do próprio projeto**, usados como alvo principal da avaliação do flowz3.
Cada app isola **um** tipo de condição e tem um `gabarito.json` escrito à mão com os fluxos
esperados. A lista completa e a feature que cada um testa estão no `FEATURES.md`.

| App | O que testa | Situação |
|---|---|---|
| `app01-inteiros` | `if` com `int` vindo de `Integer.parseInt(campo)` | pronto |
| `app02-strings` | `length`, `startsWith`, `equals` sobre o texto de um `EditText` | pronto |
| `app03-booleanos` | `CheckBox.isChecked()`, flag local, `&&`, `!` e `||` | pronto |
| `app04-interprocedural` | condição no chamador, sink num método auxiliar | pronto |
| `app05-laco` | contador num laço; mostra o efeito de *k* | pronto |
| `app06-nao-traduzivel` | soundiness: condições possíveis que o extrator não modela (double, overflow) | pronto |
| `app07-dois-caminhos` | mesmo source→sink por dois caminhos, um impossível e um possível | pronto |
| `app08-sem-vazamento` | controle negativo: dado sensível só usado numa condição, sinks recebem constantes | pronto |

## Pré-requisitos

- JDK 17 (`JAVA_HOME` apontando para ele).
- Android SDK com `platforms;android-36` e `build-tools;36.0.0`. Você pode instalar pelo
  Android Studio ou pelas `cmdline-tools`:

  ```bash
  # depois de descompactar as cmdline-tools em ~/Android/Sdk/cmdline-tools/latest
  ~/Android/Sdk/cmdline-tools/latest/bin/sdkmanager --licenses
  ~/Android/Sdk/cmdline-tools/latest/bin/sdkmanager "platforms;android-36" "build-tools;36.0.0" "platform-tools"
  ```

- Diga ao Gradle onde está o SDK: exporte `ANDROID_HOME=~/Android/Sdk` ou crie
  `apps-teste/local.properties` (não versionado) com `sdk.dir=/caminho/para/Android/Sdk`.

Versões: Android Gradle Plugin 9.5.1, Gradle (wrapper) 9.9.1, `compileSdk`/`targetSdk` 36, `minSdk` 21.

## Compilar e copiar os APKs

```bash
cd apps-teste
./gradlew assembleDebug   # gera app*/build/outputs/apk/debug/*.apk
./copiar-apks.sh          # copia para ../apks/<app>.apk
```

A ferramenta e os testes de integração procuram os APKs em `apks/<app>.apk`.

## Ver os apps funcionando (emulador ou celular)

**Passo a passo de cada app** (o que digitar/marcar para provocar ou não cada vazamento, e o que
aparece no monitor): [`COMO-TESTAR.md`](COMO-TESTAR.md).


O script `rodar-apps.sh` compila, instala e abre os apps num aparelho:

```bash
apps-teste/rodar-apps.sh --criar-emulador          # 1ª vez: baixa o Android 9 e cria o emulador flowz3-api28
apps-teste/rodar-apps.sh --emulador 01             # liga o emulador SEM janela, instala e abre o app01,
                                                   # e mostra a tela com o scrcpy
apps-teste/rodar-apps.sh --emulador --logcat 02    # idem para o app02, mostrando o log FLOWZ3
apps-teste/rodar-apps.sh --monitorar               # AO VIVO: cada Log.i/SMS com o IMEI marcado como VAZAMENTO
apps-teste/rodar-apps.sh --sms                     # SMS que os apps enviaram (o vazamento do sendTextMessage)
apps-teste/rodar-apps.sh --espelhar 02             # celular conectado via adb, com a tela no scrcpy
apps-teste/rodar-apps.sh --parar-emulador
apps-teste/rodar-apps.sh --ajuda
```

Como a tela aparece: o emulador roda **sem janela** (`-no-window -gpu swangle_indirect`) e o
[scrcpy](https://github.com/Genymobile/scrcpy) mostra a tela, com mouse e teclado. A janela
nativa do emulador travava nesta máquina (GPU híbrida + Wayland); se quiser tentá-la, use
`--janela`. Evite `--gpu swiftshader_indirect` sem janela: o emulador 37.x dá falha de
segmentação. O scrcpy precisa estar instalado (ex.: binário oficial em `~/.local/bin/scrcpy`).

**No navegador, com o código e a análise ao lado:** `./flowz3.sh -v` (na raiz) abre o visualizador
em `http://localhost:8765/`, com a tela do aparelho, o código do app e os fluxos do flowz3 lado a
lado. Veja [`docs/VISUALIZADOR.md`](../docs/VISUALIZADOR.md).

**SMS:** o app manda para `5554`, o número do próprio emulador. A mensagem fica em "enviadas",
chega na caixa de entrada e aparece como notificação do app Mensagens (`--sms` lista as duas; o
corpo é o IMEI do emulador, `358240051111110`).

No app, digite um valor e toque em **Enviar**. O "vazamento" aparece no log com a tag `FLOWZ3`
(`adb logcat -s FLOWZ3`): por exemplo, no app01 com `nivel = 15`, o fluxo B manda o ID por SMS
(no emulador o SMS não sai de verdade); o fluxo A nunca aparece, porque é impossível.

- O emulador usa **Android 9 (API 28)** de propósito: do Android 10 em diante, `getDeviceId()`
  lança `SecurityException` e o app fecha ao tocar em Enviar.
- Num **celular de verdade**, os apps tentariam enviar SMS reais para 5554; por isso o script não
  concede a permissão `SEND_SMS` (o app fecha nesse ponto). Prefira o emulador.

## Regras para os apps (resumo do REGRAS.md)

- Java (não Kotlin), uma única `MainActivity`, sem AndroidX e sem R8/minify, para o Jimple
  ficar parecido com o código-fonte.
- Fonte padrão: `getDeviceId()` ou `getLine1Number()`. Sinks padrão: `Log.i`,
  `SmsManager.sendTextMessage` ou `HttpURLConnection`.
- Na linha de cada sink, um comentário `// FLUXO X: esperado <VEREDITO> porque ...`.
- O `gabarito.json` traz, para cada fluxo, `nome`, `source`, `sink`, `linha_sink`, `veredito` e
  `motivo` ou `modelo_exemplo`. Se mudar o código, atualize `linha_sink`. Campos opcionais:
  - `vereditos_aceitos`: lista, quando mais de um veredito é aceitável (ex.: `["SAT", "UNKNOWN"]`
    em condições que o extrator não modela; o importante é **nunca** dar UNSAT);
  - `modelo_exemplo`: o teste confere que o modelo do Z3 tem **as mesmas variáveis** (os valores
    podem ser outros: o Z3 escolhe qualquer solução);
  - `condicoes`: as condições relevantes, escritas como no código-fonte (documentação para quem lê);
  - `k` (no topo): com qual *k* rodar este app (padrão 1); `vereditos_por_k`: veredito esperado
    para cada *k* (ex.: no `app05`, UNKNOWN com k = 1 e SAT com k = 3).
- A ferramenta (`src/`) **nunca** menciona nada específico destes apps.

Observação: `getDeviceId()` é deprecado e, no Android 10 ou mais novo, lança `SecurityException`
em tempo de execução. Para a análise estática isso não importa: o FlowDroid continua tratando a
chamada como fonte. Por isso o emulador do projeto usa o Android 9, onde a chamada devolve o IMEI
real; é esse valor que o `rodar-apps.sh --monitorar` procura no logcat e nos SMS.

## Acrescentar um app novo

1. Copie `app01-inteiros/` para `appNN-<nome>/` e troque `namespace`/`applicationId` e o pacote Java.
2. Adicione `include ':appNN-<nome>'` em `settings.gradle`.
3. Escreva a `MainActivity` e o `gabarito.json`.
