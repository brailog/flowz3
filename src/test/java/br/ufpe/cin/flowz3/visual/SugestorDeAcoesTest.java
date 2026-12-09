package br.ufpe.cin.flowz3.visual;

import br.ufpe.cin.flowz3.visual.AcaoSugerida.Tipo;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Testes do {@link SugestorDeAcoes}: modelo do Z3 + origem das variáveis → passos no aparelho. */
class SugestorDeAcoesTest {

    @Test
    void numeroDigitadoNumCampo() {
        List<AcaoSugerida> acoes = SugestorDeAcoes.sugerir(Map.of("idade", "11"),
                Map.of("idade", "Integer.parseInt(texto do campo campoIdade)"));
        assertEquals(List.of(new AcaoSugerida(Tipo.DIGITAR, "campoIdade", "11",
                "Digite 11 no campo campoIdade", "idade")), acoes);
    }

    @Test
    void textoDigitadoVemEntreAspas() {
        AcaoSugerida a = SugestorDeAcoes.sugerir(Map.of("campoNome", "ABC"),
                Map.of("campoNome", "texto do campo campoNome")).get(0);
        assertEquals(Tipo.DIGITAR, a.tipo());
        assertEquals("Digite \"ABC\" no campo campoNome", a.texto());
    }

    @Test
    void caixaMarcadaOuDesmarcada() {
        List<AcaoSugerida> acoes = SugestorDeAcoes.sugerir(Map.of("a", "true", "b", "false"),
                Map.of("a", "isChecked() do campo caixaA", "b", "isChecked() do campo caixaB"));
        assertEquals(Tipo.MARCAR, acoes.get(0).tipo());
        assertEquals("Marque o campo caixaA", acoes.get(0).texto());
        assertEquals(Tipo.DESMARCAR, acoes.get(1).tipo());
        assertEquals("Deixe desmarcado o campo caixaB", acoes.get(1).texto());
    }

    @Test
    void outroControleDaTela() {
        AcaoSugerida a = SugestorDeAcoes.sugerir(Map.of("p", "7"), Map.of("p", "getProgress() do campo barra")).get(0);
        assertEquals(Tipo.AJUSTAR, a.tipo());
        assertEquals("barra", a.campo());
    }

    @Test
    void variavelSemOrigemNaTelaSoEDescrita() {
        AcaoSugerida a = SugestorDeAcoes.sugerir(Map.of("q", "4"), Map.of("q", "nivel * nivel")).get(0);
        assertEquals(Tipo.OUTRA, a.tipo());
        assertEquals("q = 4 (nivel * nivel)", a.texto());
    }

    @Test
    void semModeloNaoHaAcoes() {
        assertTrue(SugestorDeAcoes.sugerir(Map.of(), Map.of("x", "texto do campo c")).isEmpty());
    }
}
