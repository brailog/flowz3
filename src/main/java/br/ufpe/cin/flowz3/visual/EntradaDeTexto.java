package br.ufpe.cin.flowz3.visual;

/**
 * Prepara um texto para o comando {@code adb shell input text}.
 *
 * <p>Esse comando tem duas armadilhas:
 * <ol>
 *   <li>O {@code adb shell} junta os argumentos e entrega a linha a um shell <b>dentro do aparelho</b>;
 *       então aspas, {@code ;}, {@code &} etc. precisam ser protegidos. Usamos aspas simples, como o
 *       {@code shlex.quote} do Python: {@code it's} vira {@code 'it'\''s'}.</li>
 *   <li>O {@code input text} não aceita espaço: espaço se escreve {@code %s}.</li>
 * </ol>
 * Só caracteres ASCII imprimíveis funcionam; acentos o {@code input text} não sabe digitar.
 */
public final class EntradaDeTexto {

    private EntradaDeTexto() {
    }

    /**
     * Diz se o {@code input text} consegue digitar este texto (ASCII imprimível, não vazio).
     */
    public static boolean digitavel(String texto) {
        if (texto == null || texto.isEmpty()) {
            return false;
        }
        return texto.chars().allMatch(c -> c >= 0x20 && c < 0x7f);
    }

    /**
     * Converte o texto no argumento a passar depois de {@code input text}.
     *
     * @throws IllegalArgumentException se o texto não for {@link #digitavel digitável}
     */
    public static String paraArgumentoDoAdb(String texto) {
        if (!digitavel(texto)) {
            throw new IllegalArgumentException("só dá para digitar texto ASCII sem acentos e não vazio");
        }
        String semEspacos = texto.replace(" ", "%s");
        return "'" + semEspacos.replace("'", "'\\''") + "'";
    }
}
