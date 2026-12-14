package py.latitudsur.fletes;

import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

/**
 * Si el celular se reinicia en medio de un viaje: intenta seguir grabando.
 * Las versiones nuevas de Android no siempre lo permiten; en ese caso avisa al chofer
 * para que abra la app con un toque.
 */
public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent intent) {
        if (!Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction())) return;
        Store st = new Store(c);
        boolean pendiente = Db.get(c).codigosPendientes().length > 0;
        if (!st.enCurso() && !pendiente) return;
        try {
            TrackingService.arrancar(c);
        } catch (Exception ignored) {
        }
        if (st.enCurso()) avisar(c);
    }

    private static void avisar(Context c) {
        TrackingService.crearCanal(c);
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;
        PendingIntent pi = PendingIntent.getActivity(c, 1, new Intent(c, MainActivity.class),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(c, TrackingService.CANAL) : new Notification.Builder(c);
        b.setSmallIcon(android.R.drawable.ic_dialog_alert)
                .setContentTitle("Viaje en curso")
                .setContentText("El celular se reinició. Tocá acá para seguir grabando el recorrido.")
                .setAutoCancel(true)
                .setContentIntent(pi);
        nm.notify(43, b.build());
    }
}
