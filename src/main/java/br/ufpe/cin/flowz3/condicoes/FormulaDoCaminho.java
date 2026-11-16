package br.ufpe.cin.flowz3.condicoes;

import com.microsoft.z3.BoolExpr;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Tudo o que vai para o Z3 sobre um fluxo.
 *
 * @param condicoes        condições do caminho traduzidas, na ordem do código
 * @param restricoesDeTipo faixas dos tipos Java das variáveis (ex.: um {@code int} fica entre
 *                         -2147483648 e 2147483647); são fatos verdadeiros, deixam o modelo realista
 * @param variaveis        nome de cada variável do Z3 → de onde ela vem no programa
 *                         (ex.: {@code "nivel" → "Integer.parseInt(texto do campo campoNivel)"})
 * @param lacunas          motivos pelos quais podem faltar condições (ex.: {@code ||} não modelado,
 *                         comandos em outro método). Não afetam um UNSAT, mas impedem um SAT confiável
 */
public record FormulaDoCaminho(List<CondicaoTraduzida> condicoes, List<BoolExpr> restricoesDeTipo,
                               Map<String, String> variaveis, List<String> lacunas) {

    /** Garante coleções imutáveis. */
    public FormulaDoCaminho {
        condicoes = List.copyOf(condicoes);
        restricoesDeTipo = List.copyOf(restricoesDeTipo);
        variaveis = Map.copyOf(variaveis);
        lacunas = List.copyOf(lacunas);
    }

    /** Todas as fórmulas que precisam valer juntas (condições + restrições de tipo). */
    public List<BoolExpr> paraOZ3() {
        List<BoolExpr> todas = new ArrayList<>();
        condicoes.forEach(c -> todas.add(c.formula()));
        todas.addAll(restricoesDeTipo);
        return todas;
    }

    /** As condições que o extrator não soube traduzir. */
    public List<CondicaoTraduzida> naoTraduzidas() {
        return condicoes.stream().filter(c -> c.situacao() == Situacao.NAO_TRADUZIDA).toList();
    }
}
