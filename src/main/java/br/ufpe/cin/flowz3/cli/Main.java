package br.ufpe.cin.flowz3.cli;

import br.ufpe.cin.flowz3.flowdroid.AnalisadorFlowDroid;
import br.ufpe.cin.flowz3.flowdroid.FluxoTaint;
import br.ufpe.cin.flowz3.relatorio.EscritorJson;
import br.ufpe.cin.flowz3.relatorio.FluxoRelatorio;
import br.ufpe.cin.flowz3.relatorio.GeradorDeRelatorio;
import br.ufpe.cin.flowz3.relatorio.Relatorio;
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
 * <p>Fluxo: roda o FlowDroid, gera o relatório (condições → Z3 → veredito) e grava o JSON em
 * {@code --out}. Na tela vai só um resumo por fluxo; os detalhes ficam no JSON.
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
        try {
            long inicio = System.nanoTime();
            List<FluxoTaint> fluxos = new AnalisadorFlowDroid(platforms, sourcesSinks).analisar(apk);
            long tempoFlowdroidMs = (System.nanoTime() - inicio) / 1_000_000;

            Relatorio.Configuracao config = new Relatorio.Configuracao(k, timeoutMs, sourcesSinks.toString(),
                    AnalisadorFlowDroid.TAINT_WRAPPER);
            Relatorio relatorio = new GeradorDeRelatorio(config).gerar(apk, fluxos, tempoFlowdroidMs);
            EscritorJson.gravar(relatorio, saida);
            imprimirResumo(out, relatorio);
            return 0;
        } catch (IOException e) {
            err.println("Erro ao analisar o APK ou gravar a saída: " + e.getMessage());
            return ERRO_ANALISE;
        }
    }

    /** Uma linha por fluxo e o resumo; o detalhe está no JSON. */
    private void imprimirResumo(PrintWriter out, Relatorio r) {
        out.printf("%s: %d fluxo(s)%n", r.apk(), r.resumo().total());
        for (FluxoRelatorio f : r.fluxos()) {
            out.printf("  fluxo %d  linha %d  %-7s %s%n", f.id(), f.sink().linha(), f.veredito(),
                    f.modelo().isEmpty() ? f.motivo() : "modelo " + f.modelo());
        }
        out.printf("Resumo: SAT %d, UNSAT %d, UNKNOWN %d | tempos (ms) %s%n", r.resumo().sat(),
                r.resumo().unsat(), r.resumo().unknown(), r.temposMs());
        out.printf("Relatório gravado em %s%n", saida);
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
