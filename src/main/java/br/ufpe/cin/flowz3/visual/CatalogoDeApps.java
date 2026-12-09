package br.ufpe.cin.flowz3.visual;


import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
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

    /**
     * Lista os apps, em ordem alfabética: cada {@code NOME.apk} e também cada {@code NOME.json} que
     * tenha o código em {@code pastaDeFontes/NOME}, mesmo sem o APK. O segundo caso serve para mostrar
     * resultados já gerados sem os APKs (a imagem Docker de demonstração); sem APK, o app não pode ser
     * instalado, mas código, grafo e fluxos aparecem.
     */
    @Override
    public List<AppVisual> listar() throws IOException {
        // TreeMap: o dict do Python, mas sempre em ordem de chave (o nome do app).
        Map<String, Path> apks = new TreeMap<>();
        for (Path apk : arquivosCom(pastaDeApks, ".apk")) {
            apks.put(apk.getFileName().toString().replaceFirst("\\.apk$", ""), apk);
        }
        for (Path json : arquivosCom(pastaDeAnalises, ".json")) {
            String nome = json.getFileName().toString().replaceFirst("\\.json$", "");
            if (!apks.containsKey(nome) && acharFontes(nome) != null) {
                apks.put(nome, null);
            }
        }
        List<AppVisual> apps = new ArrayList<>();
        apks.forEach((nome, apk) -> apps.add(new AppVisual(nome, apk, acharFontes(nome), acharAnalise(nome),
                apk == null ? null : pacotes.pacoteDe(apk))));
        return apps;
    }

    /** Arquivos da pasta (sem subpastas) com a extensão, ou nenhum se a pasta não existe. */
    private static List<Path> arquivosCom(Path pasta, String extensao) throws IOException {
        if (!Files.isDirectory(pasta)) {
            return List.of();
        }
        try (Stream<Path> arquivos = Files.list(pasta)) {
            return arquivos.filter(p -> p.toString().endsWith(extensao) && Files.isRegularFile(p)).sorted().toList();
        }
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
