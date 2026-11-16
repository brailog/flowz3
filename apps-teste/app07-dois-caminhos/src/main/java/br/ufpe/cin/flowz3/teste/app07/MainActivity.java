package br.ufpe.cin.flowz3.teste.app07;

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
 * app07-dois-caminhos: o dado chega ao sink por dois caminhos, um impossível e um possível.
 * O fluxo só pode ser UNSAT se TODOS os caminhos forem impossíveis.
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
        int nivel = Integer.parseInt(campoValor.getText().toString());
        String msg = "nada";
        if (nivel > 10 && nivel < 5) {
            msg = id; // caminho 1: impossível
        }
        if (nivel > 100) {
            msg = id; // caminho 2: possível
        }
        Log.i("FLOWZ3", msg); // FLUXO A: esperado SAT porque basta um caminho possível (nivel > 100)
    }
}
