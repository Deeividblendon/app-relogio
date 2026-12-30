package br.com.blendon.relogio;

import android.app.Notification;
import android.os.Bundle;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;

/** Le as notificacoes dos apps escolhidos e repassa ao relogio. So o valor e a hora das entradas de dinheiro ficam gravados. */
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
        if (Ligacoes.chegou(this, sbn)) return;
        String pacote = Apps.apelido(sbn.getPackageName());
        if (!Apps.ligado(this, pacote)) return;
        String regra = Apps.regra(pacote);
        // A corrida e o compromisso podem vir como notificacao fixa. Nos outros apps, a fixa e so progresso.
        if ("rota".equals(regra) && !sbn.isOngoing()) return;
        if (sbn.isOngoing() && !"corrida".equals(regra) && !"agenda".equals(regra) && !"rota".equals(regra)) return;
        Notification n = sbn.getNotification();
        if ((n.flags & Notification.FLAG_GROUP_SUMMARY) != 0) return;
        Bundle e = n.extras;
        if (Apps.opcao(this, "semgrupos") && grupo(e)) return;
        String titulo = texto(e, Notification.EXTRA_TITLE), texto = texto(e, Notification.EXTRA_TEXT);
        if (regra == null ? titulo.isEmpty() || texto.isEmpty() : titulo.isEmpty() && texto.isEmpty()) return;

        String quem = titulo, conversa = sbn.getKey(), chave = sbn.getKey(), conteudo = titulo + "\n" + texto;
        if (regra != null) {
            // O icone destes apps no relogio e generico, entao o nome do app vira o titulo.
            String tudo = titulo.isEmpty() ? texto : texto.isEmpty() ? titulo : titulo + ". " + texto;
            if (regra.equals("banco")) {
                if (Filtros.entrada(tudo)) {
                    if (!conteudo.equals(ultimas.get(chave))) Entradas.anotar(this, Apps.nome(this, pacote), tudo);
                } else if (!Apps.opcao(this, "bancotudo") && (!Apps.opcao(this, "faturas") || !Filtros.fatura(tudo))) {
                    return;
                }
                if (Apps.opcao(this, "semvalor")) tudo = Filtros.semValor(tudo);
            } else if (regra.equals("conta")) {
                if (!Apps.opcao(this, "faturas") || !Filtros.fatura(tudo)) return;
            } else if (regra.equals("rota")) {
                // Vibra so quando a instrucao muda, nao a cada metro.
                chave = pacote;
                conteudo = Filtros.rota(tudo);
                if (conteudo.isEmpty()) return;
            } else if (regra.equals("corrida")) {
                String etapa = Filtros.corrida(tudo);
                if (etapa == null) return;
                // O tempo de chegada muda a cada minuto: so avisa quando a etapa muda.
                chave = pacote;
                conteudo = etapa;
            } else if (regra.equals("diario")) {
                chave = pacote;
                conteudo = LocalDate.now().toString();
            }
            titulo = Apps.nome(this, pacote);
            texto = tudo;
        }
        if (conteudo.equals(ultimas.put(chave, conteudo))) return;
        if (regra == null && !grupo(e)) {
            boolean novo = Filtros.numero(quem);
            Esquecidas.chegou(this, conversa, quem, novo);
            if (novo && Apps.opcao(this, "contatonovo")) {
                titulo = "NOVO CONTATO";
                texto = quem + ": " + texto;
            }
        }
        if (Silencio.cala(this, quem, titulo + " " + texto)) return;
        if ((regra == null || regra.equals("outro")) && Apps.opcao(this, "juntar")) {
            Juntar.chegou(this, conversa, Apps.tipo(pacote), titulo, texto);
            return;
        }
        RelogioService s = RelogioService.atual;
        if (s != null) s.enviar(Quadros.notificacao(Apps.tipo(pacote), titulo, texto));
    }

    private static String texto(Bundle e, String campo) {
        CharSequence t = e.getCharSequence(campo);
        return t == null ? "" : t.toString().trim();
    }

    private static boolean grupo(Bundle e) {
        return e.getBoolean(Notification.EXTRA_IS_GROUP_CONVERSATION, false)
                || e.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE) != null;
    }

    @Override
    public void onNotificationRemoved(StatusBarNotification sbn) {
        Ligacoes.saiu(sbn);
        Juntar.lida(sbn.getKey());
        Esquecidas.lida(this, sbn.getKey());
        ultimas.remove(sbn.getKey());
        // Acabou a corrida: a proxima comeca do zero.
        String regra = Apps.regra(sbn.getPackageName());
        if (("corrida".equals(regra) || "rota".equals(regra)) && sbn.isOngoing()) ultimas.remove(sbn.getPackageName());
    }
}
