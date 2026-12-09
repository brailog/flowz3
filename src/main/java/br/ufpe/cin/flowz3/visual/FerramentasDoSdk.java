package br.ufpe.cin.flowz3.visual;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * Onde estão o {@code adb} e o {@code aapt2} do Android SDK.
 *
 * <p>Procura o SDK em {@code $ANDROID_HOME}, {@code $ANDROID_SDK_ROOT} e {@code ~/Android/Sdk}, nessa
 * ordem. Se não achar o {@code adb} lá, usa o {@code adb} do {@code PATH}.
 *
 * @param adb   caminho do {@code adb} (ou só {@code "adb"}, para usar o do PATH)
 * @param aapt2 caminho do {@code aapt2} do build-tools mais novo, se houver; serve para ler o nome do
 *              pacote de um APK
 */
public record FerramentasDoSdk(String adb, Optional<Path> aapt2) {

    /** Localiza as ferramentas no SDK instalado nesta máquina. */
    public static FerramentasDoSdk localizar() {
        Optional<Path> sdk = pastaDoSdk();
        String adb = sdk.map(p -> p.resolve("platform-tools/adb"))
                .filter(Files::isExecutable)
                .map(Path::toString)
                .orElse("adb");
        return new FerramentasDoSdk(adb, sdk.flatMap(FerramentasDoSdk::aapt2MaisNovo));
    }

    private static Optional<Path> pastaDoSdk() {
        // Em Python: next(p for p in [os.environ.get("ANDROID_HOME"), ...] if p and os.path.isdir(p))
        return Stream.of(System.getenv("ANDROID_HOME"), System.getenv("ANDROID_SDK_ROOT"),
                        System.getProperty("user.home") + "/Android/Sdk")
                .filter(p -> p != null && !p.isBlank())
                .map(Path::of)
                .filter(Files::isDirectory)
                .findFirst();
    }

    /** {@code build-tools/<versão mais alta>/aapt2}. As pastas têm nomes como {@code 36.0.0}. */
    private static Optional<Path> aapt2MaisNovo(Path sdk) {
        Path buildTools = sdk.resolve("build-tools");
        if (!Files.isDirectory(buildTools)) {
            return Optional.empty();
        }
        try (Stream<Path> versoes = Files.list(buildTools)) {
            return versoes.map(p -> p.resolve("aapt2"))
                    .filter(Files::isExecutable)
                    .max(Comparator.comparing(p -> chaveDeVersao(p.getParent().getFileName().toString())));
        } catch (IOException e) {
            return Optional.empty(); // sem aapt2 só perdemos o nome do pacote; o resto funciona
        }
    }

    /** "36.0.0" → "00036.00000.00000", para que a comparação de texto ordene como números. */
    static String chaveDeVersao(String versao) {
        StringBuilder chave = new StringBuilder();
        for (String parte : versao.split("[.-]")) {
            String digitos = parte.replaceAll("\\D", "");
            chave.append(String.format("%05d.", digitos.isEmpty() ? 0 : Integer.parseInt(digitos)));
        }
        return chave.toString();
    }
}
