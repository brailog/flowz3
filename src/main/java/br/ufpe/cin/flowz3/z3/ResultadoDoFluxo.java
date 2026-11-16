package br.ufpe.cin.flowz3.z3;

import java.util.Map;

/**
 * Veredito final de um fluxo, já considerando as limitações do extrator.
 *
 * @param veredito SAT (caminho possível, com modelo confiável), UNSAT (impossível) ou UNKNOWN
 * @param modelo   para SAT, valores das variáveis que percorrem o caminho (ex.: {@code {"nivel": "11"}});
 *                 vazio nos outros casos. É o contrato com a etapa 2 (ARTEMIS)
 * @param motivo   explicação quando o veredito é UNKNOWN ou quando houve aproximações; vazio se nada a dizer
 * @param tempoZ3Ms tempo gasto na consulta ao Z3, em milissegundos
 */
public record ResultadoDoFluxo(Veredito veredito, Map<String, String> modelo, String motivo, long tempoZ3Ms) {

    /** Garante mapa imutável e motivo nunca nulo. */
    public ResultadoDoFluxo {
        modelo = Map.copyOf(modelo);
        motivo = motivo == null ? "" : motivo;
    }
}
