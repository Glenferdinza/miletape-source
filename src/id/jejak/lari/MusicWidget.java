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

    static void paint(Context c) {
        if (!on(c)) return;
        MusicService m = MusicService.live; MusicService.Saved old = m == null ? MusicService.saved(c) : null;
        MusicService.Song s = m != null ? m.song() : old != null ? old.song() : null;
        String t = s == null || s.thumb == null ? "" : s.thumb;
        if (!t.equals(artOf)) { artOf = t; art = null; if (!t.isEmpty()) Art.get(c, t, 300, b -> { if (t.equals(artOf)) { art = b; paint(c); } }); }
        Lyrics.Result r = lyric(c, m); int at = m == null ? -1 : m.lineAt();
        AppWidgetManager w = AppWidgetManager.getInstance(c);
        for (int id : w.getAppWidgetIds(name(c))) { Map<SizeF, RemoteViews> v = new HashMap<>(); for (SizeF z : sizes(w, id)) v.put(z, view(c, m, s, r, at, z.getWidth(), z.getHeight())); w.updateAppWidget(id, new RemoteViews(v)); }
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

    /**
     * Majukan sapuan warna di baris yang sedang dinyanyikan. Widgetnya dikirim utuh, karena layar utama
     * mengabaikan pembaruan sebagian untuk widget dengan beberapa ukuran.
     * @return true kalau barisnya belum selesai
     */
    static boolean sweep(Context c) {
        MusicService m = MusicService.live; Lyrics.Result r = lyric(c, m); int at = m == null ? -1 : m.lineAt();
        if (r == null || !r.synced || at < 0 || !on(c)) return false;
        boolean more = m.sung(at) < 1; paint(c); return more;
    }

    private static RemoteViews view(Context c, MusicService m, MusicService.Song s, Lyrics.Result r, int at, float w, float h) {
        RemoteViews v = new RemoteViews(c.getPackageName(), R.layout.music);
        boolean words = r != null && h >= 120, cover = !words && h >= 190 && art != null;
        v.setViewVisibility(R.id.m_art, s != null && art != null && !cover ? View.VISIBLE : View.GONE);
        float tw = w - 20 - (s != null && art != null && !cover ? 54 : 0) - (s == null ? 0 : w >= 230 ? 96 : 48);
        put(c, v, R.id.m_title, s == null ? "Belum ada lagu" : s.title, layout(c, s == null ? "Belum ada lagu" : s.title, R.font.plex_semibold, 15, tw, 1), 1, ON);
        put(c, v, R.id.m_artist, s == null ? "Ketuk untuk memilih" : s.artist, layout(c, s == null ? "Ketuk untuk memilih" : s.artist, R.font.plex_regular, 13, tw, 1), 1, 0xC8F4F6F3);
        v.setViewVisibility(R.id.m_cover, cover ? View.VISIBLE : View.GONE);
        if (art != null) { v.setImageViewBitmap(R.id.m_art, art); if (cover) v.setImageViewBitmap(R.id.m_cover, art); }
        v.setViewVisibility(R.id.m_words, words ? View.VISIBLE : View.GONE);
        v.removeAllViews(R.id.m_words); if (words) lines(c, v, m, r, at, w - 24, h - 72);
        boolean on = m != null && m.playing();
        v.setImageViewResource(R.id.m_play, on ? R.drawable.ic_pause : R.drawable.ic_play); v.setContentDescription(R.id.m_play, on ? "Jeda musik" : "Putar musik");
        v.setViewVisibility(R.id.m_play, s == null ? View.GONE : View.VISIBLE); v.setViewVisibility(R.id.m_next, s != null && w >= 230 ? View.VISIBLE : View.GONE);
        v.setOnClickPendingIntent(R.id.m_play, press(c, "toggle", 21)); v.setOnClickPendingIntent(R.id.m_next, press(c, "next", 22));
        v.setOnClickPendingIntent(R.id.m_root, PendingIntent.getActivity(c, 8, new Intent(c, MainActivity.class).setAction(MainActivity.MUSIC).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE));
        return v;
    }

    private static final int ON = 0xFFF4F6F3, DIM = 0x4DF4F6F3; // pudar 30%, sama dengan SungText di pemutar

    /**
     * Baris lirik dengan gaya yang sama seperti di pemutar: yang lewat dan yang dinyanyikan terang, berikutnya pudar.
     * Tinggi tiap baris diukur dulu, jadi tidak ada baris yang terpotong di tepi widget.
     * Acuan: YouTube Music https://mobbin.com/screens/9f870e67-8546-49b6-8786-e479e6b87256
     */
    private static void lines(Context c, RemoteViews v, MusicService m, Lyrics.Result r, int at, float w, float h) {
        float sp = Ui.pref(c).getInt("wSize", 20); int n = r.lines.size();
        if (!r.synced) { sp *= 0.8f; for (int i = 0; i < n; i++) { String t = r.lines.get(i).text; if (t.isEmpty()) continue; h -= tall(c, t, sp, w); if (h < 0) break; add(c, v, R.layout.widget_line, R.id.m_line, t, sp, w, 1, ON); } return; }
        int now = Math.max(0, at); String t = r.lines.get(now).text;
        sp = fit(c, t, w, h);
        float small = sp * 0.95f, left = h - tall(c, t, sp, w); List<Integer> next = new ArrayList<>(); int before = -1;
        for (int i = now + 1; i < n; i++) {
            if (r.lines.get(i).text.isEmpty()) continue;
            float q = tall(c, r.lines.get(i).text, small, w); if (q > left) break;
            left -= q; next.add(i);
            if (next.size() == 1) for (int j = now - 1; j >= 0; j--) if (!r.lines.get(j).text.isEmpty()) { float o = tall(c, r.lines.get(j).text, small, w); if (o <= left) { left -= o; before = j; } break; }
        }
        if (before >= 0) add(c, v, R.layout.widget_line, R.id.m_line, r.lines.get(before).text, small, w, 1, ON);
        add(c, v, R.layout.widget_now, R.id.m_now, t, sp, w, at < 0 ? 0 : m.sung(at), ON);
        for (int i : next) add(c, v, R.layout.widget_line, R.id.m_line, r.lines.get(i).text, small, w, 0, ON);
    }

    /** Ukuran huruf baris utama: pilihan pengguna, dikecilkan kalau barisnya tidak muat. */
    private static float fit(Context c, String t, float w, float h) { float sp = Ui.pref(c).getInt("wSize", 20); while (sp > 12 && tall(c, t, sp, w) > h) sp--; return sp; }

    private static void add(Context c, RemoteViews v, int file, int id, String t, float sp, float w, float k, int color) {
        RemoteViews q = new RemoteViews(c.getPackageName(), file); put(c, q, id, t, layout(c, t, R.font.plex_semibold, sp, w, 3), k, color); v.addView(R.id.m_words, q);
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
