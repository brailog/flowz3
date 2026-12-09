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

    final SootClass classe;
    final SootMethod metodo;
    final JimpleBody corpo;
    final Local i0;
    private final Jimple j = Jimple.v();

    MetodoDeTeste() {
        this("Exemplo" + (contador++));
    }

    /** Método {@code m(int i0)} numa classe com o nome dado (ex.: a do main sintético do FlowDroid). */
    MetodoDeTeste(String nomeDaClasse) {
        this(nomeDaClasse, VoidType.v());
    }

    /** Método estático {@code static <retorno> m(int i0)}, para testar o retorno de métodos do app. */
    static MetodoDeTeste funcao(soot.Type retorno) {
        return new MetodoDeTeste("Funcao" + (contador++), retorno);
    }

    private MetodoDeTeste(String nomeDaClasse, soot.Type retorno) {
        // Classe e método fictícios; nada disso é carregado de um APK.
        classe = new SootClass(nomeDaClasse, Modifier.PUBLIC);
        int modificadores = retorno instanceof VoidType ? Modifier.PUBLIC : Modifier.PUBLIC | Modifier.STATIC;
        metodo = new SootMethod("m", List.of(IntType.v()), retorno, modificadores);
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

    /** Cria uma variável local nova no método. */
    Local local(String nome, soot.Type tipo) {
        Local l = j.newLocal(nome, tipo);
        corpo.getLocals().add(l);
        return l;
    }

    /** {@code destino = valor}. */
    Stmt atribuir(Local destino, soot.Value valor) {
        return j.newAssignStmt(destino, valor);
    }

    /** {@code if <condição> goto alvo}, para condições montadas com {@code Jimple.v()}. */
    Stmt se(soot.Value condicao, Unit alvo) {
        return j.newIfStmt(condicao, alvo);
    }

    /**
     * {@code destino = <Exemplo: tipo nome>}: lê um campo estático da classe de teste. Um campo
     * vira variável livre <b>exata</b> (é estado do programa, não uma conta que perdemos).
     */
    Local lerCampo(String nome, soot.Type tipo) {
        Local destino = local(nome, tipo);
        soot.SootFieldRef ref = soot.Scene.v().makeFieldRef(classe, nome, tipo, true);
        add(j.newAssignStmt(destino, j.newStaticFieldRef(ref)));
        return destino;
    }

    /** {@code base.<java.lang.String: retorno metodo(params)>(args)}: chamada a um método de String. */
    soot.jimple.InvokeExpr chamarString(Local base, String metodo, List<soot.Type> params, soot.Type retorno,
                                        soot.Value... args) {
        SootClass string = new SootClass("java.lang.String");
        soot.SootMethodRef ref = soot.Scene.v().makeMethodRef(string, metodo, params, retorno, false);
        return j.newVirtualInvokeExpr(base, ref, List.of(args));
    }

    /** {@code staticinvoke <destino: void m(int)>(args)}: chamada ao método de outro {@code MetodoDeTeste}. */
    Stmt chamar(MetodoDeTeste destino, soot.Value... args) {
        soot.SootMethodRef ref = soot.Scene.v().makeMethodRef(destino.classe, destino.metodo.getName(),
                destino.metodo.getParameterTypes(), VoidType.v(), true);
        return j.newInvokeStmt(j.newStaticInvokeExpr(ref, List.of(args)));
    }

    /** {@code staticinvoke <destino: T m(int)>(args)} usado como valor (ex.: {@code x = m(i0)}). */
    soot.jimple.InvokeExpr chamarFuncao(MetodoDeTeste destino, soot.Value... args) {
        soot.SootMethodRef ref = soot.Scene.v().makeMethodRef(destino.classe, destino.metodo.getName(),
                destino.metodo.getParameterTypes(), destino.metodo.getReturnType(), true);
        return j.newStaticInvokeExpr(ref, List.of(args));
    }

    /** {@code base.<java.util.Random: int nextInt(int)>(limite)}: sorteio de 0 a limite-1. */
    soot.jimple.InvokeExpr sortear(Local base, int limite) {
        soot.SootMethodRef ref = soot.Scene.v().makeMethodRef(new SootClass("java.util.Random"), "nextInt",
                List.of(IntType.v()), IntType.v(), false);
        return j.newVirtualInvokeExpr(base, ref, List.of(IntConstant.v(limite)));
    }

    /** {@code return valor}. */
    Stmt devolver(soot.Value valor) {
        return j.newReturnStmt(valor);
    }

    /** {@code lookupswitch(i0) { case v[0]: goto alvos[0]; ...; default: goto padrao }}. */
    Stmt escolher(int[] valores, List<Unit> alvos, Unit padrao) {
        List<IntConstant> constantes = new java.util.ArrayList<>();
        for (int v : valores) {
            constantes.add(IntConstant.v(v));
        }
        return j.newLookupSwitchStmt(i0, constantes, alvos, padrao);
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
