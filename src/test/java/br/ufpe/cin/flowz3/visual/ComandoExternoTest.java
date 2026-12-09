package br.ufpe.cin.flowz3.visual;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Testes do {@link ComandoExterno} com programas reais ({@code /bin/sh}). É o mesmo caminho usado
 * para chamar o {@code adb}; sem {@code /bin/sh} (Windows), os testes são pulados.
 */
class ComandoExternoTest {

    @BeforeEach
    void precisaDeShell() {
        assumeTrue(Files.isExecutable(Path.of("/bin/sh")), "sem /bin/sh nesta máquina");
    }

    @Test
    void devolveASaidaPadrao() throws IOException {
        assertEquals("oi\n", ComandoExterno.executarTexto(List.of("/bin/sh", "-c", "echo oi"), Duration.ofSeconds(5)));
    }

    @Test
    void entradaFechadaNaoTrava() throws IOException {
        // "cat" lê a entrada padrão até o fim: se não a fecharmos, ele espera para sempre.
        assertEquals("", ComandoExterno.executarTexto(List.of("cat"), Duration.ofSeconds(5)));
    }

    @Test
    void codigoDeErroViraExcecaoComAMensagem() {
        IOException e = assertThrows(IOException.class, () -> ComandoExterno.executar(
                List.of("/bin/sh", "-c", "echo deu ruim >&2; exit 3"), Duration.ofSeconds(5)));
        assertTrue(e.getMessage().contains("código 3"), e.getMessage());
        assertTrue(e.getMessage().contains("deu ruim"), e.getMessage());
    }

    @Test
    void demoraDemaisViraExcecao() {
        IOException e = assertThrows(IOException.class, () -> ComandoExterno.executar(
                List.of("/bin/sh", "-c", "sleep 5"), Duration.ofMillis(300)));
        assertTrue(e.getMessage().contains("tempo esgotado"), e.getMessage());
    }

    @Test
    void programaInexistenteViraExcecao() {
        assertThrows(IOException.class, () -> ComandoExterno.executar(
                List.of("/nao/existe/programa"), Duration.ofSeconds(5)));
    }
}
