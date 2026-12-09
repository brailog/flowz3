package br.ufpe.cin.flowz3.visual;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Encurta uma instrução Jimple (como o FlowDroid a imprime) para caber num nó do grafo.
 *
 * <p>Exemplos:
 * <pre>
 *   id = virtualinvoke tm#4.&lt;android.telephony.TelephonyManager: java.lang.String getDeviceId()&gt;()
 *       →  id = tm.getDeviceId()
 *   staticinvoke &lt;android.util.Log: int i(java.lang.String,java.lang.String)&gt;("FLOWZ3", id)
 *       →  Log.i("FLOWZ3", id)
 *   virtualinvoke $u-1#15.&lt;android.telephony.SmsManager: void sendTextMessage(...)&gt;("5555", null, id, null, null)
 *       →  SmsManager.sendTextMessage("5555", null, id, null, null)
 * </pre>
 *
 * <p>No Jimple, uma chamada é {@code tipoinvoke base.<Classe: Retorno metodo(Params)>(args)} e um
 * campo é {@code base.<Classe: Tipo campo>}. Os locais ganham sufixos {@code #N} (versões SSA do
 * nosso pré-processamento) e os temporários começam com {@code $}. Aqui trocamos a assinatura
 * completa pelo nome curto e escondemos temporários sem significado para quem lê o código Java.
 */
public final class JimpleLegivel {

    /** {@code [lhs = ] tipoinvoke [base.]<Classe: Retorno metodo(Params)>(args)}. */
    private static final Pattern CHAMADA = Pattern.compile(
            "^(?:(?<lhs>.+?) = )?(?:virtual|static|special|interface|dynamic)invoke "
                    + "(?:(?<base>[^ <]+)\\.)?<(?<classe>[\\w.$]+): [^ ]+ (?<metodo>[\\w$<>]+)\\([^)]*\\)>\\((?<args>.*)\\)$");
    /** {@code base.<Classe: Tipo campo>} ou {@code <Classe: Tipo campo>} (estático). */
    private static final Pattern CAMPO = Pattern.compile("(?:([^ <,()=]+)\\.)?<([\\w.$]+): [^ >]+ ([\\w$]+)>");
    private static final Pattern SUFIXO_SSA = Pattern.compile("#\\d+");

    private JimpleLegivel() {
    }

    /** Versão curta da instrução; devolve o texto original (sem sufixos {@code #N}) se não reconhecer. */
    public static String resumir(String jimple) {
        if (jimple == null) {
            return "";
        }
        String s = SUFIXO_SSA.matcher(jimple.strip()).replaceAll("");
        Matcher m = CHAMADA.matcher(s);
        if (m.matches()) {
            String alvo = m.group("base") == null || m.group("base").startsWith("$")
                    ? nomeCurto(m.group("classe"))
                    : m.group("base");
            String chamada = alvo + "." + m.group("metodo") + "(" + m.group("args") + ")";
            return m.group("lhs") == null ? chamada : m.group("lhs") + " = " + chamada;
        }
        return trocarCampos(s);
    }

    /**
     * Variável que recebe o valor na instrução ({@code id} em {@code id = ...}), ou {@code null}.
     * Serve para rotular a aresta de dado que sai do source.
     */
    public static String variavelAtribuida(String jimple) {
        if (jimple == null) {
            return null;
        }
        String s = SUFIXO_SSA.matcher(jimple.strip()).replaceAll("");
        int igual = s.indexOf(" = ");
        if (igual <= 0) {
            return null;
        }
        String lhs = s.substring(0, igual).strip();
        return lhs.matches("[\\w$]+") ? lhs : trocarCampos(lhs);
    }

    private static String trocarCampos(String s) {
        Matcher m = CAMPO.matcher(s);
        StringBuilder sb = new StringBuilder();
        while (m.find()) {
            String base = m.group(1) == null || m.group(1).startsWith("$") ? nomeCurto(m.group(2)) : m.group(1);
            m.appendReplacement(sb, Matcher.quoteReplacement(base + "." + m.group(3)));
        }
        m.appendTail(sb);
        return sb.toString();
    }

    /** {@code android.telephony.SmsManager} → {@code SmsManager}; {@code a.B$C} → {@code C}. */
    static String nomeCurto(String classe) {
        String s = classe.substring(classe.lastIndexOf('.') + 1);
        return s.substring(s.lastIndexOf('$') + 1);
    }
}
