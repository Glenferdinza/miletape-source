package id.jejak.lari;

import android.animation.ValueAnimator;
import android.graphics.*;
import android.view.*;
import android.widget.*;

/**
 * Panduan singkat setelah perkenalan. Tombol aslinya disorot satu per satu, dengan penjelasan di atasnya.
 * Acuan: Headspace https://mobbin.com/screens/ac582969-f8bf-4e48-b0f2-1004ab899907
 * dan Acorns https://mobbin.com/screens/d8f6d476-96ff-4ad9-aadc-464518baa517 (hitungan langkah dan tombol di kartu yang sama).
 */
final class Tour extends FrameLayout {
    private static final String[][] STEPS = {
            {"Target", "Pilih target dulu", "Lari bebas, mengejar jarak, atau ikut latihan 5 km. Bisa diganti sebelum tiap lari."},
            {"Mulai", "Mulai lari", "Tunggu sampai tertulis GPS siap di kiri atas, lalu ketuk Mulai. Jarak dan rutemu langsung dicatat."},
            {"Musik", "Lari sambil dengar musik", "Putar lagu online atau yang ada di HP, lengkap dengan liriknya."},
            {"Riwayat", "Lihat lagi larimu", "Buka salah satu lari untuk melihat grafiknya, memutar ulang rutenya, atau membagikannya."},
            {"Setelan", "Amankan riwayatmu", "Masuk dengan Google supaya riwayat tidak hilang saat ganti HP. Daftar semua fitur juga ada di sini."}};

    private final MainActivity a;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final RectF hole = new RectF(), want = new RectF(), from = new RectF();
    private final int[] at = new int[2], me = new int[2];
    private LinearLayout card;
    private ValueAnimator move;
    private int step = -1;
    private final ViewTreeObserver.OnPreDrawListener follow = () -> { place(); return true; };

    Tour(MainActivity a) { super(a); this.a = a; setWillNotDraw(false); setClickable(true); setAccessibilityPaneTitle("Panduan"); }

    @Override protected void onAttachedToWindow() { super.onAttachedToWindow(); getViewTreeObserver().addOnPreDrawListener(follow); }
    @Override protected void onDetachedFromWindow() { getViewTreeObserver().removeOnPreDrawListener(follow); if (move != null) move.cancel(); super.onDetachedFromWindow(); }

    void show(int s) {
        if (s < 0 || s >= STEPS.length) { a.tourEnd(); return; }
        step = s; Ui.pref(a).edit().putInt("tour", s).apply();
        if (card != null) removeView(card);
        boolean dark = Color.luminance(Ui.bg) < 0.5f, last = s == STEPS.length - 1, in = Drive.account(a) != null;
        card = Ui.col(a); card.setBackground(Ui.round(dark ? Ui.over() : Ui.bg, 22)); card.setPadding(Ui.dp(20), Ui.dp(18), Ui.dp(12), Ui.dp(12)); card.setClickable(true);
        TextView t = Ui.tv(a, last && in ? "Atur sesukamu" : STEPS[s][1], 20, Ui.semi, Ui.fg); t.setAccessibilityHeading(true); card.addView(t, Ui.lp(-1, -2, 0, 0, 8, 0));
        card.addView(Ui.tv(a, last && in ? "Suara, musik, peta, dan daftar semua fitur ada di sini. Riwayatmu sudah dicadangkan ke Drive." : STEPS[s][2], 16, Ui.reg, Ui.dim()), Ui.lp(-1, -2, 0, 6, 8, 0));
        LinearLayout r = Ui.row(a);
        r.addView(Ui.tv(a, (s + 1) + " dari " + STEPS.length, 15, Ui.reg, Ui.dim()), new LinearLayout.LayoutParams(0, -2, 1));
        if (!last) {
            TextView skip = Ui.tv(a, "Lewati", 16, Ui.med, Ui.fg); skip.setGravity(Gravity.CENTER); skip.setPadding(Ui.dp(16), 0, Ui.dp(16), 0);
            skip.setOnClickListener(v -> a.tourEnd()); Ui.role(skip, "android.widget.Button"); Ui.press(skip); r.addView(skip, new LinearLayout.LayoutParams(-2, Ui.dp(48)));
        }
        TextView next = Ui.button(a, last ? "Selesai" : "Lanjut", Ui.AC, Ui.INK, 48); next.setPadding(Ui.dp(22), 0, Ui.dp(22), 0); next.setOnClickListener(v -> show(step + 1));
        r.addView(next, new LinearLayout.LayoutParams(-2, Ui.dp(48)));
        card.addView(r, Ui.lp(-1, -2, 0, 12, 0, 0));
        card.setVisibility(INVISIBLE); // sampai letak tombolnya diketahui
        addView(card, new LayoutParams(-1, -2, Gravity.BOTTOM));
        want.setEmpty(); place();
        t.post(() -> t.performAccessibilityAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null));
    }

    void back() { if (step > 0) show(step - 1); else a.tourEnd(); }

    /** Tombol yang disorot bisa bergeser (panel berubah tinggi) atau dibuat ulang, jadi letaknya dicek tiap gambar. */
    private void place() {
        View v = a.tourTarget(STEPS[step][0]); if (v == null || v.getWidth() == 0 || getHeight() == 0 || card == null) return;
        v.getLocationInWindow(at); getLocationInWindow(me);
        float m = Ui.dp(v instanceof TextView ? 6 : 2), x = at[0] - me[0], y = at[1] - me[1], b = Math.min(y + v.getHeight() + m, getHeight() - a.botIn);
        RectF q = new RectF(x - m, y - m, x + v.getWidth() + m, b);
        if (step == 0) { float w = Math.min(q.width(), Ui.dp(96)) / 2, c = q.centerX(); q.set(c - w, y - Ui.dp(8), c + w, y + v.getHeight() + Ui.dp(8)); }
        if (q.equals(want)) return;
        boolean fresh = want.isEmpty(); want.set(q);
        LayoutParams l = (LayoutParams) card.getLayoutParams(); l.setMargins(Ui.dp(16), a.topIn + Ui.dp(8), Ui.dp(16), Math.round(getHeight() - q.top) + Ui.dp(18)); card.setLayoutParams(l);
        boolean anim = ValueAnimator.areAnimatorsEnabled();
        if (card.getVisibility() != VISIBLE) { card.setVisibility(VISIBLE); if (anim) { card.setAlpha(0); card.setTranslationY(Ui.dp(8)); card.animate().alpha(1).translationY(0).setDuration(200).setInterpolator(Ui.OUT); } }
        if (move != null) move.cancel();
        if (!anim || !fresh || hole.isEmpty()) { hole.set(q); invalidate(); return; }
        from.set(hole); move = ValueAnimator.ofFloat(0, 1); move.setDuration(240); move.setInterpolator(Ui.OUT);
        move.addUpdateListener(z -> { float k = (float) z.getAnimatedValue(); hole.set(mix(from.left, want.left, k), mix(from.top, want.top, k), mix(from.right, want.right, k), mix(from.bottom, want.bottom, k)); invalidate(); });
        move.start();
    }
    private static float mix(float a, float b, float k) { return a + (b - a) * k; }

    @Override protected void onDraw(Canvas c) {
        float r = Math.min(Ui.dp(step == 1 ? 60 : 20), Math.min(hole.width(), hole.height()) / 2);
        path.rewind(); path.setFillType(Path.FillType.EVEN_ODD); path.addRect(0, 0, getWidth(), getHeight(), Path.Direction.CW);
        if (!hole.isEmpty()) path.addRoundRect(hole, r, r, Path.Direction.CW);
        p.setStyle(Paint.Style.FILL); p.setColor(0xC2000000); c.drawPath(path, p);
        if (hole.isEmpty()) return;
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(Ui.dp(2)); p.setColor(Ui.AC); c.drawRoundRect(hole, r, r, p);
        // Panah kecil dari kartu ke tombol.
        float x = Math.max(Ui.dp(44), Math.min(getWidth() - Ui.dp(44), hole.centerX())), y = hole.top - Ui.dp(18.5f);
        path.rewind(); path.moveTo(x - Ui.dp(9), y); path.lineTo(x + Ui.dp(9), y); path.lineTo(x, y + Ui.dp(9)); path.close();
        p.setStyle(Paint.Style.FILL); p.setColor(Color.luminance(Ui.bg) < 0.5f ? Ui.over() : Ui.bg); c.drawPath(path, p);
    }

    /** Ketukan pada tombol yang disorot berarti lanjut, bukan menekan tombolnya. */
    @Override public boolean onTouchEvent(MotionEvent e) {
        if (e.getActionMasked() == MotionEvent.ACTION_UP && hole.contains(e.getX(), e.getY())) show(step + 1);
        return true;
    }
}
