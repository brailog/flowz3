# apks

Pasta onde a ferramenta e os testes de integração procuram os APKs, sempre como
`apks/<nome>.apk`. Os `.apk` **não são versionados** (estão no `.gitignore`), então cada pessoa
gera os seus.

## De onde vêm os APKs

1. **Apps de teste do projeto (alvo principal).** Compile e copie:

   ```bash
   cd apps-teste
   ./gradlew assembleDebug
   ./copiar-apks.sh        # gera apks/app01-inteiros.apk, ...
   ```

   O gabarito de cada um fica em `apps-teste/<app>/gabarito.json`.

2. **DroidBench (opcional, F1.9).** Baixe alguns APKs de
   <https://github.com/secure-software-engineering/DroidBench> (ex.:
   `GeneralJava/SourceCodeSpecific1.apk`, pasta `EmulatorDetection`) e coloque-os aqui. O gabarito
   deles é conferido no código-fonte do próprio DroidBench.

Os testes de integração **pulam** (não falham) quando o APK esperado não está nesta pasta.

## A pasta `android-platforms` (exigida pelo FlowDroid)

O FlowDroid precisa do `android.jar` da API usada por cada APK, organizado como
`<pasta>/android-NN/android.jar`. Essa pasta é passada em `--platforms` e fica **fora do repositório**.
Há duas opções:

- **Usar o próprio Android SDK** (mais simples, se você já compila `apps-teste/`):
  `--platforms ~/Android/Sdk/platforms`. Ele só tem as APIs que você instalou com o `sdkmanager`.
  Instale também a do `targetSdk` dos APKs que for analisar.
- **Baixar a coleção completa** (todas as APIs, vários GB):

  ```bash
  git clone --depth 1 https://github.com/Sable/android-platforms ~/android-platforms
  ```

  e use `--platforms ~/android-platforms`.

Exemplo:

```bash
java -jar target/flowz3.jar \
  --apk apks/app01-inteiros.apk \
  --platforms ~/Android/Sdk/platforms \
  --out saida/app01-inteiros.json
```
