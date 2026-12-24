package br.com.blendon.relogio;

import android.app.Notification;
import android.app.PendingIntent;
import android.content.Context;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.service.notification.StatusBarNotification;

/**
 * Mostra quem esta ligando e recusa pelo relogio. Usa os botoes da propria notificacao de chamada,
 * entao nao precisa de permissao de telefone. Vale para telefone e WhatsApp.
 */
final class Ligacoes {
    private static final long MAXIMO = 90000;
    private static final Handler main = new Handler(Looper.getMainLooper());
    private static final Runnable fim = Ligacoes::encerrar;
    /** Notificacao da chamada que esta tocando, ou null. */
    private static String chave;
    private static PendingIntent recusar;

    private Ligacoes() {}

    /** Devolve true quando a notificacao e de chamada e ja foi tratada aqui. */
    static boolean chegou(Context c, StatusBarNotification sbn) {
        Notification n = sbn.getNotification();
        if (!Notification.CATEGORY_CALL.equals(n.category)) return false;
        if (!Apps.opcao(c, "ligacoes")) return true;
        PendingIntent nao = n.extras.getParcelable(Notification.EXTRA_DECLINE_INTENT);
        boolean atender = n.extras.getParcelable(Notification.EXTRA_ANSWER_INTENT) != null;
        if (n.actions != null) for (Notification.Action a : n.actions) {
            String nome = a.title == null ? "" : Filtros.simples(a.title.toString());
            if (nao == null && nome.matches(".*\\b(recusar|rejeitar|ignorar|decline|reject)\\b.*")) nao = a.actionIntent;
            if (nome.matches(".*\\b(atender|aceitar|answer|accept)\\b.*")) atender = true;
        }
        PendingIntent acao = nao;
        boolean tocando = atender && nao != null;
        String quem = nome(n.extras);
        main.post(() -> {
            if (tocando) tocar(c, sbn.getKey(), quem, acao);
            else if (sbn.getKey().equals(chave)) encerrar(); // atendida no celular
        });
        return true;
    }

    private static String nome(Bundle e) {
        CharSequence t = e.getCharSequence(Notification.EXTRA_TITLE);
        return t == null || t.toString().trim().isEmpty() ? "Número desconhecido" : t.toString().trim();
    }

    static void saiu(StatusBarNotification sbn) {
        String k = sbn.getKey();
        main.post(() -> {
            if (k.equals(chave)) encerrar();
        });
    }

    private static void tocar(Context c, String k, String quem, PendingIntent acao) {
        recusar = acao;
        if (k.equals(chave)) return;
        RelogioService s = RelogioService.atual;
        if (s == null || !s.conectado() || Silencio.cala(c, quem)) return;
        chave = k;
        main.removeCallbacks(fim);
        main.postDelayed(fim, MAXIMO);
        RelogioService.revisar();
        s.enviar(Quadros.notificacao(1, quem, "Ligando"));
    }

    private static void encerrar() {
        if (chave == null) return;
        limpar();
        RelogioService s = RelogioService.atual;
        if (s != null) s.enviar(Quadros.montar(0x6F, Quadros.GRAVAR, new byte[] {0}));
    }

    private static void limpar() {
        main.removeCallbacks(fim);
        chave = null;
        recusar = null;
        RelogioService.revisar();
    }

    /** O relogio so precisa avisar o celular enquanto a chamada toca. */
    static boolean precisaAvisos() {
        return chave != null;
    }

    static void receber(byte[] b) {
        if (chave == null || b.length != 6 || (b[0] & 0xFF) != 0xBC || b[1] != 0x6F || b[2] != 3 || b[4] != 0) return;
        PendingIntent p = recusar;
        limpar();
        try {
            if (p != null) p.send();
        } catch (PendingIntent.CanceledException e) {
            // A chamada acabou antes.
        }
    }
}
