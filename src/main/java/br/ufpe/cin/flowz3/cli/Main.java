package br.ufpe.cin.flowz3.cli;

import picocli.CommandLine;
import picocli.CommandLine.Command;
import picocli.CommandLine.Model.CommandSpec;
import picocli.CommandLine.Option;
import picocli.CommandLine.Spec;

import java.io.PrintWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.Callable;

/**
 * Ponto de entrada da ferramenta: {@code java -jar target/flowz3.jar --apk ... --platforms ...}.
 *
 * <p>Usamos o picocli, que faz o papel do {@code argparse} do Python. Cada campo anotado com
 * {@code @Option} vira uma opção de linha de comando, e o picocli preenche o campo antes de chamar
 * {@link #call()}. O {@code --help} é gerado automaticamente.
 *
 * <p>Na F1.0 a CLI só valida os argumentos. A análise de verdade entra a partir da F1.1.
 */
@Command(
        name = "flowz3",
        mixinStandardHelpOptions = true, // adiciona --help e --version
        version = "flowz3 0.1.0",
        description = "Triagem de alarmes do FlowDroid com o Z3: marca cada fluxo source->sink como "
                + "SAT (caminho possível, com modelo), UNSAT (caminho impossível) ou UNKNOWN.")
public final class Main implements Callable<Integer> {

    /** Código de saída para argumentos que apontam para arquivos inexistentes. */
    static final int ERRO_ARGUMENTOS = 2;

    /** Injetado pelo picocli; dá acesso às saídas padrão configuradas (útil nos testes). */
    @Spec
    CommandSpec spec;

    @Option(names = "--apk", required = true, description = "APK a analisar.")
    Path apk;

    @Option(names = "--platforms", required = true,
            description = "Pasta android-platforms (contém android-NN/android.jar), exigida pelo FlowDroid.")
    Path platforms;

    @Option(names = "--sources-sinks", defaultValue = "config/SourcesAndSinks.txt",
            description = "Arquivo de sources e sinks do FlowDroid (padrão: ${DEFAULT-VALUE}).")
    Path sourcesSinks;

    @Option(names = "--out", defaultValue = "saida/analise.json",
            description = "Arquivo JSON de saída (padrão: ${DEFAULT-VALUE}).")
    Path saida;

    @Option(names = "--k", defaultValue = "1",
            description = "Quantas vezes desenrolar cada laço (padrão: ${DEFAULT-VALUE}).")
    int k;

    @Option(names = "--timeout", defaultValue = "5000",
            description = "Timeout de cada consulta ao Z3, em ms (padrão: ${DEFAULT-VALUE}).")
    int timeoutMs;

    /**
     * Executa o comando depois que o picocli preencheu as opções.
     *
     * @return código de saída do processo (0 = sucesso)
     */
    @Override
    public Integer call() {
        PrintWriter out = spec.commandLine().getOut();
        PrintWriter err = spec.commandLine().getErr();
        if (!argumentosValidos(err)) {
            return ERRO_ARGUMENTOS;
        }
        out.printf("APK: %s%nPlataformas: %s%nSources/sinks: %s%nSaída: %s%nk = %d, timeout = %d ms%n",
                apk, platforms, sourcesSinks, saida, k, timeoutMs);
        out.println("A análise com FlowDroid + Z3 ainda não foi implementada (entra na F1.1).");
        return 0;
    }

    /** Confere se os arquivos e pastas de entrada existem e se k e timeout fazem sentido. */
    private boolean argumentosValidos(PrintWriter err) {
        boolean ok = true;
        if (!Files.isRegularFile(apk)) {
            err.println("APK não encontrado: " + apk);
            ok = false;
        }
        if (!Files.isDirectory(platforms)) {
            err.println("Pasta android-platforms não encontrada: " + platforms);
            ok = false;
        }
        if (!Files.isRegularFile(sourcesSinks)) {
            err.println("Arquivo de sources/sinks não encontrado: " + sourcesSinks);
            ok = false;
        }
        if (k < 0 || timeoutMs <= 0) {
            err.println("--k deve ser >= 0 e --timeout deve ser > 0");
            ok = false;
        }
        return ok;
    }

    /**
     * Cria a linha de comando do picocli. Separado do {@code main} para os testes poderem
     * executar a CLI sem encerrar a JVM.
     */
    public static CommandLine linhaDeComando() {
        return new CommandLine(new Main());
    }

    /**
     * Equivale ao {@code if __name__ == "__main__": main()} do Python.
     */
    public static void main(String[] args) {
        System.exit(linhaDeComando().execute(args));
    }
}
