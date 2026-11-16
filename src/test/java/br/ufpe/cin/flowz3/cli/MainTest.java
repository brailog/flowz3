package br.ufpe.cin.flowz3.cli;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import picocli.CommandLine;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Testes da CLI. Usamos {@link Main#linhaDeComando()} em vez de {@code main}, porque o
 * {@code main} chama {@code System.exit} e encerraria a JVM dos testes.
 */
class MainTest {

    @Test
    void ajudaListaTodasAsOpcoes() {
        CommandLine cli = Main.linhaDeComando();
        StringWriter saida = new StringWriter();
        cli.setOut(new PrintWriter(saida));

        int codigo = cli.execute("--help");

        assertEquals(0, codigo);
        for (String opcao : new String[] {"--apk", "--platforms", "--sources-sinks", "--out", "--k", "--timeout"}) {
            assertTrue(saida.toString().contains(opcao), "ajuda sem a opção " + opcao);
        }
    }

    @Test
    void semApkFalha() {
        CommandLine cli = Main.linhaDeComando();
        cli.setErr(new PrintWriter(new StringWriter())); // silencia a mensagem de erro no teste

        assertNotEquals(0, cli.execute("--platforms", "/tmp"));
    }

    @Test
    void apkInexistenteDaErroDeArgumentos(@TempDir Path pasta) {
        CommandLine cli = Main.linhaDeComando();
        cli.setErr(new PrintWriter(new StringWriter()));
        int codigo = cli.execute(
                "--apk", pasta.resolve("nao-existe.apk").toString(),
                "--platforms", pasta.toString());

        assertEquals(Main.ERRO_ARGUMENTOS, codigo);
    }
}
