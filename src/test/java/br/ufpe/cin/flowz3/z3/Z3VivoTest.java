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

    @Test
    void listaVaziaEhSat() {
        try (VerificadorZ3 verificador = new VerificadorZ3(5000)) {
            assertEquals(Veredito.SAT, verificador.verificar(List.of()).veredito());
        }
    }
}
