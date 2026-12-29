package br.com.blendon.relogio;

import android.app.Activity;
import android.appwidget.AppWidgetManager;
import android.content.Intent;
import android.graphics.Color;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** Pergunta o que o botao da tela inicial deve fazer. */
public class BotaoActivity extends Activity {
    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        setResult(RESULT_CANCELED);
        int id = getIntent().getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID);
        if (id == AppWidgetManager.INVALID_APPWIDGET_ID) {
            finish();
            return;
        }
        getWindow().setStatusBarColor(Color.BLACK);
        getWindow().setNavigationBarColor(Color.BLACK);
        int m = Math.round(16 * getResources().getDisplayMetrics().density);
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(m, m * 2, m, m);
        TextView t = new TextView(this);
        t.setText("O que este botão faz?");
        t.setTextColor(Color.WHITE);
        t.setTextSize(24);
        t.setPadding(0, 0, 0, m);
        l.addView(t);
        for (Acoes a : Acoes.values()) {
            Button o = new Button(this);
            o.setText(a.nome);
            o.setAllCaps(false);
            o.setTextSize(17);
            o.setTextColor(Color.rgb(188, 190, 245));
            o.setBackgroundColor(Color.TRANSPARENT);
            o.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
            o.setOnClickListener(v -> {
                Apps.prefs(this).edit().putString("botao_" + id, a.name()).commit();
                WidgetProvider.desenhar(this);
                setResult(RESULT_OK, new Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id));
                finish();
            });
            l.addView(o, new LinearLayout.LayoutParams(-1, m * 4));
        }
        ScrollView s = new ScrollView(this);
        s.setBackgroundColor(Color.BLACK);
        s.addView(l);
        setContentView(s);
    }
}
