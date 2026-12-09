package br.ufpe.cin.flowz3.relatorio;

import java.util.List;
import java.util.Map;

/**
 * O {@code analise.json} inteiro: um relatório por APK.
 *
 * <p>Os nomes dos componentes viram as chaves do JSON em {@code snake_case}
 * ({@code temposMs} → {@code tempos_ms}); ver {@link EscritorJson}.
 *
 * @param apk          nome do arquivo analisado (sem a pasta)
 * @param ferramentas  versões usadas, ex.: {@code {"flowdroid": "2.15.1", "z3": "4.15.4.0"}}
 * @param configuracao parâmetros da análise (k, timeout...)
 * @param fluxos       um item por fluxo source→sink encontrado pelo FlowDroid
 * @param resumo       contagem por veredito
 * @param temposMs     tempo de cada etapa, em milissegundos
 */
public record Relatorio(String apk, Map<String, String> ferramentas, Configuracao configuracao,
                        List<FluxoRelatorio> fluxos, Resumo resumo, Map<String, Long> temposMs) {

    /**
     * Parâmetros da análise, gravados no JSON para que o resultado possa ser reproduzido.
     *
     * @param k            quantas vezes cada laço é desenrolado
     * @param timeoutMs    timeout de cada consulta ao Z3
     * @param sourcesSinks arquivo de sources e sinks usado
     * @param taintWrapper resumo de bibliotecas usado pelo FlowDroid (muda quais fluxos ele acha)
     */
    public record Configuracao(int k, int timeoutMs, String sourcesSinks, String taintWrapper) { }

    /** Quantos fluxos deram cada veredito. */
    public record Resumo(int total, int sat, int unsat, int unknown) { }
}
