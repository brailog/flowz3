package br.ufpe.cin.flowz3.condicoes;

/**
 * Sinaliza que uma condição não pode ser traduzida para o Z3. Quem captura transforma a condição
 * em variável booleana livre e registra o motivo (nunca a descarta em silêncio).
 */
public class NaoTraduzivelException extends RuntimeException {

    /** @param motivo explicação legível, que vai para o relatório */
    public NaoTraduzivelException(String motivo) {
        super(motivo);
    }
}
