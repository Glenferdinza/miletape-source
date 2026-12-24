package id.jejak.lari;

import android.content.Context;
import android.graphics.*;
import android.util.Log;
import java.io.*;
import java.net.*;
import java.util.*;

/** Ketinggian permukaan bumi dari Terrain Tiles (AWS Open Data). Satu petak sekitar 5 x 5 km dan 20 sampai 50 KB, diunduh sekali lalu dipakai tanpa internet.
 *  Semua hitungan di HP. Yang terkirim hanya nomor petak, sama seperti peta detail. */
final class Dem {
    static final String CREDIT = "Ketinggian dari Terrain Tiles (Mapzen, AWS). Data SRTM dan GMTED2010 dari USGS, ETOPO1 dari NOAA";
    private static final int Z = 13;
    private static final long CAP = 10 << 20;
    private final File dir;

    Dem(Context c) { dir = new File(c.getFilesDir(), "tinggi"); dir.mkdirs(); }

    private static long key(double lat, double lon) { return (long) (MapTile.wx(lon) * (1 << Z)) << 20 | (long) (MapTile.wy(lat) * (1 << Z)); }
    private File file(long k) { return new File(dir, (k >> 20) + "_" + (k & 0xFFFFF) + ".png"); }

    /** Petak yang dilewati rute dan belum ada di HP. */
    List<Long> missing(double[] way) {
        Set<Long> s = new LinkedHashSet<>();
        for (int i = 0; i < way.length; i += 2) s.add(key(way[i], way[i + 1]));
        s.removeIf(k -> file(k).exists());
        return new ArrayList<>(s);
    }

    /** Unduh satu per satu. Panggil di luar thread utama. */
    void load(List<Long> want) throws IOException {
        for (long k : want) {
            HttpURLConnection q = (HttpURLConnection) new URL("https://s3.amazonaws.com/elevation-tiles-prod/terrarium/" + Z + "/" + (k >> 20) + "/" + (k & 0xFFFFF) + ".png").openConnection();
            q.setConnectTimeout(12000); q.setReadTimeout(25000); q.setRequestProperty("User-Agent", "JejakLari/1.9");
            byte[] b;
            try {
                if (q.getResponseCode() != 200) throw new IOException("HTTP " + q.getResponseCode());
                try (InputStream in = q.getInputStream()) { b = in.readAllBytes(); }
            } finally { q.disconnect(); }
            if (pixels(b) == null) throw new IOException("petak ketinggian rusak");
            File f = file(k), t = File.createTempFile("petak", ".baru", dir);
            try (FileOutputStream o = new FileOutputStream(t)) { o.write(b); }
            if (!t.renameTo(f)) { t.delete(); throw new IOException("simpan petak ketinggian"); }
        }
        trim(want);
    }

    /** Buang yang paling lama tidak dipakai, kecuali yang baru diunduh. */
    private void trim(List<Long> keep) {
        File[] f = dir.listFiles(); if (f == null) return;
        long s = 0; for (File x : f) s += x.length();
        Arrays.sort(f, Comparator.comparingLong(File::lastModified)); Set<String> k = new HashSet<>(); for (long q : keep) k.add(file(q).getName());
        for (File x : f) { if (s <= CAP) break; if (k.contains(x.getName())) continue; s -= x.length(); x.delete(); }
    }

    private static int[] pixels(byte[] b) {
        BitmapFactory.Options o = new BitmapFactory.Options(); o.inPreferredConfig = Bitmap.Config.ARGB_8888; o.inPremultiplied = false; o.inScaled = false;
        o.inPreferredColorSpace = ColorSpace.get(ColorSpace.Named.SRGB); // warna di sini angka, jadi tidak boleh disesuaikan
        Bitmap m = BitmapFactory.decodeByteArray(b, 0, b.length, o);
        if (m == null || m.getWidth() != 256 || m.getHeight() != 256) return null;
        int[] p = new int[65536]; m.getPixels(p, 0, 256, 0, 0, 256, 256); m.recycle(); return p;
    }

    /** Hitung dari petak di HP. null kalau rutenya terlalu pendek atau petaknya belum lengkap. */
    Climb climb(List<RunEngine.Pt> pts) {
        double[] w = Climb.walk(pts); if (w == null) return null;
        double[] v = new double[w.length / 2]; Map<Long, int[]> got = new HashMap<>();
        for (int i = 0; i < v.length; i++) {
            long k = key(w[i * 2], w[i * 2 + 1]); int[] p = got.get(k);
            if (p == null) {
                File f = file(k); if (!f.exists()) return null;
                try (FileInputStream in = new FileInputStream(f)) { p = pixels(in.readAllBytes()); } catch (IOException e) { Log.w("jejak", "ketinggian", e); return null; }
                if (p == null) { f.delete(); return null; }
                f.setLastModified(System.currentTimeMillis());
                if (got.size() >= 6) got.clear(); // rute sangat panjang jangan menahan semua petak di memori
                got.put(k, p);
            }
            double n = 256.0 * (1 << Z);
            v[i] = Climb.read(p, MapTile.wx(w[i * 2 + 1]) * n % 256, MapTile.wy(w[i * 2]) * n % 256);
        }
        return Climb.of(v, pts.get(pts.size() - 1).d - pts.get(0).d);
    }
}
