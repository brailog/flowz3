/**
 * Uso do solver Z3 (F1.4).
 *
 * <p>{@link br.ufpe.cin.flowz3.z3.VerificadorZ3} recebe uma conjunção de fórmulas, aplica o timeout
 * e responde SAT (com modelo), UNSAT ou UNKNOWN. {@link br.ufpe.cin.flowz3.z3.AvaliadorDeCaminho}
 * transforma essa resposta no veredito final de um fluxo: SAT só quando todas as condições foram
 * traduzidas exatamente, para que o modelo seja uma entrada confiável para a etapa 2.
 *
 * <p>Usamos a API Java oficial do Z3 ({@code com.microsoft.z3}), que vem com as bibliotecas
 * nativas no artefato {@code tools.aqua:z3-turnkey}. Não é preciso instalar o Z3 à parte.
 */
package br.ufpe.cin.flowz3.z3;
