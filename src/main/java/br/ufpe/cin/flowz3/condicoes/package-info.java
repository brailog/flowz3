/**
 * Extração de condições de caminho.
 *
 * <p>F1.2 (pronta): {@link br.ufpe.cin.flowz3.condicoes.ExtratorDeCondicoesDeControle} acha, para
 * cada comando do caminho de um fluxo, os {@code if} que o guardam e o ramo tomado
 * ({@link br.ufpe.cin.flowz3.condicoes.DependenciaDeControle}), por enquanto só dentro do método
 * do sink.
 *
 * <p>F1.3 (próxima): traduzir cada condição para uma fórmula do Z3.
 *
 * <p>Regra de soundiness (ver REGRAS.md): condição que não sabemos traduzir vira variável
 * <b>livre</b> no Z3, nunca {@code false}, e fica registrada em {@code condicoes_nao_traduzidas}.
 * Do mesmo jeito, um desvio que não analisamos (laço, {@code switch}, outro método) só pode
 * <b>deixar de</b> gerar condição, nunca gerar uma condição a mais.
 */
package br.ufpe.cin.flowz3.condicoes;
