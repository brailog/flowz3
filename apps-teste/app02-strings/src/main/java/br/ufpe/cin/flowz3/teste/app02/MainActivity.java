package br.ufpe.cin.flowz3.teste.app02;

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
 * app02-strings: condições sobre o texto digitado (length, startsWith, equals).
 */
public class MainActivity extends Activity implements View.OnClickListener {

    private EditText campoCupom;

    @Override
    protected void onCreate(Bundle estado) {
        super.onCreate(estado);
        LinearLayout tela = new LinearLayout(this);
        tela.setOrientation(LinearLayout.VERTICAL);
        campoCupom = new EditText(this);
        campoCupom.setHint("cupom");
        Button enviar = new Button(this);
        enviar.setText("Enviar");
        enviar.setOnClickListener(this);
        tela.addView(campoCupom);
        tela.addView(enviar);
        setContentView(tela);
    }

    @Override
    @SuppressWarnings({"deprecation", "MissingPermission", "HardwareIds"})
    public void onClick(View v) {
        TelephonyManager tm = (TelephonyManager) getSystemService(TELEPHONY_SERVICE);
        String id = tm.getDeviceId(); // SOURCE (dado sensível)
        String cupom = campoCupom.getText().toString();
        if (cupom.length() == 6 && cupom.startsWith("VIP")) {
            Log.i("FLOWZ3", id); // FLUXO A: esperado SAT, ex.: cupom = "VIP000"
        }
        if (cupom.equals("A") && cupom.length() == 3) {
            SmsManager.getDefault().sendTextMessage("5554", null, id, null, null); // FLUXO B: esperado UNSAT porque "A" tem tamanho 1, nunca 3
        }
    }
}
