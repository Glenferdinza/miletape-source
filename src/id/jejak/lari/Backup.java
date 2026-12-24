package id.jejak.lari;

import android.content.Context;
import android.content.SharedPreferences;
import android.database.sqlite.SQLiteDatabase;
import android.util.JsonReader;
import android.util.JsonToken;
import android.util.JsonWriter;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/** Semua lari dalam satu file (JSON yang dikompres). Dibaca dan ditulis per titik supaya hemat RAM. */
final class Backup {
    static int write(Context c, OutputStream out) throws IOException {
        Db db = Db.get(c);
        SharedPreferences pref = Ui.pref(c);
        List<Db.Run> runs = db.runs();
        try (JsonWriter w = new JsonWriter(new OutputStreamWriter(new GZIPOutputStream(new BufferedOutputStream(out)), StandardCharsets.UTF_8))) {
            w.beginObject().name("app").value("jejak").name("v").value(1);
            w.name("goal").value(pref.getInt("goal", 15)).name("kg").value(pref.getInt("kg", 60));
            w.name("plan").beginArray().value(pref.getBoolean("planOn", false) ? 1 : 0).value(pref.getInt("planDone", 0))
                    .value(pref.getInt("planDays", Plan.DAYS)).value(pref.getInt("planHour", 6)).endArray();
            w.name("shoes").beginArray();       // harus sebelum runs, karena runs merujuk ke sini
            for (Db.Shoe s : db.shoes()) w.beginArray().value(s.id).value(s.name).value(s.base).value(s.limit).value(s.retired ? 1 : 0).endArray();
            w.endArray();
            w.name("routes").beginArray();
            for (Db.Way q : db.ways()) w.beginArray().value(q.name).value(Route.text(q.ll)).value(q.dist).endArray();
            w.endArray();
            w.name("runs").beginArray();
            for (Db.Run r : runs) {
                w.beginObject().name("started").value(r.started).name("dist").value(r.dist).name("moving").value(r.moving)
                        .name("batt0").value(r.batt0).name("batt1").value(r.batt1)
                        .name("feel").value(r.feel).name("note").value(r.note).name("shoe").value(r.shoe).name("spm").value(r.spm).name("songs"); songs(w, db.ran(r.id));
                w.name("points").beginArray();
                for (RunEngine.Pt p : db.points(r.id)) {
                    w.beginArray().value(p.seg).value(p.lat).value(p.lon);
                    if (Double.isNaN(p.alt)) w.nullValue(); else w.value(p.alt);
                    w.value(p.wall).value(p.d).value(p.m); if (p.est) w.value(1); w.endArray();
                }
                w.endArray().endObject();
            }
            w.endArray();
            w.name("ytfav"); songs(w, db.ytFavs());
            w.name("ytlists").beginArray();
            for (Object[] q : db.ytLists()) { w.beginArray().value((String) q[1]); songs(w, db.ytIn((Long) q[0])); w.endArray(); }
            w.endArray();
            w.name("taste").beginArray();
            try (android.database.Cursor q = db.getReadableDatabase().rawQuery("SELECT vid,title,artist,thumb,dur,heat,heatAt,played FROM yt WHERE title IS NOT NULL AND (heat!=0 OR played>0) ORDER BY vid", null)) {
                while (q.moveToNext()) w.beginArray().value(q.getString(0)).value(q.getString(1)).value(q.isNull(2) ? "" : q.getString(2)).value(q.isNull(3) ? "" : q.getString(3))
                        .value(q.getLong(4)).value(q.getDouble(5)).value(q.getLong(6)).value(q.getLong(7)).endArray();
            }
            w.endArray().endObject();
        }
        return runs.size();
    }

    private static void songs(JsonWriter w, List<MusicService.Song> l) throws IOException {
        w.beginArray();
        for (MusicService.Song s : l) w.beginArray().value(s.vid).value(s.title).value(s.artist).value(s.thumb == null ? "" : s.thumb).value(s.dur).endArray();
        w.endArray();
    }
    private static List<MusicService.Song> songs(JsonReader j) throws IOException {
        List<MusicService.Song> l = new ArrayList<>();
        j.beginArray();
        while (j.hasNext()) { j.beginArray(); MusicService.Song s = YtMusic.song(j.nextString(), j.nextString()); s.artist = j.nextString(); s.thumb = j.nextString(); s.dur = j.nextLong(); j.endArray(); l.add(s); }
        j.endArray();
        return l;
    }

    /** Gabungkan ke riwayat yang ada. Lari dengan waktu mulai sama dilewati. Kalau file rusak, tidak ada yang berubah.
     *  @return {ditambahkan, dilewati} */
    static int[] read(Context c, InputStream in) throws IOException { return read(c, in, false); }
    /** @param mine target dan berat di HP ini dipertahankan kalau sudah diisi */
    static int[] read(Context c, InputStream in, boolean mine) throws IOException {
        Db db = Db.get(c);
        Set<Long> have = new HashSet<>();
        for (Db.Run r : db.runs()) have.add(r.started);
        int added = 0, skipped = 0, goal = 0, kg = 0;
        boolean ours = false, ended = false;
        int[] plan = null;
        Map<Long, Long> shoe = new HashMap<>(); // id di file -> id di HP ini
        SQLiteDatabase d = db.getWritableDatabase();
        d.beginTransaction();
        try (JsonReader j = new JsonReader(new InputStreamReader(new GZIPInputStream(new BufferedInputStream(in)), StandardCharsets.UTF_8))) {
            j.beginObject();
            while (j.hasNext()) {
                String k = j.nextName();
                if (k.equals("app")) ours = j.nextString().equals("jejak");
                else if (k.equals("v")) { if (j.nextInt() > 1) throw new IOException("versi lebih baru"); }
                else if (k.equals("goal")) goal = j.nextInt();
                else if (k.equals("kg")) kg = j.nextInt();
                else if (k.equals("plan")) { j.beginArray(); plan = new int[]{j.nextInt(), j.nextInt(), j.nextInt(), j.nextInt()}; j.endArray(); }
                else if (k.equals("shoes") && ours) {
                    Map<String, Long> names = new HashMap<>();
                    for (Db.Shoe s : db.shoes()) names.put(s.name, s.id);
                    j.beginArray();
                    while (j.hasNext()) {
                        Db.Shoe s = new Db.Shoe();
                        j.beginArray(); long old = j.nextLong(); s.name = j.nextString(); s.base = j.nextDouble(); s.limit = j.nextInt(); s.retired = j.nextInt() == 1; j.endArray();
                        Long id = names.get(s.name);
                        shoe.put(old, id != null ? id : db.saveShoe(s));
                    }
                    j.endArray();
                }
                else if (k.equals("routes") && ours) {
                    Set<String> names = new HashSet<>();
                    for (Db.Way q : db.ways()) names.add(q.name + Route.text(q.ll));
                    j.beginArray();
                    while (j.hasNext()) {
                        Db.Way q = new Db.Way();
                        j.beginArray(); q.name = j.nextString(); q.ll = Route.parse(j.nextString()); q.dist = j.nextDouble(); j.endArray();
                        if (q.ll != null && names.add(q.name + Route.text(q.ll))) db.saveWay(q);
                    }
                    j.endArray();
                }
                else if (k.equals("runs") && ours) {
                    j.beginArray();
                    while (j.hasNext()) {
                        Db.Run r = new Db.Run();
                        List<RunEngine.Pt> pts = run(j, r);
                        if (r.started <= 0 || !(r.dist > 0) || r.moving <= 0) throw new IOException("data lari rusak");
                        if (!have.add(r.started)) { skipped++; continue; }
                        long id = db.begin(r.started, 0, r.batt0, null);
                        for (RunEngine.Pt p : pts) db.point(id, p);
                        db.finish(id, pts, r.dist, r.moving, r.batt1);
                        db.extra(id, r.feel, r.note, shoe.getOrDefault(r.shoe, 0L));
                        if (r.spm > 0) db.spm(id, r.spm);
                        for (MusicService.Song s : r.songs) db.ran(id, s);
                        added++;
                    }
                    j.endArray(); ended = true;
                }
                else if (k.equals("ytfav") && ours) { List<MusicService.Song> l = songs(j); Collections.reverse(l); for (MusicService.Song s : l) if (!db.ytFav(s.vid)) db.ytFav(s, true); }
                else if (k.equals("ytlists") && ours) {
                    Map<String, Long> names = new HashMap<>(); for (Object[] q : db.ytLists()) names.put((String) q[1], (Long) q[0]);
                    j.beginArray();
                    while (j.hasNext()) {
                        j.beginArray(); String n = j.nextString(); Long id = names.get(n); if (id == null) names.put(n, id = db.ytList(n));
                        for (MusicService.Song s : songs(j)) db.ytAdd(id, s);
                        j.endArray();
                    }
                    j.endArray();
                }
                else if (k.equals("taste") && ours) {
                    j.beginArray();
                    while (j.hasNext()) {
                        j.beginArray(); MusicService.Song s = YtMusic.song(j.nextString(), j.nextString()); s.artist = j.nextString(); s.thumb = j.nextString(); s.dur = j.nextLong();
                        if (s.thumb.isEmpty()) s.thumb = null;
                        db.ytTaste(s, j.nextDouble(), j.nextLong(), j.nextLong()); j.endArray();
                    }
                    j.endArray();
                }
                else j.skipValue();
            }
            j.endObject();
            if (!ours || !ended) throw new IOException("bukan cadangan Miletape");
            d.setTransactionSuccessful();
        } catch (IllegalStateException | NumberFormatException e) { throw new IOException(e); }
        finally { d.endTransaction(); }
        SharedPreferences.Editor e = Ui.pref(c).edit();
        if (mine && Ui.pref(c).contains("goal")) goal = 0;
        if (mine && Ui.pref(c).contains("kg")) kg = 0;
        if (goal >= 5 && goal <= 100) e.putInt("goal", goal);
        if (kg >= 35 && kg <= 150) e.putInt("kg", kg);
        // Rencana di HP ini tidak ditimpa kalau sudah berjalan.
        if (plan != null && !Ui.pref(c).contains("planDone") && plan[1] >= 0 && plan[1] <= Plan.TOTAL && plan[3] >= 0 && plan[3] < 24)
            e.putBoolean("planOn", plan[0] == 1).putInt("planDone", plan[1]).putInt("planDays", plan[2] & 127).putInt("planHour", plan[3]);
        e.apply();
        Reminder.schedule(c);
        return new int[]{added, skipped};
    }

    private static List<RunEngine.Pt> run(JsonReader j, Db.Run r) throws IOException {
        List<RunEngine.Pt> l = new ArrayList<>();
        j.beginObject();
        while (j.hasNext()) switch (j.nextName()) {
            case "started": r.started = j.nextLong(); break;
            case "dist": r.dist = j.nextDouble(); break;
            case "moving": r.moving = j.nextLong(); break;
            case "batt0": r.batt0 = j.nextInt(); break;
            case "batt1": r.batt1 = j.nextInt(); break;
            case "feel": r.feel = Math.max(0, Math.min(3, j.nextInt())); break;
            case "note": r.note = j.nextString(); break;
            case "spm": r.spm = Math.max(0, Math.min(300, j.nextInt())); break;
            case "songs": r.songs = songs(j); break;
            case "shoe": r.shoe = j.nextLong(); break;
            case "points":
                j.beginArray();
                while (j.hasNext()) {
                    RunEngine.Pt p = new RunEngine.Pt();
                    j.beginArray();
                    p.seg = j.nextInt(); p.lat = j.nextDouble(); p.lon = j.nextDouble();
                    if (j.peek() == JsonToken.NULL) { j.nextNull(); p.alt = Double.NaN; } else p.alt = j.nextDouble();
                    p.wall = j.nextLong(); p.d = j.nextDouble(); p.m = j.nextLong(); p.est = j.hasNext() && j.nextInt() == 1;
                    j.endArray();
                    if (Math.abs(p.lat) > 90 || Math.abs(p.lon) > 180) throw new IOException("koordinat rusak");
                    l.add(p);
                }
                j.endArray(); break;
            default: j.skipValue();
        }
        j.endObject();
        return l;
    }
}
