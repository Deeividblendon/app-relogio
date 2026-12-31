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
import android.content.pm.ResolveInfo;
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
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.Collator;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.TreeMap;
import java.util.Map;
import java.util.Set;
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
        web.getSettings().setBlockNetworkLoads(true); // a tela nunca acessa a internet
        web.getSettings().setDomStorageEnabled(true); // guarda historico e ajustes no proprio celular
        web.addJavascriptInterface(new Ponte(), "Android");
        setContentView(web);
        if (b == null && Acoes.LEMBRETE.name().equals(getIntent().getAction())) destino = "lembrete";
        web.loadUrl("file:///android_asset/index.html");
    }

    private volatile String destino = "";

    @Override
    protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        if (Acoes.LEMBRETE.name().equals(i.getAction())) destino = "lembrete";
    }

    @Override
    protected void onStart() {
        super.onStart();
        RelogioService.tela(this);
        web.onResume();
        web.resumeTimers();
        RelogioService.iniciar(this);
        Agenda.marcar(this);
        Avisos.marcar(this);
        Avisos.calarCelular();
        new Thread(() -> Clima.atualizar(getApplicationContext())).start();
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
        if (codigo == 3) {
            js("nativo.sincronizar()");
            return;
        }
        if (tem(Manifest.permission.BLUETOOTH_CONNECT) && tem(Manifest.permission.BLUETOOTH_SCAN)) procurar();
        else estado("Sem a permissão de aparelhos próximos não dá para achar o relógio", false);
    }

    /** Contato escolhido na agenda do celular. O Android libera so este, sem dar acesso a lista toda. */
    @Override
    protected void onActivityResult(int codigo, int resultado, Intent i) {
        super.onActivityResult(codigo, resultado, i);
        if (resultado != RESULT_OK || i == null || i.getData() == null) return;
        if (codigo == 4 && paraSalvar != null) salvou(i.getData());
        if (codigo == 5) restaurar(i.getData());
        if (codigo != 2) return;
        try (Cursor c = getContentResolver().query(i.getData(), new String[] {ContactsContract.Contacts.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst() && c.getString(0) != null) js("nativo.contato(" + JSONObject.quote(c.getString(0)) + ")");
        }
    }

    private static final String[] OPCOES = {"semgrupos", "ligacoes", "juntar", "alarmecelular", "musica", "musicanome", "semvalor", "faturas", "bateria",
            "bomdia", "resumo", "focosilencio", "acharcelular", "contatonovo", "esquecida", "bancotudo", "dormir", "trabalho", "sabado"};
    /** Texto esperando a pessoa escolher onde salvar. */
    private String paraSalvar;

    private void salvarArquivo(String tipo, String nome, String texto) {
        main.post(() -> {
            paraSalvar = texto;
            startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType(tipo).putExtra(Intent.EXTRA_TITLE, nome), 4);
        });
    }

    private void salvou(Uri u) {
        String erro = "Arquivo salvo.";
        try (OutputStream o = getContentResolver().openOutputStream(u, "wt")) {
            o.write(paraSalvar.getBytes(StandardCharsets.UTF_8));
        } catch (IOException | RuntimeException e) {
            erro = "Não consegui salvar o arquivo.";
        }
        paraSalvar = null;
        js("nativo.recado(" + JSONObject.quote(erro) + ")");
    }

    /** Volta um backup do Pulso. So aceita os tipos simples que o proprio app grava. */
    private void restaurar(Uri u) {
        try (InputStream i = getContentResolver().openInputStream(u)) {
            ByteArrayOutputStream lido = new ByteArrayOutputStream();
            byte[] b = new byte[8192];
            for (int l; (l = i.read(b)) > 0 && lido.size() < 5_000_000; ) lido.write(b, 0, l);
            JSONObject o = new JSONObject(lido.toString("UTF-8"));
            if (!"pulso".equals(o.optString("app"))) throw new JSONException("outro arquivo");
            JSONObject n = o.getJSONObject("nativo");
            SharedPreferences.Editor e = Apps.prefs(this).edit();
            for (Iterator<String> k = n.keys(); k.hasNext(); ) {
                String nome = k.next();
                JSONArray v = n.getJSONArray(nome);
                switch (v.getString(0)) {
                    case "b": e.putBoolean(nome, v.getBoolean(1)); break;
                    case "i": e.putInt(nome, v.getInt(1)); break;
                    case "l": e.putLong(nome, v.getLong(1)); break;
                    case "s": e.putString(nome, v.getString(1)); break;
                    default: throw new JSONException("tipo");
                }
            }
            e.commit();
            Agenda.marcar(this);
            Avisos.marcar(this);
            js("nativo.restaurar(" + JSONObject.quote(o.getJSONObject("tela").toString()) + ")");
        } catch (IOException | JSONException | RuntimeException e) {
            js("nativo.recado('Este arquivo não é um backup do Pulso.')");
        }
    }

    /** Funcoes que a pagina pode chamar. */
    private class Ponte {
        /** Historico e ajustes da tela, mais tudo o que o app guarda. */
        @JavascriptInterface
        public void backup(String tela) {
            JSONObject n = new JSONObject();
            try {
                for (Map.Entry<String, ?> e : Apps.prefs(MainActivity.this).getAll().entrySet()) {
                    Object v = e.getValue();
                    n.put(e.getKey(), new JSONArray().put(v instanceof Boolean ? "b" : v instanceof Integer ? "i" : v instanceof Long ? "l" : "s").put(v));
                }
                salvarArquivo("application/json", "pulso-backup.json", new JSONObject().put("app", "pulso").put("tela", new JSONObject(tela)).put("nativo", n).toString());
            } catch (JSONException e) {
                throw new IllegalStateException(e);
            }
        }

        @JavascriptInterface
        public void restaurar() {
            main.post(() -> startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), 5));
        }

        @JavascriptInterface
        public String entradas() {
            return Agenda.ler(MainActivity.this, "entradas").toString();
        }

        @JavascriptInterface
        public void apagarEntrada(String quando) {
            Entradas.apagar(MainActivity.this, Long.parseLong(quando));
        }

        @JavascriptInterface
        public void exportarEntradas() {
            salvarArquivo("text/csv", "pulso-entradas.csv", Entradas.tabela(MainActivity.this));
        }

        @JavascriptInterface
        public void guardarMeta(int m) {
            Apps.prefs(MainActivity.this).edit().putInt("meta", Math.max(1000, m)).apply();
            WidgetProvider.desenhar(MainActivity.this);
        }

        /** Horario do bom dia ou do resumo da noite. */
        @JavascriptInterface
        public boolean salvarHora(String nome, String hora) {
            if (!nome.equals("bomdia") && !nome.equals("resumo") || Filtros.minutos(hora) < 0) return false;
            Apps.prefs(MainActivity.this).edit().putString(nome + "_hora", hora).commit();
            Avisos.marcar(MainActivity.this);
            return true;
        }

        @JavascriptInterface
        public void salvarPalavras(String palavras) {
            Apps.prefs(MainActivity.this).edit().putString("palavras", palavras).apply();
        }

        @JavascriptInterface
        public void escolherCidade(String nome) {
            new Thread(() -> {
                if (nome.trim().isEmpty()) Clima.desligar(MainActivity.this);
                String r = nome.trim().isEmpty() ? "" : Clima.escolher(MainActivity.this, nome.trim());
                Avisos.marcar(MainActivity.this);
                main.post(() -> js("nativo.cidade(" + (r == null ? "null" : JSONObject.quote(r)) + ")"));
            }).start();
        }

        @JavascriptInterface
        public void liberarAniversarios() {
            main.post(() -> requestPermissions(new String[] {Manifest.permission.READ_CONTACTS}, 3));
        }

        @JavascriptInterface
        public void focar(int foco, int pausa, int ciclos) {
            if (foco >= 1 && foco <= 180 && pausa >= 1 && pausa <= 60 && ciclos >= 1 && ciclos <= 12) Avisos.focar(MainActivity.this, foco, pausa, ciclos);
        }

        @JavascriptInterface
        public void pararFoco() {
            Avisos.pararFoco(MainActivity.this);
        }

        @JavascriptInterface
        public void testarResumo() {
            Avisos.resumo(MainActivity.this);
        }

        @JavascriptInterface
        public void abrirAudio() {
            main.post(() -> startActivity(new Intent(MainActivity.this, AudioActivity.class)));
        }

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
                o.put("tocando", Musica.atual == null ? "" : Musica.atual.agora);
                for (String op : OPCOES) o.put(op, Apps.opcao(MainActivity.this, op));
                SharedPreferences p = Apps.prefs(MainActivity.this);
                for (String k : new String[] {"dormir_ini", "dormir_fim", "trabalho_ini", "trabalho_fim", "contatos", "palavras", "bomdia_hora", "resumo_hora", "cidade", "roteiro"}) o.put(k, p.getString(k, ""));
                o.put("ppm", p.getInt("roteiro_ppm", 130)).put("esquecidaMin", p.getInt("esquecida_min", 30))
                        .put("timer", new JSONObject().put("fim", p.getLong("timer_fim", 0)));
                o.put("noites", Agenda.ler(MainActivity.this, "noites"));
                o.put("sonoHoje", Dados.ler(MainActivity.this, "sono"));
                o.put("batimentos", new JSONObject(p.getString("batimentos", "{}")));
                o.put("aniversarios", tem(Manifest.permission.READ_CONTACTS));
                o.put("clima", Clima.ultimo(MainActivity.this));
                o.put("foco", new JSONObject().put("fim", p.getLong("foco_fim", 0)).put("trabalho", p.getBoolean("foco_trabalho", true))
                        .put("ciclo", p.getInt("foco_ciclo", 1)).put("ciclos", p.getInt("foco_ciclos", 4)));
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

        /** Todos os apps com icone na tela inicial que nao tem regra propria. */
        @JavascriptInterface
        public String outrosApps() {
            PackageManager g = getPackageManager();
            TreeMap<String, JSONObject> l = new TreeMap<>(Collator.getInstance(new Locale("pt", "BR")));
            try {
                for (ResolveInfo r : g.queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)) {
                    String k = r.activityInfo.packageName, nome = r.activityInfo.applicationInfo.loadLabel(g).toString();
                    if (k.equals(getPackageName()) || Apps.TODOS.containsKey(Apps.apelido(k))) continue;
                    l.put(nome + "\n" + k, new JSONObject().put("pacote", k).put("nome", nome).put("regra", "outro").put("ligado", Apps.ligado(MainActivity.this, k)));
                }
            } catch (JSONException e) {
                throw new IllegalStateException(e);
            }
            return new JSONArray(l.values()).toString();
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

        /** Poe de volta no relogio o clima de verdade, depois do teste dos desenhos. */
        @JavascriptInterface
        public void reenviarClima() {
            Clima.enviar(MainActivity.this);
        }

        /** Um aviso de cada tipo, com intervalo, para descobrir quais fazem este relogio vibrar. */
        @JavascriptInterface
        public void testarVibracao() {
            RelogioService s = RelogioService.atual;
            if (s == null) return;
            int[] tipos = {Quadros.AVISO, 19, 13, 14, 5};
            for (int i = 0; i < tipos.length; i++) {
                int t = tipos[i], n = i + 1;
                new Handler(Looper.getMainLooper()).postDelayed(() -> s.enviar(Quadros.notificacao(t, "TESTE " + n, "Vibrou? Anote o " + n + ".")), 10000L * i);
            }
        }

        @JavascriptInterface
        public void ligarApp(String pacote, boolean ligado) {
            if (Apps.TODOS.containsKey(pacote) || instalado(pacote)) Apps.prefs(MainActivity.this).edit().putBoolean("app_" + pacote, ligado).apply();
        }

        @JavascriptInterface
        public void ligarOpcao(String nome, boolean ligado) {
            if (!Arrays.asList(OPCOES).contains(nome)) return;
            Apps.prefs(MainActivity.this).edit().putBoolean("op_" + nome, ligado).apply();
            if (nome.equals("acharcelular")) RelogioService.revisar();
            if (nome.equals("bomdia") || nome.equals("resumo")) Avisos.marcar(MainActivity.this);
            if (nome.equals("semvalor")) WidgetProvider.desenhar(MainActivity.this);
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
        public boolean criarLembrete(String texto, String hora, int dias) {
            return Agenda.criar(MainActivity.this, texto, hora, dias);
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
                PackageManager g = getPackageManager();
                Set<String> vistos = new HashSet<>();
                if (acesso) for (ResolveInfo r : g.queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)) {
                    String k = r.activityInfo.packageName;
                    if (k.equals(getPackageName()) || !vistos.add(k)) continue;
                    Long ms = uso.get(k);
                    l.put(new JSONObject().put("pacote", k).put("nome", r.activityInfo.applicationInfo.loadLabel(g).toString())
                            .put("limite", Limites.limite(MainActivity.this, k)).put("uso", ms == null ? 0 : ms / 60000));
                }
                return new JSONObject().put("acesso", acesso).put("apps", l).toString();
            } catch (JSONException e) {
                throw new IllegalStateException(e);
            }
        }

        @JavascriptInterface
        public void definirLimite(String pacote, int minutos) {
            if (!instalado(pacote) || minutos < 0 || minutos > 1440) return;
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

        /** Camera frontal em modo video, com o texto passando no alto da tela. */
        @JavascriptInterface
        public void abrirRoteiro(String texto, int palavrasPorMinuto) {
            Apps.prefs(MainActivity.this).edit().putString("roteiro", texto).putInt("roteiro_ppm", Math.max(60, Math.min(250, palavrasPorMinuto))).commit();
            main.post(() -> startActivity(new Intent(MainActivity.this, CameraActivity.class).putExtra("roteiro", true)));
        }

        @JavascriptInterface
        public void contar(int minutos) {
            if (minutos >= 1 && minutos <= 180) Avisos.contar(MainActivity.this, minutos);
        }

        @JavascriptInterface
        public void pararTimer() {
            Avisos.pararTimer(MainActivity.this);
        }

        @JavascriptInterface
        public void esperaResposta(int minutos) {
            if (minutos >= 5 && minutos <= 240) Apps.prefs(MainActivity.this).edit().putInt("esquecida_min", minutos).apply();
        }

        /** O que o widget pediu para abrir. Vale uma vez. */
        @JavascriptInterface
        public String destino() {
            String d = destino;
            destino = "";
            return d;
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
