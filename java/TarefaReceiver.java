package br.com.blendon.relogio;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Acorda na hora marcada para lembrar, juntar mensagens ou gravar o alarme do dia seguinte. */
public class TarefaReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent i) {
        String a = i.getAction();
        if (Agenda.LEMBRAR.equals(a)) Agenda.lembrar(c);
        else if (Agenda.JUNTAR.equals(a)) Juntar.soltar(c);
        else if (Agenda.ALARMES.equals(a)) Agenda.enviarAlarmes(c);
    }
}
