package id.jejak.lari;

import android.content.Context;
import android.content.SharedPreferences;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import org.json.*;

/**
 * Klien YouTube Music tanpa akun. Cara kerjanya diadaptasi dari ytm-rs / Aeri (https://github.com/grapedjuice/ytm-rs, GPL-3.0):
 * katalog lewat klien web YouTube Music, audio lewat klien visionOS yang tautannya langsung bisa diputar.
 * Kalau YouTube mengubah sesuatu, cocokkan lagi dengan src/ytmapi.rs, src/ytm.rs, dan src/innertube.rs di sana.
 */
final class YtMusic {
    static final String UA = "Mozilla/5.0 (Macintosh; Intel Mac OS X 15_7_3) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/26.0 Safari/605.1.15";
    private static final String KIDS_UA = "com.google.ios.youtubeproducer/0.147.945 (iPhone16,2; U; CPU iOS 18_3_2 like Mac OS X;)";
    private static final String FALLBACK = "1.20261213.16.00";
    static final String[] FILTERS = {"", "EgWKAQIIAWoQEAMQBBAJEAoQBRAREBAQFQ%3D%3D", "EgWKAQIYAWoQEAMQBBAJEAoQBRAREBAQFQ%3D%3D",
            "EgWKAQIgAWoQEAMQBBAJEAoQBRAREBAQFQ%3D%3D", "EgeKAQQoADgBahIQAxAEEAkQDhAKEAUQERAQEBU%3D", "EgeKAQQoAEABahIQAxAEEAkQDhAKEAUQERAQEBU%3D"};

    static final int SONG = 0, ALBUM = 1, PLAYLIST = 2, ARTIST = 3, PAGE = 4;

    static final class Item {
        int kind;
        String id, params, title, sub = "", thumb;
        MusicService.Song song;                // hanya untuk SONG
    }

    static final class Shelf {
        String title;
        final List<Item> items = new ArrayList<>();
        boolean rows() { return !items.isEmpty() && items.get(0).kind == SONG; }
    }

    static final class Page {
        String title, sub = "", thumb, token;
        boolean search;                        // lanjutan halaman lewat endpoint pencarian
        final List<Shelf> shelves = new ArrayList<>();
        final List<Item> chips = new ArrayList<>();
        List<MusicService.Song> songs() {
            List<MusicService.Song> l = new ArrayList<>();
            for (Shelf s : shelves) for (Item i : s.items) if (i.kind == SONG) l.add(i.song);
            return l;
        }
        boolean empty() { for (Shelf s : shelves) if (!s.items.isEmpty()) return false; return true; }
    }

    static final class Stream { String url, ua, hls; long size; int ms; float loud; }

    /** YouTube menolak lagu ini. Mencoba lagi tidak akan membantu. */
    static final class Refused extends IOException { Refused(String s) { super(s); } }
    static final class Http extends IOException { final int code; Http(int c) { super("HTTP " + c); code = c; } }

    // ---------- Permintaan ----------

    private static String ver, visitor;
    private static long readAt;

    private static synchronized void visit(Context c) throws IOException {
        long now = System.currentTimeMillis();
        SharedPreferences p = c.getSharedPreferences("yt", 0);
        if (visitor == null) { ver = p.getString("ver", null); visitor = p.getString("visitor", null); readAt = p.getLong("at", 0); }
        if (visitor != null && !visitor.isEmpty() && now - readAt < 24 * 3600000L && now >= readAt) return;
        try {
            String html = http("https://music.youtube.com/", null, UA, null);
            String v = between(html, "\"INNERTUBE_CLIENT_VERSION\":\"", "\""), d = between(html, "\"VISITOR_DATA\":\"", "\"");
            ver = v == null ? FALLBACK : v;
            if (d != null) visitor = d;
        } catch (Http e) { android.util.Log.w("jejak", "yt visitor " + e); }
        if (ver == null) ver = FALLBACK;
        if (visitor == null) visitor = "";
        readAt = now;
        p.edit().putString("ver", ver).putString("visitor", visitor).putLong("at", now).apply();
    }

    /** Identitas tamu baru, dipakai setelah YouTube menolak yang lama. */
    static synchronized void renew() { readAt = 0; if (visitor == null) visitor = ""; }

    private static String between(String s, String a, String b) {
        int i = s.indexOf(a); if (i < 0) return null;
        i += a.length(); int j = s.indexOf(b, i);
        return j <= i ? null : s.substring(i, j);
    }

    private static JSONObject call(Context c, String ep, JSONObject body) throws IOException, JSONException {
        visit(c);
        JSONObject cl = new JSONObject().put("clientName", "WEB_REMIX").put("clientVersion", ver).put("hl", "id").put("gl", "ID").put("visitorData", visitor);
        body.put("context", new JSONObject().put("client", cl));
        String[] h = {"Origin", "https://music.youtube.com", "X-Goog-Visitor-Id", visitor, "X-YouTube-Client-Name", "67", "X-YouTube-Client-Version", ver};
        String url = "https://music.youtube.com/youtubei/v1/" + ep + "?prettyPrint=false";
        try { return new JSONObject(http(url, body.toString(), UA, h)); }
        catch (Http e) {
            if (e.code != 403 && e.code != 429 && e.code < 500) throw e;
            pause(900);
            return new JSONObject(http(url, body.toString(), UA, h));
        }
    }

    static void pause(long ms) throws IOException { try { Thread.sleep(ms); } catch (InterruptedException e) { throw new InterruptedIOException(); } }

    private static String http(String url, String body, String ua, String[] head) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        try {
            c.setConnectTimeout(10000); c.setReadTimeout(15000);
            c.setRequestProperty("User-Agent", ua);
            c.setRequestProperty("Cookie", "SOCS=CAISAiAD");
            if (head != null) for (int i = 0; i < head.length; i += 2) if (!head[i + 1].isEmpty()) c.setRequestProperty(head[i], head[i + 1]);
            if (body != null) {
                c.setDoOutput(true); c.setRequestProperty("Content-Type", "application/json");
                try (OutputStream o = c.getOutputStream()) { o.write(body.getBytes(StandardCharsets.UTF_8)); }
            }
            int code = c.getResponseCode();
            if (code < 200 || code >= 300) throw new Http(code);
            ByteArrayOutputStream b = new ByteArrayOutputStream(65536);
            try (InputStream in = c.getInputStream()) { byte[] q = new byte[16384]; int n; while ((n = in.read(q)) > 0) b.write(q, 0, n); }
            return b.toString("UTF-8");
        } finally { c.disconnect(); }
    }

    // ---------- Audio ----------

    static Stream stream(Context c, String vid, boolean low) throws IOException, JSONException {
        visit(c);
        // YouTube menolak acak dengan "not a bot": 6 dari 36 permintaan waktu diukur 24 Des 2026. Permintaan yang sama biasanya lolos sesaat kemudian.
        for (int i = 0; ; i++) {
            try { return vision(vid, low); }
            catch (Refused e) {
                if (!e.getMessage().startsWith("LOGIN_REQUIRED") || i == 4) return kids(vid, low, e);
                if (i == 1) { renew(); visit(c); } // identitas tamu ini mungkin ditandai
                pause(300L << i);
            } catch (Http e) { return kids(vid, low, e); }
        }
    }

    private static Stream vision(String vid, boolean low) throws IOException, JSONException { return player(vid, low, "VISIONOS", "101", "1.02", UA, "RealityDevice17,1", "visionOS", "26.5.23O471"); }

    /** Lagu anak ditolak klien visionOS, tapi diputar oleh klien ini. */
    private static Stream kids(String vid, boolean low, IOException why) throws IOException, JSONException {
        try { return player(vid, low, "IOS_PRODUCER", "92", "0.147.945", KIDS_UA, "iPhone16,2", "iPhone", "18.3.2.22D82"); } catch (IOException e) { throw why; }
    }

    private static Stream player(String vid, boolean low, String name, String id, String v, String ua, String model, String os, String osv) throws IOException, JSONException {
        JSONObject cl = new JSONObject().put("clientName", name).put("clientVersion", v).put("deviceMake", "Apple").put("deviceModel", model)
                .put("osName", os).put("osVersion", osv).put("hl", "en").put("gl", "US").put("visitorData", visitor);
        JSONObject body = new JSONObject().put("context", new JSONObject().put("client", cl)).put("videoId", vid).put("contentCheckOk", true).put("racyCheckOk", true);
        JSONObject r = new JSONObject(http("https://www.youtube.com/youtubei/v1/player?prettyPrint=false", body.toString(), ua,
                new String[]{"Origin", "https://www.youtube.com", "X-Goog-Visitor-Id", visitor, "X-YouTube-Client-Name", id, "X-YouTube-Client-Version", v}));
        JSONObject ps = r.optJSONObject("playabilityStatus");
        if (ps == null || !"OK".equals(ps.optString("status"))) throw new Refused(ps == null ? "tanpa status" : ps.optString("status") + " " + ps.optString("reason"));
        JSONObject sd = r.optJSONObject("streamingData");
        JSONArray fs = sd == null ? null : sd.optJSONArray("adaptiveFormats");
        if (fs != null) for (int tag : low ? new int[]{139, 140} : new int[]{140, 139}) {
            JSONObject f = null;
            for (int i = 0; i < fs.length(); i++) {
                JSONObject x = fs.getJSONObject(i);
                if (x.optInt("itag") != tag || x.optString("url").isEmpty() || x.optLong("contentLength") <= 0) continue;
                JSONObject t = x.optJSONObject("audioTrack");   // video dengan sulih suara: ambil bahasa aslinya
                if (f == null || t != null && t.optBoolean("audioIsDefault")) f = x;
            }
            if (f == null) continue;
            Stream s = new Stream();
            s.url = f.getString("url"); s.size = f.getLong("contentLength"); s.ms = f.optInt("approxDurationMs"); s.ua = ua;
            s.loud = (float) f.optDouble("loudnessDb", 0); s.hls = sd.optString("hlsManifestUrl", "");
            return s;
        }
        throw new Refused("tidak ada audio");
    }

    /** Daftar putar HLS khusus audio, untuk jaringan yang memotong berkas biasa di 1 MiB. */
    static String hlsAudio(Stream s) throws IOException {
        if (s.hls == null || s.hls.isEmpty()) throw new Refused("tidak ada HLS");
        for (String l : http(s.hls, null, s.ua, null).split("\n"))
            if (l.startsWith("#EXT-X-MEDIA:") && l.contains("GROUP-ID=\"234\"")) { String u = between(l, "URI=\"", "\""); if (u != null) return u; }
        throw new Refused("tidak ada audio HLS");
    }

    // ---------- Katalog ----------

    static Page browse(Context c, String id, String params) throws IOException, JSONException {
        JSONObject b = new JSONObject().put("browseId", id);
        if (params != null && !params.isEmpty()) b.put("params", params);
        Page p = page(call(c, "browse", b));
        if (id.startsWith("VL") && p.songs().isEmpty()) {   // campuran otomatis tidak punya halaman, hanya antrean
            Shelf s = new Shelf();
            for (MusicService.Song x : queue(c, new JSONObject().put("playlistId", id.substring(2)))) s.items.add(item(x));
            p.shelves.clear(); p.shelves.add(s); p.token = null;
        }
        return p;
    }

    static Page search(Context c, String q, int filter) throws IOException, JSONException {
        JSONObject b = new JSONObject().put("query", q);
        if (filter > 0) b.put("params", FILTERS[filter]);
        Page p = page(call(c, "search", b)); p.search = true;
        if (filter == 0) p.token = null;
        return p;
    }

    static Page more(Context c, Page from) throws IOException, JSONException {
        Page p = page(call(c, from.search ? "search" : "browse", new JSONObject().put("continuation", from.token)));
        p.search = from.search;
        return p;
    }

    /** Semua lagu di playlist, termasuk halaman yang belum tergulir. */
    static List<MusicService.Song> whole(Context c, Page p) throws IOException, JSONException {
        Map<String, MusicService.Song> l = new LinkedHashMap<>(); for (MusicService.Song s : p.songs()) l.putIfAbsent(s.vid, s);
        Page q = new Page(); q.token = p.token;
        for (int i = 0; i < 60 && q.token != null; i++) {
            q = more(c, q); int n = l.size();
            for (MusicService.Song s : q.songs()) l.putIfAbsent(s.vid, s);
            if (l.size() == n) break;
        }
        return new ArrayList<>(l.values());
    }

    static List<String> suggest(Context c, String q) throws IOException, JSONException {
        List<String> l = new ArrayList<>(); List<JSONObject> f = new ArrayList<>();
        all(call(c, "music/get_search_suggestions", new JSONObject().put("input", q)), "searchSuggestionRenderer", f);
        for (JSONObject o : f) { String s = text(o.optJSONObject("suggestion")); if (!s.isEmpty() && !l.contains(s)) l.add(s); }
        return l;
    }

    /** Lagu serupa, dimulai dari lagu ini. */
    static List<MusicService.Song> radio(Context c, String vid) throws IOException, JSONException {
        return queue(c, new JSONObject().put("videoId", vid).put("playlistId", "RDAMVM" + vid).put("params", "wAEB8gECeAE%3D"));
    }

    private static List<MusicService.Song> queue(Context c, JSONObject b) throws IOException, JSONException {
        b.put("enablePersistentPlaylistPanel", true).put("isAudioOnly", true).put("tunerSettingValue", "AUTOMIX_SETTING_NORMAL");
        List<JSONObject> f = new ArrayList<>(); List<MusicService.Song> l = new ArrayList<>(); Set<String> seen = new HashSet<>();
        JSONObject panel = first(call(c, "next", b), "playlistPanelRenderer");
        JSONArray a = panel == null ? null : panel.optJSONArray("contents");
        for (int i = 0; a != null && i < a.length(); i++) {
            // Pembungkus berisi versi lagu dan versi video. Yang dipakai versi utama saja.
            JSONObject o = a.getJSONObject(i), w = o.optJSONObject("playlistPanelVideoWrapperRenderer");
            if (w != null) o = w.optJSONObject("primaryRenderer");
            JSONObject v = o == null ? null : o.optJSONObject("playlistPanelVideoRenderer");
            if (v != null) f.add(v);
        }
        for (JSONObject o : f) {
            String vid = o.optString("videoId");
            if (vid.isEmpty() || !seen.add(vid)) continue;
            MusicService.Song s = song(vid, text(o.optJSONObject("title")));
            credits(s, runs(o.optJSONObject("longBylineText")));
            s.dur = Fmt.millis(text(o.optJSONObject("lengthText"))); s.thumb = thumb(o);
            l.add(s);
        }
        return l;
    }

    /** Lirik polos milik YouTube Music, cadangan kalau LRCLIB tidak punya. */
    static String lyrics(Context c, String vid) throws IOException, JSONException {
        List<JSONObject> f = new ArrayList<>();
        all(call(c, "next", new JSONObject().put("videoId", vid)), "browseEndpoint", f);
        for (JSONObject o : f) if (o.optString("browseId").startsWith("MPLY")) {
            JSONObject d = first(call(c, "browse", new JSONObject().put("browseId", o.getString("browseId"))), "musicDescriptionShelfRenderer");
            return d == null ? "" : text(d.optJSONObject("description"));
        }
        return "";
    }

    /** Bagian video yang bukan musik menurut SponsorBlock. Hanya 4 digit awal sidik ID yang dikirim, jadi servernya tidak tahu lagunya. */
    static List<long[]> skips(String vid, long dur) throws Exception {
        byte[] h = MessageDigest.getInstance("SHA-256").digest(vid.getBytes(StandardCharsets.UTF_8));
        List<long[]> l = new ArrayList<>(); String r;
        try {
            r = http("https://sponsor.ajay.app/api/skipSegments/" + String.format(Locale.US, "%02x%02x", h[0], h[1]) + "?actionType=skip&categories="
                    + URLEncoder.encode("[\"music_offtopic\",\"sponsor\",\"selfpromo\",\"interaction\"]", "UTF-8"), null, "Miletape", null);
        } catch (Http e) { if (e.code == 404) return l; throw e; }
        JSONArray a = new JSONArray(r);
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.getJSONObject(i);
            if (!vid.equals(o.optString("videoID"))) continue;
            JSONArray s = o.getJSONArray("segments");
            for (int k = 0; k < s.length(); k++) {
                JSONObject x = s.getJSONObject(k); double d = x.optDouble("videoDuration", 0); JSONArray g = x.getJSONArray("segment");
                if (d > 0 && Math.abs(d * 1000 - dur) > 3000 || g.getDouble(1) - g.getDouble(0) < 0.5) continue;
                l.add(new long[]{(long) (g.getDouble(0) * 1000), (long) (g.getDouble(1) * 1000)});
            }
        }
        return l;
    }

    // ---------- Pengurai ----------

    private static Page page(JSONObject v) {
        Page p = new Page();
        JSONObject cont = v.optJSONObject("continuationContents");
        JSONArray act = v.optJSONArray("onResponseReceivedActions");
        if (cont != null) {
            JSONObject s = cont.optJSONObject("sectionListContinuation");
            if (s != null) { sections(s.optJSONArray("contents"), p); if (p.token == null) p.token = token(s); }
            else for (String k : new String[]{"musicPlaylistShelfContinuation", "musicShelfContinuation", "gridContinuation"})
                if ((s = cont.optJSONObject(k)) != null) shelf(s, p);
            return p;
        }
        if (act != null) {
            JSONObject a = first(act, "appendContinuationItemsAction");
            if (a != null) { Shelf s = new Shelf(); items(a.optJSONArray("continuationItems"), s, p); p.shelves.add(s); }
            return p;
        }
        Object body = v.opt("contents");
        JSONObject head = null;
        for (String k : new String[]{"musicResponsiveHeaderRenderer", "musicImmersiveHeaderRenderer", "musicVisualHeaderRenderer", "musicDetailHeaderRenderer", "musicHeaderRenderer"})
            if (head == null) head = first(v.opt("header") != null ? v.opt("header") : body, k);
        JSONObject two = body instanceof JSONObject ? ((JSONObject) body).optJSONObject("twoColumnBrowseResultsRenderer") : null;
        JSONObject list = first(two != null ? two.opt("secondaryContents") : body, "sectionListRenderer");
        if (head != null) {
            p.title = text(head.optJSONObject("title")); p.thumb = thumb(head);
            List<String> sub = new ArrayList<>();
            for (String k : new String[]{"straplineTextOne", "subtitle", "secondSubtitle"}) { String t = text(head.optJSONObject(k)); if (!t.isEmpty()) sub.add(t.replace(" • ", ", ")); }
            p.sub = String.join(", ", sub);
        }
        if (list == null) return p;
        JSONObject cloud = first(list.opt("header"), "chipCloudRenderer");
        JSONArray chips = cloud == null ? null : cloud.optJSONArray("chips");
        for (int i = 0; chips != null && i < chips.length(); i++) {
            JSONObject c = first(chips.opt(i), "chipCloudChipRenderer"), e = c == null ? null : c.optJSONObject("navigationEndpoint");
            e = e == null ? null : e.optJSONObject("browseEndpoint");
            if (e == null) continue;
            Item x = new Item(); x.kind = PAGE; x.id = e.optString("browseId"); x.params = e.optString("params"); x.title = text(c.optJSONObject("text")); p.chips.add(x);
        }
        sections(list.optJSONArray("contents"), p);
        // Di halaman dua kolom, lanjutan paling luar berisi saran, bukan sisa isi daftarnya.
        if (p.token == null && two == null) p.token = token(list);
        if (two != null && head != null) {   // baris album tidak mengulang artis dan sampulnya
            MusicService.Song by = new MusicService.Song(); credits(by, runs(head.optJSONObject("straplineTextOne")));
            for (MusicService.Song s : p.songs()) {
                if (s.artist.isEmpty()) { s.artist = by.artist; s.artistId = by.artistId; }
                if (s.thumb == null) s.thumb = p.thumb;
            }
            for (Shelf s : p.shelves) for (Item i : s.items) if (i.kind == SONG) { i.sub = i.song.artist; i.thumb = i.song.thumb; }
        }
        return p;
    }

    private static void sections(JSONArray a, Page p) {
        Shelf loose = null;
        for (int i = 0; a != null && i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i); if (o == null) continue;
            JSONObject w = o.optJSONObject("itemSectionRenderer");
            if (w != null) {                   // pencarian "Semua" membungkus tiap baris sendiri-sendiri
                if (loose == null) p.shelves.add(loose = new Shelf());
                items(w.optJSONArray("contents"), loose, p);
                continue;
            }
            for (String k : new String[]{"musicCarouselShelfRenderer", "musicShelfRenderer", "musicPlaylistShelfRenderer", "gridRenderer", "musicCardShelfRenderer"}) {
                JSONObject s = o.optJSONObject(k);
                if (s == null) continue;
                if (k.equals("musicCardShelfRenderer")) {
                    Shelf t = new Shelf(); t.title = "Hasil teratas"; Item x = twoRow(s); if (x != null) t.items.add(x);
                    items(s.optJSONArray("contents"), t, p); p.shelves.add(t);
                    // Lagu di bawah kartu artis tidak menyebut artisnya lagi.
                    if (x != null && x.kind == ARTIST) for (Item y : t.items) if (y.kind == SONG && y.song.artist.isEmpty()) { y.song.artist = y.sub = x.title; y.song.artistId = x.id; }
                } else shelf(s, p);
            }
        }
        p.shelves.removeIf(s -> s.items.isEmpty());
    }

    private static void shelf(JSONObject o, Page p) {
        Shelf s = new Shelf();
        JSONObject h = first(o.opt("header"), "musicCarouselShelfBasicHeaderRenderer");
        if (h == null) h = first(o.opt("header"), "gridHeaderRenderer");
        s.title = text((h == null ? o : h).optJSONObject("title"));
        items(o.optJSONArray("contents") != null ? o.optJSONArray("contents") : o.optJSONArray("items"), s, p);
        if (p.token == null) p.token = token(o);
        if (!s.items.isEmpty()) p.shelves.add(s);
    }

    private static void items(JSONArray a, Shelf s, Page p) {
        for (int i = 0; a != null && i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i), r; if (o == null) continue;
            Item x = null;
            if ((r = o.optJSONObject("musicResponsiveListItemRenderer")) != null) x = row(r);
            else if ((r = o.optJSONObject("musicTwoRowItemRenderer")) != null) x = twoRow(r);
            else if ((r = o.optJSONObject("musicNavigationButtonRenderer")) != null) {
                JSONObject e = first(r.opt("clickCommand"), "browseEndpoint");
                if (e != null && !e.optString("browseId").contains("podcast")) { x = new Item(); x.kind = PAGE; x.id = e.optString("browseId"); x.params = e.optString("params"); x.title = text(r.optJSONObject("buttonText")); }
            } else if ((r = o.optJSONObject("continuationItemRenderer")) != null) { JSONObject t = first(r, "continuationCommand"); if (t != null) p.token = t.optString("token", null); }
            if (x != null && !x.title.isEmpty()) s.items.add(x);
        }
    }

    private static Item row(JSONObject r) {
        if (r.optString("musicItemRendererDisplayPolicy").endsWith("GREY_OUT")) return null;
        JSONArray cols = r.optJSONArray("flexColumns");
        if (cols == null || cols.length() == 0) return null;
        List<JSONObject> tr = new ArrayList<>(), rest = new ArrayList<>();
        for (int i = 0; i < cols.length(); i++) { JSONObject f = first(cols.opt(i), "musicResponsiveListItemFlexColumnRenderer"); if (f != null) (i == 0 ? tr : rest).addAll(runs(f.optJSONObject("text"))); }
        String title = join(tr), vid = "";
        JSONObject d = r.optJSONObject("playlistItemData"), nav = r.optJSONObject("navigationEndpoint"), b = nav == null ? null : nav.optJSONObject("browseEndpoint");
        if (d != null) vid = d.optString("videoId");
        if (vid.isEmpty() && b == null) { JSONObject w = first(tr.isEmpty() ? null : tr.get(0), "watchEndpoint"); if (w == null) w = first(r.opt("overlay"), "watchEndpoint"); if (w != null) vid = w.optString("videoId"); }
        if (!vid.isEmpty() && b == null) {
            MusicService.Song s = song(vid, title); credits(s, rest); s.thumb = thumb(r.optJSONObject("thumbnail"));
            JSONObject fx = first(r.opt("fixedColumns"), "musicResponsiveListItemFixedColumnRenderer");
            if (fx != null) s.dur = Fmt.millis(text(fx.optJSONObject("text")));
            return item(s);
        }
        JSONObject c1 = cols.length() > 1 ? first(cols.opt(1), "musicResponsiveListItemFlexColumnRenderer") : null;
        return b == null ? null : link(b, title, c1 == null ? "" : text(c1.optJSONObject("text")), thumb(r.optJSONObject("thumbnail")));
    }

    private static Item twoRow(JSONObject r) {
        String title = text(r.optJSONObject("title")), th = thumb(r.has("thumbnailRenderer") ? r.optJSONObject("thumbnailRenderer") : r.optJSONObject("thumbnail"));
        JSONObject nav = r.optJSONObject("navigationEndpoint");
        if (nav == null) { List<JSONObject> t = runs(r.optJSONObject("title")); nav = t.isEmpty() ? null : t.get(0).optJSONObject("navigationEndpoint"); }
        if (nav == null) return null;
        JSONObject w = nav.optJSONObject("watchEndpoint"), l = nav.optJSONObject("watchPlaylistEndpoint"), b = nav.optJSONObject("browseEndpoint");
        if (w != null) { MusicService.Song s = song(w.optString("videoId"), title); credits(s, runs(r.optJSONObject("subtitle"))); s.thumb = th; return s.vid.isEmpty() ? null : item(s); }
        if (l != null) { Item i = new Item(); i.kind = PLAYLIST; i.id = "VL" + l.optString("playlistId"); i.title = title; i.sub = tidy(text(r.optJSONObject("subtitle"))); i.thumb = th; return i; }
        return b == null ? null : link(b, title, text(r.optJSONObject("subtitle")), th);
    }

    private static Item link(JSONObject b, String title, String sub, String th) {
        Item i = new Item(); i.id = b.optString("browseId"); i.params = b.optString("params"); i.title = title; i.sub = tidy(sub); i.thumb = th;
        if (i.id.startsWith("MPRE")) i.kind = ALBUM; else if (i.id.startsWith("VL")) i.kind = PLAYLIST; else if (i.id.startsWith("UC")) i.kind = ARTIST; else return null;
        return i;
    }

    private static String tidy(String s) { return s.replace(" • ", ", "); }

    static Item item(MusicService.Song s) { Item i = new Item(); i.kind = SONG; i.id = s.vid; i.title = s.title; i.sub = s.artist; i.thumb = s.thumb; i.song = s; return i; }

    static MusicService.Song song(String vid, String title) {
        MusicService.Song s = new MusicService.Song(); s.vid = vid; s.title = title; s.artist = "";
        long h = 0xcbf29ce484222325L; for (int i = 0; i < vid.length(); i++) h = (h ^ vid.charAt(i)) * 0x100000001b3L;
        s.id = -(h >>> 2) - 2;                 // negatif, tidak pernah bentrok dengan id lagu di HP
        return s;
    }

    /** Artis, album, dan durasi dari baris keterangan "Artis • Album • 3.17". */
    private static void credits(MusicService.Song s, List<JSONObject> runs) {
        List<String> by = new ArrayList<>(); String plain = null;
        for (JSONObject r : runs) {
            String t = r.optString("text").trim(); JSONObject b = first(r.opt("navigationEndpoint"), "browseEndpoint");
            String id = b == null ? "" : b.optString("browseId");
            if (id.startsWith("UC")) { by.add(t); if (s.artistId == null) s.artistId = id; }
            else if (id.startsWith("MPRE")) s.albumId = id;
            else if (Fmt.millis(t) > 0) s.dur = Fmt.millis(t);
            else if (plain == null && t.length() > 1 && !t.equals("Lagu") && !t.equals("Video") && !t.matches("[•&,]")) plain = t;
        }
        s.artist = !by.isEmpty() ? String.join(", ", by) : plain == null || plain.endsWith("pemutaran") || plain.endsWith("x ditonton") ? "" : plain;
    }

    private static String thumb(JSONObject o) {
        JSONObject t = o; JSONArray a = o == null ? null : o.optJSONArray("thumbnails");
        if (a == null && (t = first(o, "thumbnail")) != null) { a = t.optJSONArray("thumbnails"); if (a == null) return thumb(t); }
        JSONObject u = a == null || a.length() == 0 ? null : a.optJSONObject(a.length() - 1);
        return u == null ? null : u.optString("url", null);
    }

    private static String token(JSONObject o) {
        JSONArray a = o.optJSONArray("continuations");
        JSONObject n = a == null || a.length() == 0 ? null : first(a.opt(0), "nextContinuationData");
        return n == null ? null : n.optString("continuation", null);
    }

    private static List<JSONObject> runs(JSONObject t) {
        List<JSONObject> l = new ArrayList<>(); JSONArray a = t == null ? null : t.optJSONArray("runs");
        for (int i = 0; a != null && i < a.length(); i++) if (a.optJSONObject(i) != null) l.add(a.optJSONObject(i));
        return l;
    }
    private static String join(List<JSONObject> l) { StringBuilder b = new StringBuilder(); for (JSONObject o : l) b.append(o.optString("text")); return b.toString(); }
    private static String text(JSONObject t) { return t == null ? "" : t.has("simpleText") ? t.optString("simpleText") : join(runs(t)); }

    /** Objek pertama dengan nama ini, dicari ke dalam. */
    private static JSONObject first(Object v, String key) {
        if (v instanceof JSONObject) {
            JSONObject o = (JSONObject) v, hit = o.optJSONObject(key);
            if (hit != null) return hit;
            for (Iterator<String> i = o.keys(); i.hasNext(); ) { hit = first(o.opt(i.next()), key); if (hit != null) return hit; }
        } else if (v instanceof JSONArray) for (int i = 0; i < ((JSONArray) v).length(); i++) { JSONObject hit = first(((JSONArray) v).opt(i), key); if (hit != null) return hit; }
        return null;
    }

    private static void all(Object v, String key, List<JSONObject> out) {
        if (v instanceof JSONObject) {
            JSONObject o = (JSONObject) v, hit = o.optJSONObject(key);
            if (hit != null) out.add(hit);
            for (Iterator<String> i = o.keys(); i.hasNext(); ) all(o.opt(i.next()), key, out);
        } else if (v instanceof JSONArray) for (int i = 0; i < ((JSONArray) v).length(); i++) all(((JSONArray) v).opt(i), key, out);
    }
}
