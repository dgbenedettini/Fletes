package py.latitudsur.fletes;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Base local del celular. Todo lo que graba el GPS queda aca hasta que se sube.
 * Si no hay señal no se pierde nada: se marca "enviado" recien cuando el servidor confirma.
 */
final class Db extends SQLiteOpenHelper {

    private static Db instancia;

    static synchronized Db get(Context c) {
        if (instancia == null) instancia = new Db(c.getApplicationContext());
        return instancia;
    }

    private Db(Context c) {
        super(c, "fletes.db", null, 1);
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE puntos (id INTEGER PRIMARY KEY AUTOINCREMENT, codigo TEXT NOT NULL,"
                + " t INTEGER NOT NULL, lat REAL NOT NULL, lon REAL NOT NULL, acc REAL, vel REAL,"
                + " enviado INTEGER NOT NULL DEFAULT 0)");
        db.execSQL("CREATE INDEX ix_puntos ON puntos (codigo, enviado, id)");
        db.execSQL("CREATE TABLE eventos (id INTEGER PRIMARY KEY AUTOINCREMENT, codigo TEXT NOT NULL,"
                + " tipo TEXT NOT NULL, parada INTEGER, t INTEGER NOT NULL, lat REAL, lon REAL, km REAL,"
                + " enviado INTEGER NOT NULL DEFAULT 0)");
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldV, int newV) {
        // version 1: sin cambios todavia
    }

    long agregarPunto(String codigo, long t, double lat, double lon, float acc, float vel) {
        ContentValues v = new ContentValues();
        v.put("codigo", codigo);
        v.put("t", t);
        v.put("lat", lat);
        v.put("lon", lon);
        v.put("acc", acc);
        v.put("vel", vel);
        return getWritableDatabase().insert("puntos", null, v);
    }

    long agregarEvento(String codigo, String tipo, int parada, long t, Double lat, Double lon, double km) {
        ContentValues v = new ContentValues();
        v.put("codigo", codigo);
        v.put("tipo", tipo);
        v.put("parada", parada);
        v.put("t", t);
        if (lat != null) v.put("lat", lat);
        if (lon != null) v.put("lon", lon);
        v.put("km", km);
        return getWritableDatabase().insert("eventos", null, v);
    }

    /** Codigos de viaje que tienen algo sin subir. */
    String[] codigosPendientes() {
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT codigo FROM puntos WHERE enviado=0 UNION SELECT codigo FROM eventos WHERE enviado=0", null);
        try {
            String[] out = new String[c.getCount()];
            int i = 0;
            while (c.moveToNext()) out[i++] = c.getString(0);
            return out;
        } finally {
            c.close();
        }
    }

    /** Eventos sin subir de un viaje: [{id,tipo,parada,t,lat,lon,km}] */
    JSONArray eventosPendientes(String codigo) throws JSONException {
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT id,tipo,parada,t,lat,lon,km FROM eventos WHERE codigo=? AND enviado=0 ORDER BY id",
                new String[]{codigo});
        JSONArray a = new JSONArray();
        try {
            while (c.moveToNext()) {
                JSONObject o = new JSONObject();
                o.put("id", c.getLong(0));
                o.put("tipo", c.getString(1));
                o.put("parada", c.getInt(2));
                o.put("t", c.getLong(3) / 1000L);
                if (!c.isNull(4)) o.put("lat", redondear(c.getDouble(4)));
                if (!c.isNull(5)) o.put("lon", redondear(c.getDouble(5)));
                o.put("km", Math.round(c.getDouble(6) * 10.0) / 10.0);
                a.put(o);
            }
        } finally {
            c.close();
        }
        return a;
    }

    void marcarEventos(String codigo, long hastaId) {
        ContentValues v = new ContentValues();
        v.put("enviado", 1);
        getWritableDatabase().update("eventos", v, "codigo=? AND id<=?",
                new String[]{codigo, String.valueOf(hastaId)});
    }

    /** Proximo lote de puntos sin subir: [[id, t(seg), lat, lon, precision, velocidad km/h], ...] */
    JSONArray puntosPendientes(String codigo, int limite) throws JSONException {
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT id,t,lat,lon,acc,vel FROM puntos WHERE codigo=? AND enviado=0 ORDER BY id LIMIT " + limite,
                new String[]{codigo});
        JSONArray a = new JSONArray();
        try {
            while (c.moveToNext()) {
                JSONArray p = new JSONArray();
                p.put(c.getLong(0));
                p.put(c.getLong(1) / 1000L);
                p.put(redondear(c.getDouble(2)));
                p.put(redondear(c.getDouble(3)));
                p.put(Math.round(c.getDouble(4)));
                p.put(Math.round(c.getDouble(5) * 3.6));
                a.put(p);
            }
        } finally {
            c.close();
        }
        return a;
    }

    void marcarPuntos(String codigo, long hastaId) {
        ContentValues v = new ContentValues();
        v.put("enviado", 1);
        getWritableDatabase().update("puntos", v, "codigo=? AND id<=?",
                new String[]{codigo, String.valueOf(hastaId)});
    }

    int contar(String codigo, boolean soloPendientes) {
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT COUNT(*) FROM puntos WHERE codigo=?" + (soloPendientes ? " AND enviado=0" : ""),
                new String[]{codigo});
        try {
            return c.moveToFirst() ? c.getInt(0) : 0;
        } finally {
            c.close();
        }
    }

    int eventosSinSubir(String codigo) {
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT COUNT(*) FROM eventos WHERE codigo=? AND enviado=0", new String[]{codigo});
        try {
            return c.moveToFirst() ? c.getInt(0) : 0;
        } finally {
            c.close();
        }
    }

    /** Borra lo ya subido de viajes viejos para no llenar el celular. */
    void limpiarSubidos(long antesDe) {
        getWritableDatabase().delete("puntos", "enviado=1 AND t<?", new String[]{String.valueOf(antesDe)});
        getWritableDatabase().delete("eventos", "enviado=1 AND t<?", new String[]{String.valueOf(antesDe)});
    }

    private static double redondear(double v) {
        return Math.round(v * 1e6) / 1e6;
    }
}
