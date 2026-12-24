package id.jejak.lari;

import android.animation.ValueAnimator;
import android.content.*;
import android.content.res.Configuration;
import android.graphics.*;
import android.graphics.drawable.*;
import android.view.*;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.animation.PathInterpolator;
import android.widget.*;

/** Tiga warna saja: INK, PAPER, AC. Abu-abu adalah tinta dengan transparansi. */
final class Ui {
    static final int INK = 0xFF0E1412, PAPER = 0xFFF4F6F3, AC = 0xFFF2B705;
    static final PathInterpolator OUT = new PathInterpolator(0.32f, 0.72f, 0f, 1f), IN = new PathInterpolator(0.7f, 0f, 0.84f, 0f);
    static int fg = PAPER, bg = INK;
    static Typeface reg, med, semi;
    private static float d = 3;

    static void init(Context c) {
        d = c.getResources().getDisplayMetrics().density;
        boolean night = (c.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        fg = night ? PAPER : INK; bg = night ? INK : PAPER;
        if (reg == null) {
            reg = c.getResources().getFont(R.font.plex_regular);
            med = c.getResources().getFont(R.font.plex_medium);
            semi = c.getResources().getFont(R.font.plex_semibold);
        }
    }

    static SharedPreferences pref(Context c) { return c.getSharedPreferences("jejak", 0); }
    static int dp(float v) { return Math.round(v * d); }
    static int a(int color, int alpha) { return color & 0xFFFFFF | alpha << 24; }
    /** Aksen untuk garis, ikon, dan teks. Kuning di latar putih tidak terbaca (kontras 1,7), jadi mode terang memakai tinta. */
    static int ac() { return fg == PAPER ? AC : INK; }
    static int dim() { return a(fg, 175); }
    static int card() { return a(fg, 15); }
    /** Latar tombol di atas peta: padat dan sedikit terangkat dari warna peta. */
    static int over() { int r = 0; for (int s = 0; s <= 16; s += 8) r |= ((fg >> s & 255) * 62 + (bg >> s & 255) * 193) / 255 << s; return r | 0xFF000000; }
    static int line() { return a(fg, 30); }

    static TextView tv(Context c, String s, float sp, Typeface t, int color) {
        TextView v = new TextView(c);
        v.setText(s); v.setTextSize(sp); v.setTypeface(t); v.setTextColor(color); v.setIncludeFontPadding(false);
        v.setFontFeatureSettings("tnum"); v.setLineSpacing(0, 1.15f);
        return v;
    }

    static LinearLayout row(Context c) { LinearLayout l = new LinearLayout(c); l.setGravity(Gravity.CENTER_VERTICAL); l.setBaselineAligned(false); return l; }
    static LinearLayout col(Context c) { LinearLayout l = new LinearLayout(c); l.setOrientation(LinearLayout.VERTICAL); return l; }

    static LinearLayout.LayoutParams lp(int w, int h, int l, int t, int r, int b) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(w, h);
        p.setMargins(dp(l), dp(t), dp(r), dp(b));
        return p;
    }
    static LinearLayout.LayoutParams w(float weight) { return new LinearLayout.LayoutParams(0, -2, weight); }

    static Drawable round(int color, float r) { GradientDrawable g = new GradientDrawable(); g.setColor(color); g.setCornerRadius(dp(r)); return g; }

    static LinearLayout cardCol(Context c) {
        LinearLayout l = col(c);
        l.setBackground(round(card(), 22)); l.setPadding(dp(18), dp(16), dp(18), dp(16));
        return l;
    }

    static TextView button(Context c, String s, int color, int text, int h) {
        TextView v = tv(c, s, 17, semi, text);
        v.setGravity(Gravity.CENTER); v.setMinHeight(dp(h)); v.setBackground(round(color, h / 2f)); v.setMaxLines(1);
        role(v, "android.widget.Button");
        press(v);
        return v;
    }

    static void role(View v, String cls) {
        v.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override public void onInitializeAccessibilityNodeInfo(View x, AccessibilityNodeInfo i) {
                super.onInitializeAccessibilityNodeInfo(x, i); i.setClassName(cls);
            }
        });
    }

    static void press(View v) {
        v.setOnTouchListener((x, e) -> {
            int k = e.getActionMasked();
            if (k == MotionEvent.ACTION_DOWN) x.animate().scaleX(0.97f).scaleY(0.97f).alpha(0.8f).setDuration(90);
            else if (k == MotionEvent.ACTION_UP || k == MotionEvent.ACTION_CANCEL) x.animate().scaleX(1).scaleY(1).alpha(1).setDuration(140).setInterpolator(OUT);
            return false;
        });
    }

    static ImageView icon(Context c, int res, int color) {
        ImageView i = new ImageView(c);
        i.setImageResource(res); i.setImageTintList(android.content.res.ColorStateList.valueOf(color)); i.setScaleType(ImageView.ScaleType.CENTER);
        return i;
    }

    /** Sakelar gaya iOS. */
    static final class Switch extends View {
        boolean on;
        private float pos;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        Switch(Context c, boolean on) { super(c); set(on, false); }
        void set(boolean v, boolean anim) {
            on = v;
            float to = v ? 1 : 0;
            if (!anim || !ValueAnimator.areAnimatorsEnabled()) { pos = to; invalidate(); return; }
            ValueAnimator a = ValueAnimator.ofFloat(pos, to);
            a.setDuration(180); a.setInterpolator(OUT);
            a.addUpdateListener(x -> { pos = (float) x.getAnimatedValue(); invalidate(); });
            a.start();
        }
        @Override protected void onMeasure(int w, int h) { setMeasuredDimension(dp(51), dp(31)); }
        @Override protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight(), r = h / 2;
            p.setColor(a(fg, 60)); c.drawRoundRect(0, 0, w, h, r, r, p);
            p.setColor(a(AC, Math.round(255 * pos))); c.drawRoundRect(0, 0, w, h, r, r, p);
            p.setColor(pos > 0.5f ? INK : PAPER); c.drawCircle(r + (w - h) * pos, r, r - dp(2), p);
        }
    }

    /** Batang jarak untuk rekap. Satu warna, angka hanya di batang tertinggi. */
    static final class Bars extends View {
        double[] v = {};
        String[] n = {};
        Bars(Context c) { super(c); }
        @Override protected void onDraw(Canvas c) { draw(c, new RectF(0, 0, getWidth(), getHeight()), v, n, dp(12), fg, true); }

        static void draw(Canvas c, RectF r, double[] v, String[] n, float ts, int fg, boolean live) {
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            int top = 0;
            for (int i = 0; i < v.length; i++) if (v[i] > v[top]) top = i;
            if (v.length == 0) return;
            float s = r.width() / v.length, bw = s * 0.62f, base = r.bottom - ts * 1.9f, high = r.top + ts * 1.7f, min = ts * 0.3f;
            p.setTextSize(ts); p.setTextAlign(Paint.Align.CENTER);
            for (int i = 0; i < v.length; i++) {
                float cx = r.left + s * (i + 0.5f), h = v[top] <= 0 ? min : Math.max(min, (float) ((base - high) * v[i] / v[top]));
                p.setColor(v[i] > 0 ? AC : a(fg, 38));
                float rad = Math.min(bw / 2, ts * 0.4f);
                c.drawRoundRect(cx - bw / 2, base - h, cx + bw / 2, base, rad, rad, p);
                p.setTypeface(reg); p.setColor(a(fg, 180));
                c.drawText(n[i], cx, r.bottom - ts * 0.3f, p);
                if (i == top && v[i] > 0) {
                    p.setTypeface(semi); p.setColor(fg);
                    String t = Fmt.km1(v[i]) + " km";
                    float w = p.measureText(t) / 2;
                    c.drawText(t, Math.max(r.left + w, Math.min(r.right - w, cx)), base - h - ts * 0.5f, p);
                }
            }
        }
    }

    /** Garis pace. Makin tinggi makin cepat. */
    static final class Pace extends View {
        java.util.List<Double> v = new java.util.ArrayList<>();
        boolean time;                          // nilai berupa waktu tempuh, bukan pace
        Pace(Context c) { super(c); }
        @Override protected void onDraw(Canvas c) {
            if (v.size() < 2) return;
            double lo = 1e9, hi = 0;
            for (double x : v) { lo = Math.min(lo, x); hi = Math.max(hi, x); }
            double span = Math.max(20, hi - lo), mid = (hi + lo) / 2;
            float l = dp(time ? 62 : 48), r = getWidth() - dp(8), t = dp(12), b = getHeight() - dp(12);
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setTypeface(med); p.setTextSize(dp(13));
            for (double y : new double[]{mid - span / 2, mid + span / 2}) {
                float py = (float) (t + (b - t) * (y - (mid - span / 2)) / span);
                p.setColor(line()); p.setStrokeWidth(dp(1)); c.drawLine(l, py, r, py, p);
                p.setColor(dim()); c.drawText(time ? Fmt.time(Math.round(y) * 1000) : Fmt.pace(y), 0, py + dp(4.5f), p);
            }
            Path path = new Path();
            float x = 0, y = 0;
            for (int i = 0; i < v.size(); i++) {
                x = l + dp(6) + (r - l - dp(12)) * i / (v.size() - 1);
                y = (float) (t + (b - t) * (v.get(i) - (mid - span / 2)) / span);
                if (i == 0) path.moveTo(x, y); else path.lineTo(x, y);
            }
            p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(dp(3)); p.setStrokeJoin(Paint.Join.ROUND); p.setStrokeCap(Paint.Cap.ROUND); p.setColor(ac());
            c.drawPath(path, p);
            p.setStyle(Paint.Style.FILL); p.setColor(bg); c.drawCircle(x, y, dp(7), p);
            p.setColor(ac()); c.drawCircle(x, y, dp(5), p);
        }
    }

    /** Penampang ketinggian sepanjang rute. */
    static final class Hill extends View {
        Climb k; double len;
        Hill(Context c) { super(c); }
        @Override protected void onDraw(Canvas c) {
            if (k == null) return;
            double span = Math.max(20, k.high - k.low), lo = (k.high + k.low - span) / 2; // rute datar tetap terlihat datar
            float l = dp(52), r = getWidth() - dp(4), t = dp(10), b = getHeight() - dp(26);
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG); p.setTypeface(med); p.setTextSize(dp(13));
            for (int i = 0; i < 2; i++) {
                float y = i == 0 ? t : b;
                p.setColor(line()); p.setStrokeWidth(dp(1)); c.drawLine(l, y, r, y, p);
                p.setColor(dim()); c.drawText(Math.round(i == 0 ? lo + span : lo) + " m", 0, y + dp(4.5f), p);
            }
            p.setColor(dim()); c.drawText("0", l, getHeight() - dp(6), p);
            p.setTextAlign(Paint.Align.RIGHT); c.drawText(Fmt.km(len) + " km", r, getHeight() - dp(6), p);
            Path q = new Path(); int n = k.line.length;
            for (int i = 0; i < n; i++) { float x = l + (r - l) * i / (n - 1), y = (float) (b - (b - t) * (k.line[i] - lo) / span); if (i == 0) q.moveTo(x, y); else q.lineTo(x, y); }
            Path f = new Path(q); f.lineTo(r, b); f.lineTo(l, b); f.close();
            p.setStyle(Paint.Style.FILL); p.setColor(a(ac(), 40)); c.drawPath(f, p);
            p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(dp(3)); p.setStrokeJoin(Paint.Join.ROUND); p.setStrokeCap(Paint.Cap.ROUND); p.setColor(ac()); c.drawPath(q, p);
        }
    }

    /** Panah arah pulang. 0 derajat = lurus ke depan. */
    static final class Arrow extends View {
        float deg;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        Arrow(Context c) { super(c); }
        @Override protected void onDraw(Canvas c) {
            float s = Math.min(getWidth(), getHeight()) / 24f;
            c.translate(getWidth() / 2f, getHeight() / 2f); c.rotate(deg); c.scale(s, s);
            Path a = new Path();
            a.moveTo(0, -9); a.lineTo(7, 8); a.lineTo(0, 4.5f); a.lineTo(-7, 8); a.close();
            p.setColor(ac()); p.setStyle(Paint.Style.FILL_AND_STROKE); p.setStrokeWidth(1.5f); p.setStrokeJoin(Paint.Join.ROUND);
            c.drawPath(a, p);
        }
    }

    /** Batang kemajuan tipis. */
    static final class Bar extends View {
        private float f;
        int on = ac(), off = line();
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        Bar(Context c) { super(c); }
        void set(double v) { f = (float) Math.max(0, Math.min(1, v)); invalidate(); }
        @Override protected void onDraw(Canvas c) {
            float h = getHeight(), w = getWidth();
            p.setColor(off); c.drawRoundRect(0, 0, w, h, h / 2, h / 2, p);
            if (f > 0) { p.setColor(on); c.drawRoundRect(0, 0, Math.max(h, w * f), h, h / 2, h / 2, p); }
        }
    }
}
