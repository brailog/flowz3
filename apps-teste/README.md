# apps-teste

Apps Android **do próprio projeto**, usados como alvo principal da avaliação do flowz3.
Cada app isola **um** tipo de condição e tem um `gabarito.json` escrito à mão com os fluxos
esperados. A lista completa e a feature que cada um testa estão no `FEATURES.md`.

| App | O que testa | Situação |
|---|---|---|
| `app01-inteiros` | `if` com `int` vindo de `Integer.parseInt(campo)` | pronto |
| `app02-strings` | `length`, `startsWith`, `equals` sobre o texto de um `EditText` | pronto |
| `app03-booleanos` | `CheckBox.isChecked()`, flag local, `&&`, `!` e `||` | pronto |
| `app06-nao-traduzivel` | soundiness: condições possíveis que o extrator não modela (double, overflow) | pronto |
| `app08-sem-vazamento` | controle negativo: dado sensível só usado numa condição, sinks recebem constantes | pronto |
| `app04`, `app05`, `app07` | ver `FEATURES.md` | entram junto com a feature que testam |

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

## Regras para os apps (resumo do REGRAS.md)

- Java (não Kotlin), uma única `MainActivity`, sem AndroidX e sem R8/minify, para o Jimple
  ficar parecido com o código-fonte.
- Fonte padrão: `getDeviceId()` ou `getLine1Number()`. Sinks padrão: `Log.i`,
  `SmsManager.sendTextMessage` ou `HttpURLConnection`.
- Na linha de cada sink, um comentário `// FLUXO X: esperado <VEREDITO> porque ...`.
- O `gabarito.json` traz, para cada fluxo, `nome`, `source`, `sink`, `linha_sink`, `veredito` e
  `motivo` ou `modelo_exemplo`. Se mudar o código, atualize `linha_sink`.
- A ferramenta (`src/`) **nunca** menciona nada específico destes apps.

Observação: `getDeviceId()` é deprecado e, no Android 10 ou mais novo, lança `SecurityException`
em tempo de execução. Para a análise estática isso não importa: o FlowDroid continua tratando a
chamada como fonte. Na etapa 2, o valor-canário é injetado com Frida.

## Acrescentar um app novo

1. Copie `app01-inteiros/` para `appNN-<nome>/` e troque `namespace`/`applicationId` e o pacote Java.
2. Adicione `include ':appNN-<nome>'` em `settings.gradle`.
3. Escreva a `MainActivity` e o `gabarito.json`.
