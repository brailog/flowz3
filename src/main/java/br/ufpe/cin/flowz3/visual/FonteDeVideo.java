package br.ufpe.cin.flowz3.visual;

import java.io.IOException;
import java.util.Optional;

/**
 * De onde vem o vídeo da tela para {@code /api/video}. A implementação real é {@link VideoScrcpy};
 * os testes usam uma fonte falsa. Cada aba aberta pede uma {@link Sessao} própria.
 */
public interface FonteDeVideo {

    /** Por que o vídeo não está disponível (ex.: scrcpy não instalado), ou vazio se está. */
    Optional<String> motivoIndisponivel();

    /** Começa uma transmissão nova (lança {@link IOException} se o aparelho ou o scrcpy falharem). */
    Sessao abrir() throws IOException;

    /** Uma transmissão em andamento. Feche para parar o servidor no aparelho. */
    interface Sessao extends AutoCloseable {

        /** Nome do codec que o aparelho mandou (ex.: {@code h264}). */
        String codec();

        /** Largura e altura reais da tela do aparelho, em pixels (o vídeo pode vir reduzido). */
        int[] tamanhoDoAparelho();

        /** O próximo pacote (bloqueia até chegar); {@link java.io.EOFException} no fim. */
        PacoteDeVideo proximo() throws IOException;

        @Override
        void close();
    }
}
