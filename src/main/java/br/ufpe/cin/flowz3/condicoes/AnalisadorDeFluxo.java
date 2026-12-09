package br.ufpe.cin.flowz3.condicoes;

import br.ufpe.cin.flowz3.flowdroid.FluxoTaint;
import br.ufpe.cin.flowz3.flowdroid.PontoNoCodigo;
import br.ufpe.cin.flowz3.z3.AvaliadorDeCaminho;
import br.ufpe.cin.flowz3.z3.ResultadoDoFluxo;
import br.ufpe.cin.flowz3.z3.Veredito;
import br.ufpe.cin.flowz3.z3.VerificadorZ3;
import soot.Body;
import soot.SootMethod;
import soot.SootMethodRef;
import soot.Unit;
import soot.jimple.Stmt;
import soot.toolkits.graph.ExceptionalUnitGraph;
import soot.toolkits.graph.UnitGraph;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.regex.Pattern;

/**
 * Decide o veredito de um fluxo considerando <b>todos</b> os caminhos de execução (F1.7).
 *
 * <p>Passos, para cada caminho de dados que o FlowDroid encontrou:
 * <ol>
 *   <li><b>Quadros:</b> divide o caminho por método. Se o último comando de um quadro chama o
 *       método do quadro seguinte (ex.: {@code enviar(x, id)} e o sink está em {@code enviar}),
 *       os argumentos da chamada viram os parâmetros do método chamado (interprocedural).</li>
 *   <li><b>Caminhos de execução:</b> em cada quadro, o {@link EnumeradorDeCaminhos} lista os
 *       caminhos do grafo de controle que passam pelos comandos do quadro, com laços desenrolados
 *       até {@code k} vezes.</li>
 *   <li><b>Execução simbólica:</b> cada combinação (um caminho por quadro) é executada pelo
 *       {@link ExecutorDeCaminho}, gerando as condições; o {@link AvaliadorDeCaminho} pergunta ao Z3.</li>
 * </ol>
 *
 * <p>Regra do veredito do fluxo:
 * <ul>
 *   <li><b>SAT</b> se alguma combinação é SAT (exata): basta um caminho possível;</li>
 *   <li><b>UNSAT</b> só se <b>todas</b> as combinações forem UNSAT <b>e</b> nada tiver sido cortado
 *       (limite k de laços ou de quantidade de caminhos);</li>
 *   <li><b>UNKNOWN</b> nos outros casos.</li>
 * </ul>
 */
public final class AnalisadorDeFluxo {

    /** Máximo de caminhos por método e de combinações por fluxo (proteção contra explosão). */
    static final int MAXIMO_DE_CAMINHOS = 1000;

    private final VerificadorZ3 z3;
    private final AvaliadorDeCaminho avaliador;
    private final int k;
    private final Function<Body, UnitGraph> criarGrafo;
    private final Map<SootMethod, UnitGraph> grafos = new HashMap<>();

    /** Um pedaço do caminho de dados dentro de um método. */
    private record Quadro(SootMethod metodo, List<Unit> alvos, boolean chamadoPeloAnterior) { }

    /**
     * Resultado da análise de um fluxo.
     *
     * @param resultado            veredito, modelo, motivo e tempo do Z3 (somado)
     * @param formula              fórmula da combinação que decidiu o veredito (a que deu SAT, a
     *                             primeira UNKNOWN, ou a primeira UNSAT); {@code null} se não houve nenhuma
     * @param caminhoDeDados       o caminho do FlowDroid dessa combinação
     * @param caminhosAnalisados   quantas combinações de caminhos foram executadas
     * @param completo             {@code false} se algum caminho foi cortado (por k ou pelo máximo)
     */
    public record ResultadoDaAnalise(ResultadoDoFluxo resultado, FormulaDoCaminho formula,
                                     List<PontoNoCodigo> caminhoDeDados, int caminhosAnalisados, boolean completo) { }

    /** Usa o {@link ExceptionalUnitGraph} (inclui os desvios para blocos {@code catch}). */
    public AnalisadorDeFluxo(VerificadorZ3 z3, int k) {
        this(z3, k, ExceptionalUnitGraph::new);
    }

    /** @param criarGrafo como montar o grafo de controle (os testes usam um grafo mais simples) */
    public AnalisadorDeFluxo(VerificadorZ3 z3, int k, Function<Body, UnitGraph> criarGrafo) {
        this.z3 = z3;
        this.avaliador = new AvaliadorDeCaminho(z3);
        this.k = k;
        this.criarGrafo = criarGrafo;
    }

    /** Analisa todos os caminhos de um fluxo e decide o veredito. */
    public ResultadoDaAnalise analisar(FluxoTaint fluxo) {
        Agregador agregador = new Agregador();
        for (List<PontoNoCodigo> caminho : fluxo.caminhos()) {
            if (caminho.isEmpty()) {
                agregador.incompleto("o FlowDroid não reconstruiu um dos caminhos");
                continue;
            }
            analisarCaminhoDeDados(caminho, agregador);
            if (agregador.achouSat()) {
                break; // basta um caminho possível
            }
        }
        return agregador.resultado();
    }

    /** Todas as combinações de caminhos de execução de um caminho de dados. */
    private void analisarCaminhoDeDados(List<PontoNoCodigo> caminho, Agregador agregador) {
        List<Quadro> quadros = dividirEmQuadros(caminho);
        List<List<List<Unit>>> opcoes = new ArrayList<>();
        for (Quadro q : quadros) {
            EnumeradorDeCaminhos.Caminhos c = new EnumeradorDeCaminhos(grafo(q.metodo()), k, MAXIMO_DE_CAMINHOS)
                    .enumerar(q.alvos());
            if (!c.completo()) {
                agregador.incompleto("caminhos de " + q.metodo().getName() + " cortados (laços limitados a k = " + k
                        + " voltas ou mais de " + MAXIMO_DE_CAMINHOS + " caminhos)");
            }
            opcoes.add(c.caminhos());
        }
        int[] escolha = new int[quadros.size()];
        for (int combinacoes = 0; combinacoes < MAXIMO_DE_CAMINHOS; combinacoes++) {
            if (opcoes.stream().anyMatch(List::isEmpty)) {
                return; // algum quadro sem caminho possível (dentro do limite k)
            }
            agregador.registrar(executar(quadros, opcoes, escolha), caminho);
            if (agregador.achouSat() || !proxima(escolha, opcoes)) {
                return;
            }
        }
        agregador.incompleto("mais de " + MAXIMO_DE_CAMINHOS + " combinações de caminhos");
    }

    /** Executa uma combinação (um caminho por quadro) e pergunta ao Z3. */
    private ResultadoDaCombinacao executar(List<Quadro> quadros, List<List<List<Unit>>> opcoes, int[] escolha) {
        TabelaDeVariaveis tabela = new TabelaDeVariaveis(z3.contexto());
        ExecutorDeCaminho executor = new ExecutorDeCaminho(z3.contexto(), tabela, new ResumidorDeMetodos(k, this::grafo));
        List<CondicaoTraduzida> condicoes = new ArrayList<>();
        List<String> lacunas = new ArrayList<>();
        List<Valor> argumentos = null;
        for (int i = 0; i < quadros.size(); i++) {
            Quadro q = quadros.get(i);
            if (i > 0 && !q.chamadoPeloAnterior()) {
                lacunas.add("ligação entre " + quadros.get(i - 1).metodo().getName() + " e " + q.metodo().getName()
                        + " não modelada (ex.: valor de retorno); parâmetros tratados como livres");
            }
            ExecutorDeCaminho.Resultado r = executor.executar(q.metodo(), grafo(q.metodo()),
                    opcoes.get(i).get(escolha[i]), q.chamadoPeloAnterior() ? argumentos : null);
            condicoes.addAll(r.condicoes());
            lacunas.addAll(r.lacunas());
            argumentos = r.argumentos();
        }
        Map<String, String> usadas = variaveisUsadas(tabela.origens(), condicoes);
        FormulaDoCaminho formula = new FormulaDoCaminho(condicoes, tabela.restricoes(usadas.keySet()), usadas, lacunas);
        return new ResultadoDaCombinacao(formula, avaliador.avaliar(formula));
    }

    /** Avança a escolha como um odômetro (todas as combinações); {@code false} quando acabam. */
    private static boolean proxima(int[] escolha, List<List<List<Unit>>> opcoes) {
        for (int i = escolha.length - 1; i >= 0; i--) {
            if (++escolha[i] < opcoes.get(i).size()) {
                return true;
            }
            escolha[i] = 0;
        }
        return false;
    }

    /**
     * Divide o caminho de dados em quadros: trechos seguidos no mesmo método. O quadro seguinte é
     * "chamado pelo anterior" se o último comando do anterior chama o método dele.
     */
    private static List<Quadro> dividirEmQuadros(List<PontoNoCodigo> caminho) {
        List<Quadro> quadros = new ArrayList<>();
        List<Unit> alvos = new ArrayList<>();
        SootMethod atual = null;
        boolean chamado = false;
        for (PontoNoCodigo p : caminho) {
            if (atual != null && p.metodo() != atual) {
                quadros.add(new Quadro(atual, alvos, chamado));
                chamado = chama((Stmt) alvos.get(alvos.size() - 1), p.metodo());
                alvos = new ArrayList<>();
            }
            atual = p.metodo();
            alvos.add(p.stmt());
        }
        quadros.add(new Quadro(atual, alvos, chamado));
        return quadros;
    }

    /** O comando chama {@code metodo}? (mesmo nome e mesmos tipos de parâmetro) */
    private static boolean chama(Stmt s, SootMethod metodo) {
        if (!s.containsInvokeExpr()) {
            return false;
        }
        SootMethodRef ref = s.getInvokeExpr().getMethodRef();
        return ref.getName().equals(metodo.getName()) && ref.getParameterTypes().equals(metodo.getParameterTypes());
    }

    private UnitGraph grafo(SootMethod metodo) {
        return grafos.computeIfAbsent(metodo, m -> criarGrafo.apply(m.retrieveActiveBody()));
    }

    /** Só as variáveis que aparecem nas condições (o resto é ruído no relatório). */
    private static Map<String, String> variaveisUsadas(Map<String, String> origens, List<CondicaoTraduzida> condicoes) {
        StringBuilder smt = new StringBuilder();
        condicoes.forEach(c -> smt.append(' ').append(c.smt()).append(' '));
        Map<String, String> usadas = new LinkedHashMap<>();
        origens.forEach((nome, origem) -> {
            if (Pattern.compile("[\\s(|]" + Pattern.quote(nome) + "[\\s)|]").matcher(smt).find()) {
                usadas.put(nome, origem);
            }
        });
        return usadas;
    }

    /** Fórmula de uma combinação e o veredito do Z3 para ela. */
    private record ResultadoDaCombinacao(FormulaDoCaminho formula, ResultadoDoFluxo resultado) { }

    /** Junta os resultados das combinações no veredito do fluxo. */
    private static final class Agregador {
        private ResultadoDaCombinacao sat;
        private ResultadoDaCombinacao unknown;
        private ResultadoDaCombinacao unsat;
        private List<PontoNoCodigo> caminhoDecisivo;
        private List<PontoNoCodigo> primeiroCaminho;
        private int analisados;
        private long tempoZ3;
        private final List<String> cortes = new ArrayList<>();

        void registrar(ResultadoDaCombinacao r, List<PontoNoCodigo> caminho) {
            analisados++;
            tempoZ3 += r.resultado().tempoZ3Ms();
            if (primeiroCaminho == null) {
                primeiroCaminho = caminho;
            }
            Veredito v = r.resultado().veredito();
            if (v == Veredito.SAT && sat == null) {
                sat = r;
                caminhoDecisivo = caminho;
            } else if (v == Veredito.UNKNOWN && unknown == null) {
                unknown = r;
                caminhoDecisivo = sat == null ? caminho : caminhoDecisivo;
            } else if (v == Veredito.UNSAT && unsat == null) {
                unsat = r;
            }
        }

        void incompleto(String motivo) {
            if (!cortes.contains(motivo)) {
                cortes.add(motivo);
            }
        }

        boolean achouSat() {
            return sat != null;
        }

        ResultadoDaAnalise resultado() {
            boolean completo = cortes.isEmpty();
            if (sat != null) {
                return pronto(sat.resultado(), sat.formula(), caminhoDecisivo, completo);
            }
            if (unknown != null) {
                return pronto(unknown.resultado(), unknown.formula(), caminhoDecisivo, completo);
            }
            if (unsat != null && completo) {
                return pronto(unsat.resultado(), unsat.formula(), primeiroCaminho, true);
            }
            String motivo = (unsat != null ? "todos os " + analisados + " caminhos analisados são impossíveis, mas "
                    : "nenhum caminho de execução encontrado, e ") + String.join("; ", cortes);
            if (cortes.isEmpty()) {
                motivo = "nenhum caminho de execução encontrado até o sink";
            }
            ResultadoDoFluxo r = new ResultadoDoFluxo(Veredito.UNKNOWN, Map.of(), motivo, tempoZ3);
            return pronto(r, unsat != null ? unsat.formula() : null, primeiroCaminho, completo);
        }

        private ResultadoDaAnalise pronto(ResultadoDoFluxo r, FormulaDoCaminho f, List<PontoNoCodigo> caminho,
                                          boolean completo) {
            ResultadoDoFluxo comTempoTotal = new ResultadoDoFluxo(r.veredito(), r.modelo(), r.motivo(), tempoZ3,
                    r.conflito());
            return new ResultadoDaAnalise(comTempoTotal, f, caminho, analisados, completo);
        }
    }
}
