package br.ufpe.cin.flowz3.cli;

import br.ufpe.cin.flowz3.visual.Aparelho;
import br.ufpe.cin.flowz3.visual.AparelhoAdb;
import br.ufpe.cin.flowz3.visual.AparelhoAusente;
import br.ufpe.cin.flowz3.visual.CatalogoDeApps;
import br.ufpe.cin.flowz3.visual.CatalogoDroidBench;
import br.ufpe.cin.flowz3.visual.FerramentaScrcpy;
import br.ufpe.cin.flowz3.visual.FerramentasDoSdk;
import br.ufpe.cin.flowz3.visual.ServidorVisual;
import br.ufpe.cin.flowz3.visual.TelaAndroid;
import br.ufpe.cin.flowz3.visual.VideoScrcpy;
import picocli.CommandLine;
import picocli.CommandLine.Command;
import picocli.CommandLine.Model.CommandSpec;
import picocli.CommandLine.Option;
import picocli.CommandLine.Spec;

import java.io.IOException;
import java.io.PrintWriter;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;

/**
 * Inicia o visualizador: {@code java -cp target/flowz3.jar br.ufpe.cin.flowz3.cli.VisualizarMain}
 * (ou {@code ./flowz3.sh -v}).
 *
 * <p>É um comando separado do {@link Main} porque o {@code Main} exige {@code --apk} e
 * {@code --platforms}, que aqui não fazem sentido. Sobe o servidor em
 * {@code http://localhost:PORTA/} e fica rodando até Ctrl+C.
 */
@Command(
        name = "flowz3-visualizar",
        mixinStandardHelpOptions = true,
        version = "flowz3 0.1.0",
        description = "Página web com a tela do aparelho Android, o código do app e a análise do flowz3 lado a lado.")
public final class VisualizarMain implements Callable<Integer> {

    @Spec
    CommandSpec spec;

    @Option(names = "--apks", defaultValue = "apks",
            description = "Pasta com os APKs (padrão: ${DEFAULT-VALUE}).")
    Path apks;

    @Option(names = "--fontes", defaultValue = "apps-teste",
            description = "Pasta com o código de cada app em NOME/src/main/java ou NOME/ (padrão: ${DEFAULT-VALUE}).")
    Path fontes;

    @Option(names = "--analises", defaultValue = "saida",
            description = "Pasta com os JSONs do flowz3, NOME.json (padrão: ${DEFAULT-VALUE}).")
    Path analises;

    @Option(names = "--droidbench",
            description = "Pasta do DroidBench (com apk/ e projects/): mostra também os apps e a métrica dele. "
                    + "Sem apk/, os apps vêm dos JSONs de --analises-droidbench (só os resultados).")
    Path droidbench;

    @Option(names = "--analises-droidbench", defaultValue = "saida/droidbench",
            description = "Pasta com os JSONs e o metricas.json do DroidBench (padrão: ${DEFAULT-VALUE}).")
    Path analisesDroidbench;

    @Option(names = "--porta", defaultValue = "8765",
            description = "Porta local do servidor (padrão: ${DEFAULT-VALUE}).")
    int porta;

    @Option(names = "--serial",
            description = "Aparelho a usar (veja 'adb devices'); sem isso, usa o primeiro conectado.")
    String serial;

    /** Maior lado do vídeo em pixels: nítido na coluna da página e leve para o encoder do emulador. */
    static final int TAMANHO_DO_VIDEO = 1280;
    static final int FPS_DO_VIDEO = 60;

    @Option(names = "--sem-video",
            description = "Não usa o vídeo do scrcpy; a tela vem só por capturas do adb.")
    boolean semVideo;

    @Option(names = "--scrcpy-server",
            description = "Caminho do scrcpy-server (padrão: procura ao lado do 'scrcpy' do PATH).")
    Path scrcpyServer;

    @Option(names = "--sem-aparelho",
            description = "Modo demonstração: sem adb nem Android; mostra só os resultados já gerados.")
    boolean semAparelho;

    @Option(names = "--escutar", defaultValue = "127.0.0.1",
            description = "Endereço onde o servidor escuta (padrão: ${DEFAULT-VALUE}). Use 0.0.0.0 só dentro "
                    + "de um contêiner, publicando a porta apenas para o próprio computador.")
    String escutar;

    @Option(names = "--fps", defaultValue = "8",
            description = "Máximo de capturas de tela por segundo (padrão: ${DEFAULT-VALUE}).")
    int fps;

    /**
     * Sobe o servidor e bloqueia até a JVM ser encerrada.
     *
     * @return 0 ao encerrar normalmente; {@link Main#ERRO_ARGUMENTOS} se a pasta de APKs não existe
     */
    @Override
    public Integer call() throws InterruptedException {
        PrintWriter out = spec.commandLine().getOut();
        PrintWriter err = spec.commandLine().getErr();
        if (fps <= 0 || porta < 0) {
            err.println("--fps deve ser > 0 e --porta >= 0");
            return Main.ERRO_ARGUMENTOS;
        }
        if (!Files.isDirectory(apks) && !Files.isDirectory(analises)) {
            err.println("Nem a pasta de APKs (" + apks + ") nem a de análises (" + analises + ") existem");
            return Main.ERRO_ARGUMENTOS;
        }
        FerramentasDoSdk sdk = FerramentasDoSdk.localizar();
        Aparelho aparelho = semAparelho ? new AparelhoAusente() : new AparelhoAdb(sdk.adb(), serial);
        CatalogoDeApps catalogo = new CatalogoDeApps(apks, fontes, analises, sdk.aapt2());
        CatalogoDroidBench db = droidbench == null ? null
                : new CatalogoDroidBench(droidbench, analisesDroidbench, sdk.aapt2());
        ServidorVisual servidor;
        try {
            servidor = new ServidorVisual(InetAddress.getByName(escutar), porta, aparelho,
                    new TelaAndroid(aparelho, fps), catalogo, db);
        } catch (UnknownHostException e) {
            err.println("Endereço inválido em --escutar: " + escutar);
            return Main.ERRO_ARGUMENTOS;
        } catch (IOException e) {
            err.println("Não consegui abrir a porta " + porta + ": " + e.getMessage());
            return Main.ERRO_ARGUMENTOS;
        }
        boolean comVideo = !semVideo && !semAparelho;
        Optional<FerramentaScrcpy> scrcpy = comVideo ? FerramentaScrcpy.localizar(Optional.ofNullable(scrcpyServer))
                : Optional.empty();
        if (comVideo) {
            servidor.comVideo(new VideoScrcpy(sdk.adb(), aparelho, scrcpy, TAMANHO_DO_VIDEO, FPS_DO_VIDEO));
        }
        servidor.iniciar();
        imprimirResumo(out, servidor, sdk, scrcpy, db);
        // Em Python seria um signal handler; em Java registramos uma thread que roda ao encerrar a JVM.
        CountDownLatch fim = new CountDownLatch(1);
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            servidor.close();
            fim.countDown();
        }));
        fim.await();
        return 0;
    }

    /** As linhas que dizem onde abrir a página e o que foi encontrado (adb, tela, DroidBench). */
    private void imprimirResumo(PrintWriter out, ServidorVisual servidor, FerramentasDoSdk sdk,
                                Optional<FerramentaScrcpy> scrcpy, CatalogoDroidBench db) {
        out.printf("Visualizador em http://localhost:%d/  (Ctrl+C para sair)%n", servidor.porta());
        if (semAparelho) {
            out.println("  modo demonstração (--sem-aparelho): sem tela do Android, só os resultados");
        } else {
            out.printf("  adb: %s | aapt2: %s%n", sdk.adb(), sdk.aapt2().map(Path::toString).orElse("não encontrado"));
            out.printf("  tela: %s%n", semVideo ? "capturas do adb (--sem-video)"
                    : scrcpy.map(s -> "vídeo do scrcpy " + s.versao() + " (" + s.servidor() + "), com capturas de reserva")
                            .orElse("capturas do adb (scrcpy não encontrado)"));
        }
        if (db != null) {
            out.printf("  DroidBench: %s | métrica: %s%n", droidbench,
                    db.metricas().isPresent() ? analisesDroidbench.resolve("metricas.json")
                            : "ainda não gerada (rode ./flowz3.sh -b " + droidbench + ")");
        }
        out.flush();
    }

    /** Equivale ao {@code if __name__ == "__main__": main()} do Python. */
    public static void main(String[] args) {
        System.exit(new CommandLine(new VisualizarMain()).execute(args));
    }
}
