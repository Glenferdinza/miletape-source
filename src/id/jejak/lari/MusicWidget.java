package id.jejak.lari;

import android.app.PendingIntent;
import android.appwidget.*;
import android.content.*;
import android.graphics.*;
import android.text.*;
import android.util.SizeF;
import android.view.View;
import android.widget.RemoteViews;
import java.util.*;

/**
 * Widget musik: sampul, tombol putar, dan lirik berjalan. Isinya menyesuaikan ukuran widget.
 * Layar utama tidak bisa memuat font dari aplikasi, jadi teksnya digambar di sini supaya sama dengan lirik di pemutar.
 * Gambarnya hanya menyimpan transparansi (1 byte per titik), lalu diwarnai di layar utama.
 */
public final class MusicWidget extends AppWidgetProvider {
    @Override public void onUpdate(Context c, AppWidgetManager m, int[] ids) { paint(c); if (MusicService.live != null) MusicService.live.words(); }

    static ComponentName name(Context c) { return new ComponentName(c, MusicWidget.class); }
    static boolean on(Context c) { AppWidgetManager m = AppWidgetManager.getInstance(c); return m != null && m.getAppWidgetIds(name(c)).length > 0; }

    private static Bitmap art; private static String artOf;

    static void paint(Context c) { paint(c, -1); }

    private static long wait; // sampai potongan sapuan berikutnya, 0 kalau tidak ada

    /** @param was baris yang tadi dinyanyikan kalau lagunya baru saja pindah baris, selain itu -1 */
    static void paint(Context c, int was) {
        if (!on(c)) return;
        wait = 0;
        MusicService m = MusicService.live; MusicService.Saved old = m == null ? MusicService.saved(c) : null;
        MusicService.Song s = m != null ? m.song() : old != null ? old.song() : null;
        String t = s == null || s.thumb == null ? "" : s.thumb;
        if (!t.equals(artOf)) { artOf = t; art = null; if (!t.isEmpty()) Art.get(c, t, 300, b -> { if (t.equals(artOf)) { art = b; paint(c); } }); }
        Lyrics.Result r = lyric(c, m); int at = m == null ? -1 : m.lineAt();
        AppWidgetManager w = AppWidgetManager.getInstance(c);
        for (int id : w.getAppWidgetIds(name(c))) { Map<SizeF, RemoteViews> v = new HashMap<>(); for (SizeF z : sizes(w, id)) v.put(z, view(c, m, s, r, at, was, z.getWidth(), z.getHeight())); w.updateAppWidget(id, new RemoteViews(v)); }
        if (m != null) m.wipeIn(wait);
    }

    private static Lyrics.Result lyric(Context c, MusicService m) { return m != null && Ui.pref(c).getBoolean("wLyric", true) ? m.lines() : null; }

    /** Ukuran asli dari layar utama, supaya jumlah baris lirik pas. Kalau belum diketahui, pakai beberapa ukuran umum. */
    private static List<SizeF> sizes(AppWidgetManager w, int id) {
        List<SizeF> l = w.getAppWidgetOptions(id).getParcelableArrayList(AppWidgetManager.OPTION_APPWIDGET_SIZES, SizeF.class);
        if (l != null && !l.isEmpty()) return l.size() > 16 ? l.subList(0, 16) : l;
        l = new ArrayList<>(); for (int x : new int[]{140, 230}) for (int y : new int[]{50, 120, 190, 270, 380}) l.add(new SizeF(x, y));
        return l;
    }
    @Override public void onAppWidgetOptionsChanged(Context c, AppWidgetManager m, int id, android.os.Bundle b) { paint(c); }

    private static RemoteViews view(Context c, MusicService m, MusicService.Song s, Lyrics.Result r, int at, int was, float w, float h) {
        RemoteViews v = new RemoteViews(c.getPackageName(), R.layout.music);
        boolean words = r != null && h >= 120, cover = !words && h >= 190 && art != null;
        v.setViewVisibility(R.id.m_art, s != null && art != null && !cover ? View.VISIBLE : View.GONE);
        float tw = w - 20 - (s != null && art != null && !cover ? 54 : 0) - (s == null ? 0 : w >= 230 ? 96 : 48);
        put(c, v, R.id.m_title, s == null ? "Belum ada lagu" : s.title, layout(c, s == null ? "Belum ada lagu" : s.title, R.font.plex_semibold, 15, tw, 1), 1, ON);
        put(c, v, R.id.m_artist, s == null ? "Ketuk untuk memilih" : s.artist, layout(c, s == null ? "Ketuk untuk memilih" : s.artist, R.font.plex_regular, 13, tw, 1), 1, 0xC8F4F6F3);
        v.setViewVisibility(R.id.m_cover, cover ? View.VISIBLE : View.GONE);
        if (art != null) { v.setImageViewBitmap(R.id.m_art, art); if (cover) v.setImageViewBitmap(R.id.m_cover, art); }
        v.setViewVisibility(R.id.m_words, words ? View.VISIBLE : View.GONE);
        v.removeAllViews(R.id.m_words); if (words) lines(c, v, m, r, at, was, w - 24, h - 72);
        boolean on = m != null && m.playing();
        v.setImageViewResource(R.id.m_play, on ? R.drawable.ic_pause : R.drawable.ic_play); v.setContentDescription(R.id.m_play, on ? "Jeda musik" : "Putar musik");
        v.setViewVisibility(R.id.m_play, s == null ? View.GONE : View.VISIBLE); v.setViewVisibility(R.id.m_next, s != null && w >= 230 ? View.VISIBLE : View.GONE);
        v.setOnClickPendingIntent(R.id.m_play, press(c, "toggle", 21)); v.setOnClickPendingIntent(R.id.m_next, press(c, "next", 22));
        v.setOnClickPendingIntent(R.id.m_root, PendingIntent.getActivity(c, 8, new Intent(c, MainActivity.class).setAction(MainActivity.MUSIC).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE));
        return v;
    }

    private static final int ON = 0xFFF4F6F3, DIM = 0x4DF4F6F3; // pudar 30%, sama dengan SungText di pemutar

    /** Lama sapuan (milidetik) dan jarak geser (dp) yang tersedia, dibuat oleh tools/gerak.sh. */
    private static final int[] SAPU = {200, 250, 310, 390, 480, 600, 750, 930, 1160, 1450, 1800, 2250, 2800, 3500, 4400, 5500, 7000}, GESER = {0, 20, 26, 32, 38, 44, 50, 56, 62, 68, 74, 80, 86, 92, 98, 104, 110, 116};
    private static int near(int[] l, float x) { int b = l[0]; for (int i : l) if (Math.abs(i - x) < Math.abs(b - x)) b = i; return b; }
    private static RemoteViews file(Context c, String n) { return new RemoteViews(c.getPackageName(), c.getResources().getIdentifier(n, "layout", c.getPackageName())); }

    private static final class Row { final int i; final float sp, h; float y; Row(int i, float sp, float h) { this.i = i; this.sp = sp; this.h = h; } }

    /** Baris mana saja yang muat dan letaknya, supaya tidak ada yang terpotong di tepi widget. */
    private static List<Row> plan(Context c, Lyrics.Result r, int at, float w, float h) {
        int n = r.lines.size(), now = Math.max(0, at); String t = r.lines.get(now).text; float sp = fit(c, t, w, h), small = sp * 0.95f;
        Row me = new Row(now, sp, tall(c, t, sp, w)); List<Row> l = new ArrayList<>(); l.add(me); float left = h - me.h;
        for (int i = now + 1; i < n; i++) {
            if (r.lines.get(i).text.isEmpty()) continue;
            float q = tall(c, r.lines.get(i).text, small, w); if (q > left) break;
            left -= q; l.add(new Row(i, small, q));
            if (l.size() == 2) for (int j = now - 1; j >= 0; j--) if (!r.lines.get(j).text.isEmpty()) { float o = tall(c, r.lines.get(j).text, small, w); if (o <= left) { left -= o; l.add(0, new Row(j, small, o)); } break; }
        }
        float y = left / 2; for (Row q : l) { q.y = y; y += q.h; }
        return l;
    }

    /**
     * Baris lirik dengan gaya yang sama seperti di pemutar: yang lewat dan yang dinyanyikan terang, berikutnya pudar.
     * Geser dan sapuannya animasi yang berjalan di layar utama sendiri, jadi mulus dan widget cukup dikirim sekali per baris teks.
     * Acuan: YouTube Music https://mobbin.com/screens/9f870e67-8546-49b6-8786-e479e6b87256
     */
    private static void lines(Context c, RemoteViews out, MusicService m, Lyrics.Result r, int at, int was, float w, float h) {
        if (!r.synced) {
            float sp = Ui.pref(c).getInt("wSize", 20) * 0.8f; RemoteViews v = file(c, "geser_0");
            for (Lyrics.Line q : r.lines) { if (q.text.isEmpty()) continue; h -= tall(c, q.text, sp, w); if (h < 0) break; add(c, v, q.text, sp, w, 1); }
            out.addView(R.id.m_words, v); return;
        }
        List<Row> l = plan(c, r, at, w, h); int now = Math.max(0, at); float up = 0; boolean move = m.sweeping();
        if (was >= 0 && move) for (Row o : plan(c, r, was, w, h)) for (Row q : l) if (o.i == now && q.i == now) up = o.y - q.y;
        RemoteViews v = file(c, "geser_" + (up < 14 ? 0 : near(GESER, up)));
        for (Row q : l) if (q.i == now) now(c, v, m, r.lines.get(now).text, q.sp, w, at, move); else add(c, v, r.lines.get(q.i).text, q.sp, w, q.i < now ? 1 : 0);
        out.addView(R.id.m_words, v);
    }

    /** Baris yang sedang dinyanyikan. Kalau teksnya turun baris, tiap baris teks disapu bergantian. */
    private static void now(Context c, RemoteViews v, MusicService m, String t, float sp, float w, int at, boolean move) {
        Layout l = layout(c, t, R.font.plex_semibold, sp, w, 3); int n = l.getText().length(); float k = at < 0 ? 0 : android.animation.ValueAnimator.areAnimatorsEnabled() ? m.sung(at) : 1, head = k * n;
        int i = 0; while (i < l.getLineCount() - 1 && head >= l.getLineEnd(i) - 0.5f) i++;
        float ms = (l.getLineEnd(i) - head) / n * m.span(at);
        if (at < 0 || !move || k >= 1 || ms < 120) { RemoteViews q = new RemoteViews(c.getPackageName(), R.layout.widget_line); put(c, q, R.id.m_line, t, l, at >= 0 && move ? 1 : k, ON); v.addView(R.id.m_list, q); return; }
        RemoteViews q = file(c, "sapu_" + near(SAPU, ms)); put(c, q, R.id.m_now, t, l, k, ON);
        int a = (int) Math.max(l.getLineStart(i), head); float x0 = a >= l.getLineEnd(i) ? l.getLineLeft(i) : l.getPrimaryHorizontal(a) + (a + 1 < l.getLineEnd(i) ? (l.getPrimaryHorizontal(a + 1) - l.getPrimaryHorizontal(a)) * Math.max(0, head - a) : 0);
        x0 = Math.max(l.getLineLeft(i), x0 - l.getPaint().getTextSize() * 0.35f); // mulai dari tepi pudar gambar dasarnya, supaya tidak tersisa bercak redup
        int x = (int) x0, y = l.getLineTop(i), wide = Math.max(1, (int) Math.ceil(l.getLineRight(i)) + 2 - x);
        Bitmap b = Bitmap.createBitmap(wide, l.getLineBottom(i) - y, Bitmap.Config.ALPHA_8); b.setDensity(c.getResources().getDisplayMetrics().densityDpi);
        Canvas z = new Canvas(b); z.translate(-x, -y); SungText.sweep(z, l, 1, ON, DIM, x, x + wide);
        q.setImageViewBitmap(R.id.m_over, b); q.setInt(R.id.m_over, "setColorFilter", ON); q.setViewPadding(R.id.m_pos, x, y, 0, 0);
        v.addView(R.id.m_list, q);
        if (i < l.getLineCount() - 1) wait = Math.max(wait, (long) ms + 20);
    }

    /** Ukuran huruf baris utama: pilihan pengguna, dikecilkan kalau barisnya tidak muat. */
    private static float fit(Context c, String t, float w, float h) { float sp = Ui.pref(c).getInt("wSize", 20); while (sp > 12 && tall(c, t, sp, w) > h) sp--; return sp; }

    private static void add(Context c, RemoteViews v, String t, float sp, float w, float k) {
        RemoteViews q = new RemoteViews(c.getPackageName(), R.layout.widget_line); put(c, q, R.id.m_line, t, layout(c, t, R.font.plex_semibold, sp, w, 3), k, ON); v.addView(R.id.m_list, q);
    }

    /** Tinggi satu baris lirik dalam dp, termasuk jarak atas bawahnya. */
    private static float tall(Context c, String t, float sp, float w) { return layout(c, t, R.font.plex_semibold, sp, w, 3).getHeight() / c.getResources().getDisplayMetrics().density + 8; }

    private static Layout layout(Context c, String t, int font, float sp, float w, int max) {
        android.util.DisplayMetrics d = c.getResources().getDisplayMetrics(); TextPaint p = new TextPaint(TextPaint.ANTI_ALIAS_FLAG | TextPaint.SUBPIXEL_TEXT_FLAG);
        p.setTypeface(c.getResources().getFont(font)); p.setTextSize(android.util.TypedValue.applyDimension(android.util.TypedValue.COMPLEX_UNIT_SP, sp, d));
        if (t.isEmpty()) t = " ";
        return StaticLayout.Builder.obtain(t, 0, t.length(), p, Math.max(1, (int) (w * d.density))).setLineSpacing(0, 1.12f).setMaxLines(max).setEllipsize(TextUtils.TruncateAt.END).build();
    }

    /** @param k bagian yang sudah dinyanyikan, 1 untuk warna penuh */
    private static void put(Context c, RemoteViews v, int id, String t, Layout l, float k, int color) {
        float wide = 1; for (int i = 0; i < l.getLineCount(); i++) wide = Math.max(wide, l.getLineRight(i));
        int w = Math.min(l.getWidth(), (int) Math.ceil(wide) + 2);
        Bitmap b = Bitmap.createBitmap(w, l.getHeight(), Bitmap.Config.ALPHA_8); b.setDensity(c.getResources().getDisplayMetrics().densityDpi);
        SungText.sweep(new Canvas(b), l, k, color, DIM, 0, w);
        v.setImageViewBitmap(id, b); v.setInt(id, "setColorFilter", ON); v.setContentDescription(id, t);
    }

    private static PendingIntent press(Context c, String a, int code) {
        return PendingIntent.getForegroundService(c, code, new Intent(c, MusicService.class).setAction(a), PendingIntent.FLAG_IMMUTABLE);
    }
}
