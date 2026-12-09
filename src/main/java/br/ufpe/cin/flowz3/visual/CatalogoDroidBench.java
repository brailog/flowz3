package br.ufpe.cin.flowz3.visual;

import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * Os apps do DroidBench, na estrutura do repositório dele:
 * <pre>
 *   DROIDBENCH/apk/Categoria/App.apk                      o app
 *   DROIDBENCH/projects/Categoria/App/.../src/main/java    o código
 *   ANALISES/Categoria__App.json                           a saída do flowz3 (avaliacao/droidbench.py)
 *   ANALISES/metricas.json                                 a métrica (gabarito e resultado por app)
 * </pre>
 * O nome de cada app na página é {@code Categoria/App} (há apps com o mesmo nome em categorias
 * diferentes). O pacote Android só é lido ao abrir um app ({@link #buscar}): ler os 180 com o
 * {@code aapt2} levaria ~10 s a cada atualização da lista.
 */
public final class CatalogoDroidBench implements Catalogo {

    private static final Logger LOG = LoggerFactory.getLogger(CatalogoDroidBench.class);

    private final Path droidbench;
    private final Path analises;
    private final LeitorDePacote pacotes;

    /**
     * @param droidbench pasta do DroidBench (com {@code apk/} e {@code projects/})
     * @param analises   pasta com os JSONs e o {@code metricas.json} (padrão: {@code saida/droidbench})
     * @param aapt2      ferramenta do SDK para ler o pacote do APK, se houver
     */
    public CatalogoDroidBench(Path droidbench, Path analises, Optional<Path> aapt2) {
        this.droidbench = droidbench;
        this.analises = analises;
        this.pacotes = new LeitorDePacote(aapt2);
    }

    /**
     * Todos os APKs de {@code apk/<Categoria>/}, em ordem de categoria e nome (sem o pacote). Sem a
     * pasta {@code apk/} (só os resultados, como na imagem Docker de demonstração), lista os apps pelos
     * JSONs {@code Categoria__App.json} da pasta de análises.
     */
    @Override
    public List<AppVisual> listar() throws IOException {
        List<AppVisual> apps = new ArrayList<>();
        Path pastaDeApks = droidbench.resolve("apk");
        if (!Files.isDirectory(pastaDeApks)) {
            return listarPelosResultados();
        }
        try (Stream<Path> categorias = Files.list(pastaDeApks)) {
            for (Path categoria : categorias.filter(Files::isDirectory).sorted().toList()) {
                try (Stream<Path> arquivos = Files.list(categoria)) {
                    for (Path apk : arquivos.filter(p -> p.toString().endsWith(".apk")).sorted().toList()) {
                        apps.add(app(categoria.getFileName().toString(), apk));
                    }
                }
            }
        }
        return apps;
    }

    private List<AppVisual> listarPelosResultados() throws IOException {
        List<AppVisual> apps = new ArrayList<>();
        if (!Files.isDirectory(analises)) {
            return apps;
        }
        try (Stream<Path> arquivos = Files.list(analises)) {
            for (Path json : arquivos.filter(p -> p.getFileName().toString().matches(".+?__.+\\.json")).sorted().toList()) {
                // Separa no primeiro "__": a categoria pode ter "_" (ex.: Reflection_ICC__OnlySMS.json).
                String[] partes = json.getFileName().toString().replaceFirst("\\.json$", "").split("__", 2);
                apps.add(new AppVisual(partes[0] + "/" + partes[1], null, fontes(partes[0], partes[1]), json,
                        null, AppVisual.DROIDBENCH));
            }
        }
        return apps;
    }

    /** O app, já com o pacote lido do APK (para instalar e abrir no aparelho). */
    @Override
    public Optional<AppVisual> buscar(String nome) throws IOException {
        if (!nome.contains("/")) {
            return Optional.empty(); // nome dos apps de teste, não do DroidBench
        }
        return listar().stream().filter(a -> a.nome().equals(nome)).findFirst()
                .map(a -> a.apk() == null ? a : a.comPacote(pacotes.pacoteDe(a.apk())));
    }

    private AppVisual app(String categoria, Path apk) {
        String app = apk.getFileName().toString().replaceFirst("\\.apk$", "");
        Path json = analises.resolve(categoria + "__" + app + ".json");
        return new AppVisual(categoria + "/" + app, apk, fontes(categoria, app),
                Files.isRegularFile(json) ? json : null, null, AppVisual.DROIDBENCH);
    }

    /**
     * Pasta {@code src/main/java} do projeto: quase sempre {@code app/src/main/java}; nos outros
     * casos, a primeira que aparecer (fora de {@code build/}).
     */
    private Path fontes(String categoria, String app) {
        Path projeto = droidbench.resolve("projects").resolve(categoria).resolve(app);
        Path comum = projeto.resolve("app/src/main/java");
        if (Files.isDirectory(comum)) {
            return comum;
        }
        if (!Files.isDirectory(projeto)) {
            return null;
        }
        try (Stream<Path> pastas = Files.walk(projeto, 6)) {
            return pastas.filter(p -> p.endsWith(Path.of("src", "main", "java")) && Files.isDirectory(p))
                    .filter(p -> !p.toString().contains("/build/")).sorted().findFirst().orElse(null);
        } catch (IOException e) {
            LOG.warn("Não consegui procurar o código de {}/{}: {}", categoria, app, e.getMessage());
            return null;
        }
    }

    /**
     * O {@code metricas.json} gerado pelo {@code avaliacao/droidbench.py}, ou vazio se ainda não foi
     * gerado (ou está ilegível).
     */
    public Optional<JsonObject> metricas() {
        Path arquivo = analises.resolve("metricas.json");
        if (!Files.isRegularFile(arquivo)) {
            return Optional.empty();
        }
        try {
            return Optional.of(JsonParser.parseString(Files.readString(arquivo, StandardCharsets.UTF_8)).getAsJsonObject());
        } catch (IOException | JsonParseException | IllegalStateException e) {
            LOG.warn("metricas.json ilegível ({}): {}", arquivo, e.getMessage());
            return Optional.empty();
        }
    }

    /** O resultado de um app ({@code apps["Categoria/App"]} do {@code metricas.json}), se houver. */
    public Optional<JsonObject> resultadoDo(String nome) {
        return metricas().map(m -> m.getAsJsonObject("apps"))
                .filter(apps -> apps.has(nome))
                .map(apps -> apps.getAsJsonObject(nome));
    }
}
