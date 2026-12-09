package br.ufpe.cin.flowz3.condicoes;

import br.ufpe.cin.flowz3.condicoes.Valor.Booleano;
import br.ufpe.cin.flowz3.condicoes.Valor.Inteiro;
import br.ufpe.cin.flowz3.condicoes.Valor.Texto;
import com.microsoft.z3.BoolExpr;
import com.microsoft.z3.Context;
import com.microsoft.z3.Expr;
import com.microsoft.z3.IntExpr;
import com.microsoft.z3.Sort;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import soot.BooleanType;
import soot.RefType;
import soot.Scene;
import soot.SootClass;
import soot.SootMethod;
import soot.Type;
import soot.Unit;
import soot.jimple.InstanceInvokeExpr;
import soot.jimple.InvokeExpr;
import soot.jimple.ReturnStmt;
import soot.jimple.SpecialInvokeExpr;
import soot.jimple.StaticInvokeExpr;
import soot.toolkits.graph.UnitGraph;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Function;

/**
 * Calcula o valor de retorno de um método <b>do próprio app</b>, olhando o código dele.
 *
 * <p>Exemplo (DroidBench, SimpleUnreachable1):
 * <pre>{@code
 * int x = 4 * 20 + foo();      // foo() { return 42; }
 * if (x < 10) { vaza(); }      // nunca: x é sempre 122
 * }</pre>
 * Sem isto, {@code foo()} era uma variável livre e o Z3 podia escolher {@code foo() = -100}.
 *
 * <p>Como funciona (um "resumo" do método):
 * <ol>
 *   <li>Acha o método que a chamada executa de verdade. Se puder ser mais de um (sobrescrita em
 *       subclasse), desiste;</li>
 *   <li>lista <b>todos</b> os caminhos do início do método até cada {@code return}, com laços até k
 *       voltas ({@link EnumeradorDeCaminhos});</li>
 *   <li>executa cada caminho simbolicamente ({@link ExecutorDeCaminho}), com os argumentos da
 *       chamada nos parâmetros, e anota as condições do caminho e o valor devolvido;</li>
 *   <li>junta tudo num "se-então-senão" do Z3: {@code ite(cond1, ret1, ite(cond2, ret2, ret3))}.
 *       Em Python: {@code If(c1, r1, If(c2, r2, r3))}.</li>
 * </ol>
 *
 * <p><b>Soundness:</b> se alguma coisa sair do previsto (caminho cortado pelo k, caminhos demais,
 * recursão, método sem código, valor que não sabemos representar), devolve {@code null} e quem
 * chamou usa a variável livre de sempre. Condições aproximadas dentro do método deixam o resultado
 * {@code APROXIMADO}, nunca mais restrito do que o programa.
 */
final class ResumidorDeMetodos {

    private static final Logger LOG = LoggerFactory.getLogger(ResumidorDeMetodos.class);

    /** Caminhos no máximo por método resumido (mais que isso: desiste). */
    static final int MAXIMO_DE_CAMINHOS = 32;
    /** Chamadas aninhadas no máximo (foo chama bar que chama baz...). */
    static final int PROFUNDIDADE_MAXIMA = 3;

    private final int k;
    private final Function<SootMethod, UnitGraph> grafoDe;
    /** Métodos sendo resumidos agora (para não entrar em recursão). */
    private final Deque<SootMethod> pilha = new ArrayDeque<>();

    /**
     * @param k      voltas máximas em cada laço do método chamado (o mesmo k da análise)
     * @param grafoDe grafo de controle de um método (o analisador guarda os grafos já feitos)
     */
    ResumidorDeMetodos(int k, Function<SootMethod, UnitGraph> grafoDe) {
        this.k = k;
        this.grafoDe = grafoDe;
    }

    /**
     * Valor de retorno da chamada, ou {@code null} se não der para resumir (aí vale a variável livre).
     *
     * @param argumentos valores dos argumentos, já avaliados no estado de quem chama
     * @param estado     estado de quem chama: os campos já conhecidos valem também dentro do método
     */
    Valor resumir(InvokeExpr chamada, List<Valor> argumentos, EstadoSimbolico estado,
                  Context ctx, TabelaDeVariaveis tabela) {
        SootMethod alvo = alvoUnico(chamada);
        if (alvo == null || !ehRepresentavel(alvo.getReturnType()) || pilha.contains(alvo)
                || pilha.size() >= PROFUNDIDADE_MAXIMA) {
            return null;
        }
        pilha.push(alvo);
        try {
            return resumirMetodo(alvo, argumentos, estado, ctx, tabela);
        } catch (RuntimeException e) {
            // Ex.: o Soot não consegue montar o corpo do método. Fica a variável livre (sound).
            LOG.debug("Não deu para resumir {}: {}", alvo, e.getMessage());
            return null;
        } finally {
            pilha.pop();
        }
    }

    private Valor resumirMetodo(SootMethod alvo, List<Valor> argumentos, EstadoSimbolico estado,
                                Context ctx, TabelaDeVariaveis tabela) {
        UnitGraph grafo = grafoDe.apply(alvo);
        List<List<Unit>> caminhos = new ArrayList<>();
        for (Unit fim : grafo.getTails()) {
            if (!(fim instanceof ReturnStmt)) {
                continue; // throw: esse caminho não devolve valor (quem chamou nem continua)
            }
            EnumeradorDeCaminhos.Caminhos c = new EnumeradorDeCaminhos(grafo, k, MAXIMO_DE_CAMINHOS)
                    .enumerar(List.of(fim));
            if (!c.completo()) {
                return null; // laço com mais de k voltas ou caminhos demais: não sabemos todos os retornos
            }
            caminhos.addAll(c.caminhos());
        }
        if (caminhos.isEmpty() || caminhos.size() > MAXIMO_DE_CAMINHOS) {
            return null;
        }
        List<BoolExpr> condicoes = new ArrayList<>();
        List<Valor> retornos = new ArrayList<>();
        Set<String> aproximacoes = new HashSet<>();
        String nome = alvo.getDeclaringClass().getShortName() + "." + alvo.getName() + "()";
        for (List<Unit> caminho : caminhos) {
            ExecutorDeCaminho executor = new ExecutorDeCaminho(ctx, tabela, this);
            ExecutorDeCaminho.Resultado r = executor.executar(alvo, grafo, caminho, argumentos,
                    estado.copiaDosCampos());
            Valor retorno = r.retorno() == null ? null
                    : new AvaliadorDeExpressoes(ctx, tabela, this).coagir(r.retorno(), alvo.getReturnType());
            if (!mesmoTipo(retorno, alvo.getReturnType())) {
                return null; // ex.: o valor devolvido é um double ou algo desconhecido
            }
            condicoes.add(ctx.mkAnd(r.condicoes().stream().map(CondicaoTraduzida::formula).toArray(BoolExpr[]::new)));
            retornos.add(retorno);
            aproximacoes.addAll(retorno.aproximacoes());
            r.condicoes().stream().filter(c -> c.situacao() != Situacao.EXATA)
                    .forEach(c -> aproximacoes.add("em " + nome + ": " + c.motivo()));
            r.lacunas().forEach(l -> aproximacoes.add("em " + nome + ": " + l));
        }
        LOG.debug("Retorno de {} resumido em {} caminho(s)", nome, caminhos.size());
        return juntar(ctx, condicoes, retornos, Set.copyOf(aproximacoes), alvo.getReturnType());
    }

    /**
     * {@code ite(c1, r1, ite(c2, r2, r3))}: o último caminho é o "senão". Isso vale porque a lista
     * tem <b>todos</b> os caminhos que terminam em {@code return}: se nenhum dos outros foi seguido,
     * foi o último.
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private static Valor juntar(Context ctx, List<BoolExpr> condicoes, List<Valor> retornos,
                                Set<String> aproximacoes, Type tipo) {
        int ultimo = retornos.size() - 1;
        Expr resultado = expr(retornos.get(ultimo));
        for (int i = ultimo - 1; i >= 0; i--) {
            resultado = ctx.mkITE(condicoes.get(i), expr(retornos.get(i)), resultado);
        }
        resultado = resultado.simplify(); // ex.: ite(true, 42, ...) → 42
        if (tipo instanceof BooleanType) {
            return new Booleano((BoolExpr) resultado, aproximacoes);
        }
        if (AvaliadorDeExpressoes.ehTexto(tipo)) {
            return new Texto((Expr) resultado, aproximacoes);
        }
        return new Inteiro((IntExpr) resultado, tipo, aproximacoes);
    }

    private static Expr<? extends Sort> expr(Valor v) {
        if (v instanceof Inteiro i) {
            return i.expr();
        } else if (v instanceof Booleano b) {
            return b.expr();
        }
        return ((Texto) v).expr();
    }

    /** Inteiros, booleanos e textos: os tipos que viram expressão no Z3. */
    private static boolean ehRepresentavel(Type tipo) {
        return AvaliadorDeExpressoes.ehInteiro(tipo) || tipo instanceof BooleanType || AvaliadorDeExpressoes.ehTexto(tipo);
    }

    private static boolean mesmoTipo(Valor v, Type tipo) {
        if (AvaliadorDeExpressoes.ehInteiro(tipo)) {
            return v instanceof Inteiro;
        } else if (tipo instanceof BooleanType) {
            return v instanceof Booleano;
        }
        return v instanceof Texto;
    }

    /**
     * O único método que a chamada pode executar, se ele tiver código no app; senão {@code null}.
     *
     * <ul>
     *   <li>{@code staticinvoke} e {@code specialinvoke} (métodos estáticos, privados, construtores,
     *       {@code super.m()}): o alvo é o próprio método da assinatura;</li>
     *   <li>{@code virtualinvoke} e {@code interfaceinvoke}: uma subclasse pode sobrescrever o
     *       método. A {@code FastHierarchy} do Soot lista as implementações possíveis para o tipo
     *       da variável (como perguntar "quais classes herdam daqui e redefinem m?"). Só seguimos
     *       se houver exatamente uma.</li>
     * </ul>
     */
    static SootMethod alvoUnico(InvokeExpr chamada) {
        try {
            // Primeiro procura o método na própria classe da assinatura (o caso comum); só se ele for
            // herdado é que pedimos ao Soot para resolver subindo pelas superclasses.
            SootMethod declarado = chamada.getMethodRef().getDeclaringClass()
                    .getMethodUnsafe(chamada.getMethodRef().getSubSignature());
            if (declarado == null) {
                declarado = chamada.getMethod();
            }
            SootMethod alvo = declarado;
            if (!(chamada instanceof StaticInvokeExpr) && !(chamada instanceof SpecialInvokeExpr)) {
                if (!(chamada instanceof InstanceInvokeExpr inst) || !(inst.getBase().getType() instanceof RefType t)) {
                    return null;
                }
                SootClass tipoDaBase = t.getSootClass();
                Set<SootMethod> possiveis = Scene.v().getOrMakeFastHierarchy().resolveAbstractDispatch(tipoDaBase, declarado);
                if (possiveis.size() != 1) {
                    return null;
                }
                alvo = possiveis.iterator().next();
            }
            boolean temCodigo = alvo.isConcrete() && !alvo.isPhantom()
                    && (alvo.hasActiveBody() || alvo.getDeclaringClass().isApplicationClass());
            return temCodigo ? alvo : null;
        } catch (RuntimeException e) {
            // Classe fantasma, assinatura que não resolve etc.: fica a variável livre (sound).
            LOG.debug("Não deu para achar o alvo de {}: {}", chamada, e.getMessage());
            return null;
        }
    }
}
