package br.com.blendon.relogio;

import android.content.Context;
import android.content.SharedPreferences;
import java.time.LocalDate;
import java.util.Iterator;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Guarda os ultimos numeros do dia que o relogio mandou, para o widget e o resumo da noite. */
final class Dados {
    private Dados() {}

    private static final Contas.Remonta remonta = new Contas.Remonta();

    static synchronized void receber(Context c, byte[] pedaco) {
        byte[] b = remonta.juntar(pedaco);
        if (b == null) return;
        int[] d = Contas.dados(b);
        if (d == null) return;
        int cmd = b[1] & 0xFF;
        if (cmd == 0x48 && d.length > 0 && d[0] <= 100) guardar(c, "bateria", d[0]);
        else if (cmd == 0x51 && d.length >= 16) guardar(c, "passos", Contas.u32(d, 0));
        else if (cmd == 0x69 && d.length >= 16) guardar(c, "passos", Contas.u32(d, 0));
        else if (cmd == 0x5F && d.length >= 48) {
            int min = 999, max = 0;
            for (int i = d.length - 48; i < d.length; i++) if (d[i] >= 30 && d[i] <= 220) {
                min = Math.min(min, d[i]);
                max = Math.max(max, d[i]);
            }
            if (max > 0) {
                guardar(c, "bpm", min * 1000L + max);
                historico(c, min * 1000 + max);
            }
        } else if (cmd == 0x4F && d.length > 1) {
            noite(c, b);
            int h = Contas.horarios(d);
            if (h > 0 && Contas.u32(d, h + 4) / 86400 == LocalDate.now().toEpochDay() && Contas.sono(d) > 0) guardar(c, "sono", Contas.sono(d));
        }
    }

    private static void guardar(Context c, String nome, long valor) {
        SharedPreferences p = Apps.prefs(c);
        String hoje = LocalDate.now().toString();
        boolean mesmoDia = hoje.equals(p.getString("dado_dia", ""));
        if (mesmoDia && p.getLong("dado_" + nome, -1) == valor) return; // nada mudou: nao redesenha
        SharedPreferences.Editor e = p.edit();
        if (!mesmoDia) e.putString("dado_dia", hoje).remove("dado_passos").remove("dado_bpm").remove("dado_sono");
        e.putLong("dado_" + nome, valor).apply();
        if (nome.equals("passos") || nome.equals("bateria")) WidgetProvider.desenhar(c);
    }

    /**
     * O relogio entrega cada noite uma vez so. Guarda o quadro inteiro das ultimas 14,
     * para a tela poder ler depois, mesmo que ele tenha chegado com o app fechado.
     */
    private static void noite(Context c, byte[] b) {
        JSONArray l = Agenda.ler(c, "noites"), novo = new JSONArray();
        String h = Quadros.hex(b);
        for (int i = 0; i < l.length(); i++) if (h.equals(l.optString(i))) return;
        for (int i = Math.max(0, l.length() - 13); i < l.length(); i++) novo.put(l.optString(i));
        Apps.prefs(c).edit().putString("noites", novo.put(h).toString()).commit();
    }

    /** Batimentos de cada dia, para a aba Semana nao depender de abrir o app. */
    private static void historico(Context c, int valor) {
        SharedPreferences p = Apps.prefs(c);
        try {
            JSONObject o = new JSONObject(p.getString("batimentos", "{}"));
            String hoje = LocalDate.now().toString(), velho = LocalDate.now().minusDays(30).toString();
            if (o.optInt(hoje) == valor) return;
            o.put(hoje, valor);
            for (Iterator<String> i = o.keys(); i.hasNext(); ) if (i.next().compareTo(velho) < 0) i.remove();
            p.edit().putString("batimentos", o.toString()).apply();
        } catch (JSONException e) {
            p.edit().remove("batimentos").apply();
        }
    }

    /** Valor de hoje, ou -1. A bateria vale mesmo que seja de ontem. */
    static long ler(Context c, String nome) {
        SharedPreferences p = Apps.prefs(c);
        if (!nome.equals("bateria") && !LocalDate.now().toString().equals(p.getString("dado_dia", ""))) return -1;
        return p.getLong("dado_" + nome, -1);
    }

    static int meta(Context c) {
        return Apps.prefs(c).getInt("meta", 8000);
    }
}
