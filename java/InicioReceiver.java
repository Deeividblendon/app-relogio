package br.com.blendon.relogio;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Reconecta ao relogio depois que o celular reinicia. */
public class InicioReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent i) {
        if (Intent.ACTION_BOOT_COMPLETED.equals(i.getAction())) RelogioService.iniciar(c);
    }
}
