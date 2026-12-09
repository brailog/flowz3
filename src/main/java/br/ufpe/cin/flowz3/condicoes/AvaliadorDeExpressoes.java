package br.ufpe.cin.flowz3.condicoes;

import br.ufpe.cin.flowz3.condicoes.Valor.Booleano;
import br.ufpe.cin.flowz3.condicoes.Valor.Comparacao;
import br.ufpe.cin.flowz3.condicoes.Valor.Desconhecido;
import br.ufpe.cin.flowz3.condicoes.Valor.Inteiro;
import br.ufpe.cin.flowz3.condicoes.Valor.Objeto;
import br.ufpe.cin.flowz3.condicoes.Valor.Texto;
import com.microsoft.z3.BoolExpr;
import com.microsoft.z3.Context;
import com.microsoft.z3.IntExpr;
import soot.BooleanType;
import soot.ByteType;
import soot.CharType;
import soot.IntegerType;
import soot.Local;
import soot.LongType;
import soot.RefType;
import soot.ShortType;
import soot.Type;
import soot.Value;
import soot.jimple.AddExpr;
import soot.jimple.AndExpr;
import soot.jimple.BinopExpr;
import soot.jimple.CastExpr;
import soot.jimple.CmpExpr;
import soot.jimple.CmpgExpr;
import soot.jimple.CmplExpr;
import soot.jimple.DoubleConstant;
import soot.jimple.FieldRef;
import soot.jimple.FloatConstant;
import soot.jimple.IntConstant;
import soot.jimple.InvokeExpr;
import soot.jimple.LongConstant;
import soot.jimple.MulExpr;
import soot.jimple.NegExpr;
import soot.jimple.NewArrayExpr;
import soot.jimple.NewExpr;
import soot.jimple.NullConstant;
import soot.jimple.OrExpr;
import soot.jimple.StringConstant;
import soot.jimple.SubExpr;
import soot.jimple.XorExpr;

import java.math.BigInteger;
import java.util.Set;

/**
 * Calcula o {@link Valor} simbólico de uma expressão Jimple, dado o estado atual.
 *
 * <p>É o "interpretador" da execução simbólica. Exemplos:
 * <ul>
 *   <li>{@code 7} → o inteiro 7; {@code "VIP"} → o texto "VIP";</li>
 *   <li>{@code tentativas + 1} → {@code wrap32(tentativas + 1)}: soma <b>exata</b>, inclusive o
 *       overflow do Java (2147483647 + 1 = -2147483648), modelado com {@code mod 2^32};</li>
 *   <li>{@code a * 3} → exato (linear); {@code a * b} → variável livre <b>aproximada</b> (não linear,
 *       difícil para o Z3); {@code /}, {@code %}, deslocamentos e bits → aproximados;</li>
 *   <li>{@code (long) x}, {@code (byte) x} → conversões exatas, com o corte de bits do Java;</li>
 *   <li>{@code this.campo} → variável livre exata com o nome do campo;</li>
 *   <li>chamadas de métodos → {@link ChamadasConhecidas} (biblioteca) ou {@link ResumidorDeMetodos}
 *       (métodos do app).</li>
 * </ul>
 * {@code float}/{@code double} viram {@link Desconhecido}.
 */
final class AvaliadorDeExpressoes {

    private final Context ctx;
    private final TabelaDeVariaveis tabela;
    private final ChamadasConhecidas chamadas;

    AvaliadorDeExpressoes(Context ctx, TabelaDeVariaveis tabela, ResumidorDeMetodos resumidor) {
        this.ctx = ctx;
        this.tabela = tabela;
        this.chamadas = new ChamadasConhecidas(ctx, tabela, this, resumidor);
    }

    /**
     * Valor simbólico de {@code v} no estado {@code estado}.
     *
     * @param nomeSugerido nome para uma variável livre criada aqui (o nome original do local que
     *                     recebe o valor, ex.: "nivel"), ou {@code null}
     */
    Valor avaliar(Value v, EstadoSimbolico estado, String nomeSugerido) {
        if (v instanceof IntConstant c) {
            return new Inteiro(ctx.mkInt(c.value), soot.IntType.v(), Set.of());
        } else if (v instanceof LongConstant c) {
            return new Inteiro(ctx.mkInt(c.value), LongType.v(), Set.of());
        } else if (v instanceof StringConstant c) {
            return new Texto(ctx.mkString(c.value), Set.of());
        } else if (v instanceof NullConstant) {
            return new Objeto("null", null, false, Set.of());
        } else if (v instanceof FloatConstant || v instanceof DoubleConstant) {
            return new Desconhecido("valor de ponto flutuante (float/double) não é modelado");
        } else if (v instanceof Local l) {
            Valor atual = estado.local(l);
            return atual != null ? atual
                    : novo(l.getType(), nome(l, nomeSugerido), "variável " + l + " sem definição no caminho",
                            Set.of(l + " sem definição no caminho"));
        } else if (v instanceof BinopExpr b) {
            return binaria(b, estado, nomeSugerido);
        } else if (v instanceof NegExpr n && avaliar(n.getOp(), estado, null) instanceof Inteiro a) {
            IntExpr negado = (IntExpr) ctx.mkUnaryMinus(a.expr());
            return new Inteiro(ajustar(negado, n.getType()), n.getType(), a.aproximacoes());
        } else if (v instanceof CastExpr c) {
            return conversao(c, estado, nomeSugerido);
        } else if (v instanceof FieldRef f) {
            return campo(f, estado, nomeSugerido);
        } else if (v instanceof InvokeExpr inv) {
            return chamadas.avaliar(inv, estado, nomeSugerido);
        } else if (v instanceof NewExpr || v instanceof NewArrayExpr) {
            return new Objeto(v.toString(), null, false, Set.of());
        }
        return novo(v.getType(), nome(null, nomeSugerido), v.toString(), Set.of("expressão não modelada: " + v));
    }

    /** Operações com dois operandos: aritmética, lógica e {@code cmp}. */
    private Valor binaria(BinopExpr b, EstadoSimbolico estado, String nomeSugerido) {
        if (b instanceof CmplExpr || b instanceof CmpgExpr) {
            return new Desconhecido("comparação de float/double: " + b);
        }
        Valor x = avaliar(b.getOp1(), estado, null);
        Valor y = avaliar(b.getOp2(), estado, null);
        if (x instanceof Desconhecido d) {
            return d;
        }
        if (y instanceof Desconhecido d) {
            return d;
        }
        if (b instanceof CmpExpr && x instanceof Inteiro a && y instanceof Inteiro c) {
            return new Comparacao(a.expr(), c.expr(), Valor.juntar(a, c));
        }
        if (x instanceof Booleano p && y instanceof Booleano q) {
            if (b instanceof AndExpr) {
                return new Booleano(ctx.mkAnd(p.expr(), q.expr()), Valor.juntar(p, q));
            } else if (b instanceof OrExpr) {
                return new Booleano(ctx.mkOr(p.expr(), q.expr()), Valor.juntar(p, q));
            } else if (b instanceof XorExpr) {
                return new Booleano(ctx.mkXor(p.expr(), q.expr()), Valor.juntar(p, q));
            }
        }
        if (x instanceof Inteiro a && y instanceof Inteiro c) {
            IntExpr r = aritmetica(b, a.expr(), c.expr());
            if (r != null) {
                return new Inteiro(ajustar(r, b.getType()), b.getType(), Valor.juntar(a, c));
            }
            return novo(b.getType(), nome(null, nomeSugerido), b.toString(),
                    Valor.juntar("operação não modelada: " + b, a, c));
        }
        return novo(b.getType(), nome(null, nomeSugerido), b.toString(),
                Valor.juntar("operação não modelada: " + b, x, y));
    }

    /**
     * {@code +}, {@code -} e {@code *} por constante (lineares, que o Z3 resolve bem).
     * Devolve {@code null} para o resto (divisão, resto, bits, {@code a * b}).
     */
    private IntExpr aritmetica(BinopExpr b, IntExpr a, IntExpr c) {
        if (b instanceof AddExpr) {
            return (IntExpr) ctx.mkAdd(a, c);
        } else if (b instanceof SubExpr) {
            return (IntExpr) ctx.mkSub(a, c);
        } else if (b instanceof MulExpr && (a.isIntNum() || c.isIntNum())) {
            return (IntExpr) ctx.mkMul(a, c);
        }
        return null;
    }

    /** Conversões entre inteiros (exatas, com corte de bits), e de/para objetos e texto. */
    private Valor conversao(CastExpr c, EstadoSimbolico estado, String nomeSugerido) {
        Valor v = avaliar(c.getOp(), estado, nomeSugerido);
        Type para = c.getCastType();
        if (v instanceof Inteiro i && ehInteiro(para)) {
            return new Inteiro(ajustar(i.expr(), para), para, i.aproximacoes()); // ex.: (byte) x, (long) x
        }
        if (para instanceof RefType && (v instanceof Texto || v instanceof Objeto)) {
            return v; // ex.: (String) x, (CharSequence) x
        }
        if (v instanceof Desconhecido || !ehInteiro(para)) {
            return new Desconhecido("conversão não modelada: " + c);
        }
        return novo(para, nome(null, nomeSugerido), c.toString(), Valor.juntar("conversão não modelada: " + c, v));
    }

    /** Leitura de campo: o mesmo valor em leituras seguidas, até uma escrita ou chamada desconhecida. */
    private Valor campo(FieldRef f, EstadoSimbolico estado, String nomeSugerido) {
        String nomeCampo = f.getFieldRef().name();
        Valor guardado = estado.campo(nomeCampo);
        if (guardado != null) {
            return guardado;
        }
        String origem = "campo " + f.getFieldRef().declaringClass().getShortName() + "." + nomeCampo;
        Type tipo = f.getFieldRef().type();
        Valor v = ehTexto(tipo) || ehInteiro(tipo) || tipo instanceof BooleanType
                ? novo(tipo, nomeSugerido != null ? nomeSugerido : nomeCampo, origem, Set.of())
                : new Objeto(origem, nomeCampo, false, Set.of());
        estado.lembrarCampo(nomeCampo, v);
        return v;
    }

    /**
     * Ajusta o resultado de uma conta ao tipo Java, reproduzindo o overflow: o valor "dá a volta"
     * como no Java (em Python: {@code ((v + 2**31) % 2**32) - 2**31} para int). O {@code simplify}
     * do Z3 transforma contas só com números no número final (ex.: {@code 0 + 1} → {@code 1}).
     */
    IntExpr ajustar(IntExpr valor, Type tipo) {
        int bits = tipo instanceof LongType ? 64 : tipo instanceof ShortType || tipo instanceof CharType ? 16
                : tipo instanceof ByteType ? 8 : 32;
        IntExpr modulo = ctx.mkInt(BigInteger.TWO.pow(bits).toString());
        IntExpr ajustado;
        if (tipo instanceof CharType) { // char não tem sinal: 0..65535
            ajustado = ctx.mkMod(valor, modulo);
        } else {
            IntExpr metade = ctx.mkInt(BigInteger.TWO.pow(bits - 1).toString());
            ajustado = (IntExpr) ctx.mkSub(ctx.mkMod((IntExpr) ctx.mkAdd(valor, metade), modulo), metade);
        }
        return (IntExpr) ajustado.simplify();
    }

    /** {@code foo(x);}: aplica os efeitos da chamada sem criar variável para o retorno. */
    void executarChamada(InvokeExpr inv, EstadoSimbolico estado) {
        chamadas.executarSemResultado(inv, estado);
    }

    /** Uma variável livre nova do tipo certo (inteira, booleana, texto) ou um objeto. */
    Valor novo(Type tipo, String nome, String origem, Set<String> aproximacoes) {
        if (ehInteiro(tipo)) {
            return new Inteiro(tabela.novaInteira(nome, origem, tipo), tipo, aproximacoes);
        } else if (tipo instanceof BooleanType) {
            return new Booleano(tabela.novaBooleana(nome, origem), aproximacoes);
        } else if (ehTexto(tipo)) {
            return new Texto(tabela.novoTexto(nome, origem), aproximacoes);
        } else if (tipo instanceof RefType) {
            return new Objeto(origem, null, false, aproximacoes);
        }
        return new Desconhecido("tipo não modelado: " + tipo + " (" + origem + ")");
    }

    /**
     * Converte o valor para o tipo de quem o recebe. No bytecode, {@code boolean} é um inteiro
     * 0/1: {@code z = 1} chega aqui como inteiro e vira {@code true}.
     */
    Valor coagir(Valor v, Type tipo) {
        if (tipo instanceof BooleanType && v instanceof Inteiro i) {
            return new Booleano(ctx.mkNot(ctx.mkEq(i.expr(), ctx.mkInt(0))), i.aproximacoes());
        }
        if (ehInteiro(tipo) && v instanceof Booleano b) {
            return new Inteiro((IntExpr) ctx.mkITE(b.expr(), ctx.mkInt(1), ctx.mkInt(0)), tipo, b.aproximacoes());
        }
        return v;
    }

    /** Booleano a partir de um valor que deveria ser booleano (ou inteiro 0/1). */
    BoolExpr comoBooleano(Valor v) {
        if (v instanceof Booleano b) {
            return b.expr();
        }
        return ctx.mkNot(ctx.mkEq(((Inteiro) v).expr(), ctx.mkInt(0)));
    }

    /** Tipo inteiro do Java ({@code boolean} fica de fora). */
    static boolean ehInteiro(Type tipo) {
        return (tipo instanceof IntegerType && !(tipo instanceof BooleanType)) || tipo instanceof LongType;
    }

    /** {@code java.lang.String}. */
    static boolean ehTexto(Type tipo) {
        return tipo instanceof RefType t && t.getClassName().equals("java.lang.String");
    }

    /** Nome para uma variável nova: o sugerido, ou o do local se for original do código-fonte. */
    static String nome(Local local, String sugerido) {
        if (sugerido != null) {
            return sugerido;
        }
        return local != null && !local.getName().startsWith("$") ? local.getName() : "v";
    }
}
