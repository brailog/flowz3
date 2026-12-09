package br.ufpe.cin.flowz3.visual;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Lê o nome do pacote Android de um APK com o {@code aapt2} do SDK (ex.: {@code br.exemplo.app}),
 * guardando o resultado: cada leitura custa ~50 ms (como um {@code functools.cache} do Python).
 */
final class LeitorDePacote {

    private static final Logger LOG = LoggerFactory.getLogger(LeitorDePacote.class);

    private final Optional<Path> aapt2;
    /** Chave: caminho + data de modificação, para um APK recompilado ser lido de novo. */
    private final Map<String, String> pacotes = new ConcurrentHashMap<>();

    LeitorDePacote(Optional<Path> aapt2) {
        this.aapt2 = aapt2;
    }

    /** O pacote do APK, ou {@code null} se não há {@code aapt2} ou a leitura falhou. */
    String pacoteDe(Path apk) {
        if (aapt2.isEmpty()) {
            return null;
        }
        String chave = apk.toAbsolutePath() + "@" + ultimaModificacao(apk);
        return pacotes.computeIfAbsent(chave, k -> lerPacote(apk));
    }

    /** {@code aapt2 dump packagename app.apk} escreve só o nome do pacote. */
    private String lerPacote(Path apk) {
        try {
            String saida = ComandoExterno.executarTexto(
                    List.of(aapt2.get().toString(), "dump", "packagename", apk.toString()), Duration.ofSeconds(20));
            String pacote = saida.strip();
            return pacote.isEmpty() ? null : pacote;
        } catch (IOException e) {
            LOG.warn("Não consegui ler o pacote de {}: {}", apk, e.getMessage());
            return null; // ConcurrentHashMap não guarda null: tentamos de novo no próximo pedido
        }
    }

    private static long ultimaModificacao(Path arquivo) {
        try {
            return Files.getLastModifiedTime(arquivo).toMillis();
        } catch (IOException e) {
            return 0;
        }
    }
}
