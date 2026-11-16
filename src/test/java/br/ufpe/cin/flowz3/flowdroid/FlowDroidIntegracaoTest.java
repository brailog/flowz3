package br.ufpe.cin.flowz3.flowdroid;

import br.ufpe.cin.flowz3.condicoes.CondicoesDoFluxo;
import br.ufpe.cin.flowz3.condicoes.ExtratorDeCondicoesDeControle;
import br.ufpe.cin.flowz3.condicoes.FormulaDoCaminho;
import br.ufpe.cin.flowz3.condicoes.TradutorDeCondicoes;
import br.ufpe.cin.flowz3.z3.AvaliadorDeCaminho;
import br.ufpe.cin.flowz3.z3.ResultadoDoFluxo;
import br.ufpe.cin.flowz3.z3.Veredito;
import br.ufpe.cin.flowz3.z3.VerificadorZ3;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Teste de integração: roda a ferramenta em cada APK de {@code apks/} e compara com o
 * {@code gabarito.json} do app correspondente em {@code apps-teste/}.
 *
 * <p>Confere o que já está pronto:
 * <ul>
 *   <li>F1.1: quantidade de fluxos e linha de cada sink;</li>
 *   <li>F1.2: quantidade de condições de controle (quando o gabarito traz {@code condicoes});</li>
 *   <li>F1.3: <b>soundiness</b>, ou seja, se o gabarito não aceita UNSAT, a ferramenta não pode dizer UNSAT;</li>
 *   <li>F1.4: veredito igual ao do gabarito ({@code veredito} ou um dos {@code vereditos_aceitos}) e,
 *       quando é SAT e o gabarito traz {@code modelo_exemplo}, as mesmas variáveis no modelo.</li>
 * </ul>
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
    void ferramentaBateComGabarito(String app) throws IOException {
        Path apk = APKS.resolve(app + ".apk");
        Path plataformas = pastaDePlataformas();
        assumeTrue(Files.isRegularFile(apk), "APK ausente (rode apps-teste/copiar-apks.sh): " + apk);
        assumeTrue(Files.isDirectory(plataformas), "pasta de plataformas ausente: " + plataformas);

        Map<Integer, JsonObject> gabarito = fluxosDoGabaritoPorLinhaDoSink(app);
        List<FluxoTaint> fluxos = new AnalisadorFlowDroid(plataformas, SOURCES_SINKS).analisar(apk);

        // F1.1: mesmos fluxos, identificados pela linha do sink
        List<Integer> linhasObtidas = fluxos.stream().map(f -> f.sink().linha()).sorted().toList();
        assertEquals(List.copyOf(gabarito.keySet()), linhasObtidas, "linhas dos sinks de " + app);

        ExtratorDeCondicoesDeControle extrator = new ExtratorDeCondicoesDeControle();
        try (VerificadorZ3 z3 = new VerificadorZ3(5000)) {
            TradutorDeCondicoes tradutor = new TradutorDeCondicoes(z3.contexto());
            AvaliadorDeCaminho avaliador = new AvaliadorDeCaminho(z3);
            for (FluxoTaint f : fluxos) {
                assertTrue(f.temCaminho(), "fluxo " + f.id() + " sem caminho reconstruído");
                JsonObject esperado = gabarito.get(f.sink().linha());
                CondicoesDoFluxo condicoes = extrator.extrair(f);
                conferirQuantidadeDeCondicoes(esperado, condicoes);
                FormulaDoCaminho formula = tradutor.traduzir(condicoes);
                conferirVeredito(esperado, formula, avaliador.avaliar(formula));
            }
        }
    }

    /** F1.2: mesma quantidade de condições que o gabarito (se ele as listar). */
    private static void conferirQuantidadeDeCondicoes(JsonObject esperado, CondicoesDoFluxo obtidas) {
        if (esperado.has("condicoes")) {
            assertEquals(esperado.getAsJsonArray("condicoes").size(), obtidas.condicoes().size(),
                    "condições do fluxo " + esperado.get("nome") + ": " + obtidas.condicoes());
        }
    }

    /**
     * F1.3 e F1.4: o veredito obtido está entre os aceitos pelo gabarito. Um UNSAT não aceito é
     * pior que os outros erros (seria perder um vazamento real), por isso tem mensagem própria.
     */
    private static void conferirVeredito(JsonObject esperado, FormulaDoCaminho formula, ResultadoDoFluxo obtido) {
        List<String> aceitos = vereditosAceitos(esperado);
        String fluxo = "fluxo " + esperado.get("nome");
        if (!aceitos.contains("UNSAT")) {
            assertNotEquals(Veredito.UNSAT, obtido.veredito(),
                    fluxo + " possível virou UNSAT (vazamento real perdido): " + formula.condicoes());
        }
        assertTrue(aceitos.contains(obtido.veredito().name()),
                fluxo + ": esperado " + aceitos + ", obtido " + obtido + " para " + formula.condicoes());
        if (obtido.veredito() == Veredito.SAT && esperado.has("modelo_exemplo")) {
            for (String variavel : esperado.getAsJsonObject("modelo_exemplo").keySet()) {
                assertNotNull(obtido.modelo().get(variavel), fluxo + ": modelo sem a variável " + variavel
                        + ", obtido " + obtido.modelo());
            }
        }
    }

    /** {@code vereditos_aceitos} do gabarito, ou só o {@code veredito} quando não houver a lista. */
    private static List<String> vereditosAceitos(JsonObject fluxo) {
        List<String> aceitos = new ArrayList<>();
        if (fluxo.has("vereditos_aceitos")) {
            fluxo.getAsJsonArray("vereditos_aceitos").forEach(v -> aceitos.add(v.getAsString()));
        } else if (fluxo.has("veredito")) {
            aceitos.add(fluxo.get("veredito").getAsString());
        }
        return aceitos;
    }

    /** Lê os fluxos do gabarito, indexados (e ordenados) pela linha do sink. */
    private static Map<Integer, JsonObject> fluxosDoGabaritoPorLinhaDoSink(String app) throws IOException {
        String texto = Files.readString(APPS_TESTE.resolve(app).resolve("gabarito.json"));
        JsonObject gabarito = JsonParser.parseString(texto).getAsJsonObject();
        Map<Integer, JsonObject> porLinha = new TreeMap<>();
        for (JsonElement e : gabarito.getAsJsonArray("fluxos")) {
            JsonObject fluxo = e.getAsJsonObject();
            porLinha.put(fluxo.get("linha_sink").getAsInt(), fluxo);
        }
        return porLinha;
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
