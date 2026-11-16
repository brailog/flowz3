package br.ufpe.cin.flowz3.z3;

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
 */
public record ResultadoZ3(Veredito veredito, Map<String, String> modelo, String motivo) {

    /** Garante que o mapa do modelo não seja alterado depois de criado. */
    public ResultadoZ3 {
        modelo = Map.copyOf(modelo);
        motivo = motivo == null ? "" : motivo;
    }
}
