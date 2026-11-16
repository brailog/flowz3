package br.ufpe.cin.flowz3.condicoes;

import soot.Local;
import soot.Unit;
import soot.Value;
import soot.jimple.CastExpr;
import soot.jimple.DefinitionStmt;
import soot.jimple.FieldRef;
import soot.jimple.InstanceInvokeExpr;
import soot.jimple.InvokeExpr;
import soot.jimple.ParameterRef;
import soot.toolkits.graph.UnitGraph;
import soot.toolkits.scalar.LocalDefs;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * O que os resolvedores (inteiros, textos, booleanos) precisam saber sobre um método:
 * onde cada variável foi definida, se um comando está num laço, de que campo um valor vem,
 * e como dar nome e origem legíveis a uma variável livre do Z3.
 *
 * <p>Usa {@link LocalDefs} do Soot, que responde "quais comandos podem ter definido a variável X
 * no ponto P?" (análise de definições que alcançam um ponto).
 */
final class DefinicoesDoMetodo {

    /** Limite de passos ao seguir cadeias de definições (proteção contra ciclos). */
    static final int PROFUNDIDADE_MAXIMA = 20;

    private final UnitGraph grafo;
    private final LocalDefs definicoes;
    private final Map<Unit, Boolean> emLaco = new HashMap<>();

    DefinicoesDoMetodo(UnitGraph grafo, LocalDefs definicoes) {
        this.grafo = grafo;
        this.definicoes = definicoes;
    }

    /** Os comandos que podem ter definido {@code local} quando a execução chega a {@code uso}. */
    List<Unit> definicoes(Local local, Unit uso) {
        return definicoes.getDefsOfAt(local, uso);
    }

    /** A definição de {@code local} em {@code uso}, se for única; senão {@code null}. */
    DefinitionStmt definicaoUnica(Local local, Unit uso) {
        List<Unit> defs = definicoes(local, uso);
        return defs.size() == 1 ? (DefinitionStmt) defs.get(0) : null;
    }

    /**
     * Chave da variável do Z3 para o valor definido em {@code def}. Normalmente é o próprio
     * {@code def} (mesmo valor → mesma variável). Num laço, o mesmo comando produz valores
     * diferentes a cada volta, então cada uso ganha a sua variável e isso é anotado como aproximação.
     */
    Object chave(DefinitionStmt def, Unit uso, List<String> aproximacoes) {
        if (dentroDeLaco(def)) {
            aproximacoes.add(def.getLeftOp() + " é definida dentro de um laço");
            return List.of(def, uso);
        }
        return def;
    }

    /** O comando pode executar de novo depois de si mesmo (está num ciclo do grafo)? */
    boolean dentroDeLaco(Unit u) {
        return emLaco.computeIfAbsent(u, inicio -> {
            Set<Unit> vistos = new HashSet<>();
            Deque<Unit> fila = new ArrayDeque<>(grafo.getSuccsOf(inicio));
            while (!fila.isEmpty()) {
                Unit atual = fila.poll();
                if (atual == inicio) {
                    return true;
                }
                if (vistos.add(atual)) {
                    fila.addAll(grafo.getSuccsOf(atual));
                }
            }
            return false;
        });
    }

    /**
     * Segue um valor para trás por chamadas sem argumentos ({@code getText()}, {@code toString()}...),
     * conversões e cópias, até achar a leitura de um campo (ex.: {@code this.campoCupom}).
     *
     * @return o caminho percorrido, ou {@code null} se não terminar num campo
     */
    CadeiaAteCampo cadeiaAteCampo(Value valor, Unit uso) {
        Value atual = valor;
        Unit ponto = uso;
        boolean leuDaTela = false;
        for (int i = 0; i < PROFUNDIDADE_MAXIMA && atual instanceof Local local; i++) {
            DefinitionStmt def = definicaoUnica(local, ponto);
            if (def == null) {
                return null;
            }
            Value direita = def.getRightOp();
            if (direita instanceof FieldRef f) {
                return new CadeiaAteCampo(f.getFieldRef().name(), leuDaTela);
            }
            if (direita instanceof InstanceInvokeExpr inv && inv.getArgCount() == 0) {
                leuDaTela |= EntradasDaInterface.ehLeituraDaTela(inv.getMethodRef().getName(), 0);
                atual = inv.getBase();
            } else if (direita instanceof CastExpr cast) {
                atual = cast.getOp();
            } else if (direita instanceof Local) {
                atual = direita;
            } else {
                return null;
            }
            ponto = def;
        }
        return null;
    }

    /**
     * Resultado de {@link #cadeiaAteCampo}.
     *
     * @param campo     nome do campo onde a cadeia começa (ex.: {@code campoCupom})
     * @param leuDaTela se a cadeia passou por um getter de interface ({@code getText}, {@code isChecked}...)
     */
    record CadeiaAteCampo(String campo, boolean leuDaTela) { }

    /** Nome para a variável do Z3: o nome original do código, ou algo derivado da definição. */
    String nomeLegivel(Local local, DefinitionStmt def) {
        String nome = local.getName();
        if (!nome.startsWith("$")) {
            return nome; // nome original do código-fonte (APK com informação de depuração)
        }
        Value direita = def.getRightOp();
        if (direita instanceof ParameterRef p) {
            return "param" + p.getIndex();
        }
        if (direita instanceof FieldRef f) {
            return f.getFieldRef().name();
        }
        if (direita instanceof InstanceInvokeExpr inv) {
            CadeiaAteCampo cadeia = cadeiaAteCampo(inv.getBase(), def);
            if (cadeia != null) {
                return cadeia.campo();
            }
        }
        if (direita instanceof InvokeExpr inv) {
            return inv.getMethodRef().getName();
        }
        return "v";
    }

    /** Nome de um local para quando não há definição única (usa o nome original, se houver). */
    static String nomeDoLocal(Local local) {
        return local.getName().startsWith("$") ? "v" : local.getName();
    }

    /** Explica de onde vem o valor, para o relatório e para a etapa 2 (mapear para a interface). */
    String origem(DefinitionStmt def) {
        Value direita = def.getRightOp();
        if (direita instanceof ParameterRef p) {
            return "parâmetro " + p.getIndex();
        }
        if (direita instanceof FieldRef f) {
            return "campo " + f.getFieldRef().declaringClass().getShortName() + "." + f.getFieldRef().name();
        }
        if (direita instanceof InstanceInvokeExpr inv && inv.getArgCount() == 0) {
            CadeiaAteCampo cadeia = cadeiaAteCampo(inv.getBase(), def);
            if (cadeia != null) {
                String metodo = inv.getMethodRef().getName();
                boolean ehTexto = metodo.equals("getText") || (metodo.equals("toString") && cadeia.leuDaTela());
                return ehTexto ? "texto do campo " + cadeia.campo() : metodo + "() do campo " + cadeia.campo();
            }
        }
        if (direita instanceof InvokeExpr inv) {
            return "retorno de " + nomeDoMetodo(inv) + "()";
        }
        return direita.toString();
    }

    /** {@code Classe.metodo}, sem pacote, para mensagens. */
    static String nomeDoMetodo(InvokeExpr inv) {
        return inv.getMethodRef().getDeclaringClass().getShortName() + "." + inv.getMethodRef().getName();
    }

    /** Nome completo da classe dona do método chamado, ex.: {@code java.lang.String}. */
    static String classeDoMetodo(InvokeExpr inv) {
        return inv.getMethodRef().getDeclaringClass().getName();
    }

    /**
     * Diz se o valor definido em {@code def} vem de algo que o usuário controla na tela, direta ou
     * indiretamente por chamadas sem argumentos (ex.: {@code campo.getText().toString()}).
     */
    boolean vemDaTela(DefinitionStmt def) {
        if (!(def.getRightOp() instanceof InstanceInvokeExpr inv) || inv.getArgCount() != 0) {
            return false;
        }
        boolean esteLeDaTela = EntradasDaInterface.ehLeituraDaTela(inv.getMethodRef().getName(), 0);
        CadeiaAteCampo cadeia = cadeiaAteCampo(inv.getBase(), def);
        return cadeia != null && (esteLeDaTela || cadeia.leuDaTela());
    }
}
