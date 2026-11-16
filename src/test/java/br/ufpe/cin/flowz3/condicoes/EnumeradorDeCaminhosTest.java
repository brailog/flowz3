package br.ufpe.cin.flowz3.condicoes;

import org.junit.jupiter.api.Test;
import soot.Unit;
import soot.jimple.Stmt;
import soot.toolkits.graph.BriefUnitGraph;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Testes da enumeração de caminhos de execução com limite de voltas em laços. */
class EnumeradorDeCaminhosTest {

    /** if/else seguido de outro if: 2 × 2 = 4 caminhos até o fim, todos completos. */
    @Test
    void contaOsCaminhosDeDoisIfsSeguidos() {
        MetodoDeTeste m = new MetodoDeTeste();
        Stmt fim = m.retornar();
        Stmt meio = m.nop();
        m.add(m.seMenorOuIgual(0, meio));
        m.add(m.nop());
        m.add(meio);
        m.add(m.seMenorOuIgual(10, fim));
        m.add(m.nop());
        m.add(fim);

        EnumeradorDeCaminhos.Caminhos c = new EnumeradorDeCaminhos(new BriefUnitGraph(m.corpo), 1, 100)
                .enumerar(List.of(fim));
        assertEquals(4, c.caminhos().size());
        assertTrue(c.completo());
    }

    /** Os caminhos precisam passar pelos alvos na ordem; quem não passa é descartado (não é corte). */
    @Test
    void soCaminhosQuePassamPelosAlvos() {
        MetodoDeTeste m = new MetodoDeTeste();
        Stmt fim = m.retornar();
        m.add(m.seMenorOuIgual(0, fim));
        Stmt dentro = m.add(m.nop());
        m.add(fim);

        EnumeradorDeCaminhos.Caminhos c = new EnumeradorDeCaminhos(new BriefUnitGraph(m.corpo), 1, 100)
                .enumerar(List.of(dentro, fim));
        assertEquals(1, c.caminhos().size());
        assertTrue(c.caminhos().get(0).contains(dentro));
        assertTrue(c.completo());
    }

    /** Laço: com k voltas, há k + 1 caminhos até a saída (0, 1, ..., k voltas) e o resto é cortado. */
    @Test
    void lacoCortadoEmK() {
        MetodoDeTeste m = new MetodoDeTeste();
        Stmt saida = m.retornar();
        Stmt teste = m.add(m.seMaiorOuIgual(10, saida));
        m.add(m.incrementar());
        m.add(m.irPara(teste));
        m.add(saida);

        for (int k = 0; k <= 3; k++) {
            EnumeradorDeCaminhos.Caminhos c = new EnumeradorDeCaminhos(new BriefUnitGraph(m.corpo), k, 100)
                    .enumerar(List.<Unit>of(saida));
            assertEquals(k + 1, c.caminhos().size(), "k = " + k);
            assertFalse(c.completo(), "o laço sempre pode dar mais uma volta");
        }
    }
}
