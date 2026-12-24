package id.jejak.lari;

import android.content.Context;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import java.util.regex.*;
import org.json.*;

/** Pengambil dan pengurai lirik dari LRCLIB (lrclib.net) dengan cache lokal offline. */
final class Lyrics {
    static final class Line {
        final long timeMs; // -1 jika lirik polos tanpa stempel waktu
        final String text;
        Line(long timeMs, String text) { this.timeMs = timeMs; this.text = text; }
    }

    static final class Result {
        final List<Line> lines = new ArrayList<>();
        final boolean synced;
        Result(boolean synced) { this.synced = synced; }
    }

    private static final Pattern LRC_LINE = Pattern.compile("^\\[(\\d{1,3}):(\\d{2})(?:\\.(\\d{1,3}))?](.*)$");
    private static final String UA = "Miletape/1.3 (https://github.com/tranxuanthang/lrclib)";

    static Result fetch(Context c, String title, String artist, int durationSec, boolean forceRefresh) throws IOException, JSONException {
        File cache = cacheFile(c, title, artist);
        if (!forceRefresh && cache.exists()) {
            try {
                JSONObject cached = new JSONObject(readFile(cache));
                Result r = parseObj(cached);
                if (r != null) return r;
            } catch (Exception ignored) { }
        }

        JSONObject obj = null;
        String t = title == null ? "" : title.trim();
        String a = artist == null || artist.equals("Artis tidak diketahui") ? "" : artist.trim();

        if (!t.isEmpty() && !a.isEmpty()) {
            StringBuilder u = new StringBuilder("https://lrclib.net/api/get?track_name=").append(enc(t))
                    .append("&artist_name=").append(enc(a));
            if (durationSec > 0) u.append("&duration=").append(durationSec);
            try {
                obj = new JSONObject(get(u.toString()));
            } catch (IOException ignored) { }
        }

        // Lirik polos masih boleh diganti versi berwaktu dari rekaman yang sama panjang.
        if (obj == null || nonEmpty(obj.optString("syncedLyrics", "")).isEmpty()) {
            String q = (t + " " + a).trim();
            if (!q.isEmpty()) {
                JSONArray arr = new JSONArray(); try { arr = new JSONArray(get("https://lrclib.net/api/search?q=" + enc(q))); } catch (IOException e) { if (obj == null) throw e; }
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject cand = arr.optJSONObject(i);
                    if (cand != null && !nonEmpty(cand.optString("syncedLyrics", "")).isEmpty() && durationSec > 0 && Math.abs(cand.optDouble("duration", 0) - durationSec) <= 3) { obj = cand; break; }
                }
                if (obj == null || !hasLyrics(obj))
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject cand = arr.optJSONObject(i);
                    if (cand != null && hasLyrics(cand)) { obj = cand; break; }
                }
            }
        }

        if (obj == null || !hasLyrics(obj)) return null;
        writeFile(cache, obj.toString());
        return parseObj(obj);
    }

    static Result fetch(Context c, MusicService.Song s, boolean force) throws IOException, JSONException {
        Result r = raw(c, s, force);
        if (r != null && Ui.pref(c).getBoolean("ytLatin", true)) latin(c, r, new File(cacheFile(c, s.title, s.artist).getPath() + ".latin"));
        return r;
    }

    private static final String SEP = "19810823";
    /** Lirik Korea, Jepang, dan Mandarin ke huruf Latin. Korea dihitung di HP. Kanji dan Hanzi butuh kamus, jadi lewat Google Terjemahan seperti ytm-rs, lalu disimpan. */
    private static void latin(Context c, Result r, File f) {
        StringBuilder all = new StringBuilder(); for (Line l : r.lines) all.append(l.text).append('\n');
        String lang = Latin.lang(all.toString()); if (lang == null) return;
        JSONObject have = new JSONObject(); try { if (f.exists()) have = new JSONObject(readFile(f)); } catch (IOException | JSONException ignored) { }
        List<String> ask = new ArrayList<>();
        if (!lang.equals("ko")) for (Line l : r.lines) if (Latin.lang(l.text) != null && !have.has(l.text) && !ask.contains(l.text)) ask.add(l.text);
        try {
            for (int i = 0; i < ask.size(); i += 40) {
                List<String> q = ask.subList(i, Math.min(ask.size(), i + 40)); String[] a = Latin.split(google(lang.equals("zh") ? "zh-CN" : lang, String.join("\n" + SEP + "\n", q)), SEP, q.size());
                if (a != null) for (int k = 0; k < a.length; k++) if (!a[k].trim().isEmpty()) have.put(q.get(k), Latin.tidy(a[k]));
            }
            if (!ask.isEmpty()) writeFile(f, have.toString());
        } catch (IOException | JSONException e) { android.util.Log.w("jejak", "latin " + e); }
        for (int i = 0; i < r.lines.size(); i++) {
            Line l = r.lines.get(i); String g = Latin.lang(l.text); if (g == null) continue;
            String t = have.optString(l.text, "");
            if (t.isEmpty()) { t = Latin.korean(l.text); if (!lang.equals("ko")) t = icu(t, lang); t = Latin.tidy(t); }
            r.lines.set(i, new Line(l.timeMs, t));
        }
    }
    /** Cadangan tanpa internet. Kanji Jepang dibiarkan, karena kamus Android membacanya sebagai Mandarin. */
    private static String icu(String s, String lang) {
        try { return android.icu.text.Transliterator.getInstance(lang.equals("zh") ? "Han-Latin" : "Katakana-Latin; Hiragana-Latin").transliterate(s); } catch (RuntimeException e) { return s; }
    }
    private static String google(String lang, String q) throws IOException, JSONException {
        HttpURLConnection c = (HttpURLConnection) new URL("https://translate.googleapis.com/translate_a/single").openConnection();
        c.setConnectTimeout(8000); c.setReadTimeout(12000); c.setRequestMethod("POST"); c.setDoOutput(true); c.setRequestProperty("User-Agent", "Mozilla/5.0");
        try {
            try (OutputStream o = c.getOutputStream()) { o.write(("client=gtx&sl=" + lang + "&tl=en&dt=rm&q=" + enc(q)).getBytes(StandardCharsets.UTF_8)); }
            if (c.getResponseCode() != 200) throw new IOException("HTTP " + c.getResponseCode());
            StringBuilder b = new StringBuilder(); try (Reader r = new InputStreamReader(c.getInputStream(), StandardCharsets.UTF_8)) { char[] x = new char[4096]; for (int n; (n = r.read(x)) > 0; ) b.append(x, 0, n); }
            JSONArray a = new JSONArray(b.toString()).optJSONArray(0); StringBuilder t = new StringBuilder();
            for (int i = 0; a != null && i < a.length(); i++) { JSONArray p = a.optJSONArray(i); if (p != null && !p.isNull(3)) t.append(p.optString(3)); }
            return t.toString();
        } finally { c.disconnect(); }
    }

    /** LRCLIB dulu karena ada stempel waktunya, lalu lirik polos dari YouTube Music. */
    private static Result raw(Context c, MusicService.Song s, boolean force) throws IOException, JSONException {
        IOException bad = null; Result r = null;
        try { r = fetch(c, s.title, s.artist, (int) (s.dur / 1000), force); } catch (IOException e) { bad = e; }
        if (r != null || s.vid == null) { if (bad != null) throw bad; return r; }
        String t = YtMusic.lyrics(c, s.vid).trim();
        if (t.isEmpty()) { if (bad != null) throw bad; return null; }
        JSONObject o = new JSONObject().put("plainLyrics", t);
        writeFile(cacheFile(c, s.title, s.artist), o.toString());
        return parseObj(o);
    }

    private static boolean hasLyrics(JSONObject o) {
        return !nonEmpty(o.optString("syncedLyrics", "")).isEmpty() || !nonEmpty(o.optString("plainLyrics", "")).isEmpty();
    }

    private static String nonEmpty(String s) {
        if (s == null || "null".equals(s)) return "";
        return s.trim();
    }

    private static Result parseObj(JSONObject o) {
        String synced = nonEmpty(o.optString("syncedLyrics", ""));
        if (!synced.isEmpty()) {
            Result r = new Result(true);
            for (String raw : synced.split("\\r?\\n")) {
                Matcher m = LRC_LINE.matcher(raw.trim());
                if (!m.matches()) continue;
                long min = Long.parseLong(m.group(1));
                long sec = Long.parseLong(m.group(2));
                String frac = m.group(3);
                long ms = 0;
                if (frac != null) {
                    if (frac.length() == 1) ms = Long.parseLong(frac) * 100;
                    else if (frac.length() == 2) ms = Long.parseLong(frac) * 10;
                    else ms = Long.parseLong(frac.substring(0, 3));
                }
                String txt = m.group(4).trim();
                if (!txt.isEmpty()) r.lines.add(new Line((min * 60 + sec) * 1000 + ms, txt));
            }
            if (!r.lines.isEmpty()) return r;
        }
        String plain = nonEmpty(o.optString("plainLyrics", ""));
        if (!plain.isEmpty()) {
            Result r = new Result(false);
            for (String raw : plain.split("\\r?\\n")) {
                r.lines.add(new Line(-1, raw.trim()));
            }
            return r;
        }
        return null;
    }

    static int activeIndex(List<Line> lines, long posMs) {
        int idx = -1;
        for (int i = 0; i < lines.size(); i++) {
            long t = lines.get(i).timeMs;
            if (t >= 0 && t <= posMs) idx = i;
            else if (t > posMs) break;
        }
        return idx;
    }

    private static File cacheFile(Context c, String title, String artist) {
        File dir = new File(c.getFilesDir(), "lyrics");
        if (!dir.exists()) dir.mkdirs();
        String key = (title == null ? "" : title.toLowerCase(Locale.US)) + "|" + (artist == null ? "" : artist.toLowerCase(Locale.US));
        return new File(dir, sha1(key) + ".json");
    }

    private static String sha1(String s) {
        try {
            byte[] b = MessageDigest.getInstance("SHA-1").digest(s.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte x : b) sb.append(String.format(Locale.US, "%02x", x));
            return sb.toString();
        } catch (Exception e) {
            return Integer.toHexString(s.hashCode());
        }
    }

    private static String get(String url) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(12000);
        c.setReadTimeout(20000);
        c.setRequestProperty("User-Agent", UA);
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

    private static String readFile(File f) throws IOException {
        try (BufferedReader r = new BufferedReader(new InputStreamReader(new FileInputStream(f), StandardCharsets.UTF_8))) {
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = r.readLine()) != null) sb.append(line);
            return sb.toString();
        }
    }

    private static void writeFile(File f, String content) throws IOException {
        try (OutputStream out = new FileOutputStream(f)) {
            out.write(content.getBytes(StandardCharsets.UTF_8));
        }
    }

    private static String enc(String s) {
        try { return URLEncoder.encode(s, "UTF-8"); } catch (UnsupportedEncodingException e) { return s; }
    }
}
