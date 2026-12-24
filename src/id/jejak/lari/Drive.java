package id.jejak.lari;

import android.accounts.Account;
import android.accounts.AccountManager;
import android.app.job.*;
import android.content.*;
import android.os.Bundle;
import java.io.*;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Cadangan otomatis ke folder aplikasi di Google Drive milik pengguna. Miletape hanya bisa melihat file buatannya sendiri di sana.
 * Izinnya lewat akun Google yang sudah ada di HP, jadi tidak ada kata sandi atau kunci rahasia di aplikasi.
 * Isi Drive yang bukan unggahan terakhir dari HP ini selalu digabung dulu, supaya pemasangan baru yang kosong tidak menimpanya.
 */
public final class Drive extends JobService {
    private static final String API = "https://www.googleapis.com", TYPE = "com.google", SCOPE = "oauth2:https://www.googleapis.com/auth/drive.appdata";
    private static final int DAILY = 8, SOON = 9;

    /** Google perlu bertanya ke pengguna dulu. */
    static final class Ask extends IOException { final Intent i; Ask(Intent i) { super("perlu izin"); this.i = i; } }
    /** Pesannya boleh langsung ditampilkan. */
    static final class Said extends IOException { final boolean out; Said(String s) { this(s, false); } Said(String s, boolean out) { super(s); this.out = out; } }
    private static final class Code extends IOException { final int code; Code(int c, String s) { super("balasan " + c + " " + s); code = c; } }

    static volatile boolean busy;

    static String account(Context c) { return Ui.pref(c).getString("driveAcc", null); }
    static Intent choose() { return AccountManager.newChooseAccountIntent(null, null, new String[]{TYPE}, null, null, null, null); }

    static void join(Context c, String name) { Ui.pref(c).edit().putString("driveAcc", name).remove("driveMd5").remove("driveAt").remove("driveErr").apply(); }
    /** Cadangan di Drive tetap ada. */
    static void leave(Context c) {
        Ui.pref(c).edit().remove("driveAcc").remove("driveMd5").remove("driveAt").remove("driveErr").apply();
        JobScheduler js = c.getSystemService(JobScheduler.class); js.cancel(DAILY); js.cancel(SOON);
    }

    // ---------- Jadwal ----------

    static void schedule(Context c) {
        JobScheduler js = c.getSystemService(JobScheduler.class);
        if (account(c) == null) { js.cancel(DAILY); return; }
        if (js.getPendingJob(DAILY) == null) js.schedule(new JobInfo.Builder(DAILY, new ComponentName(c, Drive.class))
                .setPeriodic(24 * 3600000L).setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setPersisted(true).build());
    }
    /** Sesudah lari selesai. Menunggu internet kalau sedang tidak ada. */
    static void soon(Context c) {
        if (account(c) == null) return;
        c.getSystemService(JobScheduler.class).schedule(new JobInfo.Builder(SOON, new ComponentName(c, Drive.class))
                .setMinimumLatency(15000).setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setPersisted(true).build());
    }

    @Override public boolean onStartJob(JobParameters p) {
        if (account(this) == null) return false;
        new Thread(() -> {
            boolean again = false;
            try { sync(this); }
            catch (Ask | Said e) { android.util.Log.d("jejak", "drive: " + e); }
            catch (IOException | RuntimeException e) { android.util.Log.d("jejak", "drive: " + e); again = p.getJobId() == SOON; }
            jobFinished(p, again);
        }, "drive").start();
        return true;
    }
    @Override public boolean onStopJob(JobParameters p) { return p.getJobId() == SOON; }

    // ---------- Menyamakan ----------

    /** Jangan dipanggil di thread utama. @return jumlah lari yang dipulihkan dari Drive */
    static int sync(Context c) throws IOException {
        try { int n = run(c); Ui.pref(c).edit().remove("driveErr").apply(); return n; }
        catch (Ask e) { if (account(c) != null) Ui.pref(c).edit().putString("driveErr", "Perlu masuk lagi").apply(); throw e; }
        catch (Said e) { if (account(c) != null) Ui.pref(c).edit().putString("driveErr", e.getMessage()).apply(); throw e; }
    }

    private static synchronized int run(Context c) throws IOException {
        String acc = account(c); if (acc == null) throw new Said("Belum masuk ke akun Google.");
        if (RunService.live != null) throw new IOException("lari sedang direkam");
        SharedPreferences pref = Ui.pref(c); File f = new File(c.getCacheDir(), "drive.tmp"); int back = 0;
        busy = true;
        try {
            JSONObject far = find(c, acc);
            if (far != null && !far.optString("md5Checksum").equals(pref.getString("driveMd5", ""))) {
                call(c, acc, "GET", "/drive/v3/files/" + far.getString("id") + "?alt=media", null, null, f);
                try (InputStream in = new FileInputStream(f)) { back = Backup.read(c, in, true)[0]; }
                catch (IOException e) { android.util.Log.w("jejak", "isi drive", e); throw new Said("Cadangan di Drive tidak terbaca, jadi tidak kutimpa. Perbarui Miletape, atau hapus cadangannya."); }
            }
            if (!acc.equals(account(c))) return back; // keluar di tengah jalan
            try (OutputStream o = new FileOutputStream(f)) { Backup.write(c, o); }
            String md5 = md5(f);
            if (far == null || !md5.equals(far.optString("md5Checksum"))) {
                String r = far == null
                        ? call(c, acc, "POST", "/upload/drive/v3/files?uploadType=multipart&fields=id,md5Checksum", "multipart/related; boundary=" + CUT, f, null)
                        : call(c, acc, "PATCH", "/upload/drive/v3/files/" + far.getString("id") + "?uploadType=media&fields=id,md5Checksum", "application/octet-stream", f, null);
                if (!md5.equals(new JSONObject(r).optString("md5Checksum"))) throw new IOException("unggahan tidak utuh");
            }
            if (acc.equals(account(c))) { long now = System.currentTimeMillis(); pref.edit().putString("driveMd5", md5).putLong("driveAt", now).apply(); }
            android.util.Log.d("jejak", "drive: selesai, " + back + " lari dipulihkan, " + f.length() + " byte");
            return back;
        } catch (org.json.JSONException e) { throw new IOException(e); }
        finally { busy = false; f.delete(); }
    }

    /** Hapus cadangan di Drive, lalu keluar supaya tidak langsung terunggah lagi. */
    static void wipe(Context c) throws IOException {
        String acc = account(c); if (acc == null) return;
        try { for (JSONObject f; (f = find(c, acc)) != null; ) call(c, acc, "DELETE", "/drive/v3/files/" + f.getString("id"), null, null, null); }
        catch (org.json.JSONException e) { throw new IOException(e); }
        leave(c);
    }

    private static JSONObject find(Context c, String acc) throws IOException, org.json.JSONException {
        JSONArray l = new JSONObject(call(c, acc, "GET", "/drive/v3/files?spaces=appDataFolder&orderBy=modifiedTime%20desc&pageSize=1&fields=files(id,md5Checksum)", null, null, null)).getJSONArray("files");
        return l.length() == 0 ? null : l.getJSONObject(0);
    }

    // ---------- Jaringan ----------

    private static final String CUT = "miletape-cadangan-7f3a";

    private static String call(Context c, String acc, String verb, String path, String type, File up, File down) throws IOException {
        String t = token(c, acc);
        try { return http(t, verb, path, type, up, down); }
        catch (Code e) {
            if (e.code == 401) { AccountManager.get(c).invalidateAuthToken(TYPE, t); return http(token(c, acc), verb, path, type, up, down); } // kedaluwarsa
            if (e.code == 403 && e.getMessage().contains("storageQuotaExceeded")) throw new Said("Google Drive-mu penuh.");
            if (e.code == 403 && e.getMessage().contains("accessNotConfigured")) throw new Said("Google Drive belum aktif untuk Miletape.");
            throw e;
        }
    }

    private static String http(String token, String verb, String path, String type, File up, File down) throws IOException {
        HttpURLConnection h = (HttpURLConnection) new URL(API + path).openConnection();
        h.setConnectTimeout(10000); h.setReadTimeout(30000); h.setUseCaches(false);
        try {
            h.setRequestMethod(verb); h.setRequestProperty("Authorization", "Bearer " + token);
            if (up != null) {
                byte[] a = {}, z = {};
                if (type.startsWith("multipart")) {
                    a = ("--" + CUT + "\r\nContent-Type: application/json; charset=UTF-8\r\n\r\n{\"name\":\"miletape.miletape\",\"parents\":[\"appDataFolder\"]}\r\n--" + CUT + "\r\nContent-Type: application/octet-stream\r\n\r\n").getBytes(StandardCharsets.UTF_8);
                    z = ("\r\n--" + CUT + "--\r\n").getBytes(StandardCharsets.UTF_8);
                }
                h.setDoOutput(true); h.setRequestProperty("Content-Type", type); h.setFixedLengthStreamingMode(a.length + up.length() + z.length);
                try (OutputStream o = h.getOutputStream(); InputStream in = new FileInputStream(up)) { o.write(a); in.transferTo(o); o.write(z); }
            }
            int code = h.getResponseCode();
            if (code / 100 != 2) { InputStream e = h.getErrorStream(); throw new Code(code, e == null ? "" : new String(e.readNBytes(2000), StandardCharsets.UTF_8)); }
            if (code == 204) return "";
            try (InputStream in = h.getInputStream()) {
                if (down == null) return new String(in.readNBytes(65536), StandardCharsets.UTF_8);
                try (OutputStream o = new FileOutputStream(down)) { in.transferTo(o); }
                return "";
            }
        } finally { h.disconnect(); }
    }

    private static String token(Context c, String acc) throws IOException {
        try {
            Bundle b = AccountManager.get(c).getAuthToken(new Account(acc, TYPE), SCOPE, null, false, null, null).getResult();
            String t = b.getString(AccountManager.KEY_AUTHTOKEN); if (t != null) return t;
            Intent i = b.getParcelable(AccountManager.KEY_INTENT, Intent.class); if (i != null) throw new Ask(i);
            throw new Said("Google tidak memberi izin.", true);
        } catch (android.accounts.AuthenticatorException | SecurityException e) {
            android.util.Log.w("jejak", "izin google", e); throw new Said("Google menolak permintaan masuk dari Miletape.", true);
        } catch (android.accounts.OperationCanceledException e) { throw new Said("Masuk dibatalkan.", true); }
    }

    private static String md5(File f) throws IOException {
        try (DigestInputStream in = new DigestInputStream(new FileInputStream(f), MessageDigest.getInstance("MD5"))) {
            in.transferTo(OutputStream.nullOutputStream()); StringBuilder s = new StringBuilder();
            for (byte x : in.getMessageDigest().digest()) s.append(String.format("%02x", x)); return s.toString();
        } catch (java.security.NoSuchAlgorithmException e) { throw new IOException(e); }
    }
}
