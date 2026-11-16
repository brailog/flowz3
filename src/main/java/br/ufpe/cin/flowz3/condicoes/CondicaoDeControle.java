package br.ufpe.cin.flowz3.condicoes;

import soot.SootMethod;
import soot.jimple.IfStmt;

/**
 * Um {@code if} do Jimple e o ramo que precisou ser tomado para o caminho acontecer.
 *
 * <p>No Jimple todo {@code if} tem a forma {@code if <condição> goto <rótulo>}:
 * <ul>
 *   <li>ramo {@code true}: a condição vale e a execução pula para o rótulo;</li>
 *   <li>ramo {@code false}: a condição não vale e a execução segue para o comando seguinte.</li>
 * </ul>
 * O compilador costuma inverter as condições do código-fonte. Por exemplo, {@code if (nivel > 10) {...}}
 * vira {@code if $i0 <= 10 goto fim}, e o bloco só executa no ramo {@code false}, ou seja, com
 * {@code !($i0 <= 10)}. Por isso guardamos o ramo junto com o {@code if}.
 *
 * @param metodo método que contém o {@code if}
 * @param ifStmt o comando {@code if} do Jimple
 * @param ramo   {@code true} se a condição do {@code if} precisou ser verdadeira, {@code false} se falsa
 */
public record CondicaoDeControle(SootMethod metodo, IfStmt ifStmt, boolean ramo) {

    /** A condição em Jimple, ex.: {@code $i0 <= 10}. */
    public String condicaoJimple() {
        return ifStmt.getCondition().toString();
    }

    /** A condição já ajustada ao ramo, ex.: {@code !($i0 <= 10)} quando o ramo é {@code false}. */
    public String condicaoNoRamo() {
        return ramo ? condicaoJimple() : "!(" + condicaoJimple() + ")";
    }

    /** Linha do código-fonte do {@code if}, ou -1 se o APK não tiver essa informação. */
    public int linha() {
        return ifStmt.getJavaSourceStartLineNumber();
    }

    @Override
    public String toString() {
        return "[linha " + linha() + "] " + condicaoNoRamo();
    }
}
