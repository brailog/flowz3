package br.ufpe.cin.flowz3.visual;

/**
 * Uma captura da tela do aparelho.
 *
 * @param numero  contador crescente (1, 2, 3...); a página usa para pedir "o próximo depois do N"
 * @param png     a imagem em PNG, ou {@code null} se a captura falhou
 * @param largura largura em pixels do aparelho (lida do cabeçalho do PNG), 0 se não há imagem
 * @param altura  altura em pixels do aparelho, 0 se não há imagem
 * @param erro    por que não há imagem (ex.: "nenhum aparelho conectado"), ou {@code null}
 */
public record Quadro(long numero, byte[] png, int largura, int altura, String erro) {

    /** Assinatura fixa que todo arquivo PNG tem nos 8 primeiros bytes. */
    private static final byte[] ASSINATURA_PNG = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1a, '\n'};

    /** Quadro com imagem; largura e altura vêm do próprio PNG. */
    public static Quadro deImagem(long numero, byte[] png) {
        int[] dimensoes = dimensoesDoPng(png);
        return new Quadro(numero, png, dimensoes[0], dimensoes[1], null);
    }

    /** Quadro sem imagem, só com a explicação. */
    public static Quadro deErro(long numero, String erro) {
        return new Quadro(numero, null, 0, 0, erro);
    }

    /**
     * Lê largura e altura do cabeçalho do PNG, sem decodificar a imagem.
     *
     * <p>Depois da assinatura de 8 bytes vem o bloco {@code IHDR}: 4 bytes de tamanho, 4 do nome
     * ("IHDR"), e então largura e altura, 4 bytes cada, em big-endian
     * (em Python: {@code struct.unpack(">II", png[16:24])}).
     *
     * @throws IllegalArgumentException se os bytes não forem um PNG
     */
    static int[] dimensoesDoPng(byte[] png) {
        if (png == null || png.length < 24) {
            throw new IllegalArgumentException("imagem PNG vazia ou cortada");
        }
        for (int i = 0; i < ASSINATURA_PNG.length; i++) {
            if (png[i] != ASSINATURA_PNG[i]) {
                throw new IllegalArgumentException("os bytes recebidos não são um PNG");
            }
        }
        return new int[] {inteiroBigEndian(png, 16), inteiroBigEndian(png, 20)};
    }

    private static int inteiroBigEndian(byte[] b, int i) {
        return ((b[i] & 0xff) << 24) | ((b[i + 1] & 0xff) << 16) | ((b[i + 2] & 0xff) << 8) | (b[i + 3] & 0xff);
    }
}
