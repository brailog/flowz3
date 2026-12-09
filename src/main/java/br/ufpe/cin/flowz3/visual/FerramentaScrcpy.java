package br.ufpe.cin.flowz3.visual;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Onde está o servidor do scrcpy ({@code scrcpy-server}, um jar que roda dentro do aparelho) e qual a
 * versão dele. O servidor só aceita ser chamado com a versão exata do cliente, então a versão vem do
 * próprio executável {@code scrcpy --version}.
 *
 * @param servidor o arquivo {@code scrcpy-server}
 * @param versao   ex.: {@code 5.0.1}
 */
public record FerramentaScrcpy(Path servidor, String versao) {

    private static final Logger LOG = LoggerFactory.getLogger(FerramentaScrcpy.class);
    private static final Pattern VERSAO = Pattern.compile("scrcpy (\\d+\\.\\d+(?:\\.\\d+)?)");

    /**
     * Procura o scrcpy: o executável no {@code PATH} (seguindo atalhos, como o
     * {@code ~/.local/bin/scrcpy}) e o servidor ao lado dele ou nas pastas de instalação comuns.
     *
     * @param servidorExplicito caminho dado em {@code --scrcpy-server}, se houver (tem prioridade)
     * @return a ferramenta, ou vazio com o motivo registrado no log
     */
    public static Optional<FerramentaScrcpy> localizar(Optional<Path> servidorExplicito) {
        Optional<Path> executavel = noPath("scrcpy");
        if (executavel.isEmpty()) {
            LOG.info("scrcpy não encontrado no PATH: a tela usa capturas do adb");
            return Optional.empty();
        }
        Optional<String> versao = versaoDe(executavel.get());
        Optional<Path> servidor = servidorExplicito.filter(Files::isRegularFile)
                .or(() -> candidatos(executavel.get()).stream().filter(Files::isRegularFile).findFirst());
        if (versao.isEmpty() || servidor.isEmpty()) {
            LOG.info("scrcpy sem {}: a tela usa capturas do adb", versao.isEmpty() ? "versão legível" : "scrcpy-server");
            return Optional.empty();
        }
        return Optional.of(new FerramentaScrcpy(servidor.get(), versao.get()));
    }

    /** Tira a versão da primeira linha de {@code scrcpy --version} (ex.: {@code scrcpy 5.0.1 <https://...>}). */
    static Optional<String> versaoNoTexto(String saida) {
        Matcher m = VERSAO.matcher(saida);
        return m.find() ? Optional.of(m.group(1)) : Optional.empty();
    }

    private static Optional<String> versaoDe(Path executavel) {
        try {
            return versaoNoTexto(ComandoExterno.executarTexto(List.of(executavel.toString(), "--version"), Duration.ofSeconds(5)));
        } catch (IOException e) {
            LOG.warn("Não consegui rodar {} --version: {}", executavel, e.getMessage());
            return Optional.empty();
        }
    }

    /** Lugares onde as instalações do scrcpy costumam pôr o servidor. */
    private static List<Path> candidatos(Path executavel) {
        List<Path> lista = new ArrayList<>();
        String doAmbiente = System.getenv("SCRCPY_SERVER_PATH"); // a mesma variável que o scrcpy respeita
        if (doAmbiente != null) {
            lista.add(Path.of(doAmbiente));
        }
        Path pasta = executavel.getParent();
        lista.add(pasta.resolve("scrcpy-server"));                     // pacote baixado do GitHub
        lista.add(pasta.resolve("../share/scrcpy/scrcpy-server").normalize()); // Homebrew, make install
        lista.add(Path.of("/usr/share/scrcpy/scrcpy-server"));          // pacotes de distribuição
        lista.add(Path.of("/usr/local/share/scrcpy/scrcpy-server"));
        return lista;
    }

    /** Como o {@code shutil.which} do Python, mas devolvendo o arquivo real (sem atalhos). */
    private static Optional<Path> noPath(String nome) {
        String path = System.getenv("PATH");
        if (path == null) {
            return Optional.empty();
        }
        for (String pasta : path.split(File.pathSeparator)) {
            Path candidato = Path.of(pasta, nome);
            if (Files.isExecutable(candidato)) {
                try {
                    return Optional.of(candidato.toRealPath());
                } catch (IOException e) {
                    return Optional.of(candidato);
                }
            }
        }
        return Optional.empty();
    }
}
