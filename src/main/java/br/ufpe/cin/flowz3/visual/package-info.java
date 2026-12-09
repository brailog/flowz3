/**
 * Visualizador: uma página web que mostra, lado a lado, a tela do aparelho Android (emulador ou
 * celular via adb), o código-fonte do app e o trabalho do flowz3 (fluxos, condições, veredito do
 * Z3 e as ações que reproduzem um vazamento).
 *
 * <p>Peças:
 * <ul>
 *   <li>{@link br.ufpe.cin.flowz3.visual.Aparelho} / {@link br.ufpe.cin.flowz3.visual.AparelhoAdb}:
 *       ver e controlar o aparelho (captura de tela, toque, texto, teclas, instalar, abrir);</li>
 *   <li>{@link br.ufpe.cin.flowz3.visual.TelaAndroid}: captura contínua (≈5–7 quadros/s);</li>
 *   <li>{@link br.ufpe.cin.flowz3.visual.CatalogoDeApps}: junta APK + código + JSON pelo nome;</li>
 *   <li>{@link br.ufpe.cin.flowz3.visual.PainelDoApp}, {@link br.ufpe.cin.flowz3.visual.SmtLegivel},
 *       {@link br.ufpe.cin.flowz3.visual.SugestorDeAcoes}: preparam o que a página mostra;</li>
 *   <li>{@link br.ufpe.cin.flowz3.visual.ServidorVisual}: servidor HTTP local e API JSON.</li>
 * </ul>
 * A página em si (HTML/JS/CSS, sem bibliotecas) fica em {@code src/main/resources/visual/}. Quem
 * inicia tudo é {@link br.ufpe.cin.flowz3.cli.VisualizarMain}. Este pacote não conhece nenhum app
 * específico: recebe as pastas por parâmetro. Detalhes em {@code docs/VISUALIZADOR.md}.
 */
package br.ufpe.cin.flowz3.visual;
