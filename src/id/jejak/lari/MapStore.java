package id.jejak.lari;

import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.net.*;
import android.os.*;
import android.util.Log;
import android.util.LruCache;
import java.io.*;
import java.net.*;
import java.nio.*;
import java.nio.channels.FileChannel;
import java.util.*;
import java.util.concurrent.*;
import org.json.JSONObject;

/** Peta: dasar se-Indonesia dari APK, detail di sekitar tempat lari diunduh sekali lalu dipakai tanpa internet.
 *  Sumber detail: OpenFreeMap (data OpenStreetMap). Batas mereka 4 koneksi dan 3.000 petak per unduhan. */
final class MapStore {
    static final int NEAR = 14, MID = 12;
    static final String CREDIT = "© OpenStreetMap, OpenMapTiles, OpenFreeMap";
    private static MapStore one;
    static synchronized MapStore get(Context c) { return one == null ? one = new MapStore(c.getApplicationContext()) : one; }

    /** Dipanggil di thread utama saat petak baru siap atau unduhan bergerak. */
    Runnable listener;
    volatile int left, failed;

    private final Context c;
    private final File dir;
    private MappedByteBuffer base;
    private long[] keys = {};
    double[] area;                             // cakupan peta dasar di semua tingkat: x0, y0, x1, y1 (0 sampai 1)
    private int[] pos, len;
    private final LruCache<Long, MapTile> mem = new LruCache<Long, MapTile>(24);
    private final Set<Long> have = ConcurrentHashMap.newKeySet(), busy = ConcurrentHashMap.newKeySet();
    private final ThreadPoolExecutor net = new ThreadPoolExecutor(4, 4, 20, TimeUnit.SECONDS, new LinkedBlockingQueue<>());
    private final Handler h = new Handler(Looper.getMainLooper());
    private String template;

    private MapStore(Context c) {
        this.c = c;
        net.allowCoreThreadTimeOut(true);
        dir = new File(c.getFilesDir(), "peta"); dir.mkdirs();
        String[] n = dir.list();
        if (n != null) for (String s : n) { long k = parse(s); if (k >= 0) have.add(k); }
        try (AssetFileDescriptor f = c.getAssets().openFd("peta.bin"); FileInputStream in = f.createInputStream()) {
            base = in.getChannel().map(FileChannel.MapMode.READ_ONLY, f.getStartOffset(), f.getLength());
            int k = base.getInt(0); long[] ks = new long[k]; pos = new int[k]; len = new int[k];
            for (int i = 0; i < k; i++) { ks[i] = base.getLong(4 + i * 16); pos[i] = base.getInt(12 + i * 16); len[i] = base.getInt(16 + i * 16); }
            keys = ks;
            Map<Long, double[]> m = new HashMap<>();
            for (long q : ks) {
                double w = 1 << (int) (q >> 40); double[] a = m.computeIfAbsent(q >> 40, z -> new double[]{1, 1, 0, 0});
                a[0] = Math.min(a[0], kx(q) / w); a[1] = Math.min(a[1], ky(q) / w); a[2] = Math.max(a[2], (kx(q) + 1) / w); a[3] = Math.max(a[3], (ky(q) + 1) / w);
            }
            double[] r = {0, 0, 1, 1};
            for (double[] a : m.values()) { r[0] = Math.max(r[0], a[0]); r[1] = Math.max(r[1], a[1]); r[2] = Math.min(r[2], a[2]); r[3] = Math.min(r[3], a[3]); }
            if (k > 0) area = r;
        } catch (IOException e) { Log.w("jejak", "peta dasar", e); }
    }

    static long key(int z, int x, int y) { return (long) z << 40 | (long) x << 20 | y; }
    static int kx(long k) { return (int) (k >> 20 & 0xFFFFF); }
    static int ky(long k) { return (int) (k & 0xFFFFF); }
    private File file(long k) { return new File(dir, (k >> 40) + "_" + kx(k) + "_" + ky(k)); }
    private static long parse(String s) {
        String[] a = s.split("_");
        try { return a.length == 3 ? key(Integer.parseInt(a[0]), Integer.parseInt(a[1]), Integer.parseInt(a[2])) : -1; } catch (NumberFormatException e) { return -1; }
    }

    boolean has(int z, int x, int y) { return have.contains(key(z, x, y)); }

    /** Petak dari HP atau dari APK, null kalau tidak ada. Panggil di luar thread utama. */
    MapTile tile(int z, int x, int y) {
        long k = key(z, x, y);
        MapTile t = mem.get(k);
        if (t != null) return t;
        try {
            byte[] b;
            if (z >= MID) {
                if (!have.contains(k)) return null;
                File f = file(k);
                try (FileInputStream in = new FileInputStream(f)) { b = in.readAllBytes(); }
                // Yang masih dipakai jangan dibuang duluan.
                if (System.currentTimeMillis() - f.lastModified() > 86400000L) f.setLastModified(System.currentTimeMillis());
            } else {
                int i = Arrays.binarySearch(keys, k);
                if (i < 0) return null;
                b = new byte[len[i]]; ByteBuffer d = base.duplicate(); d.position(pos[i]); d.get(b);
            }
            t = b.length == 0 ? new MapTile() : MapTile.unpack(b);
            mem.put(k, t);
            return t;
        } catch (IOException e) {
            Log.w("jejak", "petak " + k, e);
            if (z >= MID) { have.remove(k); file(k).delete(); }
            return null;
        }
    }

    static final class City { String name; double lat, lon; int rank; }
    private List<City> cities;

    /** Kota dan kecamatan dari peta dasar, untuk memilih tempat tanpa GPS dan tanpa internet. Panggil di luar thread utama. */
    synchronized List<City> cities() {
        if (cities != null) return cities;
        List<City> l = new ArrayList<>(); Set<String> said = new HashSet<>();
        for (int i = 0; i < keys.length; i++) {
            if (keys[i] >> 40 != 9) continue;
            byte[] b = new byte[len[i]]; ByteBuffer d = base.duplicate(); d.position(pos[i]); d.get(b);
            try {
                for (MapTile.Feat f : MapTile.unpack(b).feats) {
                    if (f.kind != MapTile.PLACE || f.rank < 20 || f.rank >= 60) continue;
                    double x = f.parts[0][0] / (double) MapTile.EXTENT, y = f.parts[0][1] / (double) MapTile.EXTENT;
                    if (x < 0 || y < 0 || x >= 1 || y >= 1) continue; // milik petak sebelah
                    City c = new City(); c.name = f.name; c.rank = f.rank;
                    c.lon = MapTile.lon((kx(keys[i]) + x) / 512); c.lat = MapTile.lat((ky(keys[i]) + y) / 512);
                    if (said.add(c.name + Math.round(c.lat * 4) + "," + Math.round(c.lon * 4))) l.add(c);
                }
            } catch (IOException | RuntimeException e) { Log.w("jejak", "nama kota", e); }
        }
        l.sort(Comparator.comparingInt((City c) -> c.rank).thenComparing(c -> c.name));
        return cities = l;
    }

    // ---------- Unduh ----------

    /** 0 tidak ada internet, 1 data seluler, 2 wifi. */
    int link() {
        ConnectivityManager m = c.getSystemService(ConnectivityManager.class);
        NetworkCapabilities n = m.getNetworkCapabilities(m.getActiveNetwork());
        return n == null || !n.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) ? 0 : n.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) ? 2 : 1;
    }

    boolean auto() { int l = link(); return l == 2 || l == 1 && Ui.pref(c).getBoolean("mapCell", false); }

    /** Petak yang belum ada untuk lingkungan sekitar 12 km kali 12 km, dari yang terdekat. */
    List<Long> around(double lat, double lon) {
        List<Long> l = new ArrayList<>();
        for (int[] q : new int[][]{{NEAR, 2}, {MID, 1}}) {
            int n = 1 << q[0], x = (int) (MapTile.wx(lon) * n), y = (int) (MapTile.wy(lat) * n);
            for (int i = -q[1]; i <= q[1]; i++) for (int j = -q[1]; j <= q[1]; j++) { long k = key(q[0], x + i, y + j); if (!have.contains(k)) l.add(k); }
        }
        double cx = MapTile.wx(lon), cy = MapTile.wy(lat);
        l.sort(Comparator.comparingDouble((Long k) -> { double n = 1 << (int) (k >> 40); return Math.hypot((kx(k) + 0.5) / n - cx, (ky(k) + 0.5) / n - cy); }));
        return l;
    }

    void fetch(List<Long> want) {
        failed = 0;
        int n = 0;
        for (long k : want) {
            if (have.contains(k) || n >= 3000 || !busy.add(k)) continue;
            n++;
            synchronized (this) { left++; }
            net.execute(() -> {
                boolean ok = false, last;
                try { one(k); ok = true; } catch (IOException | RuntimeException e) { Log.w("jejak", "unduh petak: " + e); }
                busy.remove(k);
                synchronized (this) { if (!ok) failed++; last = --left == 0; }
                if (last) trim();
                ping();
            });
        }
        if (n > 0) ping();
    }

    private void ping() { h.post(() -> { if (listener != null) listener.run(); }); }

    private void one(long k) throws IOException {
        byte[] b = get(template().replace("{z}", "" + (k >> 40)).replace("{x}", "" + kx(k)).replace("{y}", "" + ky(k)));
        byte[] p = b.length == 0 ? b : MapTile.fromMvt(b, (int) (k >> 40), 1).pack(1);
        File f = file(k), t = new File(dir, f.getName() + ".baru");
        try (FileOutputStream o = new FileOutputStream(t)) { o.write(p); }
        if (!t.renameTo(f)) throw new IOException("simpan petak");
        have.add(k); mem.remove(k);
    }

    /** Alamat petak berganti tiap data diperbarui, jadi ditanyakan dulu. */
    private synchronized String template() throws IOException {
        if (template == null) {
            try { template = new JSONObject(new String(get("https://tiles.openfreemap.org/planet"), "UTF-8")).getJSONArray("tiles").getString(0); }
            catch (org.json.JSONException e) { throw new IOException(e); }
        }
        return template;
    }

    private static byte[] get(String u) throws IOException {
        HttpURLConnection q = (HttpURLConnection) new URL(u).openConnection();
        q.setConnectTimeout(12000); q.setReadTimeout(25000); q.setRequestProperty("User-Agent", "Miletape/1.4");
        try {
            int code = q.getResponseCode();
            if (code == 204 || code == 404) return new byte[0];
            if (code != 200) throw new IOException("HTTP " + code);
            try (InputStream in = q.getInputStream()) { return in.readAllBytes(); }
        } finally { q.disconnect(); }
    }

    // ---------- Ruang simpan ----------

    long size() { long s = 0; File[] f = dir.listFiles(); if (f != null) for (File x : f) s += x.length(); return s; }

    /** Buang petak yang paling lama tidak dipakai sampai di bawah batas. */
    synchronized void trim() {
        long cap = Ui.pref(c).getInt("mapCap", 50) * 1048576L, s = size();
        File[] f = dir.listFiles();
        if (f == null || s <= cap) return;
        Arrays.sort(f, Comparator.comparingLong(File::lastModified));
        for (File x : f) { if (s <= cap * 9 / 10) break; s -= x.length(); drop(x); }
        ping();
    }

    synchronized void clear() { File[] f = dir.listFiles(); if (f != null) for (File x : f) drop(x); mem.evictAll(); ping(); }

    private void drop(File x) { long k = parse(x.getName()); if (k >= 0) { have.remove(k); mem.remove(k); } x.delete(); }
}
