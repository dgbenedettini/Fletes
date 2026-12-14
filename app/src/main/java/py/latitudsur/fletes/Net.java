package py.latitudsur.fletes;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/** Llamadas al Apps Script. */
final class Net {
    private Net() {}

    static boolean hayInternet(Context c) {
        ConnectivityManager cm = (ConnectivityManager) c.getSystemService(Context.CONNECTIVITY_SERVICE);
        if (cm == null) return false;
        Network n = cm.getActiveNetwork();
        if (n == null) return false;
        NetworkCapabilities nc = cm.getNetworkCapabilities(n);
        return nc != null && nc.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET);
    }

    /**
     * POST al Apps Script. Google responde con una redireccion (302) a la respuesta real,
     * que se lee con GET. Se maneja a mano para que funcione igual en todas las versiones de Android.
     */
    static JSONObject llamar(JSONObject cuerpo) throws IOException {
        if (Config.URL_SERVIDOR.startsWith("__")) throw new IOException("App sin servidor configurado");
        HttpURLConnection con = (HttpURLConnection) new URL(Config.URL_SERVIDOR).openConnection();
        con.setInstanceFollowRedirects(false);
        con.setConnectTimeout(20_000);
        con.setReadTimeout(45_000);
        con.setDoOutput(true);
        con.setRequestMethod("POST");
        con.setRequestProperty("Content-Type", "text/plain;charset=utf-8");
        byte[] datos = cuerpo.toString().getBytes(StandardCharsets.UTF_8);
        con.setFixedLengthStreamingMode(datos.length);
        try (OutputStream os = con.getOutputStream()) {
            os.write(datos);
        }
        int cod = con.getResponseCode();
        String texto;
        if (cod >= 300 && cod < 400) {
            String destino = con.getHeaderField("Location");
            con.disconnect();
            if (destino == null) throw new IOException("Redireccion sin destino");
            HttpURLConnection g = (HttpURLConnection) new URL(destino).openConnection();
            g.setConnectTimeout(20_000);
            g.setReadTimeout(45_000);
            try {
                if (g.getResponseCode() != 200) throw new IOException("Servidor respondio " + g.getResponseCode());
                texto = leer(g.getInputStream());
            } finally {
                g.disconnect();
            }
        } else if (cod == 200) {
            try {
                texto = leer(con.getInputStream());
            } finally {
                con.disconnect();
            }
        } else {
            con.disconnect();
            throw new IOException("Servidor respondio " + cod);
        }
        try {
            return new JSONObject(texto);
        } catch (Exception e) {
            throw new IOException("Respuesta no valida del servidor");
        }
    }

    private static String leer(InputStream in) throws IOException {
        try (InputStream i = in) {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = i.read(buf)) > 0) b.write(buf, 0, n);
            return b.toString("UTF-8");
        }
    }
}
