package br.ufpe.cin.flowz3.condicoes;

import br.ufpe.cin.flowz3.flowdroid.FluxoTaint;
import br.ufpe.cin.flowz3.flowdroid.PontoNoCodigo;
import org.junit.jupiter.api.Test;
import soot.jimple.Stmt;
import soot.toolkits.graph.BriefUnitGraph;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Testes do {@link ExtratorDeCondicoesDeControle} com fluxos montados à mão.
 */
class ExtratorDeCondicoesDeControleTest {

    private final ExtratorDeCondicoesDeControle extrator = new ExtratorDeCondicoesDeControle(BriefUnitGraph::new);

    /** Método no formato do app01, com SOURCE antes dos ifs e os sinks A e B. */
    private record App01(MetodoDeTeste m, Stmt source, Stmt a, Stmt b) {
        static App01 montar() {
            MetodoDeTeste m = new MetodoDeTeste();
            Stmt fim = m.retornar();
            Stmt b = m.nop();
            Stmt source = m.add(m.nop());
            m.add(m.seMenorOuIgual(10, fim));
            m.add(m.seMaiorOuIgual(5, b));
            Stmt a = m.add(m.nop());
            m.add(b);
            m.add(fim);
            return new App01(m, source, a, b);
        }

        PontoNoCodigo ponto(Stmt s) {
            return new PontoNoCodigo(m.metodo, s);
        }

        FluxoTaint fluxoAte(Stmt sink) {
            return new FluxoTaint(1, ponto(source), ponto(sink), List.of(ponto(source), ponto(sink)));
        }
    }

    @Test
    void juntaAsCondicoesDoCaminhoSemRepetir() {
        App01 app = App01.montar();

        CondicoesDoFluxo doA = extrator.extrair(app.fluxoAte(app.a()));
        CondicoesDoFluxo doB = extrator.extrair(app.fluxoAte(app.b()));

        assertEquals(List.of("!(i0 <= 10)", "!(i0 >= 5)"),
                doA.condicoes().stream().map(CondicaoDeControle::condicaoNoRamo).toList());
        assertEquals(List.of("!(i0 <= 10)"),
                doB.condicoes().stream().map(CondicaoDeControle::condicaoNoRamo).toList());
        assertTrue(doA.avisos().isEmpty());
    }

    @Test
    void comandoDeOutroMetodoViraAviso() {
        App01 app = App01.montar();
        MetodoDeTeste outro = new MetodoDeTeste();
        PontoNoCodigo deFora = new PontoNoCodigo(outro.metodo, outro.add(outro.nop()));
        FluxoTaint fluxo = new FluxoTaint(1, deFora, app.ponto(app.a()), List.of(deFora, app.ponto(app.a())));

        CondicoesDoFluxo r = extrator.extrair(fluxo);

        assertEquals(2, r.condicoes().size());
        assertEquals(1, r.avisos().size());
        assertTrue(r.avisos().get(0).contains("fora do método do sink"));
    }

    @Test
    void semCaminhoUsaSourceESinkEAvisa() {
        App01 app = App01.montar();
        FluxoTaint fluxo = new FluxoTaint(1, app.ponto(app.source()), app.ponto(app.a()), List.of());

        CondicoesDoFluxo r = extrator.extrair(fluxo);

        assertEquals(2, r.condicoes().size());
        assertTrue(r.avisos().get(0).contains("não reconstruiu o caminho"));
    }
}
