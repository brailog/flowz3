package br.ufpe.cin.flowz3.condicoes;

import com.microsoft.z3.BoolExpr;
import com.microsoft.z3.Context;
import com.microsoft.z3.Expr;
import com.microsoft.z3.IntExpr;
import soot.Body;
import soot.Local;
import soot.SootMethod;
import soot.Value;
import soot.ValueBox;
import soot.jimple.CmpExpr;
import soot.jimple.CmpgExpr;
import soot.jimple.CmplExpr;
import soot.jimple.ConditionExpr;
import soot.jimple.DefinitionStmt;
import soot.jimple.EqExpr;
import soot.jimple.GeExpr;
import soot.jimple.GtExpr;
import soot.jimple.IfStmt;
import soot.jimple.IntConstant;
import soot.jimple.LeExpr;
import soot.jimple.LtExpr;
import soot.jimple.NeExpr;
import soot.toolkits.graph.ExceptionalUnitGraph;
import soot.toolkits.graph.UnitGraph;
import soot.toolkits.scalar.SimpleLocalDefs;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/**
 * Traduz as condições de controle de um fluxo (F1.2) em fórmulas do Z3.
 *
 * <p>Cada {@code if a <op> b} vira {@code a <op> b} no Z3, negado quando o ramo tomado foi o
 * {@code false}. Conforme o tipo dos operandos:
 * <ul>
 *   <li>inteiros (F1.3) → {@link ResolvedorDeInteiros}, inclusive {@code s.length()};
 *       comparações de {@code long} aparecem em dois passos ({@code $b0 = cmp a, b; if $b0 > 0})
 *       e também são reconhecidas;</li>
 *   <li>booleanos (F1.5) → {@link ResolvedorDeBooleanos}, inclusive {@code equals},
 *       {@code startsWith}, {@code contains}... de {@code String} e {@code isChecked()}.</li>
 * </ul>
 *
 * <p>O que não é traduzível ({@code null}, objetos, {@code float}/{@code double}) vira variável
 * booleana livre, situação {@code NAO_TRADUZIDA}. Nunca {@code false}: assim o Z3 nunca descarta
 * um alarme real por limitação nossa.
 *
 * <p>Equivalente em Python (z3-solver): {@code nivel = Int('nivel'); f = Not(nivel <= 10)}.
 */
public final class TradutorDeCondicoes {

    private final Context ctx;
    private final Function<Body, UnitGraph> criarGrafo;
    private final Map<SootMethod, DefinicoesDoMetodo> porMetodo = new HashMap<>();

    /** Os resolvedores de um método, para um fluxo (compartilham a tabela de variáveis do fluxo). */
    private record Resolvedores(DefinicoesDoMetodo metodo, ResolvedorDeInteiros inteiros,
                                ResolvedorDeBooleanos booleanos) { }

    /** @param ctx contexto do Z3 onde as fórmulas serão criadas (ver {@code VerificadorZ3.contexto()}) */
    public TradutorDeCondicoes(Context ctx) {
        this(ctx, ExceptionalUnitGraph::new);
    }

    /** @param criarGrafo como montar o grafo de controle (os testes usam um grafo simples) */
    public TradutorDeCondicoes(Context ctx, Function<Body, UnitGraph> criarGrafo) {
        this.ctx = ctx;
        this.criarGrafo = criarGrafo;
    }

    /**
     * Traduz todas as condições de um fluxo. As variáveis são compartilhadas entre as condições
     * do mesmo fluxo (mesmo valor → mesma variável), mas não entre fluxos diferentes.
     * Os avisos da extração viram lacunas da fórmula (condições que podem estar faltando).
     */
    public FormulaDoCaminho traduzir(CondicoesDoFluxo condicoesDoFluxo) {
        TabelaDeVariaveis tabela = new TabelaDeVariaveis(ctx);
        Map<SootMethod, Resolvedores> resolvedores = new HashMap<>();
        List<CondicaoTraduzida> traduzidas = new ArrayList<>();
        for (CondicaoDeControle c : condicoesDoFluxo.condicoes()) {
            Resolvedores r = resolvedores.computeIfAbsent(c.metodo(), m -> criarResolvedores(m, tabela));
            traduzidas.add(traduzir(c, r, tabela));
        }
        return new FormulaDoCaminho(traduzidas, tabela.restricoes(), tabela.origens(), condicoesDoFluxo.avisos());
    }

    private Resolvedores criarResolvedores(SootMethod m, TabelaDeVariaveis tabela) {
        DefinicoesDoMetodo metodo = preparar(m);
        ResolvedorDeTextos textos = new ResolvedorDeTextos(ctx, metodo, tabela);
        return new Resolvedores(metodo, new ResolvedorDeInteiros(ctx, metodo, tabela, textos),
                new ResolvedorDeBooleanos(ctx, metodo, tabela, textos));
    }

    private DefinicoesDoMetodo preparar(SootMethod metodo) {
        return porMetodo.computeIfAbsent(metodo, m -> {
            Body corpo = m.retrieveActiveBody();
            registrarLocaisFaltantes(corpo);
            UnitGraph grafo = criarGrafo.apply(corpo);
            // SimpleLocalDefs: para cada uso de variável, quais comandos podem tê-la definido.
            return new DefinicoesDoMetodo(grafo, new SimpleLocalDefs(grafo));
        });
    }

    /**
     * Contorna um problema do Soot com corpos vindos do dex: alguns comandos usam variáveis locais
     * (ex.: {@code $u-1#10}) que não estão na lista de locais do método. O {@link SimpleLocalDefs}
     * numera só os locais da lista; um local de fora estoura o array ou, pior, colide em silêncio
     * com o número de outro local e devolve definições erradas. Registrar os que faltam resolve.
     */
    static void registrarLocaisFaltantes(Body corpo) {
        Set<Local> declarados = new HashSet<>(corpo.getLocals());
        // getUseAndDefBoxes: todas as "caixas" de valores lidos e escritos pelos comandos do corpo
        for (ValueBox caixa : corpo.getUseAndDefBoxes()) {
            if (caixa.getValue() instanceof Local local && declarados.add(local)) {
                corpo.getLocals().add(local);
            }
        }
    }

    /** Traduz uma condição; se não der, devolve uma variável booleana livre com o motivo. */
    private CondicaoTraduzida traduzir(CondicaoDeControle c, Resolvedores r, TabelaDeVariaveis tabela) {
        List<String> aproximacoes = new ArrayList<>();
        try {
            BoolExpr comparacao = comparacao(c.ifStmt(), r, aproximacoes);
            BoolExpr formula = c.ramo() ? comparacao : ctx.mkNot(comparacao);
            if (aproximacoes.isEmpty()) {
                return new CondicaoTraduzida(c, formula, Situacao.EXATA, "");
            }
            return new CondicaoTraduzida(c, formula, Situacao.APROXIMADA, String.join("; ", aproximacoes));
        } catch (NaoTraduzivelException e) {
            BoolExpr livre = tabela.booleanaLivre("nao_traduzida_linha" + Math.max(c.linha(), 0),
                    "condição não traduzida: " + c.condicaoJimple());
            return new CondicaoTraduzida(c, livre, Situacao.NAO_TRADUZIDA, e.getMessage());
        }
    }

    /** A comparação do {@code if}, sem considerar o ramo. */
    private BoolExpr comparacao(IfStmt desvio, Resolvedores r, List<String> aproximacoes) {
        ConditionExpr cond = (ConditionExpr) desvio.getCondition();
        Value esq = cond.getOp1();
        Value dir = cond.getOp2();

        // Booleanos: "if $z0 == 0" (no bytecode, boolean é 0 ou 1). Só == e != fazem sentido.
        if (ResolvedorDeBooleanos.ehBooleano(esq) || ResolvedorDeBooleanos.ehBooleano(dir)) {
            return igualdade(cond, r.booleanos().traduzir(esq, desvio, aproximacoes),
                    r.booleanos().traduzir(dir, desvio, aproximacoes));
        }
        // Caso long: "$b0 = cmp a, b; if $b0 <op> 0"  equivale a  "a <op> b".
        DefinitionStmt defCmp = definicaoDeCmp(esq, desvio, r.metodo());
        if (defCmp != null && ehZero(dir)) {
            CmpExpr cmp = (CmpExpr) defCmp.getRightOp();
            return comparar(cond, r.inteiros().traduzir(cmp.getOp1(), defCmp, aproximacoes),
                    r.inteiros().traduzir(cmp.getOp2(), defCmp, aproximacoes));
        }
        defCmp = definicaoDeCmp(dir, desvio, r.metodo());
        if (defCmp != null && ehZero(esq)) { // "0 <op> cmp a, b"  equivale a  "b <op> a"
            CmpExpr cmp = (CmpExpr) defCmp.getRightOp();
            return comparar(cond, r.inteiros().traduzir(cmp.getOp2(), defCmp, aproximacoes),
                    r.inteiros().traduzir(cmp.getOp1(), defCmp, aproximacoes));
        }
        return comparar(cond, r.inteiros().traduzir(esq, desvio, aproximacoes),
                r.inteiros().traduzir(dir, desvio, aproximacoes));
    }

    /**
     * Se {@code v} é um local definido por {@code cmp} (comparação de long), devolve essa definição.
     * {@code cmpl}/{@code cmpg} (float/double) não são traduzidos.
     */
    private static DefinitionStmt definicaoDeCmp(Value v, IfStmt desvio, DefinicoesDoMetodo metodo) {
        if (!(v instanceof Local local)) {
            return null;
        }
        DefinitionStmt def = metodo.definicaoUnica(local, desvio);
        if (def == null) {
            return null;
        }
        Value direita = def.getRightOp();
        if (direita instanceof CmplExpr || direita instanceof CmpgExpr) {
            throw new NaoTraduzivelException("comparação de float/double: " + direita);
        }
        return direita instanceof CmpExpr ? def : null;
    }

    private static boolean ehZero(Value v) {
        return v instanceof IntConstant c && c.value == 0;
    }

    /** {@code ==} e {@code !=}; para booleanos, outros operadores não fazem sentido. */
    private BoolExpr igualdade(ConditionExpr cond, Expr<?> a, Expr<?> b) {
        if (cond instanceof EqExpr) {
            return ctx.mkEq(a, b);
        }
        if (cond instanceof NeExpr) {
            return ctx.mkNot(ctx.mkEq(a, b));
        }
        throw new NaoTraduzivelException("operador não suportado entre booleanos: " + cond);
    }

    /** Monta a comparação inteira do Z3 com o mesmo operador do Jimple. */
    private BoolExpr comparar(ConditionExpr cond, IntExpr a, IntExpr b) {
        if (cond instanceof EqExpr || cond instanceof NeExpr) {
            return igualdade(cond, a, b);
        } else if (cond instanceof LtExpr) {
            return ctx.mkLt(a, b);
        } else if (cond instanceof LeExpr) {
            return ctx.mkLe(a, b);
        } else if (cond instanceof GtExpr) {
            return ctx.mkGt(a, b);
        } else if (cond instanceof GeExpr) {
            return ctx.mkGe(a, b);
        }
        throw new NaoTraduzivelException("operador desconhecido: " + cond);
    }
}
