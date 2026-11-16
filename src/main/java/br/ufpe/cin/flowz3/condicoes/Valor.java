package br.ufpe.cin.flowz3.condicoes;

import com.microsoft.z3.BoolExpr;
import com.microsoft.z3.CharSort;
import com.microsoft.z3.Expr;
import com.microsoft.z3.IntExpr;
import com.microsoft.z3.SeqSort;
import soot.Type;

import java.util.HashSet;
import java.util.Set;

/**
 * O que uma variável do programa "contém" durante a execução simbólica: em vez de um número
 * concreto (como numa execução normal), uma expressão do Z3, ex.: {@code nivel + 1}.
 *
 * <p>Cada valor carrega também as {@code aproximacoes}: explicações de por que ele pode não
 * representar exatamente o programa (ex.: "multiplicação entre variáveis não modelada"). Uma
 * condição que usa um valor aproximado é marcada como {@link Situacao#APROXIMADA}.
 *
 * <p>{@code sealed interface} + {@code record}s é a forma do Java de fazer o que em Python seria
 * uma união de dataclasses ({@code Valor = Inteiro | Booleano | Texto | ...}): o compilador sabe
 * todos os casos possíveis.
 */
public sealed interface Valor {

    /** Motivos de aproximação deste valor (vazio = exato). */
    Set<String> aproximacoes();

    /** Um inteiro Java ({@code int}, {@code long}, {@code short}, {@code byte}, {@code char}). */
    record Inteiro(IntExpr expr, Type tipo, Set<String> aproximacoes) implements Valor { }

    /** Um {@code boolean}. */
    record Booleano(BoolExpr expr, Set<String> aproximacoes) implements Valor { }

    /** Um {@code String}, na teoria de strings do Z3 (sequência de caracteres). */
    record Texto(Expr<SeqSort<CharSort>> expr, Set<String> aproximacoes) implements Valor { }

    /**
     * Uma referência a objeto que não é String. Não vai para o Z3; serve para lembrar de onde ela
     * veio, ex.: o {@code EditText} do campo {@code campoCupom}, para reconhecer
     * {@code campoCupom.getText().toString()} como texto digitado pelo usuário.
     *
     * @param descricao texto legível (ex.: "campo campoCupom", "null")
     * @param campo     nome do campo de onde a referência foi lida, ou {@code null}
     * @param daTela    se a referência é um valor lido da tela (ex.: o resultado de {@code getText()})
     */
    record Objeto(String descricao, String campo, boolean daTela, Set<String> aproximacoes) implements Valor { }

    /**
     * Resultado de {@code cmp a, b} (comparação de {@code long}), que o Jimple guarda numa
     * variável antes do {@code if}: {@code $b0 = cmp a, b; if $b0 > 0}.
     */
    record Comparacao(IntExpr a, IntExpr b, Set<String> aproximacoes) implements Valor { }

    /**
     * Algo que não sabemos representar no Z3 (ex.: {@code double}). Uma condição sobre isso vira
     * variável booleana livre ({@link Situacao#NAO_TRADUZIDA}).
     */
    record Desconhecido(String motivo) implements Valor {
        @Override
        public Set<String> aproximacoes() {
            return Set.of();
        }
    }

    /** União dos motivos de aproximação de vários valores (para operações como {@code a + b}). */
    static Set<String> juntar(Valor... valores) {
        Set<String> todos = new HashSet<>();
        for (Valor v : valores) {
            todos.addAll(v.aproximacoes());
        }
        return Set.copyOf(todos);
    }

    /** {@code juntar(valores)} mais um motivo novo. */
    static Set<String> juntar(String motivo, Valor... valores) {
        Set<String> todos = new HashSet<>(juntar(valores));
        todos.add(motivo);
        return Set.copyOf(todos);
    }
}
