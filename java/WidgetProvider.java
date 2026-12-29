package br.com.blendon.relogio;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PathMeasure;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.widget.RemoteViews;
import java.util.Calendar;
import java.util.Locale;
import org.json.JSONArray;
import org.json.JSONObject;

/** Desenha todos os widgets. Esta classe tambem e o widget de resumo: passos, bateria e entradas do dia. */
public class WidgetProvider extends AppWidgetProvider {
    private static final Locale BR = new Locale("pt", "BR");

    private static int[] ids(Context c, Class<?> k) {
        return AppWidgetManager.getInstance(c).getAppWidgetIds(new ComponentName(c, k));
    }

    /** Ha algum widget com dados que envelhecem? O botao nao conta. */
    static boolean existe(Context c) {
        return ids(c, WidgetProvider.class).length + ids(c, PassosWidget.class).length + ids(c, PainelWidget.class).length > 0;
    }

    static void desenhar(Context c) {
        AppWidgetManager g = AppWidgetManager.getInstance(c);
        int[] resumo = ids(c, WidgetProvider.class), passos = ids(c, PassosWidget.class), painel = ids(c, PainelWidget.class);
        if (resumo.length > 0) g.updateAppWidget(resumo, resumo(c));
        if (passos.length > 0) {
            RemoteViews v = new RemoteViews(c.getPackageName(), R.layout.widget_passos);
            v.setImageViewBitmap(R.id.w_anel, anel(passosDeHoje(c), Dados.meta(c)));
            v.setContentDescription(R.id.w_anel, milhar(passosDeHoje(c)) + " passos de " + milhar(Dados.meta(c)));
            v.setOnClickPendingIntent(R.id.w_anel, abrir(c));
            g.updateAppWidget(passos, v);
        }
        if (painel.length > 0) g.updateAppWidget(painel, painel(c));
        for (int id : ids(c, BotaoWidget.class)) {
            Acoes a = Acoes.de(Apps.prefs(c).getString("botao_" + id, ""));
            RemoteViews v = new RemoteViews(c.getPackageName(), R.layout.widget_botao);
            v.setImageViewResource(R.id.w_icone, a.icone);
            v.setTextViewText(R.id.w_nome, a.nome);
            v.setOnClickPendingIntent(R.id.w_tudo, a.toque(c));
            g.updateAppWidget(id, v);
        }
    }

    private static PendingIntent abrir(Context c) {
        return PendingIntent.getActivity(c, 0, new Intent(c, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
    }

    private static long passosDeHoje(Context c) {
        return Math.max(0, Dados.ler(c, "passos"));
    }

    private static String milhar(long n) {
        return String.format(BR, "%,d", n);
    }

    /** "Relogio 73%" e o que entrou hoje, respeitando a opcao de esconder o valor. */
    private static String resto(Context c, String separador) {
        long bateria = Dados.ler(c, "bateria");
        long[] e = Entradas.hoje(c);
        String dinheiro = e[0] == 0 ? "" : Apps.opcao(c, "semvalor") ? e[0] + (e[0] == 1 ? " entrada" : " entradas") : Entradas.reais(e[1]);
        String relogio = bateria < 0 ? "" : "Relógio " + bateria + "%";
        return relogio + (relogio.isEmpty() || dinheiro.isEmpty() ? "" : separador) + dinheiro;
    }

    private static void passos(Context c, RemoteViews v) {
        long passos = passosDeHoje(c);
        int meta = Dados.meta(c);
        v.setTextViewText(R.id.w_passos, milhar(passos));
        v.setTextViewText(R.id.w_meta, passos >= meta ? "meta batida" : "de " + milhar(meta) + " passos");
        v.setProgressBar(R.id.w_barra, meta, (int) Math.min(meta, passos), false);
        v.setTextViewText(R.id.w_resto, resto(c, "\n"));
        v.setOnClickPendingIntent(R.id.w_tudo, abrir(c));
    }

    private static RemoteViews resumo(Context c) {
        RemoteViews v = new RemoteViews(c.getPackageName(), R.layout.widget);
        passos(c, v);
        return v;
    }

    private static RemoteViews painel(Context c) {
        RemoteViews v = new RemoteViews(c.getPackageName(), R.layout.widget_painel);
        passos(c, v);
        JSONObject t = Clima.ultimo(c);
        String clima = !Clima.ligado(c) || t == null ? "" : t.optInt("graus") + " graus, " + t.optInt("chuva") + "% de chuva";
        String lembrete = proximoLembrete(c);
        v.setTextViewText(R.id.w_linha, clima.isEmpty() && lembrete.isEmpty() ? "Nenhum lembrete marcado"
                : clima + (clima.isEmpty() || lembrete.isEmpty() ? "" : "\n") + lembrete);
        int[] lugar = {R.id.w_b1, R.id.w_b2, R.id.w_b3, R.id.w_b4};
        Acoes[] acao = {Acoes.CAMERA, Acoes.LEMBRETE, Acoes.TIMER, Acoes.ACHAR};
        for (int i = 0; i < 4; i++) {
            v.setImageViewResource(lugar[i], acao[i].icone);
            v.setContentDescription(lugar[i], acao[i].nome);
            v.setOnClickPendingIntent(lugar[i], acao[i].toque(c));
        }
        return v;
    }

    private static String proximoLembrete(Context c) {
        JSONArray l = Agenda.ler(c, "lembretes");
        JSONObject r = null;
        for (int i = 0; i < l.length(); i++) if (r == null || l.optJSONObject(i).optLong("quando") < r.optLong("quando")) r = l.optJSONObject(i);
        if (r == null) return "";
        Calendar q = Calendar.getInstance(), hoje = Calendar.getInstance();
        q.setTimeInMillis(r.optLong("quando"));
        String dia = q.get(Calendar.DAY_OF_YEAR) == hoje.get(Calendar.DAY_OF_YEAR) ? "" : String.format(BR, "%ta ", q);
        return dia + String.format(BR, "%tH:%tM ", q, q) + r.optString("texto");
    }

    /** O mesmo contorno da aba Hoje. */
    private static Bitmap anel(long passos, int meta) {
        Bitmap b = Bitmap.createBitmap(320, 344, Bitmap.Config.ARGB_8888);
        Canvas k = new Canvas(b);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(Color.BLACK);
        k.drawRoundRect(new RectF(0, 0, 320, 344), 100, 100, p);
        Path t = new Path(); // comeca no alto, no meio, e segue o relogio
        float a = 16, d = 304, e = 328, r = 84;
        t.moveTo(160, a);
        t.lineTo(d - r, a);
        t.quadTo(d, a, d, a + r);
        t.lineTo(d, e - r);
        t.quadTo(d, e, d - r, e);
        t.lineTo(a + r, e);
        t.quadTo(a, e, a, e - r);
        t.lineTo(a, a + r);
        t.quadTo(a, a, a + r, a);
        t.close();
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(16);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setColor(Color.rgb(38, 39, 47));
        k.drawPath(t, p);
        if (passos > 0) {
            PathMeasure m = new PathMeasure(t, false);
            Path feito = new Path();
            m.getSegment(0, m.getLength() * Math.min(1f, passos / (float) meta), feito, true);
            p.setColor(Color.rgb(188, 190, 245));
            k.drawPath(feito, p);
        }
        p.setStyle(Paint.Style.FILL);
        p.setTextAlign(Paint.Align.CENTER);
        p.setTypeface(Typeface.DEFAULT_BOLD);
        p.setTextSize(passos >= 10000 ? 66 : 76);
        p.setColor(Color.rgb(242, 242, 248));
        k.drawText(milhar(passos), 160, 188, p);
        p.setTypeface(Typeface.DEFAULT);
        p.setTextSize(27);
        p.setColor(Color.rgb(162, 164, 179));
        k.drawText(passos >= meta ? "meta batida" : "de " + milhar(meta), 160, 228, p);
        return b;
    }

    @Override
    public void onUpdate(Context c, AppWidgetManager g, int[] ids) {
        desenhar(c);
        Avisos.marcar(c);
        RelogioService s = RelogioService.atual;
        if (s != null) s.lerAgora();
    }

    @Override
    public void onDeleted(Context c, int[] ids) {
        SharedPreferences.Editor e = Apps.prefs(c).edit();
        for (int id : ids) e.remove("botao_" + id);
        e.apply();
    }

    @Override
    public void onDisabled(Context c) {
        Avisos.marcar(c);
    }
}
