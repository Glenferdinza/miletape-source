package id.jejak.lari;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.content.*;
import android.graphics.*;
import android.graphics.drawable.*;
import android.view.*;
import android.widget.*;
import java.util.*;

/**
 * Layar bagikan: pilih desain, lalu geser dan cubit elemennya langsung di pratinjau.
 * Acuan: Runna https://mobbin.com/screens/0d8088e6-2e9f-4bc7-8cbe-7ab42a1b9e4d (kartu disentuh untuk diedit),
 * adidas Running https://mobbin.com/screens/147d181e-3b8d-4054-a147-3d297499a159 (rasio di atas, pilihan desain di bawah).
 */
final class ShareUi {
    private static final int SHOW = 4; // lagu yang tampil sebelum user memilih sendiri

    private final MainActivity a; private final Card card; private final List<MusicService.Song> all; private final Set<MusicService.Song> pick = new LinkedHashSet<>();
    private final FrameLayout view; private final Preview pre; private final LinearLayout strip, tools, parts; private int sel = -1;

    ShareUi(MainActivity a, Db.Run r, List<RunEngine.Pt> pts) {
        this.a = a; all = Db.get(a).ran(r.id); card = new Card(r, pts, new ArrayList<>());
        for (MusicService.Song s : all) if (pick.size() < SHOW) pick.add(s);
        int mask = a.pref.getInt("kartuIsi", (1 << Card.N) - 1); for (int k = 0; k < Card.N; k++) card.on[k] = (mask >> k & 1) == 1;
        card.story = a.pref.getBoolean("kartuStory", false); songs();
        String id = a.pref.getString("kartu", "malam"); card.look = Card.look(id.equals("foto") || id.equals("album") && all.isEmpty() ? "malam" : id);

        view = new FrameLayout(a); view.setBackgroundColor(Ui.bg); view.setClickable(true);
        LinearLayout l = Ui.col(a); l.setPadding(0, a.topIn + Ui.dp(6), 0, a.botIn + Ui.dp(12)); view.addView(l, new FrameLayout.LayoutParams(-1, -1));

        LinearLayout top = Ui.row(a); top.setPadding(Ui.dp(8), 0, Ui.dp(8), 0);
        top.addView(a.tool(R.drawable.ic_close, "Tutup", Ui.fg, this::close), new LinearLayout.LayoutParams(Ui.dp(52), Ui.dp(52)));
        LinearLayout.LayoutParams sp = Ui.w(1); sp.setMargins(Ui.dp(8), 0, Ui.dp(8), 0);
        top.addView(a.seg(new String[]{"Kiriman 4:5", "Story 9:16"}, card.story ? 1 : 0, k -> { card.story = k == 1; a.pref.edit().putBoolean("kartuStory", card.story).apply(); load(); }), sp);
        top.addView(a.tool(R.drawable.ic_more, "File GPX", Ui.fg, this::gpx), new LinearLayout.LayoutParams(Ui.dp(52), Ui.dp(52)));
        l.addView(top);

        pre = new Preview(a); l.addView(pre, new LinearLayout.LayoutParams(-1, 0, 1));
        tools = Ui.row(a); tools.setPadding(Ui.dp(20), 0, Ui.dp(12), 0); l.addView(tools, new LinearLayout.LayoutParams(-1, Ui.dp(52)));
        parts = Ui.row(a); l.addView(scroll(parts), Ui.lp(-1, -2, 0, 0, 0, 10));
        strip = Ui.row(a); l.addView(scroll(strip), Ui.lp(-1, -2, 0, 0, 0, 12));

        LinearLayout act = Ui.row(a); act.setPadding(Ui.dp(20), 0, Ui.dp(20), 0);
        TextView go = Ui.button(a, "Bagikan", Ui.AC, Ui.INK, 56); go.setOnClickListener(v -> Share.png(a, r, card.bitmap(), this::fail)); act.addView(go, Ui.w(1.3f));
        String[] n = {"Simpan", "Salin"}; Runnable[] f = {() -> Share.keep(a, r, card.bitmap(), () -> a.toast("Tersimpan di galeri, folder Miletape", null, null), this::fail), () -> Share.copy(a, r, card.bitmap(), () -> a.toast("Gambar disalin. Tempel di story atau chat", null, null), this::fail)};
        for (int i = 0; i < 2; i++) { int k = i; TextView b = Ui.button(a, n[i], Ui.a(Ui.fg, 30), Ui.fg, 56); b.setOnClickListener(v -> f[k].run()); LinearLayout.LayoutParams p = Ui.w(1); p.leftMargin = Ui.dp(8); act.addView(b, p); }
        l.addView(act);

        load();
        for (MusicService.Song s : all) if (s.thumb != null && !s.thumb.isEmpty()) Art.get(a, s.thumb, 480, b -> { card.arts.put(s.thumb, b); fresh(); });
        a.root.addView(view, new FrameLayout.LayoutParams(-1, -1));
        if (ValueAnimator.areAnimatorsEnabled()) { view.setAlpha(0); view.setTranslationY(Ui.dp(40)); view.animate().alpha(1).translationY(0).setDuration(240).setInterpolator(Ui.OUT); }
    }

    private void fail() { a.toast("Gagal membuat file. Cek sisa penyimpanan HP.", null, null); }

    void close() {
        a.share = null;
        if (ValueAnimator.areAnimatorsEnabled()) view.animate().alpha(0).translationY(Ui.dp(40)).setDuration(130).setInterpolator(Ui.IN).withEndAction(() -> a.root.removeView(view)); else a.root.removeView(view);
    }

    void photo(Bitmap b) { card.photo = b; use(Card.look("foto")); }

    private HorizontalScrollView scroll(LinearLayout l) {
        HorizontalScrollView s = new HorizontalScrollView(a); s.setHorizontalScrollBarEnabled(false); s.setClipToPadding(false); s.setPadding(Ui.dp(20), 0, Ui.dp(12), 0); s.addView(l); return s;
    }

    private void songs() {
        card.songs.clear(); for (MusicService.Song s : all) if (pick.contains(s)) card.songs.add(s);
        card.more = all.size() - card.songs.size();
    }

    private String key() { return "kartuTata." + card.look.id + (card.story ? ".s" : ".k"); }
    private void load() { card.restore(a.pref.getString(key(), "")); sel = -1; fresh(); }
    private void store() { a.pref.edit().putString(key(), card.save()).apply(); }
    private void use(Card.Look l) {
        if (l.id.equals("foto") && card.photo == null) { ask(); return; }
        card.look = l; a.pref.edit().putString("kartu", l.id).apply(); load();
    }
    private void ask() { a.pick(new Intent(android.provider.MediaStore.ACTION_PICK_IMAGES), 12); }

    private void fresh() { if (sel >= 0 && !card.shown(sel)) sel = -1; pre.invalidate(); tools(); parts(); strip(); }

    /** Baris di bawah pratinjau: petunjuk, atau alat untuk elemen yang dipilih. */
    private void tools() {
        tools.removeAllViews();
        if (sel < 0) {
            tools.addView(Ui.tv(a, all.isEmpty() ? "Lagu dicatat mulai lari berikutnya" : "Geser untuk memindahkan, cubit untuk ukuran", 14, Ui.reg, Ui.dim()), Ui.w(1));
            if (card.look.id.equals("foto")) tools.addView(small("Ganti foto", this::ask)); else if (!card.save().isEmpty()) tools.addView(small("Atur ulang", () -> { Arrays.fill(card.at, null); store(); fresh(); }));
            return;
        }
        tools.addView(Ui.tv(a, Card.NAME[sel], 16, Ui.semi, Ui.fg), Ui.w(1));
        if (sel == Card.SONGS) tools.addView(small("Pilih lagu", this::choose));
        for (int d = -1; d < 2; d += 2) {
            int k = d; TextView b = small(d < 0 ? "−" : "+", () -> size(sel, k < 0 ? 1 / 1.1f : 1.1f)); b.setTextSize(24); b.setContentDescription(d < 0 ? "Kecilkan " + Card.NAME[sel] : "Besarkan " + Card.NAME[sel]); tools.addView(b);
        }
    }
    private TextView small(String s, Runnable f) {
        TextView t = Ui.tv(a, s, 15, Ui.semi, Ui.fg); t.setGravity(Gravity.CENTER); t.setMinWidth(Ui.dp(48)); t.setMinHeight(Ui.dp(48)); t.setPadding(Ui.dp(10), 0, Ui.dp(10), 0);
        t.setOnClickListener(v -> f.run()); Ui.role(t, "android.widget.Button"); Ui.press(t); return t;
    }

    /** Pilih elemen yang tampil. */
    private void parts() {
        parts.removeAllViews();
        for (int k = 0; k < Card.N; k++) {
            if (!card.has(k) || k == Card.ART && !card.look.id.equals("album")) continue;
            int i = k; boolean on = card.on[k]; TextView t = Ui.tv(a, Card.NAME[k], 15, Ui.med, on ? Ui.bg : Ui.fg); t.setGravity(Gravity.CENTER); t.setPadding(Ui.dp(16), 0, Ui.dp(16), 0); t.setBackground(Ui.round(on ? Ui.fg : Ui.a(Ui.fg, 22), 14));
            t.setOnClickListener(v -> {
                int n = 0; for (int q = 0; q < Card.N; q++) if (card.shown(q)) n++;
                if (card.on[i] && n == 1) return; // gambar tidak boleh kosong
                card.on[i] ^= true; int m = 0; for (int q = 0; q < Card.N; q++) if (card.on[q]) m |= 1 << q; a.pref.edit().putInt("kartuIsi", m).apply(); fresh();
            });
            Ui.role(t, "android.widget.Switch"); t.setStateDescription(on ? "Tampil" : "Disembunyikan");
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2, Ui.dp(48)); p.rightMargin = Ui.dp(8); parts.addView(t, p);
        }
    }

    private void strip() {
        strip.removeAllViews();
        for (Card.Look l : Card.LOOKS) {
            if (l.id.equals("album") && card.arts.isEmpty()) continue;
            LinearLayout c = Ui.col(a); c.setGravity(Gravity.CENTER_HORIZONTAL); boolean on = l == card.look;
            Mini m = new Mini(a, l); GradientDrawable g = new GradientDrawable(); g.setCornerRadius(Ui.dp(10)); g.setStroke(Ui.dp(on ? 3 : 1), on ? Ui.fg : Ui.a(Ui.fg, 70)); m.setForeground(g); MainActivity.clip(m, 10);
            c.addView(m, new LinearLayout.LayoutParams(Ui.dp(64), Ui.dp(80)));
            c.addView(Ui.tv(a, l.name, 13, on ? Ui.semi : Ui.reg, on ? Ui.fg : Ui.dim()), Ui.lp(-2, -2, 0, 6, 0, 0));
            c.setOnClickListener(v -> use(l)); c.setContentDescription("Desain " + l.name); c.setSelected(on); Ui.role(c, "android.widget.Button"); Ui.press(c);
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2, -2); p.rightMargin = Ui.dp(12); strip.addView(c, p);
        }
    }

    private void choose() {
        LinearLayout l = a.openSheet("Lagu di gambar");
        for (MusicService.Song s : all) {
            LinearLayout r = a.row(l, s.title, Ui.tv(a, s.artist, 15, Ui.reg, Ui.dim())); Ui.Switch w = new Ui.Switch(a, pick.contains(s)); r.addView(w); Ui.role(r, "android.widget.Switch"); r.setStateDescription(w.on ? "Nyala" : "Mati");
            r.setOnClickListener(v -> {
                if (!w.on && pick.size() >= 8) { a.toast("Paling banyak 8 lagu", null, null); return; }
                if (w.on) pick.remove(s); else pick.add(s);
                w.set(!w.on, true); r.setStateDescription(w.on ? "Nyala" : "Mati"); songs(); fresh();
            });
        }
    }

    private void gpx() {
        LinearLayout l = a.openSheet("File GPX");
        a.wide(l, "File GPX untuk Strava", false, () -> { a.closeSheet(); Share.gpx(a, card.run, card.pts, 0, this::fail); });
        if (card.run.dist <= 1000) return;
        a.wide(l, "GPX tanpa 200 m awal dan akhir", false, () -> { a.closeSheet(); Share.gpx(a, card.run, card.pts, 200, this::fail); });
        l.addView(Ui.tv(a, "File GPX berisi koordinat asli. Pilihan terakhir menyembunyikan lokasi rumahmu.", 14, Ui.reg, Ui.dim()), Ui.lp(-1, -2, 4, 12, 4, 0));
    }

    private void size(int k, float by) { float[] b = card.place()[k]; if (b == null) return; card.move(k, (b[0] + b[2] / 2) / Card.W, (b[1] + b[3] / 2) / card.h(), b[4] * by); store(); pre.invalidate(); }

    /** Papan abu-abu di belakang desain transparan: bukan bagian dari gambarnya. */
    private static void board(Canvas c, float w, float h, float s) {
        Paint p = new Paint(); c.drawColor(0xFF7C8481); p.setColor(0xFF6A726F);
        for (int y = 0; y * s < h; y++) for (int x = y % 2; x * s < w; x += 2) c.drawRect(x * s, y * s, x * s + s, y * s + s, p);
    }

    private final class Mini extends View {
        private final Card m;
        Mini(Context c, Card.Look l) { super(c); m = new Card(card.run, card.pts, card.songs); m.more = card.more; m.look = l; m.photo = card.photo; m.arts.putAll(card.arts); System.arraycopy(card.on, 0, m.on, 0, Card.N); }
        @Override protected void onDraw(Canvas c) { if (m.look.bg == 0) board(c, getWidth(), getHeight(), Ui.dp(8)); float k = getWidth() / (float) Card.W; c.save(); c.scale(k, k);
            if (m.look.id.equals("foto") && m.photo == null) { // belum ada foto: tanda tambah
                c.drawColor(Ui.a(Ui.fg, 40)); Paint p = new Paint(); p.setColor(Ui.fg); p.setStrokeWidth(40); float x = Card.W / 2f, y = getHeight() / k / 2; c.drawLine(x - 160, y, x + 160, y, p); c.drawLine(x, y - 160, x, y + 160, p);
            } else m.draw(c);
            c.restore(); }
    }

    private final class Preview extends View {
        private float k, ox, oy, lx, ly; private boolean moved, pinch, snapX; private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final ScaleGestureDetector zoom = new ScaleGestureDetector(a, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override public boolean onScale(ScaleGestureDetector d) { if (sel >= 0) { size(sel, d.getScaleFactor()); moved = true; } return true; }
        });
        private final int slop = ViewConfiguration.get(a).getScaledTouchSlop();

        Preview(Context c) { super(c); setContentDescription("Pratinjau gambar"); }

        @Override protected void onDraw(Canvas c) {
            float m = Ui.dp(8), w = getWidth() - Ui.dp(40), h = getHeight() - 2 * m; k = Math.min(w / Card.W, h / card.h()); ox = (getWidth() - Card.W * k) / 2; oy = m + (h - card.h() * k) / 2;
            Path r = new Path(); r.addRoundRect(ox, oy, ox + Card.W * k, oy + card.h() * k, Ui.dp(16), Ui.dp(16), Path.Direction.CW);
            c.save(); c.clipPath(r); c.translate(ox, oy); if (card.look.bg == 0) board(c, Card.W * k, card.h() * k, Ui.dp(12)); c.scale(k, k); card.draw(c);
            if (sel >= 0) {
                float[] b = card.place()[sel]; p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(Ui.dp(2) / k); int on = card.look.slip ? Ui.INK : card.look.fg; p.setColor(Ui.a(on, 170));
                if (b != null) c.drawRoundRect(b[0] - 14, b[1] - 14, b[0] + b[2] + 14, b[1] + b[3] + 14, 16, 16, p);
                if (snapX) c.drawLine(Card.W / 2f, 0, Card.W / 2f, card.h(), p);
            }
            c.restore(); p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(Ui.dp(1)); p.setColor(Ui.a(Ui.fg, 70)); c.drawPath(r, p);
        }

        /** Elemen terkecil di bawah jari, supaya angka di atas rute tetap bisa dipegang. */
        private int hit(float x, float y) {
            float[][] b = card.place(); int best = -1; float pad = Ui.dp(10) / k; x = (x - ox) / k; y = (y - oy) / k;
            for (int i = 0; i < Card.N; i++) if (b[i] != null && x > b[i][0] - pad && x < b[i][0] + b[i][2] + pad && y > b[i][1] - pad && y < b[i][1] + b[i][3] + pad && (best < 0 || b[i][2] * b[i][3] < b[best][2] * b[best][3])) best = i;
            return best;
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            zoom.onTouchEvent(e);
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN: { int n = hit(e.getX(), e.getY()); if (n != sel) { sel = n; tools(); invalidate(); } lx = e.getX(); ly = e.getY(); moved = pinch = false; break; }
                case MotionEvent.ACTION_POINTER_DOWN: pinch = true; break;
                case MotionEvent.ACTION_MOVE: {
                    if (sel < 0 || pinch || !moved && Math.hypot(e.getX() - lx, e.getY() - ly) < slop) break;
                    float[] b = card.place()[sel]; if (b == null) break;
                    if (!moved) { moved = true; gx = b[0] + b[2] / 2 - (lx - ox) / k; gy = b[1] + b[3] / 2 - (ly - oy) / k; }
                    float x = (e.getX() - ox) / k + gx, y = (e.getY() - oy) / k + gy; boolean s = Math.abs(x - Card.W / 2f) < 18;
                    if (s && !snapX) performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                    snapX = s; card.move(sel, s ? 0.5f : x / Card.W, y / card.h(), b[4]); invalidate(); break;
                }
                case MotionEvent.ACTION_UP: case MotionEvent.ACTION_CANCEL: snapX = false; if (moved) store(); else performClick(); invalidate(); break;
            }
            return true;
        }
        private float gx, gy;
        @Override public boolean performClick() { return super.performClick(); }
    }
}
