package br.ufpe.cin.flowz3.condicoes;

import soot.SootMethod;
import soot.jimple.IfStmt;
import soot.jimple.Stmt;
import soot.jimple.SwitchStmt;

/**
 * Um desvio do Jimple ({@code if} ou {@code switch}) e o ramo que o caminho tomou.
 *
 * <p>No Jimple todo {@code if} tem a forma {@code if <condição> goto <rótulo>}:
 * <ul>
 *   <li>ramo {@code "true"}: a condição vale e a execução pula para o rótulo;</li>
 *   <li>ramo {@code "false"}: a condição não vale e a execução segue para o comando seguinte.</li>
 * </ul>
 * O compilador costuma inverter as condições do código-fonte. Por exemplo, {@code if (nivel > 10) {...}}
 * vira {@code if nivel <= 10 goto fim}, e o bloco só executa no ramo {@code false}, ou seja, com
 * {@code !(nivel <= 10)}. Num {@code switch}, o ramo é {@code "case N"} ou {@code "default"}.
 *
 * @param metodo método que contém o desvio
 * @param desvio o {@code if} ou {@code switch}
 * @param ramo   {@code "true"}, {@code "false"}, {@code "case N"} ou {@code "default"}
 */
public record CondicaoDeControle(SootMethod metodo, Stmt desvio, String ramo) {

    /** A condição em Jimple, ex.: {@code nivel <= 10} (ou {@code switch(x)}). */
    public String condicaoJimple() {
        if (desvio instanceof IfStmt s) {
            return s.getCondition().toString();
        }
        if (desvio instanceof SwitchStmt s) {
            return "switch(" + s.getKey() + ")";
        }
        return desvio.toString();
    }

    /** O desvio como aparece no relatório, ex.: {@code if nivel <= 10}. */
    public String jimpleCurto() {
        return desvio instanceof IfStmt ? "if " + condicaoJimple() : condicaoJimple();
    }

    /** A condição já ajustada ao ramo, ex.: {@code !(nivel <= 10)} quando o ramo é {@code false}. */
    public String condicaoNoRamo() {
        return switch (ramo) {
            case "true" -> condicaoJimple();
            case "false" -> "!(" + condicaoJimple() + ")";
            default -> condicaoJimple() + " " + ramo;
        };
    }

    /** Linha do código-fonte do desvio, ou -1 se o APK não tiver essa informação. */
    public int linha() {
        return desvio.getJavaSourceStartLineNumber();
    }

    @Override
    public String toString() {
        return "[linha " + linha() + "] " + condicaoNoRamo();
    }
}
