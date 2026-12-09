package br.ufpe.cin.flowz3.visual;

/**
 * Um passo que a pessoa pode fazer no aparelho para reproduzir um fluxo SAT.
 *
 * @param tipo     o que fazer
 * @param campo    nome do campo da tela (ex.: {@code campoNivel}), ou {@code null} em {@link Tipo#OUTRA}
 * @param valor    valor do modelo do Z3 (ex.: {@code 11}, {@code VIPABC}, {@code true})
 * @param texto    instrução pronta para mostrar, ex.: "Digite 11 no campo campoNivel"
 * @param variavel variável do modelo de onde veio o passo (ex.: {@code nivel})
 */
public record AcaoSugerida(Tipo tipo, String campo, String valor, String texto, String variavel) {

    /** Tipos de passo. */
    public enum Tipo {
        /** Escrever {@code valor} num campo de texto. */
        DIGITAR,
        /** Marcar a caixa (CheckBox, Switch...). */
        MARCAR,
        /** Deixar a caixa desmarcada. */
        DESMARCAR,
        /** Ajustar outro tipo de controle (ex.: barra de progresso) para {@code valor}. */
        AJUSTAR,
        /** A variável não vem da tela; só dá para descrever. */
        OUTRA
    }
}
