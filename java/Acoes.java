package br.com.blendon.relogio;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;

/** O que os botoes dos widgets fazem. */
enum Acoes {
    CAMERA("Câmera", R.drawable.w_camera),
    AUDIO("Gravar áudio", R.drawable.w_audio),
    ACHAR("Achar o relógio", R.drawable.w_achar),
    TIMER("Timer de 5 min", R.drawable.w_timer),
    FOCO("Foco", R.drawable.w_foco),
    LEMBRETE("Novo lembrete", R.drawable.w_lembrete);

    final String nome;
    final int icone;

    Acoes(String nome, int icone) {
        this.nome = nome;
        this.icone = icone;
    }

    /** Acao guardada para um botao, ou a camera. */
    static Acoes de(String nome) {
        for (Acoes a : values()) if (a.name().equals(nome)) return a;
        return CAMERA;
    }

    PendingIntent toque(Context c) {
        Class<?> tela = this == CAMERA ? CameraActivity.class : this == AUDIO ? AudioActivity.class : this == LEMBRETE ? MainActivity.class : null;
        if (tela == null) return Agenda.tarefa(c, name());
        Intent i = new Intent(c, tela).setAction(name()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        return PendingIntent.getActivity(c, 1 + ordinal(), i, PendingIntent.FLAG_IMMUTABLE);
    }
}
