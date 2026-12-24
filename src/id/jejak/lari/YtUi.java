package id.jejak.lari;

import android.animation.ValueAnimator;
import android.graphics.drawable.ColorDrawable;
import android.os.*;
import android.text.*;
import android.view.*;
import android.view.inputmethod.InputMethodManager;
import android.widget.*;
import java.util.*;
import java.util.concurrent.*;

/** Layar musik online: jelajah, cari, album, playlist, artis, koleksi, dan pemutar layar penuh. */
final class YtUi {
    private final MainActivity a;
    private final Handler h = new Handler(Looper.getMainLooper());
    private final ExecutorService net = Executors.newFixedThreadPool(3);
    private final List<View> stack = new ArrayList<>();
    private final Set<FrameLayout> minis = Collections.newSetFromMap(new WeakHashMap<>());
    private final Set<BaseAdapter> lists = Collections.newSetFromMap(new WeakHashMap<>());

    YtUi(MainActivity a) { this.a = a; }
    void close() { net.shutdownNow(); h.removeCallbacksAndMessages(null); }

    interface Job<T> { T run() throws Exception; }
    /** Kerjakan di belakang layar. ok menerima null kalau gagal. */
    private <T> void go(Job<T> j, java.util.function.Consumer<T> ok) {
        try {
            net.execute(() -> {
                T r = null;
                try { r = j.run(); } catch (Exception e) { android.util.Log.w("jejak", "yt " + e); }
                T q = r; h.post(() -> { if (!a.isDestroyed()) ok.accept(q); });
            });
        } catch (RejectedExecutionException ignored) { }
    }

    // ---------- Lapisan layar ----------

    void reset() { stack.clear(); player = null; paint = null; h.removeCallbacks(tick); }

    private FrameLayout push(View v, String kind) {
        FrameLayout f = new FrameLayout(a);
        f.setBackgroundColor(Ui.bg); f.setClickable(true); f.setTag(kind);
        f.addView(v, new FrameLayout.LayoutParams(-1, -1));
        stack.add(f); a.root.addView(f, new FrameLayout.LayoutParams(-1, -1)); a.toastBox.bringToFront();
        if (ValueAnimator.areAnimatorsEnabled()) {
            boolean up = kind.equals("player");
            if (up) f.setTranslationY(a.root.getHeight()); else f.setTranslationX(a.root.getWidth());
            f.animate().translationX(0).translationY(0).setDuration(300).setInterpolator(Ui.OUT);
        }
        return f;
    }

    /** @return true kalau ada lapisan yang ditutup */
    boolean back() {
        if (stack.isEmpty()) return false;
        View v = stack.remove(stack.size() - 1);
        a.getSystemService(InputMethodManager.class).hideSoftInputFromWindow(v.getWindowToken(), 0);
        boolean up = v == player;
        if (up) { player = null; paint = null; h.removeCallbacks(tick); }
        if (stack.isEmpty() && a.recView == null && a.tab == 2 && a.musicMode == 3) a.go(2);
        if (!ValueAnimator.areAnimatorsEnabled()) { a.root.removeView(v); return true; }
        ViewPropertyAnimator p = v.animate().setDuration(180).setInterpolator(Ui.IN).withEndAction(() -> a.root.removeView(v));
        if (up) p.translationY(a.root.getHeight()); else p.translationX(a.root.getWidth());
        return true;
    }

    private void dropPlayer() { if (player != null) back(); }

    // ---------- Daftar ----------

    /** Isi daftar: View jadi, judul (String), lagu (Song), tautan (Item), atau rak bergulir (Shelf). */
    private final class Rows extends BaseAdapter {
        final List<Object> l = new ArrayList<>();
        List<MusicService.Song> from;          // urutan putar halaman ini, null = mulai radio dari lagu yang diketuk
        long list;                             // playlist sendiri, 0 kalau bukan
        final Map<Object, View> kept = new IdentityHashMap<>();
        @Override public int getCount() { return l.size(); }
        @Override public Object getItem(int i) { return l.get(i); }
        @Override public long getItemId(int i) { return i; }
        @Override public int getViewTypeCount() { return 2; }
        @Override public int getItemViewType(int i) { Object o = l.get(i); return o instanceof MusicService.Song || o instanceof YtMusic.Item ? 0 : IGNORE_ITEM_VIEW_TYPE; }
        @Override public boolean areAllItemsEnabled() { return false; }
        @Override public boolean isEnabled(int i) { return false; }
        @Override public View getView(int i, View old, ViewGroup g) {
            Object o = l.get(i);
            if (o instanceof View) return (View) o;
            if (o instanceof String) return kept.computeIfAbsent(o, k -> head((String) o));
            if (o instanceof YtMusic.Shelf) return kept.computeIfAbsent(o, k -> carousel((YtMusic.Shelf) o));
            Row r = old != null && old.getTag() instanceof Row ? (Row) old.getTag() : new Row();
            if (o instanceof YtMusic.Item) r.link((YtMusic.Item) o); else r.song((MusicService.Song) o, this);
            return r.v;
        }
        void page(YtMusic.Page p, boolean flat) {
            for (YtMusic.Shelf s : p.shelves) {
                if (s.title != null && !s.title.isEmpty()) l.add(new String(s.title));
                boolean wide = !flat && !s.rows() && s.items.get(0).thumb != null;
                if (wide) l.add(s); else if (!s.rows() && s.items.get(0).kind == YtMusic.PAGE) for (int i = 0; i < s.items.size(); i += 2) l.add(pair(s.items.get(i), i + 1 < s.items.size() ? s.items.get(i + 1) : null));
                else for (YtMusic.Item x : s.items) l.add(x.kind == YtMusic.SONG ? x.song : x);
            }
        }
    }

    private final class Row {
        final LinearLayout v = Ui.row(a); final ImageView im = new ImageView(a), more; final TextView t, s;
        Row() {
            v.setPadding(Ui.dp(20), Ui.dp(6), Ui.dp(8), Ui.dp(6)); v.setTag(this);
            im.setScaleType(ImageView.ScaleType.CENTER_CROP); im.setBackgroundColor(Ui.a(Ui.fg, 22)); MainActivity.clip(im, 8);
            v.addView(im, new LinearLayout.LayoutParams(Ui.dp(52), Ui.dp(52)));
            LinearLayout c = Ui.col(a);
            c.addView(t = MainActivity.one(Ui.tv(a, "", 17, Ui.med, Ui.fg))); c.addView(s = MainActivity.one(Ui.tv(a, "", 15, Ui.reg, Ui.dim())), Ui.lp(-1, -2, 0, 3, 0, 0));
            LinearLayout.LayoutParams p = Ui.w(1); p.leftMargin = Ui.dp(14); v.addView(c, p);
            v.addView(more = a.tool(R.drawable.ic_more, "Pilihan lagu", Ui.dim(), () -> { }), new LinearLayout.LayoutParams(Ui.dp(48), Ui.dp(52)));
            Ui.role(v, "android.widget.Button");
        }
        void song(MusicService.Song x, Rows in) {
            MusicService m = MusicService.live; boolean on = m != null && m.song().id == x.id;
            t.setText(x.title); t.setTextColor(on ? Ui.ac() : Ui.fg); t.setTypeface(on ? Ui.semi : Ui.med);
            s.setText(x.artist + (x.dur > 0 ? (x.artist.isEmpty() ? "" : ", ") + Fmt.time(x.dur) : ""));
            Art.into(im, x.thumb, Ui.dp(52)); more.setVisibility(View.VISIBLE); more.setOnClickListener(q -> songSheet(x, in.list));
            v.setOnClickListener(q -> { if (in.from == null) play(List.of(x), 0, false); else play(in.from, Math.max(0, in.from.indexOf(x)), false); });
            v.setOnLongClickListener(q -> { songSheet(x, in.list); return true; });
        }
        void link(YtMusic.Item x) {
            t.setText(x.title); t.setTextColor(Ui.fg); t.setTypeface(Ui.med); s.setText(x.sub);
            Art.into(im, x.thumb, Ui.dp(52)); more.setVisibility(View.GONE);
            v.setOnClickListener(q -> open(x)); v.setOnLongClickListener(null); v.setLongClickable(false);
        }
    }

    private TextView head(String s) {
        TextView t = Ui.tv(a, s, 20, Ui.semi, Ui.fg); t.setPadding(Ui.dp(20), Ui.dp(24), Ui.dp(20), Ui.dp(8)); t.setAccessibilityHeading(true);
        return t;
    }

    /** Rak bergulir. Kartu terakhir sengaja terpotong supaya terlihat masih ada lanjutannya. */
    private View carousel(YtMusic.Shelf s) {
        HorizontalScrollView sc = new HorizontalScrollView(a); sc.setHorizontalScrollBarEnabled(false); sc.setClipToPadding(false); sc.setPadding(Ui.dp(20), 0, Ui.dp(8), 0);
        LinearLayout r = Ui.row(a); r.setGravity(Gravity.TOP); sc.addView(r);
        int w = Math.round((a.root.getWidth() > 0 ? a.root.getWidth() : a.getResources().getDisplayMetrics().widthPixels) / 2.6f);
        for (YtMusic.Item x : s.items) {
            LinearLayout c = Ui.col(a);
            ImageView im = new ImageView(a); im.setScaleType(ImageView.ScaleType.CENTER_CROP); im.setBackgroundColor(Ui.a(Ui.fg, 22)); MainActivity.clip(im, x.kind == YtMusic.ARTIST ? 200 : 12);
            c.addView(im, new LinearLayout.LayoutParams(w, w)); Art.into(im, x.thumb, w);
            TextView t = Ui.tv(a, x.title, 15, Ui.med, Ui.fg); t.setMaxLines(2); t.setEllipsize(TextUtils.TruncateAt.END); c.addView(t, Ui.lp(-1, -2, 0, 8, 0, 0));
            c.addView(MainActivity.one(Ui.tv(a, x.sub, 14, Ui.reg, Ui.dim())), Ui.lp(-1, -2, 0, 2, 0, 0));
            c.setOnClickListener(v -> open(x)); Ui.role(c, "android.widget.Button"); Ui.press(c);
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(w, -2); p.rightMargin = Ui.dp(12); r.addView(c, p);
        }
        return sc;
    }

    private View chips(List<YtMusic.Item> l) {
        HorizontalScrollView sc = new HorizontalScrollView(a); sc.setHorizontalScrollBarEnabled(false); sc.setClipToPadding(false); sc.setPadding(Ui.dp(20), Ui.dp(4), Ui.dp(12), Ui.dp(4));
        LinearLayout r = Ui.row(a); sc.addView(r);
        for (YtMusic.Item x : l) r.addView(chip(x.title, false, () -> open(x)), Ui.lp(-2, Ui.dp(44), 0, 0, 8, 0));
        return sc;
    }

    private View pair(YtMusic.Item x, YtMusic.Item y) {
        LinearLayout r = Ui.row(a); r.setPadding(Ui.dp(20), Ui.dp(4), Ui.dp(20), Ui.dp(4));
        r.addView(chip(x.title, false, () -> open(x)), new LinearLayout.LayoutParams(0, Ui.dp(50), 1));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, Ui.dp(50), 1); p.leftMargin = Ui.dp(8);
        r.addView(y == null ? new View(a) : chip(y.title, false, () -> open(y)), p); return r;
    }

    private TextView chip(String s, boolean on, Runnable run) {
        TextView t = Ui.tv(a, s, 15, on ? Ui.semi : Ui.med, on ? Ui.bg : Ui.fg);
        t.setGravity(Gravity.CENTER); MainActivity.one(t); t.setPadding(Ui.dp(12), 0, Ui.dp(12), 0); t.setBackground(Ui.round(on ? Ui.fg : Ui.a(Ui.fg, 22), 14));
        t.setOnClickListener(v -> run.run()); t.setSelected(on); Ui.role(t, "android.widget.Button"); Ui.press(t);
        return t;
    }

    /** Kerangka diam seukuran baris asli, jadi isi yang datang tidak menggeser apa pun. */
    private View skeleton() {
        LinearLayout l = Ui.col(a); l.setPadding(Ui.dp(20), Ui.dp(12), Ui.dp(20), 0); l.setContentDescription("Memuat");
        for (int i = 0; i < 7; i++) {
            LinearLayout r = Ui.row(a); View c = new View(a), t = new View(a), s = new View(a); LinearLayout q = Ui.col(a);
            c.setBackground(Ui.round(Ui.a(Ui.fg, 22), 8)); t.setBackground(Ui.round(Ui.a(Ui.fg, 22), 5)); s.setBackground(Ui.round(Ui.a(Ui.fg, 14), 5));
            r.addView(c, new LinearLayout.LayoutParams(Ui.dp(52), Ui.dp(52)));
            q.addView(t, new LinearLayout.LayoutParams(Ui.dp(150 + i * 37 % 70), Ui.dp(15))); q.addView(s, Ui.lp(Ui.dp(100), Ui.dp(12), 0, 8, 0, 0));
            r.addView(q, Ui.lp(-2, -2, 14, 0, 0, 0)); l.addView(r, Ui.lp(-1, -2, 0, 6, 0, 6));
        }
        return l;
    }

    private View note(String s, String btn, Runnable run) {
        LinearLayout l = Ui.col(a); l.setPadding(Ui.dp(20), Ui.dp(20), Ui.dp(20), Ui.dp(12));
        l.addView(Ui.tv(a, s, 16, Ui.reg, Ui.dim()));
        if (btn != null) { TextView b = Ui.button(a, btn, Ui.a(Ui.fg, 26), Ui.fg, 50); b.setOnClickListener(v -> run.run()); l.addView(b, Ui.lp(-1, Ui.dp(50), 0, 14, 0, 0)); }
        return l;
    }
    private static final String OFF = "Gagal memuat dari YouTube Music. Periksa internet, lalu coba lagi.";

    private ListView list(Rows r, int bottom) {
        ListView v = new ListView(a); v.setDivider(null); v.setSelector(new ColorDrawable(0)); v.setVerticalScrollBarEnabled(false);
        v.setClipToPadding(false); v.setPadding(0, 0, 0, Ui.dp(bottom) + a.botIn); v.setAdapter(r); lists.add(r);
        return v;
    }

    /** Muat sambungan saat gulir hampir sampai bawah. */
    private void endless(ListView v, Rows r, YtMusic.Page p, java.util.function.Consumer<YtMusic.Page> got) {
        boolean[] busy = {false};
        v.setOnScrollListener(new AbsListView.OnScrollListener() {
            @Override public void onScrollStateChanged(AbsListView x, int s) { }
            @Override public void onScroll(AbsListView x, int first, int n, int all) {
                if (busy[0] || p.token == null || first + n < all - 8) return;
                busy[0] = true;
                go(() -> YtMusic.more(a, p), q -> { if (q == null) { h.postDelayed(() -> busy[0] = false, 4000); return; } busy[0] = false; p.token = q.empty() ? null : q.token; got.accept(q); r.notifyDataSetChanged(); });
            }
        });
    }

    // ---------- Jelajah ----------

    private YtMusic.Page home; private boolean homeBusy, homeBad; private long homeAt; private Parcelable homePos;

    View explore(LinearLayout head) {
        TextView q = Ui.tv(a, "Cari lagu, album, atau artis", 17, Ui.reg, Ui.a(Ui.fg, 160));
        q.setGravity(Gravity.CENTER_VERTICAL); q.setPadding(Ui.dp(16), 0, Ui.dp(16), 0); q.setBackground(Ui.round(Ui.a(Ui.fg, 22), 14)); q.setCompoundDrawablePadding(Ui.dp(10));
        android.graphics.drawable.Drawable d = a.getDrawable(R.drawable.ic_search).mutate(); d.setTint(Ui.dim()); q.setCompoundDrawablesRelativeWithIntrinsicBounds(d, null, null, null);
        q.setOnClickListener(v -> search("")); Ui.role(q, "android.widget.Button");
        head.addView(q, Ui.lp(-1, Ui.dp(50), 0, 12, 0, 0));
        if (Db.get(a).ytRecent().size() >= 3 && !MusicWidget.on(a)) {
            View w = a.tip("widget", "Lirik di layar utama HP", "Pasang widget musik untuk melihat lirik berjalan dan mengganti lagu tanpa membuka aplikasi.", "Pasang widget", a::pinMusic);
            if (w != null) head.addView(w, Ui.lp(-1, -2, 0, 14, 0, 4));
        }
        Rows r = new Rows(); r.l.add(head);
        if (home != null && System.currentTimeMillis() - homeAt > 3 * 3600000L) loadHome();
        if (home == null) { if (homeBad) r.l.add(note(OFF, "Coba lagi", this::loadHome)); else { r.l.add(skeleton()); if (!homeBusy) loadHome(); } }
        else {
            List<YtMusic.Item> c = new ArrayList<>();
            c.add(jump("Tangga lagu", "FEmusic_charts")); c.add(jump("Rilis baru", "FEmusic_new_releases_albums")); c.add(jump("Genre", "FEmusic_moods_and_genres"));
            c.addAll(home.chips); r.l.add(chips(c));
            if (mine.size() >= 6) {
                LinearLayout t = Ui.row(a); t.setPadding(0, Ui.dp(12), Ui.dp(20), 0); t.addView(head("Untukmu"), Ui.w(1));
                t.addView(chip("Putar semua", false, () -> play(mine, 0, false)), new LinearLayout.LayoutParams(-2, Ui.dp(44))); r.l.add(t); r.l.addAll(mine.subList(0, 6));
            }
            List<MusicService.Song> rec = Db.get(a).ytRecent();
            if (rec.size() >= 3) { r.l.add("Putar lagi"); r.l.addAll(rec.subList(0, Math.min(4, rec.size()))); }
            r.page(home, false);
        }
        ListView v = list(r, 58 + 84);
        if (home != null) endless(v, r, home, p -> { home.shelves.addAll(p.shelves); r.page(p, false); });
        if (homePos != null) v.onRestoreInstanceState(homePos);
        v.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View x) { }
            @Override public void onViewDetachedFromWindow(View x) { homePos = v.onSaveInstanceState(); }
        });
        return withMini(a.lidded(v), 62);
    }

    private static YtMusic.Item jump(String t, String id) { YtMusic.Item i = new YtMusic.Item(); i.kind = YtMusic.PAGE; i.title = t; i.id = id; return i; }

    private List<MusicService.Song> mine = new ArrayList<>();   // rekomendasi dari kebiasaan memutar

    /** Lagu serupa dari tiga lagu yang sering didengar, artisnya beda-beda. Kosong kalau riwayatnya masih sedikit. */
    private List<MusicService.Song> forYou() throws Exception {
        Db db = Db.get(a); List<MusicService.Song> top = db.ytTop(24);
        if (top.size() < 3 || !a.pref.getBoolean("ytTaste", true)) return new ArrayList<>();
        List<MusicService.Song> pick = Taste.seeds(top, Db::artist, 6); Collections.shuffle(pick); // tiap kali dimuat, campurannya segar
        List<List<MusicService.Song>> src = new ArrayList<>(); Exception bad = null;
        for (MusicService.Song s : pick.subList(0, Math.min(3, pick.size()))) try { src.add(YtMusic.radio(a, s.vid)); } catch (Exception e) { bad = e; }
        if (src.isEmpty() && bad != null) throw bad;
        Set<String> skip = new HashSet<>(); for (MusicService.Song s : db.ytRecent()) if (skip.size() < 15) skip.add(s.vid); // yang baru diputar sudah ada di "Putar lagi"
        return db.ytMix(src, skip, 40);
    }

    private void loadHome() {
        if (homeBusy) return;
        homeBusy = true; homeBad = false;
        if (home == null && a.tab == 2 && a.musicMode == 2 && a.shown) h.post(this::again);
        List<MusicService.Song>[] got = new List[1];
        go(() -> {
            Future<List<MusicService.Song>> own = net.submit(this::forYou);
            YtMusic.Page p = YtMusic.browse(a, "FEmusic_home", null);
            try { YtMusic.Page x = YtMusic.browse(a, "FEmusic_explore", null); for (YtMusic.Shelf s : x.shelves) if (s.items.get(0).thumb != null) p.shelves.add(s); } catch (Exception e) { android.util.Log.w("jejak", "explore " + e); }
            // Ditunggu sebentar supaya daftar tidak bergeser setelah tampil.
            try { got[0] = own.get(5, TimeUnit.SECONDS); } catch (Exception e) { android.util.Log.w("jejak", "untukmu " + e); }
            return p;
        }, p -> {
            homeBusy = false; if (got[0] != null) mine = got[0];
            if (p != null && !p.empty()) { home = p; homeAt = System.currentTimeMillis(); homePos = null; } else homeBad = home == null;
            again();
        });
    }
    private void again() { if (a.tab == 2 && a.musicMode == 2 && stack.isEmpty()) a.go(2); }

    // ---------- Cari ----------

    private int filter;

    void search(String q0) {
        LinearLayout pg = Ui.col(a); pg.setPadding(0, a.topIn + Ui.dp(6), 0, 0);
        LinearLayout top = Ui.row(a); top.setPadding(Ui.dp(8), 0, Ui.dp(20), 0);
        top.addView(a.tool(R.drawable.ic_back, "Kembali", Ui.fg, this::back), new LinearLayout.LayoutParams(Ui.dp(48), Ui.dp(52)));
        EditText e = a.input("Cari lagu, album, atau artis", q0, 100); e.setSingleLine(true); e.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH);
        e.setInputType(InputType.TYPE_CLASS_TEXT); top.addView(e, Ui.w(1)); pg.addView(top);
        FrameLayout bar = new FrameLayout(a); pg.addView(bar, Ui.lp(-1, -2, 0, 8, 0, 0));
        Rows r = new Rows(); ListView v = list(r, 90); pg.addView(v, new LinearLayout.LayoutParams(-1, 0, 1));
        int[] turn = {0}; String[] shown = {null}; Runnable[] run = new Runnable[1]; filter = 0;
        String[] n = {"Semua", "Lagu", "Album", "Artis", "Playlist", "Playlist pengguna"};
        Runnable tabs = () -> {
            HorizontalScrollView sc = new HorizontalScrollView(a); sc.setHorizontalScrollBarEnabled(false); sc.setClipToPadding(false); sc.setPadding(Ui.dp(20), 0, Ui.dp(12), 0);
            LinearLayout l = Ui.row(a); sc.addView(l);
            for (int i = 0; i < n.length; i++) { int k = i; l.addView(chip(n[i], filter == k, () -> { filter = k; run[0].run(); }), Ui.lp(-2, Ui.dp(44), 0, 0, 8, 0)); }
            int x = bar.getChildCount() > 0 ? bar.getChildAt(0).getScrollX() : 0;
            bar.removeAllViews(); bar.addView(sc); sc.post(() -> sc.scrollTo(x, 0));
        };
        run[0] = () -> {
            String q = e.getText().toString().trim(); if (q.isEmpty()) return;
            int k = ++turn[0]; shown[0] = q; tabs.run(); remember(q);
            a.getSystemService(InputMethodManager.class).hideSoftInputFromWindow(e.getWindowToken(), 0); e.clearFocus();
            v.setOnScrollListener(null); r.l.clear(); r.kept.clear(); r.l.add(skeleton()); r.notifyDataSetChanged(); v.setSelection(0);
            go(() -> YtMusic.search(a, q, filter), p -> {
                if (k != turn[0]) return;
                r.l.clear();
                if (p == null) r.l.add(note(OFF, "Coba lagi", run[0]));
                else if (p.empty()) r.l.add(note("Tidak ada hasil untuk \"" + q + "\". Coba kata lain.", null, null));
                else { if (filter > 0) for (YtMusic.Shelf s : p.shelves) s.title = null; r.page(p, true); endless(v, r, p, x -> r.page(x, true)); }
                r.notifyDataSetChanged();
            });
        };
        java.util.function.Consumer<List<String>> words = l -> {
            v.setOnScrollListener(null); r.l.clear(); r.kept.clear(); bar.removeAllViews();
            for (String s : l) {
                TextView t = MainActivity.one(Ui.tv(a, s, 17, Ui.reg, Ui.fg)); t.setGravity(Gravity.CENTER_VERTICAL); t.setPadding(Ui.dp(24), 0, Ui.dp(20), 0); t.setMinHeight(Ui.dp(52));
                t.setOnClickListener(x -> { turn[0]++; shown[0] = s; e.setText(s); e.setSelection(s.length()); run[0].run(); }); Ui.role(t, "android.widget.Button"); r.l.add(t);
            }
            r.notifyDataSetChanged();
        };
        e.setOnEditorActionListener((x, act, ev) -> { run[0].run(); return true; });
        Runnable ask = () -> {
            String q = e.getText().toString().trim(); int k = ++turn[0];
            if (q.isEmpty()) { words.accept(recent()); return; }
            go(() -> YtMusic.suggest(a, q), l -> { if (l != null && k == turn[0]) words.accept(l); });
        };
        e.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int x, int y, int z) { }
            @Override public void onTextChanged(CharSequence s, int x, int y, int z) { }
            @Override public void afterTextChanged(Editable s) { h.removeCallbacks(ask); if (!e.hasFocus() || s.toString().trim().equals(shown[0])) return; shown[0] = null; h.postDelayed(ask, 250); }
        });
        push(withMini(pg, 12), "search");
        if (q0.isEmpty()) { words.accept(recent()); e.requestFocus(); e.postDelayed(() -> a.getSystemService(InputMethodManager.class).showSoftInput(e, 0), 320); } else run[0].run();
    }

    private List<String> recent() { String s = a.pref.getString("ytAsked", ""); return s.isEmpty() ? new ArrayList<>() : new ArrayList<>(Arrays.asList(s.split("\n"))); }
    private void remember(String q) { List<String> l = recent(); l.remove(q); l.add(0, q); a.pref.edit().putString("ytAsked", String.join("\n", l.subList(0, Math.min(10, l.size())))).apply(); }

    // ---------- Album, playlist, artis, dan halaman lain ----------

    void open(YtMusic.Item x) {
        if (x.kind == YtMusic.SONG) { play(List.of(x.song), 0, false); return; }
        dropPlayer();
        Rows r = new Rows(); ListView v = list(r, 90); Runnable[] load = new Runnable[1];
        load[0] = () -> {
            r.l.clear(); r.l.add(top(x, null)); r.l.add(skeleton()); r.notifyDataSetChanged();
            go(() -> YtMusic.browse(a, x.id, x.params), p -> {
                r.l.clear(); r.l.add(top(x, p));
                if (p == null) r.l.add(note(OFF, "Coba lagi", load[0]));
                else if (p.empty()) r.l.add(note("Halaman ini kosong.", null, null));
                else {
                    boolean one = x.kind == YtMusic.ALBUM || x.kind == YtMusic.PLAYLIST;
                    if (one) r.from = p.songs();
                    r.page(p, false);
                    endless(v, r, p, q -> { if (one) r.from.addAll(q.songs()); p.shelves.addAll(q.shelves); r.page(q, false); });
                }
                r.notifyDataSetChanged();
            });
        };
        push(withMini(under(v), 12), "page"); load[0].run();
    }

    private View under(ListView v) {
        FrameLayout f = new FrameLayout(a); f.addView(v, new FrameLayout.LayoutParams(-1, -1));
        View c = new View(a); c.setBackgroundColor(Ui.bg); f.addView(c, new FrameLayout.LayoutParams(-1, a.topIn)); return f;
    }

    private View backRow(String t) {
        LinearLayout b = Ui.row(a); b.addView(Ui.icon(a, R.drawable.ic_back, Ui.fg), Ui.lp(Ui.dp(28), Ui.dp(48), -6, 0, 0, 0)); b.addView(Ui.tv(a, t, 17, Ui.med, Ui.fg)); b.setPadding(0, 0, Ui.dp(16), 0);
        b.setOnClickListener(v -> back()); Ui.role(b, "android.widget.Button"); return b;
    }

    private View top(YtMusic.Item x, YtMusic.Page p) {
        LinearLayout l = Ui.col(a); l.setPadding(Ui.dp(20), a.topIn + Ui.dp(4), Ui.dp(20), Ui.dp(10));
        l.addView(backRow("Kembali"), new LinearLayout.LayoutParams(-2, Ui.dp(48)));
        boolean plain = x.kind == YtMusic.PAGE;
        String th = x.thumb != null ? x.thumb : p == null ? null : p.thumb, sub = p != null && !p.sub.isEmpty() && x.kind != YtMusic.ARTIST ? p.sub : x.sub, name = x.title;
        if (name == null || name.isEmpty()) name = p == null || p.title == null ? "" : p.title;
        LinearLayout r = Ui.row(a);
        if (!plain) {
            ImageView im = new ImageView(a); im.setScaleType(ImageView.ScaleType.CENTER_CROP); im.setBackgroundColor(Ui.a(Ui.fg, 22)); MainActivity.clip(im, x.kind == YtMusic.ARTIST ? 200 : 12); Art.into(im, th, Ui.dp(116));
            r.addView(im, new LinearLayout.LayoutParams(Ui.dp(116), Ui.dp(116)));
        }
        LinearLayout c = Ui.col(a); TextView t = Ui.tv(a, name, plain ? 30 : 24, Ui.semi, Ui.fg); t.setMaxLines(3); t.setEllipsize(TextUtils.TruncateAt.END); t.setAccessibilityHeading(true); c.addView(t);
        if (!sub.isEmpty()) { TextView s = Ui.tv(a, sub, 15, Ui.reg, Ui.dim()); s.setMaxLines(3); s.setEllipsize(TextUtils.TruncateAt.END); c.addView(s, Ui.lp(-1, -2, 0, 6, 0, 0)); }
        LinearLayout.LayoutParams cp = Ui.w(1); cp.leftMargin = plain ? 0 : Ui.dp(16); r.addView(c, cp); l.addView(r, Ui.lp(-1, -2, 0, 6, 0, 0));
        if (plain) return l;
        List<MusicService.Song> songs = p == null ? new ArrayList<>() : p.songs();
        buttons(l, songs, x.kind == YtMusic.ARTIST);
        LinearLayout b = Ui.row(a);
        boolean[] on = {Db.get(a).ytSaved(x.id)};
        String nm = name;
        TextView sv = Ui.button(a, on[0] ? "Tersimpan" : "Simpan", Ui.a(Ui.fg, 26), Ui.fg, 48);
        sv.setOnClickListener(v -> {
            on[0] = !on[0]; YtMusic.Item i = new YtMusic.Item(); i.id = x.id; i.kind = x.kind; i.title = nm; i.sub = sub; i.thumb = th; Db.get(a).ytSave(i, on[0]);
            sv.setText(on[0] ? "Tersimpan" : "Simpan"); a.toast(on[0] ? "Disimpan ke Koleksi" : "Dihapus dari Koleksi", null, null);
        });
        b.addView(sv, new LinearLayout.LayoutParams(0, Ui.dp(48), 1));
        if (x.kind != YtMusic.ARTIST) {
            TextView dl = Ui.button(a, "Unduh semua", Ui.a(Ui.fg, 26), Ui.fg, 48); if (p != null) bulk(dl, p.songs(), p.token == null ? null : p, x.id, nm);
            LinearLayout.LayoutParams dp = new LinearLayout.LayoutParams(0, Ui.dp(48), 1); dp.leftMargin = Ui.dp(8); b.addView(dl, dp);
        }
        l.addView(b, Ui.lp(-1, -2, 0, 8, 0, 0));
        return l;
    }

    private void buttons(LinearLayout l, List<MusicService.Song> songs, boolean radio) {
        LinearLayout b = Ui.row(a); boolean ok = !songs.isEmpty();
        TextView p = Ui.button(a, "Putar", Ui.AC, Ui.INK, 50), s = Ui.button(a, radio ? "Radio" : "Acak", Ui.a(Ui.fg, 26), Ui.fg, 50);
        p.setOnClickListener(v -> { if (ok) play(songs, 0, false); });
        s.setOnClickListener(v -> { if (!ok) return; if (radio) radio(songs.get(0)); else play(songs, 0, true); });
        p.setEnabled(ok); s.setEnabled(ok); if (!ok) { p.setAlpha(0.5f); s.setAlpha(0.5f); }
        b.addView(p, new LinearLayout.LayoutParams(0, Ui.dp(50), 1)); LinearLayout.LayoutParams q = new LinearLayout.LayoutParams(0, Ui.dp(50), 1); q.leftMargin = Ui.dp(8); b.addView(s, q);
        l.addView(b, Ui.lp(-1, -2, 0, 16, 0, 0));
    }

    // ---------- Koleksi ----------

    View library(LinearLayout head) {
        Db db = Db.get(a); Rows r = new Rows(); r.l.add(head);
        LinearLayout g = Ui.col(a); g.setPadding(Ui.dp(20), Ui.dp(8), Ui.dp(20), 0);
        List<MusicService.Song> fav = db.ytFavs(), rec = db.ytRecent();
        a.link(g, "Favorit", fav.size() + " lagu", () -> songs("Favorit", fav, 0, "Ketuk ikon hati di pemutar untuk menyimpan lagu ke sini."));
        a.link(g, "Terakhir diputar", rec.size() + " lagu", () -> songs("Terakhir diputar", rec, 0, "Lagu online yang kamu putar muncul di sini."));
        List<MusicService.Song> top = db.ytTop(50);
        a.link(g, "Sering diputar", top.size() + " lagu", () -> songs("Sering diputar", top, 0, "Lagu yang kamu dengarkan paling sedikit separuhnya terkumpul di sini."));
        for (Object[] q : db.ytLists()) a.link(g, (String) q[1], "Playlist buatanmu, " + q[2] + " lagu", () -> songs((String) q[1], db.ytIn((Long) q[0]), (Long) q[0], "Tambahkan lagu lewat menu titik tiga di samping lagu."));
        a.link(g, "Buat playlist", "Kumpulkan lagu untuk satu sesi lari", () -> nameSheet(null));
        r.l.add(g);
        List<YtMusic.Item> s = db.ytSaved();
        if (!s.isEmpty()) { r.l.add("Tersimpan"); r.l.addAll(s); } else r.l.add(note("Album, playlist, dan artis yang kamu simpan muncul di sini.", null, null));
        return withMini(a.lidded(list(r, 58 + 84)), 62);
    }

    private void songs(String title, List<MusicService.Song> l0, long list, String empty) {
        List<MusicService.Song> l = new ArrayList<>(l0); Rows r = new Rows(); r.from = l; r.list = list;
        LinearLayout t = Ui.col(a); t.setPadding(Ui.dp(20), a.topIn + Ui.dp(4), Ui.dp(20), Ui.dp(10));
        t.addView(backRow("Kembali"), new LinearLayout.LayoutParams(-2, Ui.dp(48)));
        TextView n = a.title(title); n.setTextSize(30); t.addView(n, Ui.lp(-1, -2, 0, 4, 0, 0));
        buttons(t, l, false);
        if (!l.isEmpty()) { TextView d = Ui.button(a, "Unduh semua", Ui.a(Ui.fg, 26), Ui.fg, 48); bulk(d, l, null, null, null); t.addView(d, Ui.lp(-1, Ui.dp(48), 0, 8, 0, 0)); }
        if (list > 0) {
            TextView d = Ui.button(a, "Hapus playlist", Ui.a(Ui.fg, 26), Ui.fg, 48); t.addView(d, Ui.lp(-1, Ui.dp(48), 0, 8, 0, 0));
            d.setOnClickListener(v -> { Db.get(a).ytDropList(list); back(); a.toast("Playlist dihapus", "Urungkan", () -> { long id = Db.get(a).ytList(title); for (MusicService.Song s : l) Db.get(a).ytAdd(id, s); if (a.tab == 2) a.go(2); }); });
        }
        r.l.add(t); if (l.isEmpty()) r.l.add(note(empty, null, null)); else r.l.addAll(l);
        FrameLayout f = push(withMini(under(list(r, 90)), 12), "songs");
        if (list > 0) cutter = s -> { if (f.getParent() == null) return; l.remove(s); r.l.remove(s); r.notifyDataSetChanged(); };
    }
    private java.util.function.Consumer<MusicService.Song> cutter;

    private void nameSheet(MusicService.Song then) {
        LinearLayout l = a.openSheet("Playlist baru"); EditText e = a.input("Nama playlist", "", 40); l.addView(e, Ui.lp(-1, -2, 0, 0, 0, 4));
        a.wide(l, "Buat playlist", true, () -> {
            String n = e.getText().toString().trim(); if (n.isEmpty()) { e.setHint("Isi nama playlist dulu"); e.requestFocus(); return; }
            long id = Db.get(a).ytList(n); if (then != null) Db.get(a).ytAdd(id, then);
            a.closeSheet(); a.toast(then == null ? "Playlist dibuat" : "Ditambahkan ke " + n, null, null); if (stack.isEmpty() && a.tab == 2) a.go(2);
        });
    }

    // ---------- Aksi ----------

    void play(List<MusicService.Song> l, int i, boolean shuffle) { if (!l.isEmpty()) MusicService.begin(a, l, i, shuffle); }

    private void radio(MusicService.Song s) {
        a.toast("Menyusun radio dari " + s.title, null, null);
        go(() -> YtMusic.radio(a, s.vid), l -> { if (l == null || l.isEmpty()) a.toast("Radio gagal dimuat. Periksa internet.", null, null); else play(l, 0, false); });
    }

    /** Tombol unduh satu daftar penuh: memuat halaman sisanya, menunjukkan kemajuan, dan bisa dibatalkan. id terisi = daftarnya ikut dibuat di Koleksi supaya bisa dibuka tanpa internet. */
    private void bulk(TextView b, List<MusicService.Song> first, YtMusic.Page rest, String id, String name) {
        List<?>[] all = {first}; boolean[] busy = {false}, full = {rest == null};
        Runnable paint = () -> {
            int n = all[0].size(), done = 0, wait = 0; boolean now = false;
            for (Object o : all[0]) { String k = "yt:" + ((MusicService.Song) o).vid; if (DownloadService.isDone(k)) done++; else if (DownloadService.isQueued(k)) wait++; else if (DownloadService.isDownloading(k)) now = true; }
            b.setText(busy[0] ? "Memuat daftar" : wait > 0 ? "Batal, " + done + "/" + n : now ? "Lagu terakhir" : full[0] && n > 0 && done == n ? "Ada di HP" : "Unduh semua");
        };
        b.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View v) { DownloadService.watchers.add(paint); paint.run(); }
            @Override public void onViewDetachedFromWindow(View v) { DownloadService.watchers.remove(paint); }
        });
        paint.run();
        b.setOnClickListener(v -> {
            if (busy[0]) return;
            Set<String> keys = new HashSet<>(); boolean wait = false;
            for (Object o : all[0]) { String k = "yt:" + ((MusicService.Song) o).vid; keys.add(k); wait |= DownloadService.isQueued(k); }
            if (wait) { DownloadService.cancel(a, keys); a.toast("Sisa unduhan dibatalkan", null, null); return; }
            busy[0] = true; paint.run();
            go(() -> {
                List<MusicService.Song> l = full[0] ? new ArrayList<>(songsOf(all[0])) : YtMusic.whole(a, rest);
                if (id != null && !l.isEmpty()) keep(id, name, l);
                return l;
            }, l -> {
                busy[0] = false;
                if (l == null) a.toast("Daftar lagu gagal dimuat. Periksa internet.", null, null);
                else { all[0] = l; full[0] = true; download(l); }
                paint.run();
            });
        });
    }
    @SuppressWarnings("unchecked") private static List<MusicService.Song> songsOf(List<?> l) { return (List<MusicService.Song>) l; }

    private void keep(String id, String name, List<MusicService.Song> l) {
        Db db = Db.get(a); long list = Ui.pref(a).getLong("list:" + id, 0); boolean there = false;
        for (Object[] q : db.ytLists()) there |= (Long) q[0] == list;
        if (!there) { list = db.ytList(name); Ui.pref(a).edit().putLong("list:" + id, list).apply(); }
        db.ytAddAll(list, l);
    }

    private void download(List<MusicService.Song> l) {
        List<MusicCatalog.Track> t = new ArrayList<>(); for (MusicService.Song s : l) if (!DownloadService.isDone("yt:" + s.vid)) t.add(MusicCatalog.of(s));
        if (t.isEmpty()) { a.toast("Semua lagu sudah tersimpan di HP", null, null); return; }
        DownloadService.enqueueAll(a, t); 
        long ms = 0; for (MusicCatalog.Track x : t) ms += x.durationSec > 0 ? x.durationSec * 1000L : 210000;
        long mb = Math.max(1, Math.round(ms / 60000.0 * (Ui.pref(a).getBoolean("ytLow", false) ? 0.4 : 1)));
        a.toast(t.size() + " lagu diunduh, sekitar " + mb + " MB", null, null);
    }

    private void pick(LinearLayout l, String t, Runnable run) {
        TextView v = Ui.tv(a, t, 17, Ui.med, Ui.fg); v.setGravity(Gravity.CENTER_VERTICAL); v.setMinHeight(Ui.dp(52)); v.setOnClickListener(x -> run.run()); Ui.role(v, "android.widget.Button");
        if (l.getChildCount() > 1) a.line(l); l.addView(v);
    }

    void songSheet(MusicService.Song s, long list) {
        LinearLayout l = a.openSheet(s.title); l.addView(Ui.tv(a, s.artist, 15, Ui.reg, Ui.dim()), Ui.lp(-1, -2, 0, 0, 0, 8));
        MusicService m = MusicService.live;
        if (m != null && m.song().id != s.id) {
            pick(l, "Putar berikutnya", () -> { a.closeSheet(); if (MusicService.live != null) MusicService.live.add(List.of(s), true); a.toast("Diputar setelah lagu ini", null, null); });
            pick(l, "Tambah ke antrean", () -> { a.closeSheet(); if (MusicService.live != null) MusicService.live.add(List.of(s), false); a.toast("Masuk antrean", null, null); });
        }
        if (s.vid == null) return;
        Db db = Db.get(a); boolean fav = db.ytFav(s.vid);
        pick(l, fav ? "Hapus dari favorit" : "Tambah ke favorit", () -> { a.closeSheet(); fav(s, !fav); });
        pick(l, "Tambah ke playlist", () -> {
            LinearLayout q = a.openSheet("Tambah ke playlist"); q.addView(new View(a), new LinearLayout.LayoutParams(-1, 1));
            for (Object[] o : db.ytLists()) pick(q, (String) o[1], () -> { db.ytAdd((Long) o[0], s); a.closeSheet(); a.toast("Ditambahkan ke " + o[1], null, null); });
            pick(q, "Playlist baru", () -> nameSheet(s));
        });
        if (list > 0) pick(l, "Hapus dari playlist ini", () -> { db.ytCut(list, s.vid); a.closeSheet(); if (cutter != null) cutter.accept(s); });
        pick(l, "Putar radio lagu ini", () -> { a.closeSheet(); radio(s); });
        String k = "yt:" + s.vid;
        if (!DownloadService.isDone(k)) pick(l, "Unduh ke HP", () -> { a.closeSheet(); download(List.of(s)); });
        if (s.albumId != null) pick(l, "Buka album", () -> { a.closeSheet(); YtMusic.Item i = new YtMusic.Item(); i.kind = YtMusic.ALBUM; i.id = s.albumId; go(() -> YtMusic.browse(a, i.id, null), p -> { if (p == null || p.title == null) { a.toast(OFF, null, null); return; } i.title = p.title; i.sub = p.sub; i.thumb = p.thumb; open(i); }); });
        if (s.artistId != null) pick(l, "Buka artis", () -> { a.closeSheet(); YtMusic.Item i = new YtMusic.Item(); i.kind = YtMusic.ARTIST; i.id = s.artistId; go(() -> YtMusic.browse(a, i.id, null), p -> { if (p == null || p.title == null) { a.toast(OFF, null, null); return; } i.title = p.title; i.thumb = p.thumb; open(i); }); });
    }

    private void fav(MusicService.Song s, boolean on) { Db.get(a).ytFav(s, on); a.toast(on ? "Masuk favorit" : "Dihapus dari favorit", null, null); if (paint != null) paint.run(); }

    // ---------- Pemutar kecil ----------

    View withMini(View v, int bottom) {
        FrameLayout f = new FrameLayout(a), m = new FrameLayout(a); f.addView(v, new FrameLayout.LayoutParams(-1, -1));
        FrameLayout.LayoutParams p = new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM); p.setMargins(Ui.dp(12), 0, Ui.dp(12), Ui.dp(bottom) + a.botIn); f.addView(m, p);
        minis.add(m); paintMini(m); return f;
    }

    void changed() {
        if (MusicService.failure != null && a.shown) { a.toast(MusicService.failure, null, null); MusicService.failure = null; }
        for (FrameLayout m : minis) paintMini(m);
        for (BaseAdapter r : lists) r.notifyDataSetChanged();
        if (MusicService.jumped != null && a.shown && MusicService.live != null) {
            long[] j = MusicService.jumped; long id = MusicService.live.song().id; MusicService.jumped = null;
            a.toast("Bagian bukan musik dilewati, " + Fmt.time(j[0]) + " sampai " + Fmt.time(j[1]), "Dengarkan", () -> { if (MusicService.live != null && MusicService.live.song().id == id) MusicService.live.unskip(j); });
        }
        if (openSoon && MusicService.live != null) { openSoon = false; player(0); }
        if (player != null && MusicService.live == null) back(); else if (paint != null) paint.run();
    }

    private boolean openSoon;                  // buka pemutar begitu antrean terakhir selesai disiapkan

    /** Buka pemutar, atau siapkan antrean terakhir lalu buka. @return false kalau belum ada lagu */
    boolean show() { if (MusicService.live != null) { player(0); return true; } return openSoon = MusicService.resume(a, false); }

    private void paintMini(FrameLayout box) {
        box.removeAllViews(); MusicService m = MusicService.live; MusicService.Saved old = m == null ? MusicService.saved(a) : null; if (m == null && old == null) return;
        MusicService.Song s = m != null ? m.song() : old.song(); LinearLayout l = Ui.row(a); l.setBackground(Ui.round(Ui.fg, 20)); l.setPadding(Ui.dp(8), 0, Ui.dp(6), 0);
        LinearLayout t = Ui.row(a);
        if (s.thumb != null) { ImageView im = new ImageView(a); im.setScaleType(ImageView.ScaleType.CENTER_CROP); im.setBackgroundColor(Ui.a(Ui.bg, 40)); MainActivity.clip(im, 12); Art.into(im, s.thumb, Ui.dp(52)); t.addView(im, new LinearLayout.LayoutParams(Ui.dp(48), Ui.dp(48))); }
        LinearLayout c = Ui.col(a); c.addView(MainActivity.one(Ui.tv(a, s.title, 16, Ui.semi, Ui.bg))); c.addView(MainActivity.one(Ui.tv(a, m != null && m.status != null ? m.status : s.artist, 14, Ui.reg, Ui.a(Ui.bg, 185))), Ui.lp(-1, -2, 0, 2, 0, 0));
        LinearLayout.LayoutParams p = Ui.w(1); p.leftMargin = Ui.dp(10); t.addView(c, p); t.setOnClickListener(v -> show()); t.setContentDescription("Buka pemutar, " + s.title); Ui.role(t, "android.widget.Button");
        l.addView(t, new LinearLayout.LayoutParams(0, -1, 1));
        if (m == null) { // belum jalan lagi sejak aplikasi dibuka: lanjutkan dari posisi terakhir
            l.addView(a.tool(R.drawable.ic_play, "Lanjutkan musik", Ui.bg, () -> MusicService.resume(a, true)), new LinearLayout.LayoutParams(Ui.dp(48), Ui.dp(64)));
            box.addView(l, new FrameLayout.LayoutParams(-1, Ui.dp(64))); return;
        }
        l.addView(a.tool(R.drawable.ic_volume, "Volume musik", Ui.bg, a::volume), new LinearLayout.LayoutParams(Ui.dp(44), Ui.dp(64)));
        l.addView(a.tool(m.playing() ? R.drawable.ic_pause : R.drawable.ic_play, m.playing() ? "Jeda musik" : "Putar musik", Ui.bg, m::toggle), new LinearLayout.LayoutParams(Ui.dp(48), Ui.dp(64)));
        l.addView(a.tool(R.drawable.ic_next, "Lagu berikutnya", Ui.bg, m::skip), new LinearLayout.LayoutParams(Ui.dp(48), Ui.dp(64)));
        box.addView(l, new FrameLayout.LayoutParams(-1, Ui.dp(64)));
    }

    // ---------- Pemutar layar penuh ----------

    private View player; private Runnable paint, second;
    private final Runnable tick = new Runnable() { @Override public void run() { if (player == null) return; if (second != null && a.shown) second.run(); h.postDelayed(this, 300); } };

    boolean playing() { return player != null; }

    void player(int mode0) {
        if (player != null || MusicService.live == null) return;
        LinearLayout pg = Ui.col(a); pg.setPadding(0, a.topIn + Ui.dp(6), 0, a.botIn + Ui.dp(14));
        LinearLayout top = Ui.row(a); top.setPadding(Ui.dp(8), 0, Ui.dp(8), 0);
        top.addView(a.tool(R.drawable.ic_down, "Tutup pemutar", Ui.fg, this::back), new LinearLayout.LayoutParams(Ui.dp(48), Ui.dp(48)));
        FrameLayout body = new FrameLayout(a); int[] mode = {mode0}; Runnable[] fill = new Runnable[1];
        top.addView(new View(a), new LinearLayout.LayoutParams(0, 1, 1));
        top.addView(a.tool(R.drawable.ic_more, "Pilihan", Ui.fg, this::options), new LinearLayout.LayoutParams(Ui.dp(48), Ui.dp(48)));
        pg.addView(top); pg.addView(body, new LinearLayout.LayoutParams(-1, 0, 1));

        LinearLayout nm = Ui.row(a); nm.setPadding(Ui.dp(24), Ui.dp(10), Ui.dp(12), 0); LinearLayout tx = Ui.col(a);
        TextView t = MainActivity.one(Ui.tv(a, "", 22, Ui.semi, Ui.fg)), s = MainActivity.one(Ui.tv(a, "", 16, Ui.reg, Ui.dim())); tx.addView(t); tx.addView(s, Ui.lp(-1, -2, 0, 4, 0, 0)); nm.addView(tx, Ui.w(1));
        ImageView heart = a.tool(R.drawable.ic_heart, "Favorit", Ui.fg, () -> { MusicService m = MusicService.live; if (m != null && m.song().vid != null) fav(m.song(), !Db.get(a).ytFav(m.song().vid)); });
        nm.addView(a.tool(R.drawable.ic_volume, "Volume musik", Ui.fg, a::volume), new LinearLayout.LayoutParams(Ui.dp(52), Ui.dp(52)));
        nm.addView(heart, new LinearLayout.LayoutParams(Ui.dp(52), Ui.dp(52))); pg.addView(nm);

        SeekBar bar = new SeekBar(a); bar.setPadding(Ui.dp(24), Ui.dp(12), Ui.dp(24), Ui.dp(8)); bar.setContentDescription("Posisi lagu");
        android.content.res.ColorStateList ac = android.content.res.ColorStateList.valueOf(Ui.ac()); bar.setProgressTintList(ac); bar.setThumbTintList(ac); bar.setProgressBackgroundTintList(android.content.res.ColorStateList.valueOf(Ui.a(Ui.fg, 120))); bar.setSplitTrack(false);
        pg.addView(bar, new LinearLayout.LayoutParams(-1, Ui.dp(40)));
        LinearLayout tm = Ui.row(a); tm.setPadding(Ui.dp(24), 0, Ui.dp(24), 0); TextView t0 = Ui.tv(a, "0:00", 14, Ui.reg, Ui.dim()), t1 = Ui.tv(a, "", 14, Ui.reg, Ui.dim()); tm.addView(t0, Ui.w(1)); tm.addView(t1); pg.addView(tm);
        boolean[] drag = {false};
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar b, int p, boolean user) { if (user) t0.setText(Fmt.time(p)); }
            @Override public void onStartTrackingTouch(SeekBar b) { drag[0] = true; }
            @Override public void onStopTrackingTouch(SeekBar b) { drag[0] = false; if (MusicService.live != null) MusicService.live.seek(b.getProgress()); }
        });

        LinearLayout c = Ui.row(a); c.setPadding(Ui.dp(12), Ui.dp(4), Ui.dp(12), 0);
        ImageView rep = a.tool(R.drawable.ic_repeat, "Ulangi", Ui.dim(), () -> { MusicService m = MusicService.live; if (m == null) return; m.repeat((MusicService.repeat + 1) % 3); a.toast(new String[]{"Ulangi mati", "Ulangi semua", "Ulangi lagu ini"}[MusicService.repeat], null, null); });
        ImageView pp = a.tool(R.drawable.ic_pause, "Jeda musik", Ui.INK, () -> { if (MusicService.live != null) MusicService.live.toggle(); }); pp.setBackground(Ui.round(Ui.AC, 36));
        View[] bs = {a.tool(R.drawable.ic_shuffle, "Acak antrean berikutnya", Ui.dim(), () -> { if (MusicService.live != null) { MusicService.live.mix(); a.toast("Antrean berikutnya diacak", null, null); } }),
                a.tool(R.drawable.ic_prev, "Lagu sebelumnya", Ui.fg, () -> { if (MusicService.live != null) MusicService.live.before(); }), pp, a.tool(R.drawable.ic_next, "Lagu berikutnya", Ui.fg, () -> { if (MusicService.live != null) MusicService.live.skip(); }), rep};
        for (int i = 0; i < bs.length; i++) { if (i > 0) c.addView(new View(a), new LinearLayout.LayoutParams(0, 1, 1)); int z = Ui.dp(i == 2 ? 72 : 56); c.addView(bs[i], new LinearLayout.LayoutParams(z, z)); }
        pg.addView(c, Ui.lp(-1, -2, 0, 4, 0, 0));

        // Sampul diganti lirik atau antrean, dan tombol yang sama mengembalikannya. Letaknya di bawah supaya terjangkau ibu jari.
        LinearLayout sw = Ui.row(a); sw.setPadding(Ui.dp(24), Ui.dp(8), Ui.dp(24), 0);
        TextView[] tb = new TextView[2]; String[] tn = {"Lirik", "Antrean"}; int[] ti = {R.drawable.ic_lyric, R.drawable.ic_list};
        Runnable look = () -> {
            for (int i = 0; i < 2; i++) {
                boolean on = mode[0] == i + 1; int k = on ? Ui.bg : Ui.fg; tb[i].setText(on ? "Album" : tn[i]); tb[i].setTextColor(k); tb[i].setBackground(Ui.round(on ? Ui.fg : Ui.a(Ui.fg, 22), 14));
                android.graphics.drawable.Drawable d = a.getDrawable(on ? R.drawable.ic_album : ti[i]).mutate(); d.setTint(k); d.setBounds(0, 0, Ui.dp(20), Ui.dp(20)); tb[i].setCompoundDrawablesRelative(d, null, null, null);
                tb[i].setContentDescription(on ? "Kembali ke sampul album" : "Tampilkan " + tn[i].toLowerCase(Locale.ROOT));
            }
        };
        for (int i = 0; i < 2; i++) {
            int k = i + 1; TextView x = tb[i] = Ui.tv(a, tn[i], 16, Ui.med, Ui.fg); x.setGravity(Gravity.CENTER); x.setCompoundDrawablePadding(Ui.dp(8));
            LinearLayout w = Ui.row(a); w.setGravity(Gravity.CENTER); x.setPadding(Ui.dp(18), 0, Ui.dp(20), 0); w.addView(x, new LinearLayout.LayoutParams(-2, Ui.dp(48)));
            x.setOnClickListener(v -> { mode[0] = mode[0] == k ? 0 : k; look.run(); fill[0].run(); }); Ui.role(x, "android.widget.Button"); Ui.press(x); sw.addView(w, Ui.w(1));
        }
        look.run(); pg.addView(sw);

        long[] cur = {Long.MIN_VALUE}; int[] was = {-1, -1}; Runnable[] sec = new Runnable[1];
        fill[0] = () -> {
            MusicService m = MusicService.live; if (m == null) return;
            body.removeAllViews(); sec[0] = null;
            if (mode[0] == 0) {
                ImageView im = new ImageView(a) { @Override protected void onMeasure(int w, int x) { int z = Math.min(MeasureSpec.getSize(w), MeasureSpec.getSize(x)); setMeasuredDimension(z, z); } };
                im.setScaleType(ImageView.ScaleType.CENTER_CROP); im.setBackgroundColor(Ui.a(Ui.fg, 22)); MainActivity.clip(im, 18);
                FrameLayout.LayoutParams p = new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER); p.setMargins(Ui.dp(24), Ui.dp(14), Ui.dp(24), Ui.dp(8));
                if (m.song().thumb == null) { im.setImageResource(R.drawable.ic_music); im.setImageTintList(android.content.res.ColorStateList.valueOf(Ui.dim())); im.setScaleType(ImageView.ScaleType.CENTER); } else Art.into(im, m.song().thumb, Ui.dp(330));
                body.addView(im, p);
            } else if (mode[0] == 1) sec[0] = lyrics(body, m.song()); else queue(body);
        };
        FrameLayout f = push(pg, "player"); player = f;
        paint = () -> {
            MusicService m = MusicService.live; if (m == null) return; MusicService.Song x = m.song();
            t.setText(x.title); s.setText(m.status != null ? m.status : m.buffering() ? "Memuat" : x.artist);
            boolean fv = x.vid != null && Db.get(a).ytFav(x.vid); heart.setVisibility(x.vid == null ? View.GONE : View.VISIBLE); heart.setImageResource(fv ? R.drawable.ic_heart_on : R.drawable.ic_heart); heart.setImageTintList(android.content.res.ColorStateList.valueOf(fv ? Ui.ac() : Ui.fg)); heart.setContentDescription(fv ? "Hapus dari favorit" : "Tambah ke favorit");
            pp.setImageResource(m.playing() ? R.drawable.ic_pause : R.drawable.ic_play); pp.setContentDescription(m.playing() ? "Jeda musik" : "Putar musik");
            rep.setImageResource(MusicService.repeat == 2 ? R.drawable.ic_repeat_one : R.drawable.ic_repeat); rep.setImageTintList(android.content.res.ColorStateList.valueOf(MusicService.repeat > 0 ? Ui.ac() : Ui.dim()));
            int n = m.queue().size();
            if (cur[0] != x.id || mode[0] == 2 && (was[0] != n || was[1] != m.index())) fill[0].run();
            cur[0] = x.id; was[0] = n; was[1] = m.index();
        };
        second = () -> {
            MusicService m = MusicService.live; if (m == null) return; int d = (int) m.song().dur;
            bar.setMax(Math.max(1, d)); t1.setText(d > 0 ? Fmt.time(d) : ""); if (!drag[0]) { bar.setProgress((int) m.positionMs()); t0.setText(Fmt.time(m.positionMs())); }
            if (sec[0] != null) sec[0].run();
        };
        paint.run(); second.run(); h.removeCallbacks(tick); h.post(tick);
    }

    /** Lirik berjalan. Ketuk satu baris untuk lompat ke bagian itu. @return pembaruan berkala, dipanggil 3 kali per detik */
    private Runnable lyrics(FrameLayout body, MusicService.Song s) {
        TextView wait = Ui.tv(a, "Mencari lirik", 16, Ui.reg, Ui.dim()); wait.setPadding(Ui.dp(24), Ui.dp(24), Ui.dp(24), 0); body.addView(wait);
        Runnable[] tickr = {null}; load(body, s, false, tickr);
        return () -> { if (tickr[0] != null) tickr[0].run(); };
    }

    private void load(FrameLayout body, MusicService.Song s, boolean force, Runnable[] out) {
        View stamp = body.getChildAt(0); boolean[] bad = {false};
        go(() -> { try { return Lyrics.fetch(a, s, force); } catch (Exception e) { bad[0] = true; throw e; } }, r -> {
            if (body.getChildCount() == 0 || body.getChildAt(0) != stamp) return;
            body.removeAllViews();
            if (r == null || r.lines.isEmpty()) { body.addView(note(bad[0] ? "Lirik gagal dimuat. Periksa internet." : "Lirik lagu ini belum tersedia.", "Cari ulang", () -> { body.removeAllViews(); body.addView(new View(a)); load(body, s, true, out); })); return; }
            ScrollView sc = new ScrollView(a); sc.setVerticalScrollBarEnabled(false); sc.setVerticalFadingEdgeEnabled(false); LinearLayout l = Ui.col(a); l.setPadding(Ui.dp(24), Ui.dp(24), Ui.dp(24), Ui.dp(200)); sc.addView(l);
            List<TextView> v = new ArrayList<>(); long[] touch = {0};
            sc.setOnTouchListener((x, e) -> { touch[0] = SystemClock.uptimeMillis(); return false; });
            for (Lyrics.Line q : r.lines) {
                TextView t = r.synced ? new SungText(a, q.text) : Ui.tv(a, q.text.isEmpty() ? " " : q.text, 18, Ui.reg, Ui.fg); t.setPadding(0, Ui.dp(r.synced ? 8 : 4), 0, Ui.dp(r.synced ? 8 : 4));
                if (q.timeMs >= 0) t.setOnClickListener(x -> { touch[0] = 0; if (MusicService.live != null) MusicService.live.seek(q.timeMs); });
                v.add(t); l.addView(t);
            }
            body.addView(sc, new FrameLayout.LayoutParams(-1, -1));
            if (r.synced && !a.pref.getBoolean("tip_baris", false)) { a.tipDone("baris"); a.toast("Ketuk satu baris untuk lompat ke bagian itu", null, null); }
            int[] at = {-1};
            if (r.synced) out[0] = () -> {
                MusicService m = MusicService.live; if (m == null || m.song().id != s.id) return;
                long p = m.positionMs() + 115; int i = Lyrics.activeIndex(r.lines, p);
                if (i >= 0) { long f = r.lines.get(i).timeMs; ((SungText) v.get(i)).sing(f, Fmt.sing(i + 1 < r.lines.size() ? r.lines.get(i + 1).timeMs - f : 0, r.lines.get(i).text.length()), p, a.pref.getFloat("ytSpeed", 1), m.playing() && !m.buffering()); }
                if (i == at[0]) return;
                for (int k = 0; k < v.size(); k++) if (k != i) ((SungText) v.get(k)).rest(k < i);
                at[0] = i; if (i < 0) return;
                // Jangan rebut guliran dari jari: ikut lagi setelah 4 detik tidak disentuh.
                if (SystemClock.uptimeMillis() - touch[0] > 4000) { int y = Math.max(0, v.get(i).getTop() - sc.getHeight() / 3); if (ValueAnimator.areAnimatorsEnabled()) sc.smoothScrollTo(0, y); else sc.scrollTo(0, y); }
            };
        });
    }

    private void queue(FrameLayout body) {
        MusicService m = MusicService.live; List<MusicService.Song> q = new ArrayList<>(m.queue()); int now = m.index();
        ListView v = new ListView(a); v.setDivider(null); v.setSelector(new ColorDrawable(0)); v.setVerticalScrollBarEnabled(false);
        v.setAdapter(new BaseAdapter() {
            @Override public int getCount() { return q.size(); }
            @Override public Object getItem(int i) { return q.get(i); }
            @Override public long getItemId(int i) { return i; }
            @Override public View getView(int i, View old, ViewGroup g) {
                Row r = old != null ? (Row) old.getTag() : new Row(); MusicService.Song s = q.get(i); boolean on = i == now;
                r.t.setText(s.title); r.t.setTextColor(on ? Ui.ac() : i < now ? Ui.dim() : Ui.fg); r.t.setTypeface(on ? Ui.semi : Ui.med); r.s.setText(s.artist + (s.dur > 0 ? ", " + Fmt.time(s.dur) : "")); Art.into(r.im, s.thumb, Ui.dp(52));
                r.v.setOnClickListener(x -> { if (MusicService.live != null) MusicService.live.open(i); });
                r.more.setImageResource(on ? R.drawable.ic_more : R.drawable.ic_close); r.more.setContentDescription(on ? "Pilihan lagu" : "Keluarkan dari antrean");
                r.more.setOnClickListener(x -> { if (on) songSheet(s, 0); else if (MusicService.live != null) MusicService.live.cut(i); });
                return r.v;
            }
        });
        v.setSelection(Math.max(0, now - 1)); body.addView(v, new FrameLayout.LayoutParams(-1, -1));
    }

    private void options() {
        MusicService m = MusicService.live; if (m == null) return;
        LinearLayout l = a.openSheet("Pilihan pemutar"); l.addView(new View(a), new LinearLayout.LayoutParams(-1, 1));
        pick(l, "Lagu ini", () -> songSheet(m.song(), 0));
        long left = m.sleepAt > 0 ? (m.sleepAt - System.currentTimeMillis()) / 60000 + 1 : 0;
        pick(l, "Timer tidur, " + (m.sleepEnd ? "sampai lagu ini selesai" : left > 0 ? left + " menit lagi" : "mati"), () -> {
            LinearLayout q = a.openSheet("Timer tidur"); q.addView(new View(a), new LinearLayout.LayoutParams(-1, 1));
            int[] n = {0, 15, 30, 45, 60, 90, -1};
            for (int k : n) pick(q, k == 0 ? "Mati" : k < 0 ? "Sampai lagu ini selesai" : k + " menit", () -> { if (MusicService.live != null) MusicService.live.sleep(k); a.closeSheet(); a.toast(k == 0 ? "Timer mati" : "Musik berhenti " + (k < 0 ? "setelah lagu ini" : "dalam " + k + " menit"), null, null); });
        });
        float sp = a.pref.getFloat("ytSpeed", 1);
        pick(l, "Kecepatan, " + speed(sp), () -> {
            LinearLayout q = a.openSheet("Kecepatan"); q.addView(new View(a), new LinearLayout.LayoutParams(-1, 1));
            for (float k : new float[]{0.75f, 0.9f, 1, 1.05f, 1.1f, 1.25f, 1.5f}) pick(q, k == 1 ? "Normal" : speed(k), () -> { if (MusicService.live != null) MusicService.live.speed(k); a.closeSheet(); });
        });
        List<String> names = new ArrayList<>();
        try { android.media.audiofx.Equalizer e = new android.media.audiofx.Equalizer(0, m.session()); for (short i = 0; i < e.getNumberOfPresets(); i++) names.add(e.getPresetName(i)); e.release(); } catch (RuntimeException e) { android.util.Log.w("jejak", "equalizer " + e); }
        int eq = a.pref.getInt("eq", -1);
        if (!names.isEmpty()) pick(l, "Equalizer, " + (eq >= 0 && eq < names.size() ? names.get(eq) : "mati"), () -> {
            LinearLayout q = a.openSheet("Equalizer"); q.addView(new View(a), new LinearLayout.LayoutParams(-1, 1));
            for (int i = -1; i < names.size(); i++) { int k = i; pick(q, k < 0 ? "Mati" : names.get(k), () -> { a.pref.edit().putInt("eq", k).apply(); if (MusicService.live != null) MusicService.live.equalize(); a.closeSheet(); }); }
        });
        pick(l, "Hentikan musik", () -> { a.closeSheet(); if (MusicService.live != null) MusicService.live.close(); });
    }
    private static String speed(float f) { return f == 1 ? "normal" : String.format(Fmt.ID, "%.2f", f).replaceFirst("0$", "") + "x"; }
}
