package id.jejak.lari;

/** Arah gerak dari giroskop dan akselerometer (vektor rotasi), untuk saat GPS hilang. Tanpa kelas Android supaya bisa dites di JVM.
 *  HP bisa menghadap ke mana saja di saku atau lengan, jadi yang dipakai hanya perubahan putarannya.
 *  Selisihnya ke arah lari yang sebenarnya diukur terus dari GPS selama sinyal bagus. */
public final class Heading {
    static final long FRESH = 2000, KEEP = 180000; // putaran harus baru, dan kalibrasi berlaku 3 menit karena giroskop bergeser pelan
    private double c, s, upX, upY, upZ, calX, calY, calZ, ox, oy, n;
    private long at = -1, calAt = -1;

    /** Satu bacaan vektor rotasi (kuaternion HP ke dunia, z ke atas). */
    public void turn(double x, double y, double z, double w, long ms) {
        double q = Math.hypot(z, w);
        if (q < 0.2) return; // HP hampir telungkup: putaran mendatar tidak terdefinisi
        double cs = (w * w - z * z) / (q * q), sn = 2 * w * z / (q * q); // cos dan sin dari 2 atan2(z, w)
        double k = at < 0 || ms - at > FRESH ? 1 : 1 - Math.exp(-(ms - at) / 800.0); // ayunan lengan diratakan
        c += k * (cs - c); s += k * (sn - s);
        upX += k * (2 * (x * z - w * y) - upX); upY += k * (2 * (y * z + w * x) - upY); upZ += k * (1 - 2 * (x * x + y * y) - upZ);
        at = ms;
    }

    /** Arah lari menurut GPS, derajat searah jarum jam dari utara. */
    public void course(double deg, double speed, long ms) {
        if (speed < 1.2 || at < 0 || Math.abs(ms - at) > FRESH) return;
        if (calAt >= 0 && moved()) { ox = oy = n = 0; } // HP pindah tempat, ukur lagi dari awal
        double d = Math.toRadians(90 - deg) - Math.atan2(s, c), k = Math.max(0.1, 1 / (n + 1));
        ox += k * (Math.cos(d) - ox); oy += k * (Math.sin(d) - oy); n++;
        double g = n == 1 ? 1 : k; calX += g * (upX - calX); calY += g * (upY - calY); calZ += g * (upZ - calZ);
        calAt = ms;
    }

    /** HP berganti posisi, misalnya dikeluarkan dari saku. Selisih arahnya tidak berlaku lagi. */
    private boolean moved() {
        double a = Math.sqrt(upX * upX + upY * upY + upZ * upZ), b = Math.sqrt(calX * calX + calY * calY + calZ * calZ);
        return a == 0 || b == 0 || (upX * calX + upY * calY + upZ * calZ) / (a * b) < 0.64; // lebih dari 50 derajat
    }

    /** Arah gerak dalam radian dari timur berlawanan jarum jam. NaN kalau belum bisa dipercaya. */
    public double now(long ms) {
        if (n < 8 || at < 0 || ms - at > FRESH || ms - calAt > KEEP || Math.hypot(ox, oy) < 0.85 || moved()) return Double.NaN;
        return Math.atan2(s, c) + Math.atan2(oy, ox);
    }
}
