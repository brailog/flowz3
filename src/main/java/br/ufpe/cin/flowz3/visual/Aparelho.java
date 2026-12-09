package br.ufpe.cin.flowz3.visual;

import java.io.IOException;
import java.nio.file.Path;

/**
 * Um aparelho Android (emulador ou celular) que o visualizador consegue ver e controlar.
 *
 * <p>É uma interface (em Python seria uma classe abstrata ou um {@code Protocol}) para que os
 * testes possam usar um aparelho falso, sem emulador. A implementação real é {@link AparelhoAdb},
 * que fala com o aparelho pelo {@code adb}.
 *
 * <p>As coordenadas são sempre em <b>pixels do aparelho</b> (ex.: 1080 x 2340), não da página.
 */
public interface Aparelho {

    /** Nome legível do aparelho (ex.: {@code emulator-5554}), ou {@code null} se não há nenhum conectado. */
    String identificacao() throws IOException;

    /** Captura a tela atual como PNG. */
    byte[] capturarTelaPng() throws IOException;

    /** Toque rápido no ponto (x, y). */
    void tocar(int x, int y) throws IOException;

    /** Arrasta o dedo de (x1, y1) até (x2, y2) em {@code duracaoMs} milissegundos (rolar a tela, por exemplo). */
    void arrastar(int x1, int y1, int x2, int y2, int duracaoMs) throws IOException;

    /** Digita o texto no campo que está com o foco. Aceita só caracteres ASCII imprimíveis. */
    void digitar(String texto) throws IOException;

    /** Aperta uma tecla pelo código do Android ({@code KeyEvent.KEYCODE_*}, ex.: 4 = voltar). */
    void tecla(int codigo) throws IOException;

    /** Diz se o pacote (ex.: {@code br.exemplo.app}) está instalado no aparelho. */
    boolean instalado(String pacote) throws IOException;

    /** Instala (ou reinstala) o APK, concedendo as permissões pedidas. */
    void instalar(Path apk) throws IOException;

    /** Abre a tela inicial (launcher) do app. */
    void abrir(String pacote) throws IOException;
}
