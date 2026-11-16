package br.ufpe.cin.flowz3.teste.app05;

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
 * app05-laco: um contador num laço antes do sink. Mostra o efeito de k (quantas vezes cada laço
 * é desenrolado): com k >= 3 o caminho é encontrado (SAT); com k menor a análise corta o laço e
 * responde UNKNOWN, nunca UNSAT.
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
        int limite = Integer.parseInt(campoValor.getText().toString());
        int tentativas = 0;
        while (tentativas < limite) {
            tentativas++;
        }
        if (tentativas == 3) {
            Log.i("FLOWZ3", id); // FLUXO A: esperado SAT com limite = 3 se k >= 3; com k menor, UNKNOWN (nunca UNSAT)
        }
    }
}
