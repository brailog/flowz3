package br.ufpe.cin.flowz3.relatorio;

import java.util.List;
import java.util.Map;

/**
 * Um fluxo no {@code analise.json}. Os campos {@code veredito} e {@code modelo} são o contrato
 * com a etapa 2 (ARTEMIS).
 *
 * @param id                      número do fluxo (1, 2, ...)
 * @param source                  onde o dado sensível é lido
 * @param sink                    onde o dado vaza
 * @param caminho                 comandos Jimple por onde o dado passou (o caminho do FlowDroid que
 *                                decidiu o veredito)
 * @param condicoes               condições que o caminho exige, já traduzidas
 * @param condicoesNaoTraduzidas  as condições que viraram variável livre (nunca {@code false})
 * @param lacunas                 motivos pelos quais podem faltar condições
 * @param variaveis               variável do Z3 → de onde ela vem no programa
 * @param veredito                SAT, UNSAT ou UNKNOWN
 * @param modelo                  para SAT, valores de entrada que percorrem o caminho
 * @param condicoesEmConflito     para UNSAT, posições (0, 1, ...) em {@code condicoes} das condições
 *                                que se contradizem (o "unsat core" do Z3); vazio nos outros casos.
 *                                Ex.: {@code [0, 1]} quando {@code nivel > 10} e {@code nivel < 5}
 * @param motivo                  explicação para UNKNOWN (vazio nos outros casos)
 * @param tempoMs                 tempos deste fluxo, ex.: {@code {"z3": 4}}
 * @param caminhosDeDados         quantos caminhos de dados (source → sink) o FlowDroid encontrou
 * @param caminhosAnalisados      quantas combinações de caminhos de execução foram verificadas no Z3
 * @param analiseCompleta         {@code false} se algum caminho foi cortado (laço com mais de k
 *                                voltas, ou caminhos demais); nesse caso não há UNSAT, só UNKNOWN
 */
public record FluxoRelatorio(int id, Ponto source, Ponto sink, List<String> caminho,
                             List<CondicaoRelatorio> condicoes, List<CondicaoRelatorio> condicoesNaoTraduzidas,
                             List<String> lacunas, Map<String, String> variaveis, String veredito,
                             Map<String, String> modelo, List<Integer> condicoesEmConflito, String motivo, Map<String, Long> tempoMs,
                             int caminhosDeDados, int caminhosAnalisados, boolean analiseCompleta) {

    /**
     * Um comando do programa.
     *
     * @param metodo assinatura do método no formato do Soot
     * @param stmt   o comando em Jimple
     * @param linha  linha do código-fonte (-1 se o APK não tiver essa informação)
     */
    public record Ponto(String metodo, String stmt, int linha) { }

    /**
     * Uma condição do caminho.
     *
     * @param jimple   o desvio em Jimple, sem o destino do goto (ex.: {@code if nivel <= 10})
     * @param ramo     qual lado o caminho tomou: {@code "true"}/{@code "false"} ({@code if}) ou
     *                 {@code "case N"}/{@code "default"} ({@code switch})
     * @param smt      a fórmula no formato SMT-LIB do Z3
     * @param situacao EXATA, APROXIMADA ou NAO_TRADUZIDA
     * @param linha    linha do código-fonte do {@code if}
     * @param motivo   explicação quando não é exata
     * @param metodo   assinatura Soot do método que contém o {@code if} (diz em qual classe/arquivo
     *                 está a {@code linha}, útil quando o caminho passa por vários métodos)
     */
    public record CondicaoRelatorio(String jimple, String ramo, String smt, String situacao, int linha,
                                    String motivo, String metodo) { }
}
