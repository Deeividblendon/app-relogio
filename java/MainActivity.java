package br.com.blendon.relogio;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.ScanCallback;
import android.bluetooth.le.ScanResult;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ComponentName;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.ContactsContract;
import android.provider.Settings;
import android.util.Base64;
import android.webkit.JavascriptInterface;
import android.webkit.WebView;
import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Tela do app. O visual fica em web/index.html. */
@SuppressLint({"MissingPermission", "SetJavaScriptEnabled"})
public class MainActivity extends Activity implements RelogioService.Ouvinte {
    private final Handler main = new Handler(Looper.getMainLooper());
    private WebView web;
    private BluetoothLeScanner busca;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().setStatusBarColor(Color.BLACK);
        getWindow().setNavigationBarColor(Color.BLACK);
        web = new WebView(this);
        web.setBackgroundColor(Color.BLACK);
        web.getSettings().setJavaScriptEnabled(true);
        web.getSettings().setDomStorageEnabled(true); // guarda historico e ajustes no proprio celular
        web.addJavascriptInterface(new Ponte(), "Android");
        setContentView(web);
        web.loadUrl("file:///android_asset/index.html");
    }

    @Override
    protected void onStart() {
        super.onStart();
        RelogioService.tela(this);
        web.onResume();
        web.resumeTimers();
        RelogioService.iniciar(this);
        Agenda.marcar(this);
        if (RelogioService.atual != null) RelogioService.atual.conferirLimites();
        js("nativo.sincronizar()");
    }

    @Override
    protected void onStop() {
        pararBusca();
        web.onPause();
        web.pauseTimers();
        if (RelogioService.tela() == this) RelogioService.tela(null);
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        main.removeCallbacksAndMessages(null);
        web.destroy();
        super.onDestroy();
    }

    /** Primeiro volta para a aba Hoje. Se ja estiver nela, sai do app. */
    @Override
    public void onBackPressed() {
        web.evaluateJavascript("nativo.voltar()", r -> {
            if (!"true".equals(r)) moveTaskToBack(true);
        });
    }

    @Override
    public void estado(String texto, boolean conectado) {
        js("nativo.estado(" + JSONObject.quote(texto) + "," + conectado + ")");
    }

    @Override
    public void recebido(byte[] b) {
        js("nativo.recebido('" + Quadros.hex(b) + "')");
    }

    private void js(String codigo) {
        web.evaluateJavascript("window.nativo && " + codigo, null);
    }

    private boolean tem(String permissao) {
        return checkSelfPermission(permissao) == PackageManager.PERMISSION_GRANTED;
    }

    /** A versao leve do app nao traz a leitura de notificacoes. */
    private boolean temNotificacoes() {
        try {
            getPackageManager().getServiceInfo(new ComponentName(this, NotificacaoService.class), 0);
            return true;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }

    private String versao() {
        try {
            return getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (PackageManager.NameNotFoundException e) {
            return "?";
        }
    }

    private void procurar() {
        List<String> faltam = new ArrayList<>();
        if (!tem(Manifest.permission.BLUETOOTH_CONNECT)) faltam.add(Manifest.permission.BLUETOOTH_CONNECT);
        if (!tem(Manifest.permission.BLUETOOTH_SCAN)) faltam.add(Manifest.permission.BLUETOOTH_SCAN);
        if (!faltam.isEmpty()) {
            if (Build.VERSION.SDK_INT >= 33) faltam.add(Manifest.permission.POST_NOTIFICATIONS);
            requestPermissions(faltam.toArray(new String[0]), 1);
            return;
        }
        BluetoothAdapter a = getSystemService(BluetoothManager.class).getAdapter();
        if (a == null || !a.isEnabled()) {
            estado("Ligue o Bluetooth e tente de novo", false);
            return;
        }
        pararBusca();
        estado("Procurando relógios...", false);
        for (BluetoothDevice d : a.getBondedDevices()) mostrar(d, d.getName());
        busca = a.getBluetoothLeScanner();
        if (busca == null) return;
        busca.startScan(achados);
        main.postDelayed(fimBusca, 15000);
    }

    private final Runnable fimBusca = () -> {
        pararBusca();
        if (RelogioService.atual == null) estado("Busca terminada. Escolha o relógio na lista.", false);
    };

    private void pararBusca() {
        main.removeCallbacks(fimBusca);
        if (busca != null && tem(Manifest.permission.BLUETOOTH_SCAN)) {
            try {
                busca.stopScan(achados);
            } catch (IllegalStateException e) {
                // Bluetooth foi desligado durante a busca.
            }
        }
        busca = null;
    }

    private final ScanCallback achados = new ScanCallback() {
        @Override
        public void onScanResult(int tipo, ScanResult r) {
            String nome = r.getScanRecord() == null ? null : r.getScanRecord().getDeviceName();
            mostrar(r.getDevice(), nome == null ? r.getDevice().getName() : nome);
        }

        @Override
        public void onScanFailed(int codigo) {
            estado("A busca falhou (código " + codigo + "). Espere um pouco e tente de novo.", false);
        }
    };

    private void mostrar(BluetoothDevice d, String nome) {
        if (nome == null || nome.isEmpty()) return;
        js("nativo.achado(" + JSONObject.quote(nome) + ",'" + d.getAddress() + "')");
    }

    @Override
    public void onRequestPermissionsResult(int codigo, String[] p, int[] r) {
        super.onRequestPermissionsResult(codigo, p, r);
        if (tem(Manifest.permission.BLUETOOTH_CONNECT) && tem(Manifest.permission.BLUETOOTH_SCAN)) procurar();
        else estado("Sem a permissão de aparelhos próximos não dá para achar o relógio", false);
    }

    /** Contato escolhido na agenda do celular. O Android libera so este, sem dar acesso a lista toda. */
    @Override
    protected void onActivityResult(int codigo, int resultado, Intent i) {
        super.onActivityResult(codigo, resultado, i);
        if (codigo != 2 || resultado != RESULT_OK || i == null || i.getData() == null) return;
        try (Cursor c = getContentResolver().query(i.getData(), new String[] {ContactsContract.Contacts.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst() && c.getString(0) != null) js("nativo.contato(" + JSONObject.quote(c.getString(0)) + ")");
        }
    }

    /** Funcoes que a pagina pode chamar. */
    private class Ponte {
        @JavascriptInterface
        public String situacao() {
            JSONObject o = new JSONObject();
            try {
                RelogioService s = RelogioService.atual;
                o.put("texto", s == null ? "Desconectado" : s.texto);
                o.put("conectado", s != null && s.conectado());
                o.put("quedas", s == null ? 0 : s.quedas);
                o.put("salvo", Apps.prefs(MainActivity.this).getString("endereco", null) != null);
                String liberados = Settings.Secure.getString(getContentResolver(), "enabled_notification_listeners");
                String meu = new ComponentName(MainActivity.this, NotificacaoService.class).flattenToString();
                o.put("temNotificacoes", temNotificacoes());
                o.put("versao", versao());
                o.put("semgrupos", Apps.opcao(MainActivity.this, "semgrupos"));
                o.put("musica", Apps.opcao(MainActivity.this, "musica"));
                o.put("tocando", Musica.atual == null ? "" : Musica.atual.agora);
                for (String op : new String[] {"ligacoes", "juntar", "alarmecelular", "semvalor", "dormir", "trabalho", "sabado"}) o.put(op, Apps.opcao(MainActivity.this, op));
                SharedPreferences p = Apps.prefs(MainActivity.this);
                for (String k : new String[] {"dormir_ini", "dormir_fim", "trabalho_ini", "trabalho_fim", "contatos"}) o.put(k, p.getString(k, ""));
                o.put("acesso", liberados != null && liberados.contains(meu));
                JSONArray apps = new JSONArray();
                for (Map.Entry<String, Object[]> e : Apps.TODOS.entrySet()) {
                    if (!instalado(e.getKey())) continue;
                    apps.put(new JSONObject().put("pacote", e.getKey()).put("nome", e.getValue()[0]).put("regra", Apps.regra(e.getKey()) == null ? "" : Apps.regra(e.getKey()))
                            .put("ligado", Apps.ligado(MainActivity.this, e.getKey())));
                }
                o.put("apps", apps);
            } catch (JSONException e) {
                throw new IllegalStateException(e);
            }
            return o.toString();
        }

        /** Icone do app como imagem, para a lista de avisos. */
        @JavascriptInterface
        public String icone(String pacote) {
            if (!Apps.TODOS.containsKey(pacote) && !Limites.APPS.containsKey(pacote)) return "";
            try {
                Drawable d = getPackageManager().getApplicationIcon(pacote);
                Bitmap b = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888);
                d.setBounds(0, 0, 96, 96);
                d.draw(new Canvas(b));
                ByteArrayOutputStream o = new ByteArrayOutputStream();
                b.compress(Bitmap.CompressFormat.PNG, 100, o);
                return "data:image/png;base64," + Base64.encodeToString(o.toByteArray(), Base64.NO_WRAP);
            } catch (PackageManager.NameNotFoundException e) {
                return "";
            }
        }

        private boolean instalado(String pacote) {
            try {
                getPackageManager().getPackageInfo(pacote, 0);
                return true;
            } catch (PackageManager.NameNotFoundException e) {
                return false;
            }
        }

        @JavascriptInterface
        public void procurar() {
            main.post(MainActivity.this::procurar);
        }

        @JavascriptInterface
        public void escolher(String endereco) {
            if (!BluetoothAdapter.checkBluetoothAddress(endereco)) return;
            main.post(() -> {
                pararBusca();
                stopService(new Intent(MainActivity.this, RelogioService.class));
                Apps.prefs(MainActivity.this).edit().putString("endereco", endereco).apply();
                main.postDelayed(() -> RelogioService.iniciar(MainActivity.this), 500);
            });
        }

        @JavascriptInterface
        public void esquecer() {
            main.post(() -> {
                Apps.prefs(MainActivity.this).edit().remove("endereco").apply();
                stopService(new Intent(MainActivity.this, RelogioService.class));
            });
        }

        @JavascriptInterface
        public void enviar(String hex) {
            RelogioService s = RelogioService.atual;
            if (s != null) s.enviar(Quadros.deHex(hex));
        }

        @JavascriptInterface
        public void testarNotificacao() {
            RelogioService s = RelogioService.atual;
            if (s != null) s.enviar(Quadros.notificacao(11, "Pulso",
                    "Notificação de teste. Funcionou!"));
        }

        @JavascriptInterface
        public void ligarApp(String pacote, boolean ligado) {
            if (Apps.TODOS.containsKey(pacote)) Apps.prefs(MainActivity.this).edit().putBoolean("app_" + pacote, ligado).apply();
        }

        @JavascriptInterface
        public void ligarOpcao(String nome, boolean ligado) {
            if (!Arrays.asList("semgrupos", "ligacoes", "juntar", "alarmecelular", "musica", "semvalor", "dormir", "trabalho", "sabado").contains(nome)) return;
            Apps.prefs(MainActivity.this).edit().putBoolean("op_" + nome, ligado).apply();
            if (nome.equals("alarmecelular")) Agenda.enviarAlarmes(MainActivity.this);
            if (nome.equals("musica")) main.post(() -> {
                if (Musica.atual != null) Musica.atual.atualizar();
            });
        }

        /** Horarios "HH:MM" e nomes separados por virgula. Devolve false se algum horario estiver errado. */
        @JavascriptInterface
        public boolean salvarSilencio(String dormirIni, String dormirFim, String trabalhoIni, String trabalhoFim, String contatos) {
            for (String h : new String[] {dormirIni, dormirFim, trabalhoIni, trabalhoFim}) if (Filtros.minutos(h) < 0) return false;
            Apps.prefs(MainActivity.this).edit()
                    .putString("dormir_ini", dormirIni).putString("dormir_fim", dormirFim)
                    .putString("trabalho_ini", trabalhoIni).putString("trabalho_fim", trabalhoFim)
                    .putString("contatos", contatos).apply();
            return true;
        }

        @JavascriptInterface
        public void escolherContato() {
            main.post(() -> startActivityForResult(new Intent(Intent.ACTION_PICK, ContactsContract.Contacts.CONTENT_URI), 2));
        }

        @JavascriptInterface
        public String lembretes() {
            return Agenda.ler(MainActivity.this, "lembretes").toString();
        }

        @JavascriptInterface
        public boolean criarLembrete(String texto, String hora, boolean todoDia) {
            return Agenda.criar(MainActivity.this, texto, hora, todoDia);
        }

        @JavascriptInterface
        public void apagarLembrete(String id) {
            Agenda.apagar(MainActivity.this, Long.parseLong(id));
        }

        /** Horario do proximo alarme do celular em milissegundos, como texto. "0" quando nao ha. */
        @JavascriptInterface
        public String alarmeDoCelular() {
            return String.valueOf(Agenda.alarmeDoCelular(MainActivity.this));
        }

        @JavascriptInterface
        public String alarmes() {
            return Agenda.validos(Agenda.ler(MainActivity.this, "alarmes")).toString();
        }

        @JavascriptInterface
        public boolean criarAlarme(String hora, boolean todoDia) {
            return Agenda.criarAlarme(MainActivity.this, hora, todoDia);
        }

        @JavascriptInterface
        public void apagarAlarme(String id) {
            Agenda.apagarAlarme(MainActivity.this, Long.parseLong(id));
        }

        /** Apps instalados, com o limite e o uso de hoje em minutos. */
        @JavascriptInterface
        public String limites() {
            boolean acesso = Limites.temAcesso(MainActivity.this);
            Map<String, Long> uso = acesso ? Limites.usoHoje(MainActivity.this) : new HashMap<>();
            JSONArray l = new JSONArray();
            try {
                for (Map.Entry<String, String> a : Limites.APPS.entrySet()) {
                    if (!instalado(a.getKey())) continue;
                    Long ms = uso.get(a.getKey());
                    l.put(new JSONObject().put("pacote", a.getKey()).put("nome", a.getValue())
                            .put("limite", Limites.limite(MainActivity.this, a.getKey())).put("uso", ms == null ? 0 : ms / 60000));
                }
                return new JSONObject().put("acesso", acesso).put("apps", l).toString();
            } catch (JSONException e) {
                throw new IllegalStateException(e);
            }
        }

        @JavascriptInterface
        public void definirLimite(String pacote, int minutos) {
            if (!Limites.APPS.containsKey(pacote) || minutos < 0 || minutos > 1440) return;
            Apps.prefs(MainActivity.this).edit().putInt("limite_" + pacote, minutos).remove("avisado_" + pacote).apply();
            main.post(() -> {
                if (RelogioService.atual != null) RelogioService.atual.conferirLimites();
            });
        }

        @JavascriptInterface
        public void abrirUso() {
            main.post(() -> startActivity(new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)));
        }

        @JavascriptInterface
        public void abrirCamera() {
            main.post(() -> startActivity(new Intent(MainActivity.this, CameraActivity.class)));
        }

        @JavascriptInterface
        public void abrirAcesso() {
            main.post(() -> startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)));
        }

        @JavascriptInterface
        public void abrirInfo() {
            main.post(() -> startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName()))));
        }

        @JavascriptInterface
        public void copiar(String texto) {
            main.post(() -> getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("Registro", texto)));
        }
    }
}
