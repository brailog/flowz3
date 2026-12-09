package br.ufpe.cin.flowz3.visual;


import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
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
public final class CatalogoDeApps implements Catalogo {

    private final Path pastaDeApks;
    private final Path pastaDeFontes;
    private final Path pastaDeAnalises;
    private final LeitorDePacote pacotes;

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
        this.pacotes = new LeitorDePacote(aapt2);
    }

    /** Lista os apps, em ordem alfabética. */
    @Override
    public List<AppVisual> listar() throws IOException {
        List<AppVisual> apps = new ArrayList<>();
        try (Stream<Path> arquivos = Files.list(pastaDeApks)) {
            for (Path apk : arquivos.filter(p -> p.toString().endsWith(".apk")).sorted().toList()) {
                String nome = apk.getFileName().toString().replaceFirst("\\.apk$", "");
                apps.add(new AppVisual(nome, apk, acharFontes(nome), acharAnalise(nome), pacotes.pacoteDe(apk)));
            }
        }
        return apps;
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

}
