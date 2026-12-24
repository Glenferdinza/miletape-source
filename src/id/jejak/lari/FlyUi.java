package id.jejak.lari;

import android.animation.ValueAnimator;
import android.graphics.Canvas;
import android.os.SystemClock;
import android.view.*;
import android.widget.*;
import java.io.File;
import java.util.*;

/** Layar tayangan ulang rute: putar, jeda, geser waktu, dan jadikan video. */
final class FlyUi {
    private final MainActivity a; private final Fly fly; private final FrameLayout view; private final View stage; private final SeekBar bar; private final ImageView play; private final TextView film;
    private final long born = SystemClock.uptimeMillis(); private int frames; private double t; private long last; private boolean on, making, shut;

    FlyUi(MainActivity a, Db.Run r, List<RunEngine.Pt> pts) {
        this.a = a; MapView m = new MapView(a); m.fine = 0.6f; fly = new Fly(r, pts, m::tile);
        MapStore ms = MapStore.get(a); if (ms.auto()) ms.fetch(along(ms, pts)); // detail peta di sepanjang rute
        view = new FrameLayout(a); view.setBackgroundColor(Ui.bg); view.setClickable(true);
        int low = Ui.dp(76) + a.botIn;
        stage = new View(a) {
            @Override protected void onDraw(Canvas c) {
                long now = SystemClock.uptimeMillis(); float u = Ui.dp(100) / 100f, top = a.topIn + Ui.dp(60);
                // Mulai setelah peta di bawah kamera siap, paling lama 3 detik. Setelah itu petak di depan dipesan duluan.
                if (on && t == 0 && now - born < 3000 && fly.warm(getWidth(), getHeight(), u, 0, top, low) + fly.warm(getWidth(), getHeight(), u, 2, top, low) > 0) last = now;
                else if (on && ++frames % 8 == 0) fly.warm(getWidth(), getHeight(), u, Math.min(fly.secs, t + 1.5), top, low);
                if (on) { t += Math.min(100, now - last) / 1000.0; if (t >= fly.secs) { t = fly.secs; set(false); } } last = now;
                fly.draw(c, getWidth(), getHeight(), u, t, top, low);
                if (on) { bar.setProgress((int) (t / fly.secs * 1000)); postInvalidateOnAnimation(); } else if (!shut) postInvalidateDelayed(400); // petak yang baru jadi ikut tampil
            }
        };
        stage.setContentDescription("Tayangan ulang rute"); stage.setOnClickListener(v -> toggle()); view.addView(stage, new FrameLayout.LayoutParams(-1, -1));
        ImageView back = a.tool(R.drawable.ic_close, "Tutup tayangan ulang", Ui.fg, this::close); back.setBackground(Ui.round(Ui.over(), 26));
        FrameLayout.LayoutParams bp = new FrameLayout.LayoutParams(Ui.dp(52), Ui.dp(52)); bp.setMargins(Ui.dp(16), a.topIn + Ui.dp(8), 0, 0); view.addView(back, bp);
        film = Ui.button(a, "Jadikan video", Ui.over(), Ui.fg, 52); film.setPadding(Ui.dp(20), 0, Ui.dp(20), 0); film.setOnClickListener(v -> film(r));
        FrameLayout.LayoutParams fp = new FrameLayout.LayoutParams(-2, Ui.dp(52), Gravity.TOP | Gravity.END); fp.setMargins(0, a.topIn + Ui.dp(8), Ui.dp(16), 0); view.addView(film, fp);

        LinearLayout l = Ui.row(a); l.setPadding(Ui.dp(12), 0, Ui.dp(12), a.botIn + Ui.dp(8));
        play = a.tool(R.drawable.ic_pause, "Jeda", Ui.fg, this::toggle); l.addView(play, new LinearLayout.LayoutParams(Ui.dp(56), Ui.dp(56)));
        bar = new SeekBar(a); bar.setMax(1000); bar.setSplitTrack(false); bar.setContentDescription("Posisi tayangan"); android.content.res.ColorStateList c = android.content.res.ColorStateList.valueOf(Ui.ac()); bar.setProgressTintList(c); bar.setThumbTintList(c); bar.setProgressBackgroundTintList(android.content.res.ColorStateList.valueOf(Ui.a(Ui.fg, 120)));
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            private boolean was;
            @Override public void onProgressChanged(SeekBar b, int v, boolean user) { if (user) { t = v / 1000.0 * fly.secs; stage.invalidate(); } }
            @Override public void onStartTrackingTouch(SeekBar b) { was = on; set(false); }
            @Override public void onStopTrackingTouch(SeekBar b) { if (was) set(true); }
        });
        l.addView(bar, new LinearLayout.LayoutParams(0, Ui.dp(56), 1)); view.addView(l, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));

        a.root.addView(view, new FrameLayout.LayoutParams(-1, -1)); boolean move = ValueAnimator.areAnimatorsEnabled();
        if (move) { view.setAlpha(0); view.animate().alpha(1).setDuration(200); }
        set(move); // animasi dimatikan di HP: mulai dalam keadaan jeda, user yang menggeser
    }

    private static List<Long> along(MapStore ms, List<RunEngine.Pt> pts) {
        Set<Long> l = new LinkedHashSet<>();
        for (int z : new int[]{MapStore.MID, MapStore.NEAR}) { int n = 1 << z; for (RunEngine.Pt q : pts) { int x = (int) (MapTile.wx(q.lon) * n), y = (int) (MapTile.wy(q.lat) * n); if (!ms.has(z, x, y)) l.add(MapStore.key(z, x, y)); } }
        return new ArrayList<>(l);
    }

    private void set(boolean go) {
        if (go && t >= fly.secs) t = 0;
        on = go; last = SystemClock.uptimeMillis(); play.setImageResource(go ? R.drawable.ic_pause : R.drawable.ic_play); play.setContentDescription(go ? "Jeda" : "Putar");
        if (go) view.setKeepScreenOn(true); else view.setKeepScreenOn(making); stage.invalidate();
    }
    private void toggle() { if (!making) set(!on); }
    void pause() { if (on) set(false); }

    void close() {
        shut = true; on = false; a.fly = null;
        if (ValueAnimator.areAnimatorsEnabled()) view.animate().alpha(0).setDuration(120).withEndAction(() -> a.root.removeView(view)); else a.root.removeView(view);
    }

    private void film(Db.Run r) {
        if (making) return;
        making = true; set(false); film.setText("Menyiapkan"); int[] was = {-1};
        File d = new File(a.getCacheDir(), "share"); d.mkdirs(); File f = new File(d, "lari-" + Fmt.date(r.started, "yyyy-MM-dd-HHmm") + ".mp4");
        MapView m = new MapView(a); m.fine = 0.6f; Fly own = new Fly(r, Db.get(a).points(r.id), m::now);
        new Thread(() -> {
            boolean ok = false; long at = SystemClock.uptimeMillis();
            try { ok = own.film(f, k -> { int q = (int) (k * 100); if (q != was[0]) { was[0] = q; a.runOnUiThread(() -> { if (making) film.setText("Video " + q + "%"); }); } return !shut; }); android.util.Log.d("jejak", "video " + f.length() + " byte, " + (SystemClock.uptimeMillis() - at) + " ms"); }
            catch (java.io.IOException | RuntimeException | OutOfMemoryError e) { android.util.Log.w("jejak", "video", e); }
            boolean good = ok; if (!good) f.delete();
            a.runOnUiThread(() -> {
                making = false; film.setText("Jadikan video"); view.setKeepScreenOn(on); if (shut || a.isDestroyed()) return;
                if (!good) { a.toast("Video gagal dibuat. Cek sisa penyimpanan HP.", null, null); return; }
                LinearLayout l = a.openSheet("Video siap");
                a.wide(l, "Bagikan video", true, () -> { a.closeSheet(); Share.send(a, f, "video/mp4"); });
                a.wide(l, "Simpan ke galeri", false, () -> { a.closeSheet(); Share.keepVideo(a, f, () -> a.toast("Tersimpan di galeri, folder Miletape", null, null), () -> a.toast("Gagal menyimpan. Cek sisa penyimpanan HP.", null, null)); });
                l.addView(Ui.tv(a, "Video ini memperlihatkan peta asli, termasuk titik awal dan akhir larimu. Hati-hati kalau mulai dari rumah.", 14, Ui.reg, Ui.dim()), Ui.lp(-1, -2, 4, 14, 4, 0));
            });
        }, "video").start();
    }
}
