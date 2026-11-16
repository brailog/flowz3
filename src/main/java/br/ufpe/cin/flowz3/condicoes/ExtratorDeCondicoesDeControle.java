package br.ufpe.cin.flowz3.condicoes;

import br.ufpe.cin.flowz3.flowdroid.FluxoTaint;
import br.ufpe.cin.flowz3.flowdroid.PontoNoCodigo;
import soot.Body;
import soot.SootMethod;
import soot.Unit;
import soot.jimple.IfStmt;
import soot.jimple.SwitchStmt;
import soot.toolkits.graph.DirectedGraph;
import soot.toolkits.graph.ExceptionalUnitGraph;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/**
 * Transforma o caminho de um fluxo do FlowDroid na lista de condições de controle (F1.2).
 *
 * <p>Versão <b>intraprocedural</b>: considera só os comandos do caminho que estão no método do
 * sink. Os outros viram aviso e entram na F1.7. Para cada um desses comandos pergunta à
 * {@link DependenciaDeControle} quais {@code if} o guardam, e junta tudo sem repetição, na ordem
 * do código.
 *
 * <p>Deve ser usado logo depois do FlowDroid, enquanto o estado global do Soot (os corpos dos
 * métodos) ainda é o da mesma análise.
 */
public final class ExtratorDeCondicoesDeControle {

    private final Function<Body, DirectedGraph<Unit>> criarGrafo;
    /** Um cálculo de dominadores por método, reaproveitado entre fluxos do mesmo método. */
    private final Map<SootMethod, DependenciaDeControle> porMetodo = new HashMap<>();

    /** Usa o {@code ExceptionalUnitGraph} do Soot, que inclui os desvios para blocos {@code catch}. */
    public ExtratorDeCondicoesDeControle() {
        this(ExceptionalUnitGraph::new);
    }

    /**
     * @param criarGrafo como montar o grafo de controle de um corpo (os testes usam um grafo mais
     *                   simples, que não precisa do modelo de exceções do Soot)
     */
    public ExtratorDeCondicoesDeControle(Function<Body, DirectedGraph<Unit>> criarGrafo) {
        this.criarGrafo = criarGrafo;
    }

    /**
     * Extrai as condições de controle de um fluxo.
     *
     * @param fluxo fluxo do FlowDroid, com os objetos do Soot
     * @return condições (podem ser vazias) e avisos sobre o que não foi considerado
     */
    public CondicoesDoFluxo extrair(FluxoTaint fluxo) {
        List<String> avisos = new ArrayList<>();
        SootMethod metodo = fluxo.sink().metodo();
        if (metodo == null || !metodo.isConcrete()) {
            avisos.add("método do sink desconhecido ou sem corpo: nenhuma condição extraída");
            return new CondicoesDoFluxo(fluxo, List.of(), avisos);
        }
        DependenciaDeControle dependencia = porMetodo.computeIfAbsent(metodo, m -> {
            Body corpo = m.retrieveActiveBody(); // o Jimple do método
            return new DependenciaDeControle(corpo, criarGrafo.apply(corpo));
        });

        // LinkedHashSet: conjunto que lembra a ordem de inserção (como dict.fromkeys em Python).
        Set<CondicaoDeControle> condicoes = new LinkedHashSet<>();
        Set<SwitchStmt> switches = new LinkedHashSet<>();
        Set<IfStmt> parciais = new LinkedHashSet<>();
        int foraDoMetodo = 0;
        for (PontoNoCodigo ponto : comandosDoCaminho(fluxo, avisos)) {
            if (ponto.metodo() != metodo) {
                foraDoMetodo++;
                continue;
            }
            condicoes.addAll(dependencia.condicoesPara(ponto.stmt()));
            switches.addAll(dependencia.switchesQueDominam(ponto.stmt()));
            parciais.addAll(dependencia.condicoesParciaisPara(ponto.stmt()));
        }
        registrarAvisos(avisos, foraDoMetodo, switches);
        for (IfStmt p : parciais) {
            avisos.add("condição composta (ex.: ||) não modelada na linha "
                    + p.getJavaSourceStartLineNumber() + ": " + p.getCondition());
        }
        return new CondicoesDoFluxo(fluxo, ordenar(condicoes, dependencia), avisos);
    }

    /** O caminho do FlowDroid ou, se ele não veio, ao menos o source e o sink. */
    private static List<PontoNoCodigo> comandosDoCaminho(FluxoTaint fluxo, List<String> avisos) {
        if (fluxo.temCaminho()) {
            return fluxo.caminho();
        }
        avisos.add("FlowDroid não reconstruiu o caminho: usando só o source e o sink");
        return List.of(fluxo.source(), fluxo.sink());
    }

    private static void registrarAvisos(List<String> avisos, int foraDoMetodo, Set<SwitchStmt> switches) {
        if (foraDoMetodo > 0) {
            avisos.add(foraDoMetodo + " comando(s) do caminho fora do método do sink foram ignorados "
                    + "(análise interprocedural entra na F1.7)");
        }
        for (SwitchStmt s : switches) {
            avisos.add("switch ignorado (ainda não traduzido): " + s);
        }
    }

    private static List<CondicaoDeControle> ordenar(Set<CondicaoDeControle> condicoes, DependenciaDeControle dep) {
        return condicoes.stream()
                .sorted(Comparator.comparingInt((CondicaoDeControle c) -> dep.posicao(c.ifStmt()))
                        .thenComparing(CondicaoDeControle::ramo))
                .toList();
    }
}
