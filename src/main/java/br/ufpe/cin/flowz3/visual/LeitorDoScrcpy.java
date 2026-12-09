package br.ufpe.cin.flowz3.visual;

import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

/**
 * Lê o vídeo que o servidor do scrcpy (versão 5) manda pelo socket, com
 * {@code send_stream_meta=true} e {@code send_frame_meta=true}:
 * <pre>
 *   4 bytes            nome do codec em ASCII ("h264")
 *   depois, repetido:  cabeçalho de 12 bytes (+ dados)
 *     sessão: bit 63 ligado; bytes 4..7 = largura, 8..11 = altura; sem dados
 *     vídeo:  8 bytes = PTS com bits de marcação (62 = config, 61 = quadro-chave)
 *             4 bytes = tamanho N, depois N bytes H.264 (Annex-B)
 * </pre>
 * Conferido à mão contra o scrcpy 5.0.1 no emulador. O cabeçalho importa: sem ele, só dá para
 * saber onde um quadro termina quando o próximo começa, e com a tela parada o último ficaria preso.
 */
final class LeitorDoScrcpy {

    static final long BIT_SESSAO = 1L << 63;
    static final long BIT_CONFIG = 1L << 62;
    static final long BIT_CHAVE = 1L << 61;
    /** Um quadro maior que isso é erro de protocolo (o 1080p comum fica abaixo de 1 MB). */
    static final int MAXIMO_POR_PACOTE = 16 * 1024 * 1024;

    /** {@code DataInputStream} lê inteiros big-endian, como o {@code struct.unpack(">Q", ...)} do Python. */
    private final DataInputStream entrada;

    LeitorDoScrcpy(InputStream entrada) {
        this.entrada = new DataInputStream(entrada);
    }

    /** Os 4 bytes iniciais: o nome do codec (ex.: {@code h264}). */
    String lerCodec() throws IOException {
        byte[] nome = new byte[4];
        entrada.readFully(nome); // EOFException se o servidor fechou antes de mandar
        return new String(nome, StandardCharsets.US_ASCII).trim();
    }

    /** O próximo pacote; lança {@link java.io.EOFException} quando o vídeo acaba. */
    PacoteDeVideo proximo() throws IOException {
        long cabecalho = entrada.readLong();
        if ((cabecalho & BIT_SESSAO) != 0) {
            int largura = (int) cabecalho; // os 4 bytes de baixo do long
            int altura = entrada.readInt();
            return PacoteDeVideo.sessao(largura, altura);
        }
        int tamanho = entrada.readInt();
        if (tamanho < 0 || tamanho > MAXIMO_POR_PACOTE) {
            throw new IOException("pacote de vídeo com tamanho inválido: " + tamanho);
        }
        byte[] dados = new byte[tamanho];
        entrada.readFully(dados);
        PacoteDeVideo.Tipo tipo = (cabecalho & BIT_CONFIG) != 0 ? PacoteDeVideo.Tipo.CONFIG
                : (cabecalho & BIT_CHAVE) != 0 ? PacoteDeVideo.Tipo.CHAVE
                : PacoteDeVideo.Tipo.DELTA;
        return new PacoteDeVideo(tipo, 0, 0, dados);
    }
}
