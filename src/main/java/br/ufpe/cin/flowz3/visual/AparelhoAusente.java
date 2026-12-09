package br.ufpe.cin.flowz3.visual;

import java.io.IOException;
import java.nio.file.Path;

/**
 * "Aparelho" do modo demonstração ({@code --sem-aparelho}): não há Android nenhum. O visualizador
 * mostra só os resultados já gerados (código, grafo, fluxos e métrica); a tela do aparelho mostra
 * {@link #MOTIVO} e os botões de ação respondem com o mesmo texto.
 *
 * <p>Existe para a imagem Docker, que não traz adb nem emulador. Em Python seria um objeto falso
 * cujos métodos só fazem {@code raise IOError(MOTIVO)}.
 */
public final class AparelhoAusente implements Aparelho {

    /** Texto mostrado no lugar da tela e nos avisos. */
    public static final String MOTIVO = "Modo demonstração: sem aparelho Android. Código, grafo, fluxos e "
            + "métrica vêm dos resultados já gerados; para usar a tela, rode o visualizador fora do contêiner "
            + "com um emulador (./flowz3.sh -v).";

    /** Sem aparelho: {@code null}, como o {@link AparelhoAdb} quando nada está conectado. */
    @Override
    public String identificacao() {
        return null;
    }

    /** Sempre falha com {@link #MOTIVO}: não há aparelho. */
    @Override
    public byte[] capturarTelaPng() throws IOException {
        throw new IOException(MOTIVO);
    }

    /** Sempre falha com {@link #MOTIVO}: não há aparelho. */
    @Override
    public void tocar(int x, int y) throws IOException {
        throw new IOException(MOTIVO);
    }

    /** Sempre falha com {@link #MOTIVO}: não há aparelho. */
    @Override
    public void arrastar(int x1, int y1, int x2, int y2, int duracaoMs) throws IOException {
        throw new IOException(MOTIVO);
    }

    /** Sempre falha com {@link #MOTIVO}: não há aparelho. */
    @Override
    public void digitar(String texto) throws IOException {
        throw new IOException(MOTIVO);
    }

    /** Sempre falha com {@link #MOTIVO}: não há aparelho. */
    @Override
    public void tecla(int codigo) throws IOException {
        throw new IOException(MOTIVO);
    }

    /** Sem aparelho, nada está instalado. */
    @Override
    public boolean instalado(String pacote) {
        return false;
    }

    /** Sempre falha com {@link #MOTIVO}: não há aparelho. */
    @Override
    public void instalar(Path apk) throws IOException {
        throw new IOException(MOTIVO);
    }

    /** Sempre falha com {@link #MOTIVO}: não há aparelho. */
    @Override
    public void abrir(String pacote) throws IOException {
        throw new IOException(MOTIVO);
    }
}
