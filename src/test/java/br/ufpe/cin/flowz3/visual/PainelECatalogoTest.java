package br.ufpe.cin.flowz3.visual;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Testes do {@link CatalogoDeApps} e do {@link PainelDoApp} com pastas temporárias: um app
 * inventado ({@code demo}) com um JSON no formato do flowz3. Não depende de emulador nem de APK real.
 */
class PainelECatalogoTest {

    private static final String JSON = """
            {"apk": "demo.apk", "ferramentas": {"flowz3": "x"}, "configuracao": {"k": 1},
             "resumo": {"total": 2, "sat": 1, "unsat": 1, "unknown": 0}, "tempos_ms": {"total": 10},
             "fluxos": [
              {"id": 1, "veredito": "SAT", "motivo": "",
               "source": {"metodo": "<ex.demo.Tela: void onClick(android.view.View)>", "linha": 10},
               "sink": {"metodo": "<ex.demo.Tela$1: void run()>", "linha": 14},
               "condicoes": [{"smt": "(not (<= n 10))", "linha": 12, "situacao": "EXATA",
                              "metodo": "<ex.demo.Util: boolean ok(int)>"},
                             {"smt": "(> n 0)", "linha": 13, "situacao": "EXATA"}],
               "condicoes_nao_traduzidas": [],
               "variaveis": {"n": "Integer.parseInt(texto do campo campoN)"},
               "modelo": {"n": "11"}},
              {"id": 2, "veredito": "UNSAT", "motivo": "",
               "source": {"metodo": "<ex.demo.Tela: void onClick(android.view.View)>", "linha": 10},
               "sink": {"metodo": "<ex.demo.Tela: void onClick(android.view.View)>", "linha": 16},
               "condicoes": [], "variaveis": {}, "modelo": {}}
             ]}
            """;

    /** Cria apks/demo.apk, fontes/demo/src/main/java/ex/demo/Tela.java e analises/demo.json. */
    private static Path[] criarPastas(Path raiz, boolean comAnalise) throws IOException {
        Path apks = Files.createDirectories(raiz.resolve("apks"));
        Path fontes = raiz.resolve("fontes");
        Path analises = Files.createDirectories(raiz.resolve("analises"));
        Files.write(apks.resolve("demo.apk"), new byte[] {1});
        Files.writeString(apks.resolve("leia-me.txt"), "não é apk");
        Path java = Files.createDirectories(fontes.resolve("demo/src/main/java/ex/demo"));
        Files.writeString(java.resolve("Tela.java"), "package ex.demo;\nclass Tela {}\n");
        if (comAnalise) {
            Files.writeString(analises.resolve("demo.json"), JSON);
        }
        return new Path[] {apks, fontes, analises};
    }

    @Test
    void catalogoJuntaApkFontesEAnalisePeloNome(@TempDir Path raiz) throws IOException {
        Path[] p = criarPastas(raiz, true);
        List<AppVisual> apps = new CatalogoDeApps(p[0], p[1], p[2], Optional.empty()).listar();

        assertEquals(1, apps.size(), "só arquivos .apk contam");
        AppVisual app = apps.get(0);
        assertEquals("demo", app.nome());
        assertEquals(p[1].resolve("demo/src/main/java"), app.fontes());
        assertEquals(p[2].resolve("demo.json"), app.analise());
        assertNull(app.pacote(), "sem aapt2 não há pacote");
    }

    @Test
    void appSemAnaliseAindaAparece(@TempDir Path raiz) throws IOException {
        Path[] p = criarPastas(raiz, false);
        AppVisual app = new CatalogoDeApps(p[0], p[1], p[2], Optional.empty()).buscar("demo").orElseThrow();

        JsonObject painel = PainelDoApp.montar(app);
        assertTrue(painel.get("analise") == null || painel.get("analise").isJsonNull());
        assertEquals(0, painel.getAsJsonArray("fluxos").size());
        assertEquals(1, painel.getAsJsonArray("arquivos").size());
    }

    @Test
    void painelTrazCodigoEFluxosEnriquecidos(@TempDir Path raiz) throws IOException {
        Path[] p = criarPastas(raiz, true);
        AppVisual app = new CatalogoDeApps(p[0], p[1], p[2], Optional.empty()).buscar("demo").orElseThrow();
        JsonObject painel = PainelDoApp.montar(app);

        JsonObject arquivo = painel.getAsJsonArray("arquivos").get(0).getAsJsonObject();
        assertEquals("ex.demo.Tela", arquivo.get("classe").getAsString());
        assertEquals("ex/demo/Tela.java", arquivo.get("caminho").getAsString());
        assertEquals("class Tela {}", arquivo.getAsJsonArray("linhas").get(1).getAsString());

        JsonObject f1 = painel.getAsJsonArray("fluxos").get(0).getAsJsonObject();
        assertEquals("ex.demo.Tela", f1.getAsJsonObject("sink").get("classe").getAsString(), "Tela$1 está em Tela.java");
        JsonObject c0 = f1.getAsJsonArray("condicoes").get(0).getAsJsonObject();
        assertEquals("ex.demo.Util", c0.get("classe").getAsString(), "classe vem do 'metodo' da condição");
        assertEquals("n > 10", c0.get("legivel").getAsString());
        JsonObject c1 = f1.getAsJsonArray("condicoes").get(1).getAsJsonObject();
        assertEquals("ex.demo.Tela", c1.get("classe").getAsString(), "sem 'metodo': supõe a classe do sink");
        assertEquals("Digite 11 no campo campoN",
                f1.getAsJsonArray("acoes").get(0).getAsJsonObject().get("texto").getAsString());
        assertTrue(f1.get("explicacao").getAsString().startsWith("Vazamento possível"));

        JsonObject f2 = painel.getAsJsonArray("fluxos").get(1).getAsJsonObject();
        assertEquals(0, f2.getAsJsonArray("acoes").size());
        assertTrue(f2.get("explicacao").getAsString().startsWith("Caminho impossível"));
    }

    @Test
    void classeDoMetodoDoSoot() {
        assertEquals("a.b.C", PainelDoApp.classeDoMetodo("<a.b.C: void m()>"));
        assertEquals("a.b.C", PainelDoApp.classeDoMetodo("<a.b.C$Interna$1: int f(int)>"));
        assertNull(PainelDoApp.classeDoMetodo("sem formato"));
        assertNull(PainelDoApp.classeDoMetodo(null));
    }

    @Test
    void unknownExplicaOMotivo() {
        JsonObject f = JsonParser.parseString("{\"veredito\": \"UNKNOWN\", \"motivo\": \"timeout do Z3\"}").getAsJsonObject();
        String texto = PainelDoApp.explicar(f);
        assertTrue(texto.contains("timeout do Z3"));
        assertFalse(texto.contains("impossível"));
    }
}
