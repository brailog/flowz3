package br.ufpe.cin.flowz3.z3;

import java.util.List;
import java.util.Map;

/**
 * Resultado de uma consulta ao Z3.
 *
 * <p>{@code record} é uma classe de dados imutável, parecida com um
 * {@code @dataclass(frozen=True)} do Python: o Java gera construtor, getters
 * ({@code veredito()}, {@code modelo()}, {@code motivo()}), {@code equals} e {@code toString}.
 *
 * @param veredito SAT, UNSAT ou UNKNOWN
 * @param modelo   para SAT, nome da variável → valor (ex.: {@code {"x": "11"}}); vazio nos outros casos
 * @param motivo   explicação legível quando o veredito é UNKNOWN (ex.: "timeout"); vazio nos outros casos
 * @param nucleo   para UNSAT, as posições (0, 1, ...) das condições rastreadas que se contradizem
 *                 (o "unsat core" do Z3); vazio nos outros casos
 */
public record ResultadoZ3(Veredito veredito, Map<String, String> modelo, String motivo, List<Integer> nucleo) {

    /** Garante coleções imutáveis e motivo nunca nulo. */
    public ResultadoZ3 {
        modelo = Map.copyOf(modelo);
        motivo = motivo == null ? "" : motivo;
        nucleo = List.copyOf(nucleo);
    }

    /** Resultado sem núcleo (SAT, UNKNOWN, ou UNSAT de uma consulta sem condições rastreadas). */
    public ResultadoZ3(Veredito veredito, Map<String, String> modelo, String motivo) {
        this(veredito, modelo, motivo, List.of());
    }
}
