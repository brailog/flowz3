package br.ufpe.cin.flowz3.condicoes;

import br.ufpe.cin.flowz3.condicoes.AnalisadorDeFluxo.ResultadoDaAnalise;
import br.ufpe.cin.flowz3.flowdroid.FluxoTaint;
import br.ufpe.cin.flowz3.flowdroid.PontoNoCodigo;
import br.ufpe.cin.flowz3.z3.Veredito;
import br.ufpe.cin.flowz3.z3.VerificadorZ3;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import soot.BooleanType;
import soot.DoubleType;
import soot.IntType;
import soot.Local;
import soot.RefType;
import soot.Type;
import soot.Unit;
import soot.jimple.DoubleConstant;
import soot.jimple.IntConstant;
import soot.jimple.Jimple;
import soot.jimple.StringConstant;
import soot.jimple.Stmt;
import soot.toolkits.graph.BriefUnitGraph;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Testes da execução simbólica (F1.3 a F1.7) com métodos Jimple montados à mão.
 *
 * <p>Em cada teste, um {@code nop} no início faz o papel do source e outro {@code nop} o do sink;
 * o "caminho do FlowDroid" é {@code [source, sink]}. O {@link AnalisadorDeFluxo} enumera os
 * caminhos de execução entre eles, executa cada um e decide o veredito.
 */
class AnalisadorDeFluxoTest {

    private static final Type STRING = RefType.v("java.lang.String");
    private final Jimple j = Jimple.v();
    private VerificadorZ3 z3;

    @BeforeEach
    void criar() {
        z3 = new VerificadorZ3(5000);
    }

    @AfterEach
    void fechar() {
        z3.close();
    }

    private ResultadoDaAnalise analisar(int k, List<List<PontoNoCodigo>> caminhos) {
        PontoNoCodigo source = caminhos.get(0).get(0);
        List<PontoNoCodigo> primeiro = caminhos.get(0);
        PontoNoCodigo sink = primeiro.get(primeiro.size() - 1);
        return new AnalisadorDeFluxo(z3, k, BriefUnitGraph::new).analisar(new FluxoTaint(1, source, sink, caminhos));
    }

    /** Fluxo de um único caminho de dados {@code [source, sink]} no mesmo método. */
    private ResultadoDaAnalise analisar(MetodoDeTeste m, Stmt source, Stmt sink, int k) {
        return analisar(k, List.of(List.of(new PontoNoCodigo(m.metodo, source), new PontoNoCodigo(m.metodo, sink))));
    }

    /** Método com o source já como primeiro comando depois do parâmetro. */
    private static MetodoDeTeste comSource(Stmt[] source) {
        MetodoDeTeste m = new MetodoDeTeste();
        source[0] = m.add(m.nop());
        return m;
    }

    /**
     * Main sintético do FlowDroid: {@code c = 0; if c == 0 goto fim; sink}. Lido ao pé da letra, o
     * sink seria inalcançável (UNSAT); mas o {@code if} é só uma escolha do Android, então o
     * caminho tem de continuar possível.
     */
    @Test
    void ifDoMainSinteticoEhEscolhaLivre() {
        MetodoDeTeste m = new MetodoDeTeste(ExecutorDeCaminho.CLASSE_DO_MAIN_SINTETICO);
        Stmt source = m.add(m.nop());
        Local contador = m.local("$i9", IntType.v());
        m.add(m.atribuir(contador, IntConstant.v(0)));
        Stmt fim = m.retornar();
        m.add(m.se(j.newEqExpr(contador, IntConstant.v(0)), fim));
        Stmt sink = m.add(m.nop());
        m.add(fim);

        ResultadoDaAnalise r = analisar(m, source, sink, 1);
        assertEquals(Veredito.SAT, r.resultado().veredito(), "o ramo 'c != 0' do main sintético não é impossível");
        assertTrue(r.resultado().modelo().keySet().stream().anyMatch(n -> n.startsWith("escolha_do_android")),
                "a escolha aparece como variável livre: " + r.resultado().modelo());
    }

    /**
     * Item 5 (DroidBench SimpleUnreachable1): {@code x = 80 + foo(i0)}, com {@code foo} sempre
     * devolvendo 42. {@code if (x < 10) SINK} é impossível; {@code if (x >= 10) SINK}, possível.
     */
    @Test
    void retornoDeMetodoDoAppEntraNaConta() {
        MetodoDeTeste foo = MetodoDeTeste.funcao(IntType.v());
        foo.add(foo.devolver(IntConstant.v(42)));
        assertEquals(Veredito.UNSAT, comRetorno(foo, true));
        assertEquals(Veredito.SAT, comRetorno(foo, false));
    }

    /** Caminho {@code x = 80 + foo(i0); if (x < 10) SINK} (ou {@code x >= 10}, se {@code menor} for falso). */
    private Veredito comRetorno(MetodoDeTeste foo, boolean menor) {
        Stmt[] source = new Stmt[1];
        MetodoDeTeste m = comSource(source);
        Local r = m.local("$i5", IntType.v());
        Local x = m.local("x", IntType.v());
        m.add(m.atribuir(r, m.chamarFuncao(foo, m.i0)));
        m.add(m.atribuir(x, j.newAddExpr(IntConstant.v(80), r)));
        Stmt fim = m.retornar();
        m.add(m.se(menor ? j.newGeExpr(x, IntConstant.v(10)) : j.newLtExpr(x, IntConstant.v(10)), fim));
        Stmt sink = m.add(m.nop());
        m.add(fim);
        return analisar(m, source[0], sink, 1).resultado().veredito();
    }

    /**
     * Retorno com dois caminhos: {@code foo(p) { if (p <= 5) return 0; return 1; }}. Chamado com
     * {@code i0 > 5}, devolve 1, então {@code if (foo(i0) == 0) SINK} é impossível.
     */
    @Test
    void retornoComCondicaoDentroDoMetodo() {
        MetodoDeTeste foo = MetodoDeTeste.funcao(IntType.v());
        Stmt zero = foo.devolver(IntConstant.v(0));
        foo.add(foo.seMenorOuIgual(5, zero));
        foo.add(foo.devolver(IntConstant.v(1)));
        foo.add(zero);

        assertEquals(Veredito.UNSAT, chamaComMaiorQue5(foo, true));
        assertEquals(Veredito.SAT, chamaComMaiorQue5(foo, false), "sem o 'i0 > 5', foo pode devolver 0");
    }

    private Veredito chamaComMaiorQue5(MetodoDeTeste foo, boolean exigirMaiorQue5) {
        Stmt[] source = new Stmt[1];
        MetodoDeTeste m = comSource(source);
        Stmt fim = m.retornar();
        if (exigirMaiorQue5) {
            m.add(m.seMenorOuIgual(5, fim));
        }
        Local r = m.local("r", IntType.v());
        m.add(m.atribuir(r, m.chamarFuncao(foo, m.i0)));
        m.add(m.se(j.newNeExpr(r, IntConstant.v(0)), fim));
        Stmt sink = m.add(m.nop());
        m.add(fim);
        return analisar(m, source[0], sink, 1).resultado().veredito();
    }

    /** Recursão ({@code foo(p) = foo(p) + 1}) não é resumida: fica variável livre aproximada, nunca UNSAT. */
    @Test
    void recursaoNaoEhResumida() {
        MetodoDeTeste foo = MetodoDeTeste.funcao(IntType.v());
        Local interno = foo.local("$i1", IntType.v());
        foo.add(foo.atribuir(interno, foo.chamarFuncao(foo, foo.i0)));
        foo.add(foo.atribuir(interno, j.newAddExpr(interno, IntConstant.v(1))));
        foo.add(foo.devolver(interno));

        Stmt[] source = new Stmt[1];
        MetodoDeTeste m = comSource(source);
        Local r = m.local("r", IntType.v());
        m.add(m.atribuir(r, m.chamarFuncao(foo, m.i0)));
        Stmt fim = m.retornar();
        m.add(m.se(j.newNeExpr(r, IntConstant.v(5)), fim));
        Stmt sink = m.add(m.nop());
        m.add(fim);
        assertEquals(Veredito.UNKNOWN, analisar(m, source[0], sink, 1).resultado().veredito());
    }

    /** Item 5 (DroidBench UnreachableSink1): {@code switch (r.nextInt(10)) { case 21: SINK }} é impossível. */
    @Test
    void sorteioRespeitaALimite() {
        assertEquals(Veredito.UNSAT, sorteioIgualA(21));
        assertEquals(Veredito.SAT, sorteioIgualA(7));
        assertEquals(Veredito.UNSAT, sorteioIgualA(-1), "nextInt nunca devolve negativo");
    }

    private Veredito sorteioIgualA(int valor) {
        Stmt[] source = new Stmt[1];
        MetodoDeTeste m = comSource(source);
        Local aleatorio = m.local("aleatorio", RefType.v("java.util.Random"));
        Local r = m.local("r", IntType.v());
        m.add(m.atribuir(r, m.sortear(aleatorio, 10)));
        Stmt fim = m.retornar();
        m.add(m.se(j.newNeExpr(r, IntConstant.v(valor)), fim));
        Stmt sink = m.add(m.nop());
        m.add(fim);
        return analisar(m, source[0], sink, 1).resultado().veredito();
    }

    /** O formato do app01: A exige i0 > 10 e i0 < 5 (UNSAT); B só i0 > 10 (SAT). */
    @Test
    void ifsAninhados() {
        Stmt[] source = new Stmt[1];
        MetodoDeTeste m = comSource(source);
        Stmt fim = m.retornar();
        Stmt b = m.nop();
        m.add(m.seMenorOuIgual(10, fim));
        m.add(m.seMaiorOuIgual(5, b));
        Stmt a = m.add(m.nop());
        m.add(b);
        m.add(fim);

        ResultadoDaAnalise deA = analisar(m, source[0], a, 1);
        assertEquals(Veredito.UNSAT, deA.resultado().veredito());
        assertEquals(List.of(0, 1), deA.resultado().conflito(), "as duas condições se contradizem");
        assertEquals(List.of("(not (<= i0 10))", "(not (>= i0 5))"),
                deA.formula().condicoes().stream().map(CondicaoTraduzida::smt).toList());

        ResultadoDaAnalise deB = analisar(m, source[0], b, 1);
        assertEquals(Veredito.SAT, deB.resultado().veredito());
        assertTrue(Integer.parseInt(deB.resultado().modelo().get("i0")) > 10);
    }

    /**
     * {@code if (i0 <= 0 || i0 >= 10) { if (i0 < 1 || i0 > 9) {} else SINK }}: o || gera vários
     * caminhos; o sink exige 1 <= i0 <= 9, o que contradiz o || em <b>todos</b> eles → UNSAT.
     */
    @Test
    void ouComTodosOsCaminhosImpossiveis() {
        Stmt[] source = new Stmt[1];
        MetodoDeTeste m = comSource(source);
        Stmt fim = m.retornar();
        Stmt corpo = m.nop();
        m.add(m.seMenorOuIgual(0, corpo));                                       // i0 <= 0 ?
        m.add(m.se(j.newLtExpr(m.i0, IntConstant.v(10)), fim));                  // i0 < 10 → fora
        m.add(corpo);
        m.add(m.se(j.newLtExpr(m.i0, IntConstant.v(1)), fim));
        m.add(m.se(j.newGtExpr(m.i0, IntConstant.v(9)), fim));
        Stmt sink = m.add(m.nop());
        m.add(fim);

        ResultadoDaAnalise r = analisar(m, source[0], sink, 1);
        assertEquals(Veredito.UNSAT, r.resultado().veredito());
        assertEquals(2, r.caminhosAnalisados(), "um caminho por lado do ||");
        assertTrue(r.completo());
    }

    /** Só o || (sem contradição): SAT, e o modelo satisfaz um dos lados. */
    @Test
    void ouPossivelEhSat() {
        Stmt[] source = new Stmt[1];
        MetodoDeTeste m = comSource(source);
        Stmt fim = m.retornar();
        Stmt sink = m.nop();
        m.add(m.seMenorOuIgual(0, sink));
        m.add(m.se(j.newLtExpr(m.i0, IntConstant.v(10)), fim));
        m.add(sink);
        m.add(fim);

        ResultadoDaAnalise r = analisar(m, source[0], sink, 1);
        assertEquals(Veredito.SAT, r.resultado().veredito());
        int i0 = Integer.parseInt(r.resultado().modelo().get("i0"));
        assertTrue(i0 <= 0 || i0 >= 10, "i0 = " + i0);
    }

    /**
     * {@code t = 0; while (t < i0) t = t + 1; if (t == 3) SINK}: precisa de 3 voltas.
     * Com k = 1 o caminho é cortado → UNKNOWN (nunca UNSAT); com k = 3 → SAT com i0 = 3.
     */
    @Test
    void lacoDependeDeK() {
        Stmt[] source = new Stmt[1];
        MetodoDeTeste m = comSource(source);
        Local t = m.local("t", IntType.v());
        Stmt fim = m.retornar();
        Stmt fora = m.se(j.newNeExpr(t, IntConstant.v(3)), fim);
        m.add(m.atribuir(t, IntConstant.v(0)));
        Stmt teste = m.add(m.se(j.newGeExpr(t, m.i0), fora));
        m.add(m.atribuir(t, j.newAddExpr(t, IntConstant.v(1))));
        m.add(m.irPara(teste));
        m.add(fora);
        Stmt sink = m.add(m.nop());
        m.add(fim);

        ResultadoDaAnalise comK1 = analisar(m, source[0], sink, 1);
        assertEquals(Veredito.UNKNOWN, comK1.resultado().veredito());
        assertFalse(comK1.completo());

        ResultadoDaAnalise comK3 = analisar(m, source[0], sink, 3);
        assertEquals(Veredito.SAT, comK3.resultado().veredito());
        assertEquals("3", comK3.resultado().modelo().get("i0"));
    }

    /**
     * {@code y = i0 + 1; if (y < i0) SINK}: impossível em matemática, mas possível em Java por
     * overflow (i0 = 2147483647 → y = -2147483648). A soma é exata, com a "volta" do int.
     */
    @Test
    void somaComOverflowExato() {
        Stmt[] source = new Stmt[1];
        MetodoDeTeste m = comSource(source);
        Local y = m.local("y", IntType.v());
        Stmt fim = m.retornar();
        m.add(m.atribuir(y, j.newAddExpr(m.i0, IntConstant.v(1))));
        m.add(m.se(j.newGeExpr(y, m.i0), fim));
        Stmt sink = m.add(m.nop());
        m.add(fim);

        ResultadoDaAnalise r = analisar(m, source[0], sink, 1);
        assertEquals(Veredito.SAT, r.resultado().veredito());
        assertEquals(String.valueOf(Integer.MAX_VALUE), r.resultado().modelo().get("i0"));
    }

    /** {@code q = i0 * i0; if (q < 0)}: multiplicação entre variáveis é aproximada → UNKNOWN. */
    @Test
    void multiplicacaoEntreVariaveisEhAproximada() {
        Stmt[] source = new Stmt[1];
        MetodoDeTeste m = comSource(source);
        Local q = m.local("q", IntType.v());
        Stmt fim = m.retornar();
        m.add(m.atribuir(q, j.newMulExpr(m.i0, m.i0)));
        m.add(m.se(j.newGeExpr(q, IntConstant.v(0)), fim));
        Stmt sink = m.add(m.nop());
        m.add(fim);

        ResultadoDaAnalise r = analisar(m, source[0], sink, 1);
        assertEquals(Veredito.UNKNOWN, r.resultado().veredito());
        assertEquals(Situacao.APROXIMADA, r.formula().condicoes().get(0).situacao());
    }

    /** Dois caminhos de dados (como no app07): um impossível, outro possível → SAT. */
    @Test
    void doisCaminhosDeDadosBastaUmPossivel() {
        Stmt[] source = new Stmt[1];
        MetodoDeTeste m = comSource(source);
        Stmt fim = m.retornar();
        Stmt depois1 = m.nop();
        Stmt depois2 = m.nop();
        m.add(m.seMenorOuIgual(10, depois1));
        m.add(m.seMaiorOuIgual(5, depois1));
        Stmt passo1 = m.add(m.nop());                 // msg = id (impossível: i0 > 10 e i0 < 5)
        m.add(depois1);
        m.add(m.seMenorOuIgual(100, depois2));
        Stmt passo2 = m.add(m.nop());                 // msg = id (possível: i0 > 100)
        m.add(depois2);
        Stmt sink = m.add(m.nop());
        m.add(fim);
        PontoNoCodigo s = new PontoNoCodigo(m.metodo, source[0]);
        PontoNoCodigo k = new PontoNoCodigo(m.metodo, sink);

        ResultadoDaAnalise soImpossivel = analisar(1, List.of(List.of(s, new PontoNoCodigo(m.metodo, passo1), k)));
        assertEquals(Veredito.UNSAT, soImpossivel.resultado().veredito());

        ResultadoDaAnalise ambos = analisar(1, List.of(
                List.of(s, new PontoNoCodigo(m.metodo, passo1), k),
                List.of(s, new PontoNoCodigo(m.metodo, passo2), k)));
        assertEquals(Veredito.SAT, ambos.resultado().veredito());
        assertTrue(Integer.parseInt(ambos.resultado().modelo().get("i0")) > 100);
    }

    /**
     * Interprocedural (como no app04): o chamador exige i0 > 0 e chama o auxiliar com i0; o
     * auxiliar exige o parâmetro < 0 → UNSAT. Com "parâmetro > 100" no auxiliar → SAT.
     */
    @Test
    void parametroLigadoAoArgumentoDoChamador() {
        assertEquals(Veredito.UNSAT, interprocedural(true));
        assertEquals(Veredito.SAT, interprocedural(false));
    }

    /** Monta chamador + auxiliar; o auxiliar exige parâmetro < 0 ou, se não, > 100. */
    private Veredito interprocedural(boolean exigeNegativo) {
        MetodoDeTeste auxiliar = new MetodoDeTeste();
        Stmt fimAux = auxiliar.retornar();
        soot.jimple.ConditionExpr cond = exigeNegativo
                ? j.newGeExpr(auxiliar.i0, IntConstant.v(0))            // if i0 >= 0 → fora: exige < 0
                : j.newLeExpr(auxiliar.i0, IntConstant.v(100));         // if i0 <= 100 → fora: exige > 100
        auxiliar.add(auxiliar.se(cond, fimAux));
        Stmt sink = auxiliar.add(auxiliar.nop());
        auxiliar.add(fimAux);

        MetodoDeTeste chamador = new MetodoDeTeste();
        Stmt source = chamador.add(chamador.nop());
        Stmt fim = chamador.retornar();
        chamador.add(chamador.seMenorOuIgual(0, fim));              // exige i0 > 0
        Stmt chamada = chamador.add(chamador.chamar(auxiliar, chamador.i0));
        chamador.add(fim);

        return analisar(1, List.of(List.of(new PontoNoCodigo(chamador.metodo, source),
                new PontoNoCodigo(chamador.metodo, chamada), new PontoNoCodigo(auxiliar.metodo, sink))))
                .resultado().veredito();
    }

    /** {@code switch (i0) { case 1, 2: SINK; default: fim }} → SAT com i0 ∈ {1, 2}. */
    @Test
    void switchViraIgualdadeComOsCases() {
        Stmt[] source = new Stmt[1];
        MetodoDeTeste m = comSource(source);
        Stmt fim = m.retornar();
        Stmt sink = m.nop();
        m.add(m.escolher(new int[] {1, 2}, List.<Unit>of(sink, sink), fim));
        m.add(sink);
        m.add(fim);

        ResultadoDaAnalise r = analisar(m, source[0], sink, 1);
        assertEquals(Veredito.SAT, r.resultado().veredito());
        assertTrue(List.of("1", "2").contains(r.resultado().modelo().get("i0")));
        assertEquals("case 1,2", r.formula().condicoes().get(0).origem().ramo());
    }

    /** Strings (app02): length == 6 e startsWith("VIP") → SAT; equals("A") e length == 3 → UNSAT. */
    @Test
    void textos() {
        assertEquals(Veredito.SAT, textoCom("startsWith", "VIP", 6));
        assertEquals(Veredito.UNSAT, textoCom("equals", "A", 3));
    }

    private Veredito textoCom(String metodo, String argumento, int tamanho) {
        Stmt[] source = new Stmt[1];
        MetodoDeTeste m = comSource(source);
        Local cupom = m.lerCampo("cupom", STRING);
        Local z = m.local("$z1", BooleanType.v());
        Local n = m.local("$i2", IntType.v());
        Stmt fim = m.retornar();
        m.add(m.atribuir(n, m.chamarString(cupom, "length", List.of(), IntType.v())));
        m.add(m.se(j.newNeExpr(n, IntConstant.v(tamanho)), fim));
        m.add(m.atribuir(z, m.chamarString(cupom, metodo, List.of(STRING), BooleanType.v(), StringConstant.v(argumento))));
        m.add(m.se(j.newEqExpr(z, IntConstant.v(0)), fim));
        Stmt sink = m.add(m.nop());
        m.add(fim);
        ResultadoDaAnalise r = analisar(m, source[0], sink, 1);
        if (r.resultado().veredito() == Veredito.SAT) {
            String valor = r.resultado().modelo().get("cupom");
            assertTrue(valor.length() == tamanho && valor.startsWith(argumento), "modelo: " + valor);
        }
        return r.resultado().veredito();
    }

    /** Flag copiada (app03): {@code liberado = vip; if (vip && !liberado)} → UNSAT. */
    @Test
    void flagCopiadaContraditoria() {
        Stmt[] source = new Stmt[1];
        MetodoDeTeste m = comSource(source);
        Local vip = m.lerCampo("vip", BooleanType.v());
        Local liberado = m.local("liberado", BooleanType.v());
        Stmt fim = m.retornar();
        m.add(m.atribuir(liberado, vip));
        m.add(m.se(j.newEqExpr(vip, IntConstant.v(0)), fim));
        m.add(m.se(j.newNeExpr(liberado, IntConstant.v(0)), fim));
        Stmt sink = m.add(m.nop());
        m.add(fim);

        assertEquals(Veredito.UNSAT, analisar(m, source[0], sink, 1).resultado().veredito());
    }

    /**
     * {@code double} não é traduzido: vira variável livre (UNKNOWN). Mas se as outras condições já
     * se contradizem, o fluxo continua UNSAT (a variável livre nunca causa nem impede contradição).
     */
    @Test
    void doubleNaoTraduzido() {
        Stmt[] source = new Stmt[1];
        MetodoDeTeste m = comSource(source);
        Local d = m.local("$d1", DoubleType.v());
        Local b = m.local("$b2", soot.ByteType.v());
        Stmt fim = m.retornar();
        m.add(m.atribuir(d, j.newCastExpr(m.i0, DoubleType.v())));
        m.add(m.atribuir(b, j.newCmpgExpr(d, DoubleConstant.v(0.5))));
        m.add(m.se(j.newLeExpr(b, IntConstant.v(0)), fim));
        Stmt meio = m.add(m.nop());
        m.add(m.seMenorOuIgual(10, fim));
        m.add(m.seMaiorOuIgual(5, fim));
        Stmt sink = m.add(m.nop());
        m.add(fim);

        ResultadoDaAnalise soDouble = analisar(m, source[0], meio, 1);
        assertEquals(Veredito.UNKNOWN, soDouble.resultado().veredito());
        assertEquals(Situacao.NAO_TRADUZIDA, soDouble.formula().condicoes().get(0).situacao());

        assertEquals(Veredito.UNSAT, analisar(m, source[0], sink, 1).resultado().veredito());
    }
}
