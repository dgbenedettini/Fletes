package py.latitudsur.fletes;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Sube al servidor todo lo pendiente (eventos y puntos), en orden y en lotes chicos.
 * Lo que no se pudo subir queda en el celular y se reintenta despues.
 */
final class Sync {
    private Sync() {}

    private static final Object CANDADO = new Object();

    /** @return true si quedo todo subido */
    static boolean subirTodo(Context c) {
        synchronized (CANDADO) {
            Db db = Db.get(c);
            Store st = new Store(c);
            if (!Net.hayInternet(c)) return db.codigosPendientes().length == 0;
            try {
                for (String codigo : db.codigosPendientes()) {
                    subirEventos(db, codigo);
                    for (int vueltas = 0; vueltas < 200; vueltas++) {
                        JSONArray lote = db.puntosPendientes(codigo, Config.PUNTOS_POR_ENVIO);
                        if (lote.length() == 0) break;
                        JSONObject req = new JSONObject();
                        req.put("accion", "puntos");
                        req.put("codigo", codigo);
                        req.put("p", lote);
                        JSONObject r = Net.llamar(req);
                        if (!r.optBoolean("ok")) throw new Exception(r.optString("error", "error del servidor"));
                        long hasta = lote.getJSONArray(lote.length() - 1).getLong(0);
                        db.marcarPuntos(codigo, hasta);
                    }
                    // eventos que se hayan agregado mientras se subian puntos
                    subirEventos(db, codigo);
                }
                st.subida(System.currentTimeMillis(), null);
                db.limpiarSubidos(System.currentTimeMillis() - 30L * 24 * 3600_000L);
                return db.codigosPendientes().length == 0;
            } catch (Exception e) {
                st.subida(System.currentTimeMillis(), e.getMessage() == null ? e.toString() : e.getMessage());
                return false;
            }
        }
    }

    private static void subirEventos(Db db, String codigo) throws Exception {
        JSONArray ev = db.eventosPendientes(codigo);
        if (ev.length() == 0) return;
        JSONObject req = new JSONObject();
        req.put("accion", "eventos");
        req.put("codigo", codigo);
        req.put("eventos", ev);
        JSONObject r = Net.llamar(req);
        if (!r.optBoolean("ok")) throw new Exception(r.optString("error", "error del servidor"));
        db.marcarEventos(codigo, ev.getJSONObject(ev.length() - 1).getLong("id"));
    }
}
