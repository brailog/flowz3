package br.ufpe.cin.flowz3.visual;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Semaphore;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Servidor web do visualizador: entrega a página ({@code src/main/resources/visual/}) e uma pequena
 * API JSON que a página usa para ver e controlar o aparelho.
 *
 * <p>Usa o {@code com.sun.net.httpserver.HttpServer}, que já vem no JDK (sem dependência nova).
 * Para quem vem de Python, é parecido com o {@code http.server}: registramos um "handler" e ele
 * recebe cada pedido como um {@link HttpExchange} (o pedido e a resposta juntos).
 *
 * <p>Rotas (todas em {@code /api/}):
 * <pre>
 *   GET  /api/apps                lista de apps (nome, pacote, tem código?, tem análise?, resumo)
 *   GET  /api/app?nome=X          painel do app: código + fluxos ({@link PainelDoApp}) + instalado?
 *   GET  /api/tela?depois=N       próximo quadro PNG depois do número N (espera até ~2 s)
 *   POST /api/toque               {"x": 540, "y": 300}
 *   POST /api/arrastar            {"x1":..,"y1":..,"x2":..,"y2":..,"ms": 300}
 *   POST /api/texto               {"texto": "15"}
 *   POST /api/tecla               {"codigo": 4}
 *   POST /api/abrir               {"nome": "X"}     abre o app no aparelho
 *   POST /api/instalar            {"nome": "X"}     instala o APK e abre
 * </pre>
 *
 * <p>Segurança: o servidor controla um aparelho, então só escuta em {@code 127.0.0.1}, recusa
 * pedidos com outro {@code Host} (proteção contra "DNS rebinding") e exige
 * {@code Content-Type: application/json} nos POST (um site de fora não consegue mandar isso sem
 * permissão do navegador).
 */
public final class ServidorVisual implements AutoCloseable {

    private static final Logger LOG = LoggerFactory.getLogger(ServidorVisual.class);
    private static final Gson GSON = new GsonBuilder().disableHtmlEscaping().create();
    private static final long ESPERA_POR_QUADRO_MS = 2_000;
    private static final Map<String, String> TIPOS = Map.of(
            "html", "text/html; charset=utf-8", "js", "text/javascript; charset=utf-8",
            "css", "text/css; charset=utf-8", "svg", "image/svg+xml");

    private final HttpServer http;
    private final ExecutorService threads;
    private final Aparelho aparelho;
    private final TelaAndroid tela;
    private final Catalogo catalogo;
    /** O DroidBench, se foi passado ({@code --droidbench}); {@code null} se não. */
    private final CatalogoDroidBench droidbench;
    /** Resumo (SAT/UNSAT/UNKNOWN) de cada JSON, pela data de modificação: a lista é pedida a cada 5 s. */
    private final Map<Path, ResumoGuardado> resumos = new ConcurrentHashMap<>();

    private record ResumoGuardado(long modificado, JsonElement resumo) { }

    /** No máximo isso de vídeos ao mesmo tempo: cada um é um servidor do scrcpy rodando no aparelho. */
    static final int MAXIMO_DE_VIDEOS = 2;
    /** De onde vem o vídeo ({@code /api/video}); {@code null} = só capturas. */
    private volatile FonteDeVideo video;
    private final Semaphore videosAbertos = new Semaphore(MAXIMO_DE_VIDEOS);

    /** Uma rota da API: recebe o pedido e escreve a resposta. */
    @FunctionalInterface
    private interface Rota {
        void atender(HttpExchange troca) throws IOException;
    }

    /**
     * Cria o servidor (ainda parado; chame {@link #iniciar()}).
     *
     * @param porta    porta local; 0 escolhe uma livre (útil nos testes)
     * @param aparelho o aparelho a controlar
     * @param tela     a captura contínua da tela desse aparelho
     * @param catalogo de onde vêm os apps
     */
    public ServidorVisual(int porta, Aparelho aparelho, TelaAndroid tela, Catalogo catalogo) throws IOException {
        this(porta, aparelho, tela, catalogo, null);
    }

    /**
     * Cria o servidor mostrando também o DroidBench (apps e métrica).
     *
     * @param droidbench os apps e a métrica do DroidBench, ou {@code null}
     */
    public ServidorVisual(int porta, Aparelho aparelho, TelaAndroid tela, Catalogo catalogo,
                          CatalogoDroidBench droidbench) throws IOException {
        this(InetAddress.getLoopbackAddress(), porta, aparelho, tela, catalogo, droidbench);
    }

    /**
     * Cria o servidor escutando noutro endereço. Só faz sentido dentro de um contêiner: lá o
     * {@code 127.0.0.1} é o do próprio contêiner, e a porta publicada ({@code -p}) chega pela rede
     * dele. A checagem do cabeçalho {@code Host} continua valendo.
     *
     * @param endereco onde escutar (ex.: {@code 0.0.0.0} = todas as interfaces)
     */
    public ServidorVisual(InetAddress endereco, int porta, Aparelho aparelho, TelaAndroid tela, Catalogo catalogo,
                          CatalogoDroidBench droidbench) throws IOException {
        this.aparelho = aparelho;
        this.tela = tela;
        this.droidbench = droidbench;
        this.catalogo = droidbench == null ? catalogo : Catalogo.juntar(List.of(catalogo, droidbench));
        this.http = HttpServer.create(new InetSocketAddress(endereco, porta), 0);
        // Várias threads: cada aba fica até 2 s esperando um quadro, e os toques não podem esperar na fila.
        this.threads = Executors.newFixedThreadPool(16);
        this.http.setExecutor(threads);
        registrarRotas();
    }

    private void registrarRotas() {
        Map<String, Rota> rotas = new HashMap<>();
        rotas.put("GET /api/apps", this::listarApps);
        rotas.put("GET /api/app", this::painelDoApp);
        rotas.put("GET /api/tela", this::quadroDaTela);
        rotas.put("GET /api/droidbench", this::metricasDoDroidBench);
        rotas.put("GET /api/video", this::transmitirVideo);
        rotas.put("POST /api/toque", t -> acao(t, c -> aparelho.tocar(inteiro(c, "x"), inteiro(c, "y"))));
        rotas.put("POST /api/arrastar", t -> acao(t, c -> aparelho.arrastar(inteiro(c, "x1"), inteiro(c, "y1"),
                inteiro(c, "x2"), inteiro(c, "y2"), Math.max(50, Math.min(3000, inteiro(c, "ms"))))));
        rotas.put("POST /api/texto", t -> acao(t, c -> digitar(texto(c, "texto"))));
        rotas.put("POST /api/tecla", t -> acao(t, c -> aparelho.tecla(inteiro(c, "codigo"))));
        rotas.put("POST /api/abrir", t -> acao(t, c -> aparelho.abrir(pacoteDo(texto(c, "nome")))));
        rotas.put("POST /api/instalar", t -> acao(t, c -> instalarEAbrir(texto(c, "nome"))));
        http.createContext("/", troca -> despachar(troca, rotas));
    }

    /**
     * Liga o vídeo fluido ({@code /api/video}). Sem isso, a página usa só as capturas de {@code /api/tela}.
     *
     * @return este servidor (para encadear antes de {@link #iniciar()})
     */
    public ServidorVisual comVideo(FonteDeVideo fonte) {
        this.video = fonte;
        return this;
    }

    /** Começa a atender. */
    public void iniciar() {
        http.start();
    }

    /** Porta em que o servidor está escutando. */
    public int porta() {
        return http.getAddress().getPort();
    }

    @Override
    public void close() {
        http.stop(0);
        threads.shutdownNow();
        tela.close();
    }

    // ------------------------------------------------------------------ despacho

    private void despachar(HttpExchange troca, Map<String, Rota> rotas) {
        try (troca) {
            if (!hostLocal(troca)) {
                responderErro(troca, 403, "Host não permitido");
                return;
            }
            String caminho = troca.getRequestURI().getPath();
            Rota rota = rotas.get(troca.getRequestMethod() + " " + caminho);
            if (rota != null) {
                if (troca.getRequestMethod().equals("POST") && !ehJson(troca)) {
                    responderErro(troca, 415, "use Content-Type: application/json");
                    return;
                }
                rota.atender(troca);
            } else if (troca.getRequestMethod().equals("GET") && !caminho.startsWith("/api/")) {
                arquivoEstatico(troca, caminho);
            } else {
                responderErro(troca, 404, "rota desconhecida: " + caminho);
            }
        } catch (IOException e) {
            // Em geral a conexão caiu (aba fechada no meio da resposta); não há a quem responder.
            LOG.debug("Pedido {} interrompido: {}", troca.getRequestURI(), e.toString());
        } catch (RuntimeException e) {
            LOG.warn("Erro inesperado em {}", troca.getRequestURI(), e);
            tentarResponder500(troca, e);
        }
    }

    private static void tentarResponder500(HttpExchange troca, RuntimeException causa) {
        try {
            responderErro(troca, 500, "erro interno: " + causa);
        } catch (IOException | RuntimeException e) {
            LOG.debug("Não deu para avisar a página do erro (resposta já começada): {}", e.toString());
        }
    }

    private static boolean hostLocal(HttpExchange troca) {
        String host = troca.getRequestHeaders().getFirst("Host");
        if (host == null) {
            return false;
        }
        String semPorta = host.replaceFirst(":\\d+$", "");
        return semPorta.equals("localhost") || semPorta.equals("127.0.0.1") || semPorta.equals("[::1]");
    }

    private static boolean ehJson(HttpExchange troca) {
        String tipo = troca.getRequestHeaders().getFirst("Content-Type");
        return tipo != null && tipo.toLowerCase().startsWith("application/json");
    }

    /** Entrega index.html, visual.js etc. de dentro do jar ({@code visual/} no classpath). */
    private void arquivoEstatico(HttpExchange troca, String caminho) throws IOException {
        String nome = caminho.equals("/") ? "index.html" : caminho.substring(1);
        if (nome.contains("..") || nome.contains("/")) {
            responderErro(troca, 404, "arquivo desconhecido");
            return;
        }
        try (InputStream in = ServidorVisual.class.getResourceAsStream("/visual/" + nome)) {
            if (in == null) {
                responderErro(troca, 404, "arquivo desconhecido: " + nome);
                return;
            }
            String extensao = nome.substring(nome.lastIndexOf('.') + 1);
            // no-cache: o navegador confere a cada carga; sem isso, depois de atualizar o flowz3,
            // a página antiga (HTML/JS/CSS) podia continuar aparecendo.
            troca.getResponseHeaders().set("Cache-Control", "no-cache");
            responder(troca, 200, TIPOS.getOrDefault(extensao, "application/octet-stream"), in.readAllBytes());
        }
    }

    // ------------------------------------------------------------------ rotas GET

    private void listarApps(HttpExchange troca) throws IOException {
        JsonArray lista = new JsonArray();
        for (AppVisual app : catalogo.listar()) {
            JsonObject a = new JsonObject();
            a.addProperty("nome", app.nome());
            a.addProperty("pacote", app.pacote());
            a.addProperty("grupo", app.grupo());
            a.addProperty("tem_fontes", app.fontes() != null);
            a.addProperty("tem_analise", app.analise() != null);
            a.add("resumo", resumoDaAnalise(app));
            lista.add(a);
        }
        JsonObject resposta = new JsonObject();
        resposta.add("apps", lista);
        resposta.addProperty("tem_droidbench", droidbench != null);
        resposta.addProperty("aparelho", identificacaoOuNull());
        responderJson(troca, 200, resposta);
    }

    private JsonElement resumoDaAnalise(AppVisual app) {
        if (app.analise() == null) {
            return null;
        }
        try {
            long modificado = Files.getLastModifiedTime(app.analise()).toMillis();
            ResumoGuardado guardado = resumos.get(app.analise());
            if (guardado != null && guardado.modificado() == modificado) {
                return guardado.resumo();
            }
            JsonElement resumo = JsonParser.parseString(Files.readString(app.analise())).getAsJsonObject().get("resumo");
            resumos.put(app.analise(), new ResumoGuardado(modificado, resumo));
            return resumo;
        } catch (IOException | JsonParseException | IllegalStateException e) {
            LOG.warn("JSON de análise ilegível: {} ({})", app.analise(), e.getMessage());
            return null;
        }
    }

    private void painelDoApp(HttpExchange troca) throws IOException {
        String nome = parametros(troca.getRequestURI()).get("nome");
        Optional<AppVisual> app = nome == null ? Optional.empty() : catalogo.buscar(nome);
        if (app.isEmpty()) {
            responderErro(troca, 404, "app desconhecido: " + nome);
            return;
        }
        JsonObject painel = PainelDoApp.montar(app.get());
        painel.add("instalado", instaladoOuNull(app.get()));
        painel.addProperty("grupo", app.get().grupo());
        if (droidbench != null && AppVisual.DROIDBENCH.equals(app.get().grupo())) {
            // Gabarito do DroidBench (sinks marcados no código) e o resultado deste app na métrica.
            painel.add("gabarito", droidbench.resultadoDo(nome).orElse(null));
        }
        responderJson(troca, 200, painel);
    }

    /**
     * Vídeo da tela: uma resposta que não termina, com os pacotes de {@link PacoteDeVideo#paraNavegador()}
     * um atrás do outro (resposta HTTP "chunked": o tamanho total não é conhecido de antemão). Antes do
     * primeiro pacote vai o tamanho real da tela nos cabeçalhos {@code X-Largura}/{@code X-Altura}, para
     * a página converter o clique em coordenadas do aparelho. 503 quando não há vídeo: a página volta
     * para as capturas.
     */
    private void transmitirVideo(HttpExchange troca) throws IOException {
        FonteDeVideo fonte = video;
        Optional<String> motivo = fonte == null ? Optional.of("vídeo desligado (--sem-video)") : fonte.motivoIndisponivel();
        if (motivo.isPresent()) {
            responderErro(troca, 503, motivo.get());
            return;
        }
        if (!videosAbertos.tryAcquire()) {
            responderErro(troca, 503, "já há " + MAXIMO_DE_VIDEOS + " vídeos abertos (feche outra aba)");
            return;
        }
        try (FonteDeVideo.Sessao sessao = abrirOuResponder(fonte, troca)) {
            if (sessao == null) {
                return;
            }
            troca.getResponseHeaders().set("Content-Type", "application/octet-stream");
            troca.getResponseHeaders().set("Cache-Control", "no-store");
            troca.getResponseHeaders().set("X-Codec", sessao.codec());
            troca.getResponseHeaders().set("X-Largura", String.valueOf(sessao.tamanhoDoAparelho()[0]));
            troca.getResponseHeaders().set("X-Altura", String.valueOf(sessao.tamanhoDoAparelho()[1]));
            troca.sendResponseHeaders(200, 0); // 0 = tamanho desconhecido (chunked)
            OutputStream saida = troca.getResponseBody();
            while (true) {
                saida.write(sessao.proximo().paraNavegador());
                saida.flush(); // manda já: cada quadro deve chegar o quanto antes
            }
        } catch (IOException e) {
            // Aba fechada ou vídeo encerrado no aparelho: a página tenta de novo ou volta às capturas.
            LOG.debug("Vídeo encerrado: {}", e.toString());
        } finally {
            videosAbertos.release();
        }
    }

    /** Abre a sessão; se falhar, responde 503 com o motivo e devolve {@code null}. */
    private static FonteDeVideo.Sessao abrirOuResponder(FonteDeVideo fonte, HttpExchange troca) throws IOException {
        try {
            return fonte.abrir();
        } catch (IOException e) {
            LOG.info("Sem vídeo do scrcpy ({}); a página usa capturas", e.getMessage());
            responderErro(troca, 503, "vídeo indisponível: " + e.getMessage());
            return null;
        }
    }

    /** O {@code metricas.json} do DroidBench (404 se não houver DroidBench ou métrica). */
    private void metricasDoDroidBench(HttpExchange troca) throws IOException {
        if (droidbench == null) {
            responderErro(troca, 404, "visualizador sem DroidBench (use --droidbench PASTA)");
            return;
        }
        Optional<JsonObject> metricas = droidbench.metricas();
        if (metricas.isEmpty()) {
            responderErro(troca, 404, "metricas.json não encontrado: rode ./flowz3.sh -b PASTA_DO_DROIDBENCH");
            return;
        }
        responderJson(troca, 200, metricas.get());
    }

    /** {@code true}/{@code false}, ou {@code null} quando não há aparelho para perguntar. */
    private JsonElement instaladoOuNull(AppVisual app) {
        try {
            if (app.pacote() == null || aparelho.identificacao() == null) {
                return null;
            }
            return GSON.toJsonTree(aparelho.instalado(app.pacote()));
        } catch (IOException e) {
            return null;
        }
    }

    private void quadroDaTela(HttpExchange troca) throws IOException {
        long depois = 0;
        try {
            depois = Long.parseLong(parametros(troca.getRequestURI()).getOrDefault("depois", "0"));
        } catch (NumberFormatException e) {
            responderErro(troca, 400, "parâmetro 'depois' deve ser um número");
            return;
        }
        Quadro q;
        try {
            q = tela.proximoQuadro(depois, ESPERA_POR_QUADRO_MS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return;
        }
        troca.getResponseHeaders().set("X-Quadro", String.valueOf(q.numero()));
        troca.getResponseHeaders().set("Cache-Control", "no-store");
        if (q.png() == null) {
            JsonObject erro = new JsonObject();
            erro.addProperty("numero", q.numero());
            erro.addProperty("erro", q.erro());
            responderJson(troca, 503, erro);
            return;
        }
        troca.getResponseHeaders().set("X-Largura", String.valueOf(q.largura()));
        troca.getResponseHeaders().set("X-Altura", String.valueOf(q.altura()));
        responder(troca, 200, "image/png", q.png());
    }

    // ------------------------------------------------------------------ rotas POST

    /** Ação que pode falhar com {@link IOException} (adb) ou {@link IllegalArgumentException} (pedido ruim). */
    @FunctionalInterface
    private interface AcaoNoAparelho {
        void executar(JsonObject corpo) throws IOException;
    }

    /** Lê o corpo JSON, executa a ação e responde {@code {"ok": true}} ou {@code {"erro": ...}}. */
    private void acao(HttpExchange troca, AcaoNoAparelho acao) throws IOException {
        JsonObject corpo;
        try (InputStream in = troca.getRequestBody()) {
            corpo = JsonParser.parseString(new String(in.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
        } catch (JsonParseException | IllegalStateException e) {
            responderErro(troca, 400, "corpo do pedido não é um objeto JSON");
            return;
        }
        try {
            acao.executar(corpo);
        } catch (IllegalArgumentException e) {
            responderErro(troca, 400, e.getMessage());
            return;
        } catch (IOException e) {
            LOG.warn("Ação {} falhou: {}", troca.getRequestURI().getPath(), e.getMessage());
            responderErro(troca, 502, e.getMessage());
            return;
        }
        JsonObject ok = new JsonObject();
        ok.addProperty("ok", true);
        responderJson(troca, 200, ok);
    }

    private void digitar(String texto) throws IOException {
        if (!EntradaDeTexto.digitavel(texto)) {
            throw new IllegalArgumentException("o adb só digita texto ASCII sem acentos (e não vazio)");
        }
        aparelho.digitar(texto);
    }

    private String pacoteDo(String nome) throws IOException {
        AppVisual app = catalogo.buscar(nome)
                .orElseThrow(() -> new IllegalArgumentException("app desconhecido: " + nome));
        if (app.pacote() == null) {
            throw new IllegalArgumentException("não sei o pacote de " + nome + " (falta o aapt2 do Android SDK)");
        }
        return app.pacote();
    }

    private void instalarEAbrir(String nome) throws IOException {
        AppVisual app = catalogo.buscar(nome)
                .orElseThrow(() -> new IllegalArgumentException("app desconhecido: " + nome));
        if (app.apk() == null) {
            throw new IllegalArgumentException("não há o APK de " + nome + ": só o resultado da análise está disponível");
        }
        aparelho.instalar(app.apk());
        aparelho.abrir(pacoteDo(nome));
    }

    // ------------------------------------------------------------------ utilidades

    private String identificacaoOuNull() {
        try {
            return aparelho.identificacao();
        } catch (IOException e) {
            return null;
        }
    }

    private static int inteiro(JsonObject corpo, String chave) {
        JsonElement e = corpo.get(chave);
        if (e == null || !e.isJsonPrimitive() || !e.getAsJsonPrimitive().isNumber()) {
            throw new IllegalArgumentException("campo numérico '" + chave + "' ausente");
        }
        return e.getAsInt();
    }

    private static String texto(JsonObject corpo, String chave) {
        JsonElement e = corpo.get(chave);
        if (e == null || !e.isJsonPrimitive()) {
            throw new IllegalArgumentException("campo de texto '" + chave + "' ausente");
        }
        return e.getAsString();
    }

    /** {@code ?a=1&b=x} → {@code {a: "1", b: "x"}} (em Python: {@code urllib.parse.parse_qs}). */
    static Map<String, String> parametros(URI uri) {
        Map<String, String> mapa = new HashMap<>();
        String consulta = uri.getRawQuery();
        if (consulta == null) {
            return mapa;
        }
        for (String par : consulta.split("&")) {
            int igual = par.indexOf('=');
            if (igual > 0) {
                mapa.put(URLDecoder.decode(par.substring(0, igual), StandardCharsets.UTF_8),
                        URLDecoder.decode(par.substring(igual + 1), StandardCharsets.UTF_8));
            }
        }
        return mapa;
    }

    private static void responderJson(HttpExchange troca, int status, JsonElement corpo) throws IOException {
        responder(troca, status, "application/json; charset=utf-8", GSON.toJson(corpo).getBytes(StandardCharsets.UTF_8));
    }

    private static void responderErro(HttpExchange troca, int status, String mensagem) throws IOException {
        JsonObject erro = new JsonObject();
        erro.addProperty("erro", mensagem);
        responderJson(troca, status, erro);
    }

    private static void responder(HttpExchange troca, int status, String tipo, byte[] corpo) throws IOException {
        troca.getResponseHeaders().set("Content-Type", tipo);
        troca.sendResponseHeaders(status, corpo.length == 0 ? -1 : corpo.length);
        try (OutputStream out = troca.getResponseBody()) {
            out.write(corpo);
        }
    }
}
