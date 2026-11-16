/**
 * Uso do solver Z3: recebe uma conjunção de condições e responde SAT, UNSAT ou UNKNOWN.
 *
 * <p>Usamos a API Java oficial do Z3 ({@code com.microsoft.z3}), que vem com as bibliotecas
 * nativas no artefato {@code tools.aqua:z3-turnkey}. Não é preciso instalar o Z3 à parte.
 */
package br.ufpe.cin.flowz3.z3;
