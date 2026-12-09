# Imagem de demonstração do flowz3: o visualizador com os resultados já gerados (demo/resultados),
# sem APKs, sem Android SDK e sem aparelho. Veja docs/DEPLOY.md.
#
#   docker build -t flowz3 .          (ou: podman build -t flowz3 .)
#   docker run --rm -p 127.0.0.1:8765:8765 flowz3
#   abra http://localhost:8765/

# ---------- Etapa 1: compila o jar ----------
# --platform=$BUILDPLATFORM: o jar é o mesmo em toda arquitetura, então ele é compilado uma vez só,
# na arquitetura de quem constrói (sem emular arm64 no CI, que seria muito lento).
FROM --platform=$BUILDPLATFORM docker.io/library/maven:3.9-eclipse-temurin-17 AS compilacao
WORKDIR /fonte
# Primeiro só o pom.xml: a camada das dependências fica em cache enquanto ele não muda.
COPY pom.xml .
RUN mvn -q -B dependency:go-offline
COPY src ./src
# Os testes rodam no CI (mvn package) antes desta imagem; aqui só empacotamos.
RUN mvn -q -B package -DskipTests

# ---------- Etapa 2: o que roda ----------
FROM docker.io/library/eclipse-temurin:17-jre
LABEL org.opencontainers.image.title="flowz3" \
      org.opencontainers.image.description="FlowDroid + Z3: visualizador com os resultados da release" \
      org.opencontainers.image.licenses="NOASSERTION"

WORKDIR /app
COPY --from=compilacao /fonte/target/flowz3.jar /app/flowz3.jar
COPY config ./config
# Só o código dos apps de teste (a janela "Código"); build/ fica de fora pelo .dockerignore.
COPY apps-teste ./apps-teste
COPY demo/resultados ./resultados
COPY docker/entrada.sh /usr/local/bin/flowz3

# Usuário sem privilégios (o temurin já traz um usuário "ubuntu" com uid 1000).
RUN chmod 755 /usr/local/bin/flowz3 && mkdir -p /trabalho && chown 1000:1000 /trabalho
USER 1000:1000

EXPOSE 8765
ENTRYPOINT ["flowz3"]
CMD ["visualizar"]
