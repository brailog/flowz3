/**
 * Integração com o FlowDroid (F1.1).
 *
 * <p>{@link br.ufpe.cin.flowz3.flowdroid.AnalisadorFlowDroid} configura o {@code SetupApplication}
 * do FlowDroid com {@code PathReconstructionMode.Precise}, roda a análise de taint num APK qualquer
 * e devolve, para cada fluxo source→sink, um {@link br.ufpe.cin.flowz3.flowdroid.FluxoTaint} com o
 * caminho completo em Jimple (a representação intermediária do Soot).
 *
 * <p>Nada aqui pode depender dos apps de {@code apps-teste/}: a ferramenta é genérica.
 */
package br.ufpe.cin.flowz3.flowdroid;
