package br.com.blendon.relogio;

import android.content.Context;
import java.util.HashMap;
import java.util.Map;

/** Lembra, uma vez so, de quem espera resposta. Vale para os contatos escolhidos e para numeros novos. Tudo na linha principal. */
final class Esquecidas {
    private static final Map<String, Espera> esperas = new HashMap<>();

    private static final class Espera {
        final String quem;
        final long desde = System.currentTimeMillis();

        Espera(String quem) {
            this.quem = quem;
        }
    }

    private Esquecidas() {}

    private static long prazo(Context c) {
        return Apps.prefs(c).getInt("esquecida_min", 30) * 60000L;
    }

    static void chegou(Context c, String chave, String quem, boolean novo) {
        if (!Apps.opcao(c, "esquecida") || esperas.containsKey(chave)) return;
        if (!novo && !Filtros.liberado(Apps.prefs(c).getString("contatos", ""), quem)) return;
        esperas.put(chave, new Espera(quem));
        marcar(c);
    }

    /** A notificacao sumiu: foi lida, respondida ou dispensada. */
    static void lida(Context c, String chave) {
        if (esperas.remove(chave) != null) marcar(c);
    }

    private static void marcar(Context c) {
        long menor = Long.MAX_VALUE;
        for (Espera e : esperas.values()) menor = Math.min(menor, e.desde);
        if (menor == Long.MAX_VALUE) Agenda.cancelar(c, Agenda.ESQUECIDA);
        else Agenda.acordar(c, Agenda.ESQUECIDA, Math.max(menor + prazo(c), System.currentTimeMillis() + 1000));
    }

    static void conferir(Context c) {
        if (esperas.isEmpty()) return;
        if (Silencio.quieto(c)) { // no horario silencioso, espera mais meia hora
            Agenda.acordar(c, Agenda.ESQUECIDA, System.currentTimeMillis() + 30 * 60000L);
            return;
        }
        long agora = System.currentTimeMillis();
        for (Espera e : new java.util.ArrayList<>(esperas.values())) {
            if (agora - e.desde < prazo(c) - 1000) continue;
            Avisos.noRelogio("SEM RESPOSTA", e.quem + " espera você há " + (agora - e.desde) / 60000 + " min.");
            esperas.values().remove(e);
        }
        marcar(c);
    }
}
