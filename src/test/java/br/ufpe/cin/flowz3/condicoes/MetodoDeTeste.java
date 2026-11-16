package br.ufpe.cin.flowz3.condicoes;

import soot.IntType;
import soot.Modifier;
import soot.SootClass;
import soot.SootMethod;
import soot.Unit;
import soot.VoidType;
import soot.jimple.IntConstant;
import soot.jimple.Jimple;
import soot.jimple.JimpleBody;
import soot.jimple.Stmt;
import soot.Local;

import java.util.List;

/**
 * Ajuda a montar, à mão, métodos Jimple pequenos para os testes, sem precisar de APK.
 *
 * <p>Cada método tem um parâmetro {@code int i0}. Os comandos são acrescentados em ordem com
 * {@link #add}; {@code nop} serve de "marcador" (um comando que não faz nada, como {@code pass}
 * em Python) para representar o source, o sink etc.
 */
final class MetodoDeTeste {

    private static int contador = 0;

    final SootMethod metodo;
    final JimpleBody corpo;
    final Local i0;
    private final Jimple j = Jimple.v();

    MetodoDeTeste() {
        // Classe e método fictícios; nada disso é carregado de um APK.
        SootClass classe = new SootClass("Exemplo" + (contador++), Modifier.PUBLIC);
        metodo = new SootMethod("m", List.of(IntType.v()), VoidType.v(), Modifier.PUBLIC);
        classe.addMethod(metodo);
        corpo = j.newBody(metodo);
        metodo.setActiveBody(corpo);
        i0 = j.newLocal("i0", IntType.v());
        corpo.getLocals().add(i0);
        add(j.newIdentityStmt(i0, j.newParameterRef(IntType.v(), 0))); // i0 := @parameter0
    }

    /** Acrescenta um comando no fim do corpo e o devolve (para usar como alvo de goto). */
    <T extends Unit> T add(T u) {
        corpo.getUnits().add(u);
        return u;
    }

    Stmt nop() {
        return j.newNopStmt();
    }

    /** {@code if i0 <= n goto alvo}. */
    Stmt seMenorOuIgual(int n, Unit alvo) {
        return j.newIfStmt(j.newLeExpr(i0, IntConstant.v(n)), alvo);
    }

    /** {@code if i0 >= n goto alvo}. */
    Stmt seMaiorOuIgual(int n, Unit alvo) {
        return j.newIfStmt(j.newGeExpr(i0, IntConstant.v(n)), alvo);
    }

    Stmt irPara(Unit alvo) {
        return j.newGotoStmt(alvo);
    }

    /** {@code i0 = i0 + 1}. */
    Stmt incrementar() {
        return j.newAssignStmt(i0, j.newAddExpr(i0, IntConstant.v(1)));
    }

    Stmt retornar() {
        return j.newReturnVoidStmt();
    }
}
