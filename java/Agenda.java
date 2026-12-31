package br.com.blendon.relogio;

import android.app.AlarmManager;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Notification;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Lembretes escritos no app e alarmes gravados no relogio.
 * O celular so acorda na hora marcada. Os alarmes tocam sozinhos no relogio, mesmo longe do celular.
 */
final class Agenda {
    static final String LEMBRAR = "lembrar", JUNTAR = "juntar", ALARMES = "alarmes", ESQUECIDA = "esquecida";
    private static final long DIA = 24 * 60 * 60 * 1000L;

    private Agenda() {}

    // ---- lembretes ----

    static synchronized JSONArray ler(Context c, String nome) {
        try {
            return new JSONArray(Apps.prefs(c).getString(nome, "[]"));
        } catch (JSONException e) {
            return new JSONArray();
        }
    }

    /** Proxima vez que este horario acontece. */
    static long proxima(int minutoDoDia) {
        return proxima(minutoDoDia, 0);
    }

    static long proxima(int minutoDoDia, int dias) {
        Calendar q = Calendar.getInstance();
        q.set(Calendar.HOUR_OF_DAY, minutoDoDia / 60);
        q.set(Calendar.MINUTE, minutoDoDia % 60);
        q.set(Calendar.SECOND, 0);
        q.set(Calendar.MILLISECOND, 0);
        q.add(Calendar.DAY_OF_MONTH, Contas.diasAte(q.get(Calendar.DAY_OF_WEEK) - 1, q.getTimeInMillis() <= System.currentTimeMillis(), dias));
        return q.getTimeInMillis();
    }

    static synchronized boolean criar(Context c, String texto, String hora, int dias) {
        int m = Filtros.minutos(hora);
        if (m < 0 || dias < 0 || dias > 127 || texto.trim().isEmpty()) return false;
        JSONArray l = ler(c, "lembretes");
        try {
            l.put(new JSONObject().put("id", System.currentTimeMillis()).put("texto", texto.trim()).put("minuto", m)
                    .put("dias", dias).put("quando", proxima(m, dias)));
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
        Apps.prefs(c).edit().putString("lembretes", l.toString()).commit();
        marcar(c);
        return true;
    }

    static synchronized void apagar(Context c, long id) {
        JSONArray l = ler(c, "lembretes"), novo = new JSONArray();
        for (int i = 0; i < l.length(); i++) if (l.optJSONObject(i).optLong("id") != id) novo.put(l.optJSONObject(i));
        Apps.prefs(c).edit().putString("lembretes", novo.toString()).commit();
        marcar(c);
    }

    /** Dispara os vencidos, descarta os de uma vez so e adia os que se repetem. */
    static synchronized void lembrar(Context c) {
        JSONArray l = ler(c, "lembretes"), novo = new JSONArray();
        long agora = System.currentTimeMillis();
        for (int i = 0; i < l.length(); i++) {
            JSONObject o = l.optJSONObject(i);
            long quando = o.optLong("quando");
            if (quando <= agora + 1000) {
                avisar(c, o.optLong("id"), o.optString("texto"), quando < agora - 10 * 60 * 1000);
                int dias = o.optInt("dias", o.optBoolean("todoDia") ? 127 : 0); // ate a 2.3 so havia "todo dia"
                if (dias == 0) continue;
                try {
                    o.put("quando", proxima(o.optInt("minuto"), dias));
                } catch (JSONException e) {
                    throw new IllegalStateException(e);
                }
            }
            novo.put(o);
        }
        Apps.prefs(c).edit().putString("lembretes", novo.toString()).commit();
        marcar(c);
    }

    private static void avisar(Context c, long id, String texto, boolean atrasado) {
        if (atrasado) texto += " (atrasado)";
        RelogioService s = RelogioService.atual;
        boolean noRelogio = s != null && s.conectado();
        if (noRelogio) s.enviar(Quadros.notificacao(Quadros.AVISO, "LEMBRETE", texto));
        // No celular fica sempre registrado. So faz barulho se o relogio estiver longe.
        NotificationManager n = c.getSystemService(NotificationManager.class);
        String canal = noRelogio ? "lembrete_mudo" : "lembrete";
        n.createNotificationChannel(new NotificationChannel(canal, noRelogio ? "Lembretes enviados ao relógio" : "Lembretes com o relógio longe",
                noRelogio ? NotificationManager.IMPORTANCE_LOW : NotificationManager.IMPORTANCE_HIGH));
        n.notify("lembrete", (int) id, new Notification.Builder(c, canal)
                .setSmallIcon(R.drawable.icone_aviso)
                .setContentTitle("Lembrete")
                .setContentText(texto)
                .setContentIntent(PendingIntent.getActivity(c, 0, new Intent(c, MainActivity.class), PendingIntent.FLAG_IMMUTABLE))
                .setAutoCancel(true)
                .build());
    }

    /** Marca so o proximo. Quando ele toca, marca o seguinte. */
    static synchronized void marcar(Context c) {
        JSONArray l = ler(c, "lembretes");
        long menor = Long.MAX_VALUE;
        for (int i = 0; i < l.length(); i++) menor = Math.min(menor, l.optJSONObject(i).optLong("quando"));
        if (menor == Long.MAX_VALUE) c.getSystemService(AlarmManager.class).cancel(tarefa(c, LEMBRAR));
        else acordar(c, LEMBRAR, menor);
        WidgetProvider.desenhar(c);
    }

    static PendingIntent tarefa(Context c, String nome) {
        return PendingIntent.getBroadcast(c, 0, new Intent(c, TarefaReceiver.class).setAction(nome), PendingIntent.FLAG_IMMUTABLE);
    }

    static void cancelar(Context c, String nome) {
        c.getSystemService(AlarmManager.class).cancel(tarefa(c, nome));
    }

    /** De meia em meia hora, sem acordar o celular: se ele estiver dormindo, espera acordar sozinho. */
    static void deTempos(Context c, String nome, boolean sim) {
        AlarmManager a = c.getSystemService(AlarmManager.class);
        if (sim) a.setInexactRepeating(AlarmManager.RTC, System.currentTimeMillis() + AlarmManager.INTERVAL_HALF_HOUR, AlarmManager.INTERVAL_HALF_HOUR, tarefa(c, nome));
        else a.cancel(tarefa(c, nome));
    }

    static void acordar(Context c, String nome, long quando) {
        AlarmManager a = c.getSystemService(AlarmManager.class);
        try {
            a.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, quando, tarefa(c, nome));
        } catch (SecurityException e) {
            a.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, quando, tarefa(c, nome)); // sem permissao de horario exato
        }
    }

    // ---- alarmes do relogio ----

    /** Horario do proximo alarme do celular, ou 0. */
    static long alarmeDoCelular(Context c) {
        AlarmManager.AlarmClockInfo a = c.getSystemService(AlarmManager.class).getNextAlarmClock();
        return a == null ? 0 : a.getTriggerTime();
    }

    static synchronized boolean criarAlarme(Context c, String hora, boolean todoDia) {
        int m = Filtros.minutos(hora);
        JSONArray l = ler(c, "alarmes");
        if (m < 0 || validos(l).length() >= 3) return false;
        l = validos(l);
        try {
            l.put(new JSONObject().put("id", System.currentTimeMillis()).put("minuto", m).put("todoDia", todoDia).put("quando", proxima(m)));
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
        gravarAlarmes(c, l);
        return true;
    }

    static synchronized void apagarAlarme(Context c, long id) {
        JSONArray l = ler(c, "alarmes"), novo = new JSONArray();
        for (int i = 0; i < l.length(); i++) if (l.optJSONObject(i).optLong("id") != id) novo.put(l.optJSONObject(i));
        gravarAlarmes(c, novo);
    }

    private static void gravarAlarmes(Context c, JSONArray l) {
        Apps.prefs(c).edit().putString("alarmes", l.toString()).commit();
        enviarAlarmes(c);
    }

    /** Tira os de uma vez so que ja tocaram. */
    static JSONArray validos(JSONArray l) {
        JSONArray r = new JSONArray();
        for (int i = 0; i < l.length(); i++) {
            JSONObject o = l.optJSONObject(i);
            if (o.optBoolean("todoDia") || o.optLong("quando") > System.currentTimeMillis()) r.put(o);
        }
        return r;
    }

    /** Manda os quatro lugares de alarme. Quem nunca usou esta funcao nao tem os alarmes do relogio alterados. */
    static synchronized void enviarAlarmes(Context c) {
        SharedPreferences p = Apps.prefs(c);
        List<int[]> lista = new ArrayList<>();
        AlarmManager am = c.getSystemService(AlarmManager.class);
        am.cancel(tarefa(c, ALARMES));
        if (Apps.opcao(c, "alarmecelular")) {
            long t = alarmeDoCelular(c), falta = t - System.currentTimeMillis();
            if (falta > 0 && falta < DIA - 60000) {
                Calendar q = Calendar.getInstance();
                q.setTimeInMillis(t);
                lista.add(new int[] {q.get(Calendar.HOUR_OF_DAY) * 60 + q.get(Calendar.MINUTE), 0});
            } else if (falta > 0) {
                am.set(AlarmManager.RTC, t - DIA + 60 * 60 * 1000, tarefa(c, ALARMES)); // longe demais: grava na vespera
            }
        }
        JSONArray l = validos(ler(c, "alarmes"));
        for (int i = 0; i < l.length(); i++) lista.add(new int[] {l.optJSONObject(i).optInt("minuto"), l.optJSONObject(i).optBoolean("todoDia") ? 1 : 0});
        if (lista.isEmpty() && !p.getBoolean("alarmes_usados", false)) return;
        p.edit().putBoolean("alarmes_usados", true).apply();
        RelogioService s = RelogioService.atual;
        if (s != null) s.enviar(Quadros.montar(0x5A, Quadros.GRAVAR, Contas.alarmes(lista)));
    }
}
