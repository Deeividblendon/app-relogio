package br.com.blendon.relogio;

import android.content.ComponentName;
import android.content.Context;
import android.content.SharedPreferences;
import android.media.AudioManager;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.os.Handler;
import android.os.Looper;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Mostra no relogio o que toca no Spotify e obedece aos botoes de musica dele.
 * Usa o controle de midia do proprio Android: sem login, sem internet, e so acorda quando algo muda.
 */
final class Musica {
    private static final String SPOTIFY = "com.spotify.music";
    private static final long ESPERA_PAUSADA = 10 * 60 * 1000;
    /** Leituras comuns do relogio, que nunca sao botao. */
    private static final Set<Integer> LEITURAS = new HashSet<>(Arrays.asList(
            0x3E, 0x41, 0x43, 0x48, 0x49, 0x4A, 0x4B, 0x4F, 0x51, 0x56, 0x57, 0x5C, 0x5D, 0x5E, 0x5F, 0x60, 0x62, 0x67, 0x69, 0x6B, 0x7E));

    static volatile Musica atual;
    /** Acao que esta sendo ensinada, ou null. */
    static volatile String ensinando;
    private static boolean ativa;

    private final Context c;
    private final MediaSessionManager sessoes;
    private final ComponentName acesso;
    private final Handler main = new Handler(Looper.getMainLooper());
    private MediaController spotify;
    private String enviado = "";
    String agora = "";

    Musica(Context c) {
        this.c = c;
        sessoes = c.getSystemService(MediaSessionManager.class);
        acesso = new ComponentName(c, NotificacaoService.class);
        sessoes.addOnActiveSessionsChangedListener(mudouSessao, acesso, main);
        escolher(sessoes.getActiveSessions(acesso));
        atual = this;
    }

    void encerrar() {
        atual = null;
        sessoes.removeOnActiveSessionsChangedListener(mudouSessao);
        soltar();
    }

    private final MediaSessionManager.OnActiveSessionsChangedListener mudouSessao = this::escolher;

    private void escolher(List<MediaController> lista) {
        MediaController novo = null;
        if (lista != null) for (MediaController m : lista) if (SPOTIFY.equals(m.getPackageName())) novo = m;
        if (novo != null && spotify != null && novo.getSessionToken().equals(spotify.getSessionToken())) return;
        soltar();
        spotify = novo;
        if (spotify != null) spotify.registerCallback(retorno, main);
        atualizar();
    }

    private void soltar() {
        if (spotify != null) spotify.unregisterCallback(retorno);
        spotify = null;
        agora = "";
        ativar(false);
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

        @Override
        public void onSessionDestroyed() {
            soltar();
        }
    };

    private boolean tocando() {
        PlaybackState s = spotify == null ? null : spotify.getPlaybackState();
        return s != null && s.getState() == PlaybackState.STATE_PLAYING;
    }

    void atualizar() {
        main.removeCallbacks(dormir);
        MediaMetadata m = spotify == null ? null : spotify.getMetadata();
        String titulo = m == null ? null : m.getString(MediaMetadata.METADATA_KEY_TITLE);
        String artista = m == null ? null : m.getString(MediaMetadata.METADATA_KEY_ARTIST);
        agora = titulo == null ? "" : titulo + " - " + (artista == null ? "" : artista);
        if (!Apps.opcao(c, "musica")) {
            ativar(false);
            return;
        }
        if (!tocando()) {
            // Pausada: os botoes seguem valendo por 10 minutos e depois o relogio volta a dormir.
            if (ativa) main.postDelayed(dormir, ESPERA_PAUSADA);
            return;
        }
        ativar(true);
        RelogioService s = RelogioService.atual;
        if (titulo == null || agora.equals(enviado) || s == null || !s.conectado()) return;
        enviado = agora;
        mandar(c, s, titulo, artista == null ? "" : artista);
    }

    void reenviar() {
        enviado = "";
        atualizar();
    }

    private final Runnable dormir = () -> ativar(false);

    private static void ativar(boolean sim) {
        if (ativa == sim) return;
        ativa = sim;
        RelogioService.revisar();
    }

    /** O relogio so precisa avisar o celular se houver musica ativa e algum botao ensinado. */
    static boolean precisaAvisos(Context c) {
        return ativa && !botoes(c).isEmpty();
    }

    static void mandar(Context c, RelogioService s, String titulo, String artista) {
        s.enviar(quadro(c, 3, artista));
        s.enviar(quadro(c, 4, titulo));
    }

    /** Dados: 3 artista ou 4 titulo, depois o texto. No formato 2, o tamanho do texto vem antes dele. */
    private static byte[] quadro(Context c, int campo, String texto) {
        byte[] t = Quadros.cortar(texto, 60);
        int inicio = Apps.opcao(c, "musicatamanho") ? 2 : 1;
        byte[] d = new byte[inicio + t.length];
        d[0] = (byte) campo;
        if (inicio == 2) d[1] = (byte) t.length;
        System.arraycopy(t, 0, d, inicio, t.length);
        return Quadros.montar(0x65, Quadros.GRAVAR, d);
    }

    // ---- botoes ----

    static Set<String> botoes(Context c) {
        Set<String> r = new HashSet<>();
        for (String k : Apps.prefs(c).getAll().keySet()) if (k.startsWith("sinal_")) r.add(k);
        return r;
    }

    static void esquecerBotoes(Context c) {
        SharedPreferences.Editor e = Apps.prefs(c).edit();
        for (String k : botoes(c)) e.remove(k);
        e.apply();
        RelogioService.revisar();
    }

    /** Recebe tudo que o relogio manda. Devolve a acao aprendida agora, ou null. */
    static String receber(Context c, byte[] b) {
        if (b.length < 5 || (b[0] & 0xFF) != 0xBC || LEITURAS.contains(b[1] & 0xFF)) return null;
        String chave = "sinal_" + Quadros.hex(b);
        String nova = ensinando;
        if (nova != null) {
            ensinando = null;
            Apps.prefs(c).edit().putString(chave, nova).apply();
            return nova;
        }
        String acao = Apps.prefs(c).getString(chave, null);
        Musica m = atual;
        if (acao != null && m != null && Apps.opcao(c, "musica")) m.executar(acao);
        return null;
    }

    private void executar(String acao) {
        if (spotify == null) return;
        MediaController.TransportControls t = spotify.getTransportControls();
        switch (acao) {
            case "play":
                if (tocando()) t.pause(); else t.play();
                break;
            case "proxima":
                t.skipToNext();
                break;
            case "anterior":
                t.skipToPrevious();
                break;
            case "mais":
                spotify.adjustVolume(AudioManager.ADJUST_RAISE, 0);
                break;
            case "menos":
                spotify.adjustVolume(AudioManager.ADJUST_LOWER, 0);
                break;
            default:
        }
    }
}
