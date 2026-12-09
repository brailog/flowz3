package br.ufpe.cin.flowz3.visual;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Testes do {@link JimpleLegivel} e do {@link GrafoDosFluxos}. */
class GrafoDosFluxosTest {

    @Test
    void chamadasViramNomesCurtos() {
        assertEquals("id = tm.getDeviceId()", JimpleLegivel.resumir(
                "id = virtualinvoke tm#4.<android.telephony.TelephonyManager: java.lang.String getDeviceId()>()"));
        assertEquals("Log.i(\"FLOWZ3\", id)", JimpleLegivel.resumir(
                "staticinvoke <android.util.Log: int i(java.lang.String,java.lang.String)>(\"FLOWZ3\", id)"));
        assertEquals("SmsManager.sendTextMessage(\"5554\", null, id, null, null)", JimpleLegivel.resumir(
                "virtualinvoke $u-1#15.<android.telephony.SmsManager: void sendTextMessage(java.lang.String,"
                        + "java.lang.String,java.lang.String,android.app.PendingIntent,android.app.PendingIntent)>"
                        + "(\"5554\", null, id, null, null)"));
        assertEquals("this.enviar(x)", JimpleLegivel.resumir(
                "specialinvoke this.<a.b.Tela: void enviar(int)>(x#3)"));
    }

    @Test
    void camposEOutrasInstrucoes() {
        assertEquals("this.imei = id", JimpleLegivel.resumir("this.<a.b.Tela: java.lang.String imei> = id"));
        assertEquals("$r1 = Tela.CACHE", JimpleLegivel.resumir("$r1 = <a.b.Tela: java.lang.String CACHE>"));
        assertEquals("x = a + 1", JimpleLegivel.resumir("x#2 = a#1 + 1"));
        assertEquals("id", JimpleLegivel.variavelAtribuida("id#4 = virtualinvoke tm.<C: java.lang.String m()>()"));
        assertNull(JimpleLegivel.variavelAtribuida("staticinvoke <C: void m()>()"));
    }

    private static final String DOIS_FLUXOS = """
            [
             {"id": 1, "veredito": "UNSAT",
              "source": {"classe": "a.T", "linha": 10, "stmt": "id = virtualinvoke tm.<x.TM: java.lang.String getDeviceId()>()"},
              "sink": {"classe": "a.T", "linha": 14, "stmt": "staticinvoke <android.util.Log: int i(java.lang.String,java.lang.String)>(\\"T\\", id)"},
              "caminho": ["id = ...", "staticinvoke ..."],
              "condicoes": [{"classe": "a.T", "linha": 12, "legivel": "n > 10", "situacao": "EXATA"},
                            {"classe": "a.T", "linha": 13, "legivel": "n < 5", "situacao": "EXATA"}],
              "condicoes_em_conflito": [0, 1],
              "variaveis": {"n": "Integer.parseInt(texto do campo campoN)"}},
             {"id": 2, "veredito": "SAT",
              "source": {"classe": "a.T", "linha": 10, "stmt": "id = virtualinvoke tm.<x.TM: java.lang.String getDeviceId()>()"},
              "sink": {"classe": "a.T", "linha": 16, "stmt": "staticinvoke <x.S: void enviar(java.lang.String)>(s)"},
              "caminho": ["id = ...", "s = id + \\"!\\"", "staticinvoke ..."],
              "condicoes": [{"classe": "a.T", "linha": 12, "legivel": "n > 10", "situacao": "EXATA"},
                            {"classe": "a.T", "linha": 13, "legivel": "n >= 5", "situacao": "EXATA"}],
              "variaveis": {"n": "Integer.parseInt(texto do campo campoN)"}}
            ]
            """;

    private static JsonObject noPorRotulo(JsonObject grafo, String rotulo) {
        for (JsonElement e : grafo.getAsJsonArray("nos")) {
            if (e.getAsJsonObject().get("rotulo").getAsString().equals(rotulo)) {
                return e.getAsJsonObject();
            }
        }
        throw new AssertionError("nó não encontrado: " + rotulo);
    }

    private static Set<String> arestasDoTipo(JsonObject grafo, String tipo) {
        Set<String> s = new TreeSet<>();
        for (JsonElement e : grafo.getAsJsonArray("arestas")) {
            JsonObject a = e.getAsJsonObject();
            if (a.get("tipo").getAsString().equals(tipo)) {
                s.add(rotuloDe(grafo, a.get("de").getAsString()) + " -> " + rotuloDe(grafo, a.get("para").getAsString()));
            }
        }
        return s;
    }

    private static String rotuloDe(JsonObject grafo, String id) {
        for (JsonElement e : grafo.getAsJsonArray("nos")) {
            if (e.getAsJsonObject().get("id").getAsString().equals(id)) {
                return e.getAsJsonObject().get("rotulo").getAsString();
            }
        }
        return "?";
    }

    @Test
    void fluxosQueDividemOMesmoIfSeSeparamDepois() {
        JsonObject g = GrafoDosFluxos.montar(JsonParser.parseString(DOIS_FLUXOS).getAsJsonArray());

        assertEquals(Set.of(1, 2), GrafoDosFluxos.fluxosDe(noPorRotulo(g, "id = tm.getDeviceId()")), "source compartilhado");
        assertEquals(Set.of(1, 2), GrafoDosFluxos.fluxosDe(noPorRotulo(g, "n > 10")), "if compartilhado");
        assertEquals(Set.of(1), GrafoDosFluxos.fluxosDe(noPorRotulo(g, "n < 5")));
        assertEquals(Set.of(2), GrafoDosFluxos.fluxosDe(noPorRotulo(g, "n >= 5")));
        assertEquals("UNSAT", noPorRotulo(g, "Log.i(\"T\", id)").get("veredito").getAsString());

        assertEquals(Set.of(
                "id = tm.getDeviceId() -> n > 10", "n > 10 -> n < 5", "n > 10 -> n >= 5",
                "n < 5 -> Log.i(\"T\", id)", "n >= 5 -> S.enviar(s)"), arestasDoTipo(g, "controle"));
        assertEquals(Set.of(
                "id = tm.getDeviceId() -> Log.i(\"T\", id)", "id = tm.getDeviceId() -> s = id + \"!\"",
                "s = id + \"!\" -> S.enviar(s)"), arestasDoTipo(g, "dado"));
        assertEquals(Set.of("n -> n > 10", "n -> n < 5", "n -> n >= 5"), arestasDoTipo(g, "uso"));
    }

    private static String estadoDaAresta(JsonObject grafo, String tipo, String de, String para) {
        for (JsonElement e : grafo.getAsJsonArray("arestas")) {
            JsonObject a = e.getAsJsonObject();
            if (a.get("tipo").getAsString().equals(tipo) && rotuloDe(grafo, a.get("de").getAsString()).equals(de)
                    && rotuloDe(grafo, a.get("para").getAsString()).equals(para)) {
                return a.get("estado").getAsString();
            }
        }
        throw new AssertionError("aresta não encontrada: " + de + " -> " + para);
    }

    /**
     * O fluxo 1 (UNSAT) morre em "n < 5": a aresta que entra nele é impossível, e o sink e o dado
     * que chegaria nele ficam inalcançáveis. O "n > 10", dividido com o fluxo 2 (SAT), continua normal.
     */
    @Test
    void caminhoImpossivelECortadoNoConflito() {
        JsonObject g = GrafoDosFluxos.montar(JsonParser.parseString(DOIS_FLUXOS).getAsJsonArray());

        assertEquals("impossivel", estadoDaAresta(g, "controle", "n > 10", "n < 5"));
        assertEquals("inalcancavel", estadoDaAresta(g, "controle", "n < 5", "Log.i(\"T\", id)"));
        assertEquals("inalcancavel", estadoDaAresta(g, "dado", "id = tm.getDeviceId()", "Log.i(\"T\", id)"));
        assertEquals("normal", estadoDaAresta(g, "controle", "id = tm.getDeviceId()", "n > 10"));
        assertEquals("normal", estadoDaAresta(g, "controle", "n > 10", "n >= 5"));

        assertEquals("normal", noPorRotulo(g, "n > 10").get("estado").getAsString());
        assertEquals("impossivel", noPorRotulo(g, "n < 5").get("estado").getAsString());
        assertEquals("inalcancavel", noPorRotulo(g, "Log.i(\"T\", id)").get("estado").getAsString());
        assertEquals("n > 10 e n < 5 não podem valer ao mesmo tempo (linhas 12 e 13)",
                noPorRotulo(g, "n < 5").get("conflito").getAsString());
        assertTrue(noPorRotulo(g, "n > 10").has("conflito"), "a outra metade do conflito também é marcada");
    }

    @Test
    void arestaDeDadoLevaONomeDaVariavelContaminada() {
        JsonObject g = GrafoDosFluxos.montar(JsonParser.parseString(DOIS_FLUXOS).getAsJsonArray());
        List<String> rotulos = g.getAsJsonArray("arestas").asList().stream()
                .map(JsonElement::getAsJsonObject)
                .filter(a -> a.get("tipo").getAsString().equals("dado") && a.has("rotulo"))
                .map(a -> a.get("rotulo").getAsString()).distinct().sorted().toList();
        assertEquals(List.of("id", "s"), rotulos);
    }

    @Test
    void semFluxosOGrafoEVazio() {
        JsonObject g = GrafoDosFluxos.montar(new JsonArray());
        assertTrue(g.getAsJsonArray("nos").isEmpty());
        assertTrue(g.getAsJsonArray("arestas").isEmpty());
    }

    @Test
    void vereditoMaisGraveVence() {
        assertEquals("SAT", GrafoDosFluxos.maisGrave("UNSAT", "SAT"));
        assertEquals("UNKNOWN", GrafoDosFluxos.maisGrave("UNKNOWN", "UNSAT"));
        assertEquals("UNSAT", GrafoDosFluxos.maisGrave(null, "UNSAT"));
    }
}
