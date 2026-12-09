package br.ufpe.cin.flowz3.visual;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Reescreve uma fórmula SMT-LIB (o texto que o Z3 imprime) na notação do Java, para a página.
 *
 * <p>Exemplos:
 * <pre>
 *   (not (&lt;= nivel 10))                                   →  nivel &gt; 10
 *   (&gt;= 3 limite)                                         →  limite &lt;= 3
 *   (not (= (str.prefixof "VIP" campoCupom) (not (= 0 0)))) →  campoCupom.startsWith("VIP")
 * </pre>
 *
 * <p>SMT-LIB é escrito em notação prefixa, como Lisp: {@code (op a b)}. O caminho é:
 * <ol>
 *   <li><b>ler</b> o texto numa árvore ({@link No});</li>
 *   <li><b>expandir</b> os {@code let} que o Z3 cria para subexpressões repetidas;</li>
 *   <li><b>simplificar</b> o que o extrator gera ao traduzir booleanos do Jimple, como
 *       {@code (not (= 0 0))}, que é só {@code false};</li>
 *   <li><b>escrever</b> em notação infixa, empurrando o {@code not} para dentro das comparações.</li>
 * </ol>
 * É só para exibição: a fórmula verdadeira continua sendo o SMT. Se algo não for reconhecido, o
 * resultado é o texto original.
 */
public final class SmtLegivel {

    private SmtLegivel() {
    }

    /** Converte o SMT em texto parecido com Java; devolve o próprio SMT se não souber converter. */
    public static String converter(String smt) {
        if (smt == null || smt.isBlank()) {
            return "";
        }
        try {
            No arvore = new Leitor(smt).ler();
            No simples = simplificar(expandirLets(arvore, Map.of()));
            return escrever(simples).texto();
        } catch (IllegalArgumentException e) {
            return smt.strip(); // formato inesperado: mostrar o original é melhor que esconder
        }
    }

    // ------------------------------------------------------------------ árvore

    /**
     * Nó da árvore: um átomo ({@code nivel}, {@code 10}, {@code "VIP"}) ou uma lista
     * ({@code (op filhos...)}). Em Python seria só {@code str | list}.
     */
    record No(String atomo, List<No> filhos) {
        static No atomo(String a) {
            return new No(a, null);
        }

        static No lista(List<No> f) {
            return new No(null, List.copyOf(f));
        }

        static No lista(String op, No... args) {
            List<No> f = new ArrayList<>();
            f.add(atomo(op));
            f.addAll(List.of(args));
            return lista(f);
        }

        boolean ehAtomo() {
            return atomo != null;
        }

        /** Nome do operador de uma lista, ex.: {@code "not"}; {@code null} para átomos. */
        String op() {
            return !ehAtomo() && !filhos.isEmpty() && filhos.get(0).ehAtomo() ? filhos.get(0).atomo : null;
        }

        No arg(int i) {
            return filhos.get(i + 1);
        }

        int aridade() {
            return ehAtomo() ? 0 : filhos.size() - 1;
        }

        boolean eh(String valor) {
            return ehAtomo() && atomo.equals(valor);
        }
    }

    /** Analisador léxico + sintático mínimo de s-expressões. */
    private static final class Leitor {
        private final String s;
        private int i;

        Leitor(String s) {
            this.s = s;
        }

        No ler() {
            No no = lerNo();
            pularEspacos();
            if (i != s.length()) {
                throw new IllegalArgumentException("sobrou texto");
            }
            return no;
        }

        private No lerNo() {
            pularEspacos();
            if (i >= s.length()) {
                throw new IllegalArgumentException("fim inesperado");
            }
            char c = s.charAt(i);
            if (c == '(') {
                i++;
                List<No> filhos = new ArrayList<>();
                while (true) {
                    pularEspacos();
                    if (i >= s.length()) {
                        throw new IllegalArgumentException("parêntese não fechado");
                    }
                    if (s.charAt(i) == ')') {
                        i++;
                        return No.lista(filhos);
                    }
                    filhos.add(lerNo());
                }
            }
            if (c == ')') {
                throw new IllegalArgumentException("parêntese a mais");
            }
            return c == '"' ? lerTexto() : lerSimbolo();
        }

        /** String SMT-LIB: aspas duplas, e {@code ""} dentro dela é uma aspa. */
        private No lerTexto() {
            int inicio = i++;
            while (i < s.length()) {
                if (s.charAt(i) == '"') {
                    if (i + 1 < s.length() && s.charAt(i + 1) == '"') {
                        i += 2;
                        continue;
                    }
                    i++;
                    return No.atomo(s.substring(inicio, i));
                }
                i++;
            }
            throw new IllegalArgumentException("string não fechada");
        }

        private No lerSimbolo() {
            int inicio = i;
            if (s.charAt(i) == '|') { // símbolo entre barras: |nome com espaço|
                int fim = s.indexOf('|', i + 1);
                if (fim < 0) {
                    throw new IllegalArgumentException("símbolo | não fechado");
                }
                i = fim + 1;
                return No.atomo(s.substring(inicio + 1, fim));
            }
            while (i < s.length() && !Character.isWhitespace(s.charAt(i)) && s.charAt(i) != '(' && s.charAt(i) != ')') {
                i++;
            }
            return No.atomo(s.substring(inicio, i));
        }

        private void pularEspacos() {
            while (i < s.length() && Character.isWhitespace(s.charAt(i))) {
                i++;
            }
        }
    }

    // ------------------------------------------------------------------ let

    /** {@code (let ((a!1 X)) corpo)} → corpo com {@code a!1} trocado por X. */
    private static No expandirLets(No no, Map<String, No> ligacoes) {
        if (no.ehAtomo()) {
            return ligacoes.getOrDefault(no.atomo(), no);
        }
        if ("let".equals(no.op()) && no.aridade() == 2 && !no.arg(0).ehAtomo()) {
            Map<String, No> novas = new HashMap<>(ligacoes);
            for (No par : no.arg(0).filhos()) {
                if (par.ehAtomo() || par.filhos().size() != 2 || !par.filhos().get(0).ehAtomo()) {
                    throw new IllegalArgumentException("let malformado");
                }
                // Os valores de um let enxergam só as ligações de fora (let paralelo do SMT-LIB).
                novas.put(par.filhos().get(0).atomo(), expandirLets(par.filhos().get(1), ligacoes));
            }
            return expandirLets(no.arg(1), novas);
        }
        List<No> filhos = new ArrayList<>();
        for (No f : no.filhos()) {
            filhos.add(expandirLets(f, ligacoes));
        }
        return No.lista(filhos);
    }

    // ------------------------------------------------------------------ simplificação

    private static final No VERDADEIRO = No.atomo("true");
    private static final No FALSO = No.atomo("false");

    /** Simplifica de baixo para cima: primeiro os filhos, depois o próprio nó. */
    private static No simplificar(No no) {
        if (no.ehAtomo()) {
            return no;
        }
        List<No> filhos = new ArrayList<>();
        for (No f : no.filhos()) {
            filhos.add(simplificar(f));
        }
        No n = No.lista(filhos);
        String op = n.op();
        if ("not".equals(op) && n.aridade() == 1) {
            return negar(n.arg(0));
        }
        if ("=".equals(op) && n.aridade() == 2) {
            return simplificarIgualdade(n.arg(0), n.arg(1));
        }
        return n;
    }

    /** {@code not x}, já resolvendo {@code not true}, {@code not (not x)}. */
    private static No negar(No x) {
        if (x.eh("true")) {
            return FALSO;
        }
        if (x.eh("false")) {
            return VERDADEIRO;
        }
        if ("not".equals(x.op()) && x.aridade() == 1) {
            return x.arg(0);
        }
        return No.lista("not", x);
    }

    private static No simplificarIgualdade(No a, No b) {
        if (a.equals(b)) {
            return VERDADEIRO; // (= 0 0)
        }
        if (b.eh("true")) {
            return a;          // (= x true) → x
        }
        if (a.eh("true")) {
            return b;
        }
        if (b.eh("false")) {
            return negar(a);   // (= x false) → (not x)
        }
        if (a.eh("false")) {
            return negar(b);
        }
        if (ehNumero(a) && ehNumero(b)) {
            return FALSO;      // dois números diferentes
        }
        return No.lista("=", a, b);
    }

    // ------------------------------------------------------------------ escrita

    /**
     * Texto escrito e a sua precedência, como na tabela de operadores do Java: quanto maior, mais
     * "grudado" é o operador. Serve para pôr parênteses só onde precisa
     * ({@code (x + 1) * 2}, mas {@code x + 1 > 2 * y}).
     */
    private record Escrito(String texto, int precedencia) {
        /** O texto, entre parênteses se a precedência for menor que {@code minima}. */
        String dentroDe(int minima) {
            return precedencia >= minima ? texto : "(" + texto + ")";
        }
    }

    /** {@code c ? a : b}: o operador de menor precedência do Java (abaixo do {@code ||}). */
    private static final int TERNARIO = 20;
    private static final int OU = 30;
    private static final int E = 40;
    private static final int COMPARACAO_P = 50;
    private static final int SOMA = 70;
    private static final int PRODUTO = 80;
    private static final int UNARIO = 90;
    private static final int ATOMICO = 100;

    private static final Map<String, String> COMPARACAO = Map.of(
            "<=", "<=", "<", "<", ">=", ">=", ">", ">", "=", "==", "distinct", "!=");
    /** Comparação com os lados trocados: {@code 3 >= x} é {@code x <= 3}. */
    private static final Map<String, String> ESPELHO = Map.of(
            "<=", ">=", "<", ">", ">=", "<=", ">", "<", "==", "==", "!=", "!=");
    /** Comparação negada: {@code not (a <= b)} é {@code a > b}. */
    private static final Map<String, String> NEGACAO = Map.of(
            "<=", ">", "<", ">=", ">=", "<", ">", "<=", "=", "!=", "distinct", "==");

    private static Escrito escrever(No no) {
        if (no.ehAtomo()) {
            return new Escrito(no.atomo(), ATOMICO);
        }
        String op = no.op();
        if (op == null) {
            throw new IllegalArgumentException("lista sem operador");
        }
        if (op.equals("not") && no.aridade() == 1) {
            No dentro = no.arg(0);
            if (dentro.op() != null && NEGACAO.containsKey(dentro.op()) && dentro.aridade() == 2) {
                return comparar(NEGACAO.get(dentro.op()), dentro.arg(0), dentro.arg(1));
            }
            return new Escrito("!" + escrever(dentro).dentroDe(UNARIO), UNARIO);
        }
        if (COMPARACAO.containsKey(op) && no.aridade() == 2) {
            return comparar(COMPARACAO.get(op), no.arg(0), no.arg(1));
        }
        return switch (op) {
            // ite = "if-then-else" do Z3; aparece no retorno de um método resumido com vários caminhos.
            case "ite" -> new Escrito(escrever(no.arg(0)).dentroDe(OU) + " ? " + escrever(no.arg(1)).dentroDe(OU)
                    + " : " + escrever(no.arg(2)).dentroDe(TERNARIO), TERNARIO);
            case "and" -> juntar(no, " && ", E, true);
            case "or" -> juntar(no, " || ", OU, true);
            case "+" -> juntar(no, " + ", SOMA, true);
            case "str.++" -> juntar(no, " + ", SOMA, true);
            case "*" -> juntar(no, " * ", PRODUTO, true);
            case "-" -> no.aridade() == 1
                    ? new Escrito("-" + escrever(no.arg(0)).dentroDe(UNARIO), UNARIO)
                    : juntar(no, " - ", SOMA, false);
            case "div" -> juntar(no, " / ", PRODUTO, false);
            case "mod" -> juntar(no, " % ", PRODUTO, false);
            case "str.len" -> metodo(no.arg(0), "length()");
            case "str.prefixof" -> metodo(no.arg(1), "startsWith(" + escrever(no.arg(0)).texto() + ")");
            case "str.suffixof" -> metodo(no.arg(1), "endsWith(" + escrever(no.arg(0)).texto() + ")");
            case "str.contains" -> metodo(no.arg(0), "contains(" + escrever(no.arg(1)).texto() + ")");
            default -> chamada(no);
        };
    }

    /**
     * Escreve {@code a op b}. Põe a variável à esquerda ({@code 3 >= x} → {@code x <= 3}) e usa
     * {@code equals} quando um dos lados é texto, como se escreveria em Java.
     */
    private static Escrito comparar(String op, No a, No b) {
        if (ehConstante(a) && !ehConstante(b)) {
            return comparar(ESPELHO.get(op), b, a);
        }
        if ((op.equals("==") || op.equals("!=")) && (ehTexto(a) || ehTexto(b))) {
            Escrito igual = metodo(a, "equals(" + escrever(b).texto() + ")");
            return op.equals("==") ? igual : new Escrito("!" + igual.texto(), UNARIO);
        }
        // Comparações não se encadeiam (a < b < c não é Java): os dois lados precisam ser mais fortes.
        return new Escrito(escrever(a).dentroDe(COMPARACAO_P + 1) + " " + op + " "
                + escrever(b).dentroDe(COMPARACAO_P + 1), COMPARACAO_P);
    }

    /**
     * Operador com vários argumentos: {@code (+ a b c)} → {@code a + b + c}.
     *
     * @param associativo {@code false} para {@code -}, {@code /} e {@code %}: aí {@code a - (b - c)}
     *                    precisa de parênteses do segundo argumento em diante
     */
    private static Escrito juntar(No no, String separador, int precedencia, boolean associativo) {
        List<String> partes = new ArrayList<>();
        for (int i = 0; i < no.aridade(); i++) {
            int minima = i == 0 || associativo ? precedencia : precedencia + 1;
            partes.add(escrever(no.arg(i)).dentroDe(minima));
        }
        return new Escrito(String.join(separador, partes), no.aridade() <= 1 ? ATOMICO : precedencia);
    }

    private static Escrito metodo(No alvo, String chamada) {
        return new Escrito(escrever(alvo).dentroDe(ATOMICO) + "." + chamada, ATOMICO);
    }

    /** Operador desconhecido: {@code (f a b)} → {@code f(a, b)}. */
    private static Escrito chamada(No no) {
        List<String> args = new ArrayList<>();
        for (int i = 0; i < no.aridade(); i++) {
            args.add(escrever(no.arg(i)).texto());
        }
        return new Escrito(no.op() + "(" + String.join(", ", args) + ")", ATOMICO);
    }

    private static boolean ehNumero(No n) {
        if (n.ehAtomo()) {
            return n.atomo().matches("\\d+");
        }
        return "-".equals(n.op()) && n.aridade() == 1 && ehNumero(n.arg(0)); // (- 5)
    }

    private static boolean ehTexto(No n) {
        return n.ehAtomo() && n.atomo().startsWith("\"");
    }

    private static boolean ehConstante(No n) {
        return ehNumero(n) || ehTexto(n) || n.eh("true") || n.eh("false");
    }
}
