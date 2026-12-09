package br.ufpe.cin.flowz3.relatorio;

import br.ufpe.cin.flowz3.condicoes.AnalisadorDeFluxo;
import br.ufpe.cin.flowz3.condicoes.AnalisadorDeFluxo.ResultadoDaAnalise;
import br.ufpe.cin.flowz3.condicoes.CondicaoTraduzida;
import br.ufpe.cin.flowz3.condicoes.FormulaDoCaminho;
import br.ufpe.cin.flowz3.condicoes.Situacao;
import br.ufpe.cin.flowz3.flowdroid.FluxoTaint;
import br.ufpe.cin.flowz3.flowdroid.PontoNoCodigo;
import br.ufpe.cin.flowz3.relatorio.FluxoRelatorio.CondicaoRelatorio;
import br.ufpe.cin.flowz3.relatorio.FluxoRelatorio.Ponto;
import br.ufpe.cin.flowz3.relatorio.Relatorio.Configuracao;
import br.ufpe.cin.flowz3.relatorio.Relatorio.Resumo;
import br.ufpe.cin.flowz3.z3.ResultadoDoFluxo;
import br.ufpe.cin.flowz3.z3.Veredito;
import br.ufpe.cin.flowz3.z3.VerificadorZ3;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Transforma os fluxos do FlowDroid no {@link Relatorio}: para cada fluxo, o
 * {@link AnalisadorDeFluxo} examina todos os caminhos e decide o veredito; aqui só se monta o
 * relatório e se medem os tempos.
 *
 * <p>Deve rodar logo depois do FlowDroid, enquanto o estado do Soot ainda é o da mesma análise.
 */
public final class GeradorDeRelatorio {

    private final Configuracao configuracao;

    /** @param configuracao parâmetros da análise (k, timeout do Z3...) */
    public GeradorDeRelatorio(Configuracao configuracao) {
        this.configuracao = configuracao;
    }

    /**
     * Monta o relatório de um APK.
     *
     * @param apk              o APK analisado (só o nome do arquivo vai para o JSON)
     * @param fluxos           fluxos devolvidos pelo FlowDroid
     * @param tempoFlowdroidMs quanto o FlowDroid levou
     */
    public Relatorio gerar(Path apk, List<FluxoTaint> fluxos, long tempoFlowdroidMs) {
        long inicio = System.nanoTime();
        List<FluxoRelatorio> itens = new ArrayList<>();
        long tempoZ3 = 0;
        try (VerificadorZ3 z3 = new VerificadorZ3(configuracao.timeoutMs())) {
            AnalisadorDeFluxo analisador = new AnalisadorDeFluxo(z3, configuracao.k());
            for (FluxoTaint f : fluxos) {
                ResultadoDaAnalise r = analisador.analisar(f);
                tempoZ3 += r.resultado().tempoZ3Ms();
                itens.add(item(f, r));
            }
        }
        long tempoAnaliseMs = (System.nanoTime() - inicio) / 1_000_000;

        Map<String, Long> tempos = new LinkedHashMap<>();
        tempos.put("flowdroid", tempoFlowdroidMs);
        tempos.put("caminhos", Math.max(0, tempoAnaliseMs - tempoZ3)); // enumeração + execução simbólica
        tempos.put("z3", tempoZ3);
        tempos.put("total", tempoFlowdroidMs + tempoAnaliseMs);
        return new Relatorio(apk.getFileName().toString(), Versoes.ferramentas(), configuracao, itens,
                resumir(itens), tempos);
    }

    private static FluxoRelatorio item(FluxoTaint f, ResultadoDaAnalise analise) {
        ResultadoDoFluxo r = analise.resultado();
        FormulaDoCaminho formula = analise.formula();
        List<CondicaoRelatorio> condicoes = new ArrayList<>();
        List<CondicaoRelatorio> naoTraduzidas = new ArrayList<>();
        if (formula != null) {
            for (CondicaoTraduzida c : formula.condicoes()) {
                CondicaoRelatorio cr = condicao(c);
                condicoes.add(cr);
                if (c.situacao() == Situacao.NAO_TRADUZIDA) {
                    naoTraduzidas.add(cr);
                }
            }
        }
        List<String> caminho = analise.caminhoDeDados() == null ? List.of()
                : analise.caminhoDeDados().stream().map(PontoNoCodigo::jimple).toList();
        return new FluxoRelatorio(f.id(), ponto(f.source()), ponto(f.sink()), caminho, condicoes, naoTraduzidas,
                formula == null ? List.of() : formula.lacunas(),
                formula == null ? Map.of() : new TreeMap<>(formula.variaveis()), r.veredito().name(),
                new TreeMap<>(r.modelo()), r.conflito(), r.motivo(), Map.of("z3", r.tempoZ3Ms()),
                f.caminhos().size(), analise.caminhosAnalisados(), analise.completo());
    }

    private static CondicaoRelatorio condicao(CondicaoTraduzida c) {
        return new CondicaoRelatorio(c.origem().jimpleCurto(), c.origem().ramo(), c.smt(), c.situacao().name(),
                c.origem().linha(), c.motivo(),
                // SootMethod.getSignature(): assinatura completa, ex.: "<pacote.Classe: void onClick(android.view.View)>"
                c.origem().metodo().getSignature());
    }

    private static Ponto ponto(PontoNoCodigo p) {
        return new Ponto(p.assinaturaMetodo(), p.jimple(), p.linha());
    }

    /** Conta os vereditos (em Python: {@code Counter(f.veredito for f in fluxos)}). */
    static Resumo resumir(List<FluxoRelatorio> fluxos) {
        int sat = 0;
        int unsat = 0;
        int unknown = 0;
        for (FluxoRelatorio f : fluxos) {
            switch (Veredito.valueOf(f.veredito())) {
                case SAT -> sat++;
                case UNSAT -> unsat++;
                case UNKNOWN -> unknown++;
            }
        }
        return new Resumo(fluxos.size(), sat, unsat, unknown);
    }
}
