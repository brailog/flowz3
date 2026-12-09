package br.ufpe.cin.flowz3.visual;

import java.nio.file.Path;

/**
 * Um app que o visualizador sabe mostrar.
 *
 * @param nome    nome do APK sem {@code .apk} (ex.: {@code meuapp}); é o identificador na página
 * @param apk     o arquivo APK, ou {@code null} quando só há o resultado (sem APK não dá para instalar)
 * @param fontes  pasta com o código Java do app (a raiz dos pacotes), ou {@code null} se não achou
 * @param analise o JSON gerado pelo flowz3 para este APK, ou {@code null} se ainda não foi analisado
 * @param pacote  nome do pacote Android (ex.: {@code br.exemplo.meuapp}), ou {@code null} se não deu
 *                para ler (sem {@code aapt2})
 * @param grupo   de onde o app vem: {@link #APPS_DE_TESTE} ou {@link #DROIDBENCH}
 */
public record AppVisual(String nome, Path apk, Path fontes, Path analise, String pacote, String grupo) {

    /** Grupo dos apps da pasta de APKs (os apps de teste do projeto). */
    public static final String APPS_DE_TESTE = "apps";
    /** Grupo dos apps do DroidBench (nome no formato {@code Categoria/App}). */
    public static final String DROIDBENCH = "droidbench";

    /** App dos apps de teste. */
    public AppVisual(String nome, Path apk, Path fontes, Path analise, String pacote) {
        this(nome, apk, fontes, analise, pacote, APPS_DE_TESTE);
    }

    /** O mesmo app com o pacote preenchido. */
    public AppVisual comPacote(String novoPacote) {
        return new AppVisual(nome, apk, fontes, analise, novoPacote, grupo);
    }
}
