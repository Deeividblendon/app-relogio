package br.com.blendon.relogio;

import android.content.ComponentName;
import android.content.Context;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.os.Handler;
import android.os.Looper;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Faz os botoes de musica do relogio comandarem Spotify, YT Music e YouTube.
 * Usa o controle de midia do proprio Android: sem login, sem internet, e so acorda quando algo muda.
 * O nome da musica nao vai para o relogio: 15 formatos foram testados e ele ignora todos.
 */
final class Musica {
    private static final List<String> TOCADORES = Arrays.asList(
            "com.spotify.music", "com.google.android.apps.youtube.music", "com.google.android.youtube");
    private static final long ESPERA_PAUSADA = 10 * 60 * 1000;

    static volatile Musica atual;
    private static boolean ativa;

    private final Context c;
    private final MediaSessionManager sessoes;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final List<MediaController> tocadores = new ArrayList<>();
    /** O ultimo que tocou. E ele que os botoes comandam quando tudo esta pausado. */
    private String ultimo = "";
    volatile String agora = "";

    Musica(Context c) {
        this.c = c;
        sessoes = c.getSystemService(MediaSessionManager.class);
        ComponentName acesso = new ComponentName(c, NotificacaoService.class);
        sessoes.addOnActiveSessionsChangedListener(mudouSessao, acesso, main);
        trocar(sessoes.getActiveSessions(acesso));
        atual = this;
    }

    void encerrar() {
        atual = null;
        sessoes.removeOnActiveSessionsChangedListener(mudouSessao);
        main.removeCallbacks(dormir);
        soltar();
        ativar(false);
    }

    private final MediaSessionManager.OnActiveSessionsChangedListener mudouSessao = this::trocar;

    private void trocar(List<MediaController> lista) {
        soltar();
        if (lista != null) for (MediaController m : lista) {
            if (!TOCADORES.contains(m.getPackageName())) continue;
            m.registerCallback(retorno, main);
            tocadores.add(m);
        }
        atualizar();
    }

    private void soltar() {
        for (MediaController m : tocadores) m.unregisterCallback(retorno);
        tocadores.clear();
    }

    private final MediaController.Callback retorno = new MediaController.Callback() {
        @Override
        public void onMetadataChanged(MediaMetadata m) {
            atualizar();
        }

        @Override
        public void onPlaybackStateChanged(PlaybackState s) {
            atualizar();
        }
    };

    private static boolean tocando(MediaController m) {
        PlaybackState s = m.getPlaybackState();
        return s != null && (s.getState() == PlaybackState.STATE_PLAYING || s.getState() == PlaybackState.STATE_BUFFERING);
    }

    private MediaController escolhido() {
        for (MediaController m : tocadores) if (tocando(m)) return m;
        for (MediaController m : tocadores) if (m.getPackageName().equals(ultimo)) return m;
        return tocadores.isEmpty() ? null : tocadores.get(0);
    }

    void atualizar() {
        MediaController m = escolhido();
        MediaMetadata d = m == null ? null : m.getMetadata();
        String titulo = d == null ? null : d.getString(MediaMetadata.METADATA_KEY_TITLE);
        String artista = d == null ? null : d.getString(MediaMetadata.METADATA_KEY_ARTIST);
        agora = titulo == null ? "" : artista == null || artista.isEmpty() ? titulo : titulo + " - " + artista;
        main.removeCallbacks(dormir);
        if (!Apps.opcao(c, "musica")) {
            ativar(false);
        } else if (m != null && tocando(m)) {
            ultimo = m.getPackageName();
            ativar(true);
        } else if (ativa) {
            // Pausada: os botoes seguem valendo por 10 minutos e depois o relogio volta a dormir.
            main.postDelayed(dormir, ESPERA_PAUSADA);
        }
    }

    private final Runnable dormir = () -> ativar(false);

    private static void ativar(boolean sim) {
        if (ativa == sim) return;
        ativa = sim;
        RelogioService.revisar();
    }

    /** O relogio so precisa avisar o celular enquanto houver musica ativa. */
    static boolean precisaAvisos() {
        return ativa;
    }

    /** Botoes da tela de musica, conferidos no relogio: 1 tocar e pausar, 3 anterior, 4 proxima. */
    static void receber(Context c, byte[] b) {
        Musica m = atual;
        if (m == null || b.length != 6 || (b[0] & 0xFF) != 0xBC || b[1] != 0x65 || b[2] != 3 || b[3] != 1) return;
        MediaController alvo = m.escolhido();
        if (alvo == null || !Apps.opcao(c, "musica")) return;
        MediaController.TransportControls t = alvo.getTransportControls();
        if (b[4] == 1) {
            if (tocando(alvo)) t.pause(); else t.play();
        } else if (b[4] == 3) {
            t.skipToPrevious();
        } else if (b[4] == 4) {
            t.skipToNext();
        }
    }
}
