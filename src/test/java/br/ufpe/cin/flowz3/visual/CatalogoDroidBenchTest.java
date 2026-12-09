package br.ufpe.cin.flowz3.visual;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link CatalogoDroidBench} e a rota {@code /api/droidbench}, com uma pasta falsa na estrutura do
 * DroidBench (apk/Categoria/App.apk, projects/Categoria/App/app/src/main/java).
 */
class CatalogoDroidBenchTest {

    private static final String METRICAS = """
            {"gerado_em": "hoje", "legenda": "", "categorias": [], "totais": {}, "avisos": [],
             "apps": {"Cat/Um": {"categoria": "Cat", "nome": "Um", "esperados": 0,
                      "sinks": [{"arquivo": "a/Main.java", "linha": 7, "rotulo": "não vaza", "comentario": "//sink, no leak"}]}}}
            """;

    /** Monta {@code raiz/db} (DroidBench) e {@code raiz/saida} (análises); devolve as duas pastas. */
    private static Path[] pastaFalsa(Path raiz, boolean comMetrica) throws Exception {
        Path db = raiz.resolve("db");
        Files.createDirectories(db.resolve("apk/Cat"));
        Files.createDirectories(db.resolve("apk/Outra"));
        Files.write(db.resolve("apk/Cat/Um.apk"), new byte[] {1});
        Files.write(db.resolve("apk/Cat/Dois.apk"), new byte[] {1});
        Files.write(db.resolve("apk/Outra/Tres.apk"), new byte[] {1});
        Path java = Files.createDirectories(db.resolve("projects/Cat/Um/app/src/main/java/a"));
        Files.writeString(java.resolve("Main.java"), "class Main {}\n");
        // Projeto fora do padrão "app/": a pasta src/main/java é procurada.
        Files.createDirectories(db.resolve("projects/Outra/Tres/modulo/src/main/java"));
        Path saida = Files.createDirectories(raiz.resolve("saida"));
        Files.writeString(saida.resolve("Cat__Um.json"), "{\"resumo\": {\"total\": 1, \"sat\": 0, \"unsat\": 1, \"unknown\": 0}, \"fluxos\": []}");
        if (comMetrica) {
            Files.writeString(saida.resolve("metricas.json"), METRICAS);
        }
        return new Path[] {db, saida};
    }

    @Test
    void listaPorCategoriaComCodigoEAnalise(@TempDir Path raiz) throws Exception {
        Path[] p = pastaFalsa(raiz, true);
        List<AppVisual> apps = new CatalogoDroidBench(p[0], p[1], Optional.empty()).listar();
        assertEquals(List.of("Cat/Dois", "Cat/Um", "Outra/Tres"), apps.stream().map(AppVisual::nome).toList());
        AppVisual um = apps.get(1);
        assertEquals(AppVisual.DROIDBENCH, um.grupo());
        assertEquals(p[0].resolve("projects/Cat/Um/app/src/main/java"), um.fontes());
        assertEquals(p[1].resolve("Cat__Um.json"), um.analise());
        assertNull(apps.get(0).fontes(), "Dois não tem projeto");
        assertNull(apps.get(0).analise(), "Dois não foi analisado");
        assertEquals(p[0].resolve("projects/Outra/Tres/modulo/src/main/java"), apps.get(2).fontes());
    }

    @Test
    void buscaSoNomesDoDroidBench(@TempDir Path raiz) throws Exception {
        Path[] p = pastaFalsa(raiz, true);
        CatalogoDroidBench db = new CatalogoDroidBench(p[0], p[1], Optional.empty());
        assertTrue(db.buscar("Cat/Um").isPresent());
        assertTrue(db.buscar("Um").isEmpty(), "sem categoria é nome dos apps de teste");
        assertEquals(7, db.resultadoDo("Cat/Um").orElseThrow()
                .getAsJsonArray("sinks").get(0).getAsJsonObject().get("linha").getAsInt());
        assertTrue(db.resultadoDo("Cat/Dois").isEmpty());
    }

    @Test
    void semMetricaFicaVazio(@TempDir Path raiz) throws Exception {
        Path[] p = pastaFalsa(raiz, false);
        assertTrue(new CatalogoDroidBench(p[0], p[1], Optional.empty()).metricas().isEmpty());
    }

    @Test
    void servidorJuntaOsGruposEEntregaAMetrica(@TempDir Path raiz) throws Exception {
        Path[] p = pastaFalsa(raiz, true);
        Path apks = Files.createDirectories(raiz.resolve("apks"));
        Files.write(apks.resolve("demo.apk"), new byte[] {1});
        var aparelho = new ServidorVisualTest.AparelhoFalso(UtilitariosVisuaisTest.png(10, 20));
        CatalogoDeApps apps = new CatalogoDeApps(apks, raiz.resolve("fontes"), raiz.resolve("analises"), Optional.empty());
        try (ServidorVisual servidor = new ServidorVisual(0, aparelho, new TelaAndroid(aparelho, 20), apps,
                new CatalogoDroidBench(p[0], p[1], Optional.empty()))) {
            servidor.iniciar();
            HttpClient http = HttpClient.newHttpClient();
            java.util.function.Function<String, HttpResponse<String>> get = caminho -> {
                try {
                    return http.send(HttpRequest.newBuilder(URI.create("http://localhost:" + servidor.porta() + caminho)).build(),
                            HttpResponse.BodyHandlers.ofString());
                } catch (Exception e) {
                    throw new IllegalStateException(e);
                }
            };
            JsonObject lista = JsonParser.parseString(get.apply("/api/apps").body()).getAsJsonObject();
            assertTrue(lista.get("tem_droidbench").getAsBoolean());
            assertEquals(4, lista.getAsJsonArray("apps").size(), "demo + 3 do DroidBench");
            assertEquals("apps", lista.getAsJsonArray("apps").get(0).getAsJsonObject().get("grupo").getAsString());

            HttpResponse<String> metrica = get.apply("/api/droidbench");
            assertEquals(200, metrica.statusCode());
            assertEquals("hoje", JsonParser.parseString(metrica.body()).getAsJsonObject().get("gerado_em").getAsString());

            JsonObject painel = JsonParser.parseString(get.apply("/api/app?nome=Cat%2FUm").body()).getAsJsonObject();
            assertEquals("droidbench", painel.get("grupo").getAsString());
            assertEquals("não vaza", painel.getAsJsonObject("gabarito").getAsJsonArray("sinks")
                    .get(0).getAsJsonObject().get("rotulo").getAsString());
            assertEquals("a.Main", painel.getAsJsonArray("arquivos").get(0).getAsJsonObject().get("classe").getAsString());
        }
    }

    @Test
    void semDroidBenchARotaDa404(@TempDir Path raiz) throws Exception {
        Path apks = Files.createDirectories(raiz.resolve("apks"));
        var aparelho = new ServidorVisualTest.AparelhoFalso(UtilitariosVisuaisTest.png(10, 20));
        try (ServidorVisual servidor = new ServidorVisual(0, aparelho, new TelaAndroid(aparelho, 20),
                new CatalogoDeApps(apks, raiz, raiz, Optional.empty()))) {
            servidor.iniciar();
            HttpResponse<String> r = HttpClient.newHttpClient().send(HttpRequest.newBuilder(
                    URI.create("http://localhost:" + servidor.porta() + "/api/droidbench")).build(), HttpResponse.BodyHandlers.ofString());
            assertEquals(404, r.statusCode());
        }
    }
}
