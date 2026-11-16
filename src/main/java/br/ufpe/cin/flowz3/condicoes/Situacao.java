package br.ufpe.cin.flowz3.condicoes;

/**
 * Quão fiel ao programa é a fórmula do Z3 de uma condição.
 */
public enum Situacao {

    /** A fórmula diz exatamente o que o {@code if} testa. */
    EXATA,

    /**
     * A fórmula foi traduzida, mas algum valor virou variável livre e perdeu a relação com outros
     * valores (ex.: resultado de aritmética, variável com várias definições). Continua sound:
     * só pode deixar o resultado mais permissivo.
     */
    APROXIMADA,

    /**
     * O extrator não sabe traduzir a condição. Ela vira uma variável booleana livre (nunca
     * {@code false}) e é listada em {@code condicoes_nao_traduzidas}.
     */
    NAO_TRADUZIDA
}
