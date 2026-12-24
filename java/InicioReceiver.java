package br.com.blendon.relogio;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Reconecta ao relogio e remarca os lembretes depois que o celular reinicia ou o app atualiza. */
public class InicioReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent i) {
        String a = i.getAction();
        if (!Intent.ACTION_BOOT_COMPLETED.equals(a) && !Intent.ACTION_MY_PACKAGE_REPLACED.equals(a)) return;
        Agenda.marcar(c);
        Avisos.marcar(c);
        RelogioService.iniciar(c);
    }
}
