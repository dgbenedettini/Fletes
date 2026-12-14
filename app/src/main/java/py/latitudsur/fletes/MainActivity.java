package py.latitudsur.fletes;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.location.Location;
import android.location.LocationManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.Settings;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Pantalla unica de la app del chofer. Cambia segun el estado del viaje. */
public class MainActivity extends Activity {

    private static final int VERDE = Color.parseColor("#2FA06F");
    private static final int AZUL = Color.parseColor("#3B7DD8");
    private static final int GRIS = Color.parseColor("#4A505A");
    private static final int ROJO = Color.parseColor("#D64545");
    private static final int TEXTO = Color.parseColor("#1D222B");
    private static final int TEXTO2 = Color.parseColor("#5E6570");
    private static final int FONDO = Color.parseColor("#F2F4F7");
    private static final int REQ_PERMISOS = 7;

    private Store st;
    private Db db;
    private LinearLayout raiz;
    private final Handler h = new Handler(Looper.getMainLooper());
    private boolean buscando = false;
    private final SimpleDateFormat hora = new SimpleDateFormat("HH:mm", Locale.getDefault());
    private final SimpleDateFormat fechaHora = new SimpleDateFormat("dd/MM HH:mm", Locale.getDefault());

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        st = new Store(this);
        db = Db.get(this);
        TrackingService.crearCanal(this);
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(FONDO);
        sv.setFillViewport(true);
        raiz = new LinearLayout(this);
        raiz.setOrientation(LinearLayout.VERTICAL);
        int p = dp(18);
        raiz.setPadding(p, dp(28), p, dp(28));
        sv.addView(raiz, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        setContentView(sv);
        procesarLink(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        procesarLink(intent);
    }

    @Override
    protected void onResume() {
        super.onResume();
        // Si el viaje esta en curso (o hay algo por subir) el servicio tiene que estar andando
        if ((st.enCurso() && tienePermisoUbicacion()) || db.codigosPendientes().length > 0) {
            if (!TrackingService.corriendo) TrackingService.arrancar(this);
        }
        dibujar();
        h.removeCallbacks(refresco);
        h.postDelayed(refresco, 3000);
    }

    @Override
    protected void onPause() {
        super.onPause();
        h.removeCallbacks(refresco);
    }

    private final Runnable refresco = new Runnable() {
        @Override
        public void run() {
            if (st.enCurso() || Store.FINALIZADO.equals(st.estado())) dibujar();
            h.postDelayed(this, 3000);
        }
    };

    // ───────────────────────── Link del viaje ─────────────────────────

    private void procesarLink(Intent i) {
        Uri u = i != null ? i.getData() : null;
        if (u == null) return;
        String cod = u.getLastPathSegment();
        if (cod == null || cod.trim().isEmpty()) return;
        cod = cod.trim().toUpperCase(Locale.ROOT);
        if (st.enCurso() && !cod.equals(st.codigo())) {
            aviso("Primero finalizá el viaje que está en curso (#" + st.viaje().optString("numero") + ").");
            return;
        }
        if (cod.equals(st.codigo()) && !st.estado().isEmpty()) return; // ya cargado
        buscarViaje(cod);
    }

    private void buscarViaje(final String codigo) {
        if (buscando) return;
        if (!Net.hayInternet(this)) {
            aviso("Sin internet. Buscá el viaje cuando tengas señal (antes de salir).");
            return;
        }
        buscando = true;
        dibujar();
        new Thread(() -> {
            String error = null;
            JSONObject viaje = null;
            try {
                JSONObject req = new JSONObject();
                req.put("accion", "viaje");
                req.put("codigo", codigo);
                JSONObject r = Net.llamar(req);
                if (r.optBoolean("ok")) viaje = r.getJSONObject("viaje");
                else error = r.optString("error", "No se encontró el viaje");
            } catch (Exception e) {
                error = "No se pudo conectar. Probá de nuevo.";
            }
            final String err = error;
            final JSONObject v = viaje;
            h.post(() -> {
                buscando = false;
                if (v != null) {
                    if (st.enCurso()) {
                        aviso("Hay un viaje en curso. Finalizalo primero.");
                    } else {
                        st.cargarViaje(codigo, v);
                    }
                } else {
                    aviso(err);
                }
                dibujar();
            });
        }).start();
    }

    // ───────────────────────── Pantallas ─────────────────────────

    private void dibujar() {
        raiz.removeAllViews();
        titulo();
        String e = st.estado();
        if (Store.EN_CURSO.equals(e)) pantallaEnCurso();
        else if (Store.FINALIZADO.equals(e)) pantallaFinalizado();
        else if (Store.CARGADO.equals(e)) pantallaCargado();
        else pantallaSinViaje();
    }

    private void titulo() {
        TextView t = texto("LATITUD SUR · FLETES", 13, true, TEXTO2);
        t.setGravity(Gravity.CENTER);
        t.setLetterSpacing(0.08f);
        raiz.addView(t);
        espacio(10);
    }

    private void pantallaSinViaje() {
        raiz.addView(texto("Abrí el link del viaje que te mandaron por WhatsApp.", 18, true, TEXTO));
        espacio(6);
        raiz.addView(texto("O escribí el código del viaje:", 15, false, TEXTO2));
        espacio(8);
        final EditText cod = new EditText(this);
        cod.setHint("Ej: 0045-7KQ2");
        cod.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS);
        cod.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
        cod.setGravity(Gravity.CENTER);
        raiz.addView(cod);
        espacio(10);
        raiz.addView(boton(buscando ? "Buscando…" : "Buscar viaje", VERDE, v -> {
            String c = cod.getText().toString().trim().toUpperCase(Locale.ROOT);
            if (c.length() < 4) {
                aviso("Escribí el código completo.");
                return;
            }
            buscarViaje(c);
        }));
        espacio(22);
        tarjetaPermisos(false);
        estadoSubida();
    }

    private void pantallaCargado() {
        JSONObject v = st.viaje();
        raiz.addView(texto("Viaje #" + v.optString("numero"), 26, true, TEXTO));
        raiz.addView(texto(v.optString("fecha") + " · " + v.optString("fletero"), 15, false, TEXTO2));
        espacio(12);
        LinearLayout c = tarjeta();
        c.addView(texto("Paradas", 15, true, TEXTO));
        JSONArray ps = st.paradas();
        for (int i = 0; i < ps.length(); i++) {
            JSONObject p = ps.optJSONObject(i);
            c.addView(texto((i + 1) + ". " + p.optString("estancia") + " · " + p.optString("cliente")
                    + "\n    Rto " + p.optString("remito") + litros(p.optDouble("litros", 0)), 15, false, TEXTO));
        }
        if (v.optDouble("litros", 0) > 0) {
            espacioEn(c, 6);
            c.addView(texto("Total" + litros(v.optDouble("litros")), 15, true, TEXTO2));
        }
        raiz.addView(c);
        espacio(14);
        boolean listo = tarjetaPermisos(true);
        espacio(6);
        Button b = boton("▶  Iniciar viaje", VERDE, x -> iniciar());
        b.setEnabled(listo);
        b.setAlpha(listo ? 1f : 0.45f);
        raiz.addView(b);
        espacio(16);
        raiz.addView(botonChico("Este no es mi viaje", y -> confirmar("¿Borrar este viaje del celular?",
                "Vas a poder abrir otro link.", () -> {
                    st.olvidar();
                    dibujar();
                })));
    }

    private void pantallaEnCurso() {
        JSONObject v = st.viaje();
        LinearLayout est = new LinearLayout(this);
        est.setOrientation(LinearLayout.HORIZONTAL);
        est.setGravity(Gravity.CENTER_VERTICAL);
        View punto = new View(this);
        GradientDrawable gd = new GradientDrawable();
        gd.setShape(GradientDrawable.OVAL);
        gd.setColor(TrackingService.gpsActivo ? ROJO : Color.GRAY);
        punto.setBackground(gd);
        est.addView(punto, new LinearLayout.LayoutParams(dp(14), dp(14)));
        TextView te = texto("  " + (TrackingService.gpsActivo ? "Grabando" : "Esperando GPS…") + " · "
                + Math.round(st.km()) + " km", 18, true, TEXTO);
        est.addView(te);
        raiz.addView(est);
        espacio(4);
        raiz.addView(texto("Viaje #" + v.optString("numero") + " · salida " + hora.format(new Date(st.inicio())),
                14, false, TEXTO2));
        if (!gpsEncendido()) {
            espacio(8);
            raiz.addView(alerta("El GPS está apagado. Encendelo para que se grabe el recorrido.",
                    "Encender GPS", x -> startActivity(new Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))));
        }
        espacio(14);

        JSONObject desc = st.descargas();
        JSONArray ps = st.paradas();
        int proxima = -1;
        for (int i = 0; i < ps.length(); i++) if (!desc.has(String.valueOf(i + 1))) { proxima = i; break; }
        if (proxima >= 0) {
            raiz.addView(texto("Próxima parada", 14, false, TEXTO2));
            espacio(4);
            JSONObject p = ps.optJSONObject(proxima);
            final int n = proxima + 1;
            final String nombre = p.optString("estancia");
            raiz.addView(boton("⬇  Descargué en\n" + nombre, AZUL, x -> descargar(n, nombre)));
            // Si cambia el orden (camino inundado, etc.) puede marcar otra parada
            for (int i = proxima + 1; i < ps.length(); i++) {
                if (desc.has(String.valueOf(i + 1))) continue;
                JSONObject o = ps.optJSONObject(i);
                final int m = i + 1;
                final String nom = o.optString("estancia");
                espacio(6);
                raiz.addView(botonChico("Descargué en " + nom + " (fuera de orden)", x -> descargar(m, nom)));
            }
        } else {
            raiz.addView(texto("✓ Todas las paradas descargadas. Al volver, finalizá el viaje.", 16, true, VERDE));
        }
        if (desc.length() > 0) {
            espacio(12);
            LinearLayout c = tarjeta();
            c.addView(texto("Descargado", 14, true, TEXTO));
            for (int i = 0; i < ps.length(); i++) {
                String k = String.valueOf(i + 1);
                if (desc.has(k)) c.addView(texto("✓ " + ps.optJSONObject(i).optString("estancia") + " · "
                        + hora.format(new Date(desc.optLong(k))), 15, false, VERDE));
            }
            raiz.addView(c);
        }
        espacio(22);
        raiz.addView(boton("■  Finalizar viaje", GRIS, x -> finalizar()));
        espacio(14);
        estadoSubida();
        espacio(8);
        raiz.addView(texto("Podés bloquear el celular o usar otras apps: el recorrido se sigue grabando.",
                13, false, TEXTO2));
    }

    private void pantallaFinalizado() {
        JSONObject v = st.viaje();
        raiz.addView(texto("✓ Viaje #" + v.optString("numero") + " finalizado", 22, true, VERDE));
        espacio(6);
        raiz.addView(texto("Salida " + fechaHora.format(new Date(st.inicio())) + " · Llegada "
                + fechaHora.format(new Date(st.fin())) + "\n" + Math.round(st.km()) + " km grabados", 15, false, TEXTO2));
        espacio(14);
        estadoSubida();
        espacio(10);
        boolean pend = db.codigosPendientes().length > 0;
        if (pend) {
            raiz.addView(boton("Subir ahora", AZUL, x -> subirAhora()));
            espacio(10);
        }
        raiz.addView(boton("Cargar otro viaje", VERDE, x -> {
            st.olvidar();
            dibujar();
        }));
    }

    /** Tarjeta "Antes de salir": permisos necesarios. Devuelve true si se puede iniciar. */
    private boolean tarjetaPermisos(boolean paraIniciar) {
        boolean ubic = tienePermisoUbicacion();
        boolean notif = Build.VERSION.SDK_INT < 33
                || checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED;
        boolean bat = sinAhorroBateria();
        boolean gps = gpsEncendido();
        if (ubic && notif && bat && gps) {
            if (paraIniciar) raiz.addView(texto("✓ Celular listo para grabar el recorrido", 14, true, VERDE));
            return true;
        }
        LinearLayout c = tarjeta();
        c.addView(texto("Antes de salir (una sola vez)", 15, true, TEXTO));
        espacioEn(c, 6);
        c.addView(item(ubic, "Permiso de ubicación", "Dar permiso", x -> pedirPermisos()));
        c.addView(item(notif, "Permiso de avisos", "Dar permiso", x -> pedirPermisos()));
        c.addView(item(bat, "Sin ahorro de batería para esta app", "Configurar", x -> pedirBateria()));
        c.addView(item(gps, "GPS encendido", "Encender", x ->
                startActivity(new Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))));
        espacioEn(c, 6);
        c.addView(botonChico("En Xiaomi / Samsung / Motorola: abrir ajustes de la app", x -> abrirAjustesApp()));
        raiz.addView(c);
        return ubic && gps;
    }

    private void estadoSubida() {
        int pend = 0, ev = 0;
        for (String c : db.codigosPendientes()) {
            pend += db.contar(c, true);
            ev += db.eventosSinSubir(c);
        }
        String cod = st.codigo();
        int total = cod.isEmpty() ? 0 : db.contar(cod, false);
        String t;
        int color;
        if (pend == 0 && ev == 0) {
            if (total == 0 && !st.enCurso()) return;
            t = "✓ Todo subido" + (total > 0 ? " (" + total + " puntos)" : "");
            color = VERDE;
        } else {
            t = "⏳ " + pend + " puntos esperando señal para subir"
                    + (Net.hayInternet(this) ? "" : " · sin internet ahora");
            color = Color.parseColor("#B7791F");
        }
        raiz.addView(texto(t, 14, false, color));
        if (st.ultSubida() > 0) raiz.addView(texto("Última subida: " + fechaHora.format(new Date(st.ultSubida())),
                12, false, TEXTO2));
    }

    // ───────────────────────── Acciones ─────────────────────────

    private void iniciar() {
        if (!tienePermisoUbicacion()) {
            pedirPermisos();
            return;
        }
        if (!gpsEncendido()) {
            aviso("Encendé el GPS del celular.");
            startActivity(new Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS));
            return;
        }
        confirmar("¿Iniciar el viaje ahora?", "Se va a grabar el recorrido hasta que toques Finalizar.", () -> {
            long t = System.currentTimeMillis();
            Location l = ultimaUbicacion();
            st.iniciar(t);
            db.agregarEvento(st.codigo(), "inicio", 0, t, l != null ? l.getLatitude() : null,
                    l != null ? l.getLongitude() : null, 0);
            TrackingService.arrancar(this);
            dibujar();
        });
    }

    private void descargar(int parada, String nombre) {
        confirmar("¿Descargaste en " + nombre + "?", "Queda marcado este lugar y la hora.", () -> {
            long t = System.currentTimeMillis();
            Double lat = null, lon = null;
            Location l = ultimaUbicacion();
            if (l != null && (!st.hayUltimo() || l.getTime() > st.ultT())) {
                lat = l.getLatitude();
                lon = l.getLongitude();
            } else if (st.hayUltimo()) {
                lat = st.ultLat();
                lon = st.ultLon();
            }
            st.descargar(parada, t);
            db.agregarEvento(st.codigo(), "descarga", parada, t, lat, lon, st.km());
            TrackingService.arrancar(this);
            dibujar();
        });
    }

    private void finalizar() {
        int faltan = st.paradas().length() - st.descargas().length();
        String msg = faltan > 0 ? "Quedan " + faltan + " paradas sin marcar como descargadas. ¿Finalizar igual?"
                : "Tocá Finalizar recién cuando estés de vuelta.";
        confirmar("¿Finalizar el viaje?", msg, () -> {
            long t = System.currentTimeMillis();
            Double lat = st.hayUltimo() ? st.ultLat() : null;
            Double lon = st.hayUltimo() ? st.ultLon() : null;
            db.agregarEvento(st.codigo(), "fin", 0, t, lat, lon, st.km());
            st.finalizar(t);
            TrackingService.arrancar(this); // apaga el GPS y sigue solo para subir lo pendiente
            dibujar();
        });
    }

    private void subirAhora() {
        if (!Net.hayInternet(this)) {
            aviso("Sin internet ahora. Se sube solo cuando haya señal.");
            return;
        }
        aviso("Subiendo…");
        new Thread(() -> {
            boolean ok = Sync.subirTodo(this);
            h.post(() -> {
                aviso(ok ? "Todo subido ✓" : "No se pudo subir todo: " + st.ultError());
                dibujar();
            });
        }).start();
    }

    // ───────────────────────── Permisos ─────────────────────────

    private boolean tienePermisoUbicacion() {
        return checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }

    private void pedirPermisos() {
        if (Build.VERSION.SDK_INT >= 33) {
            requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.POST_NOTIFICATIONS}, REQ_PERMISOS);
        } else {
            requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION}, REQ_PERMISOS);
        }
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] res) {
        super.onRequestPermissionsResult(code, perms, res);
        if (code == REQ_PERMISOS && !tienePermisoUbicacion()) {
            aviso("Sin permiso de ubicación no se puede grabar el viaje. Si no aparece el pedido, "
                    + "dalo en Ajustes > Apps > Latitud Sur Fletes > Permisos.");
        }
        dibujar();
    }

    private boolean sinAhorroBateria() {
        PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
        return pm == null || pm.isIgnoringBatteryOptimizations(getPackageName());
    }

    private void pedirBateria() {
        try {
            Intent i = new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS);
            i.setData(Uri.parse("package:" + getPackageName()));
            startActivity(i);
        } catch (Exception e) {
            abrirAjustesApp();
        }
    }

    private void abrirAjustesApp() {
        Intent i = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
        i.setData(Uri.parse("package:" + getPackageName()));
        startActivity(i);
    }

    private boolean gpsEncendido() {
        LocationManager lm = (LocationManager) getSystemService(LOCATION_SERVICE);
        return lm != null && lm.isProviderEnabled(LocationManager.GPS_PROVIDER);
    }

    private Location ultimaUbicacion() {
        if (!tienePermisoUbicacion()) return null;
        try {
            LocationManager lm = (LocationManager) getSystemService(LOCATION_SERVICE);
            return lm.getLastKnownLocation(LocationManager.GPS_PROVIDER);
        } catch (Exception e) {
            return null;
        }
    }

    // ───────────────────────── Ayudas de pantalla ─────────────────────────

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private TextView texto(String s, int sp, boolean negrita, int color) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        if (negrita) t.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        t.setLineSpacing(0, 1.15f);
        return t;
    }

    private Button boton(String s, int color, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(s);
        b.setAllCaps(false);
        b.setTextColor(Color.WHITE);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        b.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(16));
        b.setBackground(g);
        b.setPadding(dp(12), dp(18), dp(12), dp(18));
        b.setOnClickListener(l);
        b.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return b;
    }

    private Button botonChico(String s, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(s);
        b.setAllCaps(false);
        b.setTextColor(AZUL);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        GradientDrawable g = new GradientDrawable();
        g.setColor(Color.WHITE);
        g.setStroke(dp(1), Color.parseColor("#C9CED6"));
        g.setCornerRadius(dp(12));
        b.setBackground(g);
        b.setOnClickListener(l);
        b.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return b;
    }

    private LinearLayout tarjeta() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable g = new GradientDrawable();
        g.setColor(Color.WHITE);
        g.setStroke(dp(1), Color.parseColor("#DDE1E7"));
        g.setCornerRadius(dp(14));
        c.setBackground(g);
        c.setPadding(dp(14), dp(12), dp(14), dp(12));
        return c;
    }

    private View item(boolean ok, String nombre, String accion, View.OnClickListener l) {
        LinearLayout f = new LinearLayout(this);
        f.setOrientation(LinearLayout.HORIZONTAL);
        f.setGravity(Gravity.CENTER_VERTICAL);
        f.setPadding(0, dp(4), 0, dp(4));
        TextView t = texto((ok ? "✓ " : "✗ ") + nombre, 15, false, ok ? VERDE : ROJO);
        f.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        if (!ok) {
            Button b = new Button(this);
            b.setText(accion);
            b.setAllCaps(false);
            b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
            b.setOnClickListener(l);
            f.addView(b);
        }
        return f;
    }

    private View alerta(String msg, String accion, View.OnClickListener l) {
        LinearLayout c = tarjeta();
        c.addView(texto(msg, 15, true, ROJO));
        Button b = new Button(this);
        b.setText(accion);
        b.setAllCaps(false);
        b.setOnClickListener(l);
        c.addView(b);
        return c;
    }

    private void espacio(int d) {
        View v = new View(this);
        raiz.addView(v, new LinearLayout.LayoutParams(1, dp(d)));
    }

    private void espacioEn(LinearLayout c, int d) {
        View v = new View(this);
        c.addView(v, new LinearLayout.LayoutParams(1, dp(d)));
    }

    private static String litros(double l) {
        if (l <= 0) return "";
        return " · " + String.format(Locale.GERMANY, "%,.0f", l) + " L";
    }

    private void aviso(String s) {
        Toast.makeText(this, s, Toast.LENGTH_LONG).show();
    }

    private void confirmar(String titulo, String msg, Runnable si) {
        new AlertDialog.Builder(this)
                .setTitle(titulo)
                .setMessage(msg)
                .setPositiveButton("Sí", (d, w) -> si.run())
                .setNegativeButton("No", null)
                .show();
    }
}
