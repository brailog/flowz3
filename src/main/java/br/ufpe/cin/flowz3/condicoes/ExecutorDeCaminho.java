package br.ufpe.cin.flowz3.condicoes;

import br.ufpe.cin.flowz3.condicoes.Valor.Booleano;
import br.ufpe.cin.flowz3.condicoes.Valor.Comparacao;
import br.ufpe.cin.flowz3.condicoes.Valor.Desconhecido;
import br.ufpe.cin.flowz3.condicoes.Valor.Inteiro;
import br.ufpe.cin.flowz3.condicoes.Valor.Objeto;
import com.microsoft.z3.BoolExpr;
import com.microsoft.z3.Context;
import com.microsoft.z3.Expr;
import soot.Local;
import soot.SootMethod;
import soot.Unit;
import soot.Value;
import soot.jimple.AssignStmt;
import soot.jimple.ConditionExpr;
import soot.jimple.EqExpr;
import soot.jimple.FieldRef;
import soot.jimple.GeExpr;
import soot.jimple.GtExpr;
import soot.jimple.IdentityStmt;
import soot.jimple.IfStmt;
import soot.jimple.InvokeStmt;
import soot.jimple.LeExpr;
import soot.jimple.LookupSwitchStmt;
import soot.jimple.LtExpr;
import soot.jimple.NeExpr;
import soot.jimple.ParameterRef;
import soot.jimple.ReturnStmt;
import soot.jimple.Stmt;
import soot.jimple.SwitchStmt;
import soot.jimple.TableSwitchStmt;
import soot.jimple.ThisRef;
import soot.toolkits.graph.ExceptionalUnitGraph;
import soot.toolkits.graph.UnitGraph;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Executa simbolicamente <b>um</b> caminho (uma lista de comandos) dentro de um método.
 *
 * <p>Para cada comando:
 * <ul>
 *   <li>atribuição ({@code x = expr}) → o estado passa a ter {@code x ↦ valor de expr};</li>
 *   <li>{@code if} → o próximo comando do caminho diz qual ramo foi tomado; a condição (ou a
 *       negação) é registrada;</li>
 *   <li>{@code switch} → registra {@code chave == valor do case} (ou, no {@code default},
 *       que a chave é diferente de todos os cases);</li>
 *   <li>parâmetro ({@code x := @parameter0}) → o argumento passado pelo chamador, se o caminho
 *       veio de uma chamada; senão, variável livre exata.</li>
 * </ul>
 * Em Python, seria um laço {@code for cmd in caminho:} com um {@code dict} de variáveis.
 */
final class ExecutorDeCaminho {

    /**
     * Nome da classe que o FlowDroid gera para simular o Android ({@code BaseEntryPointCreator}, o
     * "main sintético"). Ela não existe no APK: é um método {@code dummyMainMethod} que chama os
     * callbacks (onCreate, onResume, onClick...) em várias ordens. Cada {@code if} dela é uma
     * escolha do Android, e não uma condição do programa (ver {@link #escolhaDoMainSintetico}).
     */
    static final String CLASSE_DO_MAIN_SINTETICO = "dummyMainClass";

    private final Context ctx;
    private final TabelaDeVariaveis tabela;
    private final AvaliadorDeExpressoes avaliador;

    /**
     * Resultado da execução de um caminho num método.
     *
     * @param condicoes  condições dos desvios, na ordem
     * @param lacunas    motivos pelos quais o caminho pode exigir mais do que as condições dizem
     * @param argumentos se o último comando é uma chamada, os valores dos argumentos (para ligar aos
     *                   parâmetros do método chamado); senão, {@code null}
     * @param retorno    se o último comando é {@code return x}, o valor de {@code x}; senão, {@code null}
     */
    record Resultado(List<CondicaoTraduzida> condicoes, List<String> lacunas, List<Valor> argumentos,
                     Valor retorno) { }

    /**
     * @param resumidor calcula o retorno de métodos do app chamados no caminho (ver
     *                  {@link ResumidorDeMetodos})
     */
    ExecutorDeCaminho(Context ctx, TabelaDeVariaveis tabela, ResumidorDeMetodos resumidor) {
        this.ctx = ctx;
        this.tabela = tabela;
        this.avaliador = new AvaliadorDeExpressoes(ctx, tabela, resumidor);
    }

    /**
     * Executa o caminho.
     *
     * @param metodo     o método
     * @param grafo      grafo de controle do método (para saber se um passo foi por exceção)
     * @param caminho    comandos, do início do método até o último ponto de interesse
     * @param argumentos valores dos parâmetros (vindos do chamador) ou {@code null} se livres
     */
    Resultado executar(SootMethod metodo, UnitGraph grafo, List<Unit> caminho, List<Valor> argumentos) {
        return executar(metodo, grafo, caminho, argumentos, new EstadoSimbolico());
    }

    /** Como o outro {@code executar}, partindo de um estado dado (ex.: com os campos de quem chamou). */
    Resultado executar(SootMethod metodo, UnitGraph grafo, List<Unit> caminho, List<Valor> argumentos,
                       EstadoSimbolico estado) {
        List<CondicaoTraduzida> condicoes = new ArrayList<>();
        List<String> lacunas = new ArrayList<>();
        for (int i = 0; i < caminho.size() - 1; i++) {
            Unit atual = caminho.get(i);
            Unit proximo = caminho.get(i + 1);
            if (passouPorExcecao(grafo, atual, proximo)) {
                lacunas.add("o caminho passa por uma exceção na linha " + atual.getJavaSourceStartLineNumber()
                        + " (condição de exceção não modelada)");
            }
            executar(metodo, (Stmt) atual, proximo, estado, argumentos, condicoes);
        }
        Unit ultimo = caminho.get(caminho.size() - 1);
        Valor retorno = ultimo instanceof ReturnStmt ret ? avaliador.avaliar(ret.getOp(), estado, null) : null;
        return new Resultado(condicoes, lacunas, argumentosDaChamada(ultimo, estado), retorno);
    }

    /** Um passo da execução. */
    private void executar(SootMethod metodo, Stmt s, Unit proximo, EstadoSimbolico estado,
                          List<Valor> argumentos, List<CondicaoTraduzida> condicoes) {
        if (s instanceof IdentityStmt id && id.getLeftOp() instanceof Local l) {
            estado.definir(l, parametro(metodo, id.getRightOp(), l, argumentos));
        } else if (s instanceof AssignStmt a) {
            atribuir(a, estado);
        } else if (s instanceof InvokeStmt inv) {
            avaliador.executarChamada(inv.getInvokeExpr(), estado); // efeitos: pode apagar o cache de campos
        } else if (s instanceof IfStmt desvio && !ramosIguais(metodo, desvio)) {
            String ramo = proximo == desvio.getTarget() ? "true" : "false";
            condicoes.add(ehDoMainSintetico(metodo) ? escolhaDoMainSintetico(metodo, desvio, ramo)
                    : condicaoDoIf(metodo, desvio, ramo, estado));
        } else if (s instanceof SwitchStmt sw) {
            condicoes.add(condicaoDoSwitch(metodo, sw, proximo, estado));
        }
    }

    private void atribuir(AssignStmt a, EstadoSimbolico estado) {
        Value esquerda = a.getLeftOp();
        String nome = esquerda instanceof Local l && !l.getName().startsWith("$") ? l.getName() : null;
        Valor v = avaliador.coagir(avaliador.avaliar(a.getRightOp(), estado, nome), esquerda.getType());
        if (esquerda instanceof Local l) {
            estado.definir(l, v);
        } else if (esquerda instanceof FieldRef f) {
            estado.escreverCampo(f.getFieldRef().name(), v);
        }
        // escrita em array (a[i] = v): ignorada; leituras de array já são aproximadas
    }

    /** {@code x := @parameterN}: argumento do chamador, ou variável livre exata. */
    private Valor parametro(SootMethod metodo, Value direita, Local l, List<Valor> argumentos) {
        if (direita instanceof ParameterRef p) {
            if (argumentos != null && p.getIndex() < argumentos.size()) {
                return avaliador.coagir(argumentos.get(p.getIndex()), l.getType());
            }
            String nome = l.getName().startsWith("$") ? "param" + p.getIndex() : l.getName();
            return avaliador.novo(l.getType(), nome, "parâmetro " + p.getIndex() + " de " + metodo.getName(), Set.of());
        }
        if (direita instanceof ThisRef) {
            return new Objeto("this", null, false, Set.of());
        }
        return new Objeto(direita.toString(), null, false, Set.of()); // ex.: @caughtexception
    }

    /** O método pertence ao main sintético que o FlowDroid gera? */
    static boolean ehDoMainSintetico(SootMethod metodo) {
        return metodo.getDeclaringClass().getName().equals(CLASSE_DO_MAIN_SINTETICO);
    }

    /**
     * Um {@code if} do main sintético vira uma booleana livre, e a condição continua EXATA.
     *
     * <p>Por quê: o FlowDroid escreve {@code $i0 = 0; if $i0 == 0 goto ...; if $i0 == 1 goto ...}
     * só para ter vários ramos. A intenção é "o Android pode seguir qualquer um" (o próprio
     * FlowDroid nunca avalia esse {@code $i0}). Se levássemos o {@code 0} ao pé da letra, o ramo
     * {@code $i0 != 0} seria "impossível" e um vazamento real entre dois callbacks (ex.: source no
     * onStart, sink no onResume) viraria UNSAT, ou seja, um alarme real descartado. A variável livre é
     * exatamente o significado que o FlowDroid dá a esse desvio, por isso a condição é EXATA.
     */
    private CondicaoTraduzida escolhaDoMainSintetico(SootMethod metodo, IfStmt desvio, String ramo) {
        CondicaoDeControle origem = new CondicaoDeControle(metodo, desvio, ramo);
        BoolExpr escolha = tabela.novaBooleana("escolha_do_android",
                "escolha do ciclo de vida no main sintético do FlowDroid (" + desvio.getCondition() + ")");
        return new CondicaoTraduzida(origem, escolha, Situacao.EXATA, "");
    }

    /** A condição de um {@code if}, já ajustada ao ramo, ou uma variável livre se não der para traduzir. */
    private CondicaoTraduzida condicaoDoIf(SootMethod metodo, IfStmt desvio, String ramo, EstadoSimbolico estado) {
        CondicaoDeControle origem = new CondicaoDeControle(metodo, desvio, ramo);
        ConditionExpr cond = (ConditionExpr) desvio.getCondition();
        Valor a = avaliador.avaliar(cond.getOp1(), estado, null);
        Valor b = avaliador.avaliar(cond.getOp2(), estado, null);
        BoolExpr comparacao = comparar(cond, a, b);
        if (comparacao == null) {
            String motivo = a instanceof Desconhecido d ? d.motivo() : b instanceof Desconhecido d ? d.motivo()
                    : "comparação não modelada: " + cond;
            BoolExpr livre = tabela.novaBooleana("nao_traduzida_linha" + Math.max(origem.linha(), 0),
                    "condição não traduzida: " + cond);
            return new CondicaoTraduzida(origem, livre, Situacao.NAO_TRADUZIDA, motivo);
        }
        BoolExpr formula = ramo.equals("true") ? comparacao : ctx.mkNot(comparacao);
        return condicao(origem, formula, Valor.juntar(a, b));
    }

    /**
     * Comparação entre dois valores, com o operador do Jimple; {@code null} se não for possível
     * (objetos, float/double...).
     */
    private BoolExpr comparar(ConditionExpr cond, Valor a, Valor b) {
        if (a instanceof Comparacao c && ehZero(b)) {          // cmp a, b <op> 0  ⇔  a <op> b
            return operador(cond, c.a(), c.b());
        }
        if (b instanceof Comparacao c && ehZero(a)) {          // 0 <op> cmp a, b  ⇔  b <op> a
            return operador(cond, c.b(), c.a());
        }
        if (a instanceof Booleano || b instanceof Booleano) { // boolean: só == e !=
            boolean igualdade = cond instanceof EqExpr || cond instanceof NeExpr;
            if (!igualdade || !ehBooleanoOuInteiro(a) || !ehBooleanoOuInteiro(b)) {
                return null;
            }
            BoolExpr igual = ctx.mkEq(avaliador.comoBooleano(a), avaliador.comoBooleano(b));
            return cond instanceof EqExpr ? igual : ctx.mkNot(igual);
        }
        if (a instanceof Inteiro x && b instanceof Inteiro y) {
            return operador(cond, x.expr(), y.expr());
        }
        if (a instanceof Objeto x && b instanceof Objeto y && x.descricao().equals("null")
                && y.descricao().equals("null")) {
            return cond instanceof EqExpr ? ctx.mkTrue() : cond instanceof NeExpr ? ctx.mkFalse() : null;
        }
        return null;
    }

    private BoolExpr operador(ConditionExpr cond, Expr<com.microsoft.z3.IntSort> a, Expr<com.microsoft.z3.IntSort> b) {
        if (cond instanceof EqExpr) {
            return ctx.mkEq(a, b);
        } else if (cond instanceof NeExpr) {
            return ctx.mkNot(ctx.mkEq(a, b));
        } else if (cond instanceof LtExpr) {
            return ctx.mkLt(a, b);
        } else if (cond instanceof LeExpr) {
            return ctx.mkLe(a, b);
        } else if (cond instanceof GtExpr) {
            return ctx.mkGt(a, b);
        } else if (cond instanceof GeExpr) {
            return ctx.mkGe(a, b);
        }
        return null;
    }

    /**
     * {@code switch}: o ramo tomado vira {@code chave == v} (para todos os cases que levam ao mesmo
     * comando) ou, no default, {@code chave != v} para todos os cases.
     */
    private CondicaoTraduzida condicaoDoSwitch(SootMethod metodo, SwitchStmt sw, Unit proximo, EstadoSimbolico estado) {
        Valor chave = avaliador.avaliar(sw.getKey(), estado, null);
        List<Integer> valores = valoresDosCases(sw);
        List<BoolExpr> iguais = new ArrayList<>();
        List<BoolExpr> diferentes = new ArrayList<>();
        StringBuilder ramo = new StringBuilder();
        for (int i = 0; i < valores.size(); i++) {
            if (chave instanceof Inteiro k) {
                BoolExpr igual = ctx.mkEq(k.expr(), ctx.mkInt(valores.get(i)));
                if (sw.getTarget(i) == proximo) {
                    iguais.add(igual);
                    ramo.append(ramo.length() == 0 ? "case " : ",").append(valores.get(i));
                }
                diferentes.add(ctx.mkNot(igual));
            }
        }
        boolean ehDefault = iguais.isEmpty();
        CondicaoDeControle origem = new CondicaoDeControle(metodo, sw, ehDefault ? "default" : ramo.toString());
        if (!(chave instanceof Inteiro)) {
            BoolExpr livre = tabela.novaBooleana("nao_traduzida_linha" + Math.max(origem.linha(), 0),
                    "switch não traduzido: " + sw.getKey());
            return new CondicaoTraduzida(origem, livre, Situacao.NAO_TRADUZIDA, "chave do switch não é inteira");
        }
        BoolExpr formula = ehDefault ? ctx.mkAnd(diferentes.toArray(new BoolExpr[0]))
                : ctx.mkOr(iguais.toArray(new BoolExpr[0]));
        return condicao(origem, formula, chave.aproximacoes());
    }

    private static List<Integer> valoresDosCases(SwitchStmt sw) {
        List<Integer> valores = new ArrayList<>();
        if (sw instanceof LookupSwitchStmt l) {
            l.getLookupValues().forEach(v -> valores.add(v.value));
        } else if (sw instanceof TableSwitchStmt t) {
            for (int i = 0; i < t.getTargets().size(); i++) {
                valores.add(t.getLowIndex() + i);
            }
        }
        return valores;
    }

    private static CondicaoTraduzida condicao(CondicaoDeControle origem, BoolExpr formula, Set<String> aproximacoes) {
        if (aproximacoes.isEmpty()) {
            return new CondicaoTraduzida(origem, formula, Situacao.EXATA, "");
        }
        String motivo = String.join("; ", aproximacoes.stream().sorted().toList());
        return new CondicaoTraduzida(origem, formula, Situacao.APROXIMADA, motivo);
    }

    /** Se o último comando do caminho chama um método, os valores dos argumentos. */
    private List<Valor> argumentosDaChamada(Unit ultimo, EstadoSimbolico estado) {
        if (!(ultimo instanceof Stmt s) || !s.containsInvokeExpr()) {
            return null;
        }
        List<Valor> args = new ArrayList<>();
        for (Value arg : s.getInvokeExpr().getArgs()) {
            args.add(avaliador.avaliar(arg, estado, null));
        }
        return args;
    }

    /** O passo de {@code atual} para {@code proximo} só existe por causa de uma exceção? */
    private static boolean passouPorExcecao(UnitGraph grafo, Unit atual, Unit proximo) {
        return grafo instanceof ExceptionalUnitGraph g
                && g.getExceptionalSuccsOf(atual).contains(proximo)
                && !g.getUnexceptionalSuccsOf(atual).contains(proximo);
    }

    /** "if c goto X" em que X é o próprio comando seguinte: os dois ramos dão no mesmo lugar. */
    private static boolean ramosIguais(SootMethod metodo, IfStmt desvio) {
        return metodo.getActiveBody().getUnits().getSuccOf(desvio) == desvio.getTarget();
    }

    private static boolean ehZero(Valor v) {
        return v instanceof Inteiro i && i.expr().isIntNum() && i.expr().toString().equals("0");
    }

    private static boolean ehBooleanoOuInteiro(Valor v) {
        return v instanceof Booleano || v instanceof Inteiro;
    }
}
