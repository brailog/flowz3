package br.ufpe.cin.flowz3.cli;

import br.ufpe.cin.flowz3.condicoes.CondicaoDeControle;
import br.ufpe.cin.flowz3.condicoes.CondicoesDoFluxo;
import br.ufpe.cin.flowz3.condicoes.ExtratorDeCondicoesDeControle;
import br.ufpe.cin.flowz3.flowdroid.AnalisadorFlowDroid;
import br.ufpe.cin.flowz3.flowdroid.FluxoTaint;
import br.ufpe.cin.flowz3.flowdroid.PontoNoCodigo;
import picocli.CommandLine;
import picocli.CommandLine.Command;
import picocli.CommandLine.Model.CommandSpec;
import picocli.CommandLine.Option;
import picocli.CommandLine.Spec;

import java.io.IOException;
import java.io.PrintWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.Callable;

/**
 * Ponto de entrada da ferramenta: {@code java -jar target/flowz3.jar --apk ... --platforms ...}.
 *
 * <p>Usamos o picocli, que faz o papel do {@code argparse} do Python. Cada campo anotado com
 * {@code @Option} vira uma opção de linha de comando, e o picocli preenche o campo antes de chamar
 * {@link #call()}. O {@code --help} é gerado automaticamente.
 *
 * <p>Hoje a CLI roda o FlowDroid (F1.1) e lista cada fluxo com o caminho em Jimple e as condições de
 * controle (F1.2). A tradução para o Z3 e o JSON de saída entram nas features seguintes (F1.3 a F1.6).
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

    /** Código de saída quando o FlowDroid não consegue ler o APK ou as plataformas. */
    static final int ERRO_ANALISE = 3;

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
        out.printf("APK: %s | plataformas: %s | k = %d | timeout = %d ms%n", apk, platforms, k, timeoutMs);
        List<FluxoTaint> fluxos;
        try {
            fluxos = new AnalisadorFlowDroid(platforms, sourcesSinks).analisar(apk);
        } catch (IOException e) {
            err.println("Erro ao analisar o APK: " + e.getMessage());
            return ERRO_ANALISE;
        }
        imprimir(out, fluxos);
        out.println("(Tradução para o Z3 e saída em " + saida + " entram nas features F1.3 a F1.6.)");
        return 0;
    }

    /** Mostra cada fluxo com o caminho em Jimple e as condições de controle, para conferência à mão. */
    private static void imprimir(PrintWriter out, List<FluxoTaint> fluxos) {
        out.printf("%d fluxo(s) encontrado(s).%n", fluxos.size());
        ExtratorDeCondicoesDeControle extrator = new ExtratorDeCondicoesDeControle();
        for (FluxoTaint f : fluxos) {
            out.printf("%nFluxo %d%n  source: %s%n  sink:   %s%n  caminho (%d comandos):%n",
                    f.id(), f.source(), f.sink(), f.caminho().size());
            for (PontoNoCodigo p : f.caminho()) {
                out.printf("    [linha %d] %s%n", p.linha(), p.jimple());
            }
            imprimirCondicoes(out, extrator.extrair(f));
        }
    }

    private static void imprimirCondicoes(PrintWriter out, CondicoesDoFluxo r) {
        out.printf("  condições de controle (%d):%n", r.condicoes().size());
        for (CondicaoDeControle c : r.condicoes()) {
            out.printf("    %s%n", c);
        }
        for (String aviso : r.avisos()) {
            out.printf("  AVISO: %s%n", aviso);
        }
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
