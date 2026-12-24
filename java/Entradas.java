package br.com.blendon.relogio;

import android.content.Context;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Locale;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Dinheiro que entrou, anotado a partir dos avisos dos bancos. Fica so no celular, sem o nome de quem mandou. */
final class Entradas {
    private static final int MAXIMO = 1000;

    private Entradas() {}

    static synchronized void anotar(Context c, String banco, String texto) {
        long centavos = Contas.centavos(texto), agora = System.currentTimeMillis();
        if (centavos <= 0) return;
        JSONArray l = Agenda.ler(c, "entradas"), novo = new JSONArray();
        JSONObject u = l.optJSONObject(l.length() - 1);
        // O banco pode atualizar o mesmo aviso logo depois.
        if (u != null && agora - u.optLong("quando") < 60000 && u.optLong("centavos") == centavos && banco.equals(u.optString("banco"))) return;
        for (int i = Math.max(0, l.length() - MAXIMO + 1); i < l.length(); i++) novo.put(l.optJSONObject(i));
        try {
            novo.put(new JSONObject().put("quando", agora).put("banco", banco).put("centavos", centavos));
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
        Apps.prefs(c).edit().putString("entradas", novo.toString()).apply();
        WidgetProvider.desenhar(c);
    }

    static synchronized void apagar(Context c, long quando) {
        JSONArray l = Agenda.ler(c, "entradas"), novo = new JSONArray();
        for (int i = 0; i < l.length(); i++) if (l.optJSONObject(i).optLong("quando") != quando) novo.put(l.optJSONObject(i));
        Apps.prefs(c).edit().putString("entradas", novo.toString()).apply();
        WidgetProvider.desenhar(c);
    }

    /** Quantidade e soma em centavos de hoje. */
    static long[] hoje(Context c) {
        JSONArray l = Agenda.ler(c, "entradas");
        long inicio = LocalDate.now().atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli(), n = 0, total = 0;
        for (int i = 0; i < l.length(); i++) if (l.optJSONObject(i).optLong("quando") >= inicio) {
            n++;
            total += l.optJSONObject(i).optLong("centavos");
        }
        return new long[] {n, total};
    }

    static String reais(long centavos) {
        return String.format(new Locale("pt", "BR"), "R$ %,.2f", centavos / 100.0);
    }

    /** Tabela para o Planilhas. O ponto e virgula e a virgula decimal sao os do Brasil. */
    static String tabela(Context c) {
        JSONArray l = Agenda.ler(c, "entradas");
        StringBuilder s = new StringBuilder("\uFEFFData;Hora;Banco;Valor\r\n");
        for (int i = 0; i < l.length(); i++) {
            JSONObject o = l.optJSONObject(i);
            LocalDateTime q = LocalDateTime.ofInstant(Instant.ofEpochMilli(o.optLong("quando")), ZoneId.systemDefault());
            s.append(String.format(Locale.ROOT, "%02d/%02d/%d;%02d:%02d;%s;%d,%02d\r\n", q.getDayOfMonth(), q.getMonthValue(), q.getYear(),
                    q.getHour(), q.getMinute(), o.optString("banco"), o.optLong("centavos") / 100, o.optLong("centavos") % 100));
        }
        return s.toString();
    }
}
