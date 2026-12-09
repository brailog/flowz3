package br.ufpe.cin.flowz3.teste.app08;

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
 * app08-sem-vazamento: controle negativo. O dado sensível é lido e usado, mas só numa condição;
 * o que chega aos sinks são constantes. O FlowDroid não deve reportar nenhum fluxo
 * (gabarito: lista vazia). Fluxo implícito (via condição) não conta: o FlowDroid, por padrão, só
 * rastreia fluxo de dados.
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
        if (id != null && nivel > 10) {
            Log.i("FLOWZ3", "nivel alto"); // SEM FLUXO: só uma constante chega ao sink
            SmsManager.getDefault().sendTextMessage("5554", null, "ola", null, null); // SEM FLUXO: idem
        }
    }
}
