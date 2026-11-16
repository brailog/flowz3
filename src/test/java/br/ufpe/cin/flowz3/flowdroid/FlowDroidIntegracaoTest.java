package br.ufpe.cin.flowz3.flowdroid;

import br.ufpe.cin.flowz3.AppsDeTeste;
import br.ufpe.cin.flowz3.relatorio.FluxoRelatorio;
import br.ufpe.cin.flowz3.relatorio.Relatorio;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Teste de integração: roda a ferramenta inteira (FlowDroid + relatório) em cada APK de
 * {@code apks/} e compara com o {@code gabarito.json} do app correspondente em {@code apps-teste/}.
 *
 * <p>Para cada fluxo do gabarito (identificado pela linha do sink) confere:
 * <ul>
 *   <li>que a ferramenta encontrou exatamente esses fluxos;</li>
 *   <li><b>soundiness</b>: se o gabarito não aceita UNSAT, a ferramenta não pode dizer UNSAT;</li>
 *   <li>o veredito ({@code veredito} ou um dos {@code vereditos_aceitos}) e, quando é SAT e o
 *       gabarito traz {@code modelo_exemplo}, as mesmas variáveis no modelo;</li>
 *   <li>se o fluxo traz {@code vereditos_por_k}, o veredito para cada k (efeito do limite de laços).</li>
 * </ul>
 * O campo {@code condicoes} do gabarito é documentação (as condições relevantes, como no código-fonte)
 * e não é comparado: o relatório lista todas as condições do caminho escolhido, inclusive as de
 * desvios que não importam para o sink.
 *
 * <p>Os apps são descobertos sozinhos (todo {@code apps-teste/app*}/gabarito.json), então um app
 * novo entra no teste sem mexer aqui. Sem o APK ou sem a pasta de plataformas, o teste é
 * <b>pulado</b> (não falha), como manda o REGRAS.md.
 */
class FlowDroidIntegracaoTest {

    /** Fonte de parâmetros do teste: um caso por app com gabarito. */
    static Stream<String> appsComGabarito() throws IOException {
        return AppsDeTeste.appsComGabarito();
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("appsComGabarito")
    void ferramentaBateComGabarito(String app) throws IOException {
        JsonObject gabarito = AppsDeTeste.lerGabarito(app);
        int k = gabarito.has("k") ? gabarito.get("k").getAsInt() : 1;
        Relatorio relatorio = AppsDeTeste.analisar(app, k);
        Map<Integer, JsonObject> esperados = fluxosPorLinhaDoSink(gabarito);

        // F1.1: mesmos fluxos, identificados pela linha do sink
        List<Integer> linhasObtidas = relatorio.fluxos().stream().map(f -> f.sink().linha()).sorted().toList();
        assertEquals(List.copyOf(esperados.keySet()), linhasObtidas, "linhas dos sinks de " + app);

        for (FluxoRelatorio f : relatorio.fluxos()) {
            JsonObject esperado = esperados.get(f.sink().linha());
            assertTrue(!f.caminho().isEmpty(), "fluxo " + f.id() + " sem caminho reconstruído");
            conferirVeredito(esperado, f);
        }
        conferirVereditosPorK(app, esperados);
    }

    /**
     * Para fluxos com {@code vereditos_por_k}, roda de novo com cada k e confere o veredito.
     * Ex.: no app05 o laço precisa de 3 voltas: UNKNOWN com k = 1, SAT com k = 3.
     */
    private static void conferirVereditosPorK(String app, Map<Integer, JsonObject> esperados)
            throws IOException {
        Map<Integer, Relatorio> porK = new TreeMap<>();
        for (JsonObject esperado : esperados.values()) {
            if (!esperado.has("vereditos_por_k")) {
                continue;
            }
            for (String chave : esperado.getAsJsonObject("vereditos_por_k").keySet()) {
                int k = Integer.parseInt(chave);
                Relatorio r = porK.computeIfAbsent(k, kk -> analisarSemExcecao(app, kk));
                FluxoRelatorio obtido = r.fluxos().stream()
                        .filter(f -> f.sink().linha() == esperado.get("linha_sink").getAsInt()).findFirst().orElseThrow();
                List<String> aceitos = new ArrayList<>();
                esperado.getAsJsonObject("vereditos_por_k").getAsJsonArray(chave).forEach(v -> aceitos.add(v.getAsString()));
                assertTrue(aceitos.contains(obtido.veredito()), "fluxo " + esperado.get("nome") + " com k = " + k
                        + ": esperado " + aceitos + ", obtido " + obtido.veredito() + " (" + obtido.motivo() + ")");
            }
        }
    }

    private static Relatorio analisarSemExcecao(String app, int k) {
        try {
            return AppsDeTeste.analisar(app, k);
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    /**
     * F1.3 e F1.4: o veredito obtido está entre os aceitos pelo gabarito. Um UNSAT não aceito é
     * pior que os outros erros (seria perder um vazamento real), por isso tem mensagem própria.
     */
    private static void conferirVeredito(JsonObject esperado, FluxoRelatorio obtido) {
        List<String> aceitos = vereditosAceitos(esperado);
        String fluxo = "fluxo " + esperado.get("nome");
        if (!aceitos.contains("UNSAT")) {
            assertNotEquals("UNSAT", obtido.veredito(),
                    fluxo + " possível virou UNSAT (vazamento real perdido): " + obtido.condicoes());
        }
        assertTrue(aceitos.contains(obtido.veredito()),
                fluxo + ": esperado " + aceitos + ", obtido " + obtido.veredito() + " (" + obtido.motivo()
                        + ") para " + obtido.condicoes());
        if (obtido.veredito().equals("SAT") && esperado.has("modelo_exemplo")) {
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

    /** Os fluxos do gabarito, indexados (e ordenados) pela linha do sink. */
    private static Map<Integer, JsonObject> fluxosPorLinhaDoSink(JsonObject gabarito) {
        Map<Integer, JsonObject> porLinha = new TreeMap<>();
        for (JsonElement e : gabarito.getAsJsonArray("fluxos")) {
            JsonObject fluxo = e.getAsJsonObject();
            porLinha.put(fluxo.get("linha_sink").getAsInt(), fluxo);
        }
        return porLinha;
    }
}
