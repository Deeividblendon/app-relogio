package br.com.blendon.relogio;

import android.content.Context;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

/** A primeira mensagem vibra na hora. As seguintes da mesma conversa esperam e chegam juntas. Tudo na linha principal. */
final class Juntar {
    private static final long ESPERA = 45000;
    private static final Map<String, Conversa> conversas = new HashMap<>();

    private static final class Conversa {
        long ultimoEnvio;
        int guardadas, tipo;
        String titulo, texto;
    }

    private Juntar() {}

    static void chegou(Context c, String chave, int tipo, String titulo, String texto) {
        long agora = System.currentTimeMillis();
        Conversa v = conversas.get(chave);
        if (v == null) conversas.put(chave, v = new Conversa());
        v.tipo = tipo;
        v.titulo = titulo;
        v.texto = texto;
        v.guardadas++;
        if (agora - v.ultimoEnvio >= ESPERA) enviar(v, agora);
        else if (v.guardadas == 1) Agenda.acordar(c, Agenda.JUNTAR, proximo());
    }

    private static long proximo() {
        long r = Long.MAX_VALUE;
        for (Conversa v : conversas.values()) if (v.guardadas > 0) r = Math.min(r, v.ultimoEnvio + ESPERA);
        return r;
    }

    private static void enviar(Conversa v, long agora) {
        RelogioService s = RelogioService.atual;
        if (s != null) s.enviar(Quadros.notificacao(v.tipo, v.titulo, Contas.juntas(v.guardadas, v.texto)));
        v.guardadas = 0;
        v.ultimoEnvio = agora;
    }

    static void soltar(Context c) {
        long agora = System.currentTimeMillis();
        for (Iterator<Conversa> i = conversas.values().iterator(); i.hasNext(); ) {
            Conversa v = i.next();
            if (agora - v.ultimoEnvio < ESPERA - 500) continue;
            if (v.guardadas > 0) enviar(v, agora); else i.remove();
        }
        if (proximo() != Long.MAX_VALUE) Agenda.acordar(c, Agenda.JUNTAR, proximo());
    }

    /** Lida no celular: nao precisa mais vibrar. */
    static void lida(String chave) {
        Conversa v = conversas.get(chave);
        if (v != null) v.guardadas = 0;
    }
}
