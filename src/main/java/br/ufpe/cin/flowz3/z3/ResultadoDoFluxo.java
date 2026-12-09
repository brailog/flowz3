package br.ufpe.cin.flowz3.z3;

import java.util.List;
import java.util.Map;

/**
 * Veredito final de um fluxo, já considerando as limitações do extrator.
 *
 * @param veredito SAT (caminho possível, com modelo confiável), UNSAT (impossível) ou UNKNOWN
 * @param modelo   para SAT, valores das variáveis que percorrem o caminho (ex.: {@code {"nivel": "11"}});
 *                 vazio nos outros casos. É o contrato com a etapa 2 (ARTEMIS)
 * @param motivo   explicação quando o veredito é UNKNOWN ou quando houve aproximações; vazio se nada a dizer
 * @param tempoZ3Ms tempo gasto na consulta ao Z3, em milissegundos
 * @param conflito  para UNSAT, as posições das condições que se contradizem (ex.: {@code [0, 1]} para
 *                  {@code nivel > 10} e {@code nivel < 5}); vazio nos outros casos
 */
public record ResultadoDoFluxo(Veredito veredito, Map<String, String> modelo, String motivo, long tempoZ3Ms,
                               List<Integer> conflito) {

    /** Garante coleções imutáveis e motivo nunca nulo. */
    public ResultadoDoFluxo {
        modelo = Map.copyOf(modelo);
        motivo = motivo == null ? "" : motivo;
        conflito = List.copyOf(conflito);
    }

    /** Resultado sem conflito (SAT, UNKNOWN). */
    public ResultadoDoFluxo(Veredito veredito, Map<String, String> modelo, String motivo, long tempoZ3Ms) {
        this(veredito, modelo, motivo, tempoZ3Ms, List.of());
    }
}
