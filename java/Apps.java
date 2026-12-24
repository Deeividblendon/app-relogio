package br.com.blendon.relogio;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.LinkedHashMap;
import java.util.Map;

/** Apps que podem mandar notificacao ao relogio e o numero de icone de cada um. */
final class Apps {
    static final Map<String, Object[]> TODOS = new LinkedHashMap<>();
    static {
        // Numeros conferidos no relogio com firmware NJ-L0P-2.0.3:
        // 2 chamada perdida, 3 SMS, 4 WeChat, 5 QQ, 6 Facebook, 7 Messenger, 8 X, 9 Instagram,
        // 10 Skype, 11 WhatsApp, 12 LINE, 13 e-mail, 14 Weibo, 15 Snapchat, 16 Gmail,
        // 17 LinkedIn, 18 KakaoTalk, 19 a 31 balao generico (usado no Telegram).
        TODOS.put("com.whatsapp", new Object[] {"WhatsApp", 11});
        TODOS.put("com.whatsapp.w4b", new Object[] {"WhatsApp Business", 11});
        TODOS.put("com.instagram.android", new Object[] {"Instagram", 9});
        TODOS.put("com.facebook.orca", new Object[] {"Messenger", 7});
        TODOS.put("com.facebook.katana", new Object[] {"Facebook", 6});
        TODOS.put("org.telegram.messenger", new Object[] {"Telegram", 19});
        TODOS.put("com.google.android.gm", new Object[] {"Gmail", 16});
        TODOS.put("com.google.android.apps.messaging", new Object[] {"Mensagens do Google (SMS)", 3});
        TODOS.put("com.samsung.android.messaging", new Object[] {"Mensagens da Samsung (SMS)", 3});
        TODOS.put("com.linkedin.android", new Object[] {"LinkedIn", 17});
        TODOS.put("com.twitter.android", new Object[] {"X", 8});
        // O terceiro item e a regra do app. Os sem regra repassam tudo.
        // banco: so dinheiro recebido. corrida: um aviso por etapa. diario: um por dia. agenda e nome: tudo.
        TODOS.put("br.com.intermedium", new Object[] {"Inter", 19, "banco"});
        TODOS.put("br.com.bb.android", new Object[] {"Banco do Brasil", 19, "banco"});
        TODOS.put("com.nu.production", new Object[] {"Nubank", 19, "banco"});
        TODOS.put("com.picpay", new Object[] {"PicPay", 19, "banco"});
        TODOS.put("com.votorantim.bvpd", new Object[] {"Banco BV", 19, "banco"});
        TODOS.put("br.gov.caixa.tem", new Object[] {"CAIXA Tem", 19, "banco"});
        TODOS.put("com.taxis99", new Object[] {"99", 19, "corrida"});
        TODOS.put("com.google.android.calendar", new Object[] {"Agenda do Google", 19, "agenda"});
        TODOS.put("com.samsung.android.calendar", new Object[] {"Agenda da Samsung", 19, "agenda"});
        TODOS.put("com.anthropic.claude", new Object[] {"Claude", 19, "nome"});
        TODOS.put("com.duolingo", new Object[] {"Duolingo", 19, "diario"});
    }

    private Apps() {}

    static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("relogio", Context.MODE_PRIVATE);
    }

    static boolean ligado(Context c, String pacote) {
        return TODOS.containsKey(pacote) && prefs(c).getBoolean("app_" + pacote, pacote.equals("com.whatsapp") || regra(pacote) != null);
    }

    static boolean opcao(Context c, String nome) {
        return prefs(c).getBoolean("op_" + nome, false);
    }

    /** O relogio com certeza aceita 120 bytes. 200 e opcional, ate ser testado. */
    static int maxTexto(Context c) {
        return opcao(c, "longas") ? 200 : 120;
    }

    static String regra(String pacote) {
        Object[] a = TODOS.get(pacote);
        return a != null && a.length > 2 ? (String) a[2] : null;
    }

    static String nome(String pacote) {
        return (String) TODOS.get(pacote)[0];
    }

    static int tipo(String pacote) {
        return (Integer) TODOS.get(pacote)[1];
    }
}
