package br.ufpe.cin.flowz3.flowdroid;

import br.ufpe.cin.flowz3.condicoes.CondicoesDoFluxo;
import br.ufpe.cin.flowz3.condicoes.ExtratorDeCondicoesDeControle;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Teste de integração da F1.1: roda o FlowDroid em cada APK de {@code apks/} e compara com o
 * {@code gabarito.json} do app correspondente em {@code apps-teste/}.
 *
 * <p>Confere o que já está pronto: a quantidade de fluxos e a linha de cada sink (F1.1) e, quando o
 * gabarito traz o campo {@code condicoes}, a quantidade de condições de controle de cada fluxo
 * (F1.2). Os vereditos (SAT/UNSAT) entram nos testes da F1.4 em diante.
 *
 * <p>Os apps são descobertos sozinhos (todo {@code apps-teste/app*}/gabarito.json), então um app
 * novo entra no teste sem mexer aqui. Sem o APK ou sem a pasta de plataformas, o teste é
 * <b>pulado</b> (não falha), como manda o REGRAS.md.
 *
 * <p>A pasta de plataformas vem da variável de ambiente {@code FLOWZ3_PLATFORMS}, ou de
 * {@code $ANDROID_HOME/platforms}, ou de {@code ~/Android/Sdk/platforms}, nessa ordem.
 */
class FlowDroidIntegracaoTest {

    private static final Path APPS_TESTE = Path.of("apps-teste");
    private static final Path APKS = Path.of("apks");
    private static final Path SOURCES_SINKS = Path.of("config/SourcesAndSinks.txt");

    /** Lista os nomes dos apps que têm gabarito, ex.: "app01-inteiros". */
    static Stream<String> appsComGabarito() throws IOException {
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

    @ParameterizedTest(name = "{0}")
    @MethodSource("appsComGabarito")
    void fluxosBatemComGabarito(String app) throws IOException {
        Path apk = APKS.resolve(app + ".apk");
        Path plataformas = pastaDePlataformas();
        assumeTrue(Files.isRegularFile(apk), "APK ausente (rode apps-teste/copiar-apks.sh): " + apk);
        assumeTrue(Files.isDirectory(plataformas), "pasta de plataformas ausente: " + plataformas);

        List<Integer> linhasEsperadas = linhasDosSinksNoGabarito(app);
        List<FluxoTaint> fluxos = new AnalisadorFlowDroid(plataformas, SOURCES_SINKS).analisar(apk);

        assertEquals(linhasEsperadas.size(), fluxos.size(), "quantidade de fluxos de " + app);
        List<Integer> linhasObtidas = fluxos.stream().map(f -> f.sink().linha()).sorted().toList();
        assertEquals(linhasEsperadas, linhasObtidas, "linhas dos sinks de " + app);
        Map<Integer, Integer> condicoesPorLinha = quantidadeDeCondicoesNoGabarito(app);
        ExtratorDeCondicoesDeControle extrator = new ExtratorDeCondicoesDeControle();
        for (FluxoTaint f : fluxos) {
            assertEquals(true, f.temCaminho(), "fluxo " + f.id() + " sem caminho reconstruído");
            Integer esperadas = condicoesPorLinha.get(f.sink().linha());
            if (esperadas != null) {
                CondicoesDoFluxo extraidas = extrator.extrair(f);
                assertEquals(esperadas, extraidas.condicoes().size(),
                        "condições do fluxo com sink na linha " + f.sink().linha() + ": " + extraidas.condicoes());
            }
        }
    }

    /** Lê, para cada fluxo do gabarito que tem o campo {@code condicoes}, linha_sink → quantidade. */
    private static Map<Integer, Integer> quantidadeDeCondicoesNoGabarito(String app) throws IOException {
        Map<Integer, Integer> quantidades = new HashMap<>();
        for (JsonElement e : lerGabarito(app).getAsJsonArray("fluxos")) {
            JsonObject fluxo = e.getAsJsonObject();
            if (fluxo.has("condicoes")) {
                quantidades.put(fluxo.get("linha_sink").getAsInt(), fluxo.getAsJsonArray("condicoes").size());
            }
        }
        return quantidades;
    }

    private static JsonObject lerGabarito(String app) throws IOException {
        String texto = Files.readString(APPS_TESTE.resolve(app).resolve("gabarito.json"));
        return JsonParser.parseString(texto).getAsJsonObject();
    }

    /** Lê {@code fluxos[*].linha_sink} do gabarito, em ordem crescente. */
    private static List<Integer> linhasDosSinksNoGabarito(String app) throws IOException {
        List<Integer> linhas = new ArrayList<>();
        for (JsonElement fluxo : lerGabarito(app).getAsJsonArray("fluxos")) {
            linhas.add(fluxo.getAsJsonObject().get("linha_sink").getAsInt());
        }
        linhas.sort(null);
        return linhas;
    }

    private static Path pastaDePlataformas() {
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
