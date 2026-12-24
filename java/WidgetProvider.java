package br.com.blendon.relogio;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.widget.RemoteViews;
import java.util.Locale;

/** Passos, bateria do relogio e entradas do dia na tela inicial. */
public class WidgetProvider extends AppWidgetProvider {
    static boolean existe(Context c) {
        return AppWidgetManager.getInstance(c).getAppWidgetIds(new ComponentName(c, WidgetProvider.class)).length > 0;
    }

    static void desenhar(Context c) {
        AppWidgetManager g = AppWidgetManager.getInstance(c);
        int[] ids = g.getAppWidgetIds(new ComponentName(c, WidgetProvider.class));
        if (ids.length == 0) return;
        RemoteViews v = new RemoteViews(c.getPackageName(), R.layout.widget);
        long passos = Math.max(0, Dados.ler(c, "passos")), bateria = Dados.ler(c, "bateria");
        int meta = Dados.meta(c);
        v.setTextViewText(R.id.w_passos, String.format(new Locale("pt", "BR"), "%,d", passos));
        v.setTextViewText(R.id.w_meta, passos >= meta ? "meta batida" : String.format(new Locale("pt", "BR"), "de %,d passos", meta));
        v.setProgressBar(R.id.w_barra, meta, (int) Math.min(meta, passos), false);
        long[] e = Entradas.hoje(c);
        String dinheiro = e[0] == 0 ? "" : Apps.opcao(c, "semvalor") ? e[0] + (e[0] == 1 ? " entrada" : " entradas") : Entradas.reais(e[1]);
        v.setTextViewText(R.id.w_resto, (bateria < 0 ? "" : "Relógio " + bateria + "%") + (dinheiro.isEmpty() ? "" : "\n" + dinheiro));
        v.setOnClickPendingIntent(R.id.w_tudo, PendingIntent.getActivity(c, 0, new Intent(c, MainActivity.class), PendingIntent.FLAG_IMMUTABLE));
        g.updateAppWidget(ids, v);
    }

    @Override
    public void onUpdate(Context c, AppWidgetManager g, int[] ids) {
        desenhar(c);
        Avisos.marcar(c);
        RelogioService s = RelogioService.atual;
        if (s != null) s.lerAgora();
    }

    @Override
    public void onDisabled(Context c) {
        Avisos.marcar(c);
    }
}
