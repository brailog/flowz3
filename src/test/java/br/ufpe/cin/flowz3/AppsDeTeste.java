package br.ufpe.cin.flowz3;

import br.ufpe.cin.flowz3.flowdroid.AnalisadorFlowDroid;
import br.ufpe.cin.flowz3.flowdroid.FluxoTaint;
import br.ufpe.cin.flowz3.relatorio.GeradorDeRelatorio;
import br.ufpe.cin.flowz3.relatorio.Relatorio;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Utilitários dos testes que usam os apps de {@code apps-teste/} e os APKs de {@code apks/}.
 *
 * <p>Só os <b>testes</b> conhecem os apps de teste; o código da ferramenta ({@code src/main}) não.
 */
public final class AppsDeTeste {

    public static final Path APPS_TESTE = Path.of("apps-teste");
    public static final Path APKS = Path.of("apks");
    public static final Path SOURCES_SINKS = Path.of("config/SourcesAndSinks.txt");

    private AppsDeTeste() {
    }

    /** Nomes dos apps que têm gabarito, ex.: "app01-inteiros". */
    public static Stream<String> appsComGabarito() throws IOException {
        // Em Python: sorted(p.parent.name for p in Path("apps-teste").glob("app*/gabarito.json"))
        try (Stream<Path> pastas = Files.list(APPS_TESTE)) {
            return pastas
                    .filter(p -> p.getFileName().toString().startsWith("app"))
                    .filter(p -> Files.isRegularFile(p.resolve("gabarito.json")))
                    .map(p -> p.getFileName().toString())
                    .sorted()
                    .toList()
                    .stream();
        }
    }

    /**
     * Roda a ferramenta inteira (FlowDroid + relatório) num app de teste. Se faltar o APK ou a
     * pasta de plataformas, o teste é <b>pulado</b> (não falha), como manda o REGRAS.md.
     */
    public static Relatorio analisar(String app, int k) throws IOException {
        Path apk = APKS.resolve(app + ".apk");
        Path plataformas = pastaDePlataformas();
        assumeTrue(Files.isRegularFile(apk), "APK ausente (rode apps-teste/copiar-apks.sh): " + apk);
        assumeTrue(Files.isDirectory(plataformas), "pasta de plataformas ausente: " + plataformas);
        long inicio = System.nanoTime();
        List<FluxoTaint> fluxos = new AnalisadorFlowDroid(plataformas, SOURCES_SINKS).analisar(apk);
        long tempo = (System.nanoTime() - inicio) / 1_000_000;
        Relatorio.Configuracao config = new Relatorio.Configuracao(k, 5000, SOURCES_SINKS.toString(),
                AnalisadorFlowDroid.TAINT_WRAPPER);
        return new GeradorDeRelatorio(config).gerar(apk, fluxos, tempo);
    }

    /** O {@code gabarito.json} do app. */
    public static JsonObject lerGabarito(String app) throws IOException {
        String texto = Files.readString(APPS_TESTE.resolve(app).resolve("gabarito.json"));
        return JsonParser.parseString(texto).getAsJsonObject();
    }

    /**
     * Pasta de plataformas: variável de ambiente {@code FLOWZ3_PLATFORMS}, ou
     * {@code $ANDROID_HOME/platforms}, ou {@code ~/Android/Sdk/platforms}, nessa ordem.
     */
    public static Path pastaDePlataformas() {
        String variavel = System.getenv("FLOWZ3_PLATFORMS");
        if (variavel != null && !variavel.isBlank()) {
            return Path.of(variavel);
        }
        String androidHome = System.getenv("ANDROID_HOME");
        if (androidHome != null && !androidHome.isBlank()) {
            return Path.of(androidHome, "platforms");
        }
        return Path.of(System.getProperty("user.home"), "Android", "Sdk", "platforms");
    }
}
