import id.jejak.lari.*;
import java.util.*;

public class EngineTest {
    static int fail;
    static void check(String n, boolean ok, String info) { System.out.println((ok ? "OK   " : "GAGAL ") + n + "  " + info); if (!ok) fail++; }
    static final double LA = -7.5, LO = 110.8, MLAT = 111195.08, MLON = MLAT * Math.cos(Math.toRadians(LA));

    /** Lintasan 400 m (lurus 100 m, tikungan jari-jari 31,83 m), noise GPS berkorelasi. */
    static double[] track(double s) {
        s %= 400; double r = 100 / Math.PI;
        if (s < 100) return new double[]{s, 0};
        if (s < 200) { double a = (s - 100) / r; return new double[]{100 + r * Math.sin(a), r - r * Math.cos(a)}; }
        if (s < 300) return new double[]{300 - s, 2 * r};
        double a = (s - 300) / r; return new double[]{-r * Math.sin(a), r + r * Math.cos(a)};
    }
    static double[] line(double s) { return new double[]{s, 0}; }

    static RunEngine sim(boolean loop, double meters, double v, double sigma, long seed, int stopAt, int stopSec) {
        RunEngine e = new RunEngine(); e.start(0);
        Random r = new Random(seed); double nx = 0, ny = 0, s = 0, rho = 0.95; int stopped = 0;
        for (long t = 1000; s < meters; t += 1000) {
            boolean st = stopAt > 0 && s >= stopAt && stopped < stopSec;
            if (st) stopped++; else s += v;
            nx = rho * nx + Math.sqrt(1 - rho * rho) * sigma * r.nextGaussian();
            ny = rho * ny + Math.sqrt(1 - rho * rho) * sigma * r.nextGaussian();
            double[] p = loop ? track(s) : line(s);
            float sp = (float) Math.max(0, (st ? 0 : v) + 0.15 * r.nextGaussian());
            e.onFix(LA + (p[1] + ny) / MLAT, LO + (p[0] + nx) / MLON, 100, (float) Math.max(3, sigma * 1.5), sp, t, t);
            now = t;
        }
        return e;
    }
    static long now;

    public static void main(String[] a) {
        for (double sg : new double[]{0, 2, 4}) for (boolean loop : new boolean[]{false, true}) {
            double worst = 0, sum = 0; int n = 20;
            for (int i = 0; i < n; i++) { double er = (sim(loop, 5000, 2.7, sg, i, 0, 0).dist - 5000) / 50; sum += er; if (Math.abs(er) > Math.abs(worst)) worst = er; }
            check("jarak 5 km " + (loop ? "lintasan" : "lurus") + " noise " + sg + " m", Math.abs(worst) < 3, String.format("rata2 %+.2f%% terburuk %+.2f%%", sum / n, worst));
        }
        for (double[] q : new double[][]{{5, 25}, {5, 29}, {10, 5}, {7, 15}}) {
            RunEngine w = new RunEngine(); w.start(0); int n = (int) (3000 / q[0]);
            for (int t = 1; t <= n; t++) w.onFix(LA, LO + t * q[0] / MLON, 0, (float) q[1], (float) q[0], t * 1000L, t * 1000L);
            check("titik bagus tidak terbuang, " + q[0] + " m/s akurasi " + q[1], Math.abs(w.dist - 3000) < 90, String.format("%.0f dari 3000 m", w.dist));
        }
        RunEngine e = sim(false, 3000, 2.7, 2, 1, 1500, 60);
        double expect = 3000 / 2.7;
        for (int i = 0; i < 6; i++) { RunEngine z = sim(false, 3000, 2.7, 2, 50 + i, 1500, 60); System.out.println("     jeda seed " + i + ": " + z.moving(now) / 1000.0 + " dari " + expect + ", total " + now / 1000); }
        check("jeda otomatis 60 dtk", Math.abs(e.moving(now) / 1000.0 - expect) < 8, "bergerak " + e.moving(now) / 1000 + " s, harusnya " + Math.round(expect));
        check("split", e.kmMarks.size() >= 2 && Math.abs(e.splitSec(0) - 370) < 12, "km1 " + Fmt.pace(e.splitSec(0)) + " harusnya 6:10");
        check("pace kini", Math.abs(e.currentPace(now) - 370) < 40, Fmt.pace(e.currentPace(now)));
        long b = RunEngine.best(e.pts, 1000);
        check("km tercepat", b > 340000 && b <= 372000, Fmt.time(b));

        RunEngine s = new RunEngine(); s.autoPause = false; s.start(0); Random r = new Random(3); double x = 0, y = 0;
        for (int t = 1; t <= 600; t++) { x = .95 * x + r.nextGaussian(); y = .95 * y + r.nextGaussian(); s.onFix(LA + y / MLAT, LO + x / MLON, 0, 6, (float) Math.abs(r.nextGaussian() * .12), t * 1000L, t * 1000L); }
        check("diam 10 menit tidak menambah jarak", s.dist < 20, String.format("%.1f m", s.dist));

        RunEngine j = new RunEngine(); j.start(0);
        for (int t = 1; t <= 100; t++) j.onFix(LA, LO + ((t == 50 ? 800 : 0) + t * 3) / MLON, 0, 5, 3, t * 1000L, t * 1000L);
        check("loncatan GPS dibuang", Math.abs(j.dist - 297) < 10, String.format("%.1f m", j.dist));

        RunEngine p = new RunEngine(); p.start(0);
        for (int t = 1; t <= 100; t++) p.onFix(LA, LO + t * 3 / MLON, 0, 5, 3, t * 1000L, t * 1000L);
        double d0 = p.dist; p.pause(100000); p.resume(400000);
        for (int t = 401; t <= 500; t++) p.onFix(LA + 0.01, LO + t * 3 / MLON, 0, 5, 3, t * 1000L, t * 1000L);
        check("pindah saat jeda tidak dihitung", Math.abs(p.dist - 2 * d0) < 6 && p.moving(500000) == 200000, String.format("%.1f m, %d ms", p.dist, p.moving(500000)));
        check("segmen baru setelah jeda", p.pts.get(p.pts.size() - 1).seg == 1, "");

        RunEngine q = new RunEngine(); q.restore(e.pts, 0);
        check("pulih setelah aplikasi mati", q.dist == e.dist && q.kmMarks.equals(e.kmMarks), Fmt.km(q.dist));
        String g = Fmt.gpx(e.pts, "Lari <pagi> & sore", 200);
        check("gpx", g.contains("<trkpt lat=\"-7.5") && g.contains("&lt;pagi>"), g.length() + " byte");
        check("format", Fmt.km(999.9).equals("0,99") && Fmt.pace(359.7).equals("6:00") && Fmt.time(3753000).equals("1:02:33") && Fmt.spokenTime(760000).equals("12 menit 40 detik"), "");
        Interval v = new Interval(120, 60, 3);
        check("interval total", v.total() == 480000, "" + v.total());
        check("interval fase", v.phase(0) == 0 && v.phase(119999) == 0 && v.phase(120000) == 1 && v.phase(180000) == 2 && v.phase(479999) == 4 && v.phase(480000) == -1, "");
        check("interval sisa", v.left(0) == 120000 && v.left(130000) == 50000 && v.left(479000) == 1000, "");
        check("interval parse", Interval.parse("120,60,3").total() == 480000 && Interval.parse("0,60,3") == null && Interval.parse("x") == null && Interval.parse(null) == null, "");
        Calendar c = Calendar.getInstance(); c.clear(); c.set(2026, Calendar.JANUARY, 31, 23, 59, 59); long t1 = c.getTimeInMillis();
        c.clear(); c.set(2026, Calendar.FEBRUARY, 1); long t2 = c.getTimeInMillis(); c.clear(); c.set(2026, Calendar.FEBRUARY, 28, 6, 0); long t3 = c.getTimeInMillis();
        c.clear(); c.set(2025, Calendar.DECEMBER, 31, 20, 0); long t0 = c.getTimeInMillis();
        long[] st = {t3, t2, t1, t0}; double[] di = {5000, 3000, 2000, 7000}; long[] mv = {1800000, 1200000, 700000, 2800000};
        Recap f = Recap.of(st, di, mv, Recap.startOf(t2, false), false);
        check("rekap Februari", f.dist == 8000 && f.prev == 2000 && f.runs == 2 && f.bars.length == 28 && f.bars[0] == 3000 && f.bars[27] == 5000 && f.pace.get(0) == 400 && f.pace.get(1) == 360, f.title + ", sebelumnya " + f.prevTitle);
        Recap yr = Recap.of(st, di, mv, Recap.startOf(t2, true), true);
        check("rekap 2026", yr.dist == 10000 && yr.prev == 7000 && yr.bars[0] == 2000 && yr.bars[1] == 8000 && yr.title.equals("2026") && yr.pace.size() == 2, "");
        v12();
        try { v14(); } catch (Exception ex) { ex.printStackTrace(); check("v14", false, "" + ex); }
        sky();
        pace();
        if (fail > 0) System.exit(1);
    }

    static void v12() {
        Calendar c = Calendar.getInstance();
        Coach g = new Coach(390); int said = 0; long firstAt = -1;
        for (long m = 0; m <= 180000; m += 1000) if (g.step(m, 420) == -1) { said++; if (firstAt < 0) firstAt = m; }
        check("penjaga pace: lambat", firstAt == 30000 && said == 3, said + " kali, pertama " + firstAt);
        g = new Coach(390); said = 0; for (long m = 0; m <= 300000; m += 1000) said += Math.abs(g.step(m, m / 1000 % 40 < 20 ? 400 : 420));
        check("penjaga pace: sebentar saja tidak ditegur", said == 0, "" + said);
        g = new Coach(390); said = 0; for (long m = 0; m <= 40000; m += 1000) said += g.step(m, 350); check("penjaga pace: cepat", said == 1, "");
        RunEngine slow = sim(false, 2000, 2.5, 0, 1, 0, 0), fast = sim(false, 1500, 3, 0, 1, 0, 0);
        Integer ld = Coach.lead(slow.pts, fast.pts), lb = Coach.lead(fast.pts, sim(false, 1000, 2.5, 0, 1, 0, 0).pts);
        check("lawan: di depan", ld != null && Math.abs(ld - 100) <= 3, ld + " s, " + Coach.leadText(ld));
        check("lawan: di belakang", lb != null && Math.abs(lb + 67) <= 3, lb + " s, " + Coach.leadText(lb));
        check("lawan: jarak habis", Coach.lead(fast.pts, slow.pts) == null, "");
        RunEngine hm = new RunEngine(); hm.start(0);
        for (int t = 1; t <= 200; t++) hm.onFix(LA + (t > 100 ? (t - 100) * 3 : 0) / MLAT, LO + Math.min(t, 100) * 3 / MLON, 0, 5, 3, t * 1000L, t * 1000L);
        double[] hh = hm.home();
        check("arah pulang", Math.abs(hh[0] - 421) < 8 && Math.abs(hh[1] - 225) < 4, String.format("%.0f m, %.0f derajat", hh[0], hh[1]));
        check("arah pulang lurus", Math.abs(slow.home()[1] - 180) < 2 && new RunEngine().home() == null, "");
        for (double sg : new double[]{0, 2, 4}) {
            double worst = 0; Random rr = new Random(9);
            for (int i = 0; i < 20; i++) {
                RunEngine z = new RunEngine(); z.start(0); double nx = 0, ny = 0, rho = 0.77;
                for (int t = 5; t * 2.7 < 5000; t += 5) {
                    nx = rho * nx + Math.sqrt(1 - rho * rho) * sg * rr.nextGaussian(); ny = rho * ny + Math.sqrt(1 - rho * rho) * sg * rr.nextGaussian();
                    double[] q = track(t * 2.7); z.onFix(LA + (q[1] + ny) / MLAT, LO + (q[0] + nx) / MLON, 0, (float) Math.max(3, sg * 1.5), 2.7f, t * 1000L, t * 1000L);
                }
                double er = (z.dist - 5000) / 50; if (Math.abs(er) > Math.abs(worst)) worst = er;
            }
            check("hemat baterai, lintasan noise " + sg, Math.abs(worst) < 5, String.format("terburuk %+.2f%%", worst));
        }
        check("rencana", Plan.session(0).run == 60 && Plan.session(23).run == 1800 && Plan.session(24).run == 1800 && Plan.week(3) == 2 && Plan.week(24) == 8, Plan.text(Plan.session(0)));
        c.clear(); c.set(2026, Calendar.DECEMBER, 22, 5, 0); long tue = c.getTimeInMillis();
        long n1 = Plan.next(tue, Plan.DAYS, 6), n2 = Plan.next(n1, Plan.DAYS, 6), n3 = Plan.next(n2, Plan.DAYS, 6);
        check("pengingat", n1 - tue == 3600000 && n2 - n1 == 2 * 86400000L && n3 - n2 == 3 * 86400000L && Plan.next(tue, 0, 6) == -1, "");
        long dy = 86400000L; // 22 Des 2026 = Selasa
        check("streak", Plan.streak(new long[]{tue, tue - 7 * dy, tue - 14 * dy, tue - 28 * dy}, new double[]{5000, 15000, 16000, 20000}, 15000, tue) == 2
                && Plan.streak(new long[]{tue, tue - 7 * dy}, new double[]{15000, 15000}, 15000, tue) == 2 && Plan.streak(new long[0], new double[0], 15000, tue) == 0, "");
    }

    static List<RunEngine.Pt> walk(double[][] q, double noise, long seed) {
        List<RunEngine.Pt> l = new ArrayList<>(); Random r = new Random(seed); double d = 0;
        for (int i = 0; i + 1 < q.length; i++) {
            double len = Math.hypot(q[i + 1][0] - q[i][0], q[i + 1][1] - q[i][1]);
            for (double s = 0; s < len; s += 10) {
                RunEngine.Pt p = new RunEngine.Pt(); double f = s / len;
                p.lat = LA + (q[i][1] + (q[i + 1][1] - q[i][1]) * f + noise * r.nextGaussian()) / MLAT;
                p.lon = LO + (q[i][0] + (q[i + 1][0] - q[i][0]) * f + noise * r.nextGaussian()) / MLON; p.d = d; d += 10; l.add(p);
            }
        }
        return l;
    }

    static short[] song(double bpm, int rate, int sec, boolean hat, long seed) {
        short[] o = new short[rate * sec]; Random r = new Random(seed); double beat = 60.0 / bpm * rate;
        for (int i = 0; i < o.length; i++) {
            double k = i % beat / rate, h = i % (beat / 2) / rate, t = i / (double) rate;
            double v = 9000 * Math.exp(-k * 18) * Math.sin(2 * Math.PI * 60 * k) + (hat ? 2500 * Math.exp(-h * 60) * r.nextGaussian() : 0) + 1800 * Math.sin(2 * Math.PI * 330 * t) + 500 * r.nextGaussian();
            o[i] = (short) Math.max(-32768, Math.min(32767, v));
        }
        return o;
    }

    static void v14() throws Exception {
        String f0 = "Protokoll 180 - SYNTH\u039eTIK\u039bOS.mp3";
        check("durasi dari teks", Fmt.millis("3.17") == 197000 && Fmt.millis("1:02:03") == 3723000 && Fmt.millis("104 jt pemutaran") == 0 && Fmt.millis("2019") == 0 && Fmt.millis(null) == 0, "");
        check("nama lagu, tag rusak", Arrays.equals(Fmt.song(f0, "\u5072\u6f74\u6f6b", null), new String[]{"Protokoll 180", "SYNTH\u039eTIK\u039bOS"}), "");
        check("nama lagu, tag benar", Arrays.equals(Fmt.song("Apa_ Kabar - Budi (1).mp3", "Apa? Kabar", "Budi"), new String[]{"Apa? Kabar", "Budi"}), "");
        check("nama lagu, tanpa artis", Arrays.equals(Fmt.song("Pagi.mp3", null, null), new String[]{"Pagi", null}), "");
        long day = 86400000L;
        check("prediksi", Math.abs(Predict.time(5000, 1500000, 10000) - 3127400) < 2000 && Predict.time(5000, 1500000, 5000) == 1500000, Fmt.time(Predict.time(5000, 1500000, 10000)));
        long[] st = {100 * day, 90 * day, 20 * day}, mv = {1800000, 1500000, 1000000}; double[] di = {5000, 5000, 5000};
        check("prediksi 6 minggu", Predict.at(st, di, mv, 5000, 100 * day) == 1500000 && Predict.at(st, di, mv, 5000, 10 * day) == -1 && Predict.trend(st, di, mv, 5000, 9).equals(Arrays.asList(1000.0, 1500.0, 1500.0)), "");

        StringBuilder sb = new StringBuilder(); boolean all = true;
        for (double b : new double[]{84, 96, 110, 124, 140, 158, 172}) for (boolean hat : new boolean[]{false, true}) {
            int g = Tempo.bpm(song(b, 22050, 30, hat, 3), 22050 * 30, 22050); boolean good = Tempo.off(g, b) <= 2 || Math.abs(g * 2 - b) <= 3 || Math.abs(g - b * 2) <= 3; all &= good; sb.append((int) b).append('>').append(g).append(' ');
        }
        check("tempo lagu", all, sb.toString());
        Random rn = new Random(1); short[] noise = new short[22050 * 20]; for (int i = 0; i < noise.length; i++) noise[i] = (short) (3000 * rn.nextGaussian());
        check("tempo: derau dan hening", Tempo.bpm(noise, noise.length, 22050) == 0 && Tempo.bpm(new short[22050 * 20], 22050 * 20, 22050) == 0, "" + Tempo.bpm(noise, noise.length, 22050));
        int[] bp = {100, 0, 86, 168};
        check("pilih lagu", Tempo.pick(bp, 170, Arrays.asList()) == 2 | Tempo.pick(bp, 170, Arrays.asList()) == 3 && Tempo.pick(bp, 105, Arrays.asList()) == 0 && Tempo.pick(new int[]{0, 0}, 160, Arrays.asList()) == -1 && Tempo.pick(new int[]{165}, 160, Arrays.asList(0)) == 0, "");
        Tempo.Steps sp = new Tempo.Steps(); for (int i = 0; i < 120; i++) sp.add(i * 353L);
        check("irama langkah", Math.abs(sp.spm(119 * 353L) - 170) <= 1 && sp.spm(119 * 353L + 5000) == 0 && sp.total == 120, "" + sp.spm(119 * 353L));

        // Langkah menggantikan GPS yang belum dapat atau hilang.
        RunEngine wk = new RunEngine(); wk.start(0);
        for (int i = 1; i <= 100; i++) wk.step(0.7, i * 500L);
        check("langkah tanpa GPS", Math.abs(wk.dist - 70) < 1e-6 && wk.pts.isEmpty() && wk.stepping(), "" + wk.dist);
        long tn = 50000; for (int i = 0; i <= 40; i++, tn += 1000) { wk.onFix(LA + i * 3 / MLAT, LO, 0, 5, 3, tn, tn); wk.step(0.7, tn); wk.step(0.7, tn + 400); }
        double gd = wk.dist; check("GPS datang, langkah tidak dihitung dobel", !wk.stepping() && gd > 180 && gd < 194 && Math.abs(wk.byStep - 70) < 1e-6, "" + gd);
        for (int i = 0; i < 60; i++, tn += 500) wk.step(0.7, tn);
        double hd = wk.dist - gd; check("GPS hilang, langkah melanjutkan", wk.stepping() && Math.abs(hd - 62 * 0.7) < 1e-6, "" + hd);
        int sg = wk.pts.get(wk.pts.size() - 1).seg; wk.onFix(LA + 160 / MLAT, LO, 0, 5, 3, tn, tn); double jd = wk.dist;
        check("GPS kembali tanpa loncat", Math.abs(jd - gd - hd) < 1e-6 && wk.pts.get(wk.pts.size() - 1).seg > sg, "" + jd);
        wk.pause(tn); wk.step(0.7, tn + 100); check("jeda mengabaikan langkah", wk.dist == jd, "");
        RunEngine sk = new RunEngine(); sk.start(0); for (int i = 0; i < 5; i++) sk.onFix(LA + i * 3 / MLAT, LO, 0, 5, 3, i * 1000, i * 1000);
        for (int i = 0; i < 2000; i++) sk.step(0.9, 20000 + i * 100L); for (int i = 0; i < 5; i++) sk.onFix(LA + (90 + i * 3) / MLAT, LO, 0, 5, 3, 230000 + i * 1000, 230000 + i * 1000);
        check("perkiraan langkah bukan rekor", sk.dist > 1800 && sk.kmMarks.size() == 1 && RunEngine.best(sk.pts, 1000) == -1, "" + sk.dist);

        // Misi: Rabu 16 Des 2026 siang, minggu mulai Senin 14 Des.
        Calendar mc = Calendar.getInstance(); mc.clear(); mc.set(2026, 11, 16, 12, 0); long mn = mc.getTimeInMillis(), hari = 86400000L;
        long[] ms = {mn - 10 * hari, mn - 2 * hari, mn - hari, mn - 7200000L}; double[] md = {4200, 5100, 600, 5200}; long[] mb = {400000, 470000, 0, 415000};
        List<Mission> mw = Mission.week(ms, md, 15, mn), ml = Mission.levels(md, mb);
        check("misi mingguan", mw.size() == 3 && mw.get(0).note.equals("2 dari 3 lari") && mw.get(1).note.equals("10,9 dari 15 km") && !mw.get(1).done && Mission.week(ms, md, 10, mn).get(1).done, mw.get(0).note + " | " + mw.get(1).note + " | " + mw.get(2).title);
        String third = mw.get(2).key, next = Mission.week(ms, md, 15, mn + 7 * hari).get(2).key;
        check("misi berganti tiap minggu", !third.equals(next) && Mission.week(ms, md, 15, mn + 4 * hari).get(2).key.equals(third) && Mission.week(ms, md, 15, mn + 7 * hari).get(0).note.equals("0 dari 3 lari"), third + " lalu " + next);
        check("tingkat", ml.get(0).title.equals("Total 25 km") && ml.get(0).level == 2 && ml.get(1).title.equals("Sekali lari 10 km") && ml.get(1).runKm == 10 && ml.get(2).level == 1 && ml.get(3).title.equals("1 km di bawah 6:30") && ml.get(3).level == 2, ml.get(3).title);
        List<String> me = Mission.earned(ms, md, mb, 3, 10, mn), mf = Mission.earned(new long[]{mn}, new double[]{1050}, new long[]{450000}, 0, 15, mn);
        check("misi selesai", me.contains("Lari 2 kali") && me.contains("Kumpulkan 10 km") && Mission.earned(ms, md, mb, 2, 15, mn).isEmpty() && mf.contains("Lari pertama 1 km") && Mission.levels(new double[0], new long[0]).size() == 4, me + " " + mf);

        double[][] loop = {{0, 0}, {800, 0}, {800, 600}, {0, 600}, {0, 0}}, other = {{0, 0}, {800, 0}, {800, -600}, {0, -600}, {0, 0}}, rev = {{0, 0}, {0, 600}, {800, 600}, {800, 0}, {0, 0}};
        double[] s1 = Route.sig(walk(loop, 0, 1)), s2 = Route.sig(walk(loop, 5, 2)), s3 = Route.sig(walk(other, 0, 3)), s4 = Route.sig(walk(rev, 0, 4));
        check("rute sama", Route.same(s1, 2800, s2, 2900) && !Route.same(s1, 2800, s3, 2800) && !Route.same(s1, 2800, s4, 2800) && !Route.same(s1, 2800, s2, 3400), "");
        check("sidik rute", Arrays.equals(Route.parse(Route.text(Route.parse(Route.text(s1)))), Route.parse(Route.text(s1))) && Route.parse("") == null && Route.parse("1 x") == null && Math.abs(Route.length(s1) - 2800) < 90, String.format("%.0f m", Route.length(s1)));
        check("keluar rute", Route.away(s1, LA, LO + 400 / MLON) < 3 && Math.abs(Route.away(s1, LA - 100 / MLAT, LO + 400 / MLON) - 100) < 4, "");

        Route.Net net = new Route.Net(); int raw = 0, small = 0; int[] kinds = new int[11]; int tx = 0, ty = 0;
        for (java.io.File f : new java.io.File("test/petak").listFiles()) {
            byte[] b = java.nio.file.Files.readAllBytes(f.toPath()); raw += b.length;
            if (b[0] == 31) b = new java.util.zip.GZIPInputStream(new java.io.ByteArrayInputStream(b)).readAllBytes();
            MapTile m = MapTile.fromMvt(b, 14, 1); byte[] p = m.pack(1); small += p.length; MapTile u = MapTile.unpack(p);
            boolean eq = u.feats.size() == m.feats.size();
            for (int i = 0; eq && i < m.feats.size(); i++) { MapTile.Feat x = m.feats.get(i), y = u.feats.get(i); kinds[x.kind]++; eq = x.kind == y.kind && x.rank == y.rank && Objects.equals(x.name, y.name) && Arrays.deepEquals(x.parts, y.parts); }
            check("petak bolak-balik " + f.getName(), eq, m.feats.size() + " bentuk");
            String[] n = f.getName().split("_"); tx = Integer.parseInt(n[0]); ty = Integer.parseInt(n[1]); net.add(u, tx, ty);
        }
        check("petak diringkas", small < raw / 3, raw / 1024 + " KB jadi " + small / 1024 + " KB, " + Arrays.toString(kinds));
        boolean broke = false; try { MapTile.unpack(new byte[]{1, 2, 3, 4, 5}); } catch (java.io.IOException e) { broke = true; }
        check("petak rusak ditolak", broke, "");
        check("proyeksi", Math.abs(MapTile.lat(MapTile.wy(-7.7956)) + 7.7956) < 1e-9 && Math.abs(MapTile.lon(MapTile.wx(110.37)) - 110.37) < 1e-9, "");
        long tl = System.nanoTime(); net.link(); tl = (System.nanoTime() - tl) / 1000000;
        // Pasangan titik acak 0,3 sampai 1,5 km di pusat kota, termasuk yang menyeberang petak.
        Random q = new Random(7); int ok = 0, n = 60; double ratio = 0; long t0 = System.nanoTime();
        for (int i = 0; i < n; i++) {
            double k = 1 << 14, x0 = 13215.06, y0 = 8547.06; // titik di dalam empat petak yang tersedia
            double la = MapTile.lat((y0 + q.nextDouble() * 1.88) / k), lo = MapTile.lon((x0 + q.nextDouble() * 1.88) / k), an = q.nextDouble() * 6.28, dd = 300 + q.nextDouble() * 1200;
            double lb = la + dd * Math.sin(an) / MLAT, lob = lo + dd * Math.cos(an) / MLON, bx = MapTile.wx(lob) * k - x0, by = MapTile.wy(lb) * k - y0;
            if (bx < 0 || by < 0 || bx > 1.88 || by > 1.88) { i--; continue; }
            double[] r = net.path(la, lo, lb, lob); if (r != null) { ok++; ratio += Route.length(r) / dd; }
        }
        check("jalur di jalan", ok >= 54 && ratio / ok < 1.7, ok + "/" + n + " ketemu, rata-rata " + String.format("%.2f", ratio / ok) + "x garis lurus, " + (System.nanoTime() - t0) / n / 1000000 + " ms, jaringan " + tl + " ms, " + net.size() + " simpul");

    }

    static void sky() {
        // Status satelit: dihitung dari yang dipakai, bukan sekadar yang terdengar (kasus HP user 21 Des: 37 terdengar, 0 dipakai).
        Sky sk = new Sky();
        check("satelit belum lapor", sk.word().equals("Mencari GPS") && sk.tip(true, false).isEmpty(), sk.word());
        float[] c0 = {0, 0, 0}; boolean[] f0 = new boolean[3];
        sk.read(c0, f0, 3);
        check("satelit tidak terdengar", sk.word().equals("Belum ada sinyal satelit") && sk.tip(true, false).contains("tanpa atap"), sk.tip(true, false));
        float[] c1 = {20, 22, 30, 18, 19}; boolean[] f1 = new boolean[5];
        sk.read(c1, f1, 5);
        check("sinyal lemah", sk.word().equals("Sinyal satelit lemah") && sk.tip(true, true).contains("terbuka"), sk.heard + " terdengar, " + sk.strong + " kuat");
        float[] c2 = {33, 35, 31, 30, 29, 20}; boolean[] f2 = {true, true, false, false, false, false};
        boolean ch = sk.read(c2, f2, 6);
        check("membaca orbit tanpa internet", ch && sk.word().equals("Mencari GPS, 2 dari 4 satelit siap") && sk.tip(true, false).contains("Nyalakan internet"), sk.word());
        check("membaca orbit dengan internet", sk.tip(true, true).contains("diunduh") && sk.tip(false, false).isEmpty(), sk.tip(true, true));
        check("laporan sama tidak dicatat ulang", !sk.read(c2, f2, 6), "");
        boolean[] f3 = {true, true, true, true, true, false};
        sk.read(c2, f3, 6);
        check("hampir dapat posisi", sk.word().equals("Hampir dapat posisi, 5 satelit dipakai") && sk.tip(true, false).isEmpty(), sk.word());
        sk.reset();
        check("reset satelit", sk.heard == -1 && sk.word().equals("Mencari GPS"), "");
    }

    /** Lagu ditulis "artis/judul". */
    /** Berjalan ke arah tertentu (derajat dari utara) dengan HP terpasang miring di saku. */
    static void rot(Heading h, double deg, double mount, long ms) {
        double a = Math.toRadians(90 - deg + mount) / 2, b = Math.toRadians(80) / 2; // putar di sumbu tegak, lalu HP berdiri 80 derajat
        double zw = Math.cos(a), zz = Math.sin(a), xw = Math.cos(b), xx = Math.sin(b);
        h.turn(zw * xx, zz * xx, zz * xw, zw * xw, ms);
    }
    static double wrap(double a) { return Math.atan2(Math.sin(a), Math.cos(a)); }

    static void lost() {
        Heading h = new Heading(); long t = 0;
        check("arah belum siap", Double.isNaN(h.now(0)), "");
        for (int i = 0; i < 20; i++, t += 1000) { for (int k = 0; k < 10; k++) rot(h, 90, 37, t + k * 100); h.course(90, 3, t + 900); }
        check("arah timur", Math.abs(wrap(h.now(t))) < 0.02, "" + h.now(t));
        for (int k = 0; k < 50; k++) rot(h, 0, 37, t += 100);
        check("belok ke utara tanpa GPS", Math.abs(wrap(h.now(t) - Math.PI / 2)) < 0.03, "" + h.now(t));
        check("arah kedaluwarsa", Double.isNaN(h.now(t + 5000)), "");
        for (int k = 0; k < 50; k++) h.turn(0, 0, 0, 1, t += 100);
        check("HP pindah posisi, arah tidak dipakai", Double.isNaN(h.now(t)), "");

        // Lari ke timur 200 m dengan GPS, lalu terowongan: timur 100 m, utara 100 m. Arah sengaja meleset 10 derajat.
        RunEngine e = new RunEngine(); e.start(0); t = 0; double x = 0;
        for (; x <= 200; x += 3, t += 1000) e.onFix(LA, LO + x / MLON, 0, 4, 3, t, t);
        double gx = x - 3, off = Math.toRadians(10); long n0 = t; int before = e.pts.size(); double d0 = e.dist;
        for (int i = 0; i < 200; i++) e.step(1, t = n0 + i * 333, (i < 100 ? 0 : Math.PI / 2) + off, t);
        int est = e.pts.size() - before; RunEngine.Pt end = e.pts.get(e.pts.size() - 1);
        check("titik perkiraan saat GPS hilang", est >= 15 && end.est && Math.abs(e.dist - d0 - 200) < 1e-6 && (end.lat - LA) * MLAT > 80, est + " titik");
        t += 1000; e.onFix(LA + 100 / MLAT, LO + (gx + 100) / MLON, 0, 5, 3, t, t);
        double worst = 0;
        for (RunEngine.Pt p : e.pts) if (p.est) { double px = (p.lon - LO) * MLON - gx, py = (p.lat - LA) * MLAT; worst = Math.max(worst, Math.min(Math.hypot(Math.max(0, Math.max(-px, px - 100)), py), Math.hypot(px - 100, Math.max(0, Math.max(-py, py - 100))))); }
        check("garis perkiraan dibetulkan GPS", e.bent != null && !e.stepping() && worst < 9, String.format("meleset paling jauh %.1f m", worst));
        check("perkiraan tidak jadi rekor", RunEngine.best(e.pts, 300) == -1, "");

        // Tanpa arah: tidak menggambar tebakan, tapi lokasi gabungan boleh menolong.
        RunEngine b = new RunEngine(); b.start(0); t = 0;
        for (x = 0; x <= 100; x += 3, t += 1000) b.onFix(LA, LO + x / MLON, 0, 4, 3, t, t);
        n0 = t; before = b.pts.size();
        for (int i = 0; i < 150; i++) b.step(1, t = n0 + i * 333);
        int blind = b.pts.size() - before; double bd = b.dist;
        b.hint(LA, LO + 245 / MLON, 15, t, t); RunEngine.Pt q = b.pts.get(b.pts.size() - 1);
        check("tanpa arah tidak menebak", blind <= 1 && b.stepping() && b.dist == bd && q.est && Math.abs((q.lon - LO) * MLON - 245) < 12, blind + " titik, " + Math.round((q.lon - LO) * MLON) + " m");
        t += 6000; b.hint(LA + 900 / MLAT, LO, 15, t, t); check("loncatan Wi-Fi dibuang", b.pts.get(b.pts.size() - 1) == q, "");
        RunEngine z = new RunEngine(); z.start(0); z.step(1, 100); z.hint(LA, LO, 20, 200, 200); z.hint(LA, LO, 50, 9000, 9000);
        check("posisi awal dari lokasi gabungan", z.pts.size() == 1 && z.pts.get(0).est && z.dist == 1, "");
    }

    static void climb() {
        Random r = new Random(5); int n = 251; double[] flat = new double[n], hill = new double[n];
        for (int i = 0; i < n; i++) { double g = 1.5 * r.nextGaussian(); flat[i] = 100 + g; hill[i] = 100 + g + 60 * Math.max(0, 1 - Math.abs(i - 125) / 100.0); }
        Climb f = Climb.of(flat, 5000), h = Climb.of(hill, 5000);
        check("rute datar tidak punya tanjakan", f.up < 5 && f.down < 5, String.format("naik %.1f turun %.1f", f.up, f.down));
        check("bukit 60 m", Math.abs(h.up - 60) < 6 && Math.abs(h.down - 60) < 6 && Math.abs(h.at(2500) - 158) < 4, String.format("naik %.1f turun %.1f", h.up, h.down));
        flat[100] = 900; check("duri data dibuang", Climb.of(flat, 5000).up < 5, "");
        int[] px = new int[65536]; for (int i = 0; i < px.length; i++) { int v = (int) ((32768 + 100 + i % 256 * 0.5) * 256); px[i] = v; }
        check("baca petak ketinggian", Math.abs(Climb.read(px, 100.5, 40) - 150) < 0.01 && Math.abs(Climb.read(px, 101, 40) - 150.25) < 0.01 && Climb.read(px, 256, 256) > 227, "" + Climb.read(px, 101, 40));
        List<RunEngine.Pt> l = new ArrayList<>(); for (int i = 0; i <= 10; i++) { RunEngine.Pt p = new RunEngine.Pt(); p.lat = LA; p.lon = LO + i * 50 / MLON; p.d = i * 50; l.add(p); }
        double[] w = Climb.walk(l); check("contoh berjarak sama", w.length == 52 && Math.abs((w[3] - LO) * MLON - 20) < 0.1 && Climb.walk(l.subList(0, 2)) == null, "" + w.length);
    }

    static void latin() {
        check("latin korea", Latin.korean("사랑해요 너를").equals("saranghaeyo neoreul") && Latin.korean("좋아 좋다").equals("joa jota") && Latin.korean("한국말 음악").equals("hangungmal eumak") && Latin.korean("설날 같이").equals("seollal gachi"), Latin.korean("사랑해요 너를 좋아 좋다 한국말 음악 설날 같이"));
        check("latin bahasa", "ko".equals(Latin.lang("사랑 baby")) && "ja".equals(Latin.lang("夜に駆ける")) && "zh".equals(Latin.lang("月亮代表")) && Latin.lang("I want it") == null, "");
        check("latin rapi", Latin.tidy(" yuèliàng  wǒ de xīn").equals("Yueliang wo de xin") && Latin.split("a 19 b", "19", 3) == null, Latin.tidy("yuèliàng"));
    }
    static void taste() {
        check("lama baris lirik", Fmt.sing(2000, 40) == 2000 && Fmt.sing(9000, 40) == 3800 && Fmt.sing(0, 4) == 900, "");
        long day = 24 * 3600000L, now = 1000 * day;
        check("selera luntur separuh dalam 30 hari", Math.abs(Taste.fade(4, now - 30 * day, now) - 2) < 1e-9 && Taste.fade(4, 0, now) == 0 && Taste.fade(4, now + day, now) == 4, "");
        double h = 0; for (int i = 0; i < 100; i++) h = Taste.add(h, now, now, Taste.PLAY);
        double k = 0; for (int i = 0; i < 100; i++) k = Taste.add(k, now, now, Taste.SKIP);
        check("selera ada batasnya", h == 20 && k == -3, h + " dan " + k);
        check("dihitung suka setelah separuh lagu", Taste.liked(90000, 180000) && !Taste.liked(80000, 180000) && Taste.liked(120000, 600000) && !Taste.liked(60000, 0), "");
        java.util.function.Function<String, String> who = s -> s.split("/")[0];
        check("bibit beda artis", Taste.seeds(Arrays.asList("a/1", "a/2", "b/1", "c/1"), who, 2).equals(Arrays.asList("a/1", "b/1")), "");
        List<String> near = Arrays.asList("x/1", "x/2", "x/3", "y/1", "z/1", "a/9"), other = Arrays.asList("a/8", "y/1", "b/2");
        Map<String, Double> songs = new HashMap<>(), art = new HashMap<>(); songs.put("x/2", -1.4); art.put("a", 12.0);
        List<String> r = Taste.blend(Arrays.asList(near, other), s -> s, who, songs, art, new HashSet<>(Arrays.asList("z/1")), 10);
        check("lagu yang sering dilewati dan yang sudah ada tidak muncul", !r.contains("x/2") && !r.contains("z/1") && r.size() == 6 && new HashSet<>(r).size() == 6, r.toString());
        check("artis yang sering didengar naik", r.indexOf("a/8") <= 1 && r.indexOf("a/9") < 5, r.toString());
        check("artis sama tidak berurutan", !who.apply(r.get(0)).equals(who.apply(r.get(1))) && !who.apply(r.get(1)).equals(who.apply(r.get(2))), r.toString());
        check("tanpa riwayat, urutan asli dipakai", Taste.blend(Arrays.asList(Arrays.asList("p/1", "q/1", "s/1")), s -> s, who, new HashMap<>(), new HashMap<>(), new HashSet<>(), 2).equals(Arrays.asList("p/1", "q/1")), "");
        check("satu artis saja tetap terisi", Taste.blend(Arrays.asList(Arrays.asList("p/1", "p/2", "p/3")), s -> s, who, new HashMap<>(), new HashMap<>(), new HashSet<>(), 5).size() == 3, "");
    }

    /** Lari 6:00/km lalu ngebut ke 4:30/km: berapa detik sampai pace di layar menyusul (selisih di bawah 10 detik/km). */
    static void pace() {
        RunEngine e = new RunEngine(); e.start(0); Random r = new Random(11);
        double x = 0, nx = 0, ny = 0, rho = 0.95, sg = 3; long fast = 0, slow = 0; List<Double> seen = new ArrayList<>();
        for (long t = 1000; t <= 600000; t += 1000) {
            double v = t <= 300000 ? 1000 / 360.0 : 1000 / 270.0;
            x += v;
            nx = rho * nx + Math.sqrt(1 - rho * rho) * sg * r.nextGaussian(); ny = rho * ny + Math.sqrt(1 - rho * rho) * sg * r.nextGaussian();
            e.onFix(LA + ny / MLAT, LO + (x + nx) / MLON, 100, 5, (float) (v + 0.2 * r.nextGaussian()), t, t);
            if (t > 120000 && t <= 300000) seen.add(e.livePace(t));
            if (t > 300000 && fast == 0 && Math.abs(e.livePace(t) - 270) < 10) fast = t - 300000;
            if (t > 300000 && slow == 0 && Math.abs(e.currentPace(t) - 270) < 10) slow = t - 300000;
        }
        check("pace layar menyusul cepat", fast > 0 && fast <= 10000, "layar " + fast / 1000 + " dtk, rata-rata 30 dtk butuh " + slow / 1000 + " dtk");
        Collections.sort(seen); double lo = seen.get(seen.size() / 20), hi = seen.get(seen.size() * 19 / 20);
        check("pace layar tidak loncat", lo > 340 && hi < 380, "6:00/km, 90% waktu tampil " + Fmt.pace(lo) + " sampai " + Fmt.pace(hi));
        e.pause(600000);
        check("versi baru dikenali", Fmt.newer("1.9.3", "1.9.2") && Fmt.newer("1.10", "1.9.9") && Fmt.newer("2", "1.9.3") && !Fmt.newer("1.9.2", "1.9.2") && !Fmt.newer("1.9", "1.9.0") && !Fmt.newer("1.8.3", "1.9.2"), "");
        check("pace kosong saat jeda", e.livePace(600000) == -1, "");

        // Berhenti 25 dtk (jeda otomatis) lalu lanjut 5:30/km: pace layar harus langsung dekat, bukan merangkak dari nol.
        RunEngine g = new RunEngine(); g.start(0); double gx = 0; long back = 0;
        for (long t = 1000; t <= 200000; t += 1000) {
            double v = t <= 60000 ? 1000 / 360.0 : t <= 85000 ? 0 : 1000 / 330.0;
            gx += v;
            g.onFix(LA, LO + gx / MLON, 100, 5, (float) Math.max(0, v + (v > 0 ? 0.1 * r.nextGaussian() : 0.03)), t, t);
            if (t > 85000 && back == 0 && g.state == RunEngine.RUNNING && Math.abs(g.livePace(t) - 330) < 15) back = t - 85000;
        }
        latin(); lost(); climb(); taste();
        check("pace setelah jeda otomatis", back > 0 && back <= 6000, "dekat 5:30 setelah " + back / 1000 + " dtk lanjut lari");
    }
}
