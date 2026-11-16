package br.ufpe.cin.flowz3.condicoes;

import java.util.Set;

/**
 * Métodos da API do Android que devolvem algo que o <b>usuário</b> controla na tela.
 *
 * <p>Um valor que vem de um desses métodos, chamado sobre um campo da Activity (ex.:
 * {@code this.campoCupom.getText()}), vira uma variável livre <b>exata</b> do Z3: o usuário pode
 * digitar/marcar qualquer valor, e o modelo do Z3 diz qual. É isso que a etapa 2 usa para montar
 * a meta ("digite VIP000 no campo cupom").
 *
 * <p>É conhecimento sobre o Android, não sobre os apps de teste: vale para qualquer APK.
 */
final class EntradasDaInterface {

    /** {@code TextView.getText()}, {@code CompoundButton.isChecked()}, {@code ProgressBar.getProgress()} etc. */
    private static final Set<String> GETTERS = Set.of(
            "getText", "isChecked", "getProgress", "getRating", "getSelectedItemPosition", "getValue");

    private EntradasDaInterface() {
    }

    /** Diz se o método (sem argumentos) lê um valor que o usuário controla. */
    static boolean ehLeituraDaTela(String nomeDoMetodo, int argumentos) {
        return argumentos == 0 && GETTERS.contains(nomeDoMetodo);
    }
}
