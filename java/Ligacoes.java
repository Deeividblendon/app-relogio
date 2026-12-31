package br.com.blendon.relogio;

import android.app.Notification;
import android.app.PendingIntent;
import android.content.Context;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.service.notification.StatusBarNotification;
import java.util.Arrays;
import java.util.List;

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
    private static PendingIntent atender;

    private Ligacoes() {}

    /** Devolve true quando a notificacao e de chamada e ja foi tratada aqui. */
    static boolean chegou(Context c, StatusBarNotification sbn) {
        Notification n = sbn.getNotification();
        if (perdida(c, sbn.getPackageName(), n)) return true;
        if (!Notification.CATEGORY_CALL.equals(n.category)) return false;
        if (!Apps.opcao(c, "ligacoes")) return true;
        PendingIntent nao = n.extras.getParcelable(Notification.EXTRA_DECLINE_INTENT);
        PendingIntent sim = n.extras.getParcelable(Notification.EXTRA_ANSWER_INTENT);
        if (n.actions != null) for (Notification.Action a : n.actions) {
            String nome = a.title == null ? "" : Filtros.simples(a.title.toString());
            if (nao == null && nome.matches(".*\\b(recusar|rejeitar|ignorar|decline|reject)\\b.*")) nao = a.actionIntent;
            if (nome.matches(".*\\b(atender|aceitar|answer|accept)\\b.*") && sim == null) sim = a.actionIntent;
        }
        PendingIntent acao = nao, resposta = sim;
        boolean tocando = sim != null && nao != null;
        String quem = nome(n.extras);
        main.post(() -> {
            if (tocando) tocar(c, sbn.getKey(), quem, acao, resposta);
            else if (sbn.getKey().equals(chave)) encerrar(); // atendida no celular
        });
        return true;
    }

    private static final List<String> TELEFONES = Arrays.asList("com.samsung.android.dialer", "com.samsung.android.incallui",
            "com.samsung.android.app.telephonyui", "com.google.android.dialer", "com.android.server.telecom");
    private static String ultimaPerdida = "";
    private static long quandoPerdida;

    /** Chamada perdida do telefone. A do WhatsApp ja chega como mensagem. */
    private static boolean perdida(Context c, String pacote, Notification n) {
        if (!TELEFONES.contains(pacote)) return false;
        String titulo = campo(n.extras, Notification.EXTRA_TITLE), texto = campo(n.extras, Notification.EXTRA_TEXT);
        boolean noTitulo = Filtros.simples(titulo).contains("perdida"), noTexto = Filtros.simples(texto).contains("perdida");
        if (!Notification.CATEGORY_MISSED_CALL.equals(n.category) && !noTitulo && !noTexto) return false;
        long agora = System.currentTimeMillis();
        if (!Apps.opcao(c, "ligacoes") || n.when > 0 && agora - n.when > 10 * 60 * 1000) return true;
        String quem = noTitulo && !texto.isEmpty() ? texto : titulo;
        // O telefone costuma publicar o mesmo aviso duas vezes, uma delas como resumo.
        if (quem.isEmpty() || quem.equals(ultimaPerdida) && agora - quandoPerdida < 30000 || Silencio.cala(c, quem)) return true;
        ultimaPerdida = quem;
        quandoPerdida = agora;
        RelogioService s = RelogioService.atual;
        if (s != null) s.enviar(Quadros.notificacao(2, "Chamada perdida", quem));
        return true;
    }

    private static String campo(Bundle e, String nome) {
        CharSequence t = e.getCharSequence(nome);
        return t == null ? "" : t.toString().trim();
    }

    private static String nome(Bundle e) {
        String t = campo(e, Notification.EXTRA_TITLE);
        return t.isEmpty() ? "Número desconhecido" : t;
    }

    static void saiu(StatusBarNotification sbn) {
        String k = sbn.getKey();
        main.post(() -> {
            if (k.equals(chave)) encerrar();
        });
    }

    private static void tocar(Context c, String k, String quem, PendingIntent acao, PendingIntent resposta) {
        recusar = acao;
        atender = resposta;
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
        atender = null;
        RelogioService.revisar();
    }

    /** O relogio so precisa avisar o celular enquanto a chamada toca. */
    static boolean precisaAvisos() {
        return chave != null;
    }

    static void receber(byte[] b) {
        if (chave == null || b.length != 6 || (b[0] & 0xFF) != 0xBC || b[1] != 0x6F || b[2] != 3 || b[4] != 0 && b[4] != 1) return;
        // Ao atender, a tela do relogio fecha quando o telefone muda o aviso da chamada.
        PendingIntent p = b[4] == 1 ? atender : recusar;
        if (b[4] == 0) limpar();
        try {
            if (p != null) p.send();
        } catch (PendingIntent.CanceledException e) {
            // A chamada acabou antes.
        }
    }
}
