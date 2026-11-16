package br.ufpe.cin.flowz3.flowdroid;

import java.util.List;

/**
 * Um fluxo source→sink encontrado pelo FlowDroid.
 *
 * @param id       número sequencial do fluxo (1, 2, ...), estável entre execuções no mesmo APK
 * @param source   onde o dado sensível é lido (ex.: chamada a {@code getDeviceId()})
 * @param sink     onde o dado vaza (ex.: chamada a {@code Log.i})
 * @param caminhos os caminhos de dados por onde o dado pode ter ido do source ao sink. Cada
 *                 caminho é a lista dos comandos que propagam o dado (não todos os comandos
 *                 executados; os {@code if} não aparecem). Pode haver mais de um: em
 *                 {@code if (a) msg = id; if (b) msg = id; Log.i(msg)} há dois caminhos.
 *                 Um caminho vazio significa que o FlowDroid não conseguiu reconstruí-lo.
 */
public record FluxoTaint(int id, PontoNoCodigo source, PontoNoCodigo sink, List<List<PontoNoCodigo>> caminhos) {

    /** Garante listas imutáveis. */
    public FluxoTaint {
        caminhos = caminhos.stream().map(List::copyOf).toList();
    }

    /** Diz se o FlowDroid entregou pelo menos um caminho e todos estão completos. */
    public boolean temCaminho() {
        return !caminhos.isEmpty() && caminhos.stream().noneMatch(List::isEmpty);
    }
}
