package py.latitudsur.fletes;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Servicio en primer plano: graba el GPS mientras el viaje esta en curso, aunque el celular
 * este bloqueado o el chofer use otras apps. Muestra un aviso fijo mientras dure el viaje.
 * Cuando el viaje termina, sigue vivo solo hasta subir lo pendiente.
 */
public class TrackingService extends Service implements LocationListener {

    static final String CANAL = "viaje";
    static final int NOTIF_ID = 42;
    static volatile boolean corriendo = false;
    static volatile boolean gpsActivo = false;

    private LocationManager lm;
    private PowerManager.WakeLock wl;
    private final Handler h = new Handler(Looper.getMainLooper());
    private final ExecutorService fondo = Executors.newSingleThreadExecutor();
    private volatile boolean subiendo = false;
    private Store st;
    private Db db;

    /** Arranca (o despierta) el servicio. */
    static void arrancar(Context c) {
        Intent i = new Intent(c, TrackingService.class);
        if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i);
        else c.startService(i);
    }

    @Override
    public void onCreate() {
        super.onCreate();
        st = new Store(this);
        db = Db.get(this);
        lm = (LocationManager) getSystemService(LOCATION_SERVICE);
        crearCanal(this);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        corriendo = true;
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(NOTIF_ID, notificacion(),
                        st.enCurso() ? ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
                                : ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
            } else {
                startForeground(NOTIF_ID, notificacion());
            }
        } catch (Exception e) {
            // Android no deja arrancar (por ejemplo, sin permiso de ubicacion): se avisa desde la app
            corriendo = false;
            stopSelf();
            return START_NOT_STICKY;
        }
        if (st.enCurso()) encenderGps();
        else apagarGps();
        h.removeCallbacks(ciclo);
        h.post(ciclo);
        return START_STICKY;
    }

    private final Runnable ciclo = new Runnable() {
        @Override
        public void run() {
            long ahora = System.currentTimeMillis();
            // Si el chofer se olvida de finalizar, se corta solo
            if (st.enCurso() && st.inicio() > 0 && ahora - st.inicio() > Config.VIAJE_MAX_MS) {
                db.agregarEvento(st.codigo(), "fin_auto", 0, ahora, st.hayUltimo() ? st.ultLat() : null,
                        st.hayUltimo() ? st.ultLon() : null, st.km());
                st.finalizar(ahora);
                apagarGps();
            }
            subir();
            actualizarAviso();
            // Viaje terminado: se apaga cuando no queda nada por subir (o despues de 3 dias)
            if (!st.enCurso() && !subiendo) {
                boolean pendiente = db.codigosPendientes().length > 0;
                boolean vencido = st.fin() > 0 && ahora - st.fin() > Config.SUBIDA_MAX_MS;
                if (!pendiente || vencido) {
                    detener();
                    return;
                }
            }
            h.postDelayed(this, Config.SUBIDA_INTERVALO_MS);
        }
    };

    /** Sube en segundo plano (sin trabar el GPS). */
    void subir() {
        if (subiendo || !Net.hayInternet(this)) return;
        subiendo = true;
        fondo.execute(() -> {
            try {
                Sync.subirTodo(TrackingService.this);
            } finally {
                subiendo = false;
                h.post(this::actualizarAviso);
            }
        });
    }

    private void encenderGps() {
        if (gpsActivo) return;
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) return;
        try {
            lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, Config.GPS_INTERVALO_MS,
                    Config.GPS_DISTANCIA_M, this, Looper.getMainLooper());
            gpsActivo = true;
        } catch (Exception e) {
            gpsActivo = false;
        }
        if (wl == null) {
            PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
            wl = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "fletes:gps");
            wl.setReferenceCounted(false);
        }
        wl.acquire(Config.VIAJE_MAX_MS + 3600_000L);
    }

    private void apagarGps() {
        try {
            lm.removeUpdates(this);
        } catch (Exception ignored) {
        }
        gpsActivo = false;
        if (wl != null && wl.isHeld()) wl.release();
    }

    private void detener() {
        apagarGps();
        h.removeCallbacks(ciclo);
        corriendo = false;
        if (Build.VERSION.SDK_INT >= 24) stopForeground(STOP_FOREGROUND_REMOVE);
        stopSelf();
    }

    @Override
    public void onLocationChanged(Location loc) {
        if (!st.enCurso()) return;
        if (loc.hasAccuracy() && loc.getAccuracy() > Config.PRECISION_MAX_M) return;
        long t = loc.getTime() > 0 ? loc.getTime() : System.currentTimeMillis();
        double km = st.km();
        if (st.hayUltimo()) {
            float[] d = new float[1];
            Location.distanceBetween(st.ultLat(), st.ultLon(), loc.getLatitude(), loc.getLongitude(), d);
            // Se suma solo si se movio mas que el error del GPS (evita sumar km estando parado)
            float umbral = Math.max(10f, loc.hasAccuracy() ? loc.getAccuracy() : 10f);
            if (d[0] < umbral) return;
            km += d[0] / 1000.0;
        }
        db.agregarPunto(st.codigo(), t, loc.getLatitude(), loc.getLongitude(),
                loc.hasAccuracy() ? loc.getAccuracy() : 0f, loc.hasSpeed() ? loc.getSpeed() : 0f);
        st.punto(loc.getLatitude(), loc.getLongitude(), t, km);
        actualizarAviso();
    }

    @Override
    public void onProviderEnabled(String provider) {
        actualizarAviso();
    }

    @Override
    public void onProviderDisabled(String provider) {
        actualizarAviso();
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onStatusChanged(String provider, int status, Bundle extras) {
    }

    private void actualizarAviso() {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm != null && corriendo) nm.notify(NOTIF_ID, notificacion());
    }

    private Notification notificacion() {
        String titulo, texto;
        String cod = st.codigo();
        int total = cod.isEmpty() ? 0 : db.contar(cod, false);
        int pend = 0;
        for (String c : db.codigosPendientes()) pend += db.contar(c, true);
        String nro = st.viaje().optString("numero", cod);
        if (st.enCurso()) {
            boolean gpsOn = lm.isProviderEnabled(LocationManager.GPS_PROVIDER);
            titulo = "Viaje #" + nro + " en curso" + (gpsOn ? "" : " · ¡GPS APAGADO!");
            texto = "Grabando recorrido · " + Math.round(st.km()) + " km · " + total + " puntos"
                    + (pend > 0 ? " (" + pend + " esperando señal)" : " · todo subido");
        } else {
            titulo = "Viaje #" + nro + " finalizado";
            texto = pend > 0 ? "Subiendo recorrido · faltan " + pend + " puntos (se suben solos cuando haya señal)"
                    : "Recorrido subido";
        }
        Intent abrir = new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent pi = PendingIntent.getActivity(this, 0, abrir,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, CANAL) : new Notification.Builder(this);
        b.setSmallIcon(android.R.drawable.ic_menu_mylocation)
                .setContentTitle(titulo)
                .setContentText(texto)
                .setStyle(new Notification.BigTextStyle().bigText(texto))
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setContentIntent(pi);
        if (Build.VERSION.SDK_INT >= 31) b.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE);
        return b.build();
    }

    static void crearCanal(Context c) {
        if (Build.VERSION.SDK_INT < 26) return;
        NotificationManager nm = (NotificationManager) c.getSystemService(NOTIFICATION_SERVICE);
        if (nm == null || nm.getNotificationChannel(CANAL) != null) return;
        NotificationChannel ch = new NotificationChannel(CANAL, "Viaje en curso", NotificationManager.IMPORTANCE_LOW);
        ch.setDescription("Aviso fijo mientras se graba el recorrido del flete");
        ch.setShowBadge(false);
        nm.createNotificationChannel(ch);
    }

    @Override
    public void onDestroy() {
        apagarGps();
        h.removeCallbacks(ciclo);
        corriendo = false;
        fondo.shutdown();
        super.onDestroy();
    }

    @Override
    public void onTaskRemoved(Intent rootIntent) {
        // El chofer "barrio" la app de recientes: el servicio sigue (no se detiene)
        super.onTaskRemoved(rootIntent);
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
