package br.ufpe.cin.flowz3.z3;

import br.ufpe.cin.flowz3.condicoes.CondicaoTraduzida;
import br.ufpe.cin.flowz3.condicoes.FormulaDoCaminho;
import br.ufpe.cin.flowz3.condicoes.Situacao;
import com.microsoft.z3.BoolExpr;
import com.microsoft.z3.Context;
import com.microsoft.z3.IntExpr;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Testes das regras do {@link AvaliadorDeCaminho}, com fórmulas montadas à mão
 * (sem Soot: a origem das condições não importa aqui).
 */
class AvaliadorDeCaminhoTest {

    private VerificadorZ3 verificador;
    private AvaliadorDeCaminho avaliador;
    private Context ctx;
    private IntExpr x;

    @BeforeEach
    void criar() {
        verificador = new VerificadorZ3(5000);
        avaliador = new AvaliadorDeCaminho(verificador);
        ctx = verificador.contexto();
        x = ctx.mkIntConst("x");
    }

    @AfterEach
    void fechar() {
        verificador.close();
    }

    private static CondicaoTraduzida condicao(BoolExpr f, Situacao s, String motivo) {
        return new CondicaoTraduzida(null, f, s, motivo);
    }

    private static FormulaDoCaminho formula(CondicaoTraduzida... condicoes) {
        return new FormulaDoCaminho(List.of(condicoes), List.of(), Map.of(), List.of());
    }

    @Test
    void tudoTraduzidoEPossivelEhSatComModelo() {
        ResultadoDoFluxo r = avaliador.avaliar(formula(
                condicao(ctx.mkGt(x, ctx.mkInt(10)), Situacao.EXATA, "")));

        assertEquals(Veredito.SAT, r.veredito());
        assertTrue(Integer.parseInt(r.modelo().get("x")) > 10);
        assertEquals("", r.motivo());
    }

    @Test
    void contradicaoEhUnsat() {
        ResultadoDoFluxo r = avaliador.avaliar(formula(
                condicao(ctx.mkGt(x, ctx.mkInt(10)), Situacao.EXATA, ""),
                condicao(ctx.mkLt(x, ctx.mkInt(5)), Situacao.EXATA, "")));

        assertEquals(Veredito.UNSAT, r.veredito());
        assertTrue(r.modelo().isEmpty());
    }

    @Test
    void satComCondicaoNaoTraduzidaViraUnknown() {
        ResultadoDoFluxo r = avaliador.avaliar(formula(
                condicao(ctx.mkGt(x, ctx.mkInt(10)), Situacao.EXATA, ""),
                condicao(ctx.mkBoolConst("livre"), Situacao.NAO_TRADUZIDA, "comparação de double")));

        assertEquals(Veredito.UNKNOWN, r.veredito());
        assertTrue(r.modelo().isEmpty(), "UNKNOWN não entrega modelo (não é confiável)");
        assertTrue(r.motivo().contains("comparação de double"));
    }

    @Test
    void contradicaoContinuaUnsatMesmoComCondicaoNaoTraduzida() {
        ResultadoDoFluxo r = avaliador.avaliar(formula(
                condicao(ctx.mkGt(x, ctx.mkInt(10)), Situacao.EXATA, ""),
                condicao(ctx.mkBoolConst("livre"), Situacao.NAO_TRADUZIDA, "?"),
                condicao(ctx.mkLt(x, ctx.mkInt(5)), Situacao.EXATA, "")));

        assertEquals(Veredito.UNSAT, r.veredito());
    }

    /** Se a extração deixou lacunas (ex.: um || não modelado), SAT vira UNKNOWN. */
    @Test
    void satComLacunaViraUnknown() {
        FormulaDoCaminho comLacuna = new FormulaDoCaminho(
                List.of(condicao(ctx.mkGt(x, ctx.mkInt(10)), Situacao.EXATA, "")),
                List.of(), Map.of(), List.of("condição composta (ex.: ||) não modelada"));

        ResultadoDoFluxo r = avaliador.avaliar(comLacuna);

        assertEquals(Veredito.UNKNOWN, r.veredito());
        assertTrue(r.motivo().contains("||"));
    }

    /** Lacunas não atrapalham um UNSAT: a contradição já está nas condições que temos. */
    @Test
    void lacunaNaoImpedeUnsat() {
        FormulaDoCaminho comLacuna = new FormulaDoCaminho(
                List.of(condicao(ctx.mkGt(x, ctx.mkInt(10)), Situacao.EXATA, ""),
                        condicao(ctx.mkLt(x, ctx.mkInt(5)), Situacao.EXATA, "")),
                List.of(), Map.of(), List.of("comandos fora do método"));

        assertEquals(Veredito.UNSAT, avaliador.avaliar(comLacuna).veredito());
    }

    /** Com uma conta virando variável livre, o SAT não prova nada: UNKNOWN, com o motivo. */
    @Test
    void satComAproximacaoViraUnknown() {
        ResultadoDoFluxo r = avaliador.avaliar(formula(
                condicao(ctx.mkLt(x, ctx.mkInt(0)), Situacao.APROXIMADA, "aritmética não modelada: n * n")));

        assertEquals(Veredito.UNKNOWN, r.veredito());
        assertTrue(r.modelo().isEmpty());
        assertTrue(r.motivo().contains("n * n"));
    }
}
