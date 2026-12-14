package py.latitudsur.fletes;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

/** Estado del viaje actual (sobrevive a cerrar la app o reiniciar el celular). */
final class Store {

    static final String CARGADO = "cargado";
    static final String EN_CURSO = "en_curso";
    static final String FINALIZADO = "finalizado";

    private final SharedPreferences p;

    Store(Context c) {
        p = c.getApplicationContext().getSharedPreferences("viaje", Context.MODE_PRIVATE);
    }

    String codigo() { return p.getString("codigo", ""); }
    String estado() { return p.getString("estado", ""); }
    long inicio() { return p.getLong("inicio", 0); }
    long fin() { return p.getLong("fin", 0); }
    /** Paradas ya descargadas: {"1": t_ms, "3": t_ms} (numero de parada -> hora) */
    JSONObject descargas() {
        try {
            return new JSONObject(p.getString("descargas", "{}"));
        } catch (Exception e) {
            return new JSONObject();
        }
    }
    double km() { return Double.longBitsToDouble(p.getLong("km", 0)); }
    boolean hayUltimo() { return p.contains("ultLat"); }
    double ultLat() { return Double.longBitsToDouble(p.getLong("ultLat", 0)); }
    double ultLon() { return Double.longBitsToDouble(p.getLong("ultLon", 0)); }
    long ultT() { return p.getLong("ultT", 0); }
    long ultSubida() { return p.getLong("ultSubida", 0); }
    String ultError() { return p.getString("ultError", ""); }

    JSONObject viaje() {
        try {
            return new JSONObject(p.getString("viaje", "{}"));
        } catch (Exception e) {
            return new JSONObject();
        }
    }

    JSONArray paradas() {
        JSONArray a = viaje().optJSONArray("paradas");
        return a != null ? a : new JSONArray();
    }

    boolean enCurso() { return EN_CURSO.equals(estado()); }

    void cargarViaje(String codigo, JSONObject viaje) {
        p.edit().clear()
                .putString("codigo", codigo)
                .putString("viaje", viaje.toString())
                .putString("estado", CARGADO)
                .apply();
    }

    void iniciar(long t) {
        p.edit().putString("estado", EN_CURSO).putLong("inicio", t).putString("descargas", "{}")
                .putLong("km", Double.doubleToRawLongBits(0)).commit();
    }

    void descargar(int parada, long t) {
        JSONObject d = descargas();
        try {
            d.put(String.valueOf(parada), t);
        } catch (Exception ignored) {
        }
        p.edit().putString("descargas", d.toString()).commit();
    }

    void finalizar(long t) {
        p.edit().putString("estado", FINALIZADO).putLong("fin", t).commit();
    }

    void punto(double lat, double lon, long t, double kmTotal) {
        p.edit().putLong("ultLat", Double.doubleToRawLongBits(lat))
                .putLong("ultLon", Double.doubleToRawLongBits(lon))
                .putLong("ultT", t)
                .putLong("km", Double.doubleToRawLongBits(kmTotal))
                .apply();
    }

    void subida(long t, String error) {
        SharedPreferences.Editor e = p.edit().putString("ultError", error == null ? "" : error);
        if (error == null) e.putLong("ultSubida", t);
        e.apply();
    }

    void olvidar() {
        p.edit().clear().apply();
    }
}
