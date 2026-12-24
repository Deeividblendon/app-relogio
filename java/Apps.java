package br.com.blendon.relogio;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.LinkedHashMap;
import java.util.Map;

/** Apps que podem mandar notificacao ao relogio e o numero de icone de cada um. */
final class Apps {
    static final Map<String, Object[]> TODOS = new LinkedHashMap<>();
    static {
        TODOS.put("com.whatsapp", new Object[] {"WhatsApp", 10});
        TODOS.put("com.whatsapp.w4b", new Object[] {"WhatsApp Business", 28});
        TODOS.put("com.instagram.android", new Object[] {"Instagram", 18});
        TODOS.put("org.telegram.messenger", new Object[] {"Telegram", 24});
        TODOS.put("com.google.android.gm", new Object[] {"Gmail", 11});
        TODOS.put("com.google.android.apps.messaging", new Object[] {"Mensagens (SMS)", 3});
    }

    private Apps() {}

    static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("relogio", Context.MODE_PRIVATE);
    }

    static boolean ligado(Context c, String pacote) {
        return TODOS.containsKey(pacote) && prefs(c).getBoolean("app_" + pacote, pacote.equals("com.whatsapp"));
    }

    static int tipo(String pacote) {
        return (Integer) TODOS.get(pacote)[1];
    }
}
