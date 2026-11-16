/**
 * Extração de condições de caminho (a partir da F1.2 e F1.3).
 *
 * <p>Papel futuro deste pacote: para cada comando ({@code Unit}) de um caminho do FlowDroid,
 * descobrir de quais {@code IfStmt} ele depende e qual ramo foi tomado, e traduzir cada condição
 * para uma fórmula do Z3.
 *
 * <p>Regra de soundiness (ver REGRAS.md): condição que não sabemos traduzir vira variável
 * <b>livre</b> no Z3, nunca {@code false}, e fica registrada em {@code condicoes_nao_traduzidas}.
 */
package br.ufpe.cin.flowz3.condicoes;
