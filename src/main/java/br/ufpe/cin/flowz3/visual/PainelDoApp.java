package br.ufpe.cin.flowz3.visual;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.reflect.TypeToken;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/**
 * Monta, para um app, tudo o que os painéis "código" e "flowz3" da página mostram:
 * <ul>
 *   <li>os arquivos {@code .java} do app, linha por linha;</li>
 *   <li>os fluxos do JSON do flowz3, enriquecidos com a classe (arquivo) de cada linha, a condição
 *       escrita como Java ({@link SmtLegivel}), as ações sugeridas ({@link SugestorDeAcoes}) e uma
 *       explicação do veredito.</li>
 *   <li>o grafo de todos os fluxos ({@link GrafoDosFluxos}).</li>
 * </ul>
 * O resultado é um {@link JsonObject} do Gson (em Python seria um {@code dict} pronto para
 * {@code json.dumps}).
 */
public final class PainelDoApp {

    private static final Gson GSON = new Gson();
    private static final TypeToken<Map<String, String>> MAPA_DE_TEXTO = new TypeToken<>() { };

    private PainelDoApp() {
    }

    /**
     * Monta o painel do app.
     *
     * @throws IOException se não der para ler o código ou o JSON
     */
    public static JsonObject montar(AppVisual app) throws IOException {
        JsonObject painel = new JsonObject();
        painel.addProperty("nome", app.nome());
        painel.addProperty("pacote", app.pacote());
        painel.add("arquivos", app.fontes() == null ? new JsonArray() : arquivos(app.fontes()));
        if (app.analise() == null) {
            painel.add("analise", null);
            painel.add("fluxos", new JsonArray());
            painel.add("grafo", GrafoDosFluxos.montar(new JsonArray()));
            return painel;
        }
        JsonObject relatorio = JsonParser.parseString(Files.readString(app.analise(), StandardCharsets.UTF_8))
                .getAsJsonObject();
        JsonObject analise = new JsonObject();
        for (String chave : List.of("apk", "ferramentas", "configuracao", "resumo", "tempos_ms")) {
            analise.add(chave, relatorio.get(chave));
        }
        painel.add("analise", analise);
        JsonArray fluxos = new JsonArray();
        for (JsonElement f : relatorio.getAsJsonArray("fluxos")) {
            fluxos.add(enriquecerFluxo(f.getAsJsonObject()));
        }
        painel.add("fluxos", fluxos);
        painel.add("grafo", GrafoDosFluxos.montar(fluxos));
        return painel;
    }

    /** Todos os {@code .java} da pasta, com a classe deduzida do caminho ({@code a/b/C.java} → {@code a.b.C}). */
    static JsonArray arquivos(Path fontes) throws IOException {
        JsonArray lista = new JsonArray();
        try (Stream<Path> caminhos = Files.walk(fontes)) {
            for (Path java : caminhos.filter(p -> p.toString().endsWith(".java")).sorted().toList()) {
                String relativo = fontes.relativize(java).toString().replace('\\', '/');
                JsonObject arq = new JsonObject();
                arq.addProperty("classe", relativo.replaceFirst("\\.java$", "").replace('/', '.'));
                arq.addProperty("caminho", relativo);
                JsonArray linhas = new JsonArray();
                Files.readAllLines(java, StandardCharsets.UTF_8).forEach(linhas::add);
                arq.add("linhas", linhas);
                lista.add(arq);
            }
        }
        return lista;
    }

    /**
     * Classe de topo de uma assinatura do Soot: {@code <a.b.C$1: void run()>} → {@code a.b.C}.
     * Classes internas ({@code C$1}) estão no mesmo arquivo da classe de fora.
     */
    static String classeDoMetodo(String assinatura) {
        if (assinatura == null || !assinatura.startsWith("<") || !assinatura.contains(":")) {
            return null;
        }
        String classe = assinatura.substring(1, assinatura.indexOf(':'));
        int cifrao = classe.indexOf('$');
        return cifrao < 0 ? classe : classe.substring(0, cifrao);
    }

    /** Copia o fluxo do JSON e acrescenta {@code classe}, {@code legivel}, {@code acoes} e {@code explicacao}. */
    static JsonObject enriquecerFluxo(JsonObject original) {
        JsonObject f = original.deepCopy();
        String classeDoSink = classeDeUmPonto(f.getAsJsonObject("sink"));
        classeDeUmPonto(f.getAsJsonObject("source"));
        for (String lista : List.of("condicoes", "condicoes_nao_traduzidas")) {
            if (f.has(lista)) {
                for (JsonElement c : f.getAsJsonArray(lista)) {
                    enriquecerCondicao(c.getAsJsonObject(), classeDoSink);
                }
            }
        }
        Map<String, String> modelo = GSON.fromJson(f.get("modelo"), MAPA_DE_TEXTO.getType());
        Map<String, String> variaveis = GSON.fromJson(f.get("variaveis"), MAPA_DE_TEXTO.getType());
        f.add("acoes", GSON.toJsonTree(SugestorDeAcoes.sugerir(
                modelo == null ? Map.of() : modelo, variaveis == null ? Map.of() : variaveis)));
        f.addProperty("explicacao", explicar(f));
        return f;
    }

    private static String classeDeUmPonto(JsonObject ponto) {
        String classe = classeDoMetodo(texto(ponto, "metodo"));
        ponto.addProperty("classe", classe);
        ponto.addProperty("legivel", JimpleLegivel.resumir(texto(ponto, "stmt")));
        return classe;
    }

    /**
     * JSONs antigos não têm o {@code metodo} da condição; aí supomos a classe do sink (nos caminhos
     * dentro de uma só classe, que são a maioria, isso é exato).
     */
    private static void enriquecerCondicao(JsonObject c, String classeDoSink) {
        String classe = classeDoMetodo(texto(c, "metodo"));
        c.addProperty("classe", classe != null ? classe : classeDoSink);
        c.addProperty("legivel", SmtLegivel.converter(texto(c, "smt")));
    }

    /** Uma frase sobre o veredito, para quem nunca viu SAT/UNSAT. */
    static String explicar(JsonObject f) {
        String veredito = texto(f, "veredito");
        return switch (veredito == null ? "" : veredito) {
            case "SAT" -> "Vazamento possível: o Z3 achou valores que satisfazem todas as condições do "
                    + "caminho. Use as ações sugeridas para reproduzir no aparelho.";
            case "UNSAT" -> "Caminho impossível: " + conflitoDe(f)
                    + "O FlowDroid deu um alarme falso, e o Z3 o descartou: a execução nunca chega ao sink.";
            case "UNKNOWN" -> "Não deu para decidir com segurança" + comoFrase(texto(f, "motivo"))
                    + " O fluxo continua tratado como possível (soundiness).";
            default -> "Veredito desconhecido: " + veredito;
        };
    }

    /** Frase com as condições em conflito (núcleo do Z3), ou a explicação genérica se não houver. */
    private static String conflitoDe(JsonObject f) {
        List<JsonObject> condicoes = new ArrayList<>();
        f.getAsJsonArray("condicoes").forEach(c -> condicoes.add(c.getAsJsonObject()));
        List<Integer> conflito = new ArrayList<>();
        if (f.has("condicoes_em_conflito")) {
            f.getAsJsonArray("condicoes_em_conflito").forEach(e -> conflito.add(e.getAsInt()));
        }
        String frase = GrafoDosFluxos.explicarConflito(condicoes, conflito);
        return frase.isEmpty() ? "nenhuma entrada satisfaz todas as condições juntas. " : frase + ". ";
    }

    /** {@code null}/vazio → {@code "."}; senão {@code ": motivo."} (sem repetir o ponto final). */
    private static String comoFrase(String motivo) {
        if (motivo == null || motivo.isBlank()) {
            return ".";
        }
        String m = motivo.strip();
        return ": " + m + (m.endsWith(".") ? "" : ".");
    }

    private static String texto(JsonObject o, String chave) {
        JsonElement e = o == null ? null : o.get(chave);
        return e == null || e.isJsonNull() ? null : e.getAsString();
    }
}
