package br.ufpe.cin.flowz3.condicoes;

import org.junit.jupiter.api.Test;
import soot.jimple.Stmt;
import soot.toolkits.graph.BriefUnitGraph;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Testes da {@link DependenciaDeControle} com métodos Jimple montados à mão.
 * Usamos {@link BriefUnitGraph} (grafo sem arestas de exceção), suficiente para estes métodos.
 */
class DependenciaDeControleTest {

    private static DependenciaDeControle dependencia(MetodoDeTeste m) {
        return new DependenciaDeControle(m.corpo, new BriefUnitGraph(m.corpo));
    }

    /**
     * Mesmo formato do app01 depois de compilado:
     * <pre>
     *   if i0 <= 10 goto FIM     // if (nivel > 10) {
     *   if i0 >= 5 goto B        //   if (nivel < 5) {
     *   A: nop                   //     sink A
     *   B: nop                   //   } sink B
     *   FIM: return              // }
     * </pre>
     */
    @Test
    void ifsAninhados() {
        MetodoDeTeste m = new MetodoDeTeste();
        Stmt fim = m.retornar();
        Stmt b = m.nop();
        Stmt if1 = m.add(m.seMenorOuIgual(10, fim));
        Stmt if2 = m.add(m.seMaiorOuIgual(5, b));
        Stmt a = m.add(m.nop());
        m.add(b);
        m.add(fim);
        DependenciaDeControle dep = dependencia(m);

        List<CondicaoDeControle> deA = dep.condicoesPara(a);
        assertEquals(2, deA.size());
        assertSame(if1, deA.get(0).ifStmt());
        assertEquals(false, deA.get(0).ramo()); // !(i0 <= 10), isto é, i0 > 10
        assertSame(if2, deA.get(1).ifStmt());
        assertEquals(false, deA.get(1).ramo()); // !(i0 >= 5), isto é, i0 < 5

        List<CondicaoDeControle> deB = dep.condicoesPara(b);
        assertEquals(1, deB.size());
        assertSame(if1, deB.get(0).ifStmt());
        assertEquals("!(i0 <= 10)", deB.get(0).condicaoNoRamo());

        assertTrue(dep.condicoesPara(fim).isEmpty(), "FIM executa de qualquer jeito");
    }

    /**
     * if/else: cada lado depende de um ramo; o ponto de junção não depende de nenhum.
     * <pre>
     *   if i0 <= 0 goto SENAO
     *   ENTAO: nop ; goto JUNTA
     *   SENAO: nop
     *   JUNTA: return
     * </pre>
     */
    @Test
    void ifElse() {
        MetodoDeTeste m = new MetodoDeTeste();
        Stmt junta = m.retornar();
        Stmt senao = m.nop();
        m.add(m.seMenorOuIgual(0, senao));
        Stmt entao = m.add(m.nop());
        m.add(m.irPara(junta));
        m.add(senao);
        m.add(junta);
        DependenciaDeControle dep = dependencia(m);

        assertEquals(false, dep.condicoesPara(entao).get(0).ramo());
        assertEquals(true, dep.condicoesPara(senao).get(0).ramo());
        assertTrue(dep.condicoesPara(junta).isEmpty());
    }

    /**
     * Laço: o corpo depende de "continuar no laço"; a saída NÃO recebe condição, porque pelo outro
     * ramo dá para voltar ao if e sair depois (limitação segura, refinada na F1.7).
     * <pre>
     *   TESTE: if i0 >= 10 goto SAIDA
     *   CORPO: nop ; i0 = i0 + 1 ; goto TESTE
     *   SAIDA: return
     * </pre>
     */
    @Test
    void laco() {
        MetodoDeTeste m = new MetodoDeTeste();
        Stmt saida = m.retornar();
        Stmt teste = m.add(m.seMaiorOuIgual(10, saida));
        Stmt corpo = m.add(m.nop());
        m.add(m.incrementar());
        m.add(m.irPara(teste));
        m.add(saida);
        DependenciaDeControle dep = dependencia(m);

        List<CondicaoDeControle> doCorpo = dep.condicoesPara(corpo);
        assertEquals(1, doCorpo.size());
        assertEquals(false, doCorpo.get(0).ramo());
        assertTrue(dep.condicoesPara(saida).isEmpty());
    }

    @Test
    void ifQuePulaParaOProximoNaoGeraCondicao() {
        MetodoDeTeste m = new MetodoDeTeste();
        Stmt proximo = m.nop();
        m.add(m.seMenorOuIgual(0, proximo));
        m.add(proximo);
        m.add(m.retornar());

        assertTrue(dependencia(m).condicoesPara(proximo).isEmpty());
    }

    /**
     * {@code if (i0 <= 0 || i0 >= 10) { CORPO }}: nenhum dos dois if guarda CORPO sozinho, mas
     * CORPO depende dos dois. Eles são apontados como condições parciais (lacuna).
     * <pre>
     *   if i0 <= 0 goto CORPO
     *   if i0 < 10 goto FIM
     *   CORPO: nop
     *   FIM: return
     * </pre>
     */
    @Test
    void ouCurtoCircuitoViraCondicaoParcial() {
        MetodoDeTeste m = new MetodoDeTeste();
        Stmt fim = m.retornar();
        Stmt corpo = m.nop();
        Stmt se1 = m.add(m.seMenorOuIgual(0, corpo));
        Stmt se2 = m.add(m.se(soot.jimple.Jimple.v().newLtExpr(m.i0, soot.jimple.IntConstant.v(10)), fim));
        m.add(corpo);
        m.add(fim);
        DependenciaDeControle dep = dependencia(m);

        assertTrue(dep.condicoesPara(corpo).isEmpty());
        assertEquals(List.of(se1, se2), dep.condicoesParciaisPara(corpo));
    }

    /** Num if/else comum, o ponto de junção não depende do if: nada parcial. */
    @Test
    void juncaoDeIfElseNaoEhParcial() {
        MetodoDeTeste m = new MetodoDeTeste();
        Stmt junta = m.retornar();
        Stmt senao = m.nop();
        m.add(m.seMenorOuIgual(0, senao));
        m.add(m.nop());
        m.add(m.irPara(junta));
        m.add(senao);
        m.add(junta);

        assertTrue(dependencia(m).condicoesParciaisPara(junta).isEmpty());
    }

    /** Um if anterior, sem relação com o alvo, não é apontado (senão todo SAT viraria UNKNOWN). */
    @Test
    void ifAnteriorSemRelacaoNaoEhParcial() {
        MetodoDeTeste m = new MetodoDeTeste();
        Stmt fim = m.retornar();
        Stmt depois = m.nop();
        m.add(m.seMenorOuIgual(0, depois));   // if sem relação com o alvo
        m.add(m.nop());
        m.add(depois);
        Stmt guarda = m.add(m.seMaiorOuIgual(10, fim)); // guarda do alvo
        Stmt alvo = m.add(m.nop());
        m.add(fim);
        DependenciaDeControle dep = dependencia(m);

        assertEquals(1, dep.condicoesPara(alvo).size());
        assertSame(guarda, dep.condicoesPara(alvo).get(0).ifStmt());
        assertTrue(dep.condicoesParciaisPara(alvo).isEmpty());
    }

    @Test
    void comandoDeOutroMetodoDaErro() {
        MetodoDeTeste m = new MetodoDeTeste();
        m.add(m.retornar());
        MetodoDeTeste outro = new MetodoDeTeste();
        Stmt estranho = outro.add(outro.nop());

        assertThrows(IllegalArgumentException.class, () -> dependencia(m).condicoesPara(estranho));
    }
}
