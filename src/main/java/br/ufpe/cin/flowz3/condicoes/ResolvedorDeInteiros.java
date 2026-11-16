package br.ufpe.cin.flowz3.condicoes;

import com.microsoft.z3.Context;
import com.microsoft.z3.IntExpr;
import soot.BooleanType;
import soot.IntegerType;
import soot.Local;
import soot.LongType;
import soot.Type;
import soot.Unit;
import soot.Value;
import soot.jimple.BinopExpr;
import soot.jimple.CastExpr;
import soot.jimple.DefinitionStmt;
import soot.jimple.FieldRef;
import soot.jimple.InstanceInvokeExpr;
import soot.jimple.IntConstant;
import soot.jimple.InvokeExpr;
import soot.jimple.LongConstant;
import soot.jimple.NegExpr;
import soot.jimple.ParameterRef;

import java.util.List;

/**
 * Transforma um valor inteiro do Jimple ({@code int}, {@code long}, {@code short}, {@code byte},
 * {@code char}) numa expressão inteira do Z3, seguindo as definições das variáveis para trás.
 *
 * <p>Exemplos, para {@code if $i0 <= 10}:
 * <ul>
 *   <li>{@code $i0 = 7} → a constante {@code 7};</li>
 *   <li>{@code $i0 = $i1} → o que {@code $i1} for (cópia);</li>
 *   <li>{@code $i0 = cupom.length()} → {@code str.len(cupom)} na teoria de strings do Z3;</li>
 *   <li>{@code nivel = Integer.parseInt(...)}, parâmetro, campo, leitura da tela
 *       ({@code getProgress()}...) → variável livre exata;</li>
 *   <li>{@code $i0 = a * b} → variável livre <b>aproximada</b>: o {@code int} do Java dá a volta
 *       (overflow) e o inteiro do Z3 não, então traduzir a conta poderia gerar um UNSAT falso;</li>
 *   <li>retorno de outros métodos ({@code hashCode()}...) → variável livre aproximada.</li>
 * </ul>
 */
final class ResolvedorDeInteiros {

    private final Context ctx;
    private final DefinicoesDoMetodo metodo;
    private final TabelaDeVariaveis tabela;
    private final ResolvedorDeTextos textos;

    ResolvedorDeInteiros(Context ctx, DefinicoesDoMetodo metodo, TabelaDeVariaveis tabela, ResolvedorDeTextos textos) {
        this.ctx = ctx;
        this.metodo = metodo;
        this.tabela = tabela;
        this.textos = textos;
    }

    /** Diz se o tipo é inteiro e tratado aqui ({@code boolean} é tratado à parte). */
    static boolean ehInteiro(Type tipo) {
        return (tipo instanceof IntegerType && !(tipo instanceof BooleanType)) || tipo instanceof LongType;
    }

    /**
     * Traduz {@code valor}, usado no comando {@code uso}.
     *
     * @param aproximacoes recebe uma explicação para cada aproximação feita
     * @throws NaoTraduzivelException se o valor não for inteiro
     */
    IntExpr traduzir(Value valor, Unit uso, List<String> aproximacoes) {
        Value atual = valor;
        Unit ponto = uso;
        for (int i = 0; i < DefinicoesDoMetodo.PROFUNDIDADE_MAXIMA; i++) {
            if (atual instanceof IntConstant c) {
                return ctx.mkInt(c.value);
            }
            if (atual instanceof LongConstant c) {
                return ctx.mkInt(c.value);
            }
            if (!(atual instanceof Local local) || !ehInteiro(atual.getType())) {
                throw new NaoTraduzivelException("valor não inteiro: " + atual + " (" + atual.getType() + ")");
            }
            DefinitionStmt def = metodo.definicaoUnica(local, ponto);
            if (def == null) {
                // Várias definições (ex.: depois de um if/else ou de um laço): não sabemos qual valeu.
                // Uma variável nova para este uso; não ligamos usos diferentes entre si (sound).
                aproximacoes.add(local + " tem várias definições possíveis neste ponto");
                return tabela.inteira(List.of(local, ponto), DefinicoesDoMetodo.nomeDoLocal(local),
                        "variável " + local + " (várias definições)", local.getType());
            }
            Value direita = def.getRightOp();
            if (direita instanceof InstanceInvokeExpr inv && ehLengthDeString(inv)) {
                return ctx.mkLength(textos.traduzir(inv.getBase(), def, aproximacoes)); // s.length()
            }
            Value seguinte = seguir(direita);
            if (seguinte == null) {
                return variavelLivre(local, def, ponto, aproximacoes);
            }
            atual = seguinte;
            ponto = def;
        }
        throw new NaoTraduzivelException("cadeia de definições longa demais: " + valor);
    }

    /** Constantes, cópias e conversões sem perda (ex.: int → long) levam a outro valor a seguir. */
    private static Value seguir(Value direita) {
        if (direita instanceof IntConstant || direita instanceof LongConstant || direita instanceof Local) {
            return direita;
        }
        if (direita instanceof CastExpr cast && conversaoSemPerda(cast)) {
            return cast.getOp();
        }
        return null;
    }

    private static boolean ehLengthDeString(InstanceInvokeExpr inv) {
        return inv.getArgCount() == 0 && inv.getMethodRef().getName().equals("length")
                && ResolvedorDeTextos.ehTexto(inv.getBase());
    }

    /** Valor que não sabemos calcular: vira variável livre (exata se for entrada, senão aproximada). */
    private IntExpr variavelLivre(Local local, DefinitionStmt def, Unit uso, List<String> aproximacoes) {
        Value direita = def.getRightOp();
        if (direita instanceof BinopExpr || direita instanceof NegExpr || direita instanceof CastExpr) {
            aproximacoes.add("aritmética/conversão não modelada: " + direita);
        } else if (direita instanceof InvokeExpr inv && !ehConversaoDeTexto(inv) && !metodo.vemDaTela(def)) {
            aproximacoes.add("retorno de " + DefinicoesDoMetodo.nomeDoMetodo(inv) + "() não modelado");
        } else if (!(direita instanceof InvokeExpr || direita instanceof ParameterRef || direita instanceof FieldRef)) {
            aproximacoes.add("valor não modelado: " + direita);
        }
        return tabela.inteira(metodo.chave(def, uso, aproximacoes), nomeLegivel(local, def), origem(def),
                local.getType());
    }

    /** Conversões que não mudam o valor: de um inteiro menor para um maior (ex.: int → long). */
    private static boolean conversaoSemPerda(CastExpr cast) {
        Type de = cast.getOp().getType();
        Type para = cast.getCastType();
        return ehInteiro(de) && (para instanceof LongType || para.equals(de));
    }

    /** {@code Integer.parseInt}, {@code Long.parseLong} etc.: texto digitado vira número. */
    private static boolean ehConversaoDeTexto(InvokeExpr inv) {
        String classe = DefinicoesDoMetodo.classeDoMetodo(inv);
        return inv.getArgCount() >= 1
                && (classe.equals("java.lang.Integer") || classe.equals("java.lang.Long")
                    || classe.equals("java.lang.Short") || classe.equals("java.lang.Byte"))
                && inv.getMethodRef().getName().startsWith("parse");
    }

    /** Para {@code parseInt(campo.getText()...)} sem nome original, usa o nome do campo. */
    private String nomeLegivel(Local local, DefinitionStmt def) {
        if (local.getName().startsWith("$") && def.getRightOp() instanceof InvokeExpr inv && ehConversaoDeTexto(inv)) {
            DefinicoesDoMetodo.CadeiaAteCampo cadeia = metodo.cadeiaAteCampo(inv.getArg(0), def);
            if (cadeia != null) {
                return cadeia.campo();
            }
        }
        return metodo.nomeLegivel(local, def);
    }

    /** Origem legível; para {@code parseInt} descreve de onde vem o texto. */
    private String origem(DefinitionStmt def) {
        if (def.getRightOp() instanceof InvokeExpr inv && ehConversaoDeTexto(inv)) {
            DefinicoesDoMetodo.CadeiaAteCampo cadeia = metodo.cadeiaAteCampo(inv.getArg(0), def);
            String texto = cadeia == null ? "texto" : "texto do campo " + cadeia.campo();
            return DefinicoesDoMetodo.nomeDoMetodo(inv) + "(" + texto + ")";
        }
        return metodo.origem(def);
    }
}
