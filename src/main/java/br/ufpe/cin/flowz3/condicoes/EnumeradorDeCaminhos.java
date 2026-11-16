package br.ufpe.cin.flowz3.condicoes;

import soot.Unit;
import soot.toolkits.graph.UnitGraph;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Lista os caminhos de execução de um método que passam, em ordem, pelos comandos de interesse
 * (ex.: o source e depois o sink).
 *
 * <p>É uma busca em profundidade (DFS) no grafo de fluxo de controle, a partir do primeiro
 * comando do método. Para não andar para sempre em laços, cada comando pode aparecer no máximo
 * {@code k + 1} vezes num caminho, ou seja, cada laço dá no máximo {@code k} voltas. Quando um
 * caminho é cortado por esse limite (ou pelo limite de quantidade de caminhos), o resultado é
 * marcado como <b>incompleto</b>: aí a ferramenta não pode afirmar UNSAT, só UNKNOWN.
 *
 * <p>Para ganhar tempo, a busca só segue por comandos de onde ainda dá para chegar ao próximo
 * comando de interesse ("poda").
 */
final class EnumeradorDeCaminhos {

    /**
     * Resultado da enumeração.
     *
     * @param caminhos cada caminho é a lista de comandos, do início do método até o último alvo
     * @param completo {@code false} se algum caminho foi cortado pelo limite de voltas ou de quantidade
     */
    record Caminhos(List<List<Unit>> caminhos, boolean completo) { }

    private final UnitGraph grafo;
    private final int k;
    private final int maximo;
    /** Para cada alvo, os comandos de onde é possível chegar a ele (calculado uma vez). */
    private final Map<Unit, Set<Unit>> chegamA = new HashMap<>();

    private List<Unit> alvos;
    private List<List<Unit>> encontrados;
    private boolean cortado;

    /**
     * @param grafo  grafo de controle do método
     * @param k      voltas máximas em cada laço
     * @param maximo quantidade máxima de caminhos (proteção contra explosão de caminhos)
     */
    EnumeradorDeCaminhos(UnitGraph grafo, int k, int maximo) {
        this.grafo = grafo;
        this.k = k;
        this.maximo = maximo;
    }

    /** Caminhos do início do método que passam por todos os {@code alvos}, na ordem. */
    Caminhos enumerar(List<Unit> alvos) {
        this.alvos = alvos;
        this.encontrados = new ArrayList<>();
        this.cortado = false;
        Unit inicio = grafo.getBody().getUnits().getFirst();
        buscar(inicio, 0, new ArrayList<>(), new HashMap<>());
        return new Caminhos(encontrados, !cortado);
    }

    /**
     * Passo da DFS. Em Python seria uma função recursiva com {@code caminho.append(u)} na ida e
     * {@code caminho.pop()} na volta (backtracking).
     */
    private void buscar(Unit u, int indiceAlvo, List<Unit> caminho, Map<Unit, Integer> visitas) {
        if (encontrados.size() >= maximo) {
            cortado = true;
            return;
        }
        if (!podeChegar(u, alvos.get(indiceAlvo))) {
            return; // poda: daqui não dá para chegar ao próximo alvo
        }
        int vezes = visitas.getOrDefault(u, 0);
        if (vezes > k) {
            cortado = true; // laço deu mais de k voltas: caminho cortado
            return;
        }
        visitas.put(u, vezes + 1);
        caminho.add(u);
        int proximoAlvo = u == alvos.get(indiceAlvo) ? indiceAlvo + 1 : indiceAlvo;
        if (proximoAlvo == alvos.size()) {
            encontrados.add(List.copyOf(caminho)); // passou por todos os alvos
        } else {
            for (Unit sucessor : grafo.getSuccsOf(u)) {
                buscar(sucessor, proximoAlvo, caminho, visitas);
            }
        }
        caminho.remove(caminho.size() - 1);
        visitas.put(u, vezes);
    }

    /** Existe caminho no grafo de {@code u} até {@code alvo}? (busca para trás a partir do alvo) */
    private boolean podeChegar(Unit u, Unit alvo) {
        return chegamA.computeIfAbsent(alvo, a -> {
            Set<Unit> vistos = new HashSet<>();
            Deque<Unit> fila = new ArrayDeque<>();
            fila.add(a);
            while (!fila.isEmpty()) {
                Unit atual = fila.poll();
                if (vistos.add(atual)) {
                    fila.addAll(grafo.getPredsOf(atual));
                }
            }
            return vistos;
        }).contains(u);
    }
}
