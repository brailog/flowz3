package br.ufpe.cin.flowz3.condicoes;

import com.microsoft.z3.BoolExpr;

/**
 * Uma condição de controle já traduzida para o Z3.
 *
 * @param origem   o {@code if} e o ramo de onde veio
 * @param formula  fórmula do Z3 que precisa ser verdadeira (já ajustada ao ramo)
 * @param situacao exata, aproximada ou não traduzida
 * @param motivo   explicação quando não é exata (vazio quando é)
 */
public record CondicaoTraduzida(CondicaoDeControle origem, BoolExpr formula, Situacao situacao, String motivo) {

    /** A fórmula no formato SMT-LIB do Z3, ex.: {@code (not (<= nivel 10))}. */
    public String smt() {
        return formula.toString();
    }

    @Override
    public String toString() {
        String texto = origem + "  =>  " + smt() + "  [" + situacao + "]";
        return motivo.isEmpty() ? texto : texto + " " + motivo;
    }
}
