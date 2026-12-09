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
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Cria as variáveis livres do Z3 de <b>um</b> caminho, com nomes legíveis e únicos.
 *
 * <p>Uma variável livre representa um valor que o programa recebe de fora e que o Z3 pode
 * escolher: o texto digitado num campo, um parâmetro, um campo do objeto, o retorno de um método
 * desconhecido. O segundo "nivel" diferente vira "nivel_2".
 *
 * <p>Para cada variável guarda a origem (ex.: "Integer.parseInt(texto do campo campoNivel)"), que
 * vai para o relatório e permite à etapa 2 saber em qual campo da tela digitar o valor do modelo.
 */
final class TabelaDeVariaveis {

    private final Context ctx;
    private final Set<String> nomesUsados = new HashSet<>();
    private final Map<String, String> origens = new LinkedHashMap<>();
    /** Nome da variável inteira → sua faixa de valores. */
    private final Map<String, BoolExpr> restricoes = new LinkedHashMap<>();

    TabelaDeVariaveis(Context ctx) {
        this.ctx = ctx;
    }

    /**
     * Nova variável inteira, já com a faixa do tipo Java (ex.: um {@code int} fica entre
     * -2147483648 e 2147483647). Em Python seria {@code Int('nivel')}.
     */
    IntExpr novaInteira(String nomeBase, String origem, Type tipo) {
        String nome = registrar(nomeBase, origem);
        IntExpr var = ctx.mkIntConst(nome);
        long[] faixa = faixaDoTipo(tipo);
        restricoes.put(nome, ctx.mkAnd(ctx.mkLe(ctx.mkInt(faixa[0]), var), ctx.mkLe(var, ctx.mkInt(faixa[1]))));
        return var;
    }

    /**
     * Acrescenta um fato sobre uma variável inteira criada por esta tabela (ex.: {@code 0 <= r < 10}
     * para o resultado de {@code nextInt(10)}). O fato vai para o Z3 junto com a faixa do tipo.
     */
    void restringir(IntExpr variavel, BoolExpr fato) {
        restricoes.merge(variavel.toString(), fato, (faixa, novo) -> ctx.mkAnd(faixa, novo));
    }

    /** Nova variável booleana ({@code Bool('vip')} em Python). */
    BoolExpr novaBooleana(String nomeBase, String origem) {
        return ctx.mkBoolConst(registrar(nomeBase, origem));
    }

    /** Nova variável de texto ({@code String('cupom')} em Python). */
    Expr<SeqSort<CharSort>> novoTexto(String nomeBase, String origem) {
        return ctx.mkConst(registrar(nomeBase, origem), ctx.getStringSort());
    }

    /** Variável → origem, na ordem de criação. */
    Map<String, String> origens() {
        return origens;
    }

    /**
     * Faixas dos tipos das variáveis inteiras (fatos verdadeiros sobre o Java), só das variáveis
     * pedidas; as outras não vão para o Z3 e não aparecem no modelo.
     */
    List<BoolExpr> restricoes(Set<String> variaveis) {
        List<BoolExpr> lista = new ArrayList<>();
        restricoes.forEach((nome, faixa) -> {
            if (variaveis.contains(nome)) {
                lista.add(faixa);
            }
        });
        return lista;
    }

    /** {min, max} do tipo Java. */
    static long[] faixaDoTipo(Type tipo) {
        if (tipo instanceof LongType) {
            return new long[] {Long.MIN_VALUE, Long.MAX_VALUE};
        } else if (tipo instanceof ShortType) {
            return new long[] {Short.MIN_VALUE, Short.MAX_VALUE};
        } else if (tipo instanceof ByteType) {
            return new long[] {Byte.MIN_VALUE, Byte.MAX_VALUE};
        } else if (tipo instanceof CharType) {
            return new long[] {Character.MIN_VALUE, Character.MAX_VALUE};
        }
        return new long[] {Integer.MIN_VALUE, Integer.MAX_VALUE};
    }

    private String registrar(String nomeBase, String origem) {
        String nome = nomeUnico(nomeBase);
        origens.put(nome, origem);
        return nome;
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
