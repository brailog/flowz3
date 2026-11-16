package br.ufpe.cin.flowz3.relatorio;

import br.ufpe.cin.flowz3.AppsDeTeste;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Teste de snapshot do JSON do {@code app01-inteiros} (F1.6).
 *
 * <p>Compara o JSON gerado com um arquivo guardado em {@code src/test/resources/snapshots/}.
 * Os tempos variam a cada execução, então todas as chaves com "tempo" são removidas antes de
 * comparar. Qualquer outra mudança no formato quebra o teste, de propósito: mudar o JSON muda o
 * contrato com a etapa 2 e precisa ser intencional.
 *
 * <p>Para atualizar o snapshot depois de uma mudança intencional:
 * <pre>mvn -q test -Dtest=RelatorioSnapshotTest -Dflowz3.atualizarSnapshots=true</pre>
 * e revise o diff do arquivo antes de fazer o commit.
 */
class RelatorioSnapshotTest {

    private static final Path SNAPSHOT = Path.of("src/test/resources/snapshots/app01-inteiros.json");

    @Test
    void jsonDoApp01BateComSnapshot() throws Exception {
        Relatorio relatorio = AppsDeTeste.analisar("app01-inteiros", 1);
        JsonObject obtido = semTempos(JsonParser.parseString(EscritorJson.paraTexto(relatorio)));

        if (Boolean.getBoolean("flowz3.atualizarSnapshots")) {
            Files.createDirectories(SNAPSHOT.getParent());
            Files.writeString(SNAPSHOT, new com.google.gson.GsonBuilder().setPrettyPrinting()
                    .disableHtmlEscaping().create().toJson(obtido) + "\n");
        }
        assertTrue(Files.isRegularFile(SNAPSHOT), "snapshot ausente; gere com -Dflowz3.atualizarSnapshots=true");
        JsonElement esperado = JsonParser.parseString(Files.readString(SNAPSHOT));
        assertEquals(esperado, obtido, "JSON do app01 mudou; se foi intencional, atualize o snapshot");
    }

    /** Remove, recursivamente, as chaves que contêm "tempo" (variam a cada execução). */
    private static JsonObject semTempos(JsonElement elemento) {
        JsonObject objeto = elemento.getAsJsonObject().deepCopy();
        limpar(objeto);
        return objeto;
    }

    private static void limpar(JsonElement e) {
        if (e.isJsonObject()) {
            JsonObject o = e.getAsJsonObject();
            o.keySet().removeIf(chave -> chave.contains("tempo"));
            o.entrySet().forEach(par -> limpar(par.getValue()));
        } else if (e.isJsonArray()) {
            e.getAsJsonArray().forEach(RelatorioSnapshotTest::limpar);
        }
    }

    /** Sanidade do próprio teste: a limpeza não pode apagar o que interessa. */
    @Test
    void limpezaSoRemoveTempos() throws IOException {
        JsonObject o = JsonParser.parseString("{\"veredito\":\"SAT\",\"tempo_ms\":{\"z3\":4},"
                + "\"fluxos\":[{\"tempo_ms\":1,\"id\":2}]}").getAsJsonObject();
        assertEquals(JsonParser.parseString("{\"veredito\":\"SAT\",\"fluxos\":[{\"id\":2}]}"), semTempos(o));
    }
}
