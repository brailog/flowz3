package br.ufpe.cin.flowz3.visual;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * {@link Aparelho} real, controlado pelo {@code adb} (Android Debug Bridge).
 *
 * <p>Cada operação vira um comando {@code adb -s <serial> ...}:
 * <ul>
 *   <li>tela: {@code adb exec-out screencap -p} (PNG direto na saída padrão, ~0,15 s no emulador);</li>
 *   <li>toque: {@code adb shell input tap x y}; arrastar: {@code input swipe};</li>
 *   <li>texto: {@code input text}; tecla: {@code input keyevent};</li>
 *   <li>abrir app: {@code monkey -p <pacote> -c android.intent.category.LAUNCHER 1}, que abre a
 *       atividade principal sem precisar saber o nome dela.</li>
 * </ul>
 * Funciona igual para emulador e celular conectado por USB ou Wi-Fi.
 */
public final class AparelhoAdb implements Aparelho {

    private static final Duration RAPIDO = Duration.ofSeconds(10);
    private static final Duration INSTALACAO = Duration.ofMinutes(2);

    private final String adb;
    private final String serialPreferido;
    /** Serial em uso; {@code volatile} porque a thread da tela e as do servidor leem ao mesmo tempo. */
    private volatile String serial;

    /**
     * @param adb             caminho do executável {@code adb}
     * @param serialPreferido serial escolhido pelo usuário ({@code --serial}), ou {@code null} para usar
     *                        o primeiro aparelho pronto
     */
    public AparelhoAdb(String adb, String serialPreferido) {
        this.adb = adb;
        this.serialPreferido = serialPreferido;
    }

    @Override
    public String identificacao() throws IOException {
        String atual = serial;
        if (atual != null) {
            return atual;
        }
        String saida = ComandoExterno.executarTexto(List.of(adb, "devices"), RAPIDO);
        serial = escolherSerial(saida, serialPreferido);
        return serial;
    }

    /**
     * Lê a saída de {@code adb devices} e escolhe o aparelho: o preferido, se estiver pronto, senão o
     * primeiro pronto. "Pronto" é o estado {@code device} (não {@code offline} nem {@code unauthorized}).
     *
     * @return o serial, ou {@code null} se nenhum aparelho servir
     */
    static String escolherSerial(String saidaDoAdbDevices, String preferido) {
        List<String> prontos = new ArrayList<>();
        for (String linha : saidaDoAdbDevices.split("\\R")) {
            String[] partes = linha.trim().split("\\s+");
            if (partes.length >= 2 && partes[1].equals("device")) {
                prontos.add(partes[0]);
            }
        }
        if (preferido != null) {
            return prontos.contains(preferido) ? preferido : null;
        }
        return prontos.isEmpty() ? null : prontos.get(0);
    }

    @Override
    public byte[] capturarTelaPng() throws IOException {
        return executar(RAPIDO, "exec-out", "screencap", "-p");
    }

    @Override
    public void tocar(int x, int y) throws IOException {
        shell("input", "tap", String.valueOf(x), String.valueOf(y));
    }

    @Override
    public void arrastar(int x1, int y1, int x2, int y2, int duracaoMs) throws IOException {
        shell("input", "swipe", String.valueOf(x1), String.valueOf(y1), String.valueOf(x2), String.valueOf(y2),
                String.valueOf(duracaoMs));
    }

    @Override
    public void digitar(String texto) throws IOException {
        shell("input", "text", EntradaDeTexto.paraArgumentoDoAdb(texto));
    }

    @Override
    public void tecla(int codigo) throws IOException {
        shell("input", "keyevent", String.valueOf(codigo));
    }

    @Override
    public boolean instalado(String pacote) throws IOException {
        // "pm path" escreve "package:/data/app/..." se o app existe, e nada (código 1) se não existe.
        try {
            return new String(executar(RAPIDO, "shell", "pm", "path", pacote)).contains("package:");
        } catch (IOException e) {
            if (identificacao() == null) {
                throw e; // sem aparelho é erro de verdade, não "app ausente"
            }
            return false;
        }
    }

    @Override
    public void instalar(Path apk) throws IOException {
        List<String> args = new ArrayList<>(List.of("install", "-r"));
        // -g concede as permissões do manifesto (ex.: SEND_SMS). Só no emulador: num celular de
        // verdade, os apps de teste mandariam SMS reais.
        if (identificacao() != null && identificacao().startsWith("emulator-")) {
            args.add("-g");
        }
        args.add(apk.toAbsolutePath().toString());
        executar(INSTALACAO, args.toArray(String[]::new));
    }

    @Override
    public void abrir(String pacote) throws IOException {
        shell("monkey", "-p", pacote, "-c", "android.intent.category.LAUNCHER", "1");
    }

    private void shell(String... comando) throws IOException {
        String[] args = new String[comando.length + 1];
        args[0] = "shell";
        System.arraycopy(comando, 0, args, 1, comando.length);
        executar(RAPIDO, args);
    }

    /** {@code adb -s <serial> args...}; se falhar, esquece o serial para procurar de novo na próxima vez. */
    private byte[] executar(Duration limite, String... args) throws IOException {
        String s = identificacao();
        if (s == null) {
            throw new IOException(serialPreferido == null
                    ? "nenhum aparelho conectado (ligue o emulador: apps-teste/rodar-apps.sh --emulador)"
                    : "aparelho " + serialPreferido + " não está conectado");
        }
        List<String> comando = new ArrayList<>(List.of(adb, "-s", s));
        comando.addAll(List.of(args));
        try {
            return ComandoExterno.executar(comando, limite);
        } catch (IOException e) {
            serial = null; // talvez o emulador tenha sido reiniciado; na próxima chamada procuramos de novo
            throw e;
        }
    }
}
