package br.ufpe.cin.flowz3.condicoes;

import br.ufpe.cin.flowz3.z3.ResultadoZ3;
import br.ufpe.cin.flowz3.z3.Veredito;
import br.ufpe.cin.flowz3.z3.VerificadorZ3;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import soot.BooleanType;
import soot.IntType;
import soot.Local;
import soot.RefType;
import soot.Type;
import soot.jimple.IntConstant;
import soot.jimple.Jimple;
import soot.jimple.StringConstant;
import soot.jimple.Stmt;
import soot.toolkits.graph.BriefUnitGraph;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Testes da F1.5: condições sobre {@code String} (teoria de strings do Z3) e {@code boolean}.
 * Cada teste monta um método Jimple pequeno e confere fórmula e veredito.
 */
class TradutorDeTextosEBooleanosTest {

    private static final Type STRING = RefType.v("java.lang.String");
    private static final Type BOOLEAN = BooleanType.v();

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

    private FormulaDoCaminho formulaPara(MetodoDeTeste m, Stmt alvo) {
        List<CondicaoDeControle> condicoes =
                new DependenciaDeControle(m.corpo, new BriefUnitGraph(m.corpo)).condicoesPara(alvo);
        return tradutor.traduzir(new CondicoesDoFluxo(null, condicoes, List.of()));
    }

    private ResultadoZ3 verificar(FormulaDoCaminho f) {
        return verificador.verificar(f.paraOZ3());
    }

    /** {@code z = cupom.<metodo>(arg); if z == 0 goto FIM} — o alvo exige z verdadeiro. */
    private Stmt exigirVerdadeiro(MetodoDeTeste m, Local cupom, String metodo, String arg, Stmt fim) {
        Local z = m.local("$z" + m.corpo.getLocalCount(), BOOLEAN);
        m.add(m.atribuir(z, m.chamarString(cupom, metodo, List.of(STRING), BOOLEAN, StringConstant.v(arg))));
        return m.add(m.se(j.newEqExpr(z, IntConstant.v(0)), fim));
    }

    /** {@code n = cupom.length(); if n != valor goto FIM} — o alvo exige length == valor. */
    private void exigirTamanho(MetodoDeTeste m, Local cupom, int valor, Stmt fim) {
        Local n = m.local("$i" + m.corpo.getLocalCount(), IntType.v());
        m.add(m.atribuir(n, m.chamarString(cupom, "length", List.of(), IntType.v())));
        m.add(m.se(j.newNeExpr(n, IntConstant.v(valor)), fim));
    }

    /** O fluxo A do app02: length == 6 e startsWith("VIP") → SAT com um texto que serve. */
    @Test
    void tamanhoEPrefixoSat() {
        MetodoDeTeste m = new MetodoDeTeste();
        Local cupom = m.lerCampo("cupom", STRING);
        Stmt fim = m.retornar();
        exigirTamanho(m, cupom, 6, fim);
        exigirVerdadeiro(m, cupom, "startsWith", "VIP", fim);
        Stmt alvo = m.add(m.nop());
        m.add(fim);

        FormulaDoCaminho f = formulaPara(m, alvo);
        assertTrue(f.condicoes().stream().allMatch(c -> c.situacao() == Situacao.EXATA), f.condicoes().toString());
        ResultadoZ3 r = verificar(f);
        assertEquals(Veredito.SAT, r.veredito());
        String valor = r.modelo().get("cupom");
        assertEquals(6, valor.length(), "modelo: " + valor);
        assertTrue(valor.startsWith("VIP"), "modelo: " + valor);
    }

    /** O fluxo B do app02: equals("A") e length == 3 → UNSAT. */
    @Test
    void igualdadeETamanhoContraditoriosUnsat() {
        MetodoDeTeste m = new MetodoDeTeste();
        Local cupom = m.lerCampo("cupom", STRING);
        Stmt fim = m.retornar();
        exigirVerdadeiro(m, cupom, "equals", "A", fim);
        exigirTamanho(m, cupom, 3, fim);
        Stmt alvo = m.add(m.nop());
        m.add(fim);

        assertEquals(Veredito.UNSAT, verificar(formulaPara(m, alvo)).veredito());
    }

    /** contains("X") e endsWith("Y") juntos são possíveis; o modelo respeita os dois. */
    @Test
    void containsEEndsWith() {
        MetodoDeTeste m = new MetodoDeTeste();
        Local s = m.lerCampo("s", STRING);
        Stmt fim = m.retornar();
        exigirVerdadeiro(m, s, "contains", "X", fim);
        exigirVerdadeiro(m, s, "endsWith", "Y", fim);
        Stmt alvo = m.add(m.nop());
        m.add(fim);

        ResultadoZ3 r = verificar(formulaPara(m, alvo));
        assertEquals(Veredito.SAT, r.veredito());
        assertTrue(r.modelo().get("s").contains("X") && r.modelo().get("s").endsWith("Y"), r.modelo().toString());
    }

    /** isEmpty() e startsWith("A") ao mesmo tempo é impossível. */
    @Test
    void vazioComPrefixoUnsat() {
        MetodoDeTeste m = new MetodoDeTeste();
        Local s = m.lerCampo("s", STRING);
        Local vazio = m.local("$z1", BOOLEAN);
        Stmt fim = m.retornar();
        m.add(m.atribuir(vazio, m.chamarString(s, "isEmpty", List.of(), BOOLEAN)));
        m.add(m.se(j.newEqExpr(vazio, IntConstant.v(0)), fim));
        exigirVerdadeiro(m, s, "startsWith", "A", fim);
        Stmt alvo = m.add(m.nop());
        m.add(fim);

        assertEquals(Veredito.UNSAT, verificar(formulaPara(m, alvo)).veredito());
    }

    /** Flag local: {@code liberado = vip; if (vip && !liberado)} → UNSAT. Campo booleano é exato. */
    @Test
    void flagCopiadaContraditoria() {
        MetodoDeTeste m = new MetodoDeTeste();
        Local vip = m.lerCampo("vip", BOOLEAN);
        Local liberado = m.local("liberado", BOOLEAN);
        Stmt fim = m.retornar();
        m.add(m.atribuir(liberado, vip));
        m.add(m.se(j.newEqExpr(vip, IntConstant.v(0)), fim));       // precisa vip
        m.add(m.se(j.newNeExpr(liberado, IntConstant.v(0)), fim));  // precisa !liberado
        Stmt alvo = m.add(m.nop());
        m.add(fim);

        FormulaDoCaminho f = formulaPara(m, alvo);
        assertEquals(List.of("(not (= vip false))", "(not (not (= vip false)))"),
                f.condicoes().stream().map(CondicaoTraduzida::smt).toList());
        assertEquals(Veredito.UNSAT, verificar(f).veredito());
    }

    /** {@code z = a & b} (operador sem curto-circuito) vira {@code And(a, b)}. */
    @Test
    void operadorEBooleano() {
        MetodoDeTeste m = new MetodoDeTeste();
        Local a = m.lerCampo("a", BOOLEAN);
        Local b = m.lerCampo("b", BOOLEAN);
        Local z = m.local("$z9", BOOLEAN);
        Stmt fim = m.retornar();
        m.add(m.atribuir(z, j.newAndExpr(a, b)));
        m.add(m.se(j.newEqExpr(z, IntConstant.v(0)), fim));  // precisa a & b
        m.add(m.se(j.newNeExpr(a, IntConstant.v(0)), fim));  // precisa !a
        Stmt alvo = m.add(m.nop());
        m.add(fim);

        assertEquals(Veredito.UNSAT, verificar(formulaPara(m, alvo)).veredito());
    }

    /** {@code equalsIgnoreCase} não é modelado: variável livre aproximada (nunca false). */
    @Test
    void metodoDeStringNaoModeladoEhAproximado() {
        MetodoDeTeste m = new MetodoDeTeste();
        Local s = m.lerCampo("s", STRING);
        Stmt fim = m.retornar();
        exigirVerdadeiro(m, s, "equalsIgnoreCase", "a", fim);
        Stmt alvo = m.add(m.nop());
        m.add(fim);

        FormulaDoCaminho f = formulaPara(m, alvo);
        assertEquals(Situacao.APROXIMADA, f.condicoes().get(0).situacao());
        assertTrue(f.condicoes().get(0).motivo().contains("equalsIgnoreCase"));
        assertEquals(Veredito.SAT, verificar(f).veredito());
    }
}
