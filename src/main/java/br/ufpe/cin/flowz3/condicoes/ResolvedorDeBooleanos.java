package br.ufpe.cin.flowz3.condicoes;

import com.microsoft.z3.BoolExpr;
import com.microsoft.z3.CharSort;
import com.microsoft.z3.Context;
import com.microsoft.z3.Expr;
import com.microsoft.z3.SeqSort;
import soot.BooleanType;
import soot.Local;
import soot.Unit;
import soot.Value;
import soot.jimple.AndExpr;
import soot.jimple.DefinitionStmt;
import soot.jimple.FieldRef;
import soot.jimple.InstanceInvokeExpr;
import soot.jimple.IntConstant;
import soot.jimple.InvokeExpr;
import soot.jimple.OrExpr;
import soot.jimple.ParameterRef;
import soot.jimple.XorExpr;

import java.util.List;

/**
 * Transforma um {@code boolean} do Jimple numa expressão booleana do Z3.
 *
 * <p>No bytecode não existe {@code boolean}: é um inteiro 0 (false) ou 1 (true). Por isso o
 * Jimple testa {@code if $z0 == 0}. Exemplos de definições reconhecidas:
 * <ul>
 *   <li>{@code 0}/{@code 1} → {@code false}/{@code true}; cópias são seguidas;</li>
 *   <li>{@code a & b}, {@code a | b}, {@code a ^ b} entre booleanos → {@code And}, {@code Or}, {@code Xor};</li>
 *   <li>{@code s.equals(t)}, {@code s.startsWith(t)}, {@code s.endsWith(t)}, {@code s.contains(t)},
 *       {@code s.isEmpty()} → teoria de strings do Z3;</li>
 *   <li>{@code caixa.isChecked()} sobre um campo, parâmetro, campo → variável livre exata;</li>
 *   <li>outros métodos → variável livre aproximada.</li>
 * </ul>
 * Os operadores {@code &&}, {@code ||} e {@code !} do Java não aparecem aqui: o compilador os
 * transforma em vários {@code if}, que a F1.2 já separa.
 */
final class ResolvedorDeBooleanos {

    private final Context ctx;
    private final DefinicoesDoMetodo metodo;
    private final TabelaDeVariaveis tabela;
    private final ResolvedorDeTextos textos;

    ResolvedorDeBooleanos(Context ctx, DefinicoesDoMetodo metodo, TabelaDeVariaveis tabela, ResolvedorDeTextos textos) {
        this.ctx = ctx;
        this.metodo = metodo;
        this.tabela = tabela;
        this.textos = textos;
    }

    /** Diz se o valor é {@code boolean}. */
    static boolean ehBooleano(Value v) {
        return v.getType() instanceof BooleanType;
    }

    /**
     * Traduz {@code valor}, usado no comando {@code uso}.
     *
     * @throws NaoTraduzivelException se o valor não for booleano
     */
    BoolExpr traduzir(Value valor, Unit uso, List<String> aproximacoes) {
        Value atual = valor;
        Unit ponto = uso;
        for (int i = 0; i < DefinicoesDoMetodo.PROFUNDIDADE_MAXIMA; i++) {
            if (atual instanceof IntConstant c && (c.value == 0 || c.value == 1)) {
                return ctx.mkBool(c.value == 1);
            }
            if (!(atual instanceof Local local) || !ehBooleano(atual)) {
                throw new NaoTraduzivelException("valor não booleano: " + atual + " (" + atual.getType() + ")");
            }
            DefinitionStmt def = metodo.definicaoUnica(local, ponto);
            if (def == null) {
                aproximacoes.add(local + " tem várias definições possíveis neste ponto");
                return tabela.booleana(List.of(local, ponto), DefinicoesDoMetodo.nomeDoLocal(local),
                        "booleano " + local + " (várias definições)");
            }
            Value direita = def.getRightOp();
            if (direita instanceof IntConstant || direita instanceof Local) {
                atual = direita; // constante ou cópia: segue
                ponto = def;
                continue;
            }
            BoolExpr calculado = calcular(direita, def, aproximacoes);
            return calculado != null ? calculado : variavelLivre(local, def, ponto, aproximacoes);
        }
        throw new NaoTraduzivelException("cadeia de definições longa demais: " + valor);
    }

    /** Operações booleanas e de texto que sabemos traduzir; {@code null} se não for uma delas. */
    private BoolExpr calcular(Value direita, DefinitionStmt def, List<String> aproximacoes) {
        if (direita instanceof AndExpr e && ehBooleano(e.getOp1()) && ehBooleano(e.getOp2())) {
            return ctx.mkAnd(traduzir(e.getOp1(), def, aproximacoes), traduzir(e.getOp2(), def, aproximacoes));
        }
        if (direita instanceof OrExpr e && ehBooleano(e.getOp1()) && ehBooleano(e.getOp2())) {
            return ctx.mkOr(traduzir(e.getOp1(), def, aproximacoes), traduzir(e.getOp2(), def, aproximacoes));
        }
        if (direita instanceof XorExpr e && ehBooleano(e.getOp1()) && ehBooleano(e.getOp2())) {
            return ctx.mkXor(traduzir(e.getOp1(), def, aproximacoes), traduzir(e.getOp2(), def, aproximacoes));
        }
        if (direita instanceof InstanceInvokeExpr inv && ResolvedorDeTextos.ehTexto(inv.getBase())) {
            return metodoDeString(inv, def, aproximacoes);
        }
        return null;
    }

    /**
     * Métodos de {@code String} que devolvem boolean, na teoria de strings do Z3.
     * Em Python (z3-solver): {@code PrefixOf("VIP", cupom)}, {@code Contains(s, t)}...
     */
    private BoolExpr metodoDeString(InstanceInvokeExpr inv, DefinitionStmt def, List<String> aproximacoes) {
        String nome = inv.getMethodRef().getName();
        int args = inv.getArgCount();
        if (args == 0 && nome.equals("isEmpty")) {
            return ctx.mkEq(ctx.mkLength(texto(inv.getBase(), def, aproximacoes)), ctx.mkInt(0));
        }
        if (args != 1 || !(ResolvedorDeTextos.ehTexto(inv.getArg(0)) || inv.getArg(0) instanceof soot.jimple.StringConstant)) {
            return null; // ex.: equals com um Object que não é String; equalsIgnoreCase(...) etc.
        }
        Expr<SeqSort<CharSort>> s = texto(inv.getBase(), def, aproximacoes);
        Expr<SeqSort<CharSort>> t = texto(inv.getArg(0), def, aproximacoes);
        return switch (nome) {
            case "equals", "contentEquals" -> ctx.mkEq(s, t);
            case "startsWith" -> ctx.mkPrefixOf(t, s);   // t é prefixo de s
            case "endsWith" -> ctx.mkSuffixOf(t, s);     // t é sufixo de s
            case "contains" -> ctx.mkContains(s, t);     // s contém t
            default -> null;
        };
    }

    private Expr<SeqSort<CharSort>> texto(Value v, Unit uso, List<String> aproximacoes) {
        return textos.traduzir(v, uso, aproximacoes);
    }

    /** Booleano que não sabemos calcular: variável livre (exata se for entrada, senão aproximada). */
    private BoolExpr variavelLivre(Local local, DefinitionStmt def, Unit uso, List<String> aproximacoes) {
        Value direita = def.getRightOp();
        boolean entrada = direita instanceof ParameterRef || direita instanceof FieldRef || metodo.vemDaTela(def);
        if (!entrada) {
            aproximacoes.add(direita instanceof InvokeExpr inv
                    ? "retorno de " + DefinicoesDoMetodo.nomeDoMetodo(inv) + "() não modelado"
                    : "booleano calculado não modelado: " + direita);
        }
        return tabela.booleana(metodo.chave(def, uso, aproximacoes), metodo.nomeLegivel(local, def), metodo.origem(def));
    }
}
