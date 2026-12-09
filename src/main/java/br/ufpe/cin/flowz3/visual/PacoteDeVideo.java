package br.ufpe.cin.flowz3.visual;

import java.nio.ByteBuffer;

/**
 * Um pedaço do vídeo da tela do aparelho, já separado pelo {@link LeitorDoScrcpy}.
 *
 * @param tipo    o que o pacote carrega
 * @param largura largura do vídeo (só em {@link Tipo#SESSAO}; 0 nos outros)
 * @param altura  altura do vídeo (só em {@link Tipo#SESSAO}; 0 nos outros)
 * @param dados   bytes H.264 no formato Annex-B ({@code 00 00 00 01} antes de cada unidade); vazio na sessão
 */
public record PacoteDeVideo(Tipo tipo, int largura, int altura, byte[] dados) {

    /** O que um pacote carrega. O número é o código mandado ao navegador (veja {@link #paraNavegador()}). */
    public enum Tipo {
        /** Começo de uma sessão: o tamanho do vídeo (muda se a tela girar). */
        SESSAO(1),
        /** Configuração do decodificador: SPS e PPS do H.264 (como o "cabeçalho" do vídeo). */
        CONFIG(2),
        /** Quadro-chave: dá para decodificar sozinho (com a config). */
        CHAVE(3),
        /** Quadro que só guarda a diferença para o anterior. */
        DELTA(4);

        final int codigo;

        Tipo(int codigo) {
            this.codigo = codigo;
        }
    }

    /** Pacote de sessão com o tamanho do vídeo. */
    public static PacoteDeVideo sessao(int largura, int altura) {
        return new PacoteDeVideo(Tipo.SESSAO, largura, altura, new byte[0]);
    }

    /**
     * O pacote no formato que a página lê: 1 byte com o tipo, 4 bytes com o tamanho (big-endian) e os
     * dados. Na sessão, os dados são a largura e a altura (4 bytes cada). Em Python seria
     * {@code struct.pack(">BI", tipo, len(dados)) + dados}.
     */
    public byte[] paraNavegador() {
        byte[] corpo = tipo == Tipo.SESSAO
                ? ByteBuffer.allocate(8).putInt(largura).putInt(altura).array()
                : dados;
        return ByteBuffer.allocate(5 + corpo.length).put((byte) tipo.codigo).putInt(corpo.length).put(corpo).array();
    }
}
