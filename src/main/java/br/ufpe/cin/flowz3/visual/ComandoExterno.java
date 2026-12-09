package br.ufpe.cin.flowz3.visual;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Roda um programa externo (adb, aapt2) e devolve o que ele escreveu na saída padrão.
 *
 * <p>Equivale a {@code subprocess.run(args, capture_output=True, timeout=...)} do Python. Em Java
 * isso dá mais trabalho: a saída precisa ser lida <b>enquanto</b> o processo roda (senão ele trava
 * quando o buffer do pipe enche), por isso a leitura vai para outra thread.
 */
final class ComandoExterno {

    private ComandoExterno() {
    }

    /**
     * Executa o comando e espera terminar.
     *
     * @param argumentos programa e argumentos, ex.: {@code ["adb", "devices"]}
     * @param limite     tempo máximo; passou disso, o processo é morto
     * @return bytes da saída padrão
     * @throws IOException se o programa não existe, demora demais ou termina com código ≠ 0
     *                     (a mensagem traz o que ele escreveu no erro padrão)
     */
    static byte[] executar(List<String> argumentos, Duration limite) throws IOException {
        Process processo = new ProcessBuilder(argumentos).start();
        processo.getOutputStream().close(); // o programa não lê nada de nós: fecha a entrada (como stdin=DEVNULL)
        CompletableFuture<byte[]> saida = lerEmOutraThread(processo.getInputStream());
        CompletableFuture<byte[]> erro = lerEmOutraThread(processo.getErrorStream());
        try {
            if (!processo.waitFor(limite.toMillis(), TimeUnit.MILLISECONDS)) {
                processo.destroyForcibly();
                throw new IOException("tempo esgotado (" + limite.toSeconds() + " s): " + String.join(" ", argumentos));
            }
            byte[] bytes = saida.get(5, TimeUnit.SECONDS);
            if (processo.exitValue() != 0) {
                String msg = new String(erro.get(5, TimeUnit.SECONDS), StandardCharsets.UTF_8).strip();
                throw new IOException(String.join(" ", argumentos.subList(0, Math.min(4, argumentos.size())))
                        + " terminou com código " + processo.exitValue() + (msg.isEmpty() ? "" : ": " + msg));
            }
            return bytes;
        } catch (InterruptedException e) {
            processo.destroyForcibly();
            Thread.currentThread().interrupt();
            throw new IOException("interrompido: " + String.join(" ", argumentos), e);
        } catch (ExecutionException | TimeoutException e) {
            throw new IOException("falha ao ler a saída de " + argumentos.get(0), e);
        }
    }

    /** Atalho para comandos que devolvem texto. */
    static String executarTexto(List<String> argumentos, Duration limite) throws IOException {
        return new String(executar(argumentos, limite), StandardCharsets.UTF_8);
    }

    private static CompletableFuture<byte[]> lerEmOutraThread(InputStream entrada) {
        return CompletableFuture.supplyAsync(() -> {
            try (entrada) {
                return entrada.readAllBytes();
            } catch (IOException e) {
                // A leitura só falha se o processo morrer no meio; quem chamou já vai receber o erro
                // pelo código de saída, então aqui devolvemos o que der (nada).
                return new byte[0];
            }
        });
    }
}
