package br.ufpe.cin.flowz3.condicoes;

import br.ufpe.cin.flowz3.z3.ResultadoZ3;
import br.ufpe.cin.flowz3.z3.Veredito;
import br.ufpe.cin.flowz3.z3.VerificadorZ3;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import soot.DoubleType;
import soot.IntType;
import soot.Local;
import soot.LongType;
import soot.RefType;
import soot.jimple.DoubleConstant;
import soot.jimple.IntConstant;
import soot.jimple.Jimple;
import soot.jimple.LongConstant;
import soot.jimple.NullConstant;
import soot.jimple.Stmt;
import soot.toolkits.graph.BriefUnitGraph;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Testes do {@link TradutorDeCondicoes}: Jimple montado à mão → fórmula do Z3 → veredito.
 */
class TradutorDeCondicoesTest {

    private final Jimple j = Jimple.v();
    private VerificadorZ3 verificador;
    private TradutorDeCondicoes tradutor;

    @BeforeEach
    void criar() {
        verificador = new VerificadorZ3(5000);
        tradutor = new TradutorDeCondicoes(verificador.contexto(), BriefUnitGraph::new);
    }

    @AfterEach
    void fechar() {
        verificador.close();
    }

    /** Traduz as condições que guardam {@code alvo} (usando a F1.2) e devolve a fórmula. */
    private FormulaDoCaminho formulaPara(MetodoDeTeste m, Stmt alvo) {
        List<CondicaoDeControle> condicoes =
                new DependenciaDeControle(m.corpo, new BriefUnitGraph(m.corpo)).condicoesPara(alvo);
        return tradutor.traduzir(new CondicoesDoFluxo(null, condicoes, List.of()));
    }

    private ResultadoZ3 verificar(FormulaDoCaminho f) {
        return verificador.verificar(f.paraOZ3());
    }

    private static List<String> smts(FormulaDoCaminho f) {
        return f.condicoes().stream().map(CondicaoTraduzida::smt).toList();
    }

    /** O formato do app01, sobre o parâmetro i0: A é impossível, B é possível. */
    @Test
    void ifsAninhadosSobreOMesmoValor() {
        MetodoDeTeste m = new MetodoDeTeste();
        Stmt fim = m.retornar();
        Stmt b = m.nop();
        m.add(m.seMenorOuIgual(10, fim));
        m.add(m.seMaiorOuIgual(5, b));
        Stmt a = m.add(m.nop());
        m.add(b);
        m.add(fim);

        FormulaDoCaminho deA = formulaPara(m, a);
        assertEquals(List.of("(not (<= i0 10))", "(not (>= i0 5))"), smts(deA));
        assertTrue(deA.condicoes().stream().allMatch(c -> c.situacao() == Situacao.EXATA));
        assertEquals(Map.of("i0", "parâmetro 0"), deA.variaveis());
        assertEquals(Veredito.UNSAT, verificar(deA).veredito());

        ResultadoZ3 deB = verificar(formulaPara(m, b));
        assertEquals(Veredito.SAT, deB.veredito());
        assertTrue(Integer.parseInt(deB.modelo().get("i0")) > 10);
    }

    /** Constantes e cópias são seguidas até o valor: {@code k = 5; c = k; if i0 <= c}. */
    @Test
    void constanteECopia() {
        MetodoDeTeste m = new MetodoDeTeste();
        Local k = m.local("$i1", IntType.v());
        Local c = m.local("$i2", IntType.v());
        Stmt fim = m.retornar();
        m.add(m.atribuir(k, IntConstant.v(5)));
        m.add(m.atribuir(c, k));
        m.add(m.se(j.newLeExpr(m.i0, c), fim));
        Stmt alvo = m.add(m.nop());
        m.add(fim);

        assertEquals(List.of("(not (<= i0 5))"), smts(formulaPara(m, alvo)));
    }

    /**
     * Soundiness: {@code q = i0 * i0; if (q < 0)} é possível em Java por overflow
     * (i0 = 46341). Traduzir a multiplicação no inteiro do Z3 daria um UNSAT falso.
     */
    @Test
    void aritmeticaViraVariavelLivreAproximada() {
        MetodoDeTeste m = new MetodoDeTeste();
        Local q = m.local("q", IntType.v());
        Stmt fim = m.retornar();
        m.add(m.atribuir(q, j.newMulExpr(m.i0, m.i0)));
        m.add(m.se(j.newGeExpr(q, IntConstant.v(0)), fim));
        Stmt alvo = m.add(m.nop());
        m.add(fim);

        FormulaDoCaminho f = formulaPara(m, alvo);
        assertEquals(Situacao.APROXIMADA, f.condicoes().get(0).situacao());
        assertEquals(Veredito.SAT, verificar(f).veredito());
    }

    /** {@code long}: {@code l = (long) i0; b = cmp l, 10L; if b <= 0} equivale a {@code i0 <= 10}. */
    @Test
    void comparacaoDeLong() {
        MetodoDeTeste m = new MetodoDeTeste();
        Local l = m.local("$l1", LongType.v());
        Local b = m.local("$b2", soot.ByteType.v());
        Stmt fim = m.retornar();
        m.add(m.atribuir(l, j.newCastExpr(m.i0, LongType.v())));
        m.add(m.atribuir(b, j.newCmpExpr(l, LongConstant.v(10))));
        m.add(m.se(j.newLeExpr(b, IntConstant.v(0)), fim));
        Stmt alvo = m.add(m.nop());
        m.add(fim);

        FormulaDoCaminho f = formulaPara(m, alvo);
        assertEquals(List.of("(not (<= i0 10))"), smts(f));
        assertEquals(Situacao.EXATA, f.condicoes().get(0).situacao());
    }

    /** {@code if r == null}: não é inteiro → variável booleana livre, nunca false. */
    @Test
    void referenciaNaoETraduzida() {
        MetodoDeTeste m = new MetodoDeTeste();
        Local r = m.local("$r1", RefType.v("java.lang.Object"));
        Stmt fim = m.retornar();
        m.add(m.atribuir(r, NullConstant.v()));
        m.add(m.se(j.newEqExpr(r, NullConstant.v()), fim));
        Stmt alvo = m.add(m.nop());
        m.add(fim);

        FormulaDoCaminho f = formulaPara(m, alvo);
        assertEquals(1, f.naoTraduzidas().size());
        assertNotEquals(Veredito.UNSAT, verificar(f).veredito());
    }

    /** {@code double}: {@code b = cmpg d, 0.5; if b <= 0} → não traduzida. */
    @Test
    void comparacaoDeDoubleNaoETraduzida() {
        MetodoDeTeste m = new MetodoDeTeste();
        Local d = m.local("$d1", DoubleType.v());
        Local b = m.local("$b2", soot.ByteType.v());
        Stmt fim = m.retornar();
        m.add(m.atribuir(d, j.newCastExpr(m.i0, DoubleType.v())));
        m.add(m.atribuir(b, j.newCmpgExpr(d, DoubleConstant.v(0.5))));
        m.add(m.se(j.newLeExpr(b, IntConstant.v(0)), fim));
        Stmt alvo = m.add(m.nop());
        m.add(fim);

        FormulaDoCaminho f = formulaPara(m, alvo);
        assertEquals(Situacao.NAO_TRADUZIDA, f.condicoes().get(0).situacao());
        assertTrue(f.condicoes().get(0).motivo().contains("float/double"));
        assertEquals(Veredito.SAT, verificar(f).veredito());
    }

    /**
     * Valor definido dentro de um laço: cada uso ganha sua variável, para não "amarrar" valores
     * de voltas diferentes do laço (o que poderia gerar um UNSAT falso).
     */
    @Test
    void valorDefinidoEmLacoNaoEhCompartilhado() {
        MetodoDeTeste m = new MetodoDeTeste();
        Local x = m.local("x", IntType.v());
        Stmt fim = m.retornar();
        Stmt topo = m.add(m.atribuir(x, j.newAddExpr(m.i0, IntConstant.v(1))));
        m.add(m.se(j.newLeExpr(x, IntConstant.v(10)), topo)); // repete enquanto x <= 10
        m.add(m.se(j.newGeExpr(x, IntConstant.v(5)), fim));
        Stmt alvo = m.add(m.nop());
        m.add(fim);

        FormulaDoCaminho f = formulaPara(m, alvo);
        // A F1.2 só garante a segunda condição (a primeira é a saída do laço);
        // a variável de x é marcada como definida em laço.
        assertTrue(f.condicoes().stream().allMatch(c -> c.situacao() == Situacao.APROXIMADA));
        assertEquals(Veredito.SAT, verificar(f).veredito());
    }
}
