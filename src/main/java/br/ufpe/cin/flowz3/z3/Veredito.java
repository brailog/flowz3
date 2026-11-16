package br.ufpe.cin.flowz3.z3;

/**
 * Resposta do Z3 sobre as condições de um caminho.
 *
 * <p>Em Python seria algo como {@code class Veredito(enum.Enum): SAT = ...}.
 */
public enum Veredito {

    /** As condições podem valer juntas: o caminho é possível e o Z3 dá um modelo (valores de entrada). */
    SAT,

    /** As condições nunca valem juntas: o caminho é impossível e o alarme é provavelmente falso. */
    UNSAT,

    /** O Z3 não decidiu (timeout, teoria não suportada) ou houve erro na tradução. */
    UNKNOWN
}
