package id.jejak.lari;

import java.util.ArrayList;
import java.util.List;

/** Hitung jarak, waktu, pace, dan split dari titik GPS. Tanpa kelas Android supaya bisa dites di JVM. */
public final class RunEngine {
    public static final int IDLE = 0, RUNNING = 1, AUTO = 2, PAUSED = 3;

    static final float MAX_ACC = 30f;          // titik dengan akurasi lebih buruk dibuang
    static final double MAX_SPEED = 12;        // m/s, di atas ini dianggap loncatan GPS
    static final long STILL_MS = 8000;         // diam selama ini memicu jeda otomatis
    static final double STILL_SPEED = 0.5, GO_SPEED = 1.0;

    public static final class Pt {
        public double lat, lon, alt, d;        // d = jarak kumulatif (m)
        public long wall, m;                   // m = waktu bergerak kumulatif (ms)
        public int seg;
        public boolean est;                    // posisi perkiraan selama GPS hilang
    }

    public final List<Pt> pts = new ArrayList<>();
    /** Waktu bergerak (ms) saat km ke-1, ke-2, dan seterusnya terlewati. */
    public final List<Long> kmMarks = new ArrayList<>();
    public boolean autoPause = true;
    public int state = IDLE;
    public double dist;
    public long lastFixAt = -1;

    static final long LOST_MS = 10000;         // tanpa titik GPS selama ini, jarak dihitung dari langkah
    public double byStep;                      // bagian dari dist yang berasal dari langkah (m)
    private double waiting;                    // langkah sejak titik GPS terakhir, dihitung hanya kalau GPS ternyata hilang
    private boolean stepping;

    // Posisi perkiraan selama GPS hilang: maju per langkah ke arah dari giroskop, dibetulkan lokasi gabungan (Fused) kalau ada.
    static final double DRIFT = 0.12, BLIND = 1, LIMIT = 60; // meter tak pasti per meter langkah, dengan dan tanpa arah; di atas LIMIT tidak digambar
    private double wE, wN, wBlind;             // langkah yang masih ditahan: ke timur, ke utara, dan yang tanpa arah
    private boolean eOn;
    private double eLat, eLon, eSig;
    private long hintAt = -1;
    private int eFrom = -1;                    // indeks titik perkiraan pertama
    /** Rentang titik yang baru digeser supaya bertemu GPS, {dari, sampai}. Pemanggil menyimpannya lalu mengosongkan. */
    public int[] bent;

    private long base, since = -1, stillSince = -1, lastT = -1;
    private int seg, rejects, goCount;
    private boolean has;                       // filter sudah punya posisi awal
    private double kLat, kLon, kVar, rLat, rLon; // k = posisi halus, r = titik mentah terakhir

    static final double TAU = 5.0;             // detik: menyusul perubahan dalam ~8 dtk, goyang ~8 dtk/km (simulasi Doppler 0,2 m/s)
    private double vNow = -1;                  // kecepatan halus dari Doppler GPS (m/s), -1 = belum ada
    private long vAt = -1;                     // waktu kecepatan terakhir diperbarui

    public void start(long now) { state = RUNNING; since = now; }

    public long moving(long now) { return base + (state == RUNNING ? Math.max(0, now - since) : 0); }

    public void pause(long now) {
        base = moving(now); since = -1; state = PAUSED; stillSince = -1; vNow = -1;
    }

    public void resume(long now) {
        state = RUNNING; since = now; stillSince = -1; breakSegment();
    }

    /** Pulihkan dari titik tersimpan. Hasilnya dalam keadaan jeda. */
    public void restore(List<Pt> saved, long movingMs) {
        pts.clear(); kmMarks.clear();
        for (Pt p : saved) { markKm(p); pts.add(p); }
        if (!pts.isEmpty()) {
            Pt l = pts.get(pts.size() - 1);
            dist = l.d; seg = l.seg; base = Math.max(l.m, movingMs);
        } else base = movingMs;
        state = PAUSED;
    }

    /** Satu langkah kaki. Dipakai untuk jarak hanya selama GPS belum dapat atau hilang. */
    public void step(double meters, long now) { step(meters, now, Double.NaN, 0); }

    /** @param dir arah gerak dalam radian dari timur berlawanan jarum jam, NaN kalau tidak diketahui */
    public void step(double meters, long now, double dir, long wall) {
        if (state != RUNNING) return;
        waiting += meters;
        if (Double.isNaN(dir)) wBlind += meters; else { wE += meters * Math.cos(dir); wN += meters * Math.sin(dir); }
        if (lastFixAt >= 0 && now - lastFixAt <= LOST_MS) return;
        // Titik GPS berikutnya memulai garis baru, supaya jarak yang sama tidak dihitung dua kali.
        if (!stepping) {
            boolean from = has; stepping = true; breakSegment();
            if (from && !pts.isEmpty()) { eOn = true; eLat = kLat; eLon = kLon; eSig = Math.min(15, Math.sqrt(kVar)); guess(now, wall); }
        }
        double m = waiting;
        dist += m; byStep += m; waiting = 0;
        while (dist >= (kmMarks.size() + 1) * 1000.0) kmMarks.add(moving(now));
        if (eOn) {
            eLat += wN / 111195; eLon += wE / (111195 * Math.cos(Math.toRadians(eLat)));
            eSig += (m - wBlind) * DRIFT + wBlind * BLIND;
            if (far()) guess(now, wall);
        }
        wE = wN = wBlind = 0;
    }

    /** Lokasi gabungan dari Wi-Fi, menara, dan sensor. Hanya membetulkan posisi, jaraknya tetap dari langkah. */
    public void hint(double lat, double lon, float acc, long now, long wall) {
        if (!stepping || state != RUNNING || acc > MAX_ACC || hintAt >= 0 && now - hintAt < 5000) return;
        if (!eOn) { hintAt = now; eOn = true; eLat = lat; eLon = lon; eSig = acc; guess(now, wall); return; }
        if (hav(eLat, eLon, lat, lon) > 3 * (eSig + acc)) return; // loncatan Wi-Fi
        hintAt = now;
        double k = eSig * eSig / (eSig * eSig + acc * acc);
        eLat += k * (lat - eLat); eLon += k * (lon - eLon); eSig *= Math.sqrt(1 - k);
        if (far()) guess(now, wall);
    }

    private boolean far() { Pt l = pts.isEmpty() ? null : pts.get(pts.size() - 1); return eSig <= LIMIT && (l == null || !l.est || eFrom < 0 || hav(l.lat, l.lon, eLat, eLon) >= 10); }

    private void guess(long now, long wall) {
        Pt p = new Pt(); p.lat = eLat; p.lon = eLon; p.alt = Double.NaN; p.d = dist; p.wall = wall; p.seg = seg; p.est = true; p.m = moving(now);
        if (!pts.isEmpty()) p.m = Math.max(p.m, pts.get(pts.size() - 1).m);
        if (eFrom < 0) eFrom = pts.size();
        pts.add(p);
    }

    /** GPS kembali: putar dan regangkan garis perkiraan supaya ujungnya tepat di posisi GPS. */
    private void bend(double lat, double lon) {
        int a = eFrom, b = pts.size() - 1;
        if (a < 0 || b <= a) return;
        Pt s = pts.get(a), e = pts.get(b);
        double mx = 111195 * Math.cos(Math.toRadians(s.lat)), my = 111195, ex = (e.lon - s.lon) * mx, ey = (e.lat - s.lat) * my, tx = (lon - s.lon) * mx, ty = (lat - s.lat) * my;
        double len = Math.max(1, dist - s.d), q = ex * ex + ey * ey, r = Math.hypot(tx, ty);
        if (r > len * 1.3 + 40) return; // tidak mungkin dicapai dengan langkah sebanyak itu
        double re = q == 0 ? 0 : (tx * ex + ty * ey) / q, im = q == 0 ? 0 : (ty * ex - tx * ey) / q, z = Math.hypot(re, im);
        // Salah arah tetap sepanjang jalan: putar. Kalau ujungnya terlalu dekat dengan awal, geser bertahap saja.
        boolean spin = Math.sqrt(q) > 30 && z > 0.6 && z < 1.6 && re > 0.7 * z;
        for (int i = a; i <= b; i++) {
            Pt p = pts.get(i); double x = (p.lon - s.lon) * mx, y = (p.lat - s.lat) * my, f = (p.d - s.d) / Math.max(1, e.d - s.d);
            double nx = spin ? x * re - y * im : x + (tx - ex) * f, ny = spin ? x * im + y * re : y + (ty - ey) * f;
            p.lon = s.lon + nx / mx; p.lat = s.lat + ny / my;
        }
        bent = new int[]{a, b};
    }

    public boolean stepping() { return stepping; }

    private void breakSegment() {
        has = false; rejects = 0; goCount = 0; vNow = -1; eOn = false; eFrom = -1; hintAt = -1;
        if (!pts.isEmpty()) seg = pts.get(pts.size() - 1).seg + 1;
    }

    /** @param speed m/s dari GPS, NaN kalau tidak ada. Mengembalikan titik baru, atau null kalau tidak ada. */
    public Pt onFix(double lat, double lon, double alt, float acc, float speed, long wall, long now) {
        if (acc > MAX_ACC) return null;
        if (stepping && state == RUNNING) { bend(lat, lon); breakSegment(); } // titik GPS mulai garis baru, terpisah dari perkiraan
        lastFixAt = now; waiting = wE = wN = wBlind = 0; stepping = false;
        if (state == IDLE || state == PAUSED) return null;
        if (!has) {
            has = true; kLat = rLat = lat; kLon = rLon = lon; kVar = acc * acc; lastT = now;
            return add(lat, lon, alt, wall, now, 0);
        }
        double dt = (now - lastT) / 1000.0;
        if (dt <= 0) return null;
        // Bandingkan ke titik mentah: posisi halus tertinggal, sehingga titik bagus bisa ikut terbuang.
        double raw = hav(rLat, rLon, lat, lon);
        if (raw / dt > MAX_SPEED && raw > acc + 15) {
            // Loncatan sesaat dibuang. Kalau menetap, posisi lama yang salah: mulai segmen baru.
            if (++rejects >= 5) breakSegment();
            return null;
        }
        rejects = 0; rLat = lat; rLon = lon;
        lastT = now;
        kVar += dt * 9;
        double k = kVar / (kVar + acc * acc);
        kLat += k * (lat - kLat); kLon += k * (lon - kLon); kVar *= 1 - k;

        Pt a = pts.get(pts.size() - 1);
        double step = hav(a.lat, a.lon, kLat, kLon);
        double v = Float.isNaN(speed) ? raw / dt : speed;
        // Kecepatan Doppler dari GPS jauh lebih tenang daripada selisih posisi, jadi cukup dihaluskan beberapa detik.
        if (!Float.isNaN(speed)) {
            double al = vNow < 0 ? 1 : 1 - Math.exp(-dt / TAU);
            vNow = vNow < 0 ? speed : vNow + al * (speed - vNow); vAt = now;
        } else vNow = -1;

        if (state == AUTO) {
            goCount = v > GO_SPEED ? goCount + 1 : 0;
            if (goCount < 2 && step <= Math.max(15, 2 * acc)) return null;
            state = RUNNING; since = now; stillSince = -1; goCount = 0;
            if (!Float.isNaN(speed)) vNow = speed; // lanjut dari jeda otomatis: kecepatan saat berhenti jangan ikut dihaluskan
        }
        if (v < STILL_SPEED) {
            goCount = 0;
            if (stillSince < 0) stillSince = now;
            if (autoPause && now - stillSince >= STILL_MS) {
                base += Math.max(0, stillSince - since);
                since = -1; state = AUTO; stillSince = -1; goCount = 0;
            }
            return null;
        }
        // Satu lonjakan kecepatan saat diam jangan mengulang hitungan jeda otomatis.
        if (stillSince >= 0 && ++goCount < 2) return null;
        stillSince = -1; goCount = 0;
        if (step < Math.max(3, Math.min(acc * 0.5, 10))) return null;
        return add(kLat, kLon, alt, wall, now, step);
    }

    private Pt add(double lat, double lon, double alt, long wall, long now, double step) {
        Pt p = new Pt();
        p.lat = lat; p.lon = lon; p.alt = alt; p.wall = wall; p.seg = seg;
        dist += step; p.d = dist;
        p.m = moving(now);
        if (!pts.isEmpty()) p.m = Math.max(p.m, pts.get(pts.size() - 1).m);
        markKm(p);
        pts.add(p);
        return p;
    }

    private void markKm(Pt p) {
        Pt a = pts.isEmpty() ? null : pts.get(pts.size() - 1);
        while (p.d >= (kmMarks.size() + 1) * 1000.0) {
            double at = (kmMarks.size() + 1) * 1000.0;
            double f = a == null || p.d <= a.d ? 1 : (at - a.d) / (p.d - a.d);
            kmMarks.add(a == null ? p.m : a.m + Math.round(f * (p.m - a.m)));
        }
    }

    /** Pace km ke-i (mulai 0) dalam detik. */
    public double splitSec(int i) { return (kmMarks.get(i) - (i == 0 ? 0 : kmMarks.get(i - 1))) / 1000.0; }

    /**
     * Pace untuk layar, detik per km: dari kecepatan Doppler yang dihaluskan sekitar 5 detik, jadi ikut berubah
     * begitu lari dipercepat atau diperlambat. Tanpa Doppler, pakai pace 30 detik. -1 kalau belum bisa dihitung.
     */
    public double livePace(long now) {
        if (state != RUNNING) return -1;
        if (vNow < 0 || now - vAt > 6000) return currentPace(now);
        return vNow < 0.8 ? -1 : 1000 / vNow;
    }

    /** Pace 30 detik terakhir, detik per km. Lebih tenang, dipakai pemandu suara. -1 kalau belum bisa dihitung. */
    public double currentPace(long now) {
        if (state != RUNNING || pts.size() < 2) return -1;
        Pt l = pts.get(pts.size() - 1);
        long m = moving(now);
        if (m - l.m > 10000) return -1;
        Pt a = l;
        for (int i = pts.size() - 1; i >= 0 && l.m - pts.get(i).m <= 30000; i--) a = pts.get(i);
        double dd = l.d - a.d;
        return dd < 15 ? -1 : (l.m - a.m) / dd;
    }

    public double avgPace(long now) { return dist < 50 ? -1 : moving(now) / dist; }

    /** Waktu tercepat (ms) untuk jarak tertentu di dalam lari ini, -1 kalau jaraknya kurang. */
    public static long best(List<Pt> pts, double meters) {
        long best = -1;
        int i = 0;
        for (int j = 1; j < pts.size(); j++) {
            Pt q = pts.get(j);
            // Jarak perkiraan dari langkah tidak boleh jadi rekor.
            if ((q.est || q.seg != pts.get(j - 1).seg) && q.d - pts.get(j - 1).d > 0.5) { i = j; continue; }
            while (i + 1 < j && q.d - pts.get(i + 1).d >= meters) i++;
            double dd = q.d - pts.get(i).d;
            if (dd < meters) continue;
            long t = Math.round((q.m - pts.get(i).m) * (meters / dd));
            if (best < 0 || t < best) best = t;
        }
        return best;
    }

    /** {jarak lurus ke titik awal (m), arah dalam derajat relatif ke arah lari}. null kalau belum cukup data.
     *  Arah lari diambil dari pergerakan, bukan kompas. */
    public double[] home() {
        int n = pts.size();
        if (n < 2) return null;
        Pt l = pts.get(n - 1), a = pts.get(0), b = null;
        for (int i = n - 2; i >= 0 && pts.get(i).seg == l.seg; i--) { b = pts.get(i); if (l.d - b.d >= 15) break; }
        if (b == null) return null;
        double rel = bearing(l, a) - bearing(b, l);
        return new double[]{hav(l.lat, l.lon, a.lat, a.lon), ((rel % 360) + 360) % 360};
    }

    private static double bearing(Pt a, Pt b) {
        return Math.toDegrees(Math.atan2((b.lon - a.lon) * Math.cos(Math.toRadians(a.lat)), b.lat - a.lat));
    }

    public static double hav(double la1, double lo1, double la2, double lo2) {
        double r = Math.PI / 180, a = Math.sin((la2 - la1) * r / 2), b = Math.sin((lo2 - lo1) * r / 2);
        double h = a * a + Math.cos(la1 * r) * Math.cos(la2 * r) * b * b;
        return 2 * 6371008.8 * Math.asin(Math.min(1, Math.sqrt(h)));
    }
}
