package br.ufpe.cin.flowz3.z3;

import com.microsoft.z3.BoolExpr;
import com.microsoft.z3.Context;
import com.microsoft.z3.Expr;
import com.microsoft.z3.FuncDecl;
import com.microsoft.z3.Model;
import com.microsoft.z3.Params;
import com.microsoft.z3.Solver;
import com.microsoft.z3.Status;
import com.microsoft.z3.Z3Exception;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Pergunta ao Z3 se uma conjunção de condições é satisfazível.
 *
 * <p>Uso típico (equivalente em Python com o pacote {@code z3-solver} entre comentários):
 * <pre>{@code
 * try (VerificadorZ3 v = new VerificadorZ3(5000)) {
 *     Context ctx = v.contexto();
 *     IntExpr x = ctx.mkIntConst("x");                 // x = Int('x')
 *     BoolExpr c = ctx.mkGt(x, ctx.mkInt(10));          // c = x > 10
 *     ResultadoZ3 r = v.verificar(List.of(c));          // s = Solver(); s.add(c); s.check()
 * }
 * }</pre>
 *
 * <p>A classe é {@link AutoCloseable} porque o {@link Context} do Z3 guarda memória nativa (C++),
 * que o coletor de lixo do Java não libera sozinho. O {@code try (...)} acima funciona como o
 * {@code with} do Python: fecha o contexto ao sair do bloco.
 */
public final class VerificadorZ3 implements AutoCloseable {

    private static final Logger LOG = LoggerFactory.getLogger(VerificadorZ3.class);

    /** Contexto do Z3: "fábrica" de todas as expressões. Expressões de contextos diferentes não se misturam. */
    private final Context ctx;

    private final int timeoutMs;

    /**
     * Cria um verificador com o seu próprio contexto do Z3.
     *
     * @param timeoutMs tempo máximo de cada consulta, em milissegundos; ao estourar o veredito é UNKNOWN
     */
    public VerificadorZ3(int timeoutMs) {
        if (timeoutMs <= 0) {
            throw new IllegalArgumentException("timeout deve ser positivo: " + timeoutMs);
        }
        this.ctx = new Context();
        this.timeoutMs = timeoutMs;
    }

    /**
     * Devolve o contexto do Z3, usado para construir as expressões que serão verificadas.
     */
    public Context contexto() {
        return ctx;
    }

    /**
     * Verifica se todas as condições podem ser verdadeiras ao mesmo tempo.
     *
     * <p>Uma lista vazia é SAT (nenhuma restrição). Erros do Z3 viram UNKNOWN com o motivo,
     * nunca somem em silêncio (ver REGRAS.md).
     *
     * @param condicoes condições do caminho, combinadas com "e" lógico
     * @return veredito, modelo (se SAT) e motivo (se UNKNOWN)
     */
    public ResultadoZ3 verificar(List<BoolExpr> condicoes) {
        try {
            Solver solver = criarSolver();
            // solver.add(...) acumula as restrições, como s.add(...) no z3 do Python.
            solver.add(condicoes.toArray(new BoolExpr[0]));
            Status status = solver.check();
            return switch (status) {
                case SATISFIABLE -> new ResultadoZ3(Veredito.SAT, lerModelo(solver.getModel()), "");
                case UNSATISFIABLE -> new ResultadoZ3(Veredito.UNSAT, Map.of(), "");
                // getReasonUnknown() diz por que o Z3 desistiu: "timeout", "canceled", "incomplete"...
                case UNKNOWN -> new ResultadoZ3(Veredito.UNKNOWN, Map.of(), solver.getReasonUnknown());
            };
        } catch (Z3Exception e) {
            LOG.warn("Erro do Z3 ao verificar condições: {}", e.getMessage());
            return new ResultadoZ3(Veredito.UNKNOWN, Map.of(), "erro do Z3: " + e.getMessage());
        }
    }

    /** Cria um solver com o timeout configurado (parâmetro "timeout" do Z3, em ms). */
    private Solver criarSolver() {
        Solver solver = ctx.mkSolver();
        Params params = ctx.mkParams();
        params.add("timeout", timeoutMs);
        solver.setParameters(params);
        return solver;
    }

    /**
     * Converte o modelo do Z3 num mapa nome → valor, ordenado por nome para a saída ser estável.
     * Em Python seria {@code {str(d): str(m[d]) for d in m.decls()}}.
     */
    private static Map<String, String> lerModelo(Model modelo) {
        Map<String, String> valores = new TreeMap<>();
        // getConstDecls(): as "constantes" do modelo, isto é, as variáveis livres das fórmulas.
        for (FuncDecl<?> decl : modelo.getConstDecls()) {
            Expr<?> valor = modelo.getConstInterp(decl);
            // Textos: getString() devolve o conteúdo sem as aspas do formato SMT ("VIP000", não "\"VIP000\"").
            valores.put(decl.getName().toString(), valor.isString() ? valor.getString() : valor.toString());
        }
        return valores;
    }

    /** Libera a memória nativa do Z3. */
    @Override
    public void close() {
        ctx.close();
    }
}
