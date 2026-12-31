package br.com.blendon.relogio;

import android.app.AppOpsManager;
import android.app.usage.UsageEvents;
import android.app.usage.UsageStatsManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Process;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Vibra no relogio quando um app passa do tempo escolhido para o dia. */
final class Limites {
    private Limites() {}

    static boolean temAcesso(Context c) {
        return c.getSystemService(AppOpsManager.class).unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(), c.getPackageName()) == AppOpsManager.MODE_ALLOWED;
    }

    static int limite(Context c, String pacote) {
        return Apps.prefs(c).getInt("limite_" + pacote, 0);
    }

    private static List<String> comLimite(Context c) {
        List<String> l = new ArrayList<>();
        for (Map.Entry<String, ?> e : Apps.prefs(c).getAll().entrySet())
            if (e.getKey().startsWith("limite_") && e.getValue() instanceof Integer && (Integer) e.getValue() > 0) l.add(e.getKey().substring(7));
        return l;
    }

    /** O nome do app no celular, ou o pacote se ele foi desinstalado. */
    private static String nome(Context c, String pacote) {
        PackageManager g = c.getPackageManager();
        try {
            return g.getApplicationInfo(pacote, 0).loadLabel(g).toString();
        } catch (PackageManager.NameNotFoundException e) {
            return pacote;
        }
    }

    static Map<String, Long> usoHoje(Context c) {
        long agora = System.currentTimeMillis();
        long inicio = LocalDate.now().atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli();
        UsageEvents l = c.getSystemService(UsageStatsManager.class).queryEvents(inicio, agora);
        List<Contas.Momento> m = new ArrayList<>();
        UsageEvents.Event e = new UsageEvents.Event();
        while (l != null && l.getNextEvent(e)) {
            int t = e.getEventType();
            int tipo = t == UsageEvents.Event.ACTIVITY_RESUMED ? Contas.ABRIU
                    : t == UsageEvents.Event.ACTIVITY_PAUSED ? Contas.SAIU
                    : t == UsageEvents.Event.SCREEN_NON_INTERACTIVE ? Contas.APAGOU : 0;
            if (tipo != 0) m.add(new Contas.Momento(tipo, e.getPackageName(), e.getTimeStamp()));
        }
        return Contas.uso(m, agora);
    }

    /**
     * Confere os limites e devolve em quantos minutos conferir de novo, ou 0 para parar.
     * O uso nao cresce mais rapido que o relogio: se faltam 20 minutos, nada a fazer antes disso.
     */
    static long conferir(Context c) {
        SharedPreferences p = Apps.prefs(c);
        List<String> apps = comLimite(c);
        if (apps.isEmpty() || !temAcesso(c)) return 0;
        Map<String, Long> uso = usoHoje(c);
        String hoje = LocalDate.now().toString();
        long espera = 60;
        for (String k : apps) {
            int limite = limite(c, k);
            Long ms = uso.get(k);
            long min = ms == null ? 0 : ms / 60000;
            int devidos = Contas.avisos(min, limite);
            String marca = p.getString("avisado_" + k, "");
            int dados = marca.startsWith(hoje + ":") ? Integer.parseInt(marca.substring(hoje.length() + 1)) : 0;
            RelogioService s = RelogioService.atual;
            if (devidos > dados && s != null && s.conectado()) {
                s.enviar(Quadros.notificacao(Quadros.AVISO, "LIMITE", nome(c, k) + ": " + min + " min hoje. Seu limite é " + limite + " min."));
                p.edit().putString("avisado_" + k, hoje + ":" + devidos).apply();
            }
            espera = Math.min(espera, Contas.falta(min, limite));
        }
        return Math.max(1, espera);
    }
}
