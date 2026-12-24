package br.com.blendon.relogio;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattCallback;
import android.bluetooth.BluetoothGattCharacteristic;
import android.bluetooth.BluetoothGattDescriptor;
import android.bluetooth.BluetoothGattService;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.os.BatteryManager;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.SystemClock;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Calendar;
import java.util.UUID;

/** Mantem a conexao com o relogio, mesmo com a tela do app fechada. */
@SuppressLint("MissingPermission")
@SuppressWarnings("deprecation")
public class RelogioService extends Service {
    interface Ouvinte {
        void estado(String texto, boolean conectado);
        void recebido(byte[] b);
    }

    static volatile RelogioService atual;
    private static Ouvinte ouvinte;

    /** A tela avisa quando abre e quando fecha. Fechada, o relogio para de acordar o celular. */
    static void tela(Ouvinte o) {
        ouvinte = o;
        RelogioService s = atual;
        if (s != null) s.main.post(s::ajustarConsumo);
    }

    /** Chamado quando a musica comeca ou para, para ligar ou desligar os avisos do relogio. */
    static void revisar() {
        RelogioService s = atual;
        if (s != null) s.main.post(s::proximo);
    }

    static Ouvinte tela() {
        return ouvinte;
    }

    private static final UUID SERVICO = UUID.fromString("000001ff-3c17-d293-8e48-14fe2e4da212");
    private static final UUID ESCRITA = UUID.fromString("0000ff02-0000-1000-8000-00805f9b34fb");
    private static final UUID AVISO = UUID.fromString("0000ff03-0000-1000-8000-00805f9b34fb");
    private static final UUID CCCD = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb");
    private static final String CANAL = "conexao";

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ArrayDeque<byte[]> fila = new ArrayDeque<>();
    private BluetoothGatt gatt;
    private BluetoothGattCharacteristic escrita;
    private int mtu = 23;
    private long espera = 5000;
    private boolean escrevendo, buscouServicos, direto = true;
    private boolean avisosLigados, avisosPedidos;
    private long conectadoDesde, ouvirAte;
    int quedas;
    String texto = "Desconectado";

    static boolean podeConectar(Context c) {
        return c.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED;
    }

    static void iniciar(Context c) {
        if (!podeConectar(c) || Apps.prefs(c).getString("endereco", null) == null) return;
        try {
            c.startForegroundService(new Intent(c, RelogioService.class));
        } catch (RuntimeException e) {
            // O Android recusou o inicio em segundo plano. Abrir o app inicia de novo.
        }
    }

    @Override
    public IBinder onBind(Intent i) {
        return null;
    }

    @Override
    public void onCreate() {
        atual = this;
        getSystemService(NotificationManager.class).createNotificationChannel(
                new NotificationChannel(CANAL, "Conexão com o relógio", NotificationManager.IMPORTANCE_LOW));
        registerReceiver(bluetooth, new IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED));
        registerReceiver(despertador, new IntentFilter(AlarmManager.ACTION_NEXT_ALARM_CLOCK_CHANGED));
        main.post(limites);
        IntentFilter energia = new IntentFilter(Intent.ACTION_BATTERY_LOW);
        energia.addAction(Intent.ACTION_POWER_CONNECTED);
        energia.addAction(Intent.ACTION_POWER_DISCONNECTED);
        registerReceiver(bateria, energia);
        Avisos.marcar(this);
    }

    @Override
    public int onStartCommand(Intent i, int flags, int id) {
        try {
            startForeground(1, aviso(), ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE);
        } catch (RuntimeException e) {
            stopSelf();
            return START_NOT_STICKY;
        }
        if (gatt == null) conectar();
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        unregisterReceiver(bluetooth);
        unregisterReceiver(despertador);
        unregisterReceiver(bateria);
        carregando(false);
        Avisos.calarCelular();
        main.removeCallbacksAndMessages(null);
        fechar();
        atual = null;
        texto = "Desconectado";
        if (ouvinte != null) ouvinte.estado(texto, false);
    }

    boolean conectado() {
        return escrita != null;
    }

    private Notification aviso() {
        PendingIntent abrir = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this, CANAL)
                .setSmallIcon(R.drawable.icone_aviso)
                .setContentTitle("Pulso")
                .setContentText(texto)
                .setContentIntent(abrir)
                .setOngoing(true)
                .build();
    }

    private void mudar(String t) {
        texto = t;
        getSystemService(NotificationManager.class).notify(1, aviso());
        if (ouvinte != null) ouvinte.estado(t, conectado());
    }

    /** Confere o tempo de tela so quando algum limite pode ter sido atingido. Com o celular dormindo, nem conta. */
    private final Runnable limites = this::conferirLimites;

    void conferirLimites() {
        main.removeCallbacks(limites);
        long min = Limites.conferir(this);
        if (min > 0) main.postDelayed(limites, min * 60000);
    }

    private final BroadcastReceiver bateria = new BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent i) {
            if (Intent.ACTION_BATTERY_LOW.equals(i.getAction())) {
                if (Apps.opcao(c, "bateria")) Avisos.noRelogio("CELULAR", "Bateria fraca. Hora de carregar.");
            } else {
                carregando(Intent.ACTION_POWER_CONNECTED.equals(i.getAction()) && Apps.opcao(c, "bateria"));
            }
        }
    };

    private boolean ouvindoCarga;

    /** O nivel da bateria so interessa enquanto carrega. */
    private void carregando(boolean sim) {
        if (sim == ouvindoCarga) return;
        ouvindoCarga = sim;
        if (sim) registerReceiver(carga, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        else unregisterReceiver(carga);
    }

    private final BroadcastReceiver carga = new BroadcastReceiver() {
        private boolean primeira = true;

        @Override
        public void onReceive(Context c, Intent i) {
            boolean cheia = i.getIntExtra(BatteryManager.EXTRA_LEVEL, 0) >= i.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
            if (cheia && !primeira) Avisos.noRelogio("CELULAR", "Bateria cheia. Pode tirar do carregador.");
            primeira = cheia; // ligado ja cheio: nao avisa
            if (cheia) main.post(() -> carregando(false));
        }
    };

    private final BroadcastReceiver despertador = new BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent i) {
            if (Apps.opcao(c, "alarmecelular")) Agenda.enviarAlarmes(c);
        }
    };

    private final Runnable tentar = this::conectar;

    /** Em vez de ficar conferindo, espera o Android avisar que o Bluetooth ligou. */
    private final BroadcastReceiver bluetooth = new BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent i) {
            int estado = i.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR);
            if (estado == BluetoothAdapter.STATE_ON) {
                espera = 5000;
                conectar();
            } else if (estado == BluetoothAdapter.STATE_TURNING_OFF) {
                main.removeCallbacks(tentar);
                fechar();
                mudar("Bluetooth desligado");
            }
        }
    };

    /** Tela aberta: dados ao vivo. Tela fechada: conexao em baixo consumo e sem avisos do relogio. */
    private void ajustarConsumo() {
        if (escrita == null) return;
        gatt.requestConnectionPriority(ouvinte != null
                ? BluetoothGatt.CONNECTION_PRIORITY_BALANCED
                : BluetoothGatt.CONNECTION_PRIORITY_LOW_POWER);
        proximo();
    }

    private void conectar() {
        main.removeCallbacks(tentar);
        fechar();
        String endereco = Apps.prefs(this).getString("endereco", null);
        if (endereco == null || !podeConectar(this)) {
            stopSelf();
            return;
        }
        BluetoothAdapter a = getSystemService(BluetoothManager.class).getAdapter();
        if (a == null || !a.isEnabled()) {
            mudar("Bluetooth desligado");
            return;
        }
        mudar("Procurando o relógio...");
        gatt = a.getRemoteDevice(endereco).connectGatt(this, !direto, retorno, BluetoothDevice.TRANSPORT_LE);
        if (gatt == null) reagendar();
    }

    private void reagendar() {
        main.removeCallbacks(tentar);
        main.postDelayed(tentar, espera);
        espera = Math.min(espera * 2, 300000);
    }

    private void fechar() {
        escrita = null;
        avisosLigados = false;
        fila.clear();
        escrevendo = false;
        buscouServicos = false;
        mtu = 23;
        if (gatt != null) {
            gatt.disconnect();
            gatt.close();
            gatt = null;
        }
    }

    private void buscarServicos(BluetoothGatt g) {
        if (g != gatt || buscouServicos) return;
        buscouServicos = true;
        g.discoverServices();
    }

    private void falhou(String motivo) {
        direto = false; // dai em diante o Android espera o relogio aparecer, em baixo consumo
        boolean estavel = escrita != null && SystemClock.elapsedRealtime() - conectadoDesde > 120000;
        if (escrita != null) quedas++;
        fechar();
        mudar(motivo);
        if (estavel) {
            espera = 5000;
            main.post(tentar);
        } else {
            reagendar(); // conexao instavel: espacar cada vez mais as tentativas
        }
    }

    private final BluetoothGattCallback retorno = new BluetoothGattCallback() {
        @Override
        public void onConnectionStateChange(BluetoothGatt g, int status, int novo) {
            main.post(() -> {
                if (g != gatt) return;
                if (novo == BluetoothProfile.STATE_CONNECTED) {
                    mudar("Conectando...");
                    g.requestMtu(247);
                    main.postDelayed(() -> buscarServicos(g), 2000);
                } else if (novo == BluetoothProfile.STATE_DISCONNECTED) {
                    falhou("Relógio fora de alcance. Tentando de novo...");
                }
            });
        }

        @Override
        public void onMtuChanged(BluetoothGatt g, int valor, int status) {
            main.post(() -> {
                if (g != gatt) return;
                if (status == BluetoothGatt.GATT_SUCCESS) mtu = valor;
                buscarServicos(g);
            });
        }

        @Override
        public void onServicesDiscovered(BluetoothGatt g, int status) {
            main.post(() -> {
                if (g != gatt) return;
                BluetoothGattService s = g.getService(SERVICO);
                BluetoothGattCharacteristic aviso = s == null ? null : s.getCharacteristic(AVISO);
                BluetoothGattDescriptor d = aviso == null ? null : aviso.getDescriptor(CCCD);
                if (d == null || s.getCharacteristic(ESCRITA) == null) {
                    falhou("Este aparelho não tem o canal de dados esperado");
                    return;
                }
                g.setCharacteristicNotification(aviso, true);
                d.setValue(BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE);
                g.writeDescriptor(d);
            });
        }

        @Override
        public void onDescriptorWrite(BluetoothGatt g, BluetoothGattDescriptor d, int status) {
            main.post(() -> {
                if (g != gatt) return;
                if (escrita != null) { // ligou ou desligou os avisos depois de conectado. Se o relogio recusar, segue conectado
                    avisosLigados = avisosPedidos;
                    escrevendo = false;
                    proximo();
                    return;
                }
                if (status != BluetoothGatt.GATT_SUCCESS) {
                    falhou("O relógio recusou a conexão. Tentando de novo...");
                    return;
                }
                avisosLigados = true;
                conectadoDesde = SystemClock.elapsedRealtime();
                escrita = g.getService(SERVICO).getCharacteristic(ESCRITA);
                escrita.setWriteType(BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE);
                enviar(Quadros.montar(0x67, Quadros.GRAVAR, new byte[] {2})); // celular Android
                Agenda.enviarAlarmes(RelogioService.this);
                Clima.enviar(RelogioService.this);
                conferirLimites();
                mudar("Conectado");
                ajustarConsumo();
            });
        }

        @Override
        public void onCharacteristicWrite(BluetoothGatt g, BluetoothGattCharacteristic c, int status) {
            main.post(() -> {
                if (g != gatt) return;
                escrevendo = false;
                proximo();
            });
        }

        @Override
        public void onCharacteristicChanged(BluetoothGatt g, BluetoothGattCharacteristic c) {
            byte[] b = c.getValue().clone();
            main.post(() -> {
                if (g != gatt) return;
                Musica.receber(RelogioService.this, b);
                Dados.receber(RelogioService.this, b);
                if (Apps.opcao(RelogioService.this, "acharcelular") && b.length == 6 && b[1] == 0x6A && b[2] == 3) {
                    if (b[4] == 1) Avisos.tocarCelular(RelogioService.this); else Avisos.calarCelular();
                }
                Ligacoes.receber(b);
                if (ouvinte != null) ouvinte.recebido(b);
            });
        }
    };

    /** Pode ser chamado de qualquer linha de execucao. */
    void enviar(byte[] b) {
        main.post(() -> {
            if (escrita == null) return;
            int max = mtu - 3;
            for (int i = 0; i < b.length; i += max) fila.add(Arrays.copyOfRange(b, i, Math.min(b.length, i + max)));
            proximo();
        });
    }

    /** Pergunta os numeros do dia com a tela do app fechada. O relogio fica livre para falar por 15 segundos. */
    void lerAgora() {
        main.post(() -> {
            if (escrita == null || ouvinte != null) return;
            ouvirAte = SystemClock.elapsedRealtime() + 15000;
            proximo();
            int i = 0;
            int hoje = Calendar.getInstance().get(Calendar.DAY_OF_WEEK) - 1;
            for (int[] l : new int[][] {{0x48, 0}, {0x51, 0}, {0x5F, 0}, {0x4F, hoje}, {0x4F, (hoje + 6) % 7}}) {
                byte[] q = Quadros.montar(l[0], 1, new byte[] {(byte) l[1]});
                main.postDelayed(() -> enviar(q), 500 + 700L * i++);
            }
            main.postDelayed(this::proximo, 15500);
        });
    }

    private void proximo() {
        if (escrevendo || escrita == null) return;
        boolean quer = ouvinte != null || Musica.precisaAvisos() || Ligacoes.precisaAvisos()
                || SystemClock.elapsedRealtime() < ouvirAte || Apps.opcao(this, "acharcelular");
        if (quer != avisosLigados) {
            BluetoothGattDescriptor d = gatt.getService(SERVICO).getCharacteristic(AVISO).getDescriptor(CCCD);
            d.setValue(quer ? BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE : BluetoothGattDescriptor.DISABLE_NOTIFICATION_VALUE);
            if (gatt.writeDescriptor(d)) {
                avisosPedidos = quer;
                escrevendo = true;
            } else {
                main.postDelayed(this::proximo, 100);
            }
            return;
        }
        if (fila.isEmpty()) return;
        escrita.setValue(fila.peek());
        if (gatt.writeCharacteristic(escrita)) {
            fila.poll();
            escrevendo = true;
        } else {
            main.postDelayed(this::proximo, 100);
        }
    }
}
