package id.jejak.lari;

import android.app.Activity;
import android.content.*;
import android.graphics.*;
import android.net.Uri;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.List;

final class Share {
    static final int W = 1080, H = 1350;

    static Bitmap recap(Recap r) {
        Bitmap b = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        c.drawColor(Ui.INK);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        text(c, p, "Lari " + r.title, 80, 140, 52, Ui.semi, Ui.PAPER);
        String km = Fmt.km1(r.dist);
        text(c, p, km, 72, 400, 230, Ui.semi, Ui.PAPER);
        float w = p.measureText(km);
        text(c, p, "km", 72 + w + 24, 400, 72, Ui.med, Ui.AC);
        Ui.Bars.draw(c, new RectF(80, 500, W - 80, 1060), r.bars, r.labels, 30, Ui.PAPER, false);
        float x = 80;
        for (String[] s : new String[][]{{"" + r.runs, "Lari"}, {Fmt.hours(r.moving), "Waktu"}, {Fmt.pace(r.moving / r.dist), "Pace rata-rata"}}) {
            text(c, p, s[0], x, 1200, 60, Ui.semi, Ui.PAPER);
            text(c, p, s[1], x, 1254, 34, Ui.reg, Ui.a(Ui.PAPER, 180));
            x += 310;
        }
        return b;
    }

    private static void text(Canvas c, Paint p, String s, float x, float y, float size, Typeface t, int color) {
        p.setTypeface(t); p.setTextSize(size); p.setColor(color); c.drawText(s, x, y, p);
    }

    private static File file(Context c, Db.Run r, String ext) {
        File d = new File(c.getCacheDir(), "share");
        d.mkdirs();
        return new File(d, "lari-" + Fmt.date(r.started, "yyyy-MM-dd-HHmm") + ext);
    }

    static void png(Activity a, Db.Run r, Bitmap b, Runnable fail) { png(a, file(a, r, ".png"), b, fail); }

    static void png(Activity a, String name, Bitmap b, Runnable fail) {
        File d = new File(a.getCacheDir(), "share");
        d.mkdirs();
        png(a, new File(d, name + ".png"), b, fail);
    }

    private static void png(Activity a, File f, Bitmap b, Runnable fail) {
        new Thread(() -> {
            try (OutputStream o = new FileOutputStream(f)) { b.compress(Bitmap.CompressFormat.PNG, 100, o); }
            catch (IOException e) { a.runOnUiThread(fail); return; }
            a.runOnUiThread(() -> send(a, f, "image/png"));
        }).start();
    }

    /** Simpan ke galeri. Android 13 ke atas tidak perlu izin untuk file milik sendiri. */
    static void keep(Activity a, Db.Run r, Bitmap b, Runnable ok, Runnable fail) {
        new Thread(() -> {
            ContentResolver q = a.getContentResolver(); ContentValues v = new ContentValues();
            v.put("_display_name", file(a, r, ".png").getName()); v.put("mime_type", "image/png"); v.put("relative_path", "Pictures/Miletape"); v.put("is_pending", 1);
            Uri u = null;
            try {
                u = q.insert(android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI, v); if (u == null) throw new IOException("galeri menolak");
                try (OutputStream o = q.openOutputStream(u)) { if (!b.compress(Bitmap.CompressFormat.PNG, 100, o)) throw new IOException("gagal ditulis"); }
                v.clear(); v.put("is_pending", 0); q.update(u, v, null, null); a.runOnUiThread(ok);
            } catch (IOException | RuntimeException e) { android.util.Log.w("jejak", "galeri", e); if (u != null) q.delete(u, null, null); a.runOnUiThread(fail); }
        }).start();
    }

    static void keepVideo(Activity a, File f, Runnable ok, Runnable fail) {
        new Thread(() -> {
            ContentResolver q = a.getContentResolver(); ContentValues v = new ContentValues();
            v.put("_display_name", f.getName()); v.put("mime_type", "video/mp4"); v.put("relative_path", "Movies/Miletape"); v.put("is_pending", 1); Uri u = null;
            try {
                u = q.insert(android.provider.MediaStore.Video.Media.EXTERNAL_CONTENT_URI, v); if (u == null) throw new IOException("galeri menolak");
                try (OutputStream o = q.openOutputStream(u)) { java.nio.file.Files.copy(f.toPath(), o); }
                v.clear(); v.put("is_pending", 0); q.update(u, v, null, null); a.runOnUiThread(ok);
            } catch (IOException | RuntimeException e) { android.util.Log.w("jejak", "galeri", e); if (u != null) q.delete(u, null, null); a.runOnUiThread(fail); }
        }).start();
    }

    /** Salin sebagai gambar, supaya desain transparan bisa ditempel di atas foto. */
    static void copy(Activity a, Db.Run r, Bitmap b, Runnable ok, Runnable fail) {
        File f = file(a, r, "-salin.png");
        new Thread(() -> {
            try (OutputStream o = new FileOutputStream(f)) { b.compress(Bitmap.CompressFormat.PNG, 100, o); } catch (IOException e) { a.runOnUiThread(fail); return; }
            a.runOnUiThread(() -> { a.getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newUri(a.getContentResolver(), "Lari", uri(f))); ok.run(); });
        }).start();
    }

    private static Uri uri(File f) { return new Uri.Builder().scheme("content").authority("id.jejak.lari.files").path(f.getName()).build(); }

    static void gpx(Activity a, Db.Run r, List<RunEngine.Pt> pts, double trim, Runnable fail) {
        // Ketinggian dari GPS sering meleset belasan meter, jadi diganti kalau data permukaan buminya sudah ada di HP.
        Climb k = new Dem(a).climb(pts);
        if (k != null) for (RunEngine.Pt p : pts) p.alt = k.at(p.d - pts.get(0).d);
        File f = file(a, r, trim > 0 ? "-samar.gpx" : ".gpx");
        try (OutputStream o = new FileOutputStream(f)) {
            o.write(Fmt.gpx(pts, "Lari " + Fmt.date(r.started, "d MMMM yyyy"), trim).getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) { fail.run(); return; }
        send(a, f, "application/gpx+xml");
    }

    static void send(Activity a, File f, String type) {
        Uri u = uri(f);
        Intent i = new Intent(Intent.ACTION_SEND).setType(type).putExtra(Intent.EXTRA_STREAM, u).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        i.setClipData(ClipData.newRawUri(f.getName(), u));
        a.startActivity(Intent.createChooser(i, null));
    }
}
