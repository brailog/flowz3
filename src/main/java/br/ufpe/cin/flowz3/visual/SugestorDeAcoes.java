package br.ufpe.cin.flowz3.visual;

import br.ufpe.cin.flowz3.visual.AcaoSugerida.Tipo;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Transforma o modelo do Z3 de um fluxo SAT em passos para a pessoa fazer no aparelho.
 *
 * <p>O relatório do flowz3 diz, para cada variável, de onde ela veio (campo {@code variaveis} do
 * JSON), com os textos que o extrator de condições produz:
 * <ul>
 *   <li>{@code "Integer.parseInt(texto do campo campoNivel)"} → digitar um número;</li>
 *   <li>{@code "texto do campo campoCupom"} → digitar um texto;</li>
 *   <li>{@code "isChecked() do campo caixaVip"} → marcar ou desmarcar;</li>
 *   <li>{@code "getProgress() do campo barra"} (outro método de tela) → ajustar o controle.</li>
 * </ul>
 * Com o modelo {@code nivel = 11}, a primeira vira "Digite 11 no campo campoNivel".
 */
public final class SugestorDeAcoes {

    private static final Pattern TEXTO_DO_CAMPO = Pattern.compile("texto do campo (\\w+)");
    private static final Pattern CONVERSAO_NUMERICA = Pattern.compile("\\w+\\.parse\\w*\\(");
    private static final Pattern METODO_DO_CAMPO = Pattern.compile("(\\w+)\\(\\) do campo (\\w+)");

    private SugestorDeAcoes() {
    }

    /**
     * Gera os passos, um por variável do modelo, em ordem alfabética da variável.
     *
     * @param modelo    variável → valor, como no campo {@code modelo} do JSON (vazio se não é SAT)
     * @param variaveis variável → origem, como no campo {@code variaveis} do JSON
     */
    public static List<AcaoSugerida> sugerir(Map<String, String> modelo, Map<String, String> variaveis) {
        List<AcaoSugerida> acoes = new ArrayList<>();
        for (Map.Entry<String, String> e : new TreeMap<>(modelo).entrySet()) {
            acoes.add(paraVariavel(e.getKey(), e.getValue(), variaveis.getOrDefault(e.getKey(), "")));
        }
        return acoes;
    }

    private static AcaoSugerida paraVariavel(String variavel, String valor, String origem) {
        Matcher texto = TEXTO_DO_CAMPO.matcher(origem);
        if (texto.find()) {
            String campo = texto.group(1);
            // Integer.parseInt(...), Long.parseLong(...) etc.: o campo recebe um número, sem aspas.
            String mostrar = CONVERSAO_NUMERICA.matcher(origem).lookingAt() ? valor : "\"" + valor + "\"";
            return new AcaoSugerida(Tipo.DIGITAR, campo, valor,
                    "Digite " + mostrar + " no campo " + campo, variavel);
        }
        Matcher metodo = METODO_DO_CAMPO.matcher(origem);
        if (metodo.find()) {
            String campo = metodo.group(2);
            if (metodo.group(1).equals("isChecked")) {
                boolean marcar = valor.equals("true");
                return new AcaoSugerida(marcar ? Tipo.MARCAR : Tipo.DESMARCAR, campo, valor,
                        (marcar ? "Marque" : "Deixe desmarcado") + " o campo " + campo, variavel);
            }
            return new AcaoSugerida(Tipo.AJUSTAR, campo, valor,
                    "Ajuste o campo " + campo + " para " + valor + " (" + metodo.group(1) + "())", variavel);
        }
        String explicacao = origem.isEmpty() ? "" : " (" + origem + ")";
        return new AcaoSugerida(Tipo.OUTRA, null, valor, variavel + " = " + valor + explicacao, variavel);
    }
}
