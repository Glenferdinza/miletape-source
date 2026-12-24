package id.jejak.lari;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import java.util.ArrayList;
import java.util.List;

final class Db extends SQLiteOpenHelper {
    static final class Run {
        long id, started, moving, best1, best5;
        double dist;
        int batt0, batt1;
        String thumb, note; List<MusicService.Song> songs = java.util.Collections.emptyList(); // songs hanya untuk cadangan
        int feel;                              // 0 kosong, 1 ringan, 2 sedang, 3 berat
        long shoe;
        int spm;                               // langkah per menit rata-rata, 0 kalau tidak tercatat
        String sig;                            // sidik rute, null kalau belum dihitung
    }

    /** Rute yang dibuat sendiri atau disimpan dari lari. */
    static final class Way { long id; String name; double[] ll; double dist; }

    static final class Shoe { long id; String name; double base, dist; int limit; boolean retired; double total() { return base + dist; } }

    private static Db one;
    static synchronized Db get(Context c) { return one == null ? one = new Db(c.getApplicationContext()) : one; }

    private Db(Context c) { super(c, "jejak.db", null, 8); setWriteAheadLoggingEnabled(true); }

    private static final String SHOES = "CREATE TABLE shoes(id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT, base REAL DEFAULT 0, lim INTEGER DEFAULT 500, retired INTEGER DEFAULT 0)";

    @Override public void onCreate(SQLiteDatabase d) {
        d.execSQL("CREATE TABLE runs(id INTEGER PRIMARY KEY AUTOINCREMENT, started INTEGER, dist REAL DEFAULT 0, moving INTEGER DEFAULT 0,"
                + "done INTEGER DEFAULT 0, deleted INTEGER DEFAULT 0, batt0 INTEGER, batt1 INTEGER DEFAULT -1, best1 INTEGER DEFAULT -1,"
                + "best5 INTEGER DEFAULT -1, target REAL DEFAULT 0, thumb TEXT, iv TEXT, feel INTEGER DEFAULT 0, note TEXT, shoe INTEGER DEFAULT 0, spm INTEGER DEFAULT 0, sig TEXT)");
        d.execSQL(SHOES); v4(d); v5(d); v6(d); v7(d);
        d.execSQL("CREATE TABLE points(run INTEGER, seg INTEGER, lat REAL, lon REAL, alt REAL, wall INTEGER, d REAL, m INTEGER, est INTEGER DEFAULT 0)");
        d.execSQL("CREATE INDEX pr ON points(run)");
    }

    private static void v4(SQLiteDatabase d) {
        d.execSQL("CREATE TABLE routes(id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT, ll TEXT, dist REAL)");
        d.execSQL("CREATE TABLE tempo(song INTEGER PRIMARY KEY, bpm INTEGER)");
        d.execSQL("CREATE TABLE got(k TEXT PRIMARY KEY, song INTEGER)");
    }

    /** Musik online: lagu yang dikenal, album atau playlist tersimpan, dan playlist buatan sendiri. */
    private static void v5(SQLiteDatabase d) {
        d.execSQL("CREATE TABLE yt(vid TEXT PRIMARY KEY, title TEXT, artist TEXT, artistId TEXT, albumId TEXT, thumb TEXT, dur INTEGER, fav INTEGER DEFAULT 0, played INTEGER DEFAULT 0, gain REAL DEFAULT 0)");
        d.execSQL("CREATE TABLE ytcol(id TEXT PRIMARY KEY, kind INTEGER, title TEXT, sub TEXT, thumb TEXT, at INTEGER)");
        d.execSQL("CREATE TABLE ytlist(id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT)");
        d.execSQL("CREATE TABLE ytin(list INTEGER, vid TEXT, pos INTEGER, PRIMARY KEY(list, vid))");
    }

    @Override public void onUpgrade(SQLiteDatabase d, int a, int b) {
        if (a < 2) d.execSQL("ALTER TABLE runs ADD COLUMN iv TEXT");
        if (a < 3) {
            d.execSQL("ALTER TABLE runs ADD COLUMN feel INTEGER DEFAULT 0");
            d.execSQL("ALTER TABLE runs ADD COLUMN note TEXT");
            d.execSQL("ALTER TABLE runs ADD COLUMN shoe INTEGER DEFAULT 0");
            d.execSQL(SHOES);
        }
        if (a < 4) { d.execSQL("ALTER TABLE runs ADD COLUMN spm INTEGER DEFAULT 0"); d.execSQL("ALTER TABLE runs ADD COLUMN sig TEXT"); v4(d); }
        if (a < 5) v5(d);
        if (a < 6) v6(d);
        if (a < 7) v7(d);
        if (a < 8) d.execSQL("ALTER TABLE points ADD COLUMN est INTEGER DEFAULT 0");
    }

    /** Lagu yang terdengar selama lari. */
    private static void v7(SQLiteDatabase d) { d.execSQL("CREATE TABLE ran(run INTEGER, title TEXT, artist TEXT, thumb TEXT, dur INTEGER, PRIMARY KEY(run, title, artist))"); }
    void ran(long run, MusicService.Song s) { getWritableDatabase().execSQL("INSERT OR IGNORE INTO ran VALUES(?,?,?,?,?)", new Object[]{run, s.title, s.artist == null ? "" : s.artist, s.thumb == null ? "" : s.thumb, s.dur}); }
    List<MusicService.Song> ran(long run) {
        List<MusicService.Song> l = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery("SELECT title,artist,thumb,dur FROM ran WHERE run=? ORDER BY rowid", new String[]{"" + run})) {
            while (c.moveToNext()) { MusicService.Song s = YtMusic.song("", c.getString(0)); s.artist = c.getString(1); s.thumb = c.getString(2); s.dur = c.getLong(3); l.add(s); }
        }
        return l;
    }

    /** Selera: angka hangat tiap lagu dan kapan dihitung. Lagu yang pernah diputar di versi lama dianggap didengar sekali. */
    private static void v6(SQLiteDatabase d) {
        d.execSQL("ALTER TABLE yt ADD COLUMN heat REAL DEFAULT 0");
        d.execSQL("ALTER TABLE yt ADD COLUMN heatAt INTEGER DEFAULT 0");
        d.execSQL("UPDATE yt SET heat=1, heatAt=played WHERE played>0");
    }

    long begin(long wall, double target, int batt, String iv) {
        ContentValues v = new ContentValues();
        v.put("started", wall); v.put("target", target); v.put("batt0", batt); v.put("iv", iv);
        return getWritableDatabase().insert("runs", null, v);
    }

    void point(long run, RunEngine.Pt p) {
        ContentValues v = new ContentValues();
        v.put("run", run); v.put("seg", p.seg); v.put("lat", p.lat); v.put("lon", p.lon);
        if (!Double.isNaN(p.alt)) v.put("alt", p.alt);
        v.put("wall", p.wall); v.put("d", p.d); v.put("m", p.m); if (p.est) v.put("est", 1);
        getWritableDatabase().insert("points", null, v);
    }

    /** Titik perkiraan yang digeser setelah GPS kembali. */
    void bend(long run, List<RunEngine.Pt> l) {
        SQLiteDatabase d = getWritableDatabase(); d.beginTransaction();
        try { for (RunEngine.Pt p : l) d.execSQL("UPDATE points SET lat=?, lon=? WHERE run=? AND est=1 AND seg=? AND d=?", new Object[]{p.lat, p.lon, run, p.seg, p.d}); d.setTransactionSuccessful(); }
        finally { d.endTransaction(); }
    }

    void moving(long run, long ms, double dist) {
        getWritableDatabase().execSQL("UPDATE runs SET moving=?, dist=? WHERE id=?", new Object[]{ms, dist, run});
    }

    void finish(long run, List<RunEngine.Pt> pts, double dist, long moving, int batt) {
        getWritableDatabase().execSQL("UPDATE runs SET done=1, dist=?, moving=?, batt1=?, best1=?, best5=?, thumb=?, sig=? WHERE id=?",
                new Object[]{dist, moving, batt, RunEngine.best(pts, 1000), RunEngine.best(pts, 5000), Track.thumb(pts), sigText(pts), run});
    }

    private static String sigText(List<RunEngine.Pt> pts) { double[] s = Route.sig(pts); return s == null ? "" : Route.text(s); }
    void spm(long run, int v) { getWritableDatabase().execSQL("UPDATE runs SET spm=? WHERE id=?", new Object[]{v, run}); }

    /** Sidik rute untuk lari dari versi lama. Panggil di luar thread utama. */
    void fillSigs() {
        for (Run r : runs()) if (r.sig == null) getWritableDatabase().execSQL("UPDATE runs SET sig=? WHERE id=?", new Object[]{sigText(points(r.id)), r.id});
    }

    List<Way> ways() {
        List<Way> l = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery("SELECT id,name,ll,dist FROM routes ORDER BY id DESC", null)) {
            while (c.moveToNext()) {
                Way w = new Way();
                w.id = c.getLong(0); w.name = c.getString(1); w.ll = Route.parse(c.getString(2)); w.dist = c.getDouble(3);
                if (w.ll != null) l.add(w);
            }
        }
        return l;
    }
    Way way(long id) { for (Way w : ways()) if (w.id == id) return w; return null; }
    long saveWay(Way w) {
        ContentValues v = new ContentValues();
        v.put("name", w.name); v.put("ll", Route.text(w.ll)); v.put("dist", w.dist);
        if (w.id > 0) { getWritableDatabase().update("routes", v, "id=?", new String[]{"" + w.id}); return w.id; }
        return w.id = getWritableDatabase().insert("routes", null, v);
    }
    void dropWay(long id) { getWritableDatabase().execSQL("DELETE FROM routes WHERE id=?", new Object[]{id}); }

    java.util.Map<Long, Integer> tempos() {
        java.util.Map<Long, Integer> m = new java.util.HashMap<>();
        try (Cursor c = getReadableDatabase().rawQuery("SELECT song,bpm FROM tempo", null)) { while (c.moveToNext()) m.put(c.getLong(0), c.getInt(1)); }
        return m;
    }
    void tempo(long song, int bpm) { getWritableDatabase().execSQL("INSERT OR REPLACE INTO tempo VALUES(?,?)", new Object[]{song, bpm}); }

    /** Lagu yang pernah diunduh: kunci katalog dan id lagu di HP. */
    java.util.Map<String, Long> got() {
        java.util.Map<String, Long> m = new java.util.HashMap<>();
        try (Cursor c = getReadableDatabase().rawQuery("SELECT k,song FROM got", null)) { while (c.moveToNext()) m.put(c.getString(0), c.getLong(1)); }
        return m;
    }
    void got(String k, long song) { getWritableDatabase().execSQL("INSERT OR REPLACE INTO got VALUES(?,?)", new Object[]{k, song}); }
    void lost(String k) { getWritableDatabase().execSQL("DELETE FROM got WHERE k=?", new Object[]{k}); }

    void drop(long run) {
        SQLiteDatabase d = getWritableDatabase();
        d.execSQL("DELETE FROM points WHERE run=?", new Object[]{run});
        d.execSQL("DELETE FROM ran WHERE run=?", new Object[]{run});
        d.execSQL("DELETE FROM runs WHERE id=?", new Object[]{run});
    }

    void deleted(long run, boolean on) { getWritableDatabase().execSQL("UPDATE runs SET deleted=? WHERE id=?", new Object[]{on ? 1 : 0, run}); }

    /** Hapus permanen lari yang sudah lewat masa "Urungkan". */
    void purge() {
        SQLiteDatabase d = getWritableDatabase();
        d.execSQL("DELETE FROM points WHERE run IN (SELECT id FROM runs WHERE deleted=1)");
        d.execSQL("DELETE FROM ran WHERE run IN (SELECT id FROM runs WHERE deleted=1)");
        d.execSQL("DELETE FROM runs WHERE deleted=1");
    }

    private List<Run> query(String where, String... args) {
        List<Run> l = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery("SELECT id,started,dist,moving,batt0,batt1,best1,best5,thumb,feel,note,shoe,spm,sig FROM runs WHERE deleted=0 AND " + where, args)) {
            while (c.moveToNext()) {
                Run r = new Run();
                r.id = c.getLong(0); r.started = c.getLong(1); r.dist = c.getDouble(2); r.moving = c.getLong(3);
                r.batt0 = c.getInt(4); r.batt1 = c.getInt(5); r.best1 = c.getLong(6); r.best5 = c.getLong(7);
                r.thumb = c.isNull(8) ? "" : c.getString(8);
                r.feel = c.getInt(9); r.note = c.isNull(10) ? "" : c.getString(10); r.shoe = c.getLong(11);
                r.spm = c.getInt(12); r.sig = c.isNull(13) ? null : c.getString(13);
                l.add(r);
            }
        }
        return l;
    }

    List<Run> runs() { return query("done=1 ORDER BY started DESC"); }
    Run run(long id) { List<Run> l = query("id=?", "" + id); return l.isEmpty() ? null : l.get(0); }
    /** Lari yang terputus karena aplikasi atau HP mati. */
    Run unfinished() { List<Run> l = query("done=0 ORDER BY id DESC LIMIT 1"); return l.isEmpty() ? null : l.get(0); }

    double target(long id) {
        try (Cursor c = getReadableDatabase().rawQuery("SELECT target FROM runs WHERE id=?", new String[]{"" + id})) { return c.moveToFirst() ? c.getDouble(0) : 0; }
    }

    void extra(long run, int feel, String note, long shoe) {
        getWritableDatabase().execSQL("UPDATE runs SET feel=?, note=?, shoe=? WHERE id=?", new Object[]{feel, note, shoe, run});
    }

    List<Shoe> shoes() {
        List<Shoe> l = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery("SELECT s.id,s.name,s.base,s.lim,s.retired,COALESCE((SELECT SUM(dist) FROM runs WHERE shoe=s.id AND done=1 AND deleted=0),0) FROM shoes s ORDER BY s.retired, s.id DESC", null)) {
            while (c.moveToNext()) {
                Shoe s = new Shoe();
                s.id = c.getLong(0); s.name = c.getString(1); s.base = c.getDouble(2); s.limit = c.getInt(3); s.retired = c.getInt(4) == 1; s.dist = c.getDouble(5);
                l.add(s);
            }
        }
        return l;
    }

    long saveShoe(Shoe s) {
        ContentValues v = new ContentValues();
        v.put("name", s.name); v.put("base", s.base); v.put("lim", s.limit); v.put("retired", s.retired ? 1 : 0);
        if (s.id > 0) { getWritableDatabase().update("shoes", v, "id=?", new String[]{"" + s.id}); return s.id; }
        return s.id = getWritableDatabase().insert("shoes", null, v);
    }

    String interval(long id) {
        try (Cursor c = getReadableDatabase().rawQuery("SELECT iv FROM runs WHERE id=?", new String[]{"" + id})) { return c.moveToFirst() ? c.getString(0) : null; }
    }

    List<RunEngine.Pt> points(long run) {
        List<RunEngine.Pt> l = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery("SELECT seg,lat,lon,alt,wall,d,m,est FROM points WHERE run=? ORDER BY rowid", new String[]{"" + run})) {
            while (c.moveToNext()) {
                RunEngine.Pt p = new RunEngine.Pt();
                p.seg = c.getInt(0); p.lat = c.getDouble(1); p.lon = c.getDouble(2); p.alt = c.isNull(3) ? Double.NaN : c.getDouble(3);
                p.wall = c.getLong(4); p.d = c.getDouble(5); p.m = c.getLong(6); p.est = c.getInt(7) == 1;
                l.add(p);
            }
        }
        return l;
    }

    // ---------- Musik online ----------

    void ytPut(MusicService.Song s) {
        SQLiteDatabase d = getWritableDatabase();
        d.execSQL("INSERT OR IGNORE INTO yt(vid) VALUES(?)", new Object[]{s.vid});
        d.execSQL("UPDATE yt SET title=?, artist=?, artistId=COALESCE(?,artistId), albumId=COALESCE(?,albumId), thumb=COALESCE(?,thumb), dur=? WHERE vid=?",
                new Object[]{s.title, s.artist, s.artistId, s.albumId, s.thumb, s.dur, s.vid});
    }
    private List<MusicService.Song> yt(String sql, String... args) {
        List<MusicService.Song> l = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery("SELECT y.vid,y.title,y.artist,y.artistId,y.albumId,y.thumb,y.dur FROM yt y " + sql, args)) {
            while (c.moveToNext()) {
                if (c.isNull(1)) continue;
                MusicService.Song s = YtMusic.song(c.getString(0), c.getString(1));
                s.artist = c.isNull(2) ? "" : c.getString(2); s.artistId = c.getString(3); s.albumId = c.getString(4); s.thumb = c.getString(5); s.dur = c.getLong(6);
                l.add(s);
            }
        }
        return l;
    }
    List<MusicService.Song> ytFavs() { return yt("WHERE fav>0 ORDER BY fav DESC"); }
    List<MusicService.Song> ytRecent() { return yt("WHERE played>0 ORDER BY played DESC LIMIT 100"); }
    List<MusicService.Song> ytIn(long list) { return yt("JOIN ytin i ON i.vid=y.vid WHERE i.list=? ORDER BY i.pos", "" + list); }
    private double num(String sql, String... args) { try (Cursor c = getReadableDatabase().rawQuery(sql, args)) { return c.moveToFirst() ? c.getDouble(0) : 0; } }
    boolean ytFav(String vid) { return num("SELECT fav FROM yt WHERE vid=?", vid) > 0; }
    void ytFav(MusicService.Song s, boolean on) { ytPut(s); getWritableDatabase().execSQL("UPDATE yt SET fav=? WHERE vid=?", new Object[]{on ? System.currentTimeMillis() : 0, s.vid}); }
    void ytPlayed(MusicService.Song s) { ytPut(s); getWritableDatabase().execSQL("UPDATE yt SET played=? WHERE vid=?", new Object[]{System.currentTimeMillis(), s.vid}); }
    static String artist(MusicService.Song s) { return s.artistId != null ? s.artistId : s.artist == null ? "" : s.artist.toLowerCase(java.util.Locale.ROOT); }
    void ytHeat(MusicService.Song s, double w) {
        long now = System.currentTimeMillis(); ytPut(s);
        double v = Taste.add(num("SELECT heat FROM yt WHERE vid=?", s.vid), (long) num("SELECT heatAt FROM yt WHERE vid=?", s.vid), now, w);
        getWritableDatabase().execSQL("UPDATE yt SET heat=?, heatAt=? WHERE vid=?", new Object[]{v, now, s.vid});
        android.util.Log.d("jejak", String.format(java.util.Locale.US, "selera %.2f: %s", v, s.title));
    }
    /** Dari cadangan. Catatan yang lebih baru di HP ini tidak ditimpa. */
    void ytTaste(MusicService.Song s, double heat, long at, long played) {
        ytPut(s);
        getWritableDatabase().execSQL("UPDATE yt SET heat=?, heatAt=? WHERE vid=? AND heatAt<?", new Object[]{Math.max(-3, Math.min(20, heat)), at, s.vid, at});
        getWritableDatabase().execSQL("UPDATE yt SET played=MAX(played,?) WHERE vid=?", new Object[]{played, s.vid});
    }
    /** Angka hangat hari ini per lagu. Favorit dianggap sudah didengar dua kali. */
    private java.util.Map<String, Double> heats() {
        java.util.Map<String, Double> m = new java.util.HashMap<>(); long now = System.currentTimeMillis();
        try (Cursor c = getReadableDatabase().rawQuery("SELECT vid,heat,heatAt,fav FROM yt WHERE heat!=0 OR fav>0", null)) { while (c.moveToNext()) m.put(c.getString(0), Taste.fade(c.getDouble(1), c.getLong(2), now) + (c.getLong(3) > 0 ? 2 : 0)); }
        return m;
    }
    /** Lagu yang paling sering didengar akhir-akhir ini. */
    List<MusicService.Song> ytTop(int n) {
        java.util.Map<String, Double> m = heats(); List<MusicService.Song> l = yt("WHERE heat>0 OR fav>0");
        l.removeIf(s -> m.getOrDefault(s.vid, 0.0) < 0.1); l.sort((a, b) -> Double.compare(m.get(b.vid), m.get(a.vid)));
        return new ArrayList<>(l.subList(0, Math.min(n, l.size())));
    }
    List<MusicService.Song> ytMix(List<List<MusicService.Song>> src, java.util.Set<String> skip, int n) {
        java.util.Map<String, Double> m = heats(), who = new java.util.HashMap<>();
        for (MusicService.Song s : yt("WHERE heat>0 OR fav>0")) who.merge(artist(s), Math.max(0, m.getOrDefault(s.vid, 0.0)), Double::sum);
        return Taste.blend(src, s -> s.vid, Db::artist, m, who, skip, n);
    }
    float ytGain(String vid) { return (float) num("SELECT gain FROM yt WHERE vid=?", vid); }
    void ytGain(String vid, float g) { getWritableDatabase().execSQL("INSERT OR IGNORE INTO yt(vid) VALUES(?)", new Object[]{vid}); getWritableDatabase().execSQL("UPDATE yt SET gain=? WHERE vid=?", new Object[]{g, vid}); }

    List<YtMusic.Item> ytSaved() {
        List<YtMusic.Item> l = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery("SELECT id,kind,title,sub,thumb FROM ytcol ORDER BY at DESC", null)) {
            while (c.moveToNext()) { YtMusic.Item i = new YtMusic.Item(); i.id = c.getString(0); i.kind = c.getInt(1); i.title = c.getString(2); i.sub = c.getString(3); i.thumb = c.getString(4); l.add(i); }
        }
        return l;
    }
    boolean ytSaved(String id) { return num("SELECT COUNT(*) FROM ytcol WHERE id=?", id) > 0; }
    void ytSave(YtMusic.Item i, boolean on) {
        if (on) getWritableDatabase().execSQL("INSERT OR REPLACE INTO ytcol VALUES(?,?,?,?,?,?)", new Object[]{i.id, i.kind, i.title, i.sub, i.thumb, System.currentTimeMillis()});
        else getWritableDatabase().execSQL("DELETE FROM ytcol WHERE id=?", new Object[]{i.id});
    }

    /** Playlist sendiri: id, nama, jumlah lagu. */
    List<Object[]> ytLists() {
        List<Object[]> l = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery("SELECT id,name,(SELECT COUNT(*) FROM ytin WHERE list=ytlist.id) FROM ytlist ORDER BY id DESC", null)) { while (c.moveToNext()) l.add(new Object[]{c.getLong(0), c.getString(1), c.getInt(2)}); }
        return l;
    }
    long ytList(String name) { ContentValues v = new ContentValues(); v.put("name", name); return getWritableDatabase().insert("ytlist", null, v); }
    void ytDropList(long id) { getWritableDatabase().execSQL("DELETE FROM ytin WHERE list=?", new Object[]{id}); getWritableDatabase().execSQL("DELETE FROM ytlist WHERE id=?", new Object[]{id}); }
    void ytAdd(long list, MusicService.Song s) { ytPut(s); getWritableDatabase().execSQL("INSERT OR IGNORE INTO ytin VALUES(?,?,(SELECT COALESCE(MAX(pos),0)+1 FROM ytin WHERE list=?))", new Object[]{list, s.vid, list}); }
    void ytAddAll(long list, List<MusicService.Song> l) {
        SQLiteDatabase d = getWritableDatabase(); d.beginTransaction();
        try { for (MusicService.Song s : l) ytAdd(list, s); d.setTransactionSuccessful(); } finally { d.endTransaction(); }
    }
    void ytCut(long list, String vid) { getWritableDatabase().execSQL("DELETE FROM ytin WHERE list=? AND vid=?", new Object[]{list, vid}); }
}
