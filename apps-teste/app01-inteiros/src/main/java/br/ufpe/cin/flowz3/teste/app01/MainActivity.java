package br.ufpe.cin.flowz3.teste.app01;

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
 * app01-inteiros: condições com {@code int} vindo de {@code Integer.parseInt(campo)}.
 *
 * <p>A fonte ({@code getDeviceId}) e os dois sinks ficam no mesmo método ({@code onClick}),
 * para que o extrator possa começar intraprocedural (F1.2). O gabarito está em {@code gabarito.json}.
 */
public class MainActivity extends Activity implements View.OnClickListener {

    private EditText campoNivel;

    @Override
    protected void onCreate(Bundle estado) {
        super.onCreate(estado);
        // Tela montada em código (sem XML de layout) para o app caber num arquivo só.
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
        if (nivel > 10) {
            if (nivel < 5) {
                Log.i("FLOWZ3", id); // FLUXO A: esperado UNSAT porque nivel > 10 e nivel < 5 nunca valem juntos
            }
            SmsManager.getDefault().sendTextMessage("5555", null, id, null, null); // FLUXO B: esperado SAT com nivel = 11
        }
    }
}
