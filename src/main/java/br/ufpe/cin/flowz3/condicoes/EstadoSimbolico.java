package br.ufpe.cin.flowz3.condicoes;

import soot.Local;

import java.util.HashMap;
import java.util.Map;

/**
 * A "memória" da execução simbólica de um método: o {@link Valor} atual de cada variável local
 * e dos campos já lidos ou escritos (como um {@code dict} do Python: nome → valor).
 *
 * <p>Os campos funcionam como um cache simples: a segunda leitura de {@code this.f} devolve o
 * mesmo valor da primeira, para o Z3 saber que é o mesmo dado. Qualquer chamada a método
 * desconhecido apaga o cache (o método pode ter mudado o campo), e uma escrita em {@code x.f}
 * apaga todo valor guardado de campos {@code f} (outro objeto pode ser o mesmo, por aliasing).
 * Assim nunca afirmamos uma igualdade que pode ser falsa.
 */
final class EstadoSimbolico {

    private final Map<Local, Valor> locais = new HashMap<>();
    private final Map<String, Valor> campos = new HashMap<>();

    /** Valor atual da variável, ou {@code null} se ela ainda não foi definida no caminho. */
    Valor local(Local l) {
        return locais.get(l);
    }

    void definir(Local l, Valor v) {
        locais.put(l, v);
    }

    /** Valor guardado do campo, ou {@code null}. */
    Valor campo(String nome) {
        return campos.get(nome);
    }

    /** Lembra o valor lido de um campo (para leituras seguintes darem o mesmo valor). */
    void lembrarCampo(String nome, Valor v) {
        campos.put(nome, v);
    }

    /** Escrita em {@code x.nome = v}: esquece outros valores do campo e guarda o novo. */
    void escreverCampo(String nome, Valor v) {
        campos.remove(nome);
        campos.put(nome, v);
    }

    /**
     * Estado novo, sem locais, com os campos já conhecidos: é o estado inicial de um método chamado
     * (ele enxerga os mesmos campos, mas tem as suas próprias variáveis locais).
     */
    EstadoSimbolico copiaDosCampos() {
        EstadoSimbolico novo = new EstadoSimbolico();
        novo.campos.putAll(campos);
        return novo;
    }

    /** Uma chamada desconhecida pode ter mudado qualquer campo. */
    void esquecerCampos() {
        campos.clear();
    }
}
