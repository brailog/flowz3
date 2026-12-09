package br.ufpe.cin.flowz3.visual;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Teste do {@link ServidorVisual} de ponta a ponta (HTTP de verdade numa porta livre), com um
 * {@link Aparelho} falso que só anota o que pediram. Não precisa de emulador.
 */
class ServidorVisualTest {

    /** Aparelho de mentira: devolve um PNG fixo e registra cada comando recebido. */
    static final class AparelhoFalso implements Aparelho {
        final List<String> comandos = new CopyOnWriteArrayList<>();
        final byte[] png;

        AparelhoFalso(byte[] png) {
            this.png = png;
        }

        @Override public String identificacao() { return "falso-1"; }
        @Override public byte[] capturarTelaPng() { return png; }
        @Override public void tocar(int x, int y) { comandos.add("tocar " + x + " " + y); }
        @Override public void arrastar(int x1, int y1, int x2, int y2, int ms) { comandos.add("arrastar " + ms); }
        @Override public void digitar(String texto) { comandos.add("digitar " + texto); }
        @Override public void tecla(int codigo) { comandos.add("tecla " + codigo); }
        @Override public boolean instalado(String pacote) { return true; }
        @Override public void instalar(Path apk) { comandos.add("instalar " + apk.getFileName()); }
        @Override public void abrir(String pacote) { comandos.add("abrir " + pacote); }
    }

    private AparelhoFalso aparelho;
    private ServidorVisual servidor;
    private final HttpClient http = HttpClient.newHttpClient();

    @BeforeEach
    void subir(@TempDir Path raiz) throws IOException {
        Path apks = Files.createDirectories(raiz.resolve("apks"));
        Files.write(apks.resolve("demo.apk"), new byte[] {1});
        aparelho = new AparelhoFalso(UtilitariosVisuaisTest.png(40, 80));
        CatalogoDeApps catalogo = new CatalogoDeApps(apks, raiz.resolve("fontes"), raiz.resolve("analises"), Optional.empty());
        servidor = new ServidorVisual(0, aparelho, new TelaAndroid(aparelho, 20), catalogo);
        servidor.iniciar();
    }

    @AfterEach
    void descer() {
        servidor.close();
    }

    private URI uri(String caminho) {
        return URI.create("http://localhost:" + servidor.porta() + caminho);
    }

    private HttpResponse<String> get(String caminho) throws Exception {
        return http.send(HttpRequest.newBuilder(uri(caminho)).build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> post(String caminho, String json, String tipo) throws Exception {
        return http.send(HttpRequest.newBuilder(uri(caminho)).header("Content-Type", tipo)
                .POST(HttpRequest.BodyPublishers.ofString(json)).build(), HttpResponse.BodyHandlers.ofString());
    }

    @Test
    void entregaAPagina() throws Exception {
        HttpResponse<String> r = get("/");
        assertEquals(200, r.statusCode());
        assertTrue(r.headers().firstValue("Content-Type").orElse("").startsWith("text/html"));
        assertTrue(r.body().contains("principal.js"));
        assertEquals("no-cache", r.headers().firstValue("Cache-Control").orElse(""), "página nova sem precisar limpar o cache");
        for (String arquivo : List.of("principal.js", "util.js", "estado.js", "apps.js", "tela.js", "codigo.js",
                "grafo.js", "fluxos.js", "metrica.js", "janelas.js", "tokens.css", "estilo.css")) {
            assertEquals(200, get("/" + arquivo).statusCode(), arquivo);
        }
        assertTrue(get("/principal.js").headers().firstValue("Content-Type").orElse("").startsWith("text/javascript"),
                "módulo JavaScript precisa do tipo certo, senão o navegador recusa");
        assertEquals(404, get("/../pom.xml").statusCode());
    }

    @Test
    void listaAppsEAparelho() throws Exception {
        JsonObject r = JsonParser.parseString(get("/api/apps").body()).getAsJsonObject();
        assertEquals("falso-1", r.get("aparelho").getAsString());
        assertEquals("demo", r.getAsJsonArray("apps").get(0).getAsJsonObject().get("nome").getAsString());
        assertEquals(404, get("/api/app?nome=nao-existe").statusCode());
    }

    @Test
    void entregaQuadroPngComDimensoes() throws Exception {
        HttpResponse<byte[]> r = http.send(HttpRequest.newBuilder(uri("/api/tela?depois=0")).build(),
                HttpResponse.BodyHandlers.ofByteArray());
        assertEquals(200, r.statusCode());
        assertEquals("40", r.headers().firstValue("X-Largura").orElseThrow());
        assertEquals("80", r.headers().firstValue("X-Altura").orElseThrow());
        assertArrayEquals(aparelho.png, r.body());
    }

    @Test
    void acoesChegamAoAparelho() throws Exception {
        assertEquals(200, post("/api/toque", "{\"x\": 10, \"y\": 20}", "application/json").statusCode());
        assertEquals(200, post("/api/texto", "{\"texto\": \"15\"}", "application/json").statusCode());
        assertEquals(200, post("/api/tecla", "{\"codigo\": 4}", "application/json").statusCode());
        assertEquals(200, post("/api/arrastar", "{\"x1\":0,\"y1\":0,\"x2\":0,\"y2\":9,\"ms\":99999}", "application/json").statusCode());
        assertEquals(List.of("tocar 10 20", "digitar 15", "tecla 4", "arrastar 3000"), aparelho.comandos,
                "o arrastar é limitado a 3000 ms");
    }

    @Test
    void pedidosRuinsSaoRecusados() throws Exception {
        assertEquals(415, post("/api/toque", "{\"x\": 1, \"y\": 2}", "text/plain").statusCode(), "POST precisa ser JSON");
        assertEquals(400, post("/api/toque", "{\"x\": \"a\"}", "application/json").statusCode());
        assertEquals(400, post("/api/texto", "{\"texto\": \"ação\"}", "application/json").statusCode());
        assertEquals(400, post("/api/abrir", "{\"nome\": \"demo\"}", "application/json").statusCode(), "sem pacote (sem aapt2)");
        assertEquals(400, post("/api/toque", "não é json", "application/json").statusCode());
        assertEquals(404, get("/api/nada").statusCode());
    }

    @Test
    void hostDeOutroSiteERecusado() throws IOException {
        // O HttpClient não deixa trocar o cabeçalho Host; por isso, um socket cru (HTTP "na mão").
        try (Socket s = new Socket("127.0.0.1", servidor.porta())) {
            OutputStream out = s.getOutputStream();
            out.write("GET /api/apps HTTP/1.1\r\nHost: malicioso.exemplo:80\r\nConnection: close\r\n\r\n"
                    .getBytes(StandardCharsets.US_ASCII));
            out.flush();
            InputStream in = s.getInputStream();
            String resposta = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            assertTrue(resposta.startsWith("HTTP/1.1 403"), resposta);
        }
    }
}
