package br.ufpe.cin.flowz3.visual;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Vídeo da tela pelo servidor do scrcpy (V5): H.264 de verdade, 30 a 60 quadros por segundo, no lugar
 * das capturas PNG do adb (~7 por segundo).
 *
 * <p>Passo a passo de cada {@link #abrir()}, todos pelo {@code adb}:
 * <ol>
 *   <li>{@code adb push scrcpy-server /data/local/tmp/...}: de novo a cada vez, porque o servidor
 *       <b>apaga o próprio jar</b> ao iniciar;</li>
 *   <li>{@code adb forward tcp:0 localabstract:scrcpy_<scid>}: uma porta local livre que leva ao
 *       socket do servidor no aparelho (o {@code scid} distingue esta sessão de outras, como a
 *       janela do scrcpy aberta pelo {@code rodar-apps.sh});</li>
 *   <li>{@code adb shell CLASSPATH=... app_process / com.genymobile.scrcpy.Server <versão> ...}: inicia
 *       o servidor só com vídeo (sem áudio e sem controle: o toque continua pelo {@link AparelhoAdb});</li>
 *   <li>conecta na porta local e lê com o {@link LeitorDoScrcpy}.</li>
 * </ol>
 */
public final class VideoScrcpy implements FonteDeVideo {

    private static final Logger LOG = LoggerFactory.getLogger(VideoScrcpy.class);
    private static final String DESTINO = "/data/local/tmp/flowz3-scrcpy-server.jar";
    private static final Duration RAPIDO = Duration.ofSeconds(15);
    /** O servidor leva ~1 s para abrir o socket; tentamos conectar por até 5 s. */
    private static final int TENTATIVAS = 50;
    private static final Pattern TAMANHO = Pattern.compile("(Override|Physical) size: (\\d+)x(\\d+)");

    private final String adb;
    private final Aparelho aparelho;
    private final Optional<FerramentaScrcpy> scrcpy;
    private final int tamanhoMaximo;
    private final int fpsMaximo;
    private final SecureRandom sorteio = new SecureRandom();

    /**
     * @param adb           caminho do {@code adb}
     * @param aparelho      de onde vem o serial em uso
     * @param scrcpy        o servidor do scrcpy, se foi encontrado
     * @param tamanhoMaximo maior lado do vídeo em pixels (ex.: 1280; reduz a banda e o trabalho do encoder)
     * @param fpsMaximo     máximo de quadros por segundo
     */
    public VideoScrcpy(String adb, Aparelho aparelho, Optional<FerramentaScrcpy> scrcpy, int tamanhoMaximo, int fpsMaximo) {
        this.adb = adb;
        this.aparelho = aparelho;
        this.scrcpy = scrcpy;
        this.tamanhoMaximo = tamanhoMaximo;
        this.fpsMaximo = fpsMaximo;
    }

    @Override
    public Optional<String> motivoIndisponivel() {
        return scrcpy.isPresent() ? Optional.empty()
                : Optional.of("scrcpy não encontrado (instale o scrcpy ou use --scrcpy-server)");
    }

    @Override
    public Sessao abrir() throws IOException {
        FerramentaScrcpy ferramenta = scrcpy.orElseThrow(() -> new IOException(motivoIndisponivel().orElse("")));
        String serial = aparelho.identificacao();
        if (serial == null) {
            throw new IOException("nenhum aparelho conectado");
        }
        int[] tamanho = tamanhoDaTela(adbTexto(serial, "shell", "wm", "size"));
        adbTexto(serial, "push", ferramenta.servidor().toString(), DESTINO);
        String scid = String.format("%08x", sorteio.nextInt() & 0x7fffffff); // 31 bits, em hexadecimal
        int porta = Integer.parseInt(adbTexto(serial, "forward", "tcp:0", "localabstract:scrcpy_" + scid).strip());
        Process servidor = null;
        try {
            servidor = new ProcessBuilder(comandoDoServidor(adb, serial, ferramenta.versao(), scid, tamanhoMaximo, fpsMaximo))
                    .redirectErrorStream(true).start();
            registrarSaida(servidor);
            return conectar(serial, porta, servidor, tamanho);
        } catch (IOException e) {
            if (servidor != null) {
                servidor.destroy();
            }
            removerForward(serial, porta);
            throw e;
        }
    }

    /** O comando que inicia o servidor no aparelho (separado para os testes conferirem as opções). */
    static List<String> comandoDoServidor(String adb, String serial, String versao, String scid, int tamanhoMaximo, int fps) {
        List<String> comando = new ArrayList<>(List.of(adb, "-s", serial, "shell", "CLASSPATH=" + DESTINO,
                "app_process", "/", "com.genymobile.scrcpy.Server", versao, "scid=" + scid, "log_level=info",
                "tunnel_forward=true", "audio=false", "control=false", "cleanup=true",
                "send_device_meta=false", "send_dummy_byte=false", "send_stream_meta=true", "send_frame_meta=true",
                "video_codec=h264", "max_size=" + tamanhoMaximo, "max_fps=" + fps));
        return comando;
    }

    /**
     * Lê o tamanho de {@code adb shell wm size}. O "Override" (tamanho trocado à mão) vale mais que o
     * "Physical", porque é o que o {@code input tap} usa.
     */
    static int[] tamanhoDaTela(String saidaDoWmSize) {
        int[] fisico = null;
        Matcher m = TAMANHO.matcher(saidaDoWmSize);
        while (m.find()) {
            int[] t = {Integer.parseInt(m.group(2)), Integer.parseInt(m.group(3))};
            if (m.group(1).equals("Override")) {
                return t;
            }
            fisico = t;
        }
        if (fisico == null) {
            throw new IllegalArgumentException("saída inesperada de 'wm size': " + saidaDoWmSize.strip());
        }
        return fisico;
    }

    /**
     * Conecta na porta do {@code adb forward}. Enquanto o servidor não abriu o socket, o adb aceita a
     * conexão e fecha em seguida (lemos EOF): aí esperamos 100 ms e tentamos de novo.
     */
    private Sessao conectar(String serial, int porta, Process servidor, int[] tamanho) throws IOException {
        IOException ultimo = null;
        for (int i = 0; i < TENTATIVAS && servidor.isAlive(); i++) {
            Socket socket = new Socket(InetAddress.getLoopbackAddress(), porta);
            try {
                LeitorDoScrcpy leitor = new LeitorDoScrcpy(socket.getInputStream());
                String codec = leitor.lerCodec();
                return new SessaoScrcpy(serial, porta, servidor, socket, leitor, codec, tamanho);
            } catch (EOFException e) {
                ultimo = e;
                socket.close();
                dormir(100);
            }
        }
        throw new IOException("o servidor do scrcpy não respondeu"
                + (servidor.isAlive() ? "" : " (encerrou; veja o log com -Dorg.slf4j.simpleLogger.defaultLogLevel=debug)"), ultimo);
    }

    /** A saída do servidor (ex.: "[server] INFO: Device: ...") vai para o log em nível debug. */
    private static void registrarSaida(Process servidor) {
        Thread leitor = new Thread(() -> {
            try (InputStream in = servidor.getInputStream()) {
                for (String linha : new String(in.readAllBytes(), StandardCharsets.UTF_8).split("\\R")) {
                    if (!linha.isBlank()) {
                        LOG.debug("scrcpy-server: {}", linha);
                    }
                }
            } catch (IOException e) {
                LOG.debug("saída do scrcpy-server encerrada: {}", e.getMessage());
            }
        }, "scrcpy-server-log");
        leitor.setDaemon(true);
        leitor.start();
    }

    private String adbTexto(String serial, String... argumentos) throws IOException {
        List<String> comando = new ArrayList<>(List.of(adb, "-s", serial));
        comando.addAll(List.of(argumentos));
        return ComandoExterno.executarTexto(comando, RAPIDO);
    }

    private void removerForward(String serial, int porta) {
        try {
            adbTexto(serial, "forward", "--remove", "tcp:" + porta);
        } catch (IOException e) {
            LOG.debug("não removi o forward tcp:{}: {}", porta, e.getMessage());
        }
    }

    private static void dormir(long ms) throws IOException {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("interrompido esperando o scrcpy", e);
        }
    }

    /** Uma transmissão: o processo do servidor, o forward e o socket. */
    private final class SessaoScrcpy implements Sessao {
        private final String serial;
        private final int porta;
        private final Process servidor;
        private final Socket socket;
        private final LeitorDoScrcpy leitor;
        private final String codec;
        private final int[] tamanho;

        SessaoScrcpy(String serial, int porta, Process servidor, Socket socket, LeitorDoScrcpy leitor, String codec, int[] tamanho) {
            this.serial = serial;
            this.porta = porta;
            this.servidor = servidor;
            this.socket = socket;
            this.leitor = leitor;
            this.codec = codec;
            this.tamanho = tamanho;
        }

        @Override
        public String codec() {
            return codec;
        }

        @Override
        public int[] tamanhoDoAparelho() {
            return tamanho.clone();
        }

        @Override
        public PacoteDeVideo proximo() throws IOException {
            return leitor.proximo();
        }

        /** Fechar o socket faz o servidor encerrar no aparelho; o destroy garante o processo local. */
        @Override
        public void close() {
            try {
                socket.close();
            } catch (IOException e) {
                LOG.debug("erro ao fechar o socket do vídeo: {}", e.getMessage());
            }
            servidor.destroy();
            removerForward(serial, porta);
        }
    }
}
