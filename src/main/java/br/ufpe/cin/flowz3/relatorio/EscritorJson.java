package br.ufpe.cin.flowz3.relatorio;

import com.google.gson.FieldNamingPolicy;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Grava o {@link Relatorio} em JSON com o Gson.
 *
 * <p>Equivale ao {@code json.dumps(relatorio, indent=2, ensure_ascii=False)} do Python. Os
 * componentes dos records em {@code camelCase} viram chaves em {@code snake_case}
 * ({@code condicoesNaoTraduzidas} → {@code condicoes_nao_traduzidas}), que é mais natural para
 * quem vai ler o arquivo em Python na etapa 2.
 */
public final class EscritorJson {

    private static final Gson GSON = new GsonBuilder()
            .setFieldNamingPolicy(FieldNamingPolicy.LOWER_CASE_WITH_UNDERSCORES)
            .setPrettyPrinting()
            .disableHtmlEscaping() // mantém <, > e = legíveis no Jimple
            .create();

    private EscritorJson() {
    }

    /** Converte o relatório em texto JSON. */
    public static String paraTexto(Relatorio relatorio) {
        return GSON.toJson(relatorio);
    }

    /**
     * Grava o relatório no arquivo, criando as pastas que faltarem.
     *
     * @throws IOException se não for possível escrever
     */
    public static void gravar(Relatorio relatorio, Path arquivo) throws IOException {
        Path pasta = arquivo.toAbsolutePath().getParent();
        if (pasta != null) {
            Files.createDirectories(pasta);
        }
        Files.writeString(arquivo, paraTexto(relatorio) + "\n", StandardCharsets.UTF_8);
    }
}
