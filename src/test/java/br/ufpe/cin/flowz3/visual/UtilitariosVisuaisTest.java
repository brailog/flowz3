package br.ufpe.cin.flowz3.visual;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.net.URI;
import java.util.Map;
import javax.imageio.ImageIO;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Testes das peças pequenas do visualizador: texto para o adb, cabeçalho PNG, escolha do aparelho,
 * versões do build-tools e parâmetros da URL.
 */
class UtilitariosVisuaisTest {

    /** PNG de verdade, gerado pelo ImageIO do JDK. */
    static byte[] png(int largura, int altura) throws IOException {
        ByteArrayOutputStream saida = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(largura, altura, BufferedImage.TYPE_INT_RGB), "png", saida);
        return saida.toByteArray();
    }

    @Test
    void textoParaOAdbProtegeEspacosEAspas() {
        assertEquals("'15'", EntradaDeTexto.paraArgumentoDoAdb("15"));
        assertEquals("'ola%smundo'", EntradaDeTexto.paraArgumentoDoAdb("ola mundo"));
        assertEquals("'it'\\''s'", EntradaDeTexto.paraArgumentoDoAdb("it's"));
        assertEquals("'a;b&c'", EntradaDeTexto.paraArgumentoDoAdb("a;b&c"));
    }

    @Test
    void textoComAcentoOuVazioNaoEDigitavel() {
        assertFalse(EntradaDeTexto.digitavel("ação"));
        assertFalse(EntradaDeTexto.digitavel(""));
        assertFalse(EntradaDeTexto.digitavel("a\nb"));
        assertTrue(EntradaDeTexto.digitavel("VIP123"));
        assertThrows(IllegalArgumentException.class, () -> EntradaDeTexto.paraArgumentoDoAdb("é"));
    }

    @Test
    void dimensoesVemDoCabecalhoDoPng() throws IOException {
        assertArrayEquals(new int[] {108, 234}, Quadro.dimensoesDoPng(png(108, 234)));
        Quadro q = Quadro.deImagem(7, png(30, 20));
        assertEquals(30, q.largura());
        assertEquals(20, q.altura());
        assertNull(q.erro());
    }

    @Test
    void bytesQueNaoSaoPngSaoRecusados() {
        assertThrows(IllegalArgumentException.class, () -> Quadro.dimensoesDoPng("error: no devices".getBytes()));
        assertThrows(IllegalArgumentException.class, () -> Quadro.dimensoesDoPng(new byte[3]));
    }

    @Test
    void escolheOAparelhoProntoDoAdbDevices() {
        String saida = """
                List of devices attached
                emulator-5554\toffline
                R58M123\tdevice
                emulator-5556\tdevice

                """;
        assertEquals("R58M123", AparelhoAdb.escolherSerial(saida, null));
        assertEquals("emulator-5556", AparelhoAdb.escolherSerial(saida, "emulator-5556"));
        assertNull(AparelhoAdb.escolherSerial(saida, "emulator-5554"), "offline não serve");
        assertNull(AparelhoAdb.escolherSerial("List of devices attached\n\n", null));
    }

    @Test
    void versoesDoBuildToolsOrdenamComoNumeros() {
        assertTrue(FerramentasDoSdk.chaveDeVersao("36.0.0").compareTo(FerramentasDoSdk.chaveDeVersao("9.0.0")) > 0);
        assertTrue(FerramentasDoSdk.chaveDeVersao("34.0.10").compareTo(FerramentasDoSdk.chaveDeVersao("34.0.9")) > 0);
    }

    @Test
    void parametrosDaUrl() {
        assertEquals(Map.of("nome", "meu app", "depois", "3"),
                ServidorVisual.parametros(URI.create("/api/app?nome=meu%20app&depois=3")));
        assertTrue(ServidorVisual.parametros(URI.create("/api/apps")).isEmpty());
    }
}
