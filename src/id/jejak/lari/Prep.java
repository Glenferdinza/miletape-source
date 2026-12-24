package id.jejak.lari;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.location.GnssStatus;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.SystemClock;
import android.os.VibrationEffect;
import android.os.Vibrator;

/**
 * Menyiapkan GPS sebelum lari, tetap jalan walau layar mati atau HP di kantong.
 * Berhenti sendiri begitu posisi akurat didapat (data orbit sudah tersimpan, jadi lari berikutnya cepat dapat GPS),
 * atau setelah 10 menit. Kalau lari dimulai, RunService mengambil alih GPS dulu baru ini dilepas.
 */
public final class Prep extends Service implements LocationListener {
    static Prep live;
    static final long MAX_MS = 10 * 60000L;
    static final float GOOD = 20f;            // meter, akurasi yang dianggap siap

    final Sky sky = new Sky();
    private LocationManager lm;
    private NotificationManager nm;
    private GnssStatus.Callback cb;
    private final Handler h = new Handler(Looper.getMainLooper());
    long from;
    private String shown;

    static void begin(Context c) { c.startForegroundService(new Intent(c, Prep.class)); }

    /** Dipanggil RunService setelah GPS-nya sendiri menyala. */
    static void handOff() { if (live != null) live.finish(null); }

    @Override public IBinder onBind(Intent i) { return null; }

    @Override public int onStartCommand(Intent i, int flags, int startId) {
        nm = getSystemService(NotificationManager.class);
        if (i != null && "stop".equals(i.getAction())) { if (live != null) finish(null); else stopSelf(); return START_NOT_STICKY; }
        if (live != null) return START_NOT_STICKY;
        nm.createNotificationChannel(new NotificationChannel("gps", "Menyiapkan GPS", NotificationManager.IMPORTANCE_LOW));
        try {
            startForeground(5, note(sky.word()), ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION);
        } catch (RuntimeException e) { android.util.Log.w("jejak", "siapkan gps: " + e); stopSelf(); return START_NOT_STICKY; }
        live = this; from = SystemClock.elapsedRealtime();
        nm.cancel(6);
        lm = getSystemService(LocationManager.class);
        try {
            lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000, 0, this, Looper.getMainLooper());
            cb = new GnssStatus.Callback() {
                float[] c0 = new float[64]; boolean[] u = new boolean[64];
                @Override public void onSatelliteStatusChanged(GnssStatus g) {
                    int n = g.getSatelliteCount();
                    if (n > c0.length) { c0 = new float[n]; u = new boolean[n]; }
                    for (int k = 0; k < n; k++) { c0[k] = g.getCn0DbHz(k); u[k] = g.usedInFix(k); }
                    if (sky.read(c0, u, n)) paint();
                }
            };
            lm.registerGnssStatusCallback(getMainExecutor(), cb);
        } catch (SecurityException e) { finish(null); return START_NOT_STICKY; }
        h.postDelayed(timeout, MAX_MS);
        android.util.Log.d("jejak", "siapkan gps mulai");
        return START_NOT_STICKY;
    }

    private final Runnable timeout = () -> finish("GPS belum dapat posisi setelah 10 menit. Coba lagi di tempat yang lebih terbuka.");

    @Override public void onLocationChanged(Location l) {
        if (live != this || !l.hasAccuracy() || l.getAccuracy() > GOOD) return;
        Vibrator v = getSystemService(Vibrator.class);
        if (v != null) v.vibrate(VibrationEffect.createWaveform(new long[]{0, 120, 100, 120}, -1));
        long s = (SystemClock.elapsedRealtime() - from) / 1000;
        android.util.Log.d("jejak", "siapkan gps dapat posisi " + s + " dtk, akurasi " + l.getAccuracy());
        finish("GPS siap dalam " + Fmt.spokenTime(Math.max(1, s) * 1000) + ", akurasi " + Math.round(l.getAccuracy()) + " m. Buka Miletape lalu tekan Mulai.");
    }

    @Override public void onProviderEnabled(String p) { }
    @Override public void onProviderDisabled(String p) { finish("Lokasi di HP dimatikan, jadi GPS berhenti disiapkan."); }

    private void paint() {
        String t = sky.word();
        if (t.equals(shown) || live != this) return;
        shown = t;
        nm.notify(5, note(t));
    }

    private PendingIntent open() { return PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE); }

    private Notification note(String status) {
        PendingIntent stop = PendingIntent.getService(this, 5, new Intent(this, Prep.class).setAction("stop"), PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this, "gps").setSmallIcon(R.drawable.ic_here).setColor(Ui.AC)
                .setContentTitle("Menyiapkan GPS").setContentText(status + ". Layar boleh mati.").setContentIntent(open())
                .setOngoing(true).setOnlyAlertOnce(true).setVisibility(Notification.VISIBILITY_PUBLIC)
                .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
                .addAction(new Notification.Action.Builder(null, "Berhenti", stop).build()).build();
    }

    /** result: teks untuk notifikasi hasil, null kalau berhenti tanpa perlu kabar. */
    void finish(String result) {
        if (live != this) return;
        live = null;
        h.removeCallbacks(timeout);
        if (lm != null) { lm.removeUpdates(this); if (cb != null) lm.unregisterGnssStatusCallback(cb); }
        stopForeground(STOP_FOREGROUND_REMOVE);
        if (result != null) nm.notify(6, new Notification.Builder(this, "gps").setSmallIcon(R.drawable.ic_here).setColor(Ui.AC)
                .setContentTitle(result.startsWith("GPS siap") ? "GPS siap" : "GPS belum siap").setContentText(result)
                .setStyle(new Notification.BigTextStyle().bigText(result)).setContentIntent(open())
                .setAutoCancel(true).setTimeoutAfter(15 * 60000L).build());
        stopSelf();
    }

    @Override public void onDestroy() { finish(null); super.onDestroy(); }
}
