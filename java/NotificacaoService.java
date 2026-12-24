package br.com.blendon.relogio;

import android.app.Notification;
import android.os.Bundle;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;
import java.util.LinkedHashMap;
import java.util.Map;

/** Le as notificacoes dos apps escolhidos e repassa ao relogio. Nada e gravado. */
public class NotificacaoService extends NotificationListenerService {
    private final Map<String, String> ultimas = new LinkedHashMap<String, String>() {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, String> e) {
            return size() > 50;
        }
    };

    @Override
    public void onListenerConnected() {
        if (Musica.atual == null) new Musica(this);
    }

    @Override
    public void onListenerDisconnected() {
        if (Musica.atual != null) Musica.atual.encerrar();
    }

    @Override
    public void onDestroy() {
        if (Musica.atual != null) Musica.atual.encerrar();
        super.onDestroy();
    }

    @Override
    public void onNotificationPosted(StatusBarNotification sbn) {
        if (!Apps.ligado(this, sbn.getPackageName()) || sbn.isOngoing()) return;
        Notification n = sbn.getNotification();
        if ((n.flags & Notification.FLAG_GROUP_SUMMARY) != 0) return;
        Bundle e = n.extras;
        if (Apps.opcao(this, "semgrupos") && grupo(e)) return;
        CharSequence titulo = e.getCharSequence(Notification.EXTRA_TITLE);
        CharSequence texto = e.getCharSequence(Notification.EXTRA_TEXT);
        if (titulo == null || texto == null || texto.length() == 0) return;
        String conteudo = titulo + "\n" + texto;
        if (conteudo.equals(ultimas.put(sbn.getKey(), conteudo))) return;
        RelogioService s = RelogioService.atual;
        if (s != null) s.enviar(Quadros.notificacao(Apps.tipo(sbn.getPackageName()), titulo.toString(), texto.toString(), Apps.maxTexto(this)));
    }

    private static boolean grupo(Bundle e) {
        return e.getBoolean(Notification.EXTRA_IS_GROUP_CONVERSATION, false)
                || e.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE) != null;
    }

    @Override
    public void onNotificationRemoved(StatusBarNotification sbn) {
        ultimas.remove(sbn.getKey());
    }
}
