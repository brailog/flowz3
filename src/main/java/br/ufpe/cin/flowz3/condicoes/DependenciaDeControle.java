package br.ufpe.cin.flowz3.condicoes;

import soot.Body;
import soot.Unit;
import soot.jimple.IfStmt;
import soot.jimple.SwitchStmt;
import soot.toolkits.graph.DirectedGraph;
import soot.toolkits.graph.DominatorsFinder;
import soot.toolkits.graph.MHGDominatorsFinder;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Descobre, dentro de <b>um</b> método, quais {@code if} precisam tomar qual ramo para que a
 * execução chegue a um comando (dependência de controle intraprocedural).
 *
 * <h2>Critério</h2>
 * O {@code if} X, com o ramo b, <b>guarda</b> o comando Y quando:
 * <ol>
 *   <li>X <b>domina</b> Y: todo caminho do início do método até Y passa por X; e</li>
 *   <li>Y <b>não é alcançável</b> a partir do sucessor do outro ramo (não b) de X.</li>
 * </ol>
 * Juntas, as duas regras dizem que para chegar a Y é obrigatório passar por X e sair pelo ramo b.
 *
 * <h2>Por que não a dependência de controle clássica (pós-dominadores)?</h2>
 * Quase toda chamada pode lançar uma exceção que sai do método. Essas saídas fazem com que
 * quase nenhum comando pós-domine outro, e as condições se perderiam. Exceções que saem do método
 * não importam aqui, porque não levam a Y.
 *
 * <h2>Soundiness</h2>
 * Em laços, sair pelo outro ramo pode voltar a X e chegar a Y. Nesse caso a condição <b>não</b> é
 * incluída. Faltar uma condição só deixa o resultado mais permissivo (mais SAT), nunca descarta um
 * alarme real. Laços são refinados na F1.7. {@code switch} também não gera condição por enquanto.
 *
 * <p>Para quem vem de Python: um {@link DirectedGraph} do Soot é como um
 * {@code dict[Unit, list[Unit]]} de sucessores, com métodos {@code getSuccsOf}/{@code getPredsOf}.
 */
public final class DependenciaDeControle {

    private final Body corpo;
    private final DirectedGraph<Unit> grafo;
    /** Calcula dominadores no grafo (algoritmo iterativo clássico, já pronto no Soot). */
    private final DominatorsFinder<Unit> dominadores;
    /** Posição de cada comando no corpo do método, para ordenar as condições como no código. */
    private final Map<Unit, Integer> posicoes = new HashMap<>();
    /** Cache: comando → conjunto de comandos alcançáveis a partir dele. */
    private final Map<Unit, Set<Unit>> alcancaveis = new HashMap<>();

    /**
     * @param corpo corpo (Jimple) do método
     * @param grafo grafo de fluxo de controle desse corpo. Na ferramenta usamos
     *              {@code ExceptionalUnitGraph}, que inclui os desvios para blocos {@code catch}.
     */
    public DependenciaDeControle(Body corpo, DirectedGraph<Unit> grafo) {
        this.corpo = corpo;
        this.grafo = grafo;
        this.dominadores = new MHGDominatorsFinder<>(grafo);
        int i = 0;
        for (Unit u : corpo.getUnits()) {
            posicoes.put(u, i++);
        }
    }

    /**
     * Lista os {@code if} (com o ramo) que guardam o comando {@code alvo}, na ordem do código.
     *
     * @param alvo um comando deste método
     * @return condições necessárias para a execução chegar a {@code alvo}; vazia se nenhuma
     * @throws IllegalArgumentException se {@code alvo} não pertence a este método
     */
    public List<CondicaoDeControle> condicoesPara(Unit alvo) {
        exigirDoMetodo(alvo);
        List<CondicaoDeControle> condicoes = new ArrayList<>();
        for (Unit u : corpo.getUnits()) {
            if (u instanceof IfStmt desvio && u != alvo && dominadores.isDominatedBy(alvo, u)) {
                adicionarSeGuarda(desvio, alvo, condicoes);
            }
        }
        return condicoes;
    }

    /** Aplica a regra 2 do critério a um {@code if} que já domina o alvo. */
    private void adicionarSeGuarda(IfStmt desvio, Unit alvo, List<CondicaoDeControle> condicoes) {
        Unit seVerdadeiro = desvio.getTarget();                 // ramo true: pula para o rótulo
        Unit seFalso = corpo.getUnits().getSuccOf(desvio);      // ramo false: segue para o próximo
        if (seVerdadeiro == seFalso) {
            return; // "if c goto <próximo comando>": os dois ramos dão no mesmo lugar
        }
        boolean alcancaPeloVerdadeiro = alcancaveisAPartirDe(seVerdadeiro).contains(alvo);
        boolean alcancaPeloFalso = seFalso != null && alcancaveisAPartirDe(seFalso).contains(alvo);
        if (alcancaPeloVerdadeiro && !alcancaPeloFalso) {
            condicoes.add(new CondicaoDeControle(corpo.getMethod(), desvio, true));
        } else if (alcancaPeloFalso && !alcancaPeloVerdadeiro) {
            condicoes.add(new CondicaoDeControle(corpo.getMethod(), desvio, false));
        }
        // Alcançável pelos dois ramos: o if não decide nada sobre o alvo.
        // Por nenhum dos dois: o alvo é código morto; sem condição (o FlowDroid não chegaria lá).
    }

    /**
     * Lista os {@code switch} que dominam o alvo. Eles podem restringir o caminho, mas ainda não
     * são traduzidos. Ignorá-los é seguro (o resultado fica mais permissivo), e a lista serve
     * para registrar isso como aviso.
     */
    public List<SwitchStmt> switchesQueDominam(Unit alvo) {
        exigirDoMetodo(alvo);
        List<SwitchStmt> switches = new ArrayList<>();
        for (Unit u : corpo.getUnits()) {
            if (u instanceof SwitchStmt s && dominadores.isDominatedBy(alvo, u)) {
                switches.add(s);
            }
        }
        return switches;
    }

    /** Posição do comando no corpo do método (0, 1, 2, ...), para ordenar. */
    public int posicao(Unit u) {
        exigirDoMetodo(u);
        return posicoes.get(u);
    }

    /** Busca em largura a partir de {@code inicio}, incluindo o próprio {@code inicio}. */
    private Set<Unit> alcancaveisAPartirDe(Unit inicio) {
        // computeIfAbsent: como dict.setdefault em Python, mas só calcula se faltar.
        return alcancaveis.computeIfAbsent(inicio, u -> {
            Set<Unit> vistos = new HashSet<>();
            Deque<Unit> fila = new ArrayDeque<>();
            fila.add(u);
            while (!fila.isEmpty()) {
                Unit atual = fila.poll();
                if (vistos.add(atual)) {
                    fila.addAll(grafo.getSuccsOf(atual));
                }
            }
            return vistos;
        });
    }

    private void exigirDoMetodo(Unit u) {
        if (!posicoes.containsKey(u)) {
            throw new IllegalArgumentException("comando não pertence ao método "
                    + corpo.getMethod().getName() + ": " + u);
        }
    }
}
