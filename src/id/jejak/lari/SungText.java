package id.jejak.lari;

import android.content.Context;
import android.graphics.*;
import android.os.SystemClock;
import android.text.Layout;
import android.widget.TextView;

/**
 * Satu baris lirik. Yang belum dinyanyikan pudar, lalu warna penuh menyapu dari kiri dengan tepi halus.
 * Ukuran efeknya (pudar 30%, 95% ke 100% dalam 166 ms) mengikuti ytm-rs, src/preset.rs dan src/ui/karaoke.rs (GPL-3.0).
 * LRCLIB hanya punya waktu per baris, jadi laju sapuan di dalam baris adalah perkiraan dari panjang teksnya.
 */
final class SungText extends TextView {
    private final int on, dim;
    private long from, dur, pos, at; private float speed = 1;
    private boolean active, sung, running;

    SungText(Context c, String s) {
        super(c); on = Ui.fg; dim = Ui.a(Ui.fg, 77);
        setText(s); setTextSize(24); setTypeface(Ui.semi); setTextColor(on); setLineSpacing(0, 1.12f);
        setPivotX(0); setScaleX(0.95f); setScaleY(0.95f);
    }

    /** Baris yang sudah lewat tetap terang, yang belum pudar. */
    void rest(boolean done) {
        if (!active && sung == done) return;
        active = false; sung = done; size(0.95f); invalidate();
    }

    /** Baris ini sedang dinyanyikan. Dipanggil berkala untuk mencocokkan posisi. */
    void sing(long from, long dur, long pos, float speed, boolean running) {
        if (!active) { active = true; sung = false; size(1); }
        this.from = from; this.dur = Math.max(1, dur); this.pos = pos; this.speed = speed; this.running = running; at = SystemClock.uptimeMillis();
        invalidate();
    }

    private void size(float s) {
        if (android.animation.ValueAnimator.areAnimatorsEnabled()) animate().scaleX(s).scaleY(s).setDuration(166).setInterpolator(Ui.OUT); else { setScaleX(s); setScaleY(s); }
    }

    @Override protected void onSizeChanged(int w, int h, int a, int b) { super.onSizeChanged(w, h, a, b); setPivotX(0); setPivotY(h / 2f); }

    @Override protected void onDraw(Canvas c) {
        Layout l = getLayout(); if (l == null) { super.onDraw(c); return; }
        Paint p = getPaint(); c.save(); c.translate(getCompoundPaddingLeft(), getExtendedPaddingTop());
        if (!active) { p.setColor(sung ? on : dim); l.draw(c); c.restore(); return; }
        float k = !android.animation.ValueAnimator.areAnimatorsEnabled() ? 1 : Math.max(0, Math.min(1, (pos + (running ? (SystemClock.uptimeMillis() - at) * speed : 0) - from) / dur));
        sweep(c, l, k, on, dim, -getPaddingLeft(), getWidth());
        c.restore();
        if (running && k < 1) postInvalidateOnAnimation();
    }

    /** Warna penuh sampai bagian k dari teks, dengan tepi halus. Dipakai juga oleh widget musik. */
    static void sweep(Canvas c, Layout l, float k, int on, int dim, float x0, float x9) {
        Paint p = l.getPaint(); float edge = p.getTextSize() * 0.7f, head = k * l.getText().length();
        for (int i = 0; i < l.getLineCount(); i++) {
            int a = l.getLineStart(i), b = l.getLineEnd(i);
            c.save(); c.clipRect(x0, l.getLineTop(i), x9, l.getLineBottom(i));
            if (k >= 1 || head >= b) p.setColor(on);
            else if (head <= a) p.setColor(dim);
            else {
                int n = (int) head; float u = l.getPrimaryHorizontal(n), v = n + 1 >= b ? l.getLineRight(i) : l.getPrimaryHorizontal(n + 1), x = u + (v - u) * (head - n);
                p.setColor(on); p.setShader(new LinearGradient(x - edge / 2, 0, x + edge / 2, 0, on, dim, Shader.TileMode.CLAMP));
            }
            l.draw(c); p.setShader(null); c.restore();
        }
    }
}
