package br.com.blendon.relogio;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.io.IOException;
import java.util.Locale;

/** Gravador de audio comandado pelo botao de foto do relogio. So funciona com esta tela aberta. */
@SuppressLint("SetTextI18n")
public class AudioActivity extends Activity implements RelogioService.Ouvinte {
    private final Handler main = new Handler(Looper.getMainLooper());
    private TextView tempo, aviso;
    private View botao;
    private Gravacao gravacao;
    private long inicio;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        getWindow().setStatusBarColor(Color.BLACK);
        getWindow().setNavigationBarColor(Color.BLACK);
        int m = Math.round(16 * getResources().getDisplayMetrics().density);
        LinearLayout t = new LinearLayout(this);
        t.setOrientation(LinearLayout.VERTICAL);
        t.setGravity(Gravity.CENTER);
        t.setBackgroundColor(Color.BLACK);
        t.setPadding(m, m, m, m);
        tempo = texto(56, Color.WHITE);
        tempo.setText("00:00");
        aviso = texto(17, Color.rgb(162, 164, 179));
        aviso.setPadding(0, m, 0, m * 3);
        botao = new View(this);
        botao.setOnClickListener(v -> trocar());
        t.addView(tempo);
        t.addView(aviso);
        t.addView(botao, new LinearLayout.LayoutParams(m * 6, m * 6));
        setContentView(t);
        pintar();
        if (!tem()) requestPermissions(new String[] {Manifest.permission.RECORD_AUDIO}, 1);
    }

    private TextView texto(int tamanho, int cor) {
        TextView v = new TextView(this);
        v.setTextSize(tamanho);
        v.setTextColor(cor);
        v.setGravity(Gravity.CENTER);
        return v;
    }

    private void pintar() {
        GradientDrawable f = new GradientDrawable();
        f.setColor(gravacao == null ? Color.rgb(188, 190, 245) : Color.rgb(255, 144, 128));
        f.setCornerRadius(30 * getResources().getDisplayMetrics().density);
        botao.setBackground(f);
        botao.setContentDescription(gravacao == null ? "Começar a gravar" : "Parar e salvar");
    }

    private boolean tem() {
        return checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
    }

    @Override
    public void onRequestPermissionsResult(int codigo, String[] p, int[] r) {
        super.onRequestPermissionsResult(codigo, p, r);
        if (!tem()) aviso.setText("Sem a permissão de microfone não dá para gravar.");
    }

    @Override
    protected void onStart() {
        super.onStart();
        RelogioService.tela(this);
        RelogioService.iniciar(this);
        RelogioService s = RelogioService.atual;
        estado(s == null ? "Desconectado" : s.texto, s != null && s.conectado());
    }

    @Override
    protected void onStop() {
        if (gravacao != null) trocar(); // saiu da tela: salva o que ja gravou
        CameraActivity.modo(0);
        if (RelogioService.tela() == this) RelogioService.tela(null);
        super.onStop();
    }

    @Override
    public void estado(String texto, boolean conectado) {
        if (conectado) CameraActivity.modo(2);
        if (gravacao == null) aviso.setText(conectado ? "Toque no botão de foto do relógio para gravar" : "Relógio: " + texto);
    }

    @Override
    public void recebido(byte[] b) {
        if (CameraActivity.disparo(b)) trocar();
    }

    private void trocar() {
        if (!tem()) return;
        if (gravacao == null) {
            try {
                gravacao = new Gravacao(this, 0, 0, 0);
                gravacao.comecar();
                inicio = SystemClock.elapsedRealtime();
                aviso.setText("Gravando. Toque de novo para salvar");
                contar.run();
            } catch (IOException | RuntimeException e) {
                if (gravacao != null) gravacao.descartar();
                gravacao = null;
                aviso.setText("Não consegui gravar. Outro app pode estar usando o microfone.");
            }
        } else {
            main.removeCallbacks(contar);
            boolean ok = gravacao.terminar();
            gravacao = null;
            aviso.setText(ok ? "Salvo na pasta Recordings/Pulso" : "Gravação curta demais. Não foi salva.");
        }
        pintar();
    }

    private final Runnable contar = new Runnable() {
        @Override
        public void run() {
            long s = (SystemClock.elapsedRealtime() - inicio) / 1000;
            tempo.setText(String.format(Locale.ROOT, "%02d:%02d", s / 60, s % 60));
            main.postDelayed(this, 1000);
        }
    };
}
