package id.jejak.lari;

import java.util.List;

/** Tanjakan dan turunan dari data ketinggian permukaan bumi. Tanpa kelas Android supaya bisa dites di JVM. */
public final class Climb {
    static final double STEP = 20;             // meter antar contoh di sepanjang rute
    static final double SWING = 4;             // naik turun sekecil ini dianggap derau data
    public double up, down, low, high;
    public double[] line;                      // ketinggian yang dihaluskan, tiap `step` meter
    public double step;

    /** Titik berjarak sama di sepanjang rute, lat lon berselang-seling. null kalau terlalu pendek. */
    public static double[] walk(List<RunEngine.Pt> p) {
        if (p.size() < 2) return null;
        double from = p.get(0).d, len = p.get(p.size() - 1).d - from;
        if (len < 100) return null;
        int n = (int) Math.round(len / STEP) + 1; double[] o = new double[n * 2];
        for (int i = 0, k = 1; i < n; i++) {
            double at = from + len * i / (n - 1);
            while (k < p.size() - 1 && p.get(k).d < at) k++;
            RunEngine.Pt a = p.get(k - 1), b = p.get(k);
            double f = b.d <= a.d ? 1 : Math.max(0, Math.min(1, (at - a.d) / (b.d - a.d)));
            o[i * 2] = a.lat + (b.lat - a.lat) * f; o[i * 2 + 1] = a.lon + (b.lon - a.lon) * f;
        }
        return o;
    }

    /** @param raw ketinggian mentah berjarak sama, @param len panjang rute (m) */
    public static Climb of(double[] raw, double len) {
        Climb c = new Climb(); int n = raw.length; c.step = len / (n - 1);
        // Buang duri dengan nilai tengah 5 contoh, lalu ratakan dua kali sekitar 140 m.
        double[] v = new double[n];
        for (int i = 0; i < n; i++) { double[] w = java.util.Arrays.copyOfRange(raw, Math.max(0, i - 2), Math.min(n, i + 3)); java.util.Arrays.sort(w); v[i] = w[w.length / 2]; }
        for (int t = 0; t < 2; t++) {
            double[] o = new double[n];
            for (int i = 0; i < n; i++) {
                int r = Math.min(3, Math.min(i, n - 1 - i)); double q = 0; // jendela mengecil di ujung supaya ujungnya tidak tertarik
                for (int j = i - r; j <= i + r; j++) q += v[j];
                o[i] = q / (2 * r + 1);
            }
            v = o;
        }
        c.line = v; c.low = 1e9; c.high = -1e9;
        for (double q : v) { c.low = Math.min(c.low, q); c.high = Math.max(c.high, q); }
        // Naik atau turun baru dihitung setelah berbalik lebih dari SWING.
        double base = v[0], top = v[0], bot = v[0]; int dir = 0;
        for (double q : v) {
            if (dir >= 0 && q > top) top = q;
            if (dir <= 0 && q < bot) bot = q;
            if (dir == 0) { if (q - bot >= SWING) { dir = 1; base = bot; top = q; } else if (top - q >= SWING) { dir = -1; base = top; bot = q; } }
            else if (dir > 0 && top - q >= SWING) { c.up += top - base; base = top; bot = q; dir = -1; }
            else if (dir < 0 && q - bot >= SWING) { c.down += base - bot; base = bot; top = q; dir = 1; }
        }
        if (dir > 0) c.up += top - base; else if (dir < 0) c.down += base - bot;
        return c;
    }

    /** Ketinggian halus pada jarak d meter dari awal. */
    public double at(double d) {
        double i = Math.max(0, Math.min(line.length - 1, d / step)); int a = (int) Math.min(line.length - 2, i);
        return line[a] + (line[a + 1] - line[a]) * (i - a);
    }

    /** Baca satu petak terrarium 256 x 256: ketinggian = merah * 256 + hijau + biru / 256 - 32768. x dan y dalam piksel. */
    public static double read(int[] px, double x, double y) {
        x = Math.max(0, Math.min(255, x - 0.5)); y = Math.max(0, Math.min(255, y - 0.5));
        int a = Math.min(254, (int) x), b = Math.min(254, (int) y); double f = x - a, g = y - b;
        return (m(px[b * 256 + a]) * (1 - f) + m(px[b * 256 + a + 1]) * f) * (1 - g) + (m(px[b * 256 + 256 + a]) * (1 - f) + m(px[b * 256 + 257 + a]) * f) * g;
    }
    private static double m(int c) { return (c >> 16 & 255) * 256 + (c >> 8 & 255) + (c & 255) / 256.0 - 32768; }
}
