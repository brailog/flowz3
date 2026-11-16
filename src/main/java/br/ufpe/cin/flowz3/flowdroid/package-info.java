/**
 * Integração com o FlowDroid (a partir da F1.1).
 *
 * <p>Papel futuro deste pacote: configurar o {@code SetupApplication} do FlowDroid com
 * {@code PathReconstructionMode.Precise}, rodar a análise de taint num APK qualquer e devolver,
 * para cada fluxo source→sink, o caminho completo em Jimple (a representação intermediária do Soot).
 *
 * <p>Nada aqui pode depender dos apps de {@code apps-teste/}: a ferramenta é genérica.
 */
package br.ufpe.cin.flowz3.flowdroid;
