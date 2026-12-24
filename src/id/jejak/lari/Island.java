package id.jejak.lari;

import android.animation.ValueAnimator;
import android.content.Intent;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.view.*;
import android.widget.*;

/** Pil hitam di bawah notch, tampil di atas aplikasi lain. Ketuk untuk membesar. */
final class Island {
    private final RunService s;
    private final WindowManager wm;
    private FrameLayout box;
    private LinearLayout pill, big;
    private TextView km, right, bKm, bTime, bPace, tog;
    private boolean open;
    private final Runnable close = () -> expand(false);

    Island(RunService s) { this.s = s; wm = s.getSystemService(WindowManager.class); }

    void show() {
        if (box != null) return;
        Ui.init(s);
        box = new FrameLayout(s);
        box.setOnTouchListener((v, e) -> { if (e.getAction() == MotionEvent.ACTION_OUTSIDE && open) expand(false); return false; });
        pill = Ui.row(s); shape(pill, 20);
        pill.setPadding(Ui.dp(16), Ui.dp(9), Ui.dp(16), Ui.dp(9));
        km = Ui.tv(s, "", 15, Ui.semi, Ui.PAPER); right = Ui.tv(s, "", 15, Ui.semi, Ui.AC);
        pill.addView(km); pill.addView(right, Ui.lp(-2, -2, 18, 0, 0, 0));
        pill.setOnClickListener(v -> expand(true));
        box.addView(pill, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER_HORIZONTAL));

        big = Ui.col(s); shape(big, 34); big.setPadding(Ui.dp(22), Ui.dp(18), Ui.dp(22), Ui.dp(18));
        LinearLayout r = Ui.row(s);
        bKm = stat(r, "Jarak, km"); bTime = stat(r, "Waktu"); bPace = stat(r, "Pace kini");
        big.addView(r, new LinearLayout.LayoutParams(-1, -2));
        LinearLayout b = Ui.row(s);
        tog = Ui.button(s, "", Ui.AC, Ui.INK, 46); tog.setOnClickListener(v -> { s.toggle(); later(); });
        TextView app = Ui.button(s, "Buka", Ui.a(Ui.PAPER, 38), Ui.PAPER, 46);
        app.setOnClickListener(v -> { expand(false); s.startActivity(new Intent(s, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); });
        b.addView(app, Ui.w(1)); LinearLayout.LayoutParams l = Ui.w(1); l.leftMargin = Ui.dp(10); b.addView(tog, l);
        big.addView(b, Ui.lp(-1, -2, 0, 16, 0, 0));
        big.setVisibility(View.GONE);
        box.addView(big, new FrameLayout.LayoutParams(Math.min(Ui.dp(372), s.getResources().getDisplayMetrics().widthPixels - Ui.dp(24)), -2, Gravity.CENTER_HORIZONTAL));

        WindowManager.LayoutParams p = new WindowManager.LayoutParams(-2, -2, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                        | WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH, PixelFormat.TRANSLUCENT);
        p.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        p.y = Ui.dp(4);
        p.setTitle("Miletape island");
        open = false;
        try { wm.addView(box, p); } catch (RuntimeException e) { box = null; return; } // izin dicabut: notifikasi tetap ada
        update();
        pop(pill, 0.6f, 240);
    }

    private void shape(View v, int r) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(Ui.INK); g.setCornerRadius(Ui.dp(r)); g.setStroke(Ui.dp(1), Ui.a(Ui.PAPER, 38));
        v.setBackground(g);
    }

    private TextView stat(LinearLayout r, String label) {
        LinearLayout c = Ui.col(s);
        TextView v = Ui.tv(s, "", 24, Ui.semi, Ui.PAPER);
        c.addView(v); c.addView(Ui.tv(s, label, 13, Ui.reg, Ui.a(Ui.PAPER, 175)));
        r.addView(c, Ui.w(1));
        return v;
    }

    private void later() { if (box != null) { box.removeCallbacks(close); box.postDelayed(close, 6000); } }

    private void expand(boolean on) {
        if (box == null || on == open) return;
        open = on;
        box.removeCallbacks(close);
        pill.setVisibility(on ? View.GONE : View.VISIBLE); big.setVisibility(on ? View.VISIBLE : View.GONE);
        update();
        if (on) { pop(big, 0.55f, 280); later(); } else pop(pill, 1.15f, 140);
    }

    private void pop(View v, float from, long ms) {
        if (!ValueAnimator.areAnimatorsEnabled()) return;
        v.post(() -> {
            v.setPivotX(v.getWidth() / 2f); v.setPivotY(0);
            v.setScaleX(from); v.setScaleY(from); v.setAlpha(0.4f);
            v.animate().scaleX(1).scaleY(1).alpha(1).setDuration(ms).setInterpolator(Ui.OUT);
        });
    }

    void update() {
        if (box == null) return;
        long n = RunService.now();
        if (open) {
            bKm.setText(Fmt.km(s.eng.dist)); bTime.setText(Fmt.time(s.eng.moving(n))); bPace.setText(Fmt.pace(s.paceNow(n)));
            tog.setText(s.eng.state == RunEngine.PAUSED ? "Lanjut" : "Jeda");
        } else {
            km.setText(Fmt.km(s.eng.dist) + " km");
            String st = s.status();
            right.setText(st.equals("Berjalan") ? (s.phaseText() != null ? s.phaseText() : Fmt.time(s.eng.moving(n))) : st);
        }
    }

    void hide() {
        if (box == null) return;
        box.removeCallbacks(close);
        try { wm.removeView(box); } catch (RuntimeException ignored) { }
        box = null;
    }
}
