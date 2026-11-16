package br.ufpe.cin.flowz3.condicoes;

import com.microsoft.z3.BoolExpr;
import com.microsoft.z3.CharSort;
import com.microsoft.z3.Context;
import com.microsoft.z3.Expr;
import com.microsoft.z3.IntExpr;
import com.microsoft.z3.SeqSort;
import soot.ByteType;
import soot.CharType;
import soot.LongType;
import soot.ShortType;
import soot.Type;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Cria e guarda as variáveis do Z3 de um fluxo.
 *
 * <p>Há variáveis inteiras, booleanas e de texto. Cada valor do programa recebe <b>uma</b>
 * variável do Z3, identificada por uma "chave" (normalmente o comando Jimple que define o valor). Assim, dois {@code if} que testam o mesmo
 * valor falam da mesma variável, e o Z3 percebe contradições como {@code nivel > 10 ∧ nivel < 5}.
 *
 * <p>Os nomes são legíveis e únicos: o segundo "nivel" diferente vira "nivel_2".
 */
final class TabelaDeVariaveis {

    private final Context ctx;
    /** Chave → variável já criada (inteira, booleana ou texto), como um dict do Python. */
    private final Map<Object, Expr<?>> porChave = new HashMap<>();
    private final Set<String> nomesUsados = new HashSet<>();
    private final Map<String, String> origens = new LinkedHashMap<>();
    private final List<BoolExpr> restricoes = new ArrayList<>();

    TabelaDeVariaveis(Context ctx) {
        this.ctx = ctx;
    }

    /**
     * Devolve a variável inteira da chave, criando-a na primeira vez (com a faixa do tipo Java).
     * Em Python seria um {@code dict.setdefault(chave, Int(nome))}.
     */
    IntExpr inteira(Object chave, String nomeBase, String origem, Type tipo) {
        IntExpr existente = (IntExpr) porChave.get(chave);
        if (existente != null) {
            return existente;
        }
        String nome = nomeUnico(nomeBase);
        IntExpr var = ctx.mkIntConst(nome);
        porChave.put(chave, var);
        origens.put(nome, origem);
        restricoes.add(faixaDoTipo(var, tipo));
        return var;
    }

    /** Como {@link #inteira}, para um valor {@code boolean} do programa. */
    BoolExpr booleana(Object chave, String nomeBase, String origem) {
        BoolExpr existente = (BoolExpr) porChave.get(chave);
        if (existente != null) {
            return existente;
        }
        String nome = nomeUnico(nomeBase);
        BoolExpr var = ctx.mkBoolConst(nome);
        porChave.put(chave, var);
        origens.put(nome, origem);
        return var;
    }

    /**
     * Como {@link #inteira}, para um {@code String} do programa. No Z3, textos são sequências de
     * caracteres ({@code SeqSort<CharSort>}); em Python seria {@code String('cupom')}.
     */
    @SuppressWarnings("unchecked")
    Expr<SeqSort<CharSort>> texto(Object chave, String nomeBase, String origem) {
        Expr<SeqSort<CharSort>> existente = (Expr<SeqSort<CharSort>>) porChave.get(chave);
        if (existente != null) {
            return existente;
        }
        String nome = nomeUnico(nomeBase);
        Expr<SeqSort<CharSort>> var = ctx.mkConst(nome, ctx.getStringSort());
        porChave.put(chave, var);
        origens.put(nome, origem);
        return var;
    }

    /** Cria uma variável booleana livre nova (para condições não traduzidas). */
    BoolExpr booleanaLivre(String nomeBase, String origem) {
        String nome = nomeUnico(nomeBase);
        origens.put(nome, origem);
        return ctx.mkBoolConst(nome);
    }

    Map<String, String> origens() {
        return origens;
    }

    List<BoolExpr> restricoes() {
        return restricoes;
    }

    /** {@code min <= var <= max} conforme o tipo Java (int, long, short, byte, char). */
    private BoolExpr faixaDoTipo(IntExpr var, Type tipo) {
        long min;
        long max;
        if (tipo instanceof LongType) {
            min = Long.MIN_VALUE;
            max = Long.MAX_VALUE;
        } else if (tipo instanceof ShortType) {
            min = Short.MIN_VALUE;
            max = Short.MAX_VALUE;
        } else if (tipo instanceof ByteType) {
            min = Byte.MIN_VALUE;
            max = Byte.MAX_VALUE;
        } else if (tipo instanceof CharType) {
            min = Character.MIN_VALUE;
            max = Character.MAX_VALUE;
        } else {
            min = Integer.MIN_VALUE;
            max = Integer.MAX_VALUE;
        }
        return ctx.mkAnd(ctx.mkLe(ctx.mkInt(min), var), ctx.mkLe(var, ctx.mkInt(max)));
    }

    /**
     * Limpa o nome (o Soot usa sufixos como {@code tm#4} ao dividir variáveis) e evita repetição.
     */
    private String nomeUnico(String base) {
        String limpo = base.replaceAll("#.*$", "").replaceAll("[^A-Za-z0-9_]", "_");
        if (limpo.isEmpty() || Character.isDigit(limpo.charAt(0))) {
            limpo = "v" + limpo;
        }
        String nome = limpo;
        for (int i = 2; nomesUsados.contains(nome); i++) {
            nome = limpo + "_" + i;
        }
        nomesUsados.add(nome);
        return nome;
    }
}
