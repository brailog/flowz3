package br.ufpe.cin.flowz3.condicoes;

import br.ufpe.cin.flowz3.flowdroid.FluxoTaint;

import java.util.List;

/**
 * As condições de controle de um fluxo do FlowDroid.
 *
 * @param fluxo     o fluxo analisado
 * @param condicoes {@code if}s (com ramo) que precisam valer para o caminho acontecer, na ordem do
 *                  código; a conjunção ("e") delas é o que vai para o Z3
 * @param avisos    limitações encontradas (comandos fora do método do sink, {@code switch}
 *                  ignorado, caminho ausente...). Cada aviso significa "pode haver menos
 *                  condições do que o real", o que é seguro, mas deve aparecer no relatório
 */
public record CondicoesDoFluxo(FluxoTaint fluxo, List<CondicaoDeControle> condicoes, List<String> avisos) {

    /** Garante listas imutáveis. */
    public CondicoesDoFluxo {
        condicoes = List.copyOf(condicoes);
        avisos = List.copyOf(avisos);
    }
}
