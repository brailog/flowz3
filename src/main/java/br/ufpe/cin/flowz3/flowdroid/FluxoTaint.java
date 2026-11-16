package br.ufpe.cin.flowz3.flowdroid;

import java.util.List;

/**
 * Um fluxo source→sink encontrado pelo FlowDroid.
 *
 * @param id      número sequencial do fluxo (1, 2, ...), estável entre execuções no mesmo APK
 * @param source  onde o dado sensível é lido (ex.: chamada a {@code getDeviceId()})
 * @param sink    onde o dado vaza (ex.: chamada a {@code Log.i})
 * @param caminho comandos Jimple por onde o <b>dado</b> passou, do source ao sink, na ordem.
 *                Atenção: é o caminho de dados do FlowDroid (só os comandos que propagam o taint),
 *                não todos os comandos executados; os {@code if} não aparecem aqui. A F1.2 encontra
 *                os {@code if} pela dependência de controle de cada um destes comandos.
 *                Vazio quando o FlowDroid não conseguiu reconstruir o caminho; nesse caso a
 *                análise das condições não tem base e o veredito deve ser UNKNOWN.
 */
public record FluxoTaint(int id, PontoNoCodigo source, PontoNoCodigo sink, List<PontoNoCodigo> caminho) {

    /** Garante que a lista do caminho não seja alterada depois de criada. */
    public FluxoTaint {
        caminho = List.copyOf(caminho);
    }

    /** Diz se o FlowDroid entregou o caminho completo deste fluxo. */
    public boolean temCaminho() {
        return !caminho.isEmpty();
    }
}
