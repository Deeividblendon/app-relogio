package br.com.blendon.relogio;

import android.Manifest;
import android.annotation.SuppressLint;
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
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import java.util.ArrayDeque;
import java.util.Arrays;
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
    static Ouvinte ouvinte;

    private static final UUID SERVICO = UUID.fromString("000001ff-3c17-d293-8e48-14fe2e4da212");
    private static final UUID ESCRITA = UUID.fromString("0000ff02-0000-1000-8000-00805f9b34fb");
    private static final UUID AVISO = UUID.fromString("0000ff03-0000-1000-8000-00805f9b34fb");
    private static final UUID CCCD = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb");
    private static final String CANAL = "conexao";
    private static final byte[] MANTER_VIVO = Quadros.deHex("aa210000f0f0f0f0");

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ArrayDeque<byte[]> fila = new ArrayDeque<>();
    private BluetoothGatt gatt;
    private BluetoothGattCharacteristic escrita;
    private int mtu = 23;
    private long espera = 5000;
    private boolean escrevendo, buscouServicos, direto = true;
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
                .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
                .setContentTitle("Meu relógio")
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

    private final Runnable tentar = this::conectar;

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
            reagendar();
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
        main.removeCallbacks(manterVivo);
        escrita = null;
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
        direto = false; // dai em diante o Android espera o relogio aparecer
        fechar();
        mudar(motivo);
        reagendar();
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
                if (status != BluetoothGatt.GATT_SUCCESS) {
                    falhou("O relógio recusou a conexão. Tentando de novo...");
                    return;
                }
                escrita = g.getService(SERVICO).getCharacteristic(ESCRITA);
                escrita.setWriteType(BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE);
                espera = 5000;
                enviar(Quadros.montar(0x67, Quadros.GRAVAR, new byte[] {2})); // celular Android
                main.postDelayed(manterVivo, 60000);
                mudar("Conectado");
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
                if (g == gatt && ouvinte != null) ouvinte.recebido(b);
            });
        }
    };

    private final Runnable manterVivo = new Runnable() {
        @Override
        public void run() {
            enviar(MANTER_VIVO);
            main.postDelayed(this, 60000);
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

    private void proximo() {
        if (escrevendo || escrita == null || fila.isEmpty()) return;
        escrita.setValue(fila.peek());
        if (gatt.writeCharacteristic(escrita)) {
            fila.poll();
            escrevendo = true;
        } else {
            main.postDelayed(this::proximo, 100);
        }
    }
}
