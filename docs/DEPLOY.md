# Deploy: imagem Docker e release

O flowz3 tem uma **imagem de demonstração** no Docker Hub. Ela abre o visualizador com os resultados
da release: código dos apps de teste, grafo, fluxos com o veredito e o modelo do Z3, e a métrica do
DroidBench. Não precisa de Java, Android SDK, APK nem emulador: só Docker ou Podman.

> Esta é a versão básica. Não há aparelho Android dentro do contêiner, então a janela "Aparelho"
> mostra um aviso e os botões de ação não fazem nada. Para controlar um emulador, rode o visualizador
> fora do contêiner (`./flowz3.sh -v`, ver `docs/VISUALIZADOR.md`).

## 1. Usar a imagem

Troque `USUARIO` pelo usuário do Docker Hub que publica a imagem.

```sh
docker pull docker.io/USUARIO/flowz3:latest
docker run --rm -p 127.0.0.1:8765:8765 docker.io/USUARIO/flowz3:latest
```

Abra <http://localhost:8765/>. Para sair, use `Ctrl+C`.

O `127.0.0.1:` no `-p` faz só o seu computador acessar o visualizador, não a rede local: ele não tem
login.

| Sistema | Como rodar |
|---|---|
| **Ubuntu** | Instale o Docker Engine (ou `sudo apt install podman`) e use os comandos acima. Com Docker sem `sudo`, entre no grupo `docker`. |
| **Bazzite** (e outros Fedora Atomic) | O Podman já vem instalado e roda sem root: troque `docker` por `podman`. Use o nome completo `docker.io/...`: sem ele o Podman pergunta de qual registro baixar. |
| **macOS** (Intel e Apple Silicon) | Docker Desktop ou Podman Desktop. A imagem tem versão `arm64`, então roda nativa nos Macs M1/M2/M3/M4. |
| **Windows 10/11** | Docker Desktop ou Podman Desktop (os dois usam WSL 2). Os comandos são iguais no PowerShell. |

Com o `compose.yaml` da raiz do repositório:

```sh
FLOWZ3_IMAGEM=docker.io/USUARIO/flowz3:latest docker compose up     # ou: podman compose up
docker compose up --build                                          # constrói a partir do código
```

### Analisar um APK seu (opcional)

O FlowDroid precisa do `android.jar` da plataforma Android. Ele faz parte do Android SDK, cuja licença
não permite redistribuí-lo, por isso a imagem **não** o traz. Monte o SDK da sua máquina em `/sdk`:

```sh
docker run --rm -v "$HOME/Android/Sdk:/sdk:ro" -v "$PWD:/trabalho" docker.io/USUARIO/flowz3 \
  analisar --apk /trabalho/meuapp.apk --out /trabalho/meuapp.json
```

- Outra pasta de plataformas: `-e FLOWZ3_PLATFORMS=/caminho/no/conteiner`. A pasta precisa ter
  `android-NN/android.jar`.
- **Windows (PowerShell):** troque `$HOME/Android/Sdk` por `$env:LOCALAPPDATA\Android\Sdk` e `$PWD`
  por `${PWD}`.
- **Bazzite (SELinux):** se aparecer "permission denied" na pasta montada, acrescente
  `--security-opt label=disable`.

O `aapt2` é usado só pelo visualizador com aparelho, para ler o nome do pacote. No modo demonstração
ele não faz falta.

Outros comandos da imagem: `flowz3 ajuda`, `flowz3 visualizar [opções do visualizador]`.

## 2. O que tem na imagem

| Caminho | Origem | Para quê |
|---|---|---|
| `/app/flowz3.jar` | `mvn package` (etapa 1 do `Dockerfile`) | a ferramenta e o visualizador |
| `/app/apps-teste/` | `apps-teste/` (só o código, sem `build/`) | janela "Código" dos apps de teste |
| `/app/resultados/` | `demo/resultados/` | os JSONs da análise (apps de teste e DroidBench) e o `metricas.json` |
| `/app/config/` | `config/` | `SourcesAndSinks.txt`, usado pelo `analisar` |

A imagem não traz APKs, Android SDK, adb nem o código do DroidBench, que não declara licença. Os apps
do DroidBench aparecem com o grafo e os fluxos, mas sem a janela de código.

A imagem base é `eclipse-temurin:17-jre`, para `linux/amd64` e `linux/arm64`. O Z3 vem dentro do jar
(z3-turnkey), com as bibliotecas nativas dessas duas arquiteturas. O processo roda como usuário sem
privilégios (uid 1000).

**Modo demonstração no código:**
- `VisualizarMain --sem-aparelho` usa o `AparelhoAusente` no lugar do adb.
- `--escutar 0.0.0.0` é necessário dentro do contêiner. A checagem do cabeçalho `Host` continua
  valendo.
- Os catálogos listam os apps pelos JSONs quando não há APK.

## 3. Atualizar os resultados da demonstração

A imagem mostra o que está em `demo/resultados/`, que é versionada. A pasta `saida/` não é. Antes de
uma release com resultados novos:

```sh
./flowz3.sh                    # apps de teste → saida/*.json
./flowz3.sh -b ../DroidBench   # DroidBench → saida/droidbench/
./demo/atualizar.sh            # copia para demo/resultados/
```

Depois faça o commit de `demo/resultados/`.

## 4. Release com um botão (GitHub Actions)

O workflow `.github/workflows/release.yml` roda **só quando alguém aperta o botão**: GitHub →
**Actions** → **Release** → **Run workflow**. No campo "versao", escreva, por exemplo, `1.0.0`. Com o
campo vazio, ele usa a última tag com o último número + 1, ou `0.1.0` na primeira release.

**Configuração, uma vez só**, em Settings → Secrets and variables → Actions:

| Tipo | Nome | Valor |
|---|---|---|
| Secret | `DOCKERHUB_USERNAME` | seu usuário do Docker Hub |
| Secret | `DOCKERHUB_TOKEN` | token criado em Docker Hub → Account settings → Personal access tokens, com permissão *Read & Write*. Não use a senha. |

Como o usuário também é segredo, o GitHub o troca por `***` nos logs do Actions, inclusive no nome
da imagem. As notas da release e o Docker Hub mostram o nome normalmente.

**O que ele faz**, parando no primeiro erro:

1. Confere a configuração e calcula a versão. Recusa uma tag que já exista.
2. `mvn package`: compila e roda todos os testes.
3. Constrói a imagem para amd64 e arm64 e a envia como `USUARIO/flowz3:VERSAO` e
   `USUARIO/flowz3:latest`.
4. Monta as notas com `git log <tag anterior>..HEAD`: um item por commit, com mensagem e hash curto.
   Como tudo vai direto na `main`, sem pull requests, as notas vêm dos commits, e não do gerador
   automático do GitHub, que depende de PRs. Por isso, mensagens de commit claras viram notas claras.
5. Cria a tag `vVERSAO` no commit atual da `main` e a Release, com as notas e o `flowz3.jar` anexado.

A tag é criada pelo workflow, mas só quando uma pessoa aperta o botão.

**O que ainda não foi testado:**
- O workflow só roda no GitHub, então a primeira execução real é a sua.
- A imagem foi construída e testada no Linux (Podman, amd64), mas não no macOS nem no Windows.
