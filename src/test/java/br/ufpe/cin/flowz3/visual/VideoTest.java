package br.ufpe.cin.flowz3.visual;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Vídeo da tela (V5): o protocolo do scrcpy 5, o formato mandado à página e a rota {@code /api/video}
 * com uma fonte falsa (sem aparelho nem scrcpy).
 */
class VideoTest {

    private static final byte[] SPS_PPS = {0, 0, 0, 1, 0x67, 0x42, (byte) 0xc0, 0x29, 0, 0, 0, 1, 0x68, 1};
    private static final byte[] IDR = {0, 0, 0, 1, 0x65, 9, 9};
    private static final byte[] P = {0, 0, 0, 1, 0x41, 7};

    /** Monta bytes como o scrcpy-server 5.0.1 manda (conferido no emulador). */
    private static byte[] fluxoDoScrcpy() throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(bytes);
        out.writeBytes("h264");
        out.writeInt(0x80000000); // sessão
        out.writeInt(590);
        out.writeInt(1280);
        pacote(out, LeitorDoScrcpy.BIT_CONFIG, SPS_PPS);
        pacote(out, LeitorDoScrcpy.BIT_CHAVE | 1000, IDR);
        pacote(out, 2000, P);
        return bytes.toByteArray();
    }

    private static void pacote(DataOutputStream out, long cabecalho, byte[] dados) throws IOException {
        out.writeLong(cabecalho);
        out.writeInt(dados.length);
        out.write(dados);
    }

    @Test
    void leOProtocoloDoScrcpy() throws IOException {
        LeitorDoScrcpy leitor = new LeitorDoScrcpy(new ByteArrayInputStream(fluxoDoScrcpy()));
        assertEquals("h264", leitor.lerCodec());
        PacoteDeVideo sessao = leitor.proximo();
        assertEquals(PacoteDeVideo.Tipo.SESSAO, sessao.tipo());
        assertEquals(590, sessao.largura());
        assertEquals(1280, sessao.altura());
        assertEquals(PacoteDeVideo.Tipo.CONFIG, leitor.proximo().tipo());
        PacoteDeVideo chave = leitor.proximo();
        assertEquals(PacoteDeVideo.Tipo.CHAVE, chave.tipo());
        assertArrayEquals(IDR, chave.dados());
        assertEquals(PacoteDeVideo.Tipo.DELTA, leitor.proximo().tipo());
        assertThrows(EOFException.class, leitor::proximo, "fim do vídeo");
    }

    @Test
    void recusaTamanhoAbsurdo() throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(bytes);
        out.writeLong(0);
        out.writeInt(LeitorDoScrcpy.MAXIMO_POR_PACOTE + 1);
        assertThrows(IOException.class, new LeitorDoScrcpy(new ByteArrayInputStream(bytes.toByteArray()))::proximo);
    }

    @Test
    void formatoParaONavegador() throws IOException {
        DataInputStream sessao = new DataInputStream(new ByteArrayInputStream(PacoteDeVideo.sessao(590, 1280).paraNavegador()));
        assertEquals(1, sessao.readUnsignedByte());
        assertEquals(8, sessao.readInt());
        assertEquals(590, sessao.readInt());
        assertEquals(1280, sessao.readInt());
        byte[] chave = new PacoteDeVideo(PacoteDeVideo.Tipo.CHAVE, 0, 0, IDR).paraNavegador();
        assertEquals(3, chave[0]);
        assertEquals(5 + IDR.length, chave.length);
    }

    @Test
    void tamanhoDaTelaPrefereOOverride() {
        assertArrayEquals(new int[] {1080, 2340}, VideoScrcpy.tamanhoDaTela("Physical size: 1080x2340\n"));
        assertArrayEquals(new int[] {720, 1560},
                VideoScrcpy.tamanhoDaTela("Physical size: 1080x2340\nOverride size: 720x1560\n"));
        assertThrows(IllegalArgumentException.class, () -> VideoScrcpy.tamanhoDaTela("error: no devices"));
    }

    @Test
    void comandoDoServidorSoComVideo() {
        List<String> c = VideoScrcpy.comandoDoServidor("adb", "emulator-5554", "5.0.1", "0a2b3c4d", 1280, 60);
        assertEquals(List.of("adb", "-s", "emulator-5554", "shell"), c.subList(0, 4));
        assertTrue(c.contains("5.0.1"), "a versão tem que ser a do cliente");
        for (String opcao : List.of("scid=0a2b3c4d", "audio=false", "control=false", "send_stream_meta=true",
                "send_frame_meta=true", "send_dummy_byte=false", "video_codec=h264", "max_size=1280", "max_fps=60")) {
            assertTrue(c.contains(opcao), opcao);
        }
    }

    @Test
    void versaoDoScrcpy() {
        assertEquals(Optional.of("5.0.1"), FerramentaScrcpy.versaoNoTexto("scrcpy 5.0.1 <https://github.com/Genymobile/scrcpy>\n"));
        assertEquals(Optional.of("2.4"), FerramentaScrcpy.versaoNoTexto("scrcpy 2.4"));
        assertEquals(Optional.empty(), FerramentaScrcpy.versaoNoTexto("comando não encontrado"));
    }

    /** Fonte falsa: entrega pacotes fixos e depois termina. */
    private static final class FonteFalsa implements FonteDeVideo {
        @Override
        public Optional<String> motivoIndisponivel() {
            return Optional.empty();
        }

        @Override
        public Sessao abrir() {
            Deque<PacoteDeVideo> fila = new ArrayDeque<>(List.of(PacoteDeVideo.sessao(590, 1280),
                    new PacoteDeVideo(PacoteDeVideo.Tipo.CONFIG, 0, 0, SPS_PPS),
                    new PacoteDeVideo(PacoteDeVideo.Tipo.CHAVE, 0, 0, IDR)));
            return new Sessao() {
                @Override public String codec() { return "h264"; }
                @Override public int[] tamanhoDoAparelho() { return new int[] {1080, 2340}; }
                @Override public PacoteDeVideo proximo() throws IOException {
                    if (fila.isEmpty()) {
                        throw new EOFException("fim");
                    }
                    return fila.poll();
                }
                @Override public void close() { }
            };
        }
    }

    private static HttpResponse<byte[]> pedirVideo(ServidorVisual servidor) throws Exception {
        return HttpClient.newHttpClient().send(HttpRequest.newBuilder(
                URI.create("http://localhost:" + servidor.porta() + "/api/video")).build(), HttpResponse.BodyHandlers.ofByteArray());
    }

    private static ServidorVisual servidor(Path raiz) throws IOException {
        Path apks = Files.createDirectories(raiz.resolve("apks"));
        var aparelho = new ServidorVisualTest.AparelhoFalso(UtilitariosVisuaisTest.png(10, 20));
        return new ServidorVisual(0, aparelho, new TelaAndroid(aparelho, 20),
                new CatalogoDeApps(apks, raiz, raiz, Optional.empty()));
    }

    @Test
    void rotaDeVideoTransmiteOsPacotes(@TempDir Path raiz) throws Exception {
        try (ServidorVisual servidor = servidor(raiz).comVideo(new FonteFalsa())) {
            servidor.iniciar();
            HttpResponse<byte[]> r = pedirVideo(servidor);
            assertEquals(200, r.statusCode());
            assertEquals("1080", r.headers().firstValue("X-Largura").orElse(""));
            assertEquals("2340", r.headers().firstValue("X-Altura").orElse(""));
            DataInputStream corpo = new DataInputStream(new ByteArrayInputStream(r.body()));
            int[] tipos = new int[3];
            for (int i = 0; i < 3; i++) {
                tipos[i] = corpo.readUnsignedByte();
                corpo.skipNBytes(corpo.readInt());
            }
            assertArrayEquals(new int[] {1, 2, 3}, tipos);
            assertEquals(0, corpo.available(), "nada além dos 3 pacotes");
        }
    }

    @Test
    void semVideoResponde503(@TempDir Path raiz) throws Exception {
        try (ServidorVisual servidor = servidor(raiz)) {
            servidor.iniciar();
            assertEquals(503, pedirVideo(servidor).statusCode(), "a página volta para as capturas");
        }
    }
}
