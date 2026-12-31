package br.com.blendon.relogio;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Acorda na hora marcada para o que tem horario certo. */
public class TarefaReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent i) {
        String a = i.getAction();
        if (a == null) return;
        switch (a) {
            case Agenda.LEMBRAR: Agenda.lembrar(c); break;
            case Agenda.JUNTAR: Juntar.soltar(c); break;
            case Agenda.ALARMES: Agenda.enviarAlarmes(c); break;
            case Agenda.ESQUECIDA: Esquecidas.conferir(c); break;
            case Avisos.TIMER: fora(() -> Avisos.acabouTimer(c)); break;
            case "ACHAR": Avisos.acharRelogio(); break;
            case "TIMER": Avisos.botaoTimer(c); break;
            case "FOCO": Avisos.botaoFoco(c); break;
            case Avisos.FOCO: Avisos.trocarFoco(c); break;
            case Avisos.LER: ler(); fora(() -> Clima.atualizar(c)); break;
            case Avisos.BOM_DIA: Avisos.marcar(c); fora(() -> Avisos.bomDia(c)); break;
            case Avisos.RESUMO:
                Avisos.marcar(c);
                ler();
                fora(() -> {
                    try {
                        Thread.sleep(7000); // tempo de o relogio responder
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                    Avisos.resumo(c);
                });
                break;
            default:
        }
    }

    private static void ler() {
        RelogioService s = RelogioService.atual;
        if (s != null) s.lerAgora();
    }

    /** Trabalho que usa a internet ou espera o relogio, sem travar o app. */
    private void fora(Runnable r) {
        PendingResult p = goAsync();
        new Thread(() -> {
            try {
                r.run();
            } finally {
                p.finish();
            }
        }).start();
    }
}
