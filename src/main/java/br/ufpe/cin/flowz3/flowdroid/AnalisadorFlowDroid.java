package br.ufpe.cin.flowz3.flowdroid;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import soot.PhaseOptions;
import soot.SootMethod;
import soot.jimple.Stmt;
import soot.jimple.infoflow.InfoflowConfiguration;
import soot.jimple.infoflow.InfoflowConfiguration.CodeEliminationMode;
import soot.jimple.infoflow.InfoflowConfiguration.PathReconstructionMode;
import soot.jimple.infoflow.android.InfoflowAndroidConfiguration;
import soot.jimple.infoflow.android.SetupApplication;
import soot.jimple.infoflow.android.config.SootConfigForAndroid;
import soot.jimple.infoflow.results.InfoflowResults;
import soot.jimple.infoflow.results.ResultSinkInfo;
import soot.jimple.infoflow.results.ResultSourceInfo;
import soot.jimple.infoflow.solver.cfg.IInfoflowCFG;
import soot.jimple.infoflow.taintWrappers.EasyTaintWrapper;
import soot.options.Options;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Roda o FlowDroid num APK qualquer e devolve os fluxos source→sink com o caminho em Jimple.
 *
 * <p>Usa o FlowDroid como biblioteca (não pela linha de comando dele), porque precisamos dos objetos
 * do Soot ({@code Stmt}, {@code SootMethod}) para extrair as condições nas próximas features.
 *
 * <p>Atenção: o Soot guarda estado global (a "Scene", parecido com variáveis de módulo em Python).
 * Por isso uma análise por vez, sem threads concorrentes. O {@link SetupApplication} reinicia esse
 * estado a cada execução.
 */
public final class AnalisadorFlowDroid {

    private static final Logger LOG = LoggerFactory.getLogger(AnalisadorFlowDroid.class);

    /** Descrição do taint wrapper usado, gravada no JSON (ver {@link #analisar}). */
    public static final String TAINT_WRAPPER = "EasyTaintWrapper (lista padrão do FlowDroid)";

    private final Path plataformas;
    private final Path sourcesSinks;

    /**
     * @param plataformas  pasta com {@code android-NN/android.jar} (ver {@code apks/README.md})
     * @param sourcesSinks arquivo de sources e sinks no formato do FlowDroid
     */
    public AnalisadorFlowDroid(Path plataformas, Path sourcesSinks) {
        this.plataformas = plataformas;
        this.sourcesSinks = sourcesSinks;
    }

    /**
     * Analisa um APK e devolve os fluxos encontrados, ordenados por sink e source.
     *
     * @param apk arquivo .apk
     * @return lista de fluxos (vazia se não houver vazamento)
     * @throws IOException se o APK, as plataformas ou o arquivo de sources/sinks não puderem ser lidos
     */
    public List<FluxoTaint> analisar(Path apk) throws IOException {
        exigirArquivo(apk, "APK");
        exigirArquivo(sourcesSinks, "arquivo de sources/sinks");
        if (!Files.isDirectory(plataformas)) {
            throw new IOException("Pasta android-platforms não encontrada: " + plataformas);
        }

        SetupApplication flowdroid = new SetupApplication(configurar(apk));
        flowdroid.setSootConfig(new ConfigSootComDepuracao());
        // Taint wrapper: um "resumo" de bibliotecas que o FlowDroid não analisa por dentro (java.*,
        // android.*). Sem ele, o dado sensível se perde em sb.append(id), lista.add(id),
        // id.substring(...) etc., e o vazamento some. A lista padrão (EasyTaintWrapperSource.txt,
        // dentro do jar do FlowDroid) diz, por exemplo, "o retorno de StringBuilder.toString() fica
        // contaminado se o StringBuilder estiver". Em Python seria uma tabela
        // {função: "contamina o retorno"} consultada em vez de entrar na função.
        flowdroid.setTaintWrapper(EasyTaintWrapper.getDefault());
        List<FluxoTaint> fluxos = new ArrayList<>();
        // O FlowDroid avisa que terminou chamando este "handler" (um callback, como uma função
        // passada como argumento em Python). Ele recebe o ICFG, o grafo de fluxo de controle
        // interprocedural, que sabe dizer em qual método cada comando está.
        flowdroid.addResultsAvailableHandler((icfg, resultados) -> fluxos.addAll(converter(icfg, resultados)));

        LOG.info("Rodando FlowDroid em {}", apk);
        flowdroid.runInfoflow();
        LOG.info("FlowDroid terminou: {} fluxo(s)", fluxos.size());
        return fluxos;
    }

    /** Monta a configuração do FlowDroid para um APK. */
    private InfoflowAndroidConfiguration configurar(Path apk) {
        InfoflowAndroidConfiguration config = new InfoflowAndroidConfiguration();
        config.getAnalysisFileConfig().setTargetAPKFile(apk.toFile());
        config.getAnalysisFileConfig().setAndroidPlatformDir(plataformas.toFile());
        config.getAnalysisFileConfig().setSourceSinkFile(sourcesSinks.toFile());
        // Precise: o FlowDroid reconstrói o caminho completo de cada fluxo (comando a comando).
        // Sem isso só teríamos o source e o sink, e não haveria de onde tirar as condições.
        config.getPathConfiguration().setPathReconstructionMode(PathReconstructionMode.Precise);
        // Por padrão o FlowDroid propaga constantes e apaga código que julga morto antes da análise.
        // Desligamos: queremos ver todos os "if" no Jimple e deixar o Z3 decidir o que é impossível.
        config.setCodeEliminationMode(CodeEliminationMode.NoCodeElimination);
        // Por padrão o FlowDroid junta resultados com o mesmo source e sink, guardando só um caminho.
        // Queremos todos: se um caminho é impossível e outro possível, o fluxo é real (F1.7).
        config.setPathAgnosticResults(false);
        return config;
    }

    /**
     * Opções do Soot: as padrão do FlowDroid para Android (herdadas) mais duas informações de
     * depuração que o Soot descarta por padrão ao ler o bytecode dex:
     * <ul>
     *   <li>números de linha do código-fonte, para conferir com o {@code gabarito.json};</li>
     *   <li>nomes originais das variáveis locais ({@code nivel} em vez de {@code $i0}), para o
     *       Jimple e o modelo do Z3 ficarem legíveis. Só funciona em APKs com informação de
     *       depuração; nos outros os nomes continuam {@code $i0}, {@code $r1}...</li>
     * </ul>
     */
    private static final class ConfigSootComDepuracao extends SootConfigForAndroid {
        @Override
        public void setSootOptions(Options opcoes, InfoflowConfiguration config) {
            super.setSootOptions(opcoes, config);
            opcoes.set_keep_line_number(true);
            // "jb" é a fase do Soot que constrói o corpo Jimple de cada método.
            PhaseOptions.v().setPhaseOption("jb", "use-original-names:true");
        }
    }

    /**
     * Converte os resultados do FlowDroid nos nossos records, juntando num fluxo só os caminhos
     * com o mesmo source e o mesmo sink. {@code getResults()} é um "MultiMap": cada sink aponta
     * para um ou mais sources (em Python, algo como {@code dict[Sink, set[Source]]}).
     */
    private static List<FluxoTaint> converter(IInfoflowCFG icfg, InfoflowResults resultados) {
        // chave (comando source, comando sink) → caminhos distintos; LinkedHashMap mantém a ordem
        Map<List<Stmt>, Set<List<PontoNoCodigo>>> caminhosPorPar = new LinkedHashMap<>();
        Map<List<Stmt>, PontoNoCodigo[]> pontosPorPar = new LinkedHashMap<>();
        if (resultados == null || resultados.isEmpty()) {
            return List.of();
        }
        for (ResultSinkInfo sink : resultados.getResults().keySet()) {
            for (ResultSourceInfo source : resultados.getResults().get(sink)) {
                List<Stmt> par = List.of(source.getStmt(), sink.getStmt());
                pontosPorPar.putIfAbsent(par, new PontoNoCodigo[] {ponto(icfg, source.getStmt()), ponto(icfg, sink.getStmt())});
                caminhosPorPar.computeIfAbsent(par, p -> new LinkedHashSet<>()).add(caminho(icfg, source));
            }
        }
        List<FluxoTaint> fluxos = new ArrayList<>();
        caminhosPorPar.forEach((par, caminhos) -> {
            PontoNoCodigo[] pontos = pontosPorPar.get(par);
            fluxos.add(new FluxoTaint(0, pontos[0], pontos[1], new ArrayList<>(caminhos)));
        });
        return numerar(fluxos);
    }

    /** Lê o caminho reconstruído; avisa (não esconde) quando ele não existe. */
    private static List<PontoNoCodigo> caminho(IInfoflowCFG icfg, ResultSourceInfo source) {
        Stmt[] stmts = source.getPath();
        if (stmts == null) {
            LOG.warn("FlowDroid não reconstruiu o caminho do source {}", source.getStmt());
            return List.of();
        }
        List<PontoNoCodigo> caminho = new ArrayList<>();
        for (Stmt stmt : stmts) {
            caminho.add(ponto(icfg, stmt));
        }
        return caminho;
    }

    private static PontoNoCodigo ponto(IInfoflowCFG icfg, Stmt stmt) {
        // getMethodOf: "em qual método este comando está?"
        SootMethod metodo = icfg.getMethodOf(stmt);
        return new PontoNoCodigo(metodo, stmt);
    }

    /** Ordena os fluxos (a ordem do FlowDroid varia entre execuções) e atribui ids 1, 2, ... */
    private static List<FluxoTaint> numerar(List<FluxoTaint> fluxos) {
        Comparator<FluxoTaint> ordem = Comparator
                .comparing((FluxoTaint f) -> f.sink().assinaturaMetodo())
                .thenComparingInt(f -> f.sink().linha())
                .thenComparing(f -> f.sink().jimple())
                .thenComparingInt(f -> f.source().linha())
                .thenComparing(f -> f.source().jimple());
        List<FluxoTaint> ordenados = fluxos.stream().sorted(ordem).toList();
        List<FluxoTaint> numerados = new ArrayList<>();
        for (int i = 0; i < ordenados.size(); i++) {
            FluxoTaint f = ordenados.get(i);
            numerados.add(new FluxoTaint(i + 1, f.source(), f.sink(), f.caminhos()));
        }
        return numerados;
    }

    private static void exigirArquivo(Path arquivo, String descricao) throws IOException {
        if (!Files.isRegularFile(arquivo)) {
            throw new IOException(descricao + " não encontrado: " + arquivo);
        }
    }
}
