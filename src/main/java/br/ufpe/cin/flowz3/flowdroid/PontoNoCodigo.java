package br.ufpe.cin.flowz3.flowdroid;

import soot.SootMethod;
import soot.jimple.Stmt;

/**
 * Um comando Jimple e o método onde ele está.
 *
 * <p>Jimple é a representação intermediária do Soot: código de três endereços, parecido com um
 * "assembly legível" de Java (ex.: {@code $i0 = staticinvoke <java.lang.Integer: int parseInt(...)>($r3)}).
 * Um {@link Stmt} é um comando Jimple; um {@link SootMethod} é um método do programa analisado.
 *
 * <p>Guardamos os objetos do Soot (e não só texto) porque a F1.2 vai precisar deles para montar o
 * grafo de controle do método e achar os {@code if}.
 *
 * @param metodo método que contém o comando (pode ser {@code null} se o FlowDroid não souber dizer)
 * @param stmt   o comando Jimple
 */
public record PontoNoCodigo(SootMethod metodo, Stmt stmt) {

    /** Assinatura do método no formato do Soot, ex.: {@code <a.B: void onClick(android.view.View)>}. */
    public String assinaturaMetodo() {
        return metodo == null ? "?" : metodo.getSignature();
    }

    /** O comando em texto Jimple, ex.: {@code if $i0 <= 10 goto label1}. */
    public String jimple() {
        return stmt.toString();
    }

    /**
     * Linha do código-fonte original, ou -1 se o APK não tiver informação de depuração.
     * APKs debug (como os de {@code apps-teste/}) mantêm as linhas.
     */
    public int linha() {
        return stmt.getJavaSourceStartLineNumber();
    }

    @Override
    public String toString() {
        return assinaturaMetodo() + " [linha " + linha() + "] " + jimple();
    }
}
