/**
 * Extração de condições de caminho.
 *
 * <p>F1.2 (pronta): {@link br.ufpe.cin.flowz3.condicoes.ExtratorDeCondicoesDeControle} acha, para
 * cada comando do caminho de um fluxo, os {@code if} que o guardam e o ramo tomado
 * ({@link br.ufpe.cin.flowz3.condicoes.DependenciaDeControle}), por enquanto só dentro do método
 * do sink.
 *
 * <p>F1.3 (pronta, inteiros): {@link br.ufpe.cin.flowz3.condicoes.TradutorDeCondicoes} traduz
 * cada condição para uma fórmula do Z3, seguindo as variáveis até a origem
 * ({@code Integer.parseInt} do texto de um campo, parâmetro, campo, retorno de chamada) e
 * classificando-a como {@link br.ufpe.cin.flowz3.condicoes.Situacao#EXATA EXATA},
 * {@code APROXIMADA} ou {@code NAO_TRADUZIDA}. Aritmética não é traduzida de propósito: o
 * {@code int} do Java dá a volta (overflow) e o inteiro do Z3 não.
 *
 * <p>F1.5 (pronta, strings e booleanos): {@link br.ufpe.cin.flowz3.condicoes.ResolvedorDeTextos} e
 * {@link br.ufpe.cin.flowz3.condicoes.ResolvedorDeBooleanos} levam {@code equals}, {@code length},
 * {@code startsWith}, {@code endsWith}, {@code contains}, {@code isEmpty} para a teoria de strings
 * do Z3, e {@code boolean}, {@code isChecked()}, {@code &}, {@code |}, {@code ^} para a lógica
 * booleana. Valores lidos da tela ({@link br.ufpe.cin.flowz3.condicoes.EntradasDaInterface}),
 * parâmetros e campos viram variáveis livres exatas; retornos de outros métodos, aproximadas.
 * Um {@code ||}, que não vira condição simples, é registrado como lacuna.
 *
 * <p>Próxima: interprocedural, laços e todos os caminhos (F1.7).
 *
 * <p>Regra de soundiness (ver REGRAS.md): condição que não sabemos traduzir vira variável
 * <b>livre</b> no Z3, nunca {@code false}, e fica registrada em {@code condicoes_nao_traduzidas}.
 * Do mesmo jeito, um desvio que não analisamos (laço, {@code switch}, outro método) só pode
 * <b>deixar de</b> gerar condição, nunca gerar uma condição a mais.
 */
package br.ufpe.cin.flowz3.condicoes;
