package br.ufpe.cin.flowz3.z3;

import com.microsoft.z3.BoolExpr;
import com.microsoft.z3.Context;
import com.microsoft.z3.IntExpr;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Teste "Z3 vivo": confere que o Z3 (com as bibliotecas nativas do z3-turnkey) carrega nesta
 * máquina e responde o básico. É o mesmo raciocínio do app01: x > 10 e x < 5 ao mesmo tempo é
 * impossível, só x > 10 é possível.
 */
class Z3VivoTest {

    @Test
    void contradicaoEhUnsat() {
        try (VerificadorZ3 verificador = new VerificadorZ3(5000)) {
            Context ctx = verificador.contexto();
            IntExpr x = ctx.mkIntConst("x");                 // Python: x = Int('x')
            BoolExpr maiorQue10 = ctx.mkGt(x, ctx.mkInt(10)); // x > 10
            BoolExpr menorQue5 = ctx.mkLt(x, ctx.mkInt(5));   // x < 5

            ResultadoZ3 r = verificador.verificar(List.of(maiorQue10, menorQue5));

            assertEquals(Veredito.UNSAT, r.veredito());
            assertTrue(r.modelo().isEmpty());
        }
    }

    /**
     * Núcleo do conflito: de {@code y == 3}, {@code x > 10}, {@code x < 5}, só as duas últimas
     * (posições 1 e 2) se contradizem; {@code y == 3} fica de fora. A faixa de x (fixa) não entra.
     */
    @Test
    void unsatDizQuaisCondicoesSeContradizem() {
        try (VerificadorZ3 verificador = new VerificadorZ3(5000)) {
            Context ctx = verificador.contexto();
            IntExpr x = ctx.mkIntConst("x");
            IntExpr y = ctx.mkIntConst("y");
            List<BoolExpr> caminho = List.of(ctx.mkEq(y, ctx.mkInt(3)), ctx.mkGt(x, ctx.mkInt(10)),
                    ctx.mkLt(x, ctx.mkInt(5)));
            List<BoolExpr> fixas = List.of(ctx.mkLe(x, ctx.mkInt(2147483647)));

            ResultadoZ3 r = verificador.verificar(caminho, fixas);

            assertEquals(Veredito.UNSAT, r.veredito());
            assertEquals(List.of(1, 2), r.nucleo());
        }
    }

    /** Num SAT, os "crachás" de rastreio não aparecem no modelo. */
    @Test
    void satRastreadoNaoMostraCrachas() {
        try (VerificadorZ3 verificador = new VerificadorZ3(5000)) {
            Context ctx = verificador.contexto();
            IntExpr x = ctx.mkIntConst("x");

            ResultadoZ3 r = verificador.verificar(List.of(ctx.mkGt(x, ctx.mkInt(10))), List.of());

            assertEquals(Veredito.SAT, r.veredito());
            assertEquals(java.util.Set.of("x"), r.modelo().keySet());
            assertTrue(r.nucleo().isEmpty());
        }
    }

    @Test
    void condicaoPossivelEhSatComModelo() {
        try (VerificadorZ3 verificador = new VerificadorZ3(5000)) {
            Context ctx = verificador.contexto();
            IntExpr x = ctx.mkIntConst("x");

            ResultadoZ3 r = verificador.verificar(List.of(ctx.mkGt(x, ctx.mkInt(10))));

            assertEquals(Veredito.SAT, r.veredito());
            // O valor exato é escolha do Z3; só exigimos que respeite x > 10.
            int valor = Integer.parseInt(r.modelo().get("x"));
            assertTrue(valor > 10, "modelo deveria ter x > 10, veio x = " + valor);
        }
    }

    /**
     * Timeout vira UNKNOWN. x³ + y³ = z³ com x, y, z > 0 não tem solução (Fermat, n = 3), mas o Z3
     * não consegue provar isso em 1 ms: ele desiste e responde UNKNOWN em vez de travar.
     */
    @Test
    void timeoutViraUnknown() {
        try (VerificadorZ3 verificador = new VerificadorZ3(1)) {
            Context ctx = verificador.contexto();
            IntExpr x = ctx.mkIntConst("x");
            IntExpr y = ctx.mkIntConst("y");
            IntExpr z = ctx.mkIntConst("z");
            BoolExpr fermat = ctx.mkEq(ctx.mkAdd(ctx.mkMul(x, x, x), ctx.mkMul(y, y, y)), ctx.mkMul(z, z, z));
            BoolExpr positivos = ctx.mkAnd(ctx.mkGt(x, ctx.mkInt(0)), ctx.mkGt(y, ctx.mkInt(0)), ctx.mkGt(z, ctx.mkInt(0)));

            ResultadoZ3 r = verificador.verificar(List.of(fermat, positivos));

            assertEquals(Veredito.UNKNOWN, r.veredito());
            assertTrue(!r.motivo().isEmpty(), "UNKNOWN deve dizer o motivo");
        }
    }

    @Test
    void listaVaziaEhSat() {
        try (VerificadorZ3 verificador = new VerificadorZ3(5000)) {
            assertEquals(Veredito.SAT, verificador.verificar(List.of()).veredito());
        }
    }
}
