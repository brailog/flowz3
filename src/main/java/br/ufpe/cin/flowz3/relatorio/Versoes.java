package br.ufpe.cin.flowz3.relatorio;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Properties;

/**
 * Versões das ferramentas, para o campo {@code ferramentas} do relatório.
 *
 * <p>A do FlowDroid vem do {@code flowz3.properties}, que o Maven preenche com a versão do
 * {@code pom.xml}; a do Z3 vem da própria biblioteca nativa, em tempo de execução.
 */
public final class Versoes {

    private Versoes() {
    }

    /** {@code {"flowz3": ..., "flowdroid": ..., "z3": ...}}. */
    public static Map<String, String> ferramentas() {
        Properties props = new Properties();
        try (InputStream in = Versoes.class.getResourceAsStream("/flowz3.properties")) {
            if (in != null) {
                props.load(in);
            }
        } catch (IOException e) {
            throw new UncheckedIOException("não foi possível ler flowz3.properties", e);
        }
        Map<String, String> versoes = new LinkedHashMap<>();
        versoes.put("flowz3", props.getProperty("flowz3", "?"));
        versoes.put("flowdroid", props.getProperty("flowdroid", "?"));
        versoes.put("z3", com.microsoft.z3.Version.getString());
        return versoes;
    }
}
