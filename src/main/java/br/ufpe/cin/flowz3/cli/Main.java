package br.ufpe.cin.flowz3.cli;

import br.ufpe.cin.flowz3.condicoes.CondicaoTraduzida;
import br.ufpe.cin.flowz3.condicoes.CondicoesDoFluxo;
import br.ufpe.cin.flowz3.condicoes.ExtratorDeCondicoesDeControle;
import br.ufpe.cin.flowz3.condicoes.FormulaDoCaminho;
import br.ufpe.cin.flowz3.condicoes.TradutorDeCondicoes;
import br.ufpe.cin.flowz3.flowdroid.AnalisadorFlowDroid;
import br.ufpe.cin.flowz3.flowdroid.FluxoTaint;
import br.ufpe.cin.flowz3.flowdroid.PontoNoCodigo;
import br.ufpe.cin.flowz3.z3.AvaliadorDeCaminho;
import br.ufpe.cin.flowz3.z3.ResultadoDoFluxo;
import br.ufpe.cin.flowz3.z3.Veredito;
import br.ufpe.cin.flowz3.z3.VerificadorZ3;
import picocli.CommandLine;
import picocli.CommandLine.Command;
import picocli.CommandLine.Model.CommandSpec;
import picocli.CommandLine.Option;
import picocli.CommandLine.Spec;

import java.io.IOException;
import java.io.PrintWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;

/**
 * Ponto de entrada da ferramenta: {@code java -jar target/flowz3.jar --apk ... --platforms ...}.
 *
 * <p>Usamos o picocli, que faz o papel do {@code argparse} do Python. Cada campo anotado com
 * {@code @Option} vira uma opção de linha de comando, e o picocli preenche o campo antes de chamar
 * {@link #call()}. O {@code --help} é gerado automaticamente.
 *
 * <p>Hoje a CLI roda o FlowDroid (F1.1) e lista cada fluxo com o caminho em Jimple, as condições de
 * controle (F1.2), a tradução delas para o Z3 (F1.3) e o veredito com o modelo (F1.4). O JSON de
 * saída entra na F1.6.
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
        out.println("(Gravação em " + saida + " entra na F1.6.)");
        return 0;
    }

    /** Mostra cada fluxo com o caminho em Jimple e as condições de controle, para conferência à mão. */
    private void imprimir(PrintWriter out, List<FluxoTaint> fluxos) {
        out.printf("%d fluxo(s) encontrado(s).%n", fluxos.size());
        ExtratorDeCondicoesDeControle extrator = new ExtratorDeCondicoesDeControle();
        // EnumMap: dicionário cujas chaves são os valores de um enum (como Counter() em Python).
        Map<Veredito, Integer> contagem = new EnumMap<>(Veredito.class);
        try (VerificadorZ3 z3 = new VerificadorZ3(timeoutMs)) {
            TradutorDeCondicoes tradutor = new TradutorDeCondicoes(z3.contexto());
            AvaliadorDeCaminho avaliador = new AvaliadorDeCaminho(z3);
            for (FluxoTaint f : fluxos) {
                imprimirFluxo(out, f);
                CondicoesDoFluxo condicoes = extrator.extrair(f);
                imprimirAvisos(out, condicoes);
                FormulaDoCaminho formula = tradutor.traduzir(condicoes);
                imprimirFormula(out, formula);
                ResultadoDoFluxo resultado = avaliador.avaliar(formula);
                imprimirResultado(out, resultado);
                contagem.merge(resultado.veredito(), 1, Integer::sum);
            }
        }
        out.printf("%nResumo: %d fluxo(s): SAT %d, UNSAT %d, UNKNOWN %d%n", fluxos.size(),
                contagem.getOrDefault(Veredito.SAT, 0), contagem.getOrDefault(Veredito.UNSAT, 0),
                contagem.getOrDefault(Veredito.UNKNOWN, 0));
    }

    /** Veredito final, modelo (se SAT), motivo e tempo do Z3. */
    private static void imprimirResultado(PrintWriter out, ResultadoDoFluxo r) {
        out.printf("  VEREDITO: %s%s  (Z3: %d ms)%n", r.veredito(),
                r.modelo().isEmpty() ? "" : "  modelo " + r.modelo(), r.tempoZ3Ms());
        if (!r.motivo().isEmpty()) {
            out.printf("  motivo: %s%n", r.motivo());
        }
    }

    private static void imprimirFluxo(PrintWriter out, FluxoTaint f) {
        out.printf("%nFluxo %d%n  source: %s%n  sink:   %s%n  caminho (%d comandos):%n",
                f.id(), f.source(), f.sink(), f.caminho().size());
        for (PontoNoCodigo p : f.caminho()) {
            out.printf("    [linha %d] %s%n", p.linha(), p.jimple());
        }
    }

    private static void imprimirAvisos(PrintWriter out, CondicoesDoFluxo r) {
        for (String aviso : r.avisos()) {
            out.printf("  AVISO: %s%n", aviso);
        }
    }

    /** Condições traduzidas para o Z3 e de onde vem cada variável. */
    private static void imprimirFormula(PrintWriter out, FormulaDoCaminho formula) {
        out.printf("  condições (%d):%n", formula.condicoes().size());
        for (CondicaoTraduzida c : formula.condicoes()) {
            out.printf("    %s%n", c);
        }
        formula.variaveis().forEach((nome, origem) -> out.printf("  variável %s: %s%n", nome, origem));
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
