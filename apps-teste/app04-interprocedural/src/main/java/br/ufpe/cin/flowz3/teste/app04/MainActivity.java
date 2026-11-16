package br.ufpe.cin.flowz3.teste.app04;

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
 * app04-interprocedural: a condição está no método chamador e o sink num método auxiliar.
 */
public class MainActivity extends Activity implements View.OnClickListener {

    private EditText campoValor;

    @Override
    protected void onCreate(Bundle estado) {
        super.onCreate(estado);
        LinearLayout tela = new LinearLayout(this);
        tela.setOrientation(LinearLayout.VERTICAL);
        campoValor = new EditText(this);
        campoValor.setHint("valor");
        Button enviar = new Button(this);
        enviar.setText("Enviar");
        enviar.setOnClickListener(this);
        tela.addView(campoValor);
        tela.addView(enviar);
        setContentView(tela);
    }

    @Override
    @SuppressWarnings({"deprecation", "MissingPermission", "HardwareIds"})
    public void onClick(View v) {
        TelephonyManager tm = (TelephonyManager) getSystemService(TELEPHONY_SERVICE);
        String id = tm.getDeviceId(); // SOURCE (dado sensível)
        int x = Integer.parseInt(campoValor.getText().toString());
        if (x > 0) {
            enviarSeNegativo(x, id);
        }
        registrarSeGrande(x, id);
    }

    private void enviarSeNegativo(int valor, String dado) {
        if (valor < 0) {
            SmsManager.getDefault().sendTextMessage("5555", null, dado, null, null); // FLUXO A: esperado UNSAT porque o chamador exige x > 0 e aqui valor (= x) < 0
        }
    }

    private void registrarSeGrande(int valor, String dado) {
        if (valor > 100) {
            Log.i("FLOWZ3", dado); // FLUXO B: esperado SAT com x > 100
        }
    }
}
