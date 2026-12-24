package id.jejak.lari;

import android.app.*;
import android.app.job.*;
import android.content.*;
import android.content.pm.PackageInstaller;
import android.net.Uri;
import android.os.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import org.json.JSONObject;

/**
 * Pembaruan aplikasi dari rilis GitHub. Data rilis dibaca sekali sehari dari rilis.json di repo rilis (ditulis tools/web_rilis.py di sana).
 * APK dicocokkan dengan SHA-256 di sana sebelum dipasang. Android sendiri menolak APK yang kunci tanda tangannya berbeda.
 */
public final class Update extends JobService {
    static final String OPEN = "id.jejak.lari.UPDATE", DONE = "id.jejak.lari.UPDATE_HASIL";
    private static final String OWNER = "https://github.com/Glenferdinza/";
    /** Langsung dari repo rilis, supaya tidak bergantung pada alamat situs. Situs hanya cadangan. */
    private static final String[] INFO = {"https://raw.githubusercontent.com/Glenferdinza/MileTapeApp/main/web/rilis.json", "https://miletapeapp-web.vercel.app/rilis.json"};
    private static final long DAY = 24 * 3600000L;
    private static final int JOB = 7, NOTE = 5;

    static final class Rel { String name, url, sha; long size; String page() { return url.substring(0, url.indexOf("/releases/")) + "/releases/tag/v" + name; } }

    static volatile boolean front;             // layar aplikasi sedang tampil
    static volatile int pct = -1;              // -1 = tidak sedang memperbarui, 100 = memasang
    static volatile String error;
    static Runnable listener;
    private static final Handler H = new Handler(Looper.getMainLooper());

    static String mine(Context c) {
        try { return c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName; } catch (android.content.pm.PackageManager.NameNotFoundException e) { return "0"; }
    }

    // ---------- Mengecek ----------

    static void schedule(Context c) {
        JobScheduler js = c.getSystemService(JobScheduler.class);
        if (!Ui.pref(c).getBoolean("upCheck", true)) { js.cancel(JOB); return; }
        if (js.getPendingJob(JOB) == null) js.schedule(new JobInfo.Builder(JOB, new ComponentName(c, Update.class))
                .setPeriodic(DAY).setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setPersisted(true).build());
    }

    @Override public boolean onStartJob(JobParameters p) {
        new Thread(() -> {
            try { Rel r = check(this); if (r != null && !front) tell(this, r); }
            catch (Exception e) { android.util.Log.d("jejak", "cek pembaruan: " + e); }
            jobFinished(p, false);
        }, "pembaruan").start();
        return true;
    }
    @Override public boolean onStopJob(JobParameters p) { return false; }

    /** Tanya repo rilis, lalu situs kalau gagal. @return rilis yang lebih baru, atau null kalau sudah terbaru. Jangan dipanggil di thread utama. */
    static Rel check(Context c) throws Exception {
        Exception bad = null;
        for (String u : INFO) try {
            String s = read(u); parse(s);
            Ui.pref(c).edit().putString("upInfo", s).putLong("upAt", System.currentTimeMillis()).apply();
            return known(c);
        } catch (Exception e) { android.util.Log.d("jejak", "data rilis " + u + ": " + e); bad = e; }
        throw bad;
    }

    private static String read(String u) throws IOException {
        HttpURLConnection h = (HttpURLConnection) new URL(u).openConnection();
        h.setConnectTimeout(8000); h.setReadTimeout(8000); h.setUseCaches(false);
        try {
            if (h.getResponseCode() != 200) throw new IOException("balasan " + h.getResponseCode());
            try (InputStream in = h.getInputStream()) { return new String(in.readNBytes(8192), StandardCharsets.UTF_8); }
        } finally { h.disconnect(); }
    }

    private static Rel parse(String s) throws Exception {
        JSONObject o = new JSONObject(s); Rel r = new Rel();
        r.name = o.getString("versi"); r.url = o.getString("url"); r.sha = o.getString("sha256"); r.size = o.getLong("ukuran");
        if (!r.name.matches("[0-9.]{1,12}") || !r.url.matches(java.util.regex.Pattern.quote(OWNER) + "[A-Za-z0-9-]+/releases/download/[^?#]+") || !r.sha.matches("[0-9a-f]{64}") || r.size <= 0 || r.size > 100_000_000) throw new IOException("data rilis janggal");
        return r;
    }

    /** Hasil pengecekan terakhir, tanpa internet. */
    static Rel known(Context c) {
        try { Rel r = parse(Ui.pref(c).getString("upInfo", "")); return Fmt.newer(r.name, mine(c)) ? r : null; } catch (Exception e) { return null; }
    }
    static boolean stale(Context c) { return Math.abs(System.currentTimeMillis() - Ui.pref(c).getLong("upAt", 0)) > DAY / 2; }

    private static void note(Context c, String title, String text, Intent to) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel("pembaruan", "Pembaruan aplikasi", NotificationManager.IMPORTANCE_DEFAULT));
        nm.notify(NOTE, new Notification.Builder(c, "pembaruan").setSmallIcon(R.drawable.ic_get).setColor(Ui.AC).setContentTitle(title).setContentText(text).setAutoCancel(true)
                .setContentIntent(PendingIntent.getActivity(c, 7, to, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT)).build());
    }

    /** Satu notifikasi per versi, dan tidak pernah saat lari. */
    private static void tell(Context c, Rel r) {
        SharedPreferences p = Ui.pref(c);
        if (RunService.live != null || r.name.equals(p.getString("upTold", ""))) return;
        p.edit().putString("upTold", r.name).apply();
        note(c, "Miletape " + r.name + " tersedia", "Ketuk untuk memperbarui, " + mb(r), new Intent(c, MainActivity.class).setAction(OPEN));
    }
    static String mb(Rel r) { return String.format(Fmt.ID, "%.1f MB", r.size / 1e6); }

    // ---------- Memasang ----------

    static void install(Context c0, Rel r) {
        if (pct >= 0) return;
        Context c = c0.getApplicationContext(); error = null; set(0);
        new Thread(() -> {
            PackageInstaller pi = c.getPackageManager().getPackageInstaller(); int id = -1;
            try {
                for (PackageInstaller.SessionInfo s : pi.getMySessions()) try { pi.abandonSession(s.getSessionId()); } catch (SecurityException ignored) { }
                PackageInstaller.SessionParams sp = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
                sp.setAppPackageName(c.getPackageName()); sp.setSize(r.size);
                // Setelah sekali dipasang lewat sini, Android boleh melewati dialog konfirmasi.
                sp.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED);
                id = pi.createSession(sp);
                try (PackageInstaller.Session s = pi.openSession(id)) {
                    fetch(r, s);
                    if (RunService.live != null) throw new IOException("Lari sedang direkam. Perbarui setelah selesai.");
                    Ui.pref(c).edit().putString("upTried", r.name).commit();
                    set(100);
                    s.commit(PendingIntent.getBroadcast(c, id, new Intent(c, Result.class).setAction(DONE), PendingIntent.FLAG_MUTABLE | PendingIntent.FLAG_UPDATE_CURRENT).getIntentSender());
                }
            } catch (Exception e) {
                android.util.Log.w("jejak", "pembaruan gagal", e);
                if (id >= 0) try { pi.abandonSession(id); } catch (RuntimeException ignored) { }
                fail(e instanceof UnknownHostException || e instanceof SocketException || e instanceof SocketTimeoutException ? "Internet terputus. Coba lagi." : e instanceof IOException && e.getMessage() != null ? e.getMessage() : "Pembaruan gagal. Coba lagi.");
            }
        }, "pembaruan").start();
    }

    private static void fetch(Rel r, PackageInstaller.Session s) throws Exception {
        HttpURLConnection h = (HttpURLConnection) new URL(r.url).openConnection();
        h.setConnectTimeout(10000); h.setReadTimeout(20000);
        MessageDigest md = MessageDigest.getInstance("SHA-256"); long got = 0;
        try {
            if (h.getResponseCode() != 200) throw new IOException("File pembaruan tidak ditemukan di GitHub.");
            try (InputStream in = h.getInputStream(); OutputStream out = s.openWrite("jejak.apk", 0, r.size)) {
                byte[] b = new byte[65536]; int n;
                while ((n = in.read(b)) > 0) {
                    got += n; if (got > r.size) break;
                    out.write(b, 0, n); md.update(b, 0, n); set((int) (got * 99 / r.size));
                }
                s.fsync(out);
            }
        } finally { h.disconnect(); }
        StringBuilder x = new StringBuilder(); for (byte b : md.digest()) x.append(String.format("%02x", b));
        if (got != r.size || !x.toString().equals(r.sha)) throw new IOException("File tidak cocok dengan data rilis, jadi tidak dipasang.");
    }

    private static void set(int p) { if (p == pct) return; pct = p; ping(); }
    private static void ping() { H.post(() -> { if (listener != null) listener.run(); }); }
    private static void fail(String why) { error = why; pct = -1; ping(); }

    /** Dipanggil Reminder setelah APK terpasang. Proses lama sudah ditutup Android, jadi pengguna diberi tahu cara kembali. */
    static void replaced(Context c) {
        SharedPreferences p = Ui.pref(c); String v = mine(c);
        c.getSystemService(NotificationManager.class).cancel(NOTE);
        if (v.equals(p.getString("upTried", ""))) note(c, "Miletape sudah diperbarui ke " + v, "Ketuk untuk membuka", new Intent(c, MainActivity.class));
        p.edit().remove("upTried").apply();
    }

    /** Kabar dari pemasang Android. */
    public static final class Result extends BroadcastReceiver {
        @Override public void onReceive(Context c, Intent i) {
            int st = i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
            if (st == PackageInstaller.STATUS_PENDING_USER_ACTION) {
                Intent ask = i.getParcelableExtra(Intent.EXTRA_INTENT, Intent.class); if (ask == null) { fail("Pembaruan gagal. Coba lagi."); return; }
                if (front) c.startActivity(ask.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); else note(c, "Miletape siap diperbarui", "Ketuk untuk memasang", ask);
            } else if (st != PackageInstaller.STATUS_SUCCESS) {
                android.util.Log.w("jejak", "pemasang: " + st + " " + i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE));
                fail(st == PackageInstaller.STATUS_FAILURE_ABORTED ? "Pemasangan dibatalkan." : st == PackageInstaller.STATUS_FAILURE_STORAGE ? "Ruang di HP tidak cukup."
                        : st == PackageInstaller.STATUS_FAILURE_CONFLICT || st == PackageInstaller.STATUS_FAILURE_INCOMPATIBLE ? "Versi ini tidak bisa dipasang di atas yang sekarang." : "Android menolak pemasangan. Coba lagi.");
            }
        }
    }
}
