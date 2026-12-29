package br.com.blendon.relogio;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.ContentValues;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.ImageFormat;
import android.graphics.SurfaceTexture;
import android.graphics.drawable.GradientDrawable;
import android.hardware.camera2.CameraAccessException;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.params.OutputConfiguration;
import android.hardware.camera2.params.SessionConfiguration;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.media.Image;
import android.media.ImageReader;
import android.media.MediaActionSound;
import android.media.MediaRecorder;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.MediaStore;
import android.util.Size;
import android.view.Choreographer;
import android.view.Gravity;
import android.view.OrientationEventListener;
import android.view.Surface;
import android.view.TextureView;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.text.SimpleDateFormat;
import java.util.Arrays;
import java.util.Date;
import java.util.Locale;

/** Camera simples, disparada pelo botao de foto do relogio. So funciona com esta tela aberta. */
@SuppressLint({"MissingPermission", "SetTextI18n"})
public class CameraActivity extends Activity implements RelogioService.Ouvinte {
    private final Handler main = new Handler(Looper.getMainLooper());
    private final MediaActionSound som = new MediaActionSound();
    private TextureView visor;
    private FrameLayout tela;
    private TextView aviso;
    private Button botaoEspera;
    private HandlerThread linha;
    private Handler fundo;
    private CameraDevice camera;
    private CameraCaptureSession sessao;
    private ImageReader leitor;
    private OrientationEventListener giro;
    private int lente = CameraCharacteristics.LENS_FACING_BACK, sensor, graus, espera, contagem, fotos;
    private boolean aberta, tirando, video;
    private Button botaoVideo;
    private Size tamanhoVideo;
    private Gravacao gravacao;
    private long inicio;
    /** Teleprompter. Aparece so na tela, nao no video. */
    private ScrollView roteiro;
    private String texto = "";
    /** Muda a cada abertura, para ignorar respostas atrasadas da camera anterior. */
    private int vez;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        tela = new FrameLayout(this);
        tela.setBackgroundColor(Color.BLACK);
        visor = new TextureView(this);
        tela.addView(visor, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));
        aviso = new TextView(this);
        aviso.setTextColor(Color.WHITE);
        aviso.setTextSize(18);
        aviso.setGravity(Gravity.CENTER);
        aviso.setShadowLayer(6, 0, 0, Color.BLACK);
        int m = Math.round(16 * getResources().getDisplayMetrics().density);
        aviso.setPadding(m, m * 3, m, m);
        tela.addView(aviso, new FrameLayout.LayoutParams(-1, -2, Gravity.TOP));
        LinearLayout barra = new LinearLayout(this);
        barra.setGravity(Gravity.CENTER_VERTICAL);
        barra.setPadding(m, m, m, m * 3);
        barra.addView(botao("Virar", v -> virar()), new LinearLayout.LayoutParams(0, m * 3, 1));
        View obturador = new View(this);
        GradientDrawable forma = new GradientDrawable();
        forma.setColor(Color.WHITE);
        forma.setCornerRadius(m * 1.6f);
        forma.setStroke(m / 4, Color.rgb(188, 190, 245));
        obturador.setBackground(forma);
        obturador.setContentDescription("Tirar foto");
        obturador.setOnClickListener(v -> disparar());
        barra.addView(obturador, new LinearLayout.LayoutParams(m * 5, m * 5));
        botaoEspera = botao("Sem espera", v -> trocarEspera());
        barra.addView(botaoEspera, new LinearLayout.LayoutParams(0, m * 3, 1));
        botaoVideo = botao("Modo: foto", v -> trocarModo());
        LinearLayout.LayoutParams lv = new LinearLayout.LayoutParams(-2, m * 3);
        LinearLayout baixo = new LinearLayout(this);
        baixo.setOrientation(LinearLayout.VERTICAL);
        baixo.setGravity(Gravity.CENTER_HORIZONTAL);
        baixo.addView(botaoVideo, lv);
        baixo.addView(barra, new LinearLayout.LayoutParams(-1, -2));
        tela.addView(baixo, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
        if (getIntent().getBooleanExtra("roteiro", false)) montarRoteiro(m);
        setContentView(tela);
        visor.setSurfaceTextureListener(superficie);
        giro = new OrientationEventListener(this) {
            @Override
            public void onOrientationChanged(int g) {
                if (g != ORIENTATION_UNKNOWN) graus = (g + 45) / 90 * 90 % 360;
            }
        };
        som.load(MediaActionSound.SHUTTER_CLICK);
        if (!tem()) requestPermissions(new String[] {Manifest.permission.CAMERA}, 1);
        else if (roteiro != null) trocarModo();
    }

    private Button botao(String texto, View.OnClickListener acao) {
        Button b = new Button(this);
        b.setText(texto);
        b.setAllCaps(false);
        b.setTextColor(Color.WHITE);
        b.setTextSize(16);
        b.setBackgroundColor(Color.TRANSPARENT);
        b.setShadowLayer(6, 0, 0, Color.BLACK);
        b.setOnClickListener(acao);
        return b;
    }

    private boolean tem() {
        return checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED;
    }

    @Override
    public void onRequestPermissionsResult(int codigo, String[] p, int[] r) {
        super.onRequestPermissionsResult(codigo, p, r);
        if (codigo == 2) {
            if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) trocarModo();
            else aviso.setText("Sem a permissão de microfone não dá para gravar vídeo.");
        } else if (tem()) {
            abrir();
            if (roteiro != null && !video) trocarModo();
        } else aviso.setText("Sem a permissão de câmera não dá para tirar foto.");
    }

    @Override
    protected void onStart() {
        super.onStart();
        aberta = true;
        linha = new HandlerThread("camera");
        linha.start();
        fundo = new Handler(linha.getLooper());
        giro.enable();
        RelogioService.tela(this);
        RelogioService.iniciar(this);
        RelogioService s = RelogioService.atual;
        estado(s == null ? "Desconectado" : s.texto, s != null && s.conectado());
        abrir();
    }

    @Override
    protected void onStop() {
        aberta = false;
        if (gravacao != null) pararVideo(false);
        main.removeCallbacksAndMessages(null);
        contagem = 0;
        giro.disable();
        fechar();
        linha.quitSafely();
        modo(0);
        if (RelogioService.tela() == this) RelogioService.tela(null);
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        som.release();
        super.onDestroy();
    }

    // ---- relogio ----

    /** 2 abre o modo camera no relogio, 0 fecha. */
    static boolean disparo(byte[] b) {
        return b.length == 6 && (b[0] & 0xFF) == 0xBC && b[1] == 0x64 && b[2] == 3 && b[4] == 1;
    }

    static void modo(int valor) {
        RelogioService s = RelogioService.atual;
        if (s != null && s.conectado()) s.enviar(Quadros.montar(0x64, Quadros.GRAVAR, new byte[] {(byte) valor}));
    }

    @Override
    public void estado(String texto, boolean conectado) {
        if (conectado) modo(2);
        if (gravacao == null) aviso.setText(conectado ? instrucao() : "Relógio: " + texto);
    }

    @Override
    public void recebido(byte[] b) {
        if (disparo(b)) disparar();
    }

    private String instrucao() {
        return video ? "O botão do relógio começa e para a gravação" : "Toque no botão de foto do relógio";
    }

    // ---- teleprompter ----

    private void montarRoteiro(int m) {
        lente = CameraCharacteristics.LENS_FACING_FRONT;
        texto = Apps.prefs(this).getString("roteiro", "");
        int alto = getResources().getDisplayMetrics().heightPixels * 2 / 5;
        TextView t = new TextView(this);
        t.setText(texto);
        t.setTextColor(Color.WHITE);
        t.setTextSize(28);
        t.setGravity(Gravity.CENTER_HORIZONTAL);
        t.setLineSpacing(0, 1.2f);
        t.setPadding(m, m * 3, m, alto); // a sobra embaixo deixa a ultima linha subir ate o alto
        roteiro = new ScrollView(this);
        roteiro.setBackgroundColor(Color.argb(170, 0, 0, 0));
        roteiro.setVerticalScrollBarEnabled(false);
        roteiro.addView(t);
        tela.addView(roteiro, 1, new FrameLayout.LayoutParams(-1, alto, Gravity.TOP));
        ((FrameLayout.LayoutParams) aviso.getLayoutParams()).topMargin = alto;
        aviso.setPadding(m, m, m, m);
    }

    /** Sobe o texto no ritmo da fala, junto com a gravacao. */
    private final Choreographer.FrameCallback rolar = new Choreographer.FrameCallback() {
        @Override
        public void doFrame(long quadro) {
            if (gravacao == null) return;
            int altura = roteiro.getChildAt(0).getHeight() - roteiro.getHeight();
            long total = Contas.leitura(texto, Apps.prefs(CameraActivity.this).getInt("roteiro_ppm", 130));
            float parte = Math.min(1f, (SystemClock.elapsedRealtime() - inicio) / (float) total);
            roteiro.scrollTo(0, Math.round(altura * parte));
            if (parte < 1) Choreographer.getInstance().postFrameCallback(this);
        }
    };

    // ---- foto ----

    private void trocarEspera() {
        espera = espera == 0 ? 3 : espera == 3 ? 10 : 0;
        botaoEspera.setText(espera == 0 ? "Sem espera" : "Espera " + espera + " s");
    }

    private void disparar() {
        if (gravacao != null) {
            pararVideo(true);
            return;
        }
        if (sessao == null || tirando || contagem > 0) return;
        contagem = espera;
        contar();
    }

    private void contar() {
        if (contagem == 0) {
            if (video) gravar(); else tirar();
            return;
        }
        aviso.setText(String.valueOf(contagem));
        main.postDelayed(() -> {
            contagem--;
            contar();
        }, 1000);
    }

    private void tirar() {
        if (sessao == null) return;
        try {
            CaptureRequest.Builder r = camera.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE);
            r.addTarget(leitor.getSurface());
            r.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE);
            r.set(CaptureRequest.JPEG_ORIENTATION, giroDaFoto());
            r.set(CaptureRequest.JPEG_QUALITY, (byte) 95);
            tirando = true;
            sessao.capture(r.build(), new CameraCaptureSession.CaptureCallback() {
                @Override
                public void onCaptureFailed(CameraCaptureSession s, CaptureRequest q, android.hardware.camera2.CaptureFailure f) {
                    pronta("A foto falhou. Tente de novo.");
                }
            }, main);
            som.play(MediaActionSound.SHUTTER_CLICK);
        } catch (CameraAccessException | IllegalStateException e) {
            pronta("A foto falhou. Tente de novo.");
        }
    }

    private int giroDaFoto() {
        return (sensor + (lente == CameraCharacteristics.LENS_FACING_FRONT ? 360 - graus : graus)) % 360;
    }

    // ---- video ----

    private void trocarModo() {
        if (gravacao != null || tirando || contagem > 0) return;
        if (!video && checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[] {Manifest.permission.RECORD_AUDIO}, 2);
            return;
        }
        video = !video;
        botaoVideo.setText(video ? "Modo: vídeo" : "Modo: foto");
        aviso.setText(instrucao());
    }

    private void gravar() {
        if (camera == null || sessao == null) return;
        int esta = vez;
        try {
            gravacao = new Gravacao(this, tamanhoVideo.getWidth(), tamanhoVideo.getHeight(), giroDaFoto());
            sessao = null;
            Surface s = new Surface(visor.getSurfaceTexture());
            CaptureRequest.Builder r = camera.createCaptureRequest(CameraDevice.TEMPLATE_RECORD);
            r.addTarget(s);
            r.addTarget(gravacao.tela());
            r.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO);
            camera.createCaptureSession(new SessionConfiguration(SessionConfiguration.SESSION_REGULAR,
                    Arrays.asList(new OutputConfiguration(s), new OutputConfiguration(gravacao.tela())), main::post, new CameraCaptureSession.StateCallback() {
                @Override
                public void onConfigured(CameraCaptureSession nova) {
                    if (esta != vez || gravacao == null) return;
                    try {
                        nova.setRepeatingRequest(r.build(), null, main);
                        gravacao.comecar();
                        sessao = nova;
                        inicio = SystemClock.elapsedRealtime();
                        contarVideo.run();
                        if (roteiro != null) Choreographer.getInstance().postFrameCallback(rolar);
                    } catch (CameraAccessException | RuntimeException e) {
                        semVideo();
                    }
                }

                @Override
                public void onConfigureFailed(CameraCaptureSession nova) {
                    if (esta == vez) semVideo();
                }
            }));
        } catch (IOException | CameraAccessException | RuntimeException e) {
            semVideo();
        }
    }

    private void semVideo() {
        if (gravacao != null) gravacao.descartar();
        gravacao = null;
        aviso.setText("Não consegui gravar o vídeo.");
        if (camera != null) preparar(vez);
    }

    private final Runnable contarVideo = new Runnable() {
        @Override
        public void run() {
            long s = (SystemClock.elapsedRealtime() - inicio) / 1000;
            aviso.setText(String.format(Locale.ROOT, "Gravando %02d:%02d", s / 60, s % 60));
            main.postDelayed(this, 1000);
        }
    };

    private void pararVideo(boolean continuar) {
        if (sessao == null && continuar) return; // ainda esta comecando
        main.removeCallbacks(contarVideo);
        Gravacao g = gravacao;
        gravacao = null;
        sessao = null;
        if (roteiro != null) roteiro.scrollTo(0, 0);
        boolean ok = g.terminar();
        aviso.setText(ok ? "Vídeo salvo na Galeria" : "Vídeo curto demais. Não foi salvo.");
        if (continuar && camera != null) preparar(vez);
    }

    private void pronta(String texto) {
        tirando = false;
        aviso.setText(texto);
    }

    private void salvar(byte[] jpeg) {
        ContentValues v = new ContentValues();
        v.put(MediaStore.Images.Media.DISPLAY_NAME, "relogio_" + new SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.ROOT).format(new Date()) + ".jpg");
        v.put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg");
        v.put(MediaStore.Images.Media.RELATIVE_PATH, "DCIM/Pulso");
        v.put(MediaStore.Images.Media.IS_PENDING, 1);
        Uri u = getContentResolver().insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, v);
        String texto = "Não consegui salvar a foto.";
        if (u != null) {
            try (OutputStream o = getContentResolver().openOutputStream(u)) {
                o.write(jpeg);
                o.close();
                v.clear();
                v.put(MediaStore.Images.Media.IS_PENDING, 0);
                getContentResolver().update(u, v, null, null);
                fotos++;
                texto = fotos == 1 ? "1 foto salva na Galeria" : fotos + " fotos salvas na Galeria";
            } catch (IOException e) {
                getContentResolver().delete(u, null, null);
            }
        }
        String t = texto;
        main.post(() -> pronta(t));
    }

    // ---- camera ----

    private void virar() {
        if (tirando || contagem > 0 || gravacao != null) return;
        lente = lente == CameraCharacteristics.LENS_FACING_BACK ? CameraCharacteristics.LENS_FACING_FRONT : CameraCharacteristics.LENS_FACING_BACK;
        fechar();
        abrir();
    }

    private void fechar() {
        vez++;
        sessao = null;
        tirando = false;
        if (camera != null) camera.close();
        camera = null;
        if (leitor != null) leitor.close();
        leitor = null;
    }

    private static Size maior(Size[] lista, int limite, Size igualA) {
        Size r = null;
        for (Size s : lista) {
            if ((long) s.getWidth() * s.getHeight() > limite) continue;
            if (igualA != null && Math.abs(s.getWidth() * (long) igualA.getHeight() - s.getHeight() * (long) igualA.getWidth())
                    > igualA.getHeight() * (long) s.getHeight() / 50) continue;
            if (r == null || (long) s.getWidth() * s.getHeight() > (long) r.getWidth() * r.getHeight()) r = s;
        }
        return r;
    }

    private void abrir() {
        if (!aberta || !tem() || camera != null || !visor.isAvailable()) return;
        int esta = ++vez;
        CameraManager g = getSystemService(CameraManager.class);
        try {
            for (String id : g.getCameraIdList()) {
                CameraCharacteristics c = g.getCameraCharacteristics(id);
                Integer lado = c.get(CameraCharacteristics.LENS_FACING);
                if (lado == null || lado != lente) continue;
                StreamConfigurationMap mapa = c.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
                Size foto = maior(mapa.getOutputSizes(ImageFormat.JPEG), 20_000_000, null);
                Size previa = maior(mapa.getOutputSizes(SurfaceTexture.class), 2_100_000, foto);
                if (previa == null) previa = maior(mapa.getOutputSizes(SurfaceTexture.class), 2_100_000, null);
                Size v = null;
                for (Size s : mapa.getOutputSizes(MediaRecorder.class)) if (s.getWidth() == 1920 && s.getHeight() == 1080) v = s;
                tamanhoVideo = v != null ? v : maior(mapa.getOutputSizes(MediaRecorder.class), 1920 * 1080, null);
                sensor = c.get(CameraCharacteristics.SENSOR_ORIENTATION);
                ajustar(previa);
                visor.getSurfaceTexture().setDefaultBufferSize(previa.getWidth(), previa.getHeight());
                leitor = ImageReader.newInstance(foto.getWidth(), foto.getHeight(), ImageFormat.JPEG, 2);
                leitor.setOnImageAvailableListener(r -> {
                    byte[] j;
                    try (Image i = r.acquireNextImage()) {
                        ByteBuffer d = i.getPlanes()[0].getBuffer();
                        j = new byte[d.remaining()];
                        d.get(j);
                    }
                    salvar(j);
                }, fundo);
                g.openCamera(id, new CameraDevice.StateCallback() {
                    @Override
                    public void onOpened(CameraDevice d) {
                        if (esta != vez) {
                            d.close();
                            return;
                        }
                        camera = d;
                        preparar(esta);
                    }

                    @Override
                    public void onDisconnected(CameraDevice d) {
                        falhou(d, esta);
                    }

                    @Override
                    public void onError(CameraDevice d, int erro) {
                        falhou(d, esta);
                    }
                }, main);
                return;
            }
            aviso.setText("Este celular não tem essa câmera.");
        } catch (CameraAccessException | RuntimeException e) {
            aviso.setText("Não consegui abrir a câmera.");
        }
    }

    private void falhou(CameraDevice d, int esta) {
        d.close();
        if (esta != vez) return;
        fechar();
        if (gravacao != null) {
            gravacao.terminar();
            gravacao = null;
        }
        aviso.setText("Outro app está usando a câmera. Feche e abra esta tela.");
    }

    /** O celular fica em pe e o sensor deitado: largura e altura se invertem. */
    private void ajustar(Size p) {
        int l = tela.getWidth(), a = tela.getHeight();
        if (l == 0 || a == 0) return;
        int altura = l * p.getWidth() / p.getHeight();
        FrameLayout.LayoutParams f = altura <= a
                ? new FrameLayout.LayoutParams(l, altura, Gravity.CENTER)
                : new FrameLayout.LayoutParams(a * p.getHeight() / p.getWidth(), a, Gravity.CENTER);
        visor.setLayoutParams(f);
    }

    private void preparar(int esta) {
        Surface s = new Surface(visor.getSurfaceTexture());
        try {
            CaptureRequest.Builder r = camera.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
            r.addTarget(s);
            r.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE);
            camera.createCaptureSession(new SessionConfiguration(SessionConfiguration.SESSION_REGULAR,
                    Arrays.asList(new OutputConfiguration(s), new OutputConfiguration(leitor.getSurface())),
                    main::post, new CameraCaptureSession.StateCallback() {
                @Override
                public void onConfigured(CameraCaptureSession nova) {
                    if (esta != vez) return;
                    try {
                        nova.setRepeatingRequest(r.build(), null, main);
                        sessao = nova;
                    } catch (CameraAccessException | IllegalStateException e) {
                        aviso.setText("Não consegui abrir a câmera.");
                    }
                }

                @Override
                public void onConfigureFailed(CameraCaptureSession nova) {
                    if (esta == vez) aviso.setText("Não consegui abrir a câmera.");
                }
            }));
        } catch (CameraAccessException | IllegalStateException e) {
            aviso.setText("Não consegui abrir a câmera.");
        }
    }

    private final TextureView.SurfaceTextureListener superficie = new TextureView.SurfaceTextureListener() {
        @Override
        public void onSurfaceTextureAvailable(SurfaceTexture s, int l, int a) {
            abrir();
        }

        @Override
        public void onSurfaceTextureSizeChanged(SurfaceTexture s, int l, int a) {}

        @Override
        public boolean onSurfaceTextureDestroyed(SurfaceTexture s) {
            return true;
        }

        @Override
        public void onSurfaceTextureUpdated(SurfaceTexture s) {}
    };
}
