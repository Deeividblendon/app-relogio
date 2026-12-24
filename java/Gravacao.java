package br.com.blendon.relogio;

import android.content.ContentValues;
import android.content.Context;
import android.media.MediaRecorder;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.MediaStore;
import android.view.Surface;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Um video ou audio sendo gravado direto na Galeria ou na pasta de gravacoes. */
final class Gravacao {
    private final Context c;
    private final Uri uri;
    private final ParcelFileDescriptor arquivo;
    private final MediaRecorder r;

    /** Com largura 0, grava so o som. */
    Gravacao(Context c, int largura, int altura, int giro) throws IOException {
        this.c = c;
        boolean video = largura > 0;
        ContentValues v = new ContentValues();
        String nome = "pulso_" + new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.ROOT).format(new Date());
        v.put(MediaStore.MediaColumns.DISPLAY_NAME, nome + (video ? ".mp4" : ".m4a"));
        v.put(MediaStore.MediaColumns.MIME_TYPE, video ? "video/mp4" : "audio/mp4");
        v.put(MediaStore.MediaColumns.RELATIVE_PATH, video ? "DCIM/Pulso" : "Recordings/Pulso");
        v.put(MediaStore.MediaColumns.IS_PENDING, 1);
        uri = c.getContentResolver().insert(video ? MediaStore.Video.Media.EXTERNAL_CONTENT_URI : MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, v);
        if (uri == null) throw new IOException("sem lugar para gravar");
        arquivo = c.getContentResolver().openFileDescriptor(uri, "rw");
        r = new MediaRecorder(c);
        try {
            r.setAudioSource(video ? MediaRecorder.AudioSource.CAMCORDER : MediaRecorder.AudioSource.MIC);
            if (video) r.setVideoSource(MediaRecorder.VideoSource.SURFACE);
            r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
            if (video) {
                r.setVideoEncoder(MediaRecorder.VideoEncoder.H264);
                r.setVideoSize(largura, altura);
                r.setVideoFrameRate(30);
                r.setVideoEncodingBitRate(16_000_000);
                r.setOrientationHint(giro);
            }
            r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC);
            r.setAudioSamplingRate(44100);
            r.setAudioEncodingBitRate(128_000);
            r.setOutputFile(arquivo.getFileDescriptor());
            r.prepare();
        } catch (IOException | RuntimeException e) {
            descartar();
            throw new IOException(e);
        }
    }

    Surface tela() {
        return r.getSurface();
    }

    void comecar() {
        r.start();
    }

    /** Devolve true se o arquivo ficou bom. */
    boolean terminar() {
        try {
            r.stop();
        } catch (RuntimeException e) { // parou antes do primeiro quadro
            descartar();
            return false;
        }
        r.release();
        fechar();
        ContentValues v = new ContentValues();
        v.put(MediaStore.MediaColumns.IS_PENDING, 0);
        c.getContentResolver().update(uri, v, null, null);
        return true;
    }

    void descartar() {
        r.release();
        fechar();
        c.getContentResolver().delete(uri, null, null);
    }

    private void fechar() {
        try {
            arquivo.close();
        } catch (IOException e) {
            // ja estava fechado
        }
    }
}
