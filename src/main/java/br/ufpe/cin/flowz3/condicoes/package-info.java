/**
 * Condições de caminho e veredito de cada fluxo, por <b>execução simbólica limitada</b>.
 *
 * <p>Peças, na ordem em que são usadas pelo {@link br.ufpe.cin.flowz3.condicoes.AnalisadorDeFluxo}:
 * <ol>
 *   <li>{@link br.ufpe.cin.flowz3.condicoes.EnumeradorDeCaminhos}: caminhos do grafo de controle
 *       que passam pelos comandos do caminho do FlowDroid, com laços limitados a k voltas;</li>
 *   <li>{@link br.ufpe.cin.flowz3.condicoes.ExecutorDeCaminho}: executa um caminho comando a
 *       comando, guardando em {@link br.ufpe.cin.flowz3.condicoes.EstadoSimbolico} o
 *       {@link br.ufpe.cin.flowz3.condicoes.Valor} de cada variável e registrando a condição de cada
 *       {@code if}/{@code switch};</li>
 *   <li>{@link br.ufpe.cin.flowz3.condicoes.AvaliadorDeExpressoes} e
 *       {@link br.ufpe.cin.flowz3.condicoes.ChamadasConhecidas}: o significado de cada expressão
 *       (aritmética exata com overflow, strings, booleanos, leituras da tela, {@code parseInt});</li>
 *   <li>{@link br.ufpe.cin.flowz3.condicoes.TabelaDeVariaveis}: variáveis livres do Z3 com nomes
 *       legíveis e origem (ex.: "texto do campo campoCupom").</li>
 * </ol>
 *
 * <p>Regras de soundiness (ver REGRAS.md): o que não sabemos traduzir vira variável <b>livre</b>
 * (nunca {@code false}) e é marcado como aproximado ou não traduzido; um fluxo só é UNSAT se
 * <b>todos</b> os caminhos forem impossíveis e nenhum tiver sido cortado pelo limite k.
 */
package br.ufpe.cin.flowz3.condicoes;
