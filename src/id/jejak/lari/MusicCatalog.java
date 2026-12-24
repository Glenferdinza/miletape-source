package id.jejak.lari;

import android.content.*;
import android.net.Uri;
import android.os.Environment;
import android.provider.MediaStore;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.json.*;

/** Katalog musik terbuka (Audius, Internet Archive, Jamendo) dan pengunduh ke folder Music/Miletape. */
final class MusicCatalog {
    static final class Track {
        String source, id, title, artist, downloadUrl;
        int durationSec;
    }

    static Track of(MusicService.Song s) {
        Track t = new Track(); t.source = "yt"; t.id = s.vid; t.title = s.title; t.artist = s.artist; t.durationSec = (int) (s.dur / 1000);
        return t;
    }

    static final class Playlist {
        String source, id, title, subtitle;
        int trackCount;
    }

    static final class Feed {
        final List<Playlist> playlists = new ArrayList<>();
        final List<Track> tracks = new ArrayList<>();
        String note;
    }

    interface Progress {
        void onProgress(int percent);
    }

    static String sourceLabel(String src) {
        if ("yt".equals(src)) return "YouTube Music";
        if ("audius".equals(src)) return "Audius";
        if ("archive".equals(src)) return "Archive";
        if ("jamendo".equals(src)) return "Jamendo";
        return src;
    }

    static Feed fetch(String sourceFilter, String query, String jamendoKey) throws IOException, JSONException {
        Feed out = new Feed();
        String q = query == null ? "" : query.trim();
        boolean all = "all".equals(sourceFilter);
        List<String> notes = new ArrayList<>();

        if (all || "audius".equals(sourceFilter)) {
            try { fetchAudius(q, out); } catch (Exception e) { notes.add("Audius gagal dimuat"); }
        }
        if (all || "archive".equals(sourceFilter)) {
            try { fetchArchive(q, out); } catch (Exception e) { android.util.Log.w("jejak", "archive: " + e); notes.add("Archive gagal dimuat"); }
        }
        if (all || "jamendo".equals(sourceFilter)) {
            if (jamendoKey != null && !jamendoKey.trim().isEmpty()) {
                try { fetchJamendo(q, jamendoKey.trim(), out); } catch (Exception e) { notes.add("Jamendo gagal dimuat"); }
            } else if ("jamendo".equals(sourceFilter)) {
                notes.add("Jamendo butuh Client ID gratis di Setelan");
            }
        }
        if (!notes.isEmpty()) out.note = String.join(" · ", notes);
        return out;
    }

    static List<Track> fetchPlaylistTracks(Playlist pl, String jamendoKey) throws IOException, JSONException {
        List<Track> list = new ArrayList<>();
        if ("audius".equals(pl.source)) {
            String url = "https://api.audius.co/v1/playlists/" + enc(pl.id) + "/tracks";
            JSONObject root = new JSONObject(get(url));
            JSONArray data = root.optJSONArray("data");
            if (data != null) parseAudiusTracks(data, list);
            if (list.isEmpty()) {
                JSONObject alt = new JSONObject(get("https://api.audius.co/v1/playlists/" + enc(pl.id)));
                Object d = alt.opt("data");
                JSONObject po = d instanceof JSONArray ? ((JSONArray) d).optJSONObject(0) : d instanceof JSONObject ? (JSONObject) d : null;
                if (po != null && po.optJSONArray("tracks") != null) parseAudiusTracks(po.optJSONArray("tracks"), list);
            }
        } else if ("archive".equals(pl.source)) {
            JSONObject meta = new JSONObject(get("https://archive.org/metadata/" + enc(pl.id)));
            String server = meta.optString("server", "");
            String dir = meta.optString("dir", "");
            JSONArray files = meta.optJSONArray("files");
            JSONObject md = meta.optJSONObject("metadata");
            String fallbackArtist = md != null ? optStr(md, "creator", pl.subtitle) : pl.subtitle;
            if (files != null) {
                for (int i = 0; i < files.length(); i++) {
                    JSONObject f = files.optJSONObject(i);
                    if (f == null) continue;
                    String name = f.optString("name", "");
                    String fmt = f.optString("format", "").toLowerCase(Locale.US);
                    if (!name.toLowerCase(Locale.US).endsWith(".mp3") && !fmt.contains("mp3")) continue;
                    Track t = new Track();
                    t.source = "archive";
                    t.id = pl.id + "/" + name;
                    String title = f.optString("title", "");
                    if (title.isEmpty()) title = name.replaceAll("\\.[mM][pP]3$", "").replace('_', ' ');
                    t.title = title;
                    t.artist = optStr(f, "artist", fallbackArtist.isEmpty() ? "Internet Archive" : fallbackArtist);
                    t.durationSec = parseDuration(f.optString("length", "0"));
                    t.downloadUrl = !server.isEmpty() && !dir.isEmpty()
                            ? "https://" + server + dir + "/" + encodePath(name)
                            : "https://archive.org/download/" + enc(pl.id) + "/" + encodePath(name);
                    list.add(t);
                    if (list.size() >= 40) break;
                }
            }
        } else if ("jamendo".equals(pl.source) && jamendoKey != null && !jamendoKey.trim().isEmpty()) {
            String url = "https://api.jamendo.com/v3.0/playlists/tracks/?client_id=" + enc(jamendoKey.trim())
                    + "&format=json&audioformat=mp32&id=" + enc(pl.id);
            JSONObject root = new JSONObject(get(url));
            JSONArray res = root.optJSONArray("results");
            if (res != null && res.length() > 0) {
                JSONArray tracks = res.getJSONObject(0).optJSONArray("tracks");
                if (tracks != null) parseJamendoTracks(tracks, list);
            }
        }
        return list;
    }

    static Uri downloadToDevice(Context c, Track t, Progress cb) throws IOException {
        boolean yt = "yt".equals(t.source);
        if (!yt && (t.downloadUrl == null || t.downloadUrl.isEmpty())) throw new IOException("URL unduhan kosong");
        String safeTitle = sanitize(t.title);
        String safeArtist = sanitize(t.artist);
        String fileName = (safeArtist.isEmpty() ? safeTitle : safeTitle + " - " + safeArtist) + (yt ? ".m4a" : ".mp3");

        ContentResolver cr = c.getContentResolver();
        ContentValues v = new ContentValues();
        v.put(MediaStore.Audio.Media.DISPLAY_NAME, fileName);
        v.put(MediaStore.Audio.Media.TITLE, t.title);
        v.put(MediaStore.Audio.Media.ARTIST, t.artist);
        v.put(MediaStore.Audio.Media.MIME_TYPE, yt ? "audio/mp4" : "audio/mpeg");
        v.put(MediaStore.Audio.Media.IS_MUSIC, 1);
        v.put(MediaStore.Audio.Media.RELATIVE_PATH, Environment.DIRECTORY_MUSIC + "/Miletape");
        v.put(MediaStore.Audio.Media.IS_PENDING, 1);

        Uri uri = cr.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, v);
        if (uri == null) throw new IOException("Gagal membuat file di folder Music/Miletape");

        HttpURLConnection conn = null;
        File tmp = null;
        try {
            if (yt) {
                tmp = remux(c, ytFile(c, t.id, cb), t.id);
                try (InputStream in = new FileInputStream(tmp); OutputStream out = cr.openOutputStream(uri)) {
                    if (out == null) throw new IOException("Gagal membuka penyimpanan");
                    byte[] b = new byte[65536]; int n; while ((n = in.read(b)) > 0) out.write(b, 0, n);
                }
                ContentValues ok = new ContentValues(); ok.put(MediaStore.Audio.Media.IS_PENDING, 0);
                cr.update(uri, ok, null, null);
                if (cb != null) cb.onProgress(100);
                return uri;
            }
            conn = openWithRedirects(t.downloadUrl);
            int code = conn.getResponseCode();
            if (code < 200 || code >= 300) throw new IOException("Server membalas " + code);
            long total = conn.getContentLengthLong();
            try (InputStream in = new BufferedInputStream(conn.getInputStream());
                 OutputStream out = cr.openOutputStream(uri)) {
                if (out == null) throw new IOException("Gagal membuka penyimpanan");
                byte[] buf = new byte[16384];
                long read = 0;
                int n, lastPct = -1;
                while ((n = in.read(buf)) != -1) {
                    out.write(buf, 0, n);
                    read += n;
                    if (cb != null && total > 0) {
                        int pct = (int) Math.min(100, (read * 100) / total);
                        if (pct != lastPct) { lastPct = pct; cb.onProgress(pct); }
                    }
                }
            }
            ContentValues done = new ContentValues();
            done.put(MediaStore.Audio.Media.IS_PENDING, 0);
            cr.update(uri, done, null, null);
            if (cb != null) cb.onProgress(100);
            return uri;
        } catch (IOException | RuntimeException e) {
            try { cr.delete(uri, null, null); } catch (Exception ignored) { }
            throw e;
        } finally {
            if (conn != null) conn.disconnect();
            if (tmp != null) tmp.delete();
        }
    }

    private static File ytFile(Context c, String vid, Progress cb) throws IOException {
        File f = YtCache.ready(c, vid);
        if (f != null) return f;
        YtCache.Load l = YtCache.open(c, vid);
        l.hold = true;
        try { return l.finish(cb); } finally { l.hold = false; }
    }

    /** Audio YouTube datang sebagai MP4 terpotong-potong. Disusun ulang tanpa diubah suaranya, supaya durasinya terbaca pemindai media. */
    private static File remux(Context c, File in, String vid) throws IOException {
        File out = new File(c.getCacheDir(), "remux-" + vid + ".m4a");
        android.media.MediaExtractor x = new android.media.MediaExtractor(); android.media.MediaMuxer m = null; boolean ok = false;
        try {
            x.setDataSource(in.getPath()); x.selectTrack(0);
            m = new android.media.MediaMuxer(out.getPath(), android.media.MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
            int tr = m.addTrack(x.getTrackFormat(0)); m.start();
            java.nio.ByteBuffer b = java.nio.ByteBuffer.allocate(1 << 18); android.media.MediaCodec.BufferInfo i = new android.media.MediaCodec.BufferInfo();
            while ((i.size = x.readSampleData(b, 0)) >= 0) { i.presentationTimeUs = x.getSampleTime(); i.flags = android.media.MediaCodec.BUFFER_FLAG_KEY_FRAME; m.writeSampleData(tr, b, i); x.advance(); }
            m.stop(); ok = true;
            return out;
        } catch (IllegalStateException | IllegalArgumentException e) { throw new IOException(e); }
        finally { x.release(); if (m != null) m.release(); if (!ok) out.delete(); }
    }

    private static void fetchAudius(String q, Feed out) throws IOException, JSONException {
        String pUrl = q.isEmpty()
                ? "https://api.audius.co/v1/playlists/trending?limit=8"
                : "https://api.audius.co/v1/playlists/search?query=" + enc(q) + "&limit=8";
        JSONArray pls = new JSONObject(get(pUrl)).optJSONArray("data");
        if (pls != null) {
            for (int i = 0; i < pls.length(); i++) {
                JSONObject o = pls.optJSONObject(i);
                if (o == null) continue;
                Playlist p = new Playlist();
                p.source = "audius";
                p.id = o.optString("id", "");
                p.title = o.optString("playlist_name", "Playlist Audius");
                JSONObject u = o.optJSONObject("user");
                p.subtitle = u != null ? u.optString("name", "Audius") : "Audius";
                JSONArray pts = o.optJSONArray("playlist_contents");
                p.trackCount = pts != null ? pts.length() : o.optInt("track_count", 0);
                if (!p.id.isEmpty()) out.playlists.add(p);
            }
        }
        String tUrl = q.isEmpty()
                ? "https://api.audius.co/v1/tracks/trending?limit=15"
                : "https://api.audius.co/v1/tracks/search?query=" + enc(q) + "&limit=15";
        JSONArray trs = new JSONObject(get(tUrl)).optJSONArray("data");
        if (trs != null) parseAudiusTracks(trs, out.tracks);
    }

    private static void parseAudiusTracks(JSONArray arr, List<Track> out) {
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            String id = o.optString("id", "");
            if (id.isEmpty()) continue;
            Track t = new Track();
            t.source = "audius";
            t.id = id;
            t.title = o.optString("title", "Tanpa judul");
            JSONObject u = o.optJSONObject("user");
            t.artist = u != null ? u.optString("name", "Audius") : "Audius";
            t.durationSec = o.optInt("duration", 0);
            t.downloadUrl = "https://api.audius.co/v1/tracks/" + enc(id) + "/stream";
            out.add(t);
        }
    }

    private static void fetchArchive(String q, Feed out) throws IOException, JSONException {
        String rawQ = q.isEmpty()
                ? "mediatype:audio AND format:MP3 AND (collection:netlabels OR collection:opensource_audio)"
                : "mediatype:audio AND format:MP3 AND (" + q + ")";
        String url = "https://archive.org/advancedsearch.php?q=" + enc(rawQ)
                + "&fl[]=identifier&fl[]=title&fl[]=creator&sort[]=downloads+desc&rows=8&page=1&output=json";
        JSONObject root = new JSONObject(get(url));
        JSONObject resp = root.optJSONObject("response");
        JSONArray docs = resp != null ? resp.optJSONArray("docs") : null;
        if (docs != null) {
            for (int i = 0; i < docs.length(); i++) {
                JSONObject o = docs.optJSONObject(i);
                if (o == null) continue;
                String id = o.optString("identifier", "");
                if (id.isEmpty()) continue;
                Playlist p = new Playlist();
                p.source = "archive";
                p.id = id;
                p.title = optStr(o, "title", id);
                p.subtitle = optStr(o, "creator", "Internet Archive");
                out.playlists.add(p);
            }
        }
    }

    private static void fetchJamendo(String q, String key, Feed out) throws IOException, JSONException {
        String pUrl = "https://api.jamendo.com/v3.0/playlists/?client_id=" + enc(key)
                + "&format=json&limit=8&order=creationdate_desc"
                + (q.isEmpty() ? "" : "&namesearch=" + enc(q));
        JSONArray pls = new JSONObject(get(pUrl)).optJSONArray("results");
        if (pls != null) {
            for (int i = 0; i < pls.length(); i++) {
                JSONObject o = pls.optJSONObject(i);
                if (o == null) continue;
                Playlist p = new Playlist();
                p.source = "jamendo";
                p.id = o.optString("id", "");
                p.title = o.optString("name", "Playlist Jamendo");
                p.subtitle = o.optString("user_name", "Jamendo");
                if (!p.id.isEmpty()) out.playlists.add(p);
            }
        }
        String tUrl = "https://api.jamendo.com/v3.0/tracks/?client_id=" + enc(key)
                + "&format=json&limit=15&audioformat=mp32&order=popularity_week"
                + (q.isEmpty() ? "" : "&namesearch=" + enc(q));
        JSONArray trs = new JSONObject(get(tUrl)).optJSONArray("results");
        if (trs != null) parseJamendoTracks(trs, out.tracks);
    }

    private static void parseJamendoTracks(JSONArray arr, List<Track> out) {
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            if (!o.optBoolean("audiodownload_allowed", false)) continue;
            String dl = o.optString("audiodownload", "");
            if (dl.isEmpty()) continue;
            Track t = new Track();
            t.source = "jamendo";
            t.id = o.optString("id", "");
            t.title = o.optString("name", "Tanpa judul");
            t.artist = o.optString("artist_name", "Jamendo");
            t.durationSec = o.optInt("duration", 0);
            t.downloadUrl = dl;
            out.add(t);
        }
    }

    /** Server katalog kadang gagal sesaat, jadi dicoba sekali lagi. */
    private static String get(String url) throws IOException {
        try { return get1(url); } catch (IOException e) {
            try { Thread.sleep(800); } catch (InterruptedException i) { throw e; }
            return get1(url);
        }
    }

    private static String get1(String url) throws IOException {
        HttpURLConnection c = openWithRedirects(url);
        try {
            int code = c.getResponseCode();
            if (code < 200 || code >= 300) throw new IOException("HTTP " + code);
            try (BufferedReader r = new BufferedReader(new InputStreamReader(c.getInputStream(), StandardCharsets.UTF_8))) {
                StringBuilder sb = new StringBuilder();
                String line;
                while ((line = r.readLine()) != null) sb.append(line);
                return sb.toString();
            }
        } finally {
            c.disconnect();
        }
    }

    private static HttpURLConnection openWithRedirects(String url) throws IOException {
        String cur = url;
        for (int hop = 0; hop < 6; hop++) {
            HttpURLConnection c = (HttpURLConnection) new URL(cur).openConnection();
            c.setInstanceFollowRedirects(false);
            c.setConnectTimeout(15000);
            c.setReadTimeout(30000);
            c.setRequestProperty("User-Agent", "Miletape/1.3");
            int code = c.getResponseCode();
            if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                String loc = c.getHeaderField("Location");
                c.disconnect();
                if (loc == null || loc.isEmpty()) throw new IOException("Redirect kosong");
                cur = new URL(new URL(cur), loc).toString();
                continue;
            }
            return c;
        }
        throw new IOException("Terlalu banyak redirect");
    }

    private static String optStr(JSONObject o, String k, String def) {
        Object v = o.opt(k);
        if (v instanceof JSONArray && ((JSONArray) v).length() > 0) return ((JSONArray) v).optString(0, def);
        String s = o.optString(k, "");
        return s.isEmpty() || "null".equals(s) ? def : s;
    }

    private static int parseDuration(String s) {
        if (s == null || s.isEmpty()) return 0;
        try {
            if (s.contains(":")) {
                String[] p = s.split(":");
                int sec = 0;
                for (String part : p) sec = sec * 60 + Integer.parseInt(part.trim());
                return sec;
            }
            return (int) Double.parseDouble(s);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static String enc(String s) {
        try { return URLEncoder.encode(s, "UTF-8"); } catch (UnsupportedEncodingException e) { return s; }
    }

    private static String encodePath(String path) {
        String[] parts = path.split("/");
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < parts.length; i++) {
            if (i > 0) sb.append('/');
            sb.append(enc(parts[i]).replace("+", "%20"));
        }
        return sb.toString();
    }

    private static String sanitize(String s) {
        if (s == null) return "Lagu";
        String clean = s.replaceAll("[\\\\/:*?\"<>|]", " ").replaceAll("\\s+", " ").trim();
        if (clean.length() > 64) clean = clean.substring(0, 64).trim();
        return clean.isEmpty() ? "Lagu" : clean;
    }
}
