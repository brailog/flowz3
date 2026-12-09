package br.ufpe.cin.flowz3.visual;

import java.io.IOException;
import java.util.List;
import java.util.Optional;

/**
 * De onde o visualizador tira a lista de apps. Há duas fontes: os apps de teste
 * ({@link CatalogoDeApps}) e o DroidBench ({@link CatalogoDroidBench}); {@link #juntar} mostra as duas.
 *
 * <p>Uma {@code interface} Java é como um "protocolo" do Python ({@code typing.Protocol}): diz quais
 * métodos uma classe precisa ter, sem dizer como.
 */
public interface Catalogo {

    /** Lista os apps (a ordem é a da página). */
    List<AppVisual> listar() throws IOException;

    /** O app com esse nome, se existir. Pode fazer trabalho extra (ex.: ler o pacote do APK). */
    default Optional<AppVisual> buscar(String nome) throws IOException {
        return listar().stream().filter(a -> a.nome().equals(nome)).findFirst();
    }

    /** Um catálogo com os apps de todos os catálogos dados, na ordem. */
    static Catalogo juntar(List<Catalogo> catalogos) {
        return new Catalogo() {
            @Override
            public List<AppVisual> listar() throws IOException {
                List<AppVisual> todos = new java.util.ArrayList<>();
                for (Catalogo c : catalogos) {
                    todos.addAll(c.listar());
                }
                return todos;
            }

            @Override
            public Optional<AppVisual> buscar(String nome) throws IOException {
                for (Catalogo c : catalogos) {
                    Optional<AppVisual> app = c.buscar(nome);
                    if (app.isPresent()) {
                        return app;
                    }
                }
                return Optional.empty();
            }
        };
    }
}
