package br.ufpe.cin.flowz3.visual;

import java.nio.file.Path;

/**
 * Um app que o visualizador sabe mostrar.
 *
 * @param nome    nome do APK sem {@code .apk} (ex.: {@code meuapp}); é o identificador na página
 * @param apk     o arquivo APK
 * @param fontes  pasta com o código Java do app (a raiz dos pacotes), ou {@code null} se não achou
 * @param analise o JSON gerado pelo flowz3 para este APK, ou {@code null} se ainda não foi analisado
 * @param pacote  nome do pacote Android (ex.: {@code br.exemplo.meuapp}), ou {@code null} se não deu
 *                para ler (sem {@code aapt2})
 */
public record AppVisual(String nome, Path apk, Path fontes, Path analise, String pacote) {
}
