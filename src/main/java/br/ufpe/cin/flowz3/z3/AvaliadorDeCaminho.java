package br.ufpe.cin.flowz3.z3;

import br.ufpe.cin.flowz3.condicoes.CondicaoTraduzida;
import br.ufpe.cin.flowz3.condicoes.FormulaDoCaminho;
import br.ufpe.cin.flowz3.condicoes.Situacao;
import com.microsoft.z3.BoolExpr;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Decide o veredito de um fluxo: pergunta ao Z3 e ajusta a resposta às limitações do extrator.
 *
 * <p>Regras (ver README.md, "Formato da saída"):
 * <ul>
 *   <li>Z3 diz UNSAT → <b>UNSAT</b>. Condições não traduzidas são variáveis livres e nunca
 *       causam contradição; se há UNSAT, ele vem das condições traduzidas.</li>
 *   <li>Z3 diz UNKNOWN (timeout etc.) → <b>UNKNOWN</b>, com o motivo do Z3.</li>
 *   <li>Z3 diz SAT, mas alguma condição não é {@link Situacao#EXATA} → <b>UNKNOWN</b>.
 *       Uma variável livre no lugar de uma condição ou de uma conta pode assumir valores que o
 *       programa nunca produz (ex.: {@code q = n * n; if (q == -1)} é impossível em Java, mas
 *       com {@code q} livre o Z3 diz SAT). O SAT, então, não prova nada, e o modelo pode nem
 *       falar de entradas (ex.: {@code quadrado = -2147483648}).</li>
 *   <li>Z3 diz SAT, mas a extração deixou lacunas (condições que podem estar faltando, como um
 *       {@code ||}) → <b>UNKNOWN</b>: o modelo pode não satisfazer a condição que faltou.</li>
 *   <li>Z3 diz SAT, todas as condições são exatas e não há lacunas → <b>SAT</b> com o modelo, que
 *       dá valores de entrada que percorrem o caminho (o contrato com a etapa 2).</li>
 * </ul>
 */
public final class AvaliadorDeCaminho {

    private final VerificadorZ3 verificador;

    /** @param verificador o mesmo verificador cujo contexto foi usado para traduzir as fórmulas */
    public AvaliadorDeCaminho(VerificadorZ3 verificador) {
        this.verificador = verificador;
    }

    /**
     * Calcula o veredito final de um fluxo.
     *
     * @param formula condições traduzidas do fluxo (F1.3)
     * @return veredito, modelo, motivo e tempo do Z3
     */
    public ResultadoDoFluxo avaliar(FormulaDoCaminho formula) {
        long inicio = System.nanoTime();
        // As condições do caminho vão "rastreadas" (para saber quais se contradizem num UNSAT);
        // as restrições de tipo (faixa de int etc.) vão fixas.
        List<BoolExpr> condicoes = formula.condicoes().stream().map(CondicaoTraduzida::formula).toList();
        ResultadoZ3 z3 = verificador.verificar(condicoes, formula.restricoesDeTipo());
        long tempoMs = (System.nanoTime() - inicio) / 1_000_000;

        return switch (z3.veredito()) {
            case UNSAT -> new ResultadoDoFluxo(Veredito.UNSAT, Map.of(), "", tempoMs, z3.nucleo());
            case UNKNOWN -> new ResultadoDoFluxo(Veredito.UNKNOWN, Map.of(), "Z3 não decidiu: " + z3.motivo(), tempoMs);
            case SAT -> depoisDeSat(formula, z3, tempoMs);
        };
    }

    /** SAT só vale como SAT se todas as condições forem exatas e não houver lacunas. */
    private static ResultadoDoFluxo depoisDeSat(FormulaDoCaminho formula, ResultadoZ3 z3, long tempoMs) {
        List<CondicaoTraduzida> inexatas = formula.condicoes().stream()
                .filter(c -> c.situacao() != Situacao.EXATA).toList();
        if (inexatas.isEmpty() && formula.lacunas().isEmpty()) {
            return new ResultadoDoFluxo(Veredito.SAT, z3.modelo(), "", tempoMs);
        }
        List<String> motivos = new ArrayList<>();
        if (!inexatas.isEmpty()) {
            motivos.add(inexatas.size() + " condição(ões) não exata(s): " + juntarMotivos(inexatas));
        }
        if (!formula.lacunas().isEmpty()) {
            motivos.add("podem faltar condições: " + String.join("; ", formula.lacunas()));
        }
        String motivo = "SAT só na versão aproximada; " + String.join(" | ", motivos);
        return new ResultadoDoFluxo(Veredito.UNKNOWN, Map.of(), motivo, tempoMs);
    }

    private static String juntarMotivos(List<CondicaoTraduzida> condicoes) {
        List<String> motivos = new ArrayList<>();
        condicoes.forEach(c -> motivos.add(c.motivo()));
        return String.join("; ", motivos);
    }
}
