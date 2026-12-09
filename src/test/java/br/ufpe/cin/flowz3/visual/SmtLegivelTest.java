package br.ufpe.cin.flowz3.visual;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Testes do {@link SmtLegivel}. Os exemplos são do formato que o Z3 imprime para as condições
 * geradas pelo extrator (inteiros, strings, booleanos vindos do Jimple, let).
 */
class SmtLegivelTest {

    @ParameterizedTest(name = "{0}  →  {1}")
    @CsvSource(delimiter = '|', textBlock = """
            (not (<= nivel 10))                                       | nivel > 10
            (>= nivel 5)                                              | nivel >= 5
            (not (>= nivel 5))                                        | nivel < 5
            (>= 3 limite)                                             | limite <= 3
            (not (>= 0 limite))                                       | limite > 0
            (not (= vip (not (= 0 0))))                               | vip
            (not (not (= (str.len campoCupom) 3)))                    | campoCupom.length() == 3
            (not (= (str.len campoCupom) 3))                          | campoCupom.length() != 3
            (not (not (= 3 3)))                                       | true
            nao_traduzida_linha43                                     | nao_traduzida_linha43
            (and (> x 0) (< x 10))                                    | x > 0 && x < 10
            (or (> x 0) (not b))                                      | 'x > 0 || !b'
            (< (ite (<= p 5) 0 1) 1)                                  | '(p <= 5 ? 0 : 1) < 1'
            (> (+ x 1) (* 2 y))                                       | x + 1 > 2 * y
            (< x (- 5))                                               | x < -5
            (* (+ x 1) 2)                                             | (x + 1) * 2
            (- a (- b c))                                             | a - (b - c)
            (not (and a b))                                           | !(a && b)
            """)
    void converteParaNotacaoJava(String smt, String esperado) {
        assertEquals(esperado, SmtLegivel.converter(smt));
    }

    @Test
    void stringsUsamMetodosDoJava() {
        assertEquals("campoCupom.startsWith(\"VIP\")",
                SmtLegivel.converter("(not (= (str.prefixof \"VIP\" campoCupom) (not (= 0 0))))"));
        assertEquals("campoCupom.equals(\"A\")",
                SmtLegivel.converter("(not (= (= campoCupom \"A\") (not (= 0 0))))"));
        assertEquals("!campoCupom.equals(\"A\")", SmtLegivel.converter("(not (= campoCupom \"A\"))"));
        assertEquals("s.contains(\"x\")", SmtLegivel.converter("(str.contains s \"x\")"));
    }

    @Test
    void expandeLetDoZ3() {
        assertEquals("!novo", SmtLegivel.converter("(let ((a!1 (not (= novo (not (= 0 0))))))\n  (not a!1))"));
    }

    @Test
    void operadorDesconhecidoViraChamada() {
        assertEquals("bvadd(a, b) == c", SmtLegivel.converter("(= (bvadd a b) c)"));
    }

    @Test
    void textoMalformadoVoltaComoVeio() {
        assertEquals("(> x", SmtLegivel.converter("(> x"));
        assertEquals("", SmtLegivel.converter(null));
    }
}
