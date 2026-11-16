package br.ufpe.cin.flowz3.condicoes;

import com.microsoft.z3.CharSort;
import com.microsoft.z3.Context;
import com.microsoft.z3.Expr;
import com.microsoft.z3.SeqSort;
import soot.Local;
import soot.RefType;
import soot.Unit;
import soot.Value;
import soot.jimple.CastExpr;
import soot.jimple.DefinitionStmt;
import soot.jimple.FieldRef;
import soot.jimple.InstanceInvokeExpr;
import soot.jimple.InvokeExpr;
import soot.jimple.ParameterRef;
import soot.jimple.StringConstant;

import java.util.List;

/**
 * Transforma um {@code String} do Jimple numa expressão de texto do Z3 (teoria de strings).
 *
 * <p>Exemplos:
 * <ul>
 *   <li>{@code "VIP"} → a constante {@code "VIP"};</li>
 *   <li>{@code cupom = campoCupom.getText().toString()} → variável livre <b>exata</b> {@code cupom},
 *       com origem "texto do campo campoCupom" (o usuário digita o que quiser);</li>
 *   <li>parâmetro ou campo do tipo String → variável livre exata;</li>
 *   <li>{@code s.trim()}, {@code a + b}, retorno de outros métodos → variável livre
 *       <b>aproximada</b>: o valor depende de outros, e essa relação não é modelada.</li>
 * </ul>
 */
final class ResolvedorDeTextos {

    private final Context ctx;
    private final DefinicoesDoMetodo metodo;
    private final TabelaDeVariaveis tabela;

    ResolvedorDeTextos(Context ctx, DefinicoesDoMetodo metodo, TabelaDeVariaveis tabela) {
        this.ctx = ctx;
        this.metodo = metodo;
        this.tabela = tabela;
    }

    /** Diz se o tipo é {@code java.lang.String}. */
    static boolean ehTexto(Value v) {
        return v.getType() instanceof RefType t && t.getClassName().equals("java.lang.String");
    }

    /**
     * Traduz {@code valor}, usado no comando {@code uso}.
     *
     * @param aproximacoes recebe uma explicação para cada aproximação feita
     * @throws NaoTraduzivelException se o valor não for um texto
     */
    Expr<SeqSort<CharSort>> traduzir(Value valor, Unit uso, List<String> aproximacoes) {
        Value atual = valor;
        Unit ponto = uso;
        for (int i = 0; i < DefinicoesDoMetodo.PROFUNDIDADE_MAXIMA; i++) {
            if (atual instanceof StringConstant c) {
                return ctx.mkString(c.value);
            }
            if (!(atual instanceof Local local) || !ehTexto(atual)) {
                throw new NaoTraduzivelException("valor não é texto: " + atual + " (" + atual.getType() + ")");
            }
            DefinitionStmt def = metodo.definicaoUnica(local, ponto);
            if (def == null) {
                aproximacoes.add(local + " tem várias definições possíveis neste ponto");
                return tabela.texto(List.of(local, ponto), DefinicoesDoMetodo.nomeDoLocal(local),
                        "texto " + local + " (várias definições)");
            }
            Value seguinte = seguir(def.getRightOp());
            if (seguinte == null) {
                return variavelLivre(local, def, ponto, aproximacoes);
            }
            atual = seguinte;
            ponto = def;
        }
        throw new NaoTraduzivelException("cadeia de definições longa demais: " + valor);
    }

    /**
     * Valores que são o mesmo texto de outro: cópia ({@code x = y}), conversão para String
     * ({@code (String) y}) e {@code y.toString()} quando {@code y} já é String.
     * Devolve o valor a seguir, ou {@code null} se a definição não for desse tipo.
     */
    private static Value seguir(Value direita) {
        if (direita instanceof StringConstant || direita instanceof Local) {
            return direita;
        }
        if (direita instanceof CastExpr cast) {
            return cast.getOp();
        }
        if (direita instanceof InstanceInvokeExpr inv && inv.getArgCount() == 0
                && inv.getMethodRef().getName().equals("toString") && ehTexto(inv.getBase())) {
            return inv.getBase();
        }
        return null;
    }

    /** Texto que não sabemos calcular: vira variável livre (exata se for entrada, senão aproximada). */
    private Expr<SeqSort<CharSort>> variavelLivre(Local local, DefinitionStmt def, Unit uso,
                                                  List<String> aproximacoes) {
        Value direita = def.getRightOp();
        boolean entrada = direita instanceof ParameterRef || direita instanceof FieldRef || metodo.vemDaTela(def);
        if (!entrada) {
            String descricao = direita instanceof InvokeExpr inv
                    ? "retorno de " + DefinicoesDoMetodo.nomeDoMetodo(inv) + "() não modelado"
                    : "texto calculado não modelado: " + direita;
            aproximacoes.add(descricao);
        }
        return tabela.texto(metodo.chave(def, uso, aproximacoes), metodo.nomeLegivel(local, def), metodo.origem(def));
    }
}
