package br.ufpe.cin.flowz3.flowdroid;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Testes unitários do {@link AnalisadorFlowDroid} que não precisam de APK nem de Android SDK:
 * entradas ausentes devem dar erro claro, nunca um resultado vazio silencioso.
 */
class AnalisadorFlowDroidTest {

    @Test
    void apkAusenteDaErroClaro(@TempDir Path pasta) throws IOException {
        Path sourcesSinks = Files.writeString(pasta.resolve("ss.txt"), "");
        AnalisadorFlowDroid analisador = new AnalisadorFlowDroid(pasta, sourcesSinks);

        IOException erro = assertThrows(IOException.class, () -> analisador.analisar(pasta.resolve("x.apk")));
        assertTrue(erro.getMessage().contains("APK"));
    }

    @Test
    void plataformasAusentesDaErroClaro(@TempDir Path pasta) throws IOException {
        Path apk = Files.writeString(pasta.resolve("x.apk"), "");
        Path sourcesSinks = Files.writeString(pasta.resolve("ss.txt"), "");
        AnalisadorFlowDroid analisador = new AnalisadorFlowDroid(pasta.resolve("nao-existe"), sourcesSinks);

        IOException erro = assertThrows(IOException.class, () -> analisador.analisar(apk));
        assertTrue(erro.getMessage().contains("android-platforms"));
    }
}
