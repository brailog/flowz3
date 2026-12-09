package br.ufpe.cin.flowz3.visual;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.net.InetAddress;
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
 * Modo demonstração (imagem Docker): sem APKs e sem aparelho, o visualizador mostra os resultados
 * já gerados a partir dos JSONs e do código.
 */
class ModoDemonstracaoTest {

    private static final String JSON = "{\"resumo\": {\"total\": 0, \"sat\": 0, \"unsat\": 0, \"unknown\": 0}, \"fluxos\": []}";

    /** analises/demo.json + fontes/demo/src/main/java; analises/variante.json sem código; nenhum APK. */
    private static Path[] semApks(Path raiz) throws IOException {
        Path fontes = raiz.resolve("fontes");
        Path analises = Files.createDirectories(raiz.resolve("analises"));
        Files.writeString(Files.createDirectories(fontes.resolve("demo/src/main/java/ex")).resolve("Tela.java"),
                "package ex;\nclass Tela {}\n");
        Files.writeString(analises.resolve("demo.json"), JSON);
        Files.writeString(analises.resolve("variante.json"), JSON);
        return new Path[] {raiz.resolve("apks-que-nao-existem"), fontes, analises};
    }

    @Test
    void listaPeloResultadoQuandoNaoHaApk(@TempDir Path raiz) throws IOException {
        Path[] p = semApks(raiz);
        List<AppVisual> apps = new CatalogoDeApps(p[0], p[1], p[2], Optional.empty()).listar();

        assertEquals(List.of("demo"), apps.stream().map(AppVisual::nome).toList(),
                "JSON sem código (variante) não vira app; pasta de APKs ausente não é erro");
        assertNull(apps.get(0).apk());
        assertEquals(p[2].resolve("demo.json"), apps.get(0).analise());
    }

    @Test
    void droidBenchSemApkListaPelosJsons(@TempDir Path raiz) throws IOException {
        Path resultados = Files.createDirectories(raiz.resolve("droidbench"));
        Files.writeString(resultados.resolve("Cat__Um.json"), JSON);
        Files.writeString(resultados.resolve("Outra__Dois_3.json"), JSON);
        Files.writeString(resultados.resolve("Reflection_ICC__OnlySMS.json"), JSON);
        Files.writeString(resultados.resolve("metricas.json"), "{}");

        CatalogoDroidBench db = new CatalogoDroidBench(resultados, resultados, Optional.empty());
        List<AppVisual> apps = db.listar();

        assertEquals(List.of("Cat/Um", "Outra/Dois_3", "Reflection_ICC/OnlySMS"), apps.stream().map(AppVisual::nome).toList());
        assertNull(apps.get(0).fontes(), "sem projects/, sem código");
        assertTrue(db.buscar("Cat/Um").isPresent(), "buscar não tenta ler o pacote de um APK que não existe");
    }

    @Test
    void servidorSemAparelhoMostraOsResultados(@TempDir Path raiz) throws Exception {
        Path[] p = semApks(raiz);
        Aparelho ausente = new AparelhoAusente();
        try (ServidorVisual servidor = new ServidorVisual(InetAddress.getByName("0.0.0.0"), 0, ausente,
                new TelaAndroid(ausente, 20), new CatalogoDeApps(p[0], p[1], p[2], Optional.empty()), null)) {
            servidor.iniciar();
            HttpClient http = HttpClient.newHttpClient();
            String base = "http://localhost:" + servidor.porta();

            JsonObject lista = JsonParser.parseString(enviar(http, base + "/api/apps", null).body()).getAsJsonObject();
            assertTrue(lista.get("aparelho") == null || lista.get("aparelho").isJsonNull(), "sem aparelho");
            assertEquals("demo", lista.getAsJsonArray("apps").get(0).getAsJsonObject().get("nome").getAsString());
            assertEquals(200, enviar(http, base + "/api/app?nome=demo", null).statusCode());

            HttpResponse<String> tela = enviar(http, base + "/api/tela?depois=0", null);
            assertEquals(503, tela.statusCode());
            assertTrue(tela.body().contains("Modo demonstração"), tela.body());

            HttpResponse<String> instalar = enviar(http, base + "/api/instalar", "{\"nome\": \"demo\"}");
            assertEquals(400, instalar.statusCode());
            assertTrue(instalar.body().contains("não há o APK"), instalar.body());
        }
    }

    private static HttpResponse<String> enviar(HttpClient http, String url, String corpoJson) throws Exception {
        HttpRequest.Builder pedido = HttpRequest.newBuilder(URI.create(url));
        if (corpoJson != null) {
            pedido.header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(corpoJson));
        }
        return http.send(pedido.build(), HttpResponse.BodyHandlers.ofString());
    }
}
