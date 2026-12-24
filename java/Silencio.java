package br.com.blendon.relogio;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.Calendar;

/** Horarios em que o relogio nao vibra, exceto para os contatos escolhidos. */
final class Silencio {
    private Silencio() {}

    static boolean cala(Context c, String titulo) {
        SharedPreferences p = Apps.prefs(c);
        Calendar h = Calendar.getInstance();
        int agora = h.get(Calendar.HOUR_OF_DAY) * 60 + h.get(Calendar.MINUTE);
        int dia = h.get(Calendar.DAY_OF_WEEK);
        boolean util = dia != Calendar.SUNDAY && (dia != Calendar.SATURDAY || Apps.opcao(c, "sabado"));
        boolean quieto = Apps.opcao(c, "dormir") && periodo(p, "dormir", "22:00", "06:00", agora)
                || Apps.opcao(c, "trabalho") && util && periodo(p, "trabalho", "08:00", "18:00", agora);
        return quieto && !Filtros.liberado(p.getString("contatos", ""), titulo);
    }

    private static boolean periodo(SharedPreferences p, String nome, String ini, String fim, int agora) {
        return Filtros.dentro(Filtros.minutos(p.getString(nome + "_ini", ini)), Filtros.minutos(p.getString(nome + "_fim", fim)), agora);
    }
}
