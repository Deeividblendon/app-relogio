package br.com.blendon.relogio;

import android.content.Context;
import android.content.SharedPreferences;
import java.time.LocalDate;

/** Guarda os ultimos numeros do dia que o relogio mandou, para o widget e o resumo da noite. */
final class Dados {
    private Dados() {}

    static void receber(Context c, byte[] b) {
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
            if (max > 0) guardar(c, "bpm", min * 1000L + max);
        } else if (cmd == 0x4F && Contas.sono(d) > 0
                && Contas.u32(d, 16) / 86400 == LocalDate.now().toEpochDay()) guardar(c, "sono", Contas.sono(d));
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
