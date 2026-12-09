package br.ufpe.cin.flowz3.condicoes;

import br.ufpe.cin.flowz3.condicoes.Valor.Booleano;
import br.ufpe.cin.flowz3.condicoes.Valor.Inteiro;
import br.ufpe.cin.flowz3.condicoes.Valor.Objeto;
import br.ufpe.cin.flowz3.condicoes.Valor.Texto;
import com.microsoft.z3.BoolExpr;
import com.microsoft.z3.Context;
import soot.SootMethodRef;
import soot.Type;
import soot.Value;
import soot.VoidType;
import soot.jimple.InstanceInvokeExpr;
import soot.jimple.InvokeExpr;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * O que a execução simbólica sabe sobre chamadas de métodos da biblioteca.
 *
 * <ul>
 *   <li><b>String</b>: {@code length}, {@code isEmpty}, {@code equals}, {@code startsWith},
 *       {@code endsWith}, {@code contains}, {@code toString} → teoria de strings do Z3 (exato);</li>
 *   <li><b>Tela</b> ({@link EntradasDaInterface}): {@code campo.getText().toString()},
 *       {@code caixa.isChecked()}, {@code barra.getProgress()}... → variável livre <b>exata</b>,
 *       com a origem "texto do campo X" (o usuário escolhe o valor);</li>
 *   <li><b>parseInt/parseLong</b> de um texto → variável inteira livre exata;</li>
 *   <li><b>Random</b>: {@code nextInt(n)} → variável livre exata com {@code 0 <= r < n} (o "dado"
 *       só sorteia nessa faixa); {@code nextInt()}, {@code nextLong()}, {@code nextBoolean()} → livre exata;</li>
 *   <li><b>método do próprio app</b> com um único alvo possível → o retorno calculado pelo
 *       {@link ResumidorDeMetodos} (ex.: {@code foo()} que sempre devolve 42 vale 42);</li>
 *   <li>qualquer outro método → variável livre <b>aproximada</b> (o resultado depende de coisas
 *       que não modelamos), e o cache de campos é apagado (o método pode tê-los mudado).</li>
 * </ul>
 * Em Python (z3-solver): {@code Length(s)}, {@code PrefixOf("VIP", s)}, {@code Contains(s, t)}.
 */
final class ChamadasConhecidas {

    private final Context ctx;
    private final TabelaDeVariaveis tabela;
    private final AvaliadorDeExpressoes avaliador;
    private final ResumidorDeMetodos resumidor;

    ChamadasConhecidas(Context ctx, TabelaDeVariaveis tabela, AvaliadorDeExpressoes avaliador,
                       ResumidorDeMetodos resumidor) {
        this.ctx = ctx;
        this.tabela = tabela;
        this.avaliador = avaliador;
        this.resumidor = resumidor;
    }

    /** Valor de retorno da chamada (para chamadas {@code void}, um objeto sem uso). */
    Valor avaliar(InvokeExpr inv, EstadoSimbolico estado, String nomeSugerido) {
        SootMethodRef ref = inv.getMethodRef();
        Valor base = inv instanceof InstanceInvokeExpr i ? avaliador.avaliar(i.getBase(), estado, null) : null;

        if (base instanceof Texto t) {
            Valor r = metodoDeString(ref.getName(), t, inv, estado);
            if (r != null) {
                return r;
            }
        }
        if (base instanceof Objeto o && o.campo() != null && inv.getArgCount() == 0) {
            Valor r = leituraDaTela(ref, o, nomeSugerido);
            if (r != null) {
                return r;
            }
        }
        if (ehConversaoDeTexto(ref) && inv.getArgCount() >= 1) {
            Valor texto = avaliador.avaliar(inv.getArg(0), estado, null);
            String de = texto instanceof Objeto o && o.campo() != null ? "texto do campo " + o.campo()
                    : origemDoTexto(texto);
            String nome = nomeSugerido != null ? nomeSugerido : campoDe(texto, "entrada");
            String metodo = ref.getDeclaringClass().getShortName() + "." + ref.getName();
            return avaliador.novo(ref.getReturnType(), nome, metodo + "(" + de + ")", Set.of());
        }
        if (ehAleatorio(ref)) {
            Valor r = sorteio(ref, inv, estado, nomeSugerido);
            if (r != null) {
                return r;
            }
        }
        Valor resumido = resumidor.resumir(inv, argumentos(inv, estado), estado, ctx, tabela);
        if (resumido != null) {
            estado.esquecerCampos(); // o método pode ter mudado campos
            return resumido;
        }
        return desconhecido(ref, nomeSugerido, estado);
    }

    /** Valores dos argumentos de uma chamada. */
    private List<Valor> argumentos(InvokeExpr inv, EstadoSimbolico estado) {
        List<Valor> valores = new ArrayList<>();
        for (Value arg : inv.getArgs()) {
            valores.add(avaliador.avaliar(arg, estado, null));
        }
        return valores;
    }

    /** {@code java.util.Random} e subclasses usadas pelo nome (ex.: {@code SecureRandom}). */
    private static boolean ehAleatorio(SootMethodRef ref) {
        String classe = ref.getDeclaringClass().getName();
        return classe.equals("java.util.Random") || classe.equals("java.security.SecureRandom");
    }

    /**
     * Sorteios: o resultado é qualquer valor que o método pode devolver, e nada mais. Isso é
     * <b>exato</b> (não é aproximação): o programa realmente pode receber qualquer um desses valores.
     * {@code nextInt(n)} só devolve de 0 a n-1 (com {@code n <= 0} o Java lança exceção e o caminho
     * nem continua, o que o fato {@code 0 <= r < n} também diz, pois fica impossível).
     */
    private Valor sorteio(SootMethodRef ref, InvokeExpr inv, EstadoSimbolico estado, String nomeSugerido) {
        String origem = "sorteio de Random." + ref.getName() + "(" + (inv.getArgCount() == 1 ? inv.getArg(0) : "") + ")";
        String nome = nomeOu(nomeSugerido, "sorteio");
        Type retorno = ref.getReturnType();
        switch (ref.getName()) {
            case "nextInt" -> {
                Valor r = avaliador.novo(retorno, nome, origem, Set.of());
                if (inv.getArgCount() == 1 && r instanceof Inteiro sorteado) {
                    BoolExpr naoNegativo = ctx.mkLe(ctx.mkInt(0), sorteado.expr());
                    Valor limite = avaliador.avaliar(inv.getArg(0), estado, null);
                    BoolExpr fato = limite instanceof Inteiro n
                            ? ctx.mkAnd(naoNegativo, ctx.mkLt(sorteado.expr(), n.expr())) : naoNegativo;
                    tabela.restringir(sorteado.expr(), fato);
                    // O limite pode vir de um valor aproximado: aí o resultado também é.
                    return limite instanceof Inteiro n ? new Inteiro(sorteado.expr(), retorno, n.aproximacoes()) : r;
                }
                return inv.getArgCount() == 0 ? r : null;
            }
            case "nextLong", "nextBoolean" -> {
                return inv.getArgCount() == 0 ? avaliador.novo(retorno, nome, origem, Set.of()) : null;
            }
            default -> {
                return null;
            }
        }
    }

    /** {@code s.length()}, {@code s.equals(t)}, ... ou {@code null} se não for um método modelado. */
    private Valor metodoDeString(String nome, Texto s, InvokeExpr inv, EstadoSimbolico estado) {
        if (inv.getArgCount() == 0) {
            return switch (nome) {
                case "length" -> new Inteiro(ctx.mkLength(s.expr()), soot.IntType.v(), s.aproximacoes());
                case "isEmpty" -> new Booleano(ctx.mkEq(ctx.mkLength(s.expr()), ctx.mkInt(0)), s.aproximacoes());
                case "toString", "intern" -> s;
                default -> null;
            };
        }
        if (inv.getArgCount() != 1 || !(avaliador.avaliar(inv.getArg(0), estado, null) instanceof Texto t)) {
            return null; // ex.: equals(Object) com algo que não é texto
        }
        BoolExpr r = switch (nome) {
            case "equals", "contentEquals" -> ctx.mkEq(s.expr(), t.expr());
            case "startsWith" -> ctx.mkPrefixOf(t.expr(), s.expr()); // t é prefixo de s
            case "endsWith" -> ctx.mkSuffixOf(t.expr(), s.expr());   // t é sufixo de s
            case "contains" -> ctx.mkContains(s.expr(), t.expr());   // s contém t
            default -> null;
        };
        return r == null ? null : new Booleano(r, Valor.juntar(s, t));
    }

    /**
     * {@code campo.getText()} → um objeto "da tela"; {@code (da tela).toString()} → texto livre
     * exato; {@code caixa.isChecked()}, {@code barra.getProgress()} → booleano/inteiro livre exato.
     */
    private Valor leituraDaTela(SootMethodRef ref, Objeto o, String nomeSugerido) {
        String metodo = ref.getName();
        if (metodo.equals("getText") || (metodo.equals("toString") && o.daTela())) {
            if (AvaliadorDeExpressoes.ehTexto(ref.getReturnType())) {
                // Texto digitado: a variável leva o nome do campo (ex.: campoCupom), que é o que a
                // etapa 2 precisa saber ("digite VIP000 em campoCupom"). Também evita conflito com
                // o número lido do mesmo texto, que costuma ter o nome da variável (ex.: nivel).
                return avaliador.novo(ref.getReturnType(), o.campo(), "texto do campo " + o.campo(), Set.of());
            }
            return new Objeto("texto do campo " + o.campo(), o.campo(), true, Set.of()); // um Editable
        }
        if (EntradasDaInterface.ehLeituraDaTela(metodo, 0)) {
            return avaliador.novo(ref.getReturnType(), nomeOu(nomeSugerido, o.campo()),
                    metodo + "() do campo " + o.campo(), Set.of());
        }
        return null;
    }

    /**
     * Só os efeitos de uma chamada cujo resultado é descartado ({@code foo(x);}): se o método não é
     * conhecido, ele pode ter mudado campos. Não cria variável para o retorno.
     */
    void executarSemResultado(InvokeExpr inv, EstadoSimbolico estado) {
        String classe = inv.getMethodRef().getDeclaringClass().getName();
        if (!classe.equals("java.lang.String")) {
            estado.esquecerCampos();
        }
    }

    /** Método que não modelamos: resultado livre e aproximado; campos podem ter mudado. */
    private Valor desconhecido(SootMethodRef ref, String nomeSugerido, EstadoSimbolico estado) {
        estado.esquecerCampos();
        Type retorno = ref.getReturnType();
        String metodo = ref.getDeclaringClass().getShortName() + "." + ref.getName();
        if (retorno instanceof VoidType) {
            return new Objeto("void", null, false, Set.of());
        }
        return avaliador.novo(retorno, nomeOu(nomeSugerido, ref.getName()), "retorno de " + metodo + "()",
                Set.of("retorno de " + metodo + "() não modelado"));
    }

    /** {@code Integer.parseInt}, {@code Long.parseLong} etc.: texto digitado vira número. */
    private static boolean ehConversaoDeTexto(SootMethodRef ref) {
        String classe = ref.getDeclaringClass().getName();
        return (classe.equals("java.lang.Integer") || classe.equals("java.lang.Long")
                || classe.equals("java.lang.Short") || classe.equals("java.lang.Byte"))
                && ref.getName().startsWith("parse");
    }

    private String origemDoTexto(Valor texto) {
        if (texto instanceof Texto t && tabela.origens().containsKey(t.expr().toString())) {
            return tabela.origens().get(t.expr().toString());
        }
        return "texto";
    }

    private String campoDe(Valor texto, String padrao) {
        if (texto instanceof Texto t && tabela.origens().containsKey(t.expr().toString())) {
            String origem = tabela.origens().get(t.expr().toString());
            return origem.startsWith("texto do campo ") ? origem.substring("texto do campo ".length()) : padrao;
        }
        return padrao;
    }

    private static String nomeOu(String sugerido, String alternativo) {
        return sugerido != null ? sugerido : alternativo;
    }
}
