package id.jejak.lari;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

/** Format teks. Tanpa kelas Android. */
public final class Fmt {
    static final Locale ID = new Locale("id", "ID");

    /** Dibulatkan ke bawah supaya 0,999 km tidak tampil sebagai 1,00. */
    public static String km(double m) { return String.format(ID, "%.2f", Math.floor(m / 10 + 1e-6) / 100); }

    public static String km1(double m) { return String.format(ID, "%.1f", Math.floor(m / 100 + 1e-6) / 10); }

    public static String time(long ms) {
        long s = ms / 1000;
        return s >= 3600 ? String.format(Locale.US, "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60)
                : String.format(Locale.US, "%d:%02d", s / 60, s % 60);
    }

    /** Durasi dari teks "3:17", "3.17", atau "1.02.03". 0 kalau bukan durasi. */
    public static long millis(String t) {
        if (t == null || !t.matches("\\d{1,3}([.:]\\d{2}){1,2}")) return 0;
        long s = 0; for (String p : t.split("[.:]")) s = s * 60 + Integer.parseInt(p);
        return s * 1000;
    }

    /** Jam dan menit untuk total panjang: "12 j 40 m". */
    public static String hours(long ms) {
        long m = ms / 60000;
        return m >= 60 ? m / 60 + " j " + m % 60 + " m" : m + " menit";
    }

    public static String pace(double secPerKm) {
        if (!(secPerKm > 0) || secPerKm > 1800) return "–:––";
        long s = Math.round(secPerKm);
        return String.format(Locale.US, "%d:%02d", s / 60, s % 60);
    }

    public static String spokenTime(long ms) {
        long s = Math.round(ms / 1000.0), h = s / 3600, m = s / 60 % 60;
        s %= 60;
        return ((h > 0 ? h + " jam " : "") + (m > 0 ? m + " menit " : "") + (s > 0 ? s + " detik" : "")).trim();
    }

    public static String date(long t, String pattern) { return new SimpleDateFormat(pattern, ID).format(new Date(t)); }

    /** @param trim meter yang dibuang di awal dan akhir rute */
    public static String gpx(List<RunEngine.Pt> pts, String name, double trim) {
        SimpleDateFormat iso = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US);
        iso.setTimeZone(TimeZone.getTimeZone("UTC"));
        StringBuilder b = new StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
                + "<gpx version=\"1.1\" creator=\"Miletape\" xmlns=\"http://www.topografix.com/GPX/1/1\">\n<trk><name>"
                + name.replace("&", "&amp;").replace("<", "&lt;") + "</name><type>running</type>\n");
        double end = pts.isEmpty() ? 0 : pts.get(pts.size() - 1).d;
        int seg = -1;
        for (RunEngine.Pt p : pts) {
            if (trim > 0 && (p.d < trim || p.d > end - trim)) continue;
            if (p.seg != seg) { b.append(seg < 0 ? "<trkseg>\n" : "</trkseg>\n<trkseg>\n"); seg = p.seg; }
            b.append(String.format(Locale.US, "<trkpt lat=\"%.6f\" lon=\"%.6f\">", p.lat, p.lon));
            if (!Double.isNaN(p.alt)) b.append(String.format(Locale.US, "<ele>%.1f</ele>", p.alt));
            b.append("<time>").append(iso.format(new Date(p.wall))).append("</time></trkpt>\n");
        }
        if (seg >= 0) b.append("</trkseg>\n");
        return b.append("</trk>\n</gpx>\n").toString();
    }

    /** Judul dan artis lagu unduhan. Android kadang salah membaca tag MP3, jadi nama file "Judul - Artis.mp3" yang jadi acuan. */
    public static String[] song(String file, String title, String artist) {
        String n = file.replaceFirst("\\.[A-Za-z0-9]{2,4}$", "").replaceFirst(" \\(\\d+\\)$", "");
        int cut = n.lastIndexOf(" - ");
        String a = plain(title), b = plain(n);
        boolean ok = !a.isEmpty() && b.startsWith(a.substring(0, Math.min(12, a.length())));
        String t = ok ? title : cut > 0 ? n.substring(0, cut) : n;
        return new String[]{t, artist == null && cut > 0 ? n.substring(cut + 3) : ok ? artist : cut > 0 ? n.substring(cut + 3) : artist};
    }
    private static String plain(String s) { return s == null ? "" : s.toLowerCase(java.util.Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]", ""); }

    /** Perkiraan lama satu baris lirik dinyanyikan: dari panjang teksnya, tapi tidak lewat dari baris berikutnya. gap <= 0 = baris terakhir. */
    public static long sing(long gap, int chars) { long t = Math.max(900, chars * 95L); return gap > 0 ? Math.min(gap, t) : t; }

    /** Apakah versi a lebih baru dari b. Dibandingkan per angka, jadi 1.10 lebih baru dari 1.9.2. */
    public static boolean newer(String a, String b) {
        String[] x = a.split("\\."), y = b.split("\\.");
        for (int i = 0; i < Math.max(x.length, y.length); i++) {
            int p = i < x.length ? num(x[i]) : 0, q = i < y.length ? num(y[i]) : 0;
            if (p != q) return p > q;
        }
        return false;
    }
    private static int num(String s) { try { return Integer.parseInt(s); } catch (NumberFormatException e) { return 0; } }
}
