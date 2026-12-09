package br.ufpe.cin.flowz3.visual;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.regex.Pattern;

/**
 * Monta o grafo de todos os fluxos de um app, para a página desenhar.
 *
 * <p>Nós ({@code tipo}):
 * <ul>
 *   <li>{@code source}: a instrução que lê o dado sensível (ex.: {@code id = tm.getDeviceId()});</li>
 *   <li>{@code passo}: instruções intermediárias do caminho de dados do FlowDroid;</li>
 *   <li>{@code condicao}: um {@code if} do caminho, já em notação Java (ex.: {@code nivel > 10});</li>
 *   <li>{@code sink}: onde o dado sai (ex.: {@code Log.i("FLOWZ3", id)}), com o veredito;</li>
 *   <li>{@code variavel}: variável do Z3 usada nas condições, com a origem (ex.: texto de um campo).</li>
 * </ul>
 * Arestas ({@code tipo}):
 * <ul>
 *   <li>{@code dado}: o caminho de contaminação (source → passos → sink), rotulado com a variável;</li>
 *   <li>{@code controle}: a ordem das condições que a execução precisa satisfazer (source → if → if → sink);</li>
 *   <li>{@code uso}: a variável aparece na condição.</li>
 * </ul>
 * Nós e arestas iguais em vários fluxos são fundidos e guardam a lista {@code fluxos}. Assim, dois
 * fluxos que dividem o mesmo {@code if} e depois se separam aparecem como caminhos concorrentes
 * saindo do mesmo nó.
 *
 * <p><b>Caminho impossível.</b> Num fluxo UNSAT, o JSON traz {@code condicoes_em_conflito} (o
 * núcleo do Z3). A execução "morre" na última condição do conflito: a aresta de controle que
 * entra nela fica {@code "estado": "impossivel"}, e tudo depois dela (as próximas condições, o
 * sink e o dado chegando ao sink) fica {@code "inalcancavel"}. As condições do conflito ganham o
 * campo {@code conflito} com a explicação. Um nó ou aresta só aparece bloqueado se <b>nenhum</b>
 * fluxo passar por ali normalmente.
 */
public final class GrafoDosFluxos {

    private final Map<String, JsonObject> nos = new LinkedHashMap<>();
    private final Map<String, JsonObject> arestas = new LinkedHashMap<>();

    /** Estados de um nó ou aresta num fluxo, do mais "vivo" ao mais bloqueado. */
    static final String NORMAL = "normal";
    static final String IMPOSSIVEL = "impossivel";
    static final String INALCANCAVEL = "inalcancavel";

    private GrafoDosFluxos() {
    }

    /**
     * Monta o grafo a partir dos fluxos já enriquecidos pelo {@link PainelDoApp} (com {@code classe}
     * e {@code legivel}).
     *
     * @return {@code {"nos": [...], "arestas": [...]}}
     */
    public static JsonObject montar(JsonArray fluxos) {
        GrafoDosFluxos g = new GrafoDosFluxos();
        for (JsonElement e : fluxos) {
            g.acrescentarFluxo(e.getAsJsonObject());
        }
        g.acrescentarVariaveis(fluxos);
        g.nos.values().forEach(GrafoDosFluxos::resolverEstado);
        g.arestas.values().forEach(GrafoDosFluxos::resolverEstado);
        JsonObject grafo = new JsonObject();
        JsonArray listaNos = new JsonArray();
        g.nos.values().forEach(listaNos::add);
        JsonArray listaArestas = new JsonArray();
        g.arestas.values().forEach(listaArestas::add);
        grafo.add("nos", listaNos);
        grafo.add("arestas", listaArestas);
        return grafo;
    }

    private void acrescentarFluxo(JsonObject f) {
        int id = f.get("id").getAsInt();
        String veredito = texto(f, "veredito");
        JsonObject source = f.getAsJsonObject("source");
        JsonObject sink = f.getAsJsonObject("sink");
        String noSource = no("source", texto(source, "classe"), linha(source), JimpleLegivel.resumir(texto(source, "stmt")),
                "", id, null);
        String noSink = no("sink", texto(sink, "classe"), linha(sink), JimpleLegivel.resumir(texto(sink, "stmt")),
                "", id, veredito);
        boolean impossivel = "UNSAT".equals(veredito);
        if (impossivel) {
            marcar(nos.get(noSink), id, INALCANCAVEL);
        }

        // Caminho de dados: o primeiro item é o source e o último é o sink; o meio vira "passos".
        String anterior = noSource;
        String rotulo = JimpleLegivel.variavelAtribuida(texto(source, "stmt"));
        List<String> caminho = textos(f.getAsJsonArray("caminho"));
        for (int i = 1; i < caminho.size() - 1; i++) {
            String passo = no("passo", texto(sink, "classe"), -1, JimpleLegivel.resumir(caminho.get(i)), "", id, null);
            aresta(anterior, passo, "dado", rotulo, id);
            anterior = passo;
            rotulo = JimpleLegivel.variavelAtribuida(caminho.get(i));
        }
        // O dado só chega ao sink se o caminho for possível.
        aresta(anterior, noSink, "dado", rotulo, id, impossivel ? INALCANCAVEL : NORMAL);
        acrescentarControle(f, id, noSource, noSink);
    }

    /**
     * Controle: source → condição → condição → ... → sink, na ordem do caminho. Se o fluxo tem
     * conflito, a aresta que entra na última condição do conflito é "impossível" e o resto, "inalcançável".
     */
    private void acrescentarControle(JsonObject f, int id, String noSource, String noSink) {
        List<JsonObject> condicoes = new ArrayList<>();
        f.getAsJsonArray("condicoes").forEach(ce -> condicoes.add(ce.getAsJsonObject()));
        List<Integer> conflito = inteiros(f.getAsJsonArray("condicoes_em_conflito"));
        int corte = conflito.isEmpty() ? -1 : conflito.get(conflito.size() - 1);
        String explicacao = explicarConflito(condicoes, conflito);
        String anterior = noSource;
        String estado = NORMAL;
        for (int i = 0; i < condicoes.size(); i++) {
            JsonObject c = condicoes.get(i);
            String noCond = no("condicao", texto(c, "classe"), linha(c), legivelDe(c), texto(c, "situacao"), id, null);
            String estadoDaAresta = i == corte ? IMPOSSIVEL : estado;
            if (!noCond.equals(anterior)) {
                aresta(anterior, noCond, "controle", null, id, estadoDaAresta);
            }
            if (conflito.contains(i)) {
                nos.get(noCond).addProperty("conflito", explicacao);
            }
            marcar(nos.get(noCond), id, estadoDaAresta);
            if (i == corte) {
                estado = INALCANCAVEL; // daqui em diante a execução nunca chega
            }
            anterior = noCond;
        }
        String estadoFinal = "UNSAT".equals(texto(f, "veredito")) ? INALCANCAVEL : estado;
        aresta(anterior, noSink, "controle", null, id, estadoFinal);
    }

    /** Ex.: "nivel > 10 e nivel < 5 não podem valer ao mesmo tempo (linhas 45 e 46)". */
    static String explicarConflito(List<JsonObject> condicoes, List<Integer> conflito) {
        if (conflito.isEmpty()) {
            return "";
        }
        List<String> textos = new ArrayList<>();
        TreeSet<Integer> linhas = new TreeSet<>();
        for (int i : conflito) {
            if (i < condicoes.size()) {
                textos.add(legivelDe(condicoes.get(i)));
                linhas.add(linha(condicoes.get(i)));
            }
        }
        String juntas = textos.size() == 1 ? textos.get(0) + " nunca vale"
                : listaComE(textos) + " não podem valer ao mesmo tempo";
        linhas.remove(-1);
        String onde = linhas.isEmpty() ? "" : (linhas.size() == 1 ? " (linha " : " (linhas ")
                + listaComE(linhas.stream().map(String::valueOf).toList()) + ")";
        return juntas + onde;
    }

    /** ["a", "b", "c"] → "a, b e c". */
    private static String listaComE(List<String> itens) {
        if (itens.size() <= 1) {
            return String.join("", itens);
        }
        return String.join(", ", itens.subList(0, itens.size() - 1)) + " e " + itens.get(itens.size() - 1);
    }

    private static String legivelDe(JsonObject c) {
        return texto(c, "legivel") != null ? texto(c, "legivel") : texto(c, "smt");
    }

    /** Um nó por variável do Z3 que aparece no texto de alguma condição. */
    private void acrescentarVariaveis(JsonArray fluxos) {
        for (JsonElement e : fluxos) {
            JsonObject f = e.getAsJsonObject();
            int id = f.get("id").getAsInt();
            JsonObject variaveis = f.getAsJsonObject("variaveis");
            if (variaveis == null) {
                continue;
            }
            for (String nome : variaveis.keySet()) {
                Pattern palavra = Pattern.compile("(?<![\\w$])" + Pattern.quote(nome) + "(?![\\w$])");
                for (JsonObject no : List.copyOf(nos.values())) {
                    boolean daCondicao = no.get("tipo").getAsString().equals("condicao")
                            && contemFluxo(no, id) && palavra.matcher(no.get("rotulo").getAsString()).find();
                    if (daCondicao) {
                        String noVar = no("variavel", null, -1, nome, texto(variaveis, nome), id, null);
                        aresta(noVar, no.get("id").getAsString(), "uso", null, id);
                    }
                }
            }
        }
    }

    /** Cria (ou reaproveita) um nó e anota o fluxo; devolve o id do nó. */
    private String no(String tipo, String classe, int linha, String rotulo, String detalhe, int fluxo, String veredito) {
        String id = tipo + "|" + classe + "|" + linha + "|" + rotulo;
        JsonObject no = nos.computeIfAbsent(id, k -> {
            JsonObject n = new JsonObject();
            n.addProperty("id", k);
            n.addProperty("tipo", tipo);
            n.addProperty("rotulo", rotulo);
            n.addProperty("detalhe", detalhe == null ? "" : detalhe);
            n.addProperty("classe", classe);
            n.addProperty("linha", linha);
            n.add("fluxos", new JsonArray());
            return n;
        });
        anotarFluxo(no, fluxo);
        if (veredito != null) {
            no.addProperty("veredito", maisGrave(texto(no, "veredito"), veredito));
        }
        return id;
    }

    private void aresta(String de, String para, String tipo, String rotulo, int fluxo) {
        aresta(de, para, tipo, rotulo, fluxo, NORMAL);
    }

    private void aresta(String de, String para, String tipo, String rotulo, int fluxo, String estado) {
        String id = tipo + "|" + de + "->" + para;
        JsonObject a = arestas.computeIfAbsent(id, k -> {
            JsonObject n = new JsonObject();
            n.addProperty("de", de);
            n.addProperty("para", para);
            n.addProperty("tipo", tipo);
            n.add("fluxos", new JsonArray());
            return n;
        });
        if (rotulo != null && !a.has("rotulo")) {
            a.addProperty("rotulo", rotulo);
        }
        anotarFluxo(a, fluxo);
        marcar(a, fluxo, estado);
    }

    /**
     * Guarda o estado de um nó/aresta num fluxo ({@code "estados": {"1": "impossivel"}}). Se o
     * mesmo fluxo marcar duas vezes, fica o estado mais "vivo".
     */
    private static void marcar(JsonObject o, int fluxo, String estado) {
        if (!o.has("estados")) {
            o.add("estados", new JsonObject());
        }
        JsonObject estados = o.getAsJsonObject("estados");
        String chave = String.valueOf(fluxo);
        String atual = texto(estados, chave);
        if (atual == null || ORDEM_DOS_ESTADOS.indexOf(estado) < ORDEM_DOS_ESTADOS.indexOf(atual)) {
            estados.addProperty(chave, estado);
        }
    }

    private static final List<String> ORDEM_DOS_ESTADOS = List.of(NORMAL, IMPOSSIVEL, INALCANCAVEL);

    /**
     * Estado final: normal se algum fluxo passa por ali normalmente (ou se nenhum fluxo marcou);
     * senão o menos bloqueado entre os fluxos.
     */
    static void resolverEstado(JsonObject o) {
        String estado = NORMAL;
        JsonObject estados = o.getAsJsonObject("estados");
        if (estados != null && estados.size() == o.getAsJsonArray("fluxos").size()) {
            estado = INALCANCAVEL;
            for (String chave : estados.keySet()) {
                String e = estados.get(chave).getAsString();
                if (ORDEM_DOS_ESTADOS.indexOf(e) < ORDEM_DOS_ESTADOS.indexOf(estado)) {
                    estado = e;
                }
            }
        }
        o.remove("estados");
        o.addProperty("estado", estado);
    }

    private static void anotarFluxo(JsonObject o, int fluxo) {
        if (!contemFluxo(o, fluxo)) {
            o.getAsJsonArray("fluxos").add(fluxo);
        }
    }

    private static boolean contemFluxo(JsonObject o, int fluxo) {
        for (JsonElement e : o.getAsJsonArray("fluxos")) {
            if (e.getAsInt() == fluxo) {
                return true;
            }
        }
        return false;
    }

    /** O mesmo sink em fluxos diferentes: mostra o veredito mais preocupante (SAT > UNKNOWN > UNSAT). */
    static String maisGrave(String a, String b) {
        List<String> ordem = List.of("UNSAT", "UNKNOWN", "SAT");
        if (a == null) {
            return b;
        }
        return ordem.indexOf(b) > ordem.indexOf(a) ? b : a;
    }

    private static List<Integer> inteiros(JsonArray array) {
        List<Integer> lista = new ArrayList<>();
        if (array != null) {
            array.forEach(e -> lista.add(e.getAsInt()));
        }
        lista.sort(null);
        return lista;
    }

    private static List<String> textos(JsonArray array) {
        List<String> lista = new ArrayList<>();
        if (array != null) {
            array.forEach(e -> lista.add(e.getAsString()));
        }
        return lista;
    }

    private static int linha(JsonObject o) {
        return o.has("linha") ? o.get("linha").getAsInt() : -1;
    }

    private static String texto(JsonObject o, String chave) {
        JsonElement e = o == null ? null : o.get(chave);
        return e == null || e.isJsonNull() ? null : e.getAsString();
    }

    /** Fluxos que passam por um nó, em ordem (útil nos testes). */
    static TreeSet<Integer> fluxosDe(JsonObject o) {
        TreeSet<Integer> s = new TreeSet<>();
        o.getAsJsonArray("fluxos").forEach(e -> s.add(e.getAsInt()));
        return s;
    }
}
