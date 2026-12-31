package br.com.blendon.relogio;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Apps que podem mandar notificacao ao relogio e o numero de icone de cada um. */
final class Apps {
    static final Map<String, Object[]> TODOS = new LinkedHashMap<>();
    static {
        // Numeros conferidos no relogio com firmware NJ-L0P-2.0.3:
        // 2 chamada perdida, 3 SMS, 4 WeChat, 5 QQ, 6 Facebook, 7 Messenger, 8 X, 9 Instagram,
        // 10 Skype, 11 WhatsApp, 12 LINE, 13 e-mail, 14 Weibo, 15 Snapchat, 16 Gmail,
        // 17 LinkedIn, 18 KakaoTalk, 19 a 31 balao generico (aparece sem vibrar).
        TODOS.put("com.whatsapp", new Object[] {"WhatsApp", 11});
        TODOS.put("com.whatsapp.w4b", new Object[] {"WhatsApp Business", 11});
        TODOS.put("com.instagram.android", new Object[] {"Instagram", 9});
        TODOS.put("com.facebook.orca", new Object[] {"Messenger", 7});
        TODOS.put("com.facebook.katana", new Object[] {"Facebook", 6});
        TODOS.put("org.telegram.messenger", new Object[] {"Telegram", Quadros.AVISO});
        TODOS.put("com.google.android.gm", new Object[] {"Gmail", 16});
        TODOS.put("com.google.android.apps.messaging", new Object[] {"Mensagens do Google (SMS)", 3});
        TODOS.put("com.samsung.android.messaging", new Object[] {"Mensagens da Samsung (SMS)", 3});
        TODOS.put("com.linkedin.android", new Object[] {"LinkedIn", 17});
        TODOS.put("com.twitter.android", new Object[] {"X", 8});
        // O relogio nao aceita icone novo. Estes usam os de apps que o dono nao tem, pela cor mais parecida.
        // O terceiro item e a regra do app. Os sem regra repassam tudo. O quarto e o nome curto do titulo.
        // banco: so dinheiro recebido. corrida: um aviso por etapa. diario: um por dia. agenda e nome: tudo.
        TODOS.put("br.com.intermedium", new Object[] {"Inter", 14, "banco", "INTER"});
        TODOS.put("br.com.bb.android", new Object[] {"Banco do Brasil", 15, "banco", "BB"});
        TODOS.put("com.nu.production", new Object[] {"Nubank", 5, "banco", "NUBANK"});
        TODOS.put("com.picpay", new Object[] {"PicPay", 4, "banco", "PICPAY"});
        TODOS.put("com.votorantim.bvpd", new Object[] {"Banco BV", 17, "banco", "BV"});
        TODOS.put("br.gov.caixa.tem", new Object[] {"CAIXA Tem", 10, "banco", "CAIXA TEM"});
        TODOS.put("com.taxis99", new Object[] {"99", 18, "corrida", "99"});
        TODOS.put("com.google.android.calendar", new Object[] {"Agenda do Google", 13, "agenda", "AGENDA"});
        TODOS.put("com.samsung.android.calendar", new Object[] {"Agenda da Samsung", 13, "agenda", "AGENDA"});
        TODOS.put("com.anthropic.claude", new Object[] {"Claude", 8, "nome", "CLAUDE"});
        TODOS.put("com.duolingo", new Object[] {"Duolingo", 12, "diario", "DUOLINGO"});
        TODOS.put("com.google.android.apps.maps", new Object[] {"Maps", Quadros.AVISO, "rota", "ROTA"});
        TODOS.put("brisa", new Object[] {"Brisacliente", Quadros.AVISO, "conta", "BRISANET"});
    }

    /** Opcoes que ja vem ligadas. */
    private static final List<String> LIGADAS = Arrays.asList("ligacoes", "juntar", "faturas", "bateria", "bomdia", "resumo", "focosilencio", "contatonovo", "esquecida");

    private Apps() {}

    static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("relogio", Context.MODE_PRIVATE);
    }

    static boolean ligado(Context c, String pacote) {
        boolean padrao = TODOS.containsKey(pacote) && (pacote.equals("com.whatsapp") || regra(pacote) != null);
        return prefs(c).getBoolean("app_" + pacote, padrao);
    }

    static boolean opcao(Context c, String nome) {
        return prefs(c).getBoolean("op_" + nome, LIGADAS.contains(nome));
    }

    /** O nome do pacote da Brisanet varia. Todos viram um so. */
    static String apelido(String pacote) {
        return pacote.contains("brisa") ? "brisa" : pacote;
    }

    /** Nulo para os de mensagem. "outro" para qualquer app fora da lista: so chega se a pessoa ligar. */
    static String regra(String pacote) {
        Object[] a = TODOS.get(pacote);
        if (a == null) return "outro";
        return a.length > 2 ? (String) a[2] : null;
    }

    /** Nome curto, que vira o titulo no relogio. */
    static String nome(Context c, String pacote) {
        Object[] a = TODOS.get(pacote);
        if (a != null) return (String) a[3];
        try {
            PackageManager g = c.getPackageManager();
            return g.getApplicationLabel(g.getApplicationInfo(pacote, 0)).toString().toUpperCase(new Locale("pt", "BR"));
        } catch (PackageManager.NameNotFoundException e) {
            return "AVISO";
        }
    }

    static int tipo(String pacote) {
        Object[] a = TODOS.get(pacote);
        return a == null ? Quadros.AVISO : (Integer) a[1];
    }
}
