package br.ufpe.cin.flowz3.teste.app06;

import android.app.Activity;
import android.os.Bundle;
import android.telephony.SmsManager;
import android.telephony.TelephonyManager;
import android.util.Log;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;

/**
 * app06-nao-traduzivel: teste de soundiness. Os dois fluxos são POSSÍVEIS em Java, mas usam
 * condições que o extrator não modela exatamente. A ferramenta pode dizer SAT ou UNKNOWN,
 * nunca UNSAT (isso seria descartar um vazamento real).
 */
public class MainActivity extends Activity implements View.OnClickListener {

    private EditText campoNivel;

    @Override
    protected void onCreate(Bundle estado) {
        super.onCreate(estado);
        LinearLayout tela = new LinearLayout(this);
        tela.setOrientation(LinearLayout.VERTICAL);
        campoNivel = new EditText(this);
        campoNivel.setHint("nivel");
        Button enviar = new Button(this);
        enviar.setText("Enviar");
        enviar.setOnClickListener(this);
        tela.addView(campoNivel);
        tela.addView(enviar);
        setContentView(tela);
    }

    @Override
    @SuppressWarnings({"deprecation", "MissingPermission", "HardwareIds"})
    public void onClick(View v) {
        TelephonyManager tm = (TelephonyManager) getSystemService(TELEPHONY_SERVICE);
        String id = tm.getDeviceId(); // SOURCE (dado sensível)
        int nivel = Integer.parseInt(campoNivel.getText().toString());
        if (Math.random() > 0.5) {
            Log.i("FLOWZ3", id); // FLUXO A: esperado SAT ou UNKNOWN, nunca UNSAT: comparação de double não é traduzida
        }
        int quadrado = nivel * nivel;
        if (quadrado < 0) {
            SmsManager.getDefault().sendTextMessage("5555", null, id, null, null); // FLUXO B: esperado SAT, nunca UNSAT: com overflow, nivel = 46341 dá quadrado negativo
        }
    }
}
