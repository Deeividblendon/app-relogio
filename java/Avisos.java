package br.com.blendon.relogio;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.media.RingtoneManager;
import android.os.Handler;
import android.os.Looper;
import android.provider.ContactsContract;
import java.io.IOException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;
import org.json.JSONObject;

/** Avisos que o proprio app cria: bom dia, resumo da noite, foco, bateria e achar o celular. */
final class Avisos {
    static final String BOM_DIA = "bomdia", RESUMO = "resumo", FOCO = "foco", LER = "ler", TIMER = "timer";

    private Avisos() {}

    static boolean noRelogio(String titulo, String texto) {
        RelogioService s = RelogioService.atual;
        if (s == null || !s.conectado()) return false;
        s.enviar(Quadros.notificacao(Quadros.AVISO, titulo, texto));
        return true;
    }

    /** Sem o relogio por perto, o aviso toca no celular. */
    static void mandar(Context c, String titulo, String texto) {
        if (noRelogio(titulo, texto)) return;
        NotificationManager n = c.getSystemService(NotificationManager.class);
        n.createNotificationChannel(new NotificationChannel("avisos", "Avisos com o relógio longe", NotificationManager.IMPORTANCE_DEFAULT));
        n.notify(titulo, 0, new Notification.Builder(c, "avisos").setSmallIcon(R.drawable.icone_aviso).setContentTitle(titulo).setContentText(texto)
                .setStyle(new Notification.BigTextStyle().bigText(texto)).setAutoCancel(true)
                .setContentIntent(PendingIntent.getActivity(c, 0, new Intent(c, MainActivity.class), PendingIntent.FLAG_IMMUTABLE)).build());
    }

    /**
     * Para o que nao pode passar batido. A notificacao comum nem sempre vibra, entao usa antes o comando
     * de achar o relogio por 3 segundos. O texto vai depois, para nao ficar coberto. Chamar fora da linha principal.
     */
    static void chamar(Context c, String titulo, String texto) {
        RelogioService s = RelogioService.atual;
        if (s != null && s.conectado()) {
            s.enviar(Quadros.montar(0x00, Quadros.GRAVAR, new byte[] {1, 1}));
            try {
                Thread.sleep(3000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } finally {
                s.enviar(Quadros.montar(0x00, Quadros.GRAVAR, new byte[] {0, 0}));
            }
        }
        mandar(c, titulo, texto);
    }

    /** Marca o que tem hora certa todo dia. */
    static void marcar(Context c) {
        SharedPreferences p = Apps.prefs(c);
        for (String a : new String[] {BOM_DIA, RESUMO}) {
            if (Apps.opcao(c, a)) Agenda.acordar(c, a, Agenda.proxima(Math.max(0, Filtros.minutos(p.getString(a + "_hora", a.equals(BOM_DIA) ? "07:00" : "21:00")))));
            else Agenda.cancelar(c, a);
        }
        long fim = p.getLong("foco_fim", 0);
        if (fim > 0) Agenda.acordar(c, FOCO, Math.max(fim, System.currentTimeMillis() + 1000));
        long timer = p.getLong("timer_fim", 0);
        if (timer > 0) Agenda.acordar(c, TIMER, Math.max(timer, System.currentTimeMillis() + 1000));
        Agenda.deTempos(c, LER, WidgetProvider.existe(c) || Clima.ligado(c));
    }

    // ---- bom dia e resumo da noite ----

    /** Chamar fora da linha principal. */
    static void bomDia(Context c) {
        Clima.atualizar(c);
        List<String> partes = new ArrayList<>();
        JSONObject o = Clima.ultimo(c);
        if (o != null && LocalDate.now().toString().equals(o.optString("dia")))
            partes.add("De " + o.optInt("min") + " a " + o.optInt("max") + " graus, " + o.optInt("chuva") + "% de chance de chuva.");
        String nomes = String.join(", ", aniversarios(c));
        if (!nomes.isEmpty()) partes.add("Aniversário: " + nomes + ".");
        if (!partes.isEmpty()) mandar(c, "BOM DIA", String.join(" ", partes));
    }

    static TreeSet<String> aniversarios(Context c) {
        TreeSet<String> r = new TreeSet<>();
        if (c.checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) return r;
        LocalDate hoje = LocalDate.now();
        try (Cursor q = c.getContentResolver().query(ContactsContract.Data.CONTENT_URI,
                new String[] {ContactsContract.Data.DISPLAY_NAME, ContactsContract.CommonDataKinds.Event.START_DATE},
                ContactsContract.Data.MIMETYPE + "=? AND " + ContactsContract.CommonDataKinds.Event.TYPE + "=" + ContactsContract.CommonDataKinds.Event.TYPE_BIRTHDAY,
                new String[] {ContactsContract.CommonDataKinds.Event.CONTENT_ITEM_TYPE}, null)) {
            while (q != null && q.moveToNext()) if (q.getString(0) != null && Contas.aniversario(q.getString(1), hoje.getMonthValue(), hoje.getDayOfMonth())) r.add(q.getString(0));
        }
        return r;
    }

    static void resumo(Context c) {
        List<String> partes = new ArrayList<>();
        long passos = Dados.ler(c, "passos"), bpm = Dados.ler(c, "bpm"), sono = Dados.ler(c, "sono");
        int meta = Dados.meta(c);
        if (passos >= 0) partes.add(passos + " passos" + (passos >= meta ? ", meta batida." : " de " + meta + "."));
        if (bpm > 0) partes.add("Batimentos de " + bpm / 1000 + " a " + bpm % 1000 + ".");
        if (sono > 0) partes.add("Dormiu " + sono / 60 + "h" + (sono % 60 < 10 ? "0" : "") + sono % 60 + ".");
        long[] e = Entradas.hoje(c);
        if (e[0] > 0) partes.add(Apps.opcao(c, "semvalor") ? e[0] + (e[0] == 1 ? " entrada." : " entradas.") : "Entrou " + Entradas.reais(e[1]) + ".");
        if (!partes.isEmpty()) mandar(c, "SEU DIA", String.join(" ", partes));
    }

    // ---- foco ----

    static void focar(Context c, int foco, int pausa, int ciclos) {
        Apps.prefs(c).edit().putInt("foco_min", foco).putInt("foco_pausa", pausa).putInt("foco_ciclos", ciclos).putInt("foco_ciclo", 1)
                .putBoolean("foco_trabalho", true).putLong("foco_fim", System.currentTimeMillis() + foco * 60000L).commit();
        noRelogio("FOCO", foco + " minutos. Bom trabalho!");
        marcar(c);
    }

    static void pararFoco(Context c) {
        Apps.prefs(c).edit().remove("foco_fim").commit();
        Agenda.cancelar(c, FOCO);
    }

    static boolean emFoco(Context c) {
        SharedPreferences p = Apps.prefs(c);
        return p.getBoolean("foco_trabalho", false) && p.getLong("foco_fim", 0) > System.currentTimeMillis();
    }

    static void trocarFoco(Context c) {
        SharedPreferences p = Apps.prefs(c);
        long fim = p.getLong("foco_fim", 0);
        if (fim == 0 || fim > System.currentTimeMillis() + 2000) return;
        int ciclo = p.getInt("foco_ciclo", 1), ciclos = p.getInt("foco_ciclos", 1), pausa = p.getInt("foco_pausa", 5), foco = p.getInt("foco_min", 25);
        if (p.getBoolean("foco_trabalho", true)) {
            if (ciclo >= ciclos) {
                pararFoco(c);
                mandar(c, "FOCO", "Terminou! " + ciclos + (ciclos == 1 ? " bloco feito." : " blocos feitos."));
                return;
            }
            p.edit().putBoolean("foco_trabalho", false).putLong("foco_fim", System.currentTimeMillis() + pausa * 60000L).commit();
            mandar(c, "PAUSA", pausa + " minutos. Bloco " + ciclo + " de " + ciclos + " feito.");
        } else {
            p.edit().putBoolean("foco_trabalho", true).putInt("foco_ciclo", ciclo + 1).putLong("foco_fim", System.currentTimeMillis() + foco * 60000L).commit();
            mandar(c, "FOCO", "Bloco " + (ciclo + 1) + " de " + ciclos + ". " + foco + " minutos.");
        }
        marcar(c);
    }

    // ---- timer ----

    static void contar(Context c, int minutos) {
        Apps.prefs(c).edit().putInt("timer_min", minutos).putLong("timer_fim", System.currentTimeMillis() + minutos * 60000L).commit();
        marcar(c);
    }

    static void pararTimer(Context c) {
        Apps.prefs(c).edit().remove("timer_fim").commit();
        Agenda.cancelar(c, TIMER);
    }

    static void acabouTimer(Context c) {
        SharedPreferences p = Apps.prefs(c);
        long fim = p.getLong("timer_fim", 0);
        if (fim == 0 || fim > System.currentTimeMillis() + 2000) return;
        int m = p.getInt("timer_min", 0);
        pararTimer(c);
        chamar(c, "TIMER", "Acabou: " + m + (m == 1 ? " minuto." : " minutos."));
    }

    // ---- botoes dos widgets ----

    static void acharRelogio() {
        RelogioService s = RelogioService.atual;
        if (s == null || !s.conectado()) return;
        s.enviar(Quadros.montar(0x00, Quadros.GRAVAR, new byte[] {1, 1}));
        main.postDelayed(() -> s.enviar(Quadros.montar(0x00, Quadros.GRAVAR, new byte[] {0, 0})), 10000);
    }

    /** O mesmo botao comeca e para. O relogio vibra para confirmar. */
    static void botaoTimer(Context c) {
        if (Apps.prefs(c).getLong("timer_fim", 0) > System.currentTimeMillis()) {
            pararTimer(c);
            noRelogio("TIMER", "Cancelado.");
        } else {
            contar(c, 5);
            noRelogio("TIMER", "5 minutos, contando.");
        }
    }

    static void botaoFoco(Context c) {
        SharedPreferences p = Apps.prefs(c);
        if (p.getLong("foco_fim", 0) > System.currentTimeMillis()) {
            pararFoco(c);
            noRelogio("FOCO", "Encerrado.");
        } else {
            focar(c, p.getInt("foco_min", 25), p.getInt("foco_pausa", 5), p.getInt("foco_ciclos", 4));
        }
    }

    // ---- achar o celular ----

    private static MediaPlayer toque;
    private static final Handler main = new Handler(Looper.getMainLooper());
    private static final Runnable calar = Avisos::calarCelular;

    /** Toca alto por 30 segundos, mesmo no silencioso, porque usa o volume do alarme. */
    static void tocarCelular(Context c) {
        if (toque != null) {
            calarCelular();
            return;
        }
        try {
            MediaPlayer m = new MediaPlayer();
            m.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build());
            m.setDataSource(c, RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE));
            m.setLooping(true);
            m.prepare();
            m.start();
            toque = m;
            main.postDelayed(calar, 30000);
        } catch (IOException | RuntimeException e) {
            toque = null; // celular sem toque padrao
        }
    }

    static void calarCelular() {
        main.removeCallbacks(calar);
        if (toque != null) toque.release();
        toque = null;
    }
}
