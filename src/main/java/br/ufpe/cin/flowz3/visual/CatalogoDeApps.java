package br.ufpe.cin.flowz3.visual;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;

/**
 * Descobre os apps a mostrar juntando três pastas pelo <b>nome do APK</b>:
 * <pre>
 *   pastaDeApks/NOME.apk                       o app
 *   pastaDeFontes/NOME/src/main/java/          o código (projeto Gradle)  — ou pastaDeFontes/NOME/
 *   pastaDeAnalises/NOME.json                  a saída do flowz3 (java -jar flowz3.jar --out ...)
 * </pre>
 * Só o APK é obrigatório. Não há nada fixo sobre apps específicos: qualquer APK que siga a
 * convenção aparece. A lista é refeita a cada pedido, então um JSON novo aparece sem reiniciar.
 */
public final class CatalogoDeApps {

    private static final Logger LOG = LoggerFactory.getLogger(CatalogoDeApps.class);

    private final Path pastaDeApks;
    private final Path pastaDeFontes;
    private final Path pastaDeAnalises;
    private final Optional<Path> aapt2;
    /** Nome do pacote por APK; ler com o aapt2 custa ~50 ms, então guardamos (como um functools.cache). */
    private final Map<String, String> pacotes = new ConcurrentHashMap<>();

    /**
     * @param pastaDeApks     pasta com os {@code .apk}
     * @param pastaDeFontes   pasta com uma subpasta de código por app (pode não existir)
     * @param pastaDeAnalises pasta com os JSONs do flowz3 (pode não existir)
     * @param aapt2           ferramenta do SDK para ler o pacote do APK, se houver
     */
    public CatalogoDeApps(Path pastaDeApks, Path pastaDeFontes, Path pastaDeAnalises, Optional<Path> aapt2) {
        this.pastaDeApks = pastaDeApks;
        this.pastaDeFontes = pastaDeFontes;
        this.pastaDeAnalises = pastaDeAnalises;
        this.aapt2 = aapt2;
    }

    /** Lista os apps, em ordem alfabética. */
    public List<AppVisual> listar() throws IOException {
        List<AppVisual> apps = new ArrayList<>();
        try (Stream<Path> arquivos = Files.list(pastaDeApks)) {
            for (Path apk : arquivos.filter(p -> p.toString().endsWith(".apk")).sorted().toList()) {
                String nome = apk.getFileName().toString().replaceFirst("\\.apk$", "");
                apps.add(new AppVisual(nome, apk, acharFontes(nome), acharAnalise(nome), pacoteDe(apk)));
            }
        }
        return apps;
    }

    /** O app com esse nome, se existir. */
    public Optional<AppVisual> buscar(String nome) throws IOException {
        return listar().stream().filter(a -> a.nome().equals(nome)).findFirst();
    }

    private Path acharFontes(String nome) {
        Path projeto = pastaDeFontes.resolve(nome);
        Path gradle = projeto.resolve("src/main/java");
        if (Files.isDirectory(gradle)) {
            return gradle;
        }
        return Files.isDirectory(projeto) ? projeto : null;
    }

    private Path acharAnalise(String nome) {
        Path json = pastaDeAnalises.resolve(nome + ".json");
        return Files.isRegularFile(json) ? json : null;
    }

    private String pacoteDe(Path apk) {
        if (aapt2.isEmpty()) {
            return null;
        }
        String chave = apk.toAbsolutePath() + "@" + ultimaModificacao(apk);
        return pacotes.computeIfAbsent(chave, k -> lerPacote(apk));
    }

    /** {@code aapt2 dump packagename app.apk} escreve só o nome do pacote. */
    private String lerPacote(Path apk) {
        try {
            String saida = ComandoExterno.executarTexto(
                    List.of(aapt2.get().toString(), "dump", "packagename", apk.toString()), Duration.ofSeconds(20));
            String pacote = saida.strip();
            return pacote.isEmpty() ? null : pacote;
        } catch (IOException e) {
            LOG.warn("Não consegui ler o pacote de {}: {}", apk, e.getMessage());
            return null; // ConcurrentHashMap não guarda null: tentamos de novo no próximo pedido
        }
    }

    private static long ultimaModificacao(Path arquivo) {
        try {
            return Files.getLastModifiedTime(arquivo).toMillis();
        } catch (IOException e) {
            return 0;
        }
    }
}
