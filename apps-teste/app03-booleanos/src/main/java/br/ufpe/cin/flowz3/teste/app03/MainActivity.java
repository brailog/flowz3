package br.ufpe.cin.flowz3.teste.app03;

import android.app.Activity;
import android.os.Bundle;
import android.telephony.SmsManager;
import android.telephony.TelephonyManager;
import android.util.Log;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.LinearLayout;

/**
 * app03-booleanos: CheckBox.isChecked(), flag local, &&, || e !.
 */
public class MainActivity extends Activity implements View.OnClickListener {

    private CheckBox caixaVip;
    private CheckBox caixaNovo;

    @Override
    protected void onCreate(Bundle estado) {
        super.onCreate(estado);
        LinearLayout tela = new LinearLayout(this);
        tela.setOrientation(LinearLayout.VERTICAL);
        caixaVip = new CheckBox(this);
        caixaVip.setText("VIP");
        caixaNovo = new CheckBox(this);
        caixaNovo.setText("Cliente novo");
        Button enviar = new Button(this);
        enviar.setText("Enviar");
        enviar.setOnClickListener(this);
        tela.addView(caixaVip);
        tela.addView(caixaNovo);
        tela.addView(enviar);
        setContentView(tela);
    }

    @Override
    @SuppressWarnings({"deprecation", "MissingPermission", "HardwareIds"})
    public void onClick(View v) {
        TelephonyManager tm = (TelephonyManager) getSystemService(TELEPHONY_SERVICE);
        String id = tm.getDeviceId(); // SOURCE (dado sensível)
        boolean vip = caixaVip.isChecked();
        boolean novo = caixaNovo.isChecked();
        boolean liberado = vip; // flag local
        if (vip && !novo) {
            Log.i("FLOWZ3", id); // FLUXO A: esperado SAT com vip = true e novo = false
        }
        if (vip && !liberado) {
            SmsManager.getDefault().sendTextMessage("5554", null, id, null, null); // FLUXO B: esperado UNSAT porque liberado é cópia de vip
        }
        if (vip || novo) {
            Log.i("FLOWZ3", id); // FLUXO C: esperado UNKNOWN (o || ainda não é modelado); SAT também aceito
        }
    }
}
