package br.com.blendon.relogio;

import android.content.Context;
import android.content.SharedPreferences;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Previsao do Open-Meteo para a cidade escolhida. So manda a posicao da cidade, nada do dono. Nao usa GPS. */
final class Clima {
    private static final long VALIDADE = 3 * 60 * 60 * 1000;
    private static volatile boolean buscando;

    private Clima() {}

    static boolean ligado(Context c) {
        return Apps.prefs(c).contains("cidade");
    }

    private static String baixar(String endereco) throws IOException {
        HttpURLConnection h = (HttpURLConnection) new URL(endereco).openConnection();
        h.setConnectTimeout(8000);
        h.setReadTimeout(8000);
        try (InputStream i = h.getInputStream()) {
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            byte[] b = new byte[4096];
            for (int n; (n = i.read(b)) > 0 && o.size() < 200000; ) o.write(b, 0, n);
            return o.toString("UTF-8");
        } finally {
            h.disconnect();
        }
    }

    /** Chamar fora da linha principal. Devolve o nome da cidade achada, ou null. */
    static String escolher(Context c, String nome) {
        try {
            JSONArray r = new JSONObject(baixar("https://geocoding-api.open-meteo.com/v1/search?count=1&language=pt&countryCode=BR&format=json&name="
                    + URLEncoder.encode(nome, "UTF-8"))).optJSONArray("results");
            if (r == null || r.length() == 0) return null;
            JSONObject o = r.getJSONObject(0);
            String cidade = o.getString("name") + (o.has("admin1") ? ", " + o.getString("admin1") : "");
            Apps.prefs(c).edit().putString("cidade", cidade).putString("posicao", "latitude=" + o.getDouble("latitude") + "&longitude=" + o.getDouble("longitude"))
                    .remove("clima").remove("clima_quando").commit();
            return buscar(c) ? cidade : null;
        } catch (IOException | JSONException e) {
            return null;
        }
    }

    static void desligar(Context c) {
        Apps.prefs(c).edit().remove("cidade").remove("posicao").remove("clima").remove("clima_quando").apply();
    }

    private static boolean buscar(Context c) {
        SharedPreferences p = Apps.prefs(c);
        try {
            JSONObject o = new JSONObject(baixar("https://api.open-meteo.com/v1/forecast?" + p.getString("posicao", "")
                    + "&current=temperature_2m,weather_code,cloud_cover_low,cloud_cover_mid&daily=temperature_2m_max,temperature_2m_min,precipitation_probability_max&forecast_days=1&timezone=auto"));
            JSONObject a = o.getJSONObject("current"), d = o.getJSONObject("daily");
            JSONObject r = new JSONObject().put("graus", Math.round(a.getDouble("temperature_2m"))).put("codigo", Contas.ceu(a.getInt("weather_code"), Math.max(a.optInt("cloud_cover_low", 100), a.optInt("cloud_cover_mid", 100))))
                    .put("max", Math.round(d.getJSONArray("temperature_2m_max").getDouble(0))).put("min", Math.round(d.getJSONArray("temperature_2m_min").getDouble(0)))
                    .put("chuva", d.getJSONArray("precipitation_probability_max").optInt(0, 0)).put("dia", d.getJSONArray("time").getString(0));
            p.edit().putString("clima", r.toString()).putLong("clima_quando", System.currentTimeMillis()).commit();
            enviar(c);
            WidgetProvider.desenhar(c);
            return true;
        } catch (IOException | JSONException e) {
            return false;
        }
    }

    /** Busca so se o ultimo tem mais de 3 horas. Chamar fora da linha principal. */
    static void atualizar(Context c) {
        if (!ligado(c) || buscando || System.currentTimeMillis() - Apps.prefs(c).getLong("clima_quando", 0) < VALIDADE) return;
        buscando = true;
        try {
            buscar(c);
        } finally {
            buscando = false;
        }
    }

    static JSONObject ultimo(Context c) {
        try {
            return new JSONObject(Apps.prefs(c).getString("clima", ""));
        } catch (JSONException e) {
            return null;
        }
    }

    static void enviar(Context c) {
        JSONObject o = ultimo(c);
        RelogioService s = RelogioService.atual;
        if (o != null && s != null && System.currentTimeMillis() - Apps.prefs(c).getLong("clima_quando", 0) < 2 * VALIDADE)
            s.enviar(Quadros.montar(0x53, Quadros.GRAVAR, new byte[] {(byte) Contas.icone(o.optInt("codigo")), (byte) o.optInt("graus")}));
    }
}
