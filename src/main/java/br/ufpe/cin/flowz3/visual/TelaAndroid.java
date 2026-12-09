package br.ufpe.cin.flowz3.visual;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.util.Objects;

/**
 * Captura a tela do aparelho sem parar, numa thread própria, e guarda só o quadro mais recente.
 *
 * <p>É a "opção A" do plano: em vez de um vídeo, várias fotos por segundo. Cada foto do emulador
 * leva ~0,15 s pelo adb, então ficamos em 5 a 7 quadros por segundo; o limite é {@code fps}.
 *
 * <p>Para não gastar CPU à toa, só captura enquanto alguém pediu quadros nos últimos segundos
 * (alguma aba do navegador aberta).
 *
 * <p>Sincronização: a thread de captura publica o quadro novo e avisa ({@code notifyAll}) quem está
 * esperando em {@link #proximoQuadro}. É o padrão produtor/consumidor; em Python seria um
 * {@code threading.Condition}.
 */
public final class TelaAndroid implements AutoCloseable {

    private static final Logger LOG = LoggerFactory.getLogger(TelaAndroid.class);

    /** Sem pedidos há mais que isso, a captura pausa. */
    private static final long OCIOSO_MS = 5_000;
    /** Depois de um erro (ex.: sem aparelho), espera isso antes de tentar de novo. */
    private static final long ESPERA_APOS_ERRO_MS = 1_000;

    private final Aparelho aparelho;
    private final long intervaloMinimoMs;
    private final Thread thread;

    private Quadro ultimo = Quadro.deErro(0, "aguardando a primeira captura");
    private long ultimoPedidoMs = System.currentTimeMillis();
    private volatile boolean rodando = true;

    /**
     * Cria e já inicia a captura.
     *
     * @param aparelho de onde vêm as imagens
     * @param fps      máximo de quadros por segundo (o real pode ser menor, limitado pelo adb)
     */
    public TelaAndroid(Aparelho aparelho, int fps) {
        if (fps <= 0) {
            throw new IllegalArgumentException("fps deve ser > 0");
        }
        this.aparelho = aparelho;
        this.intervaloMinimoMs = 1000L / fps;
        this.thread = new Thread(this::laco, "captura-de-tela");
        this.thread.setDaemon(true); // não impede a JVM de encerrar
        this.thread.start();
    }

    /**
     * Devolve o primeiro quadro com número maior que {@code depoisDe}, esperando no máximo
     * {@code limiteMs}. Se nada novo chegar, devolve o último que houver (a página só repete o pedido).
     */
    public synchronized Quadro proximoQuadro(long depoisDe, long limiteMs) throws InterruptedException {
        ultimoPedidoMs = System.currentTimeMillis();
        notifyAll(); // acorda a thread de captura, se estava pausada por ociosidade
        long fim = System.currentTimeMillis() + limiteMs;
        while (ultimo.numero() <= depoisDe) {
            long falta = fim - System.currentTimeMillis();
            if (falta <= 0) {
                break;
            }
            wait(falta);
        }
        return ultimo;
    }

    private void laco() {
        while (rodando) {
            try {
                esperarAlguemPedir();
                long inicio = System.currentTimeMillis();
                boolean ok = capturarUmQuadro();
                long gasto = System.currentTimeMillis() - inicio;
                Thread.sleep(ok ? Math.max(0, intervaloMinimoMs - gasto) : ESPERA_APOS_ERRO_MS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
        }
    }

    private synchronized void esperarAlguemPedir() throws InterruptedException {
        while (rodando && System.currentTimeMillis() - ultimoPedidoMs > OCIOSO_MS) {
            wait(); // proximoQuadro() faz notifyAll quando a página volta a pedir
        }
    }

    /** @return {@code true} se conseguiu uma imagem */
    private boolean capturarUmQuadro() {
        Quadro novo;
        try {
            novo = Quadro.deImagem(ultimo.numero() + 1, aparelho.capturarTelaPng());
        } catch (IOException | IllegalArgumentException e) {
            publicarErro(e.getMessage());
            return false;
        }
        publicar(novo);
        return true;
    }

    private synchronized void publicar(Quadro novo) {
        ultimo = novo;
        notifyAll();
    }

    /** Só publica o erro se ele mudou, para a página não ficar recebendo o mesmo erro sem parar. */
    private synchronized void publicarErro(String mensagem) {
        if (ultimo.png() == null && Objects.equals(ultimo.erro(), mensagem)) {
            return;
        }
        LOG.warn("Sem imagem do aparelho: {}", mensagem);
        ultimo = Quadro.deErro(ultimo.numero() + 1, mensagem);
        notifyAll();
    }

    /** Para a thread de captura. */
    @Override
    public void close() {
        rodando = false;
        thread.interrupt();
    }
}
