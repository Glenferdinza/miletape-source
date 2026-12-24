package id.jejak.lari;

import android.animation.*;
import android.content.Context;
import android.graphics.*;
import android.util.LruCache;
import android.view.*;
import android.view.animation.PathInterpolator;
import android.widget.OverScroller;
import java.util.*;
import java.util.concurrent.*;

/** Peta tiga warna. Petak digambar sekali di latar belakang jadi gambar, lalu tinggal digeser. */
final class MapView extends View {
    interface Tap { void at(double lat, double lon); }

    List<RunEngine.Pt> pts;                    // garis lari
    double[] route;                            // rute pilihan atau rute yang sedang dibuat
    double[] stops;                            // titik ketukan saat membuat rute
    boolean live, follow = true, still;        // still = tidak bisa digeser (di layar yang digulir)
    float dotAcc;                              // akurasi posisi, meter
    double dotLat = Double.NaN, dotLon;
    Tap tap;
    Runnable moved;                            // pengguna menggeser peta
    int padTop, padBottom;

    private final MapStore store;
    private final float dp = getResources().getDisplayMetrics().density, side = 256 * dp;
    private double cx = MapTile.wx(110.4), cy = MapTile.wy(-7.2), zoom = 6.2; // Jawa, sampai posisi diketahui
    private boolean placed, far;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG), bmp = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final ScaleGestureDetector pinch;
    private final GestureDetector drag;
    private final OverScroller fling;

    private static final class Pic { Bitmap b; final List<Label> l = new ArrayList<>(); }
    private static final class Label { String s; double x, y; float deg; int rank; }
    /** Dipakai bersama semua peta. Kunci memuat tema supaya terang dan gelap tidak tertukar. */
    private static final LruCache<Long, Pic> pics = new LruCache<Long, Pic>((int) Math.min(40 << 20, Runtime.getRuntime().maxMemory() / 5)) {
        @Override protected int sizeOf(Long k, Pic v) { return v.b.getByteCount() + 2000; }
    };
    private static final Set<Long> making = ConcurrentHashMap.newKeySet();
    private static final ThreadPoolExecutor art = new ThreadPoolExecutor(2, 2, 10, TimeUnit.SECONDS, new LinkedBlockingDeque<Runnable>() {
        @Override public boolean offer(Runnable r) { return offerFirst(r); } // yang terakhir diminta duluan: itu yang sedang dilihat
    });
    static { art.allowCoreThreadTimeOut(true); }
    private static volatile int gen;

    MapView(Context c) {
        super(c);
        store = MapStore.get(c);
        fling = new OverScroller(c);
        pinch = new ScaleGestureDetector(c, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override public boolean onScale(ScaleGestureDetector d) { zoomAt(Math.log(d.getScaleFactor()) / Math.log(2), d.getFocusX(), d.getFocusY()); grabbed(); return true; }
        });
        pinch.setQuickScaleEnabled(false);
        drag = new GestureDetector(c, new GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onDown(MotionEvent e) { fling.forceFinished(true); stopCam(); return true; }
            @Override public boolean onScroll(MotionEvent a, MotionEvent b, float dx, float dy) { shift(dx, dy); grabbed(); return true; }
            @Override public boolean onFling(MotionEvent a, MotionEvent b, float vx, float vy) {
                lastX = lastY = 0; fling.fling(0, 0, (int) -vx, (int) -vy, -100000, 100000, -100000, 100000); postInvalidateOnAnimation(); return true;
            }
            @Override public boolean onDoubleTap(MotionEvent e) { if (tap != null) return false; zoomAt(1, e.getX(), e.getY()); grabbed(); return true; }
            @Override public boolean onSingleTapUp(MotionEvent e) {
                if (tap == null) return false;
                double s = world(); tap.at(MapTile.lat(cy + (e.getY() - my()) / s), MapTile.lon(cx + (e.getX() - mx()) / s)); return true;
            }
        });
    }

    private int lastX, lastY;
    private void grabbed() { stopCam(); follow = false; placed = true; far = false; if (moved != null) moved.run(); }
    private double world() { return side * Math.pow(2, zoom); }
    private float mx() { return getWidth() / 2f; }
    private float my() { return padTop + (getHeight() - padTop - padBottom) / 2f; }
    private static double clamp(double v, double a, double b) { return Math.max(a, Math.min(b, v)); }

    private void shift(double dx, double dy) { double s = world(); cx = clamp(cx + dx / s, 0, 1); cy = clamp(cy + dy / s, 0.02, 0.98); invalidate(); }

    /** Peta dasar hanya mencakup Indonesia. Jangan biarkan tepinya yang kosong terlihat. */
    private void keepIn() {
        double[] b = store.area; int w = getWidth(), hh = Math.max(1, getHeight() - Math.max(0, padBottom - (int) (28 * dp)));
        if (b == null || w == 0 || cx < b[0] || cx > b[2] || cy < b[1] || cy > b[3]) return;
        zoom = Math.max(zoom, Math.log(Math.max(w / (b[2] - b[0]), hh / (b[3] - b[1])) / side) / Math.log(2) + 1e-6);
        double s = world();
        cx = clamp(cx, b[0] + mx() / s, b[2] - (w - mx()) / s); cy = clamp(cy, b[1] + my() / s, b[3] - (hh - my()) / s);
    }

    private void zoomAt(double by, float x, float y) {
        double s = world(), wx = cx + (x - mx()) / s, wy = cy + (y - my()) / s;
        zoom = clamp(zoom + by, 3.5, 18.5);
        s = world(); cx = clamp(wx - (x - mx()) / s, 0, 1); cy = clamp(wy - (y - my()) / s, 0.02, 0.98); invalidate();
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        if (still) return super.onTouchEvent(e);
        if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
        pinch.onTouchEvent(e);
        if (!pinch.isInProgress()) drag.onTouchEvent(e);
        return true;
    }

    @Override public void computeScroll() {
        if (!fling.computeScrollOffset()) return;
        shift(fling.getCurrX() - lastX, fling.getCurrY() - lastY); lastX = fling.getCurrX(); lastY = fling.getCurrY();
        postInvalidateOnAnimation();
    }

    // ---------- Posisi ----------

    void dot(double lat, double lon, float acc) { dotLat = lat; dotLon = lon; dotAcc = acc;
        if (!follow) { glide(lat, lon); invalidate(); return; }
        // Jalan kecil belum diunduh: tampilkan peta kota dulu, lalu mendekat begitu petaknya siap.
        boolean near = near(lat, lon);
        boolean close = near || pts != null && !pts.isEmpty(); // garis lari harus terlihat walau jalan kecilnya belum ada
        if (!placed || far && close) { far = !close; glide(lat, lon); fly(lat, lon, close ? street() : CITY); }
        else if (Math.abs(sx(lon, world()) - mx()) > getWidth() || Math.abs(sy(lat, world()) - my()) > getHeight()) { glide(lat, lon); fly(lat, lon, zoom); }
        else glide(lat, lon);
    }

    /** Peta jalan di titik ini sudah ada dan unduhannya sudah selesai, supaya kamera tidak mendekat ke peta yang masih bolong. */
    private boolean near(double lat, double lon) {
        int n = 1 << MapStore.NEAR;
        return store.left == 0 && store.has(MapStore.NEAR, (int) (MapTile.wx(lon) * n), (int) (MapTile.wy(lat) * n));
    }

    /** Gambar terbaru yang sudah jadi. Setelah unduhan, gambar lama tetap dipakai sampai penggantinya siap. */
    private Pic ready(int z, int x, int y) {
        for (int g = gen; g >= Math.max(0, gen - 4); g--) { Pic q = pic(z, x, y, g, false); if (q != null) return q; }
        return null;
    }

    /** Saat lari peta lebih dekat supaya gerakanmu terlihat. */
    private double street() { return live ? 17 : 15.5; }
    static final double CITY = 11;
    private static final PathInterpolator EASE = new PathInterpolator(0.65f, 0f, 0.35f, 1f);
    private ValueAnimator cam, step;
    private double hereLat = Double.NaN, hereLon, toLat = Double.NaN, toLon; // posisi yang sedang digambar, dan tujuannya
    private double[] pend;                     // gerakan kamera yang menunggu peta punya ukuran

    private void stopCam() { pend = null; if (cam != null) { ValueAnimator a = cam; cam = null; a.cancel(); } }

    /** Titik bergeser halus antar posisi GPS, tidak melompat tiap detik. */
    private void glide(double lat, double lon) {
        if (lat == toLat && lon == toLon) return;
        toLat = lat; toLon = lon;
        if (step != null) step.cancel();
        double a = hereLat, b = hereLon;
        if (Double.isNaN(a) || !ValueAnimator.areAnimatorsEnabled() || !isShown() || Math.hypot(lat - a, lon - b) > 0.003) { at(lat, lon); return; }
        step = ValueAnimator.ofFloat(0, 1); step.setDuration(950); step.setInterpolator(null);
        step.addUpdateListener(x -> { float f = x.getAnimatedFraction(); at(a + (lat - a) * f, b + (lon - b) * f); });
        step.start();
    }

    private void at(double lat, double lon) {
        hereLat = lat; hereLon = lon;
        if (follow && cam == null && pend == null && placed) { cx = MapTile.wx(lon); cy = MapTile.wy(lat); }
        invalidate();
    }

    /** Kamera mendekat halus ke satu tempat. Sentuhan jari langsung menghentikannya. */
    void fly(double lat, double lon, double z) {
        stopCam(); placed = true; fling.forceFinished(true);
        if (getWidth() == 0) { pend = new double[]{lat, lon, z}; return; }
        if (!ValueAnimator.areAnimatorsEnabled()) { boolean f = far; center(lat, lon, z); far = f; return; }
        keepIn();
        double z0 = zoom, tx = MapTile.wx(lon), ty = MapTile.wy(lat), ox = (tx - cx) * world(), oy = (ty - cy) * world();
        prepare(tx, ty, z0, z);
        ValueAnimator v = ValueAnimator.ofFloat(0, 1); cam = v;
        v.setDuration((long) Math.min(2200, 450 + 190 * Math.abs(z - z0))); v.setInterpolator(EASE);
        if (Math.abs(z - z0) > 1.5) v.setStartDelay(250); // beri waktu petak tujuan digambar
        v.addUpdateListener(x -> {
            if (cam != v) return;
            double e = (float) x.getAnimatedValue(); zoom = z0 + (z - z0) * e; double s = world();
            cx = tx - ox * (1 - e) / s; cy = ty - oy * (1 - e) / s; invalidate();
        });
        v.addListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator x) {
                if (cam != v) return;
                cam = null;
                if (follow && !Double.isNaN(hereLat)) at(hereLat, hereLon);
                if (moved != null) moved.run();
            }
        });
        v.start();
    }

    /** Gambar petak di tempat tujuan lebih dulu supaya peta tetap tajam selama mendekat. Antreannya terbalik: yang diminta terakhir dikerjakan duluan. */
    private void prepare(double tx, double ty, double z0, double z) {
        int to = (int) clamp(Math.round(z), 3, 18);
        for (int lv = to; lv >= 3 && (lv == to || lv > z0 + 0.5); lv -= 2) {
            int n = 1 << lv; double s = side * Math.pow(2, lv == to ? z : lv);
            for (int x = (int) ((tx - mx() / s) * n); x <= (int) ((tx + mx() / s) * n); x++)
                for (int y = (int) ((ty - my() / s) * n); y <= (int) ((ty + (getHeight() - padBottom - my()) / s) * n); y++) if (x >= 0 && y >= 0 && x < n && y < n) pic(lv, x, y, gen, true);
        }
    }

    /** Selama kamera bergerak: tumpuk petak yang sudah jadi dari kasar ke halus, tanpa memesan petak baru di tengah jalan. */
    private void moving(Canvas c, int lv, double s, List<Pic> shown) {
        for (int q = Math.max(3, lv - 6); q <= Math.min(18, lv + 1); q++) {
            int n = 1 << q; double cell = s / n;
            for (int x = Math.max(0, (int) ((cx - mx() / s) * n)); x <= Math.min(n - 1, (int) ((cx + mx() / s) * n)); x++)
                for (int y = Math.max(0, (int) ((cy - my() / s) * n)); y <= Math.min(n - 1, (int) ((cy + (getHeight() - my()) / s) * n)); y++) {
                    Pic o = ready(q, x, y);
                    if (o == null) continue;
                    float l = (float) (mx() + (x * cell - cx * s)), t = (float) (my() + (y * cell - cy * s));
                    c.drawBitmap(o.b, null, new RectF(l, t, (float) (l + cell) + 0.6f, (float) (t + cell) + 0.6f), bmp);
                    if (q == lv) shown.add(o);
                }
        }
    }

    /** Kembali mengikuti posisi. */
    void here() {
        follow = true;
        if (Double.isNaN(dotLat)) return;
        far = !near(dotLat, dotLon) && (pts == null || pts.isEmpty());
        fly(dotLat, dotLon, far ? CITY : street());
    }

    /** Perkiraan tempat, bukan posisi: peta dibuka di sini lalu mendekat sendiri begitu posisi asli ada. */
    void rough(double lat, double lon, double z) { center(lat, lon, z); far = true; }
    boolean placed() { return placed; }

    /** Mulai dari pemandangan peta lain supaya pindah layar tidak terasa melompat. */
    void copy(MapView m) { stopCam(); cx = m.cx; cy = m.cy; zoom = m.zoom; placed = m.placed; far = true; hereLat = m.hereLat; hereLon = m.hereLon; toLat = m.toLat; toLon = m.toLon; }

    void center(double lat, double lon, double z) { stopCam(); cx = MapTile.wx(lon); cy = MapTile.wy(lat); zoom = z; placed = true; invalidate(); }
    double zoom() { return zoom; }
    double lat() { return MapTile.lat(cy); }
    double lon() { return MapTile.lon(cx); }

    private double[] waiting;
    /** Paskan seluruh garis ke layar. */
    void fit(double[] ll) { stopCam(); waiting = ll; follow = false; if (getWidth() > 0) fitNow(); }
    void fit(List<RunEngine.Pt> l) {
        double[] a = new double[l.size() * 2];
        for (int i = 0; i < l.size(); i++) { a[i * 2] = l.get(i).lat; a[i * 2 + 1] = l.get(i).lon; }
        fit(a);
    }
    private void fitNow() {
        double[] a = waiting; waiting = null;
        if (a == null || a.length < 2) return;
        double x0 = 1, x1 = 0, y0 = 1, y1 = 0;
        for (int i = 0; i < a.length; i += 2) { double x = MapTile.wx(a[i + 1]), y = MapTile.wy(a[i]); x0 = Math.min(x0, x); x1 = Math.max(x1, x); y0 = Math.min(y0, y); y1 = Math.max(y1, y); }
        double w = Math.max(dp * 60, getWidth() - 72 * dp), h = Math.max(dp * 60, getHeight() - padTop - padBottom - 64 * dp);
        zoom = clamp(Math.log(Math.min(w / Math.max(1e-9, x1 - x0), h / Math.max(1e-9, y1 - y0)) / side) / Math.log(2), 4, 16.8);
        cx = (x0 + x1) / 2; cy = (y0 + y1) / 2; placed = true; invalidate();
    }
    @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
        if (waiting != null) fitNow();
        else if (pend != null) post(() -> { double[] a = pend; if (a != null) fly(a[0], a[1], a[2]); });
    }

    /** Petak detail yang sedang terlihat tapi belum ada di HP. */
    List<Long> missing() {
        List<Long> l = new ArrayList<>();
        if (zoom < 12.5 || getWidth() == 0) return l;
        double s = world();
        for (int z : new int[]{MapStore.NEAR, MapStore.MID}) {
            int n = 1 << z;
            for (int x = (int) ((cx - mx() / s) * n); x <= (int) ((cx + mx() / s) * n); x++)
                for (int y = (int) ((cy - my() / s) * n); y <= (int) ((cy + (getHeight() - my()) / s) * n); y++) if (!store.has(z, x, y)) l.add(MapStore.key(z, x, y));
        }
        return l;
    }

    /** Gambar ulang petak supaya detail yang baru diunduh ikut tampil. */
    static void refresh() { gen++; for (MapView m : shownMaps) m.invalidate(); }
    private static final Set<MapView> shownMaps = Collections.newSetFromMap(new WeakHashMap<>());
    @Override protected void onAttachedToWindow() { super.onAttachedToWindow(); shownMaps.add(this); }
    @Override protected void onDetachedFromWindow() { super.onDetachedFromWindow(); shownMaps.remove(this); }

    // ---------- Gambar ----------

    /** Warna padat, bukan transparan, supaya garis yang bertumpuk tidak menebal. */
    private static int mix(int over, int alpha) {
        int r = 0;
        for (int s = 0; s <= 16; s += 8) r |= ((over >> s & 255) * alpha + (Ui.bg >> s & 255) * (255 - alpha)) / 255 << s;
        return r | 0xFF000000;
    }

    @Override protected void onDraw(Canvas c) {
        c.drawColor(Ui.bg); keepIn();
        int lv = (int) clamp(Math.round(zoom), 3, 18), n = 1 << lv; double s = world(), cell = s / n;
        List<Pic> shown = new ArrayList<>();
        int x0 = (int) Math.floor((cx - mx() / s) * n), x1 = (int) Math.floor((cx + mx() / s) * n), y0 = (int) Math.floor((cy - my() / s) * n), y1 = (int) Math.floor((cy + (getHeight() - my()) / s) * n);
        if (cam != null) moving(c, lv, s, shown);
        else for (int x = Math.max(0, x0); x <= Math.min(n - 1, x1); x++) for (int y = Math.max(0, y0); y <= Math.min(n - 1, y1); y++) {
            float l = (float) (mx() + (x * cell - cx * s)), t = (float) (my() + (y * cell - cy * s));
            RectF r = new RectF(l, t, (float) (l + cell) + 0.6f, (float) (t + cell) + 0.6f);
            Pic q = pic(lv, x, y, gen, true);
            if (q == null) q = ready(lv, x, y);
            if (q != null) { c.drawBitmap(q.b, null, r, bmp); shown.add(q); continue; }
            for (int up = 1; up <= 5 && lv - up >= 3; up++) { // sementara: potongan dari tingkat di atasnya
                Pic o = ready(lv - up, x >> up, y >> up);
                if (o == null) continue;
                int z = o.b.getWidth() >> up, m = (1 << up) - 1;
                c.drawBitmap(o.b, new Rect((x & m) * z, (y & m) * z, ((x & m) + 1) * z, ((y & m) + 1) * z), r, bmp);
                break;
            }
        }
        labels(c, shown, s);
        if (route != null) line(c, route, s);
        if (stops != null) for (int i = 0; i < stops.length; i += 2) ring(c, sx(stops[i + 1], s), sy(stops[i], s), 7 * dp, Ui.fg, Ui.bg);
        if (pts != null && !pts.isEmpty()) track(c, s);
        else if (!Double.isNaN(dotLat)) {
            boolean g = !Double.isNaN(hereLat);
            float x = sx(g ? hereLon : dotLon, s), y = sy(g ? hereLat : dotLat, s), a = (float) (dotAcc * s / (40075017 * Math.cos(Math.toRadians(dotLat))));
            p.setStyle(Paint.Style.FILL);
            if (a > 14 * dp) { p.setColor(Ui.a(Ui.AC, 45)); c.drawCircle(x, y, Math.min(a, getWidth()), p); }
            ring(c, x, y, 10 * dp, Ui.fg, Ui.AC);
        }
    }

    private float sx(double lon, double s) { return (float) (mx() + (MapTile.wx(lon) - cx) * s); }
    private float sy(double lat, double s) { return (float) (my() + (MapTile.wy(lat) - cy) * s); }
    private void ring(Canvas c, float x, float y, float r, int out, int in) {
        p.setStyle(Paint.Style.FILL); p.setColor(out); c.drawCircle(x, y, r, p); p.setColor(in); c.drawCircle(x, y, r * 0.62f, p);
    }

    private void line(Canvas c, double[] a, double s) {
        Path q = new Path(); float px = 0, py = 0;
        for (int i = 0; i + 1 < a.length; i += 2) {
            float x = sx(a[i + 1], s), y = sy(a[i], s);
            if (i == 0) q.moveTo(x, y); else if (i + 3 < a.length && Math.abs(x - px) + Math.abs(y - py) < 2 * dp) continue; else q.lineTo(x, y);
            px = x; py = y;
        }
        stroke(c, q, 4 * dp, Ui.fg, Ui.bg);
    }

    private void stroke(Canvas c, Path q, float w, int color, int edge) {
        p.setStyle(Paint.Style.STROKE); p.setStrokeCap(Paint.Cap.ROUND); p.setStrokeJoin(Paint.Join.ROUND);
        p.setColor(edge); p.setStrokeWidth(w + (edge == Ui.bg ? 4 : 3) * dp); c.drawPath(q, p);
        p.setColor(color); p.setStrokeWidth(w); c.drawPath(q, p);
    }

    private void track(Canvas c, double s) {
        Path q = new Path(), g = new Path(); int seg = -1; float px = 0, py = 0;
        for (int i = 0; i < pts.size(); i++) {
            RunEngine.Pt a = pts.get(i); Path w = a.est ? g : q; boolean head = live && i == pts.size() - 1 && !Double.isNaN(hereLat);
            float x = sx(head ? hereLon : a.lon, s), y = sy(head ? hereLat : a.lat, s);
            if (a.seg != seg) { w.moveTo(x, y); seg = a.seg; }
            else if (i < pts.size() - 1 && Math.abs(x - px) + Math.abs(y - py) < 2 * dp) continue; else w.lineTo(x, y);
            px = x; py = y;
        }
        if (!g.isEmpty()) { p.setPathEffect(new DashPathEffect(new float[]{dp, 10 * dp}, 0)); stroke(c, g, 5 * dp, Ui.AC, Ui.INK); p.setPathEffect(null); } // putus-putus: posisi perkiraan
        stroke(c, q, 6 * dp, Ui.AC, Ui.INK); // tepi tinta supaya kuning terbaca di peta terang
        RunEngine.Pt a = pts.get(0);
        ring(c, sx(a.lon, s), sy(a.lat, s), 8 * dp, Ui.fg, Ui.bg);
        ring(c, px, py, (live ? 11 : 8) * dp, Ui.fg, live ? Ui.AC : Ui.fg);
    }

    private void labels(Canvas c, List<Pic> shown, double s) {
        List<Label> all = new ArrayList<>();
        for (Pic q : shown) all.addAll(q.l);
        all.sort(Comparator.comparingInt((Label l) -> l.rank).thenComparing(l -> l.s));
        List<RectF> used = new ArrayList<>(); Set<String> said = new HashSet<>();
        p.setTextAlign(Paint.Align.CENTER);
        for (Label l : all) {
            if (used.size() >= 26) break;
            boolean street = l.rank >= 200;
            float x = (float) (mx() + (l.x - cx) * s), y = (float) (my() + (l.y - cy) * s), ts = (street ? 11 : l.rank < 40 ? 15 : 13) * dp;
            if (x < 0 || y < padTop || x > getWidth() || y > getHeight() - padBottom || said.contains(l.s)) continue;
            p.setTextSize(ts); p.setTypeface(street ? Ui.reg : Ui.med);
            float w = p.measureText(l.s) / 2 + 4 * dp, hh = ts * 0.8f;
            double r = Math.toRadians(l.deg);
            float bw = (float) (Math.abs(Math.cos(r)) * w + Math.abs(Math.sin(r)) * hh), bh = (float) (Math.abs(Math.sin(r)) * w + Math.abs(Math.cos(r)) * hh);
            RectF b = new RectF(x - bw, y - bh, x + bw, y + bh);
            if (b.left < 0 || b.right > getWidth() || b.top < padTop || b.bottom > getHeight() - padBottom - 24 * dp) continue; // nama yang terpotong tepi layar tidak ditulis
            boolean hit = false;
            for (RectF u : used) if (RectF.intersects(u, b)) { hit = true; break; }
            if (hit) continue;
            used.add(b); said.add(l.s);
            c.save(); c.rotate(l.deg, x, y);
            p.setStyle(Paint.Style.STROKE); p.setStrokeJoin(Paint.Join.ROUND); p.setStrokeWidth(3.5f * dp); p.setColor(Ui.bg); c.drawText(l.s, x, y + ts * 0.35f, p);
            p.setStyle(Paint.Style.FILL); p.setColor(street ? Ui.a(Ui.fg, 200) : Ui.fg); c.drawText(l.s, x, y + ts * 0.35f, p);
            c.restore();
        }
        p.setTextAlign(Paint.Align.LEFT);
    }

    /** Petak untuk tayangan ulang: yang sudah jadi, atau dipesan dulu. */
    Bitmap tile(int z, int x, int y, boolean want) { Pic q = pic(z, x, y, gen, want); return q == null ? null : q.b; }
    /** Sama, tapi langsung digambar di thread pemanggil. Untuk pembuat video. */
    Bitmap now(int z, int x, int y, boolean want) { Pic q = pic(z, x, y, gen, false); if (q == null) pics.put(id(z, x, y, gen), q = paint(z, x, y)); return q.b; }

    /** Ketajaman petak. Tayangan ulang butuh puluhan petak sekaligus, jadi memakai yang lebih kecil supaya muat di cache. */
    float fine = 1;

    /** Peta berwarna atau tiga warna. */
    static boolean vivid = true;
    private long id(int z, int x, int y, int g) { return (fine < 1 ? 1L : 0L) << 62 | (vivid ? 1L : 0L) << 61 | (Ui.bg == Ui.INK ? 0L : 1L) << 60 | (long) (g & 0xFFF) << 47 | MapStore.key(z, x, y); }

    private Pic pic(int z, int x, int y, int g, boolean make) {
        long k = id(z, x, y, g);
        Pic q = pics.get(k);
        if (q != null || !make) return q;
        if (making.add(k)) art.execute(() -> {
            try { pics.put(k, paint(z, x, y)); } catch (RuntimeException | OutOfMemoryError e) { android.util.Log.w("jejak", "gambar petak", e); }
            making.remove(k); postInvalidate();
        });
        return null;
    }

    private Pic paint(int z, int x, int y) {
        int size = Math.round(side), px = Math.round(size * fine);
        Pic o = new Pic(); o.b = Bitmap.createBitmap(px, px, Bitmap.Config.RGB_565);
        Canvas c = new Canvas(o.b); c.drawColor(Ui.bg); if (fine < 1) c.scale(px / (float) size, px / (float) size);
        int src = z >= 13 ? 14 : z >= 11 ? 12 : z >= 9 ? 9 : z >= 7 ? 7 : 5;
        if (z >= src) part(o, c, z, x, y, src, x >> z - src, y >> z - src, size);
        else { int up = src - z, m = 1 << up; for (int i = 0; i < m * m; i++) part(o, c, z, x, y, src, (x << up) + i % m, (y << up) + i / m, size); }
        return o;
    }

    /** Gambar satu petak sumber. Kalau detailnya belum ada di HP, pakai petak yang lebih kasar. */
    private void part(Pic o, Canvas c, int z, int x, int y, int sz, int sx, int sy, int size) {
        MapTile t = null; int uz = sz, ux = sx, uy = sy;
        for (int q : new int[]{14, 12, 9, 7, 5}) {
            if (q > sz) continue;
            t = store.tile(q, sx >> sz - q, sy >> sz - q);
            if (t != null) { uz = q; ux = sx >> sz - q; uy = sy >> sz - q; break; }
        }
        if (t == null) return;
        double f = Math.pow(2, z - uz), k = size * f / MapTile.EXTENT, ox = (ux * f - x) * size, oy = (uy * f - y) * size, q = Math.pow(2, z - sz);
        c.save();
        c.clipRect((float) ((sx * q - x) * size), (float) ((sy * q - y) * size), (float) (((sx + 1) * q - x) * size + 1), (float) (((sy + 1) * q - y) * size + 1));
        Paint g = new Paint(Paint.ANTI_ALIAS_FLAG); g.setStrokeCap(Paint.Cap.ROUND); g.setStrokeJoin(Paint.Join.ROUND);
        for (MapTile.Feat e : t.feats) {
            if (e.kind >= MapTile.STREET) { label(o, e, z, uz, ux, uy, k, ox, oy, size, q == 1 || z < sz ? null : new int[]{sx, sy, sz}); continue; }
            boolean area = e.kind <= MapTile.GREEN; float w = area ? 0 : width(e.kind, z);
            if (!area && w == 0) continue;
            Path path = new Path(); boolean in = area;
            for (int[] a : e.parts) {
                float px = 0, py = 0, minX = 1e9f, minY = 1e9f, maxX = -1e9f, maxY = -1e9f;
                for (int i = 0; i < a.length; i += 2) {
                    float X = (float) (a[i] * k + ox), Y = (float) (a[i + 1] * k + oy);
                    minX = Math.min(minX, X); maxX = Math.max(maxX, X); minY = Math.min(minY, Y); maxY = Math.max(maxY, Y);
                    if (i == 0) path.moveTo(X, Y); else if (i < a.length - 2 && Math.abs(X - px) + Math.abs(Y - py) < 1.2f) continue; else path.lineTo(X, Y);
                    px = X; py = Y;
                }
                if (area) path.close();
                if (maxX > -40 && maxY > -40 && minX < size + 40 && minY < size + 40) in = true;
            }
            if (!in) continue;
            g.setStyle(area ? Paint.Style.FILL : Paint.Style.STROKE); g.setStrokeWidth(w); g.setColor(color(e.kind));
            c.drawPath(path, g);
        }
        c.restore();
    }

    private static int color(int kind) {
        // Jalan sengaja lebih kalem dari garis lari, yang selalu kuning bertepi tinta.
        if (vivid) { boolean dark = Ui.bg == Ui.INK; switch (kind) {
            case MapTile.WATER: case MapTile.STREAM: return dark ? 0xFF17465F : 0xFFA6D3EA;
            case MapTile.GREEN: return dark ? 0xFF1B4030 : 0xFFC5E3B8;
            case MapTile.PATH: return dark ? 0xFF6B5B45 : 0xFFCDB997;
            case MapTile.BIG: return dark ? 0xFF7A5648 : 0xFFF0B9A2;
            case MapTile.MID: return dark ? 0xFF56606C : 0xFFC3C9D4;
            case MapTile.RAIL: return dark ? 0xFF5C5578 : 0xFFB3A9CF;
            case MapTile.BORDER: return dark ? 0xFF7A6A8C : 0xFFA596B8;
            default: return dark ? 0xFF3F4A52 : 0xFFD8DCE0;
        } }
        switch (kind) {
            case MapTile.WATER: case MapTile.STREAM: return mix(Ui.fg, 36);
            case MapTile.GREEN: return mix(Ui.fg, 16);
            case MapTile.PATH: return mix(Ui.fg, 50);
            case MapTile.BIG: return mix(Ui.fg, 125);
            case MapTile.MID: return mix(Ui.fg, 95);
            default: return mix(Ui.fg, 64);
        }
    }

    private float width(int kind, int z) {
        double s = Math.pow(1.45, z - 14), w;
        switch (kind) {
            case MapTile.BIG: w = z < 6 ? 0 : Math.max(1.1, 5 * s); break;
            case MapTile.MID: w = z < 9 ? 0 : Math.max(0.8, 3.4 * s); break;
            case MapTile.SMALL: w = z < 13 ? 0 : 2.1 * s; break;
            case MapTile.PATH: w = z < 14 ? 0 : 1.4 * Math.min(s, 1.6); break;
            case MapTile.RAIL: w = z < 11 ? 0 : 1; break;
            case MapTile.STREAM: w = z < 9 ? 0 : 1.4 * clamp(s, 0.7, 2.4); break;
            default: w = 1;
        }
        return (float) (Math.min(w, 16) * dp);
    }

    private void label(Pic o, MapTile.Feat f, int z, int uz, int ux, int uy, double k, double ox, double oy, int size, int[] skip) {
        double n = Math.pow(2, uz) * MapTile.EXTENT, bx = ux * (double) MapTile.EXTENT, by = uy * (double) MapTile.EXTENT;
        if (f.kind == MapTile.PLACE) {
            int r = f.rank;
            if (r >= 80 && z < 15 || r >= 60 && z < 12 || r >= 40 && z < 9 || r >= 28 && z < 7 || r < 10 && z > 6 || r >= 10 && r < 20 && (z < 6 || z > 8)) return;
            double X = f.parts[0][0] * k + ox, Y = f.parts[0][1] * k + oy;
            if (X < 0 || Y < 0 || X >= size || Y >= size) return; // milik gambar petak sebelah
            Label l = new Label(); l.s = f.name; l.rank = r; l.x = (bx + f.parts[0][0]) / n; l.y = (by + f.parts[0][1]) / n; o.l.add(l);
            return;
        }
        if (z < 15 || o.l.size() > 40) return;
        for (int[] a : f.parts) {              // taruh nama di ruas terpanjang yang muat
            double best = 0; int at = -1;
            for (int i = 0; i + 3 < a.length; i += 2) {
                double X = (a[i] + a[i + 2]) / 2.0 * k + ox, Y = (a[i + 1] + a[i + 3]) / 2.0 * k + oy, d = Math.hypot(a[i + 2] - a[i], a[i + 3] - a[i + 1]) * k;
                if (X >= 0 && Y >= 0 && X < size && Y < size && d > best) { best = d; at = i; }
            }
            if (at < 0 || best < f.name.length() * 4 * dp) continue;
            Label l = new Label(); l.s = f.name; l.rank = 200;
            l.x = (bx + (a[at] + a[at + 2]) / 2.0) / n; l.y = (by + (a[at + 1] + a[at + 3]) / 2.0) / n;
            double g = Math.toDegrees(Math.atan2(a[at + 3] - a[at + 1], a[at + 2] - a[at]));
            l.deg = (float) (g > 90 ? g - 180 : g < -90 ? g + 180 : g); o.l.add(l);
            return;
        }
    }
}
